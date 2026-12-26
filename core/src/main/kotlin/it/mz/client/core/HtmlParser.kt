package it.mz.client.core

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode

/** DOM parsing keeps nested comment scope exact. No scripts, remote media,
 * embedded browser or HTML execution. Unknown/future markup fails closed. */
object HtmlParser {
    private fun document(html: String): Document = Jsoup.parse(html, Routes.SITE)
    private fun direct(parent: Element?, clazz: String): Element? = parent?.children()?.firstOrNull { it.hasClass(clazz) }
    private fun itemId(node: Element, prefix: String): Long? = node.id().takeIf { it.startsWith(prefix) }?.drop(prefix.length)?.toLongOrNull()?.takeIf { it > 0 }
    private fun text(node: Element?): String? = node?.text()?.trim()?.takeIf(String::isNotBlank)
    private fun count(node: Element?): Int? = node?.attr("aria-label")?.trim()?.substringBefore(' ')?.toIntOrNull()?.takeIf { it >= 0 }
        ?: node?.text()?.trim()?.substringBefore(' ')?.toIntOrNull()?.takeIf { it >= 0 }
    private fun field(form: Element, name: String): String? = form.select("input[name=$name]").singleOrNull()?.attr("value")?.takeIf(String::isNotBlank)
    private fun token(value: String?): String? = value?.takeIf { it.length in 1..512 && it.none { c -> c.isWhitespace() || c.code < 32 } }
    private fun notice(doc: Document): String? = text(doc.selectFirst("main .notice:not([hidden]), main .search-feedback, main .empty, main [role=alert]:not([hidden])"))
    fun error(html: String): String? = notice(document(html))?.take(500)

    data class LoginForm(val csrf: String)
    fun loginForm(html: String): LoginForm {
        val form = document(html).select("form[method=post][action=/login]").singleOrNull()
            ?: throw ProtocolException("Login form unavailable; open the website to sign in.")
        if (form.select("input[name=name]").size != 1 || form.select("input[name=key]").size != 1)
            throw ProtocolException("Unrecognized login form.")
        return LoginForm(token(field(form, "csrf")) ?: throw ProtocolException("Login form expired."))
    }

    fun viewer(html: String): Viewer? = viewer(document(html))
    private fun viewer(doc: Document): Viewer? {
        val tools = doc.selectFirst("header .tools") ?: return null
        val login = tools.selectFirst("a.login[href^=/u/], a.login[href=/account]") ?: return null
        val name = text(login.children().firstOrNull { it.tagName() == "span" }) ?: return null
        val csrf = token(tools.selectFirst("#inbox[data-csrf]")?.attr("data-csrf")) ?: return null
        val subscriptions=doc.select("header .community-menu .subscriptions a[href]").mapNotNull{a->
            val path=Routes.native(a.attr("href"))?.takeIf{Routes.isCommunity(it)&&it==it.substringBefore('?').substringBefore('#')} ?: return@mapNotNull null
            val label=text(a)?.takeIf{it.length<=100} ?: return@mapNotNull null
            HeaderCommunity(label,path)
        }.distinctBy{it.path}.take(100)
        return Viewer(name, csrf, tools.selectFirst("[data-balance]")?.text()?.toIntOrNull(), avatar(login),
            tools.selectFirst("#inbox.unread[href=/replies]")!=null,subscriptions)
    }

    private val pixelRun = Regex("M(\\d+) (\\d+)h(\\d+)")
    private val pixelColour = Regex("#[0-9a-fA-F]{6}")
    fun pixelAvatar(html:String):PixelAvatar?=avatar(Jsoup.parseBodyFragment(html).body())
    private fun avatar(parent: Element?): PixelAvatar? {
        val svg = parent?.selectFirst("svg.avatar[viewBox='0 0 16 16']") ?: return null
        val pixels = IntArray(256)
        for (path in svg.select("path[stroke][d]")) {
            val color = path.attr("stroke").takeIf(pixelColour::matches)?.drop(1)?.toIntOrNull(16) ?: return null
            val d = path.attr("d")
            val runs = pixelRun.findAll(d).toList()
            if (runs.isEmpty() || runs.joinToString("") { it.value } != d) return null
            for (run in runs) {
                val (xs, ys, ns) = run.destructured
                val x = xs.toIntOrNull() ?: return null; val y = ys.toIntOrNull() ?: return null; val n = ns.toIntOrNull() ?: return null
                if (x !in 0..15 || y !in 0..15 || n !in 1..(16 - x)) return null
                for (i in y * 16 + x until y * 16 + x + n) {
                    if (pixels[i] != 0) return null
                    pixels[i] = color or 0xff000000.toInt()
                }
            }
        }
        return if (pixels.all { it != 0 }) PixelAvatar(pixels.toList()) else null
    }

    private fun author(meta: Element?, current: String): Author? {
        val el = meta?.selectFirst(".author") ?: return null
        if (el.hasClass("deleted")) return null
        val name = text(el.children().firstOrNull { it.tagName() == "span" && !it.hasClass("mod-badge") }) ?: text(el) ?: return null
        val path = Routes.native(el.attr("href"), current)?.takeIf(Routes::isProfile)
        return Author(name, path, avatar(el), el.selectFirst(".mod-badge") != null)
    }

    private fun controls(root: Element, score: Element?, id: Long, viewer: Viewer?): Controls {
        fun loginLink(element:Element?,label:String):Boolean = element?.select("a[href]")?.any { link ->
            link.attr("aria-label")==label && Routes.local(link.attr("href"))?.substringBefore('?')=="/login"
        }==true
        if (viewer == null) return Controls(loginUp=loginLink(score,"Log in to upvote"),loginDown=loginLink(score,"Log in to downvote"),
            loginSave=loginLink(root.selectFirst(".save-share"),"Log in to save"))
        fun trusted(form: Element): Boolean = form.attr("action") == "/vote" && form.attr("method").equals("post", true) &&
            field(form, "id")?.toLongOrNull() == id && field(form, "csrf") == viewer.csrf
        val voting = score?.select("form[action=/vote]")?.singleOrNull()?.takeIf(::trusted)
        val up = voting?.selectFirst("button[name=action][value=up]:not([disabled])") != null
        val down = voting?.selectFirst("button[name=action][value=down]:not([disabled])")?.attr("data-cost")?.toIntOrNull()?.takeIf { it > 0 }
        val undo = voting?.selectFirst("button[name=action][value=undo]:not([disabled])") != null
        val save = root.select("form[action=/vote]").filter(::trusted).flatMap { it.select("button[name=action][value=save]:not([disabled])") }.singleOrNull()
        val voted=when {
            score?.hasClass("up")==true&& !score.hasClass("down")->VoteAction.Up
            score?.hasClass("down")==true&& !score.hasClass("up")->VoteAction.Down
            else->null
        }
        val report=root.select("form[action=/vote]").filter(::trusted).flatMap{it.select("button[name=action][value=report]:not([disabled])")}.singleOrNull()!=null
        return Controls(up,down,undo,save!=null,save?.hasClass("marked")==true,voted=voted,canReport=report)
    }

    private fun story(el: Element, current: String, viewer: Viewer?): Story? {
        val id = itemId(el, "i") ?: return null
        val content = direct(el, "story-main") ?: return null
        val title = content.selectFirst("a.headline") ?: return null
        val headline = text(title) ?: return null
        val target = Routes.link(title.attr("href"), current)
        val external = target?.takeIf { Routes.storyId(Routes.native(it, current).orEmpty()) != id }
            ?: content.selectFirst("a.story-source, a.domain")?.attr("href")?.let { Routes.link(it, current) }
        val path = Routes.native(el.selectFirst("a.discussion")?.attr("href").orEmpty(), current)?.takeIf { Routes.storyId(it) == id } ?: "/item/$id"
        val score = direct(el, "score")
        val meta = direct(content, "meta")
        val source = text(meta?.selectFirst("a[title]")) ?: ""
        val community = meta?.selectFirst("a.tag[href^=/s/]")?.attr("href")?.let { Routes.native(it, current) }?.takeIf(Routes::isCommunity)
        return Story(id, headline, score?.selectFirst("b")?.text()?.toIntOrNull(), author(meta, current), source, path,
            external, text(content.selectFirst(".domain")) ?: external?.let { java.net.URI.create(it).host }, count(el.selectFirst("a.discussion")), community,
            el.hasClass("pinned") || content.selectFirst(".pin-badge") != null, controls(el, score, id, viewer))
    }

    private fun reply(form: Element?, root: Long, parent: Long, viewer: Viewer?): CommentTarget? {
        if (viewer == null || form == null || form.attr("action") != "/comment" || !form.attr("method").equals("post", true)) return null
        if (field(form, "csrf") != viewer.csrf || field(form, "root")?.toLongOrNull() != root || field(form, "parent")?.toLongOrNull() != parent || field(form, "comment_policy") != "1") return null
        if (form.selectFirst("textarea[name=text]:not([disabled])") == null || form.selectFirst("button[name=byline][value=named]:not([disabled])") == null) return null
        return CommentTarget(root, parent)
    }

    private fun comment(el: Element, current: String, viewer: Viewer?, thread: Long?): Comment? {
        val id = itemId(el, "c") ?: return null
        val row = direct(el, "comment-row") ?: return null
        val score = direct(row, "score")
        val content = direct(row, "comment-content") ?: return null
        val meta = content.selectFirst(".meta")
        val by = author(meta, current)
        val body = direct(content, "body") ?: return null
        val status = when {
            !body.hasClass("deleted") && by != null -> Comment.Status.Live
            body.text().contains("by a moderator", true) -> Comment.Status.Moderated
            body.text().contains("was deleted", true) -> Comment.Status.Deleted
            else -> Comment.Status.Unavailable
        }
        val ancestors = el.parents().filter { it.tagName() == "article" && it.hasClass("comment") }
        val parent = ancestors.firstOrNull()?.let { itemId(it, "c") }
        val age = text(meta?.selectFirst(".comment-time")) ?: ""
        val source = direct(el, "source") ?: el.children().firstOrNull { it.hasClass("source") }
        val sourcePath = source?.attr("href")?.let { Routes.native(it, current) }
        val path = if (thread != null) "/item/$thread#c$id" else sourcePath?.let { p -> p.substringBefore('#') + "#c$id" }
        return Comment(id, score?.selectFirst("b")?.text()?.toIntOrNull(), if (status == Comment.Status.Live) by else null, age,
            path, parent, ancestors.size, if (status == Comment.Status.Live) rich(body, current) else emptyList(), text(source), status,
            if (status == Comment.Status.Live) controls(row, score, id, viewer) else Controls(),
            if (thread != null && status == Comment.Status.Live) reply(content.selectFirst("details.composer form[action=/comment]"), thread, id, viewer) else null)
    }

    fun page(html: String, path: String): Page {
        val doc = document(html)
        val main = doc.selectFirst("main#main") ?: throw ProtocolException("Page structure changed or reading is unavailable.")
        val viewer = viewer(doc)
        val chatAvailable=doc.select("header a.chat-link[href=/chat]").size==1
        // A posting-rules page is deliberately not auto-accepted.
        if (main.selectFirst("form[action='/account/comments']") != null) throw ProtocolException("Review the posting rules on macchinazero.com before continuing.")
        if (Routes.storyId(path) != null) {
            val id = main.selectFirst(".thread-tabs[data-thread]")?.attr("data-thread")?.toLongOrNull()?.takeIf { it > 0 }
                ?: throw ProtocolException("Discussion unavailable.")
            val lead = main.selectFirst("section.lead") ?: throw ProtocolException("Discussion header unavailable.")
            val section = main.selectFirst("section.comments") ?: throw ProtocolException("Discussion comments unavailable.")
            val story = lead.selectFirst("article.story")?.let { story(it, path, viewer) }
            if (story == null && lead.selectFirst(".removed-story") == null) throw ProtocolException("Story unavailable.")
            if (story != null && story.id != id) throw ProtocolException("Discussion identity mismatch.")
            val comments = section.select("article.comment").mapNotNull { comment(it, path, viewer, id) }
            val unique = comments.distinctBy { it.id }
            val composer = main.selectFirst(".thread-compose")
            return ThreadPage(path, viewer, id, story, lead.selectFirst("div.body")?.let { rich(it, path) }.orEmpty(), unique,
                count(main.selectFirst(".thread-tabs h2")), reply(composer?.selectFirst("form[action=/comment]"), id, id, viewer),
                composer?.text()?.contains("This discussion is closed.") == true, notice(doc),chatAvailable)
        }
        val next = main.select(".pager a").firstOrNull { it.text().startsWith("More", ignoreCase = true) }?.attr("href")?.let { Routes.native(it, path) }
        if (Routes.isDirectory(path)) {
            if (main.selectFirst("form.community-search") == null) throw ProtocolException("Community directory unavailable.")
            val entries = main.select("ol.directory > li > a").mapNotNull { node ->
                val uri = Routes.native(node.attr("href"), path)?.takeIf(Routes::isCommunity) ?: return@mapNotNull null
                val name = text(node.selectFirst("span")) ?: uri.substringAfter("/s/")
                Community(name, uri, text(node.selectFirst("small")))
            }
            return DirectoryPage(path, viewer, entries, next, if (entries.isEmpty()) notice(doc) else null,chatAvailable)
        }
        val profile = main.selectFirst(".bar.profile")?.let { p ->
            text(p.selectFirst("h1 span"))?.let { Profile(it, text(p.selectFirst(".bio")), avatar(p)) }
        }
        val articles = main.select("article.story, article.comment")
        val items = articles.mapNotNull { if (it.hasClass("story")) story(it, path, viewer) else comment(it, path, viewer, null) }.distinctBy { it.id }
        val message = if (items.isEmpty()) notice(doc) else null
        if (items.isEmpty() && message == null && main.selectFirst("form.title-search") == null && articles.isEmpty())
            throw ProtocolException("This page has no recognizable stories or comments.")
        val title = text(main.selectFirst(".bar h1, h1.visually-hidden")) ?: text(doc.selectFirst("header .community-name"))
        val unread=if(Inbox.validUnreadPath(path)) Inbox.parse(html,path).ids else emptySet()
        return FeedPage(path, viewer, items, next, message, title, profile, unread,chatAvailable)
    }

    /** Convert the site's safe rendered body to native text blocks, never HTML. */
    fun rich(body: Element, current: String): List<RichBlock> {
        val blocks = mutableListOf<RichBlock>()
        val inline = mutableListOf<RichSpan>()
        fun flush(kind: RichBlock.Kind = RichBlock.Kind.Paragraph) {
            if (inline.any { it.text.isNotBlank() }) blocks += RichBlock(inline.toList(), kind)
            inline.clear()
        }
        fun walk(node: Node, bold: Boolean = false, italic: Boolean = false, code: Boolean = false, link: String? = null) {
            if (node is TextNode) {
                val text = if (code) node.wholeText else node.wholeText.replace(Regex("[\\t\\r\\n ]+"), " ")
                if (text.isNotEmpty()) inline += RichSpan(text, bold, italic, code, link)
                return
            }
            if (node !is Element) return
            val tag = node.normalName()
            if (tag in setOf("script", "style", "iframe", "object", "embed", "svg", "button", "form", "input", "textarea")) return
            if (tag == "br") { inline += RichSpan("\n", bold, italic, code, link); return }
            if (tag == "pre") {
                flush(); val value = node.wholeText(); if (value.isNotEmpty()) blocks += RichBlock(listOf(RichSpan(value, code = true)), RichBlock.Kind.Code); return
            }
            if (tag == "img") { node.attr("alt").takeIf(String::isNotBlank)?.let { inline += RichSpan("[$it]", italic = true) }; return }
            val kind = when (tag) {
                "p", "div" -> RichBlock.Kind.Paragraph
                "h1", "h2", "h3", "h4", "h5", "h6" -> RichBlock.Kind.Heading
                "blockquote" -> RichBlock.Kind.Quote
                "li" -> RichBlock.Kind.List
                else -> null
            }
            if (kind != null) flush()
            if (tag == "li") {
                val prefix = if (node.parent()?.normalName() == "ol") "${node.elementSiblingIndex()+1}. " else "• "
                inline += RichSpan(prefix)
            }
            val href = if (tag == "a") Routes.link(node.attr("href"), current) else link
            node.childNodes().forEach { walk(it, bold || tag in setOf("b", "strong"), italic || tag in setOf("i", "em"), code || tag == "code", href) }
            if (kind != null) flush(kind)
        }
        body.childNodes().forEach { walk(it) }
        flush()
        return blocks
    }
}
