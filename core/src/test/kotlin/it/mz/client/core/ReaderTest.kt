package it.mz.client.core

import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assume.assumeTrue
import org.jsoup.Jsoup
import java.io.File
import kotlin.test.*

class ReaderTest {
    private val head = """<header><div class="tools"><a id="inbox" href="/replies" data-csrf="token"></a><a class="login" href="/account"><span>reader</span><b><span data-balance>12</span></b></a></div></header>"""
    private val story = """<article class="story" id="i20"><div class="score"><b>-2</b></div><div class="story-main"><a class="headline" href="https://example.test/article">Synthetic &amp; story</a><div class="meta"><a href="/u/reader">reader</a><a title="date">2h</a><a class="tag" href="/s/example">example</a></div><a class="discussion" href="/item/20#c21" aria-label="3 comments">3</a></div></article>"""
    @Test fun feed() {
        val page = HtmlParser.page("$head<main id='main'>$story</main>", "/") as FeedPage
        val s = page.items.single() as Story
        assertEquals(20L,s.id); assertEquals("Synthetic & story",s.title); assertEquals(-2,s.score)
        assertEquals("https://example.test/article",s.external); assertEquals(3,s.commentCount)
        assertEquals("reader",page.viewer?.name); assertEquals("/s/example",s.community)
    }
    @Test fun routes() {
        assertEquals("/item/20#c21", Routes.native("/item/20#c21"))
        assertEquals(21L, Routes.commentAnchor("/item/20#c21"))
        assertNull(Routes.native("https://example.test/item/20"))
        assertNull(Routes.native("/logout"))
        assertNull(Routes.link("javascript:alert(1)"))
        assertNull(Routes.link("https://user:pass@example.test"))
        assertEquals("/search?q=a%20%26%20b",Routes.search("a & b"))
    }
    @Test fun nativeRichText() {
        val blocks = HtmlParser.rich(Jsoup.parseBodyFragment("<p>Plain <strong>bold</strong> <a href='https://example.test'>link</a><a href='javascript:alert(1)'>unsafe</a></p>").body(),"/")
        val spans = blocks.flatMap { it.spans }
        assertTrue(spans.any { it.text.contains("bold") && it.bold })
        assertTrue(spans.any { it.url == "https://example.test/" })
        assertFalse(spans.any { it.url?.startsWith("javascript") == true })
    }
    @Test fun cookieRotationDoesNotUndoLogout() {
        MockWebServer().use { server ->
            val base=server.url("/")
            val original=Cookie.parse(base,"__Host-mz-session=old; path=/; httponly")!!
            val newer=Cookie.parse(base,"__Host-mz-session=new; path=/; httponly")!!
            val store=MemorySessionStore().apply{write(original.toString())}
            val foreground=SiteCookieJar(base,store)
            val oldRequest = foreground.snapshot(base)
            assertTrue(store.compareAndSwap(original.toString(),newer.toString()))
            assertEquals(newer.value,foreground.loadForRequest(base).single().value)
            foreground.acceptResponse(base,listOf(original),oldRequest.expected)
            assertEquals(newer.value,foreground.loadForRequest(base).single().value)
            foreground.clear()
            foreground.acceptResponse(base,listOf(newer),oldRequest.expected)
            assertNull(store.read())
            assertFalse(store.compareAndSwap(newer.toString(),original.toString()))
        }
    }
    @Test fun redirectNeverRequestsOtherOrigin() = runBlocking {
        MockWebServer().use { server ->
            val base=server.url("/")
            val client=MzClient(base,SiteCookieJar(base,MemorySessionStore()))
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location","https://example.test/"))
            assertFailsWith<ProtocolException>{client.load("/")}
            assertEquals(1,server.requestCount)
        }
    }
    @Test fun publicCapturedCompatibility() {
        val dir=System.getenv("MZ_LIVE_FIXTURE_DIR")
        assumeTrue(dir!=null)
        val root=File(dir!!)
        val home=HtmlParser.page(File(root,"home.html").readText(),"/") as FeedPage
        assertTrue(home.items.size>=10)
        val thread=HtmlParser.page(File(root,"thread.html").readText(),"/item/13032") as ThreadPage
        assertEquals(13032L,thread.id)
        assertTrue(thread.comments.isNotEmpty())
        val communities=HtmlParser.page(File(root,"communities.html").readText(),"/communities") as DirectoryPage
        assertTrue(communities.communities.isNotEmpty())
        println("Public captured pages: ${home.items.size} stories; ${thread.comments.size} comments; ${communities.communities.size} communities")
    }
    @Test fun headerUsesOnlyActualSignedInMetadata() {
        val html="""<header><nav><div class="tabs"><details class="community-menu"><div class="subscriptions">
            <a href="/s/alpha">s/alpha</a><a href="/s/alpha">duplicate</a><a href="https://other.invalid/s/secret">foreign</a>
            <a href="/submit">write</a><a href="/s/alpha?token=bad">query</a><a href="/s/beta">s/beta</a>
            </div></details></div><div class="tools"><a id="inbox" href="/replies" data-csrf="synthetic" class="unread"></a>
            <a class="login" href="/account"><span>fixture</span><b data-balance>1234567</b></a></div></nav></header>""".trimIndent()
        val viewer=HtmlParser.viewer(html)!!
        assertEquals("fixture",viewer.name);assertEquals(1234567,viewer.balance);assertTrue(viewer.unreadReplies)
        assertEquals(listOf(HeaderCommunity("s/alpha","/s/alpha"),HeaderCommunity("s/beta","/s/beta")),viewer.subscriptions)
        assertFalse(HtmlParser.viewer(html.replace("class=\"unread\"", ""))!!.unreadReplies)
        assertNull(HtmlParser.viewer(html.replace("href=\"/account\"", "href=\"/login\"")))
    }

    @Test fun feedControlsRetainActualDirectionReportAndLoginGates() {
        fun form(action:String,csrf:String="token",id:Long=20,disabled:Boolean=false)="""<form method="post" action="/vote"><input name="id" value="$id"><input name="csrf" value="$csrf"><button name="action" value="$action" ${if(disabled)"disabled" else ""}>action</button></form>"""
        fun page(header:String,score:String,actions:String):Controls {
            val body="""<article class="story" id="i20"><div class="score $score"><b>3</b>${if(score=="down")form("undo") else ""}</div>
                <div class="story-main"><a class="headline" href="/item/20">Story</a><div class="meta">$actions</div></div></article>"""
            return ((HtmlParser.page("$header<main id='main'>$body</main>","/") as FeedPage).items.single() as Story).controls
        }
        val valid=page(head,"down",form("report")+"<div class='save-share'>${form("save")}</div>")
        assertEquals(VoteAction.Down,valid.voted);assertTrue(valid.undo);assertTrue(valid.canReport);assertTrue(valid.canSave)
        val denied=page(head,"up down",form("report",csrf="wrong")+form("report",id=21)+form("report",disabled=true))
        assertNull(denied.voted);assertFalse(denied.canReport);assertFalse(denied.undo);assertFalse(denied.loginSave)
        val guestScore="""<a href="/login?next=%2F" aria-label="Log in to upvote">up</a><a href="https://foreign.invalid/login" aria-label="Log in to downvote">down</a>"""
        val guestBody="""<article class="story" id="i20"><div class="score">$guestScore<b>3</b></div><div class="story-main"><a class="headline" href="/item/20">Story</a></div><div class="save-share"><a class="bookmark" href="/login?next=%2F" aria-label="Log in to save">Save</a></div></article>"""
        val guest=((HtmlParser.page("<main id='main'>$guestBody</main>","/") as FeedPage).items.single() as Story).controls
        assertTrue(guest.loginUp);assertFalse(guest.loginDown);assertTrue(guest.loginSave);assertFalse(guest.up);assertFalse(guest.canSave);assertFalse(guest.canReport)
    }

}
