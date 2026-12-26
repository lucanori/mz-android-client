package it.mz.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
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
        for(px in listOf(360,412,430)) {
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
        compose.onNodeWithContentDescription("Submit on website").performClick()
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
        compose.onNodeWithContentDescription("Submit on website").performClick()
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
        compose.setContent{MzTheme{BoxWithConstraints{
            SideEffect{actualWindow=maxWidth.value}
            Box(Modifier.requiredWidth(360.dp)){Masthead(state(),login={},navigate={paths+=it},back={},logout={},open={},openChat={},theme=ThemeMode.System,onTheme={})}
        }}}
        compose.onNodeWithText("Communities").performClick()
        val menu=compose.onNodeWithTag("mz-community-menu").getUnclippedBoundsInRoot()
        val expected=minOf(360f,actualWindow)-20f
        val measured=(menu.right-menu.left).value
        assertTrue("Actual native menu width ${measured}dp; expected ${expected}dp within ${actualWindow}dp window",kotlin.math.abs(measured-expected)<=5f)
        compose.onNodeWithText("Main feed").assertIsDisplayed()
        compose.onNodeWithText("All subscriptions").assertIsDisplayed()
        compose.onNodeWithText("Following").performClick()
        compose.runOnIdle{assertEquals(listOf("/following"),paths)}
        compose.onNodeWithText("Communities").performClick()
        compose.onNodeWithText("Browse all communities →").performClick()
        compose.runOnIdle{assertEquals(listOf("/following","/communities"),paths)}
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
