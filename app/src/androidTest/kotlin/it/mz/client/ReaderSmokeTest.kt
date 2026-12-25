package it.mz.client

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun feedOpensThreadAndCollapsesNestedReply() {
        val author=Author("fixture")
        val story=Story(20,"Synthetic story",3,author,"now","/item/20",null,null,2,null,false,Controls())
        fun comment(id:Long,parent:Long?,depth:Int,text:String)=Comment(id,1,author,"now","/item/20#c$id",parent,depth,
            listOf(RichBlock(listOf(RichSpan(text)))),null,Comment.Status.Live,Controls(),null)
        val feed=FeedPage("/",null,listOf(story),null,null,"Top")
        val thread=ThreadPage("/item/20",null,20,story,emptyList(),
            listOf(comment(21,null,0,"Synthetic parent"),comment(22,21,1,"Synthetic nested reply")),2,null,true,null)
        compose.setContent {
            var page:Page by remember { mutableStateOf(feed) }
            MzTheme {
                PageContent(page,ReaderState(path=page.path,page=page),more={},
                    navigate={if(it=="/item/20")page=thread},link={if(it=="/item/20")page=thread},
                    action={_,_->error("Unexpected mutation")},reply={error("Unexpected mutation")},
                    login={},share={},markRead={error("Unexpected mutation")})
            }
        }
        compose.onNodeWithText("Synthetic story").assertIsDisplayed().performClick()
        compose.onNodeWithText("Synthetic parent").assertExists()
        compose.onNodeWithText("Synthetic nested reply").assertExists()
        compose.onAllNodesWithContentDescription("Collapse comment").onFirst().performClick()
        compose.onNodeWithText("Synthetic nested reply").assertDoesNotExist()
        compose.onNodeWithContentDescription("Expand comment").performClick()
        compose.onNodeWithText("Synthetic nested reply").assertExists()
    }

    @Test fun notificationsDefaultOffAndCannotEnableWithoutSession() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val settings=NotificationSettings(context)
        assertFalse(settings.enabled)
        assertFalse(settings.setEnabled(true,"fixture"))
        assertFalse(settings.enabled)
    }
}
