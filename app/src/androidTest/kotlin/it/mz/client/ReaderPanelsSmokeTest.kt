package it.mz.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import android.content.res.Configuration
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextAlign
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
class ReaderPanelsSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val viewer=Viewer("fixture","synthetic",0,subscriptions=listOf(HeaderCommunity("s/fixture","/s/fixture")))
    private val story=Story(20,"Home ranked story",1,Author("fixture"),"2h","/item/20",null,null,1,null,false,Controls())
    @Test fun nativeSearchDirectoryGeometryAndActualNavigationAtPhoneWidths() {
        var width by mutableIntStateOf(360)
        var page:Page by mutableStateOf(FeedPage("/search",viewer,emptyList(),null,null,"Search"))
        val paths=mutableListOf<String>();val links=mutableListOf<String>()
        compose.setContent{MzTheme{Box(Modifier.requiredWidth(width.dp)){key(page.path){PageContent(page,ReaderState(path=page.path,page=page,viewer=viewer),more={},navigate={paths+=it},link={links+=it},action={_,_->},reply={},login={},share={},markRead={})}}}}
        for(px in listOf(360,412,430)){
            compose.runOnIdle{width=px}
            val row=compose.onNodeWithTag("reader-search-form").getUnclippedBoundsInRoot()
            val field=compose.onNodeWithTag("reader-search-field").getUnclippedBoundsInRoot()
            val button=compose.onNodeWithTag("reader-search-submit").getUnclippedBoundsInRoot()
            assertEquals(px.toFloat(),(row.right-row.left).value,1f)
            assertTrue((field.bottom-field.top).value in 43f..52f)
            assertTrue((button.bottom-button.top).value>=43f)
            assertEquals(12f,button.left.value-field.right.value,2f)
        }
        compose.onNodeWithText("Search by keyword").assertExists()
        compose.onNodeWithTag("reader-search-submit").assertIsNotEnabled()
        compose.onNodeWithTag("reader-search-field").performTextInput("site:example.com")
        compose.onNodeWithTag("reader-search-submit").performClick()
        compose.runOnIdle{assertEquals(listOf(Routes.search("site:example.com")),paths);page=DirectoryPage("/communities",viewer,listOf(Community("s/fixture","/s/fixture","3 posts")),null,null)}
        compose.onNodeWithText("Communities").assertExists()
        compose.onNodeWithText("Popular communities").assertExists()
        val list=compose.onNodeWithTag("reader-list")
        list.performScrollToNode(hasTestTag("community-directory-row-/s/fixture"))
        val row=compose.onNodeWithTag("community-directory-row-/s/fixture").getUnclippedBoundsInRoot()
        assertTrue((row.bottom-row.top).value in 43f..55f)
        compose.onNodeWithText("3 posts").assertIsDisplayed()
        compose.onNodeWithTag("community-directory-row-/s/fixture").performClick()
        list.performScrollToNode(hasTestTag("reader-search-field"))
        compose.onNodeWithTag("reader-search-field").performTextInput("fixture")
        compose.onNodeWithTag("reader-search-submit").performClick()
        compose.runOnIdle{assertEquals(listOf("/s/fixture"),links);assertEquals(Routes.communitySearch("fixture"),paths.last());page=DirectoryPage(Routes.communitySearch("fixture"),viewer,emptyList(),null,null)}
        compose.onNodeWithText("Search results").assertExists()
        compose.onNodeWithText("← Back to popular communities").performClick()
        compose.runOnIdle{assertEquals("/communities",paths.last())}
    }
    @Test fun blankSearchHasCenteredFlexibleHelperAndVisibleDisabledPrimaryButton() {
        var width by mutableIntStateOf(412);var height by mutableIntStateOf(880)
        val feed=FeedPage("/search",viewer,emptyList(),null,null,"Search")
        var requests=0
        compose.setContent{
            val config=Configuration(LocalConfiguration.current).apply{screenHeightDp=height}
            CompositionLocalProvider(LocalConfiguration provides config){MzTheme(ThemeMode.Dark){Box(Modifier.requiredWidth(width.dp)){PageContent(feed,ReaderState(path=feed.path,page=feed,viewer=viewer),more={},navigate={requests++},link={},action={_,_->},reply={},login={},share={},markRead={})}}}
        }
        for((w,h) in listOf(412 to 880,320 to 240)){
            compose.runOnIdle{width=w;height=h}
            compose.onNodeWithText("Search by keyword").assertExists()
            val panel=compose.onNodeWithTag("reader-search-empty").getUnclippedBoundsInRoot()
            val tip=compose.onNodeWithTag("reader-search-hint").getUnclippedBoundsInRoot()
            assertEquals((panel.left.value+panel.right.value)/2f,(tip.left.value+tip.right.value)/2f,2f)
            assertEquals((h*.16f).coerceIn(32f,104f),tip.top.value-panel.top.value,2f)
            val layout=mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("reader-search-hint").performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(layout)}
            assertEquals(TextAlign.Center,layout.single().layoutInput.style.textAlign)
            compose.onNodeWithTag("reader-search-submit").assertIsNotEnabled()
            val pixels=compose.onNodeWithTag("reader-search-submit-visual",useUnmergedTree=true).captureToImage().toPixelMap()
            val color=pixels[2,2]
            assertEquals(194f/255f,color.red,.03f);assertEquals(182f/255f,color.green,.03f);assertEquals(1f,color.blue,.03f)
            compose.runOnIdle{assertEquals(0,requests)}
        }
    }

    @Test fun realHomeSectionRendersAfterMoreAndClearsOnGuestIdentity() {
        val section=listOf(CommunityStory("s/fixture","/s/fixture","Actual community story","/item/21","2h",3))
        var feed by mutableStateOf(FeedPage("/",viewer,listOf(story),"/?before=20",null,null,communityStories=section))
        val links=mutableListOf<String>();var more=0
        compose.setContent{MzTheme{PageContent(feed,ReaderState(path=feed.path,page=feed,viewer=feed.viewer),more={more++},navigate={},link={links+=it},action={_,_->},reply={},login={},share={},markRead={})}}
        val list=compose.onNodeWithTag("reader-list")
        val pager=compose.onNodeWithText("More →").getUnclippedBoundsInRoot()
        val header=compose.onNodeWithTag("home-communities-header").getUnclippedBoundsInRoot()
        assertTrue(header.top.value>=pager.bottom.value-1f)
        compose.onNodeWithText("More →").performClick()
        compose.onNodeWithTag("home-communities-toggle").performClick()
        compose.onNodeWithText("Actual community story").assertDoesNotExist()
        compose.onNodeWithTag("home-communities-toggle").performClick()
        list.performScrollToNode(hasTestTag("home-community-story-21"))
        compose.onNodeWithText("s/fixture").performClick()
        compose.onNodeWithText("Actual community story").performClick()
        compose.onNodeWithContentDescription("3 comments").performClick()
        compose.onNodeWithText("See all →").performClick()
        compose.runOnIdle{assertEquals(listOf("/s/fixture","/item/21","/item/21#comments","/following"),links);assertEquals(1,more);feed=feed.copy(viewer=null,communityStories=emptyList())}
        compose.onNodeWithTag("home-communities-header").assertDoesNotExist()
    }
    @Test fun nativeCommentTypographyAndReactionActionSpacingAreTightWithoutTouchOverlap() {
        val controls=Controls(canSave=true,reactions=listOf(ReactionCount(VoteAction.Love,2)),reactionChoices=VoteAction.reactions.toSet())
        val comment=Comment(21,1,Author("writer"),"now","/item/20#c21",null,0,listOf(RichBlock(listOf(RichSpan("First line\nSecond line")))),"Source story",Comment.Status.Live,controls,null)
        compose.setContent{MzTheme{Box(Modifier.requiredWidth(360.dp)){FeedCommentRow(comment,true,{}, {_,_->},{},{},{},{})}}}
        val results=mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("First line\nSecond line",useUnmergedTree=true).performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(results)}
        assertEquals(16f,results.single().layoutInput.style.fontSize.value,.1f);assertEquals(24f,results.single().layoutInput.style.lineHeight.value,.1f)
        val reactions=compose.onNodeWithTag("comment-reactions-21").getUnclippedBoundsInRoot()
        val actions=compose.onNodeWithTag("feed-comment-actions-21").getUnclippedBoundsInRoot()
        val picker=compose.onNodeWithTag("reaction-picker-21").getUnclippedBoundsInRoot()
        assertEquals(reactions.bottom.value,actions.top.value,1f)
        assertTrue((picker.bottom-picker.top).value>=43f)
        assertTrue(picker.bottom.value<=actions.top.value+1f)
    }
}
