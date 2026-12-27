package it.mz.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import android.view.KeyEvent
import androidx.test.platform.app.InstrumentationRegistry
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class MastheadSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val viewer=Viewer("fixturelongname16","synthetic",1234567,PixelAvatar(List(256){0xff8877bb.toInt()}),true,
        listOf(HeaderCommunity("s/synthetic","/s/synthetic")))
    private fun state(viewer:Viewer?=this.viewer,path:String="/",chat:Boolean=true)=ReaderState(path=path,viewer=viewer,
        page=FeedPage(path,viewer,emptyList(),null,null,"Fixture",chatAvailable=chat),chatActive=chat)

    @Test fun compactThreeRowsKeepEveryControlAtPhoneWidths() {
        var width by mutableIntStateOf(360)
        compose.setContent {
            MzTheme { Box(Modifier.requiredWidth(width.dp)) {Masthead(state(),login={},navigate={},back={},logout={},open={},openChat={},theme=ThemeMode.System,onTheme={})} }
        }
        for(px in listOf(320,360,412,430)) {
            compose.runOnIdle{width=px}
            val header=compose.onNodeWithTag("mz-header").getUnclippedBoundsInRoot()
            val mast=compose.onNodeWithTag("mz-mast").getUnclippedBoundsInRoot()
            val tools=compose.onNodeWithTag("mz-tools").getUnclippedBoundsInRoot()
            val tabs=compose.onNodeWithTag("mz-tabs").getUnclippedBoundsInRoot()
            assertEquals(px.toFloat(),(header.right-header.left).value,1f)
            assertEquals(66f,(mast.bottom-mast.top).value,1f)
            assertEquals(36f,(tools.bottom-tools.top).value,2f)
            assertEquals(36f,(tabs.bottom-tabs.top).value,2f)
            assertEquals(mast.bottom.value,tools.top.value,1f)
            assertEquals(tools.bottom.value,tabs.top.value,1f)
            assertTrue((header.bottom-header.top).value<=140f)
            val top=compose.onNodeWithTag("mz-tab-Top").getUnclippedBoundsInRoot()
            val next=compose.onNodeWithTag("mz-tab-New").getUnclippedBoundsInRoot()
            assertEquals(if(px>=412)23f else 14f,(next.left-top.right).value,1.5f)
            val submit=compose.onNodeWithTag("mz-submit").getUnclippedBoundsInRoot()
            assertTrue("Submit retains a 44dp target",(submit.right-submit.left).value>=43f)
            compose.onNodeWithTag("mz-submit-icon",useUnmergedTree=true).assertExists()
            compose.onNodeWithText("Submit").assertDoesNotExist()
            val account=compose.onNodeWithTag("mz-account").getUnclippedBoundsInRoot()
            val inbox=compose.onNodeWithTag("mz-inbox").getUnclippedBoundsInRoot()
            val name=compose.onNodeWithTag("mz-account-name",useUnmergedTree=true).getUnclippedBoundsInRoot()
            val balance=compose.onNodeWithTag("mz-balance",useUnmergedTree=true).getUnclippedBoundsInRoot()
            assertTrue(account.left.value>=inbox.right.value-1f)
            assertTrue(name.right.value<=balance.left.value+1f)
            assertTrue(balance.right.value<=account.right.value+1f)
            assertTrue((balance.right-balance.left).value>=35f)
            val subtitle=compose.onNodeWithTag("mz-subtitle",useUnmergedTree=true).getUnclippedBoundsInRoot()
            assertTrue((subtitle.bottom-subtitle.top).value<16f)
            for(tag in listOf("mz-miniere","mz-chat","mz-search","mz-submit","mz-inbox","mz-account","mz-theme")) compose.onNodeWithTag(tag).assertHasClickAction()
        }
    }

    @Test fun updateIconMatchesApprovedSlotAndPreservesAccountAtPhoneWidths() {
        var width by mutableIntStateOf(320)
        var current by mutableStateOf(state())
        var update by mutableStateOf<StableRelease?>(StableRelease.parse("v0.2.11"))
        var theme by mutableStateOf(ThemeMode.Light)
        val external=mutableListOf<String>()
        compose.setContent { MzTheme(theme) { Box(Modifier.requiredWidth(width.dp)) {
            Masthead(current,login={},navigate={},back={},logout={},open={external+=it},openChat={},theme=theme,onTheme={},update=update)
        } } }
        for(dp in listOf(320,360,412,430)) {
            compose.runOnIdle{width=dp;theme=if(dp==320)ThemeMode.Light else ThemeMode.Dark}
            val icon=compose.onNodeWithTag("mz-update").getUnclippedBoundsInRoot()
            val glyph=compose.onNodeWithTag("mz-update-glyph",useUnmergedTree=true).getUnclippedBoundsInRoot()
            val inbox=compose.onNodeWithTag("mz-inbox").getUnclippedBoundsInRoot()
            val account=compose.onNodeWithTag("mz-account").getUnclippedBoundsInRoot()
            val avatar=compose.onNodeWithTag("mz-account-avatar",useUnmergedTree=true).getUnclippedBoundsInRoot()
            val balance=compose.onNodeWithTag("mz-balance",useUnmergedTree=true).getUnclippedBoundsInRoot()
            val coin=compose.onNodeWithTag("mz-account-coin",useUnmergedTree=true).getUnclippedBoundsInRoot()
            assertEquals(2f,(icon.left-inbox.right).value,1.5f)
            assertEquals(if(dp<350)28f else 32f,(icon.right-icon.left).value,1f)
            assertEquals(18f,(glyph.right-glyph.left).value,1f)
            assertEquals(18f,(glyph.bottom-glyph.top).value,1f)
            assertTrue(account.left.value>=icon.right.value-1f)
            assertEquals(24f,(avatar.right-avatar.left).value,1f)
            assertTrue("Balance must retain actual seven digits",(balance.right-balance.left).value>=45f)
            assertEquals(12f,(coin.right-coin.left).value,1f)
            assertTrue(coin.right.value<=account.right.value+1f)
            compose.onNodeWithText("1234567",useUnmergedTree=true).assertExists()
            compose.onNodeWithTag("mz-update").assertHasClickAction()
        }
        // Actual painted pixels, not just a content description or invisible glyph.
        val bitmap=compose.onNodeWithTag("mz-update").captureToImage().toPixelMap()
        assertTrue((0 until bitmap.width).any{x->(0 until bitmap.height).any{y->
            val c=bitmap[x,y];c.red in .53f..56f&&c.green in .88f..92f&&c.blue in .71f..75f
        }})
        compose.onNodeWithTag("mz-update").performTouchInput{click(center)}
        compose.runOnIdle{assertEquals(listOf("https://github.com/lucanori/mz-android-client/releases/tag/v0.2.11"),external);current=state(null)}
        compose.onNodeWithTag("mz-inbox").assertDoesNotExist()
        compose.onNodeWithTag("mz-update").assertHasClickAction()
        compose.onNodeWithTag("mz-account").assertExists()
        compose.runOnIdle{update=null}
        compose.onNodeWithTag("mz-update").assertDoesNotExist()
    }

    @Test fun signedInHeaderMatchesNativeAndExternalDestinations() {
        val navigations=mutableListOf<String>();val external=mutableListOf<String>();var chat=0;var login=0
        var theme by mutableStateOf(ThemeMode.System)
        var current by mutableStateOf(state())
        compose.setContent {
            MzTheme(theme) { Masthead(current,login={login++},navigate={navigations+=it},back={},logout={error("Unexpected logout")},open={external+=it},openChat={chat++},theme=theme,onTheme={theme=it}) }
        }
        compose.onNodeWithContentDescription("Macchina Zero home").performClick()
        compose.onNodeWithTag("mz-chat").performTouchInput{click(center)}
        compose.onNodeWithTag("mz-search").performTouchInput{click(center)}
        compose.onNodeWithTag("mz-inbox").performTouchInput{click(center)}
        compose.onNodeWithContentDescription("Play Miniere on website").performClick()
        compose.onNodeWithContentDescription("Submit to Home on website").performClick()
        compose.onNodeWithText("Top").assertIsSelected()
        compose.onNodeWithTag("mz-tab-New").performTouchInput{click(center)}
        compose.onNodeWithText("Communities").performClick()
        compose.onNodeWithText("s/synthetic").performClick()
        compose.onNodeWithTag("mz-account").performClick()
        compose.onNodeWithText("1234567 streetcred").assertExists()
        compose.onNodeWithText("My profile").performClick()
        compose.onNodeWithContentDescription("Theme: System").performClick()
        compose.onNodeWithText("Dark").performClick()
        compose.onNodeWithContentDescription("Theme: Dark").assertExists()
        compose.runOnIdle {
            assertEquals(listOf("/","/search",Inbox.UNREAD_PATH,"/new","/s/synthetic"),navigations)
            assertEquals(listOf(Routes.SITE+"/miniere",Routes.SITE+"/submit","/u/${viewer.name}"),external)
            assertEquals(1,chat);assertEquals(0,login);assertEquals(ThemeMode.Dark,theme)
            current=state(viewer,path="/s/synthetic",chat=false)
        }
        compose.onNodeWithTag("mz-chat").assertDoesNotExist()
        compose.onNodeWithText("Top").assertIsSelected()
        compose.onNodeWithText("Communities").assertIsNotSelected()
        compose.onNodeWithTag("mz-tab-New").performTouchInput{click(center)}
        compose.onNodeWithContentDescription("Submit to s/synthetic on website").performClick()
        compose.runOnIdle {
            assertEquals("/s/synthetic?show=new",navigations.last())
            assertEquals(Routes.SITE+"/s/synthetic/submit",external.last())
            current=state(null)
        }
        compose.onNodeWithTag("mz-inbox").assertDoesNotExist()
        compose.onNodeWithTag("mz-account").performClick()
        compose.onNodeWithText("Communities").performClick()
        compose.runOnIdle {assertEquals(1,login);assertEquals("/communities",navigations.last())}
    }

    @Test fun communitiesMenuUsesPhoneWidthAndRealDestinations() {
        val paths=mutableListOf<String>()
        var actualWindow=0f
        compose.setContent{MzTheme{BoxWithConstraints(Modifier.fillMaxSize().testTag("mz-menu-test-window")){
            SideEffect{actualWindow=maxWidth.value}
            Box(Modifier.requiredWidth(360.dp)){Masthead(state(),login={},navigate={paths+=it},back={},logout={},open={},openChat={},theme=ThemeMode.System,onTheme={})}
        }}}
        compose.onNodeWithText("Communities").performClick()
        val menu=compose.onNodeWithTag("mz-community-menu").getUnclippedBoundsInRoot()
        val expected=minOf(360f,actualWindow)-20f
        val measured=(menu.right-menu.left).value
        assertTrue("Actual native menu width ${measured}dp; expected ${expected}dp within ${actualWindow}dp window",kotlin.math.abs(measured-expected)<=5f)
        val actualX=compose.onNodeWithTag("mz-community-menu").fetchSemanticsNode().layoutInfo.coordinates.positionOnScreen().x
        val windowX=compose.onNodeWithTag("mz-menu-test-window").fetchSemanticsNode().layoutInfo.coordinates.positionOnScreen().x
        val expectedX=windowX+with(compose.density){((actualWindow-measured)/2f).dp.toPx()}
        assertTrue("Centered actual popup: x=$actualX expected=$expectedX",actualX.isFinite()&&kotlin.math.abs(actualX-expectedX)<=with(compose.density){3.dp.toPx()})
        // The clickable destination merges its label and subtitle. Measure
        // their actual unmerged text nodes, not the same containing row twice.
        val main=compose.onNodeWithText("Macchina Zero",useUnmergedTree=true).getUnclippedBoundsInRoot()
        val subtitle=compose.onNodeWithText("Main feed",useUnmergedTree=true).getUnclippedBoundsInRoot()
        assertTrue("Subtitle inline: main=$main subtitle=$subtitle",subtitle.left.value>=main.right.value-1f)
        assertTrue("Subtitle vertically aligned: main=$main subtitle=$subtitle",kotlin.math.abs((main.top.value+main.bottom.value)-(subtitle.top.value+subtitle.bottom.value))<=4f)
        compose.onNodeWithText("Main feed").assertIsDisplayed()
        compose.onNodeWithText("All subscriptions").assertIsDisplayed()
        compose.onNodeWithText("Following").performClick()
        compose.runOnIdle{assertEquals(listOf("/following"),paths)}
        compose.onNodeWithText("Communities").performClick()
        compose.onNodeWithTag("mz-community-menu").assertIsDisplayed()
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithTag("mz-menu-test-window").assertIsDisplayed()
        compose.onNodeWithTag("mz-community-menu").assertDoesNotExist()
        compose.runOnIdle{assertEquals(listOf("/following"),paths)}
        compose.onNodeWithText("Communities").performClick()
        compose.onNodeWithText("Browse all communities →").performClick()
        compose.runOnIdle{assertEquals(listOf("/following","/communities"),paths)}
    }

    @Test fun communityPopupCentersAt320And412WithEitherAnchorDirection() {
        for(width in listOf(320,412,800))for(direction in LayoutDirection.entries){
            val menuWidth=minOf(width-20,490)
            for(anchor in listOf(IntRect(0,100,60,136),IntRect(width-100,100,width,136))){
                val position=CenteredCommunityPopupPosition.calculatePosition(anchor,IntSize(width,640),direction,IntSize(menuWidth,180))
                assertEquals((width-menuWidth)/2,position.x);assertEquals(136,position.y)
                assertEquals(position.x,width-(position.x+menuWidth))
            }
        }
        assertEquals(120,CenteredCommunityPopupPosition.calculatePosition(IntRect(10,240,100,280),IntSize(320,360),LayoutDirection.Ltr,IntSize(300,240)).y)
    }

    @Test fun festiveArtworkUsesRomeSeasonWithoutTimer() {
        fun frame(value:String)=headerArtwork(ZonedDateTime.parse(value))
        assertFalse(frame("2026-12-07T22:59:00Z").festive)
        assertTrue(frame("2026-12-07T23:00:00Z").festive)
        assertTrue(frame("2027-01-06T22:59:00Z").festive)
        assertFalse(frame("2027-01-06T23:00:00Z").festive)
        assertEquals(R.drawable.mz_header_winter_dusk,frame("2026-12-26T14:54:00Z").sky)
        assertEquals(R.drawable.mz_header_ordinary_night,frame("2027-02-01T22:00:00Z").sky)
    }
    @Test fun activeTabRendersActualGoldBottomPixelsAndMovesWithSelection() {
        var current by mutableStateOf(state())
        compose.setContent { MzTheme { Masthead(current,login={},navigate={current=state(path=it)},back={},logout={},open={},openChat={},theme=ThemeMode.System,onTheme={}) } }
        fun bottomGoldFraction(label:String):Float {
            val image=compose.onNodeWithTag("mz-tab-$label").captureToImage()
            val pixels=image.toPixelMap()
            // Verify the actual rendered bottom row, away from antialiased edges;
            // gold text alone (as in the old broken implementation) cannot pass.
            val y=image.height-2
            val range=2 until image.width-2
            assertTrue(range.count()>0)
            return range.count{x->val c=pixels[x,y];c.red>.95f&&c.green>.80f&&c.blue in .38f..56f}.toFloat()/range.count()
        }
        compose.onNodeWithTag("mz-tab-Top").assertIsSelected()
        assertTrue("Top underline not rendered",bottomGoldFraction("Top")>.8f)
        assertTrue("Inactive New must not have underline",bottomGoldFraction("New")<.1f)
        compose.onNodeWithTag("mz-tab-New").performTouchInput{click(center)}
        compose.onNodeWithTag("mz-tab-New").assertIsSelected()
        assertTrue("New underline not rendered",bottomGoldFraction("New")>.8f)
        assertTrue("Previous Top underline still visible",bottomGoldFraction("Top")<.1f)
    }

}
