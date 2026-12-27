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
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileWebsiteSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val bio="First line\nSecond line"
    private fun page(profile:Profile)=FeedPage("/u/fixture",null,emptyList(),null,"No posts yet.","fixture",profile=profile)
    @Test fun websiteIsIndependentNativeBrowserActionBelowBioAtPhoneWidths() {
        var width by mutableIntStateOf(320)
        val website=ProfileWebsite("https://example.org/studio?q=1#about","example.org/studio")
        var feed by mutableStateOf(page(Profile("fixture",bio,null,website)))
        val external=mutableListOf<String>();val internal=mutableListOf<String>()
        compose.setContent{MzTheme{Box(Modifier.requiredWidth(width.dp)){PageContent(feed,ReaderState(path=feed.path,page=feed),more={},navigate={internal+=it},link={internal+=it},action={_,_->},reply={},login={},share={},markRead={},openExternal={external+=it})}}}
        for(px in listOf(320,412,430)){
            compose.runOnIdle{width=px}
            val desc=compose.onNodeWithTag("profile-description").getUnclippedBoundsInRoot()
            val link=compose.onNodeWithTag("profile-website").getUnclippedBoundsInRoot()
            assertTrue("Website starts below bio",link.top.value>=desc.bottom.value-1f)
            assertTrue("Browser link has a 44dp tap target",(link.bottom-link.top).value>=43f)
            val result=mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("profile-description").performSemanticsAction(SemanticsActions.GetTextLayoutResult){it(result)}
            assertEquals(bio,result.single().layoutInput.text.text);assertEquals(2,result.single().lineCount)
            compose.onNodeWithContentDescription("Open website example.org/studio").assertHasClickAction()
        }
        compose.onNodeWithTag("profile-website").performClick()
        compose.runOnIdle{assertEquals(listOf(website.url),external);assertTrue(internal.isEmpty());feed=page(Profile("fixture",null,null,ProfileWebsite("https://macchinazero.com/","macchinazero.com")))}
        compose.onNodeWithTag("profile-description").assertDoesNotExist()
        compose.onNodeWithTag("profile-website").performClick()
        compose.runOnIdle{assertEquals(listOf(website.url,"https://macchinazero.com/"),external);assertTrue(internal.isEmpty());feed=page(Profile("fixture",bio,null))}
        compose.onNodeWithTag("profile-website").assertDoesNotExist()
        compose.onNodeWithTag("profile-description").assertIsDisplayed()
        compose.runOnIdle{assertEquals(2,external.size);assertTrue(internal.isEmpty())}
    }
}
