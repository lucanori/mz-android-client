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

    /** The server renders totals and the current viewer's selection directly in
     * each comment's own controls. Never read a descendant reply's reaction,
     * nor derive permission from age/score/author text alone. */
    private fun reactionControls(composer:Element?,base:Controls,id:Long,author:Author?,viewer:Viewer?):Controls {
        val reactions=direct(composer,"reactions") ?: return base
        val countsGroup=direct(reactions,"reaction-counts")
        val counts=countsGroup?.children()?.mapNotNull{el->
            if(el.tagName()!="span"||el.attr("role")!="img")return@mapNotNull null
            val icon=el.select("svg.reaction-icon use[href]").singleOrNull()?.attr("href") ?:return@mapNotNull null
            val action=VoteAction.reactions.singleOrNull{icon=="/static/reactions.svg?v=3#${it.value}"} ?:return@mapNotNull null
            val number=el.text().toIntOrNull()?.takeIf{it>0} ?:return@mapNotNull null
            val mine=el.hasClass("mine")
            if(el.attr("aria-label")!="${action.reactionLabel}, $number${if(mine)", including yours" else ""}")return@mapNotNull null
            ReactionCount(action,number,mine&&viewer!=null)
        }.orEmpty().distinctBy{it.action}.sortedByDescending{it.count}
        var choices=emptySet<VoteAction>()
        if(viewer!=null&&author!=null&&!viewer.name.equals(author.name,ignoreCase=true)) {
            val form=reactions.children().filter{it.tagName()=="form"&&it.attr("method").equals("post",true)&&it.attr("action")=="/vote"}.singleOrNull()
            if(form!=null&&field(form,"id")?.toLongOrNull()==id&&field(form,"csrf")==viewer.csrf) {
                val picker=direct(form,"reaction-picker")
                val options=direct(picker,"reaction-options")
                val buttons=options?.children()?.filter{it.tagName()=="button"&&it.attr("name")=="action"&&!it.hasAttr("disabled")}.orEmpty()
                val mine=counts.filter{it.mine}.map{it.action}.toSet()
                val actions=buttons.mapNotNull{b->VoteAction.reactions.singleOrNull{it.value==b.attr("value")&&b.attr("aria-pressed")==((it in mine).toString())}}
                if(mine.size<=1&&buttons.size==VoteAction.reactions.size&&actions.toSet()==VoteAction.reactions.toSet())choices=actions.toSet()
            }
        }
        return base.copy(reactions=counts,reactionChoices=choices)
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

    /** The actual edit page must be a comment form for this exact actor,
     * target and canonical discussion anchor, with the fresh CSRF/version. */
    fun commentEditForm(html:String,target:CommentEditTarget,actor:String):CommentEditForm {
        val doc=document(html)
        val user=viewer(doc)?:throw SiteException(401,"Sign in to continue.")
        if(user.name!=actor)throw SiteException(401,"The signed-in account changed.")
        val form=doc.select("form#edit-comment[method=post][action=/edit]").singleOrNull()
            ?:throw ProtocolException("Comment editing is unavailable.")
        if(form.hasAttr("data-draft")||field(form,"id")!=target.id.toString()||field(form,"csrf")!=user.csrf)
            throw ProtocolException("The comment edit form could not be verified.")
        val version=field(form,"version")?.toLongOrNull()?.takeIf{it>=0&&it<Long.MAX_VALUE}
            ?:throw ProtocolException("The comment version is unavailable.")
        val textarea=form.select("textarea[name=text][maxlength=4000][required]:not([disabled]):not([readonly])").singleOrNull()
            ?:throw ProtocolException("The comment editor is unavailable.")
        val back=form.select("div.inline > a[href]").mapNotNull{Routes.native(it.attr("href"))}.singleOrNull{path->
            Routes.storyId(path)==Routes.storyId(target.permalink)&&Routes.commentAnchor(path)==target.id
        }?:throw ProtocolException("The comment discussion could not be verified.")
        val original=textarea.wholeText().replace("\r\n","\n").replace('\r','\n')
        if(!CommentDraft.valid(original))throw ProtocolException("The saved comment is unavailable.")
        val preview=form.select("#comment-preview.body").singleOrNull()?:throw ProtocolException("The saved preview is unavailable.")
        return CommentEditForm(target.copy(permalink=back),actor,user.csrf,version,original,rich(preview,back))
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
        fun sameThreadAnchor(link:Element?):String? {
            if(thread==null||link==null)return null
            return Routes.native(link.attr("href"),current)?.takeIf{Routes.storyId(it)==thread&&Routes.commentAnchor(it)?.let{anchor->anchor>0&&anchor!=id}==true}
        }
        val parentAnchor=meta?.selectFirst("a.parent-link[href]")?:meta?.select("a[href]")?.firstOrNull{text(it)=="parent"}
        val parentLink=sameThreadAnchor(parentAnchor)
        val nextBranch=sameThreadAnchor(meta?.selectFirst("a[aria-label='Next branch'][href]"))
        // The real site's reply form is a sibling of .comment-content, in
        // .comment-controls; validate the same exact CSRF/root/parent fields.
        val composer=direct(row,"comment-controls")
        val loginReply=viewer==null&&status==Comment.Status.Live&&thread!=null&&
            composer?.select("details.composer a[href]")?.any{text(it)=="Log in to reply"&&Routes.local(it.attr("href"),current)?.substringBefore('?')=="/login"}==true
        val edit=if(status==Comment.Status.Live&&viewer!=null&&by?.name==viewer.name&&el.hasAttr("data-own")&&path!=null&&Routes.storyId(path)!=null&&
            meta?.select("a[href]")?.count{it.attr("href")=="/edit?id=$id"}==1)CommentEditTarget(id,path)else null
        return Comment(id, score?.selectFirst("b")?.text()?.toIntOrNull(), if (status == Comment.Status.Live) by else null, age,
            path, parent, ancestors.size, if (status == Comment.Status.Live) rich(body, current) else emptyList(), text(source), status,
            if (status == Comment.Status.Live) reactionControls(composer,controls(row, score, id, viewer),id,by,viewer) else Controls(),
            if (thread != null && status == Comment.Status.Live) reply(composer?.selectFirst("details.composer form[action=/comment]"), thread, id, viewer) else null,
            parentLink=parentLink,parentLabel=if(parentLink!=null)text(parentAnchor) else null,nextBranch=nextBranch,
            originalPoster=status==Comment.Status.Live&&meta?.select(".tag")?.any{ text(it)=="OP" }==true,loginReply=loginReply,
            sourceLink=sourcePath?.takeIf{thread==null||Routes.storyId(it)==thread},edit=edit)
    }

    /** Home's actual separate compact community section, never inferred from
     * the Home ranking or fetched in another request. */
    private fun communityStories(main:Element,path:String,viewer:Viewer?):List<CommunityStory> {
        if(path.substringBefore('?').substringBefore('#')!="/"||viewer==null)return emptyList()
        val section=main.select("details#from-communities").singleOrNull() ?: return emptyList()
        val rows=section.children().filter{it.tagName()=="ul"}.singleOrNull()?.children().orEmpty()
        return rows.filter{it.tagName()=="li"}.mapNotNull{row->
            val community=row.select("a.community-label[href]").singleOrNull() ?:return@mapNotNull null
            val communityPath=Routes.native(community.attr("href"),path)?.takeIf{Routes.isCommunity(it)&&it==it.substringBefore('?').substringBefore('#')} ?:return@mapNotNull null
            val headline=row.select("a.headline[href]").singleOrNull() ?:return@mapNotNull null
            val target=Routes.native(headline.attr("href"),path)?.takeIf{Routes.storyId(it)!=null&&it==it.substringBefore('?').substringBefore('#')} ?:return@mapNotNull null
            val label=text(community) ?:return@mapNotNull null
            val title=text(headline) ?:return@mapNotNull null
            val discussion=row.select("a.community-count[href]").singleOrNull()?.takeIf{Routes.native(it.attr("href"),path)=="$target#comments"}
            CommunityStory(label,communityPath,title,target,text(row.selectFirst("time")),count(discussion))
        }.distinctBy{Routes.storyId(it.path)}.take(100)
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
                main.selectFirst(".thread-tabs h2")?.text()?.let{Regex("^([0-9]+) comments?$").matchEntire(it)?.groupValues?.get(1)?.toIntOrNull()}, reply(composer?.selectFirst("form[action=/comment]"), id, id, viewer),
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
            text(p.selectFirst("h1 span"))?.let { name ->
                // The public profile template renders the optional bio paragraph
                // and website anchor as independent direct children. Never fold
                // the website into the bio, or treat a URL in bio text as a field.
                val bio=p.select(".bio").singleOrNull()
                val description=bio?.children()?.filter{it.tagName()=="p"}?.singleOrNull()?.wholeText()
                    ?.replace("\r\n","\n")?.replace('\r','\n')?.takeIf{it.isNotBlank()}
                val website=bio?.children()?.filter{it.tagName()=="a"&&it.hasAttr("href")}?.singleOrNull()
                    ?.attr("href")?.let(Routes::profileWebsite)
                Profile(name,description,avatar(p),website)
            }
        }
        val articles = main.select("article.story, article.comment")
        val items = articles.mapNotNull { if (it.hasClass("story")) story(it, path, viewer) else comment(it, path, viewer, null) }.distinctBy { it.id }
        val message = if (items.isEmpty()) notice(doc) else null
        if (items.isEmpty() && message == null && main.selectFirst("form.title-search") == null && articles.isEmpty())
            throw ProtocolException("This page has no recognizable stories or comments.")
        val title = text(main.selectFirst(".bar h1, h1.visually-hidden")) ?: text(doc.selectFirst("header .community-name"))
        val unread=if(Inbox.validUnreadPath(path)) Inbox.parse(html,path).ids else emptySet()
        return FeedPage(path, viewer, items, next, message, title, profile, unread,chatAvailable,communityStories(main,path,viewer))
    }

    /** Native structured text mirroring the site's CSS pre-wrap. TextNode.wholeText
     * is already decoded by Jsoup: never flatten, trim or insert spaces between
     * inline spans. Render the original line breaks, not markup or remote HTML. */
    fun rich(body: Element, current: String): List<RichBlock> {
        data class Context(val kind:RichBlock.Kind=RichBlock.Kind.Paragraph,val indent:Int=0,val quoteDepth:Int=0,val headingLevel:Int=0)
        data class Style(val bold:Boolean=false,val italic:Boolean=false,val code:Boolean=false,val url:String?=null)
        val blocked=setOf("script","style","iframe","object","embed","svg","button","form","input","textarea","template","noscript")
        val blocks=mutableListOf<RichBlock>()
        val inline=mutableListOf<RichSpan>()
        var active=Context()
        fun normalized(text:String)=text.replace("\r\n","\n").replace('\r','\n')
        fun flush() {
            if(inline.isNotEmpty())blocks+=RichBlock(inline.toList(),active.kind,active.indent,active.quoteDepth,active.headingLevel)
            inline.clear()
        }
        fun append(value:String,style:Style,context:Context) {
            if(value.isEmpty())return
            if(context!=active){flush();active=context}
            inline+=RichSpan(value,style.bold,style.italic,style.code,style.url)
        }
        fun codeText(node:Node,out:StringBuilder) {
            if(node is TextNode){out.append(normalized(node.wholeText));return}
            if(node !is Element||node.normalName() in blocked)return
            if(node.normalName()=="br"){out.append('\n');return}
            node.childNodes().forEach{codeText(it,out)}
        }
        fun walk(node:Node,style:Style=Style(),context:Context=Context()) {
            if(node is TextNode){append(normalized(node.wholeText),style,context);return}
            if(node !is Element)return
            val tag=node.normalName()
            if(tag in blocked)return
            if(tag=="br"){append("\n",style,context);return}
            if(tag=="hr"){flush();blocks+=RichBlock(emptyList(),RichBlock.Kind.Rule,context.indent,context.quoteDepth);return}
            if(tag=="pre") {
                flush();val value=StringBuilder().also{codeText(node,it)}.toString()
                if(value.isNotEmpty())blocks+=RichBlock(listOf(RichSpan(value,code=true)),RichBlock.Kind.Code,context.indent,context.quoteDepth)
                return
            }
            if(tag=="img"){node.attr("alt").takeIf(String::isNotBlank)?.let{append("[$it]",style.copy(italic=true),context)};return}
            val nextStyle=Style(style.bold||tag in setOf("b","strong"),style.italic||tag in setOf("i","em"),style.code||tag=="code",
                if(tag=="a")Routes.link(node.attr("href"),current)else style.url)
            val nextContext=when(tag) {
                "q","blockquote"->context.copy(kind=RichBlock.Kind.Quote,quoteDepth=(context.quoteDepth+1).coerceAtMost(8))
                "ul","ol"->context.copy(kind=RichBlock.Kind.List,indent=(context.indent+1).coerceAtMost(8))
                "li"->context.copy(kind=RichBlock.Kind.List,indent=context.indent.coerceAtLeast(1))
                "p","div"->context
                "h1","h2","h3","h4","h5","h6"->context.copy(kind=RichBlock.Kind.Heading,headingLevel=tag.last().digitToInt())
                else->null
            }
            if(nextContext!=null)flush()
            val childrenContext=nextContext?:context
            if(tag=="li") {
                val prefix=if(node.parent()?.normalName()=="ol")"${node.elementSiblingIndex()+1}. " else if(childrenContext.indent>1)"◦ " else "• "
                append(prefix,Style(),childrenContext)
            }
            node.childNodes().forEach {walk(it,nextStyle,childrenContext)}
            if(nextContext!=null)flush()
        }
        body.childNodes().forEach{walk(it)}
        flush()
        return blocks
    }
}
