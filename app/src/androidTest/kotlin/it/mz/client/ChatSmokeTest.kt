package it.mz.client

import androidx.compose.runtime.*
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import android.view.KeyEvent
import kotlinx.coroutines.awaitCancellation
import it.mz.client.core.*
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChatSmokeTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private fun waitFor(label:String,condition:()->Boolean) {
        try {compose.waitUntil(5_000,condition)}
        catch(e:ComposeTimeoutException) {throw AssertionError("Chat fixture checkpoint: $label",e)}
    }

    @Test fun roomRequiresExplicitJoinAndStopsWhenClosed() {
        val actions=CopyOnWriteArrayList<ChatAction>()
        val closed=AtomicBoolean(false)
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String)=ChatTerms(actor,"fixture-token",1,8,480,1600,3)
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    actions+=action
                    val pass=if(actions.any{it is ChatAction.Join})1000L else 0L
                    val line=ChatLine("100-1","fixture","Synthetic room message",listOf(RichBlock(listOf(RichSpan("Synthetic room message")))),List(6){0},null,false,false)
                    return ChatPage(100,pass,11,2,"100-1","100-1","revision","100-1",false,false,listOf(line),emptyMap(),emptySet())
                }
                override suspend fun close(){closed.set(true)}
            }
        },pollMillis=10_000)
        compose.setContent {
            var open by remember{mutableStateOf(true)}
            MzTheme {
                if(open)ChatScreen("fixture",onClose={open=false},link={error("Unexpected external navigation")},sessionOverride=session)
                else Text("Home fixture")
            }
        }
        waitFor("initial authorized read"){session.state.value.connected}
        compose.onNodeWithText("Read only").assertExists()
        compose.onNodeWithText("Synthetic room message").assertExists()
        compose.onNodeWithText("Join · 1").performClick()
        compose.onNodeWithText("Join Home chat?").assertExists()
        assertFalse(actions.any{it is ChatAction.Join})
        compose.onNodeWithText("Keep reading").performClick()
        assertFalse(actions.any{it is ChatAction.Join})
        compose.onNodeWithText("Join · 1").performClick()
        compose.onNodeWithText("Join for 1 streetcred").performClick()
        waitFor("explicit Join receipt enables writing"){session.state.value.canWrite}
        assertEquals(1,actions.count{it is ChatAction.Join})
        compose.onNode(hasSetTextAction()).performTextInput("Synthetic message")
        compose.onNodeWithText("Send").performClick()
        waitFor("named Send receipt clears busy"){actions.any{it is ChatAction.Send}&&!session.state.value.busy}
        assertEquals("Synthetic message",(actions.single{it is ChatAction.Send} as ChatAction.Send).text)
        compose.onNodeWithText("‹ Back").performClick()
        waitFor("closing room closes transport"){closed.get()}
        compose.onNodeWithText("Home fixture").assertExists()
        assertFalse(session.state.value.running)
        assertTrue(session.state.value.log.lines.isEmpty())
    }
    @Test fun roomClosesClientOnPauseAndReconnectsOnlyAfterResume() {
        val calls=AtomicInteger(0);val opened=AtomicInteger(0);val closed=AtomicInteger(0)
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String):ChatTerms {
                    opened.incrementAndGet()
                    return ChatTerms(actor,"fixture-token",1,8,480,1600,3)
                }
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    calls.incrementAndGet()
                    return ChatPage(100,0,12,1,"100-1","100-1","fixture","100-1",false,false,emptyList(),emptyMap(),emptySet())
                }
                override suspend fun close(){closed.incrementAndGet()}
            }
        },pollMillis=100)
        compose.setContent { MzTheme { ChatScreen("fixture",onClose={},link={},sessionOverride=session) } }
        waitFor("foreground room starts"){session.state.value.connected&&calls.get()>0}
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        waitFor("pause closes foreground transport"){closed.get()==1&&!session.state.value.running}
        val stopped=calls.get()
        Thread.sleep(350)
        assertEquals(stopped,calls.get())
        assertEquals(1,opened.get())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        waitFor("resume opens fresh foreground transport"){opened.get()==2&&calls.get()>stopped&&session.state.value.connected}
    }
    @Test fun readerHostSystemBackReturnsOnceWhenIdle() {
        val calls=AtomicInteger(0);val closed=AtomicInteger(0)
        val returned=AtomicInteger(0);val readerBack=AtomicInteger(0)
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String)=ChatTerms(actor,"fixture-token",1,8,480,1600,3)
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    calls.incrementAndGet()
                    val line=ChatLine("100-1","fixture","Synthetic room message",listOf(RichBlock(listOf(RichSpan("Synthetic room message")))),List(6){0},null,false,false)
                    return ChatPage(100,0,12,1,"100-1","100-1","fixture","100-1",false,false,listOf(line),emptyMap(),emptySet())
                }
                override suspend fun close(){closed.incrementAndGet()}
            }
        },pollMillis=10_000)
        compose.setContent {
            MzTheme {
                ReaderChatHost(actor="fixture",canReaderBack=true,onReaderBack={readerBack.incrementAndGet()},
                    onReturnToReader={returned.incrementAndGet()},openLink={error("Unexpected navigation")},chatSessionOverride=session){openChat,_->
                    Column {Text("Reader fixture");Button(onClick=openChat){Text("Open Home chat")}}
                }
            }
        }
        compose.onNodeWithText("Open Home chat").performClick()
        waitFor("idle room is connected"){session.state.value.connected}
        compose.onNodeWithText("Synthetic room message").assertExists()
        // Deliver Android's actual Back key, not the toolbar button.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitFor("system Back restores reader and closes idle transport"){returned.get()==1&&closed.get()==1&&!session.state.value.running}
        compose.onNodeWithText("Reader fixture").assertExists()
        assertEquals(0,readerBack.get())
        assertEquals(1,calls.get())
        // The enclosing reader receives its own subsequent Back normally.
        compose.runOnIdle {compose.activity.onBackPressedDispatcher.onBackPressed()}
        assertEquals(1,readerBack.get())
        assertEquals(1,returned.get())
    }

    @Test fun readerHostSystemBackCancelsBlockedRead() {
        val calls=AtomicInteger(0);val canceled=AtomicBoolean(false);val closed=AtomicInteger(0)
        val returned=AtomicInteger(0);val readerBack=AtomicInteger(0)
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String)=ChatTerms(actor,"fixture-token",1,8,480,1600,3)
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    assertEquals(ChatAction.Read,action)
                    calls.incrementAndGet()
                    try {awaitCancellation()} finally {canceled.set(true)}
                }
                override suspend fun close(){closed.incrementAndGet()}
            }
        },pollMillis=100)
        compose.setContent {
            MzTheme {
                ReaderChatHost(actor="fixture",canReaderBack=true,onReaderBack={readerBack.incrementAndGet()},
                    onReturnToReader={returned.incrementAndGet()},openLink={error("Unexpected navigation")},chatSessionOverride=session){openChat,_->
                    Column {Text("Reader fixture");Button(onClick=openChat){Text("Open Home chat")}}
                }
            }
        }
        compose.onNodeWithText("Open Home chat").performClick()
        waitFor("initial chat read is blocked"){calls.get()==1&&session.state.value.running}
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitFor("system Back cancels the real route's blocked read"){canceled.get()&&closed.get()==1&&returned.get()==1&&!session.state.value.running}
        compose.onNodeWithText("Reader fixture").assertExists()
        Thread.sleep(350)
        assertEquals(1,calls.get())
        assertEquals(0,readerBack.get())
        assertTrue(session.state.value.log.lines.isEmpty())
    }

    @Test fun rapidBackCallbacksCannotRefreshOrPopTwice() {
        val closed=AtomicInteger(0);val returned=AtomicInteger(0);val readerBack=AtomicInteger(0)
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String)=ChatTerms(actor,"fixture-token",1,8,480,1600,3)
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String)=
                    ChatPage(100,0,12,1,"100-1","100-1","fixture","100-1",false,false,emptyList(),emptyMap(),emptySet())
                override suspend fun close(){closed.incrementAndGet()}
            }
        },pollMillis=10_000)
        compose.setContent {
            MzTheme {
                ReaderChatHost(actor="fixture",canReaderBack=true,onReaderBack={readerBack.incrementAndGet()},
                    onReturnToReader={returned.incrementAndGet()},openLink={},chatSessionOverride=session){openChat,_->
                    Column{Text("Reader fixture");Button(onClick=openChat){Text("Open Home chat")}}
                }
            }
        }
        compose.onNodeWithText("Open Home chat").performClick()
        waitFor("chat entered for rapid Back"){session.state.value.connected}
        // Two dispatcher callbacks before Compose removes the previous handler.
        compose.runOnIdle {
            compose.activity.onBackPressedDispatcher.onBackPressed()
            compose.activity.onBackPressedDispatcher.onBackPressed()
        }
        waitFor("rapid Back returns once"){returned.get()==1&&closed.get()==1&&!session.state.value.running}
        compose.onNodeWithText("Reader fixture").assertExists()
        assertEquals(0,readerBack.get())
        assertEquals(1,returned.get())
    }

}
