package it.mz.client.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class CommentEditTest {
    private val viewer=Viewer("fixture","nonce",10)
    private val target=CommentEditTarget(21,"/item/20#c21")
    private fun header(actor:String="fixture")="""<header><div class="tools"><a id="inbox" data-csrf="nonce"></a><a class="login" href="/account"><span>$actor</span></a></div></header>"""
    private fun form(actor:String="fixture",id:Long=21,version:Long=2,csrf:String="nonce",back:String="/item/20#c21")="""${header(actor)}<main><form method="post" action="/edit" id="edit-comment"><input type="hidden" name="csrf" value="$csrf"><input type="hidden" name="id" value="$id"><input type="hidden" name="version" value="$version"><textarea name="text" maxlength="4000" required>First **bold**

Second &amp; third</textarea><section><div id="comment-preview" class="body">First <strong>bold</strong>

Second &amp; third</div></section><div class="stack"><div class="inline"><button>Save</button><a href="$back">Back to thread</a></div></div></form></main>"""
    private fun feed(owner:String="fixture",own:Boolean=true,href:String="/edit?id=21",body:String="<div class='body'>Original</div>",signedIn:Boolean=true)="""${if(signedIn)header()else ""}<main id="main"><article class="comment" id="c21" ${if(own)"data-own"else ""}><a class="source" href="/item/20">Story</a><div class="comment-row"><div class="comment-content"><div class="comment-heading"><div class="meta"><a class="author" href="/u/$owner"><span>$owner</span></a><span class="comment-links"><a class="comment-time">now</a><a href="$href">Edit</a></span></div></div>$body</div></div></article></main>"""
    @Test fun ownExactLinkRequiredAndRawFormVerified() {
        fun parsed(html:String)=((HtmlParser.page(html,"/comments") as FeedPage).items.single() as Comment).edit
        assertEquals(target,parsed(feed()))
        assertNull(parsed(feed(owner="other")));assertNull(parsed(feed(own=false)));assertNull(parsed(feed(href="/edit?id=22")))
        assertNull(parsed(feed(href="https://example.com/edit?id=21")));assertNull(parsed(feed(signedIn=false)))
        assertNull(parsed(feed(body="<div class='body deleted'>This comment was deleted</div>")))
        val parsed=HtmlParser.commentEditForm(form(),target,viewer.name)
        assertEquals("First **bold**\n\nSecond & third",parsed.text);assertEquals(2L,parsed.version);assertEquals("nonce",parsed.csrf)
        assertEquals("First bold\n\nSecond & third",parsed.savedPreview.single().plainText)
        assertFailsWith<SiteException>{HtmlParser.commentEditForm(form(actor="other"),target,viewer.name)}
        for(bad in listOf(form(id=22),form(version=-1),form(csrf="wrong"),form(back="/item/24#c21"),form().replace("id=\"edit-comment\"","id=\"story-edit\"")))assertFailsWith<ProtocolException>{HtmlParser.commentEditForm(bad,target,viewer.name)}
    }
    @Test fun editPostsExactFreshFieldsOneTimeAndNeverFollowsReceipt():Unit=runBlocking {
        MockWebServer().use { server->
            val base=server.url("/");val client=MzClient(base,SiteCookieJar(base,MemorySessionStore().apply{write("__Host-mz-session=session; path=/; httponly")}))
            try {
                server.enqueue(MockResponse().setBody(form()));val edit=client.openCommentEditor(viewer,target)
                assertEquals("/edit?id=21",server.takeRequest().path)
                server.enqueue(MockResponse().setResponseCode(303).addHeader("Location","/edit?id=21&saved=3"))
                client.saveCommentEdit(viewer,edit,"New *draft*\nnext")
                val post=server.takeRequest();assertEquals("/edit",post.path);assertEquals("POST",post.method)
                assertEquals("csrf=nonce&id=21&version=2&text=New%20*draft*%0Anext",post.body.readUtf8())
                assertEquals(2,server.requestCount)
                server.enqueue(MockResponse().setResponseCode(303).addHeader("Location","/edit?id=22&saved=3"))
                assertFailsWith<ProtocolException>{client.saveCommentEdit(viewer,edit,"Other")};server.takeRequest();assertEquals(3,server.requestCount)
                server.enqueue(MockResponse().setResponseCode(409).setBody("This draft is out of date."))
                assertEquals(409,assertFailsWith<SiteException>{client.saveCommentEdit(viewer,edit,"Other")}.status);server.takeRequest();assertEquals(4,server.requestCount)
                assertFailsWith<IllegalArgumentException>{client.saveCommentEdit(viewer.copy(name="other"),edit,"Other")};assertEquals(4,server.requestCount)
            }finally{client.close()}
        }
    }
    @Test fun localPreviewKeepsNewlinesFormattingAndNoExecutableLinks() {
        val blocks=CommentDraft.preview("**Bold** and _italic_ and `code`\n\n[site](https://example.com/x) <script>literal</script>\n- first\n  - nested\n> quote\n```go\nline one\nline two\n```")
        assertTrue(blocks[0].spans.any{it.bold&&it.text=="Bold"});assertTrue(blocks[0].spans.any{it.italic&&it.text=="italic"});assertTrue(blocks[0].spans.any{it.code&&it.text=="code"})
        assertTrue(blocks[0].plainText.contains("\n\nsite <script>literal</script>"));assertEquals("https://example.com/x",blocks[0].spans.single{it.url!=null}.url)
        assertEquals(listOf(RichBlock.Kind.List,RichBlock.Kind.List,RichBlock.Kind.Quote,RichBlock.Kind.Code),blocks.drop(1).map{it.kind})
        assertEquals("line one\nline two",blocks.last().plainText)
        assertTrue(CommentDraft.preview("[bad](javascript:alert(1))").flatMap{it.spans}.none{it.url!=null})
        assertTrue(CommentDraft.valid("👩‍💻\ntext"));assertFalse(CommentDraft.valid("x".repeat(4001)));assertFalse(CommentDraft.valid("bad\u202E"))
    }
}
