package it.mz.client.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class ReactionContractTest {
    private val viewer=Viewer("fixture","synthetic",0)
    private fun header(name:String?)=if(name==null)"" else """<header><div class="tools"><a id="inbox" data-csrf="synthetic"></a><a class="login" href="/account"><span>$name</span><b data-balance>0</b></a></div></header>"""
    private fun icon(kind:VoteAction)="""<svg class="reaction-icon" aria-hidden="true" viewBox="0 0 16 16"><use href="/static/reactions.svg?v=3#${kind.value}"></use></svg>"""
    private fun count(kind:VoteAction,n:Int,mine:Boolean=false)="""<span role="img" ${if(mine)"class=\"mine\"" else ""} aria-label="${kind.reactionLabel}, $n${if(mine)", including yours" else ""}">${icon(kind)}$n</span>"""
    private fun form(id:Long,selected:VoteAction?=null,csrf:String="synthetic")="""<form method="post" action="/vote" data-inline><input name="csrf" value="$csrf"><input name="id" value="$id"><input name="next" value="/item/20"><details class="reaction-picker" name="reactions"><summary aria-label="React">React</summary><div class="reaction-options" role="group" aria-label="Comment reactions">${VoteAction.reactions.joinToString(""){"""<button name="action" value="${it.value}" aria-pressed="${it==selected}">${icon(it)}<span>${it.reactionLabel}</span><b>99</b></button>"""}}</div></details></form>"""
    private fun reaction(counts:String="",picker:String="")="""<div class="reactions">${if(counts.isEmpty())"" else """<span class="reaction-counts" role="group" aria-label="Reactions">$counts</span>"""}$picker</div>"""
    private fun comment(id:Long,controls:String,author:String="writer",child:String="",deleted:Boolean=false)="""<article class="comment" id="c$id"><div class="comment-row"><div class="score"><b>0</b></div><div class="comment-content"><div class="meta"><a class="author" href="/u/$author"><span>$author</span></a><a class="comment-time">now</a></div><div class="body${if(deleted)" deleted" else ""}">${if(deleted)"This comment was deleted" else "Synthetic comment"}</div></div><div class="comment-controls">$controls</div></div>$child</article>"""
    private fun page(name:String?,items:String,path:String="/item/20"):Page {
        val story=if(path.startsWith("/item/"))"""<section class="lead"><article class="story" id="i20"><div class="score"><b>2</b></div><div class="story-main"><a class="headline" href="/item/20">Story</a></div></article></section><div class="thread-tabs" data-thread="20"><h2>2 comments</h2></div>""" else ""
        return HtmlParser.page(header(name)+"<main id='main'>$story<section class='comments'>$items</section></main>",path)
    }
    private fun read(name:String?,controls:String,author:String="writer",deleted:Boolean=false):Comment=(page(name,comment(21,controls,author,deleted=deleted)) as ThreadPage).comments.single()

    @Test fun sixExactCountsAndSelectionAreSeparateFromPickerAndOtherReplies() {
        val full=VoteAction.reactions.mapIndexed{index,kind->count(kind,6-index,kind==VoteAction.Love)}.joinToString("")
        val nested=comment(22,reaction(count(VoteAction.Sad,12),form(22)))
        val thread=page("fixture",comment(21,reaction(full,form(21,VoteAction.Love)),child="<div class='branch'>$nested</div>")) as ThreadPage
        assertEquals(2,thread.comments.size)
        val parent=thread.comments[0];val child=thread.comments[1]
        assertEquals(VoteAction.reactions,parent.controls.reactions.map{it.action})
        assertEquals(listOf(6,5,4,3,2,1),parent.controls.reactions.map{it.count})
        assertEquals(VoteAction.Love,parent.controls.reactions.single{it.mine}.action)
        assertEquals(VoteAction.reactions.toSet(),parent.controls.reactionChoices)
        assertEquals(listOf(ReactionCount(VoteAction.Sad,12)),child.controls.reactions)
        assertEquals(VoteAction.reactions.toSet(),child.controls.reactionChoices)
        assertEquals(emptyList(),thread.story!!.controls.reactions)
        val feed=page("fixture",comment(21,reaction(full,form(21,VoteAction.Love))),"/comments") as FeedPage
        assertEquals(parent.controls.reactions,feed.items.single().controls.reactions)
    }

    @Test fun guestOwnExpiredDeletedAndMalformedPermissionsNeverInventActions() {
        val totals=count(VoteAction.Love,2)+count(VoteAction.Thanks,1)
        assertEquals(listOf(ReactionCount(VoteAction.Love,2),ReactionCount(VoteAction.Thanks,1)),read(null,reaction(totals)).controls.reactions)
        assertTrue(read(null,reaction(totals,form(21))).controls.reactionChoices.isEmpty())
        assertTrue(read("writer",reaction(totals,form(21))).controls.reactionChoices.isEmpty())
        assertEquals(2,read("fixture",reaction(totals)).controls.reactions.size)
        assertTrue(read("fixture",reaction(totals)).controls.reactionChoices.isEmpty())
        assertTrue(read("fixture",reaction(totals,form(21)),deleted=true).controls.reactions.isEmpty())
        for(picker in listOf(form(99),form(21,csrf="wrong"),form(21,selected=VoteAction.Sad),form(21).replace("value=\"sad\"","value=\"love\""))) {
            val controls=read("fixture",reaction(totals,picker)).controls
            assertEquals(2,controls.reactions.size);assertTrue(controls.reactionChoices.isEmpty())
        }
        val none=read("fixture",reaction(picker=form(21))).controls
        assertTrue(none.reactions.isEmpty());assertEquals(VoteAction.reactions.toSet(),none.reactionChoices)
    }

    @Test fun freeReactionUsesExactExistingPostAndNeverReplaysToggle():Unit=runBlocking {
        MockWebServer().use{server->
            val base=server.url("/");val client=MzClient(base,SiteCookieJar(base,MemorySessionStore().apply{write("__Host-mz-session=session; path=/; httponly")}))
            try {
                val fresh=read("fixture",reaction(count(VoteAction.Love,2,true),form(21,VoteAction.Love)))
                // Same current selection is a toggle/removal; another choice replaces it. No costs, new routes or automatic retry.
                for(kind in listOf(VoteAction.Love,VoteAction.Fun)) {
                    server.enqueue(MockResponse().setBody("<div data-result='reaction' data-balance='0'></div>"))
                    assertEquals("reaction",client.vote(viewer,fresh,kind,"/item/20"))
                    val request=server.takeRequest();assertEquals("POST",request.method);assertEquals("/vote",request.path);assertEquals("vote",request.getHeader("X-Fragment"))
                    val body=request.body.readUtf8();assertTrue(body.contains("id=21"));assertTrue(body.contains("csrf=synthetic"));assertTrue(body.contains("action=${kind.value}"));assertFalse(body.contains("cost="))
                }
                server.enqueue(MockResponse().setResponseCode(503))
                assertFailsWith<SiteException>{client.vote(viewer,fresh,VoteAction.Love,"/item/20")}
                assertEquals(3,server.requestCount);assertEquals("POST",server.takeRequest().method)
                assertFailsWith<ProtocolException>{client.vote(viewer,fresh.copy(controls=Controls()),VoteAction.Love,"/item/20")}
                assertFailsWith<ProtocolException>{client.vote(viewer,fresh.copy(author=Author("fixture")),VoteAction.Love,"/item/20")}
                assertEquals(3,server.requestCount)
            }finally{client.close()}
        }
    }
}
