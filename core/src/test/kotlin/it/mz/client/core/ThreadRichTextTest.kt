package it.mz.client.core

import org.jsoup.Jsoup
import kotlin.test.*

class ThreadRichTextTest {
    private fun rich(html:String)=HtmlParser.rich(Jsoup.parseBodyFragment(html).body(),"/item/20")

    @Test fun literalLineBreaksAndSpacesAcrossInlineFormattingArePreserved() {
        val html="First line\r\nsecond <strong>bold</strong>\n\n<a href='https://example.test/'>linked words</a>  end<br>last\n"+
            "<em>italics</em> <code>inline  code</code> <a href='javascript:alert(1)'>unsafe link</a><script>hidden</script><form>hidden form</form>"
        val blocks=rich(html)
        assertEquals(1,blocks.size)
        assertEquals("First line\nsecond bold\n\nlinked words  end\nlast\nitalics inline  code unsafe link",blocks.single().plainText)
        val spans=blocks.single().spans
        assertTrue(spans.any{it.bold&&it.text=="bold"})
        assertTrue(spans.any{it.italic&&it.text=="italics"})
        assertTrue(spans.any{it.code&&it.text=="inline  code"})
        assertTrue(spans.any{it.url=="https://example.test/"&&it.text=="linked words"})
        assertTrue(spans.any{it.text=="unsafe link"&&it.url==null})
        assertFalse(blocks.single().plainText.contains("hidden"))
        assertEquals("\n\n",rich("\n\n").single().plainText)
    }

    @Test fun upstreamQuoteNestedListHeadingCodeRuleAndParagraphBoundariesRemainStructured() {
        val html="Before\n\n<q>Quote <em>em</em></q>\nAfter<ol><li>one<ul><li>nested</li></ul></li>\n<li>two</li></ol>"+
            "<blockquote><p>outer</p><blockquote><p>inner</p></blockquote></blockquote>"+
            "<pre><code>line 1\n  line 2<script>hidden</script><br>line 3</code></pre><h2>Heading</h2><hr><p>ending</p>"
        val blocks=rich(html)
        assertEquals("Before\n\n",blocks[0].plainText)
        assertEquals(RichBlock.Kind.Quote,blocks[1].kind);assertEquals("Quote em",blocks[1].plainText);assertEquals(1,blocks[1].quoteDepth)
        assertEquals("\nAfter",blocks[2].plainText)
        assertEquals(listOf("1. one","◦ nested","\n","2. two"),blocks.filter{it.kind==RichBlock.Kind.List}.map{it.plainText})
        assertEquals(2,blocks.single{it.plainText=="◦ nested"}.indent)
        assertEquals(1,blocks.single{it.plainText=="outer"}.quoteDepth);assertEquals(2,blocks.single{it.plainText=="inner"}.quoteDepth)
        val code=blocks.single{it.kind==RichBlock.Kind.Code};assertEquals("line 1\n  line 2\nline 3",code.plainText);assertTrue(code.spans.single().code)
        val heading=blocks.single{it.kind==RichBlock.Kind.Heading};assertEquals(2,heading.headingLevel);assertEquals("Heading",heading.plainText)
        assertTrue(blocks.any{it.kind==RichBlock.Kind.Rule});assertEquals("ending",blocks.last().plainText)
        assertEquals(listOf("one","two"),rich("<p>one</p><p>two</p>").map{it.plainText})
    }

    private fun header(signedIn:Boolean)=if(signedIn)"""<header><div class="tools"><a id="inbox" href="/replies" data-csrf="synthetic"></a><a class="login" href="/account"><span>fixture</span><b data-balance>12</b></a></div></header>""" else ""
    private fun form(parent:Long,token:String="synthetic")="""<form method="post" action="/comment"><input name="root" value="20"><input name="parent" value="$parent"><input name="csrf" value="$token"><input name="comment_policy" value="1"><textarea name="text"></textarea><button name="byline" value="named">Comment</button></form>"""
    private fun comment(id:Long,body:String,meta:String="",controls:String="",child:String="")="""<article class="comment" id="c$id"><div class="comment-row"><div class="score"><b>2</b></div><div class="comment-content"><div class="comment-heading"><div class="meta"><a class="author" href="/u/fixture"><span>fixture</span></a><a class="comment-time">now</a>$meta</div></div><div class="body">$body</div></div><div class="comment-controls">$controls</div></div>$child</article>"""
    private fun page(signedIn:Boolean,items:String):ThreadPage {
        val html=header(signedIn)+"""<main id="main"><section class="lead"><article class="story" id="i20"><div class="score"><b>2</b></div><div class="story-main"><a class="headline" href="/item/20">Story</a></div></article><div class="body">First line

Second <strong>paragraph</strong></div></section><div class="bar thread-tabs" data-thread="20"><h2>2 comments</h2></div><div class="thread-compose">${if(signedIn)form(20) else ""}</div><section class="comments">$items</section></main>"""
        return HtmlParser.page(html,"/item/20") as ThreadPage
    }
    @Test fun actualThreadCountSiblingReplyFormAndSameThreadBranchLinks() {
        val child=comment(22,"Child\n\nwith line break","""<a class="parent-link" href="/item/20#c21">fixture</a><a aria-label="Next branch" href="#c23">next</a><span class="tag">OP</span>""", "<details class='composer'>${form(22)}</details>")
        val parent=comment(21,"A parent","""<a class="parent-link" href="/item/999#c99">foreign</a><a aria-label="Next branch" href="https://other.invalid/item/20#c22">foreign</a>""", "<details class='composer'>${form(21,"bad-token")}</details>","<div class='branch'>$child</div>")
        val thread=page(true,parent)
        assertEquals(2,thread.count);assertEquals(CommentTarget(20,20),thread.reply)
        assertEquals("First line\n\nSecond paragraph",thread.body.single().plainText)
        val first=thread.comments[0];val nested=thread.comments[1]
        assertNull(first.reply);assertNull(first.parentLink);assertNull(first.nextBranch)
        assertEquals(21L,nested.parent);assertEquals(1,nested.depth);assertEquals("/item/20#c21",nested.parentLink);assertEquals("fixture",nested.parentLabel)
        assertEquals("/item/20#c23",nested.nextBranch);assertTrue(nested.originalPoster);assertEquals(CommentTarget(20,22),nested.reply)
        assertEquals("Child\n\nwith line break",nested.body.single().plainText)
        val guest=page(false,comment(21,"Guest view",controls="<details class='composer'><a href='/login?next=%2Fitem%2F20'>Log in to reply</a></details>"))
        assertTrue(guest.comments.single().loginReply);assertNull(guest.comments.single().reply);assertNull(guest.reply)
        assertFalse(page(false,comment(21,"Guest view",controls="<details class='composer'><a href='https://foreign.invalid/login'>Log in to reply</a></details>")).comments.single().loginReply)
    }
}
