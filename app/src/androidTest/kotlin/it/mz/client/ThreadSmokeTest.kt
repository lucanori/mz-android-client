package it.mz.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalDensity
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThreadSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val viewer=Viewer("fixture","synthetic",12)
    private val author=Author("fixture","/u/fixture",PixelAvatar(List(256){0xff8877bb.toInt()}))
    private val text="First line\nsecond line\n\nFourth line"
    private val story=Story(20,"A synthetic detailed article",3,author,"2h","/item/20",null,null,null,null,false,Controls(up=true,canSave=true))
    private fun c(id:Long,parent:Long?,depth:Int,body:String,controls:Controls=Controls()):Comment=Comment(id,1,author,"now","/item/20#c$id",parent,depth,
        listOf(RichBlock(listOf(RichSpan(body)))),null,Comment.Status.Live,controls,CommentTarget(20,id),parentLink=parent?.let{"/item/20#c$it"},parentLabel=parent?.let{"fixture"},nextBranch=if(id==22L)"/item/20#c23" else null)
    private fun page(user:Viewer?=viewer)=ThreadPage("/item/20",user,20,story,listOf(RichBlock(listOf(RichSpan("First line\nsecond line\n\n"),RichSpan("Fourth",bold=true),RichSpan(" line")))),
        listOf(c(21,null,0,"Parent body"),c(22,21,1,"Nested child body"),c(23,null,0,"Another branch")),3,if(user!=null)CommentTarget(20,20) else null,false,null)
    private fun layout(node:SemanticsNodeInteraction):TextLayoutResult {
        val results=mutableListOf<TextLayoutResult>();node.performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(results)};return results.single()
    }
    @Test fun mobileArticleTypographyAndLiteralNewlinesAtThreeWidths() {
        val thread=page();var width by mutableIntStateOf(360);var theme by mutableStateOf(ThemeMode.Light);var fontScale by mutableFloatStateOf(1f)
        compose.setContent {
            val density=LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density,fontScale)) {
                MzTheme(theme){Box(Modifier.requiredWidth(width.dp)){PageContent(thread,ReaderState(path=thread.path,page=thread,viewer=thread.viewer),more={},navigate={},link={},action={_,_->},reply={},login={},share={},markRead={})}}
            }
        }
        for(scale in listOf(1f,.9f)) for(px in listOf(360,412,430)) {
            compose.runOnIdle{width=px;fontScale=scale}
            val row=compose.onNodeWithTag("thread-story-row").getUnclippedBoundsInRoot()
            val score=compose.onNodeWithTag("feed-score-20").getUnclippedBoundsInRoot()
            val title=layout(compose.onNodeWithTag("thread-title"))
            val body=compose.onNodeWithTag("thread-body").getUnclippedBoundsInRoot()
            val rendered=layout(compose.onNodeWithText(text,useUnmergedTree=true))
            assertEquals(36f,(score.right-score.left).value,1f)
            assertEquals(18f,title.layoutInput.style.fontSize.value,.1f);assertEquals(24f,title.layoutInput.style.lineHeight.value,.1f)
            assertEquals(16f,rendered.layoutInput.style.fontSize.value,.1f);assertEquals(24f,rendered.layoutInput.style.lineHeight.value,.1f)
            assertEquals(scale,rendered.layoutInput.density.fontScale,.01f)
            val expectedLinePx=24f*scale*rendered.layoutInput.density.density
            assertEquals(expectedLinePx,rendered.getLineTop(2)-rendered.getLineTop(1),2f)
            assertEquals(text,rendered.layoutInput.text.text);assertEquals(4,rendered.lineCount)
            assertEquals(px.toFloat()-24f,(body.right-body.left).value,2f)
            assertTrue(body.top.value>=row.bottom.value-1f)
            val share=compose.onNodeWithTag("thread-share-20").getUnclippedBoundsInRoot()
            val bookmark=compose.onNodeWithTag("feed-bookmark-20").getUnclippedBoundsInRoot()
            assertEquals(share.top.value,bookmark.top.value,1f)
            assertTrue(bookmark.right.value<=share.left.value+1f)
            compose.onNodeWithText("3 comments").assertExists()
            compose.onNodeWithText("Thread").assertIsSelected()
        }
        compose.runOnIdle{theme=ThemeMode.Dark;width=360;fontScale=1f}
        assertEquals(4,layout(compose.onNodeWithText(text,useUnmergedTree=true)).lineCount)
    }

    @Test fun inlineComposerKeepsDraftAndRequiresExplicitPaidReview() {
        var thread by mutableStateOf(page());var draft by mutableStateOf("");var review by mutableStateOf<String?>(null)
        val submissions=mutableListOf<String>();var logins=0
        compose.setContent { MzTheme{
            PageContent(thread,ReaderState(path=thread.path,page=thread,viewer=thread.viewer),more={},navigate={},link={},action={_,_->},reply={},login={logins++},share={},markRead={},
                rootDraft=draft,onRootDraft={draft=it},reviewRoot={target,value->assertEquals(CommentTarget(20,20),target);review=value})
            review?.let{initial->CommentDialog(false,false,null,"fixture",onDismiss={review=null},onSubmit={submissions+=it;review=null},initialDraft=initial,onDraftChanged={draft=it})}
        } }
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-comment-field"))
        val field=compose.onNodeWithTag("thread-comment-field").getUnclippedBoundsInRoot()
        assertTrue("Compact three-line native composer",(field.bottom-field.top).value in 80f..99f)
        compose.onNodeWithTag("thread-comment-field").performTextInput("My synthetic draft\nwith newline")
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-review-comment"))
        compose.onNodeWithTag("thread-review-comment").performClick()
        compose.onNodeWithTag("comment-dialog-field").assertTextContains("My synthetic draft\nwith newline")
        compose.runOnIdle{assertTrue(submissions.isEmpty())}
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("thread-comment-field").assertTextContains("My synthetic draft\nwith newline")
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-review-comment"))
        compose.onNodeWithTag("thread-review-comment").performClick()
        compose.onNodeWithTag("comment-confirm").performClick()
        compose.runOnIdle{assertEquals(listOf("My synthetic draft\nwith newline"),submissions);thread=page(null)}
        compose.onNodeWithTag("thread-comment-field").assertIsNotEnabled()
        compose.onNodeWithTag("thread-review-comment").assertDoesNotExist()
        compose.onNodeWithTag("thread-login-comment").performClick()
        compose.runOnIdle{assertEquals(1,logins);assertEquals(1,submissions.size)}
    }

    @Test fun dividersSeparateVisibleRootConversationsNotNestedReplies() {
        val first=c(21,null,0,"Parent body")
        val child=c(22,21,1,"First nested reply")
        val deeper=c(24,22,2,"Deeper reply")
        val sibling=c(25,21,1,"Second nested reply")
        val other=c(23,null,0,"Independent root")
        var thread by mutableStateOf(page().copy(comments=listOf(first,child,deeper,sibling,other),count=5))
        var path by mutableStateOf(thread.path)
        compose.setContent{MzTheme{PageContent(thread,ReaderState(path=path,page=thread,viewer=viewer),more={},navigate={},link={},action={_,_->},reply={},login={},share={},markRead={})}}
        val list=compose.onNodeWithTag("reader-list")
        fun scroll(id:Long)=list.performScrollToNode(hasTestTag("thread-comment-$id"))
        fun divider(id:Long)=compose.onNodeWithTag("thread-group-divider-$id")
        for(id in listOf(21L,22L,24L)) {
            scroll(id)
            compose.onNodeWithTag("thread-comment-$id").assertExists()
            divider(id).assertDoesNotExist()
        }
        list.performScrollToNode(hasTestTag("thread-group-divider-25"))
        divider(25).assertIsDisplayed()
        scroll(23);divider(23).assertDoesNotExist()
        scroll(21);compose.onNodeWithTag("thread-fold-21").performClick()
        list.performScrollToNode(hasTestTag("thread-group-divider-21"))
        divider(21).assertIsDisplayed()
        for(id in listOf(22L,24L,25L))compose.onNodeWithTag("thread-comment-$id").assertDoesNotExist()
        scroll(21);compose.onNodeWithTag("thread-fold-21").performClick()
        list.performScrollToNode(hasTestTag("thread-group-divider-25"));divider(25).assertIsDisplayed()
        scroll(21);divider(21).assertDoesNotExist()
        compose.runOnIdle {
            path="/item/20?show=new"
            thread=thread.copy(comments=listOf(sibling.copy(parent=null,depth=0),deeper.copy(parent=null,depth=0),other))
        }
        list.performScrollToNode(hasTestTag("thread-group-divider-25"));divider(25).assertIsDisplayed()
        list.performScrollToNode(hasTestTag("thread-group-divider-24"));divider(24).assertIsDisplayed()
        scroll(23);divider(23).assertDoesNotExist()
    }

    @Test fun nestedThreadActualParentNextBranchTabsAndCollapseRemainNavigable() {
        val thread=page();var path by mutableStateOf("/item/20#comments")
        val links=mutableListOf<String>();val navigations=mutableListOf<String>()
        compose.setContent{MzTheme{PageContent(thread,ReaderState(path=path,page=thread,viewer=viewer),more={},navigate={navigations+=it;path=it},link={links+=it;path=it},action={_,_->},reply={},login={},share={},markRead={})}}
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-comment-22"))
        compose.onNodeWithText("Nested child body").assertIsDisplayed()
        compose.onNodeWithContentDescription("Go to parent comment").performClick()
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-comment-21"))
        compose.onNodeWithTag("thread-fold-21").performClick()
        compose.onNodeWithText("Nested child body").assertDoesNotExist()
        compose.onNodeWithTag("thread-fold-21").performClick()
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-comment-22"))
        compose.onNodeWithContentDescription("Next branch").performClick()
        compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("thread-tabs"))
        compose.onNodeWithText("Newest").performClick()
        compose.onNodeWithText("Newest").assertIsSelected()
        compose.runOnIdle{assertEquals(listOf("/item/20#c21","/item/20#c23"),links);assertEquals(listOf("/item/20?show=new#comments"),navigations)}
    }
}
