package it.mz.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeedSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val author=Author("fixture","/u/fixture",PixelAvatar(List(256){0xff8877bb.toInt()}))
    private fun story(id:Long=1,title:String="Short synthetic story",controls:Controls=Controls(up=true,downCost=3,canSave=true,canReport=true),
        external:String?=null,domain:String?=null,pinned:Boolean=false,count:Int?=4,community:String?=null,author:Author=this.author)=
        Story(id,title,2,author,"2h","/item/$id",external,domain,count,community,pinned,controls)
    private fun page(items:List<Item>,path:String="/",next:String?=null)=FeedPage(path,null,items,next,null,"Top")
    private fun layout(tag:String):TextLayoutResult {
        val results=mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag,useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(results)}
        return results.single()
    }
    private fun clickCharacter(tag:String,text:String) {
        val result=layout(tag);val index=result.layoutInput.text.text.indexOf(text)
        assertTrue("Missing inline link $text",index>=0)
        val bounds=result.getBoundingBox(index+1.coerceAtMost(text.lastIndex))
        compose.onNodeWithTag(tag,useUnmergedTree=true).performTouchInput{click(Offset(bounds.center.x,bounds.center.y))}
    }

    @Test fun feedGeometryTypographyAndLongTitleAtPhoneWidths() {
        val short=story()
        val long=story(2,"A long synthetic headline which must wrap naturally and remain readable instead of hiding the important parts of the story",pinned=true,
            external="https://example.test/article",domain="example.test",count=1234567,community="/s/synthetic-community",author=author.copy(name="fixturelongname16",moderator=true))
        var width by mutableIntStateOf(360);var theme by mutableStateOf(ThemeMode.Light)
        val feed=page(listOf(short,long))
        compose.setContent { MzTheme(theme) { Box(Modifier.requiredWidth(width.dp)){PageContent(feed,ReaderState(page=feed),more={},navigate={},link={},action={_,_->},reply={},login={},share={},markRead={})} } }
        // Web's hidden Top heading is not a second visible title above the list.
        compose.onNodeWithText("Top").assertDoesNotExist()
        for(px in listOf(360,412,430)) {
            compose.runOnIdle{width=px}
            val row=compose.onNodeWithTag("feed-story-1").getUnclippedBoundsInRoot()
            val score=compose.onNodeWithTag("feed-score-1").getUnclippedBoundsInRoot()
            val body=compose.onNodeWithTag("feed-content-1").getUnclippedBoundsInRoot()
            val discussion=compose.onNodeWithTag("feed-discussion-1").getUnclippedBoundsInRoot()
            val bookmark=compose.onNodeWithTag("feed-bookmark-1").getUnclippedBoundsInRoot()
            val longRow=compose.onNodeWithTag("feed-story-2").getUnclippedBoundsInRoot()
            assertEquals(px.toFloat(),(row.right-row.left).value,1f)
            assertTrue("Compact short row ${(row.bottom-row.top).value}dp",(row.bottom-row.top).value in 76f..96f)
            assertEquals(36f,(score.right-score.left).value,1f)
            assertTrue(body.left.value>=score.right.value-1f)
            assertTrue(body.right.value<=discussion.left.value+1f)
            assertTrue(discussion.right.value<=bookmark.left.value+1f)
            assertTrue(bookmark.right.value<=row.right.value+1f)
            val discussionIcon=compose.onNodeWithTag("feed-discussion-icon-1",useUnmergedTree=true).getUnclippedBoundsInRoot()
            val bookmarkIcon=compose.onNodeWithTag("feed-bookmark-icon-1",useUnmergedTree=true).getUnclippedBoundsInRoot()
            assertEquals("Bookmark and discussion glyphs share the same top",discussionIcon.top.value,bookmarkIcon.top.value,1f)
            assertEquals(16f,(bookmarkIcon.bottom-bookmarkIcon.top).value,1f)
            assertTrue((bookmark.bottom-bookmark.top).value>=43f)
            assertTrue((discussion.bottom-discussion.top).value>=43f)
            assertTrue((longRow.bottom-longRow.top).value>(row.bottom-row.top).value)
            val shortLayout=layout("feed-title-1")
            val longLayout=layout("feed-title-2")
            assertEquals(14f,shortLayout.layoutInput.style.fontSize.value,.1f)
            assertEquals(19f,shortLayout.layoutInput.style.lineHeight.value,.1f)
            assertTrue(longLayout.lineCount>1);assertFalse(longLayout.hasVisualOverflow)
            compose.onNodeWithContentDescription("1234567 comments").assertExists()
        }
        compose.runOnIdle{theme=ThemeMode.Dark;width=360}
        assertEquals(14f,layout("feed-title-1").layoutInput.style.fontSize.value,.1f)
        assertFalse(layout("feed-title-2").hasVisualOverflow)
    }

    @Test fun actualFeedTargetsAreDistinctAndPreserveActions() {
        val item=story(title="Synthetic external story",external="https://example.test/article",domain="example.test",community="/s/synthetic")
        val urls=mutableListOf<String>();val external=mutableListOf<String>();val shares=mutableListOf<String>();val actions=mutableListOf<VoteAction>();var more=0;var login=0
        var feed by mutableStateOf(page(listOf(item),next="/?before=20"));var enabled by mutableStateOf(true)
        compose.setContent{MzTheme{PageContent(feed,ReaderState(page=feed,working=!enabled),more={more++},navigate={},link={urls+=it},action={it,vote->assertEquals(item.id,it.id);actions+=vote},reply={},login={login++},share={shares+=it},markRead={},openExternal={external+=it})}}
        clickCharacter("feed-title-1","Synthetic")
        clickCharacter("feed-title-1","example.test")
        compose.onNodeWithTag("feed-discussion-1").performTouchInput{click(center)}
        compose.onNodeWithText("fixture").performClick()
        compose.onNodeWithText("s/synthetic").performClick()
        compose.onNodeWithContentDescription("Upvote").performTouchInput{click(center)}
        compose.onNodeWithContentDescription("Downvote").performTouchInput{click(center)}
        compose.onNodeWithTag("feed-bookmark-1").performTouchInput{click(center)}
        compose.onNodeWithContentDescription("Report on website").performClick()
        compose.onNodeWithTag("feed-more-1").performClick();compose.onNodeWithText("Share").performClick()
        compose.onNodeWithText("More →").performClick()
        compose.runOnIdle {
            assertEquals(listOf("/item/1","https://example.test/article","/item/1","/u/fixture","/s/synthetic"),urls)
            assertEquals(listOf(VoteAction.Up,VoteAction.Down,VoteAction.Save),actions)
            assertEquals(listOf(Routes.SITE+"/item/1"),external);assertEquals(listOf(Routes.SITE+"/item/1"),shares);assertEquals(1,more);assertEquals(0,login)
            enabled=false
        }
        compose.onNodeWithContentDescription("Upvote").assertIsNotEnabled()
        compose.onNodeWithTag("feed-bookmark-1").assertIsNotEnabled()
        compose.runOnIdle {
            enabled=true;feed=page(listOf(item.copy(controls=Controls(undo=true,voted=VoteAction.Down,canSave=true,saved=true))))
        }
        compose.onNodeWithContentDescription("Undo vote").performTouchInput{click(center)}
        compose.onNodeWithContentDescription("Remove bookmark").performClick()
        compose.onNodeWithContentDescription("Report on website").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(listOf(VoteAction.Up,VoteAction.Down,VoteAction.Save,VoteAction.Undo,VoteAction.Save),actions)
            feed=page(listOf(item.copy(controls=Controls(loginUp=true,loginDown=true,loginSave=true))))
        }
        compose.onNodeWithContentDescription("Log in to upvote").performClick()
        compose.onNodeWithContentDescription("Log in to downvote").performClick()
        compose.onNodeWithContentDescription("Log in to save").performClick()
        compose.runOnIdle {assertEquals(3,login);assertEquals(5,actions.size);assertEquals(1,external.size)}
    }

    @Test fun commentsFeedKeepsSourceBodyAndCompactActions() {
        val comment=Comment(3,7,author,"now","/item/1#c3",null,0,listOf(RichBlock(listOf(RichSpan("Synthetic comment body")))),
            "Synthetic discussion",Comment.Status.Live,Controls(up=true,canSave=true),null)
        val links=mutableListOf<String>();val shares=mutableListOf<String>();val actions=mutableListOf<VoteAction>()
        val feed=page(listOf(comment),"/comments")
        compose.setContent { MzTheme{PageContent(feed,ReaderState(path=feed.path,page=feed),more={},navigate={},link={links+=it},action={_,vote->actions+=vote},reply={},login={},share={shares+=it},markRead={})} }
        compose.onNodeWithText("Synthetic discussion").assertIsDisplayed().performClick()
        compose.onNodeWithText("Synthetic comment body").assertIsDisplayed()
        compose.onNodeWithContentDescription("Comment context").performClick()
        compose.onNodeWithTag("feed-bookmark-3").performClick()
        compose.onNodeWithTag("feed-more-3").performClick();compose.onNodeWithText("Share").performClick()
        compose.runOnIdle {assertEquals(listOf("/item/1#c3","/item/1#c3"),links);assertEquals(listOf(VoteAction.Save),actions);assertEquals(listOf(Routes.SITE+"/item/1#c3"),shares)}
    }
}
