package it.mz.client

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CommentEditorSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val target=CommentEditTarget(21,"/item/20#c21")
    private val form=CommentEditForm(target,"fixture","nonce",2,"Original **bold**",listOf(RichBlock(listOf(RichSpan("Original "),RichSpan("bold",bold=true)))))
    @Test fun ownEditDialogKeepsRawDraftAndRequiresExplicitSave() {
        var state by mutableStateOf<CommentEditorState?>(CommentEditorState(target,"fixture","/comments",form,form.text))
        var saves=0;var reloads=0
        compose.setContent{MzTheme{state?.let{value->CommentEditDialog(value,{state=value.copy(draft=it)},{saves++;state=value.copy(blocked=true,error="Conflict")},{reloads++;state=value.copy(blocked=false,error=null)},{state=null})}}}
        compose.onNodeWithTag("comment-edit-save").assertIsNotEnabled()
        compose.onNodeWithTag("comment-edit-field").assertTextContains("Original **bold**")
        compose.onNodeWithTag("comment-edit-field").performTextReplacement("New **bold**\n\nSecond line")
        compose.onNodeWithTag("comment-edit-field").assertTextContains("New **bold**\n\nSecond line")
        compose.onNodeWithTag("comment-edit-back").performClick()
        compose.onNodeWithText("Keep editing").performClick()
        compose.onNodeWithTag("comment-edit-field").assertTextContains("New **bold**\n\nSecond line")
        compose.runOnIdle{assertEquals(0,saves)}
        compose.onNodeWithTag("comment-edit-save").performClick()
        compose.onNodeWithTag("comment-edit-save").assertIsNotEnabled()
        compose.onNodeWithTag("comment-edit-field").assertTextContains("New **bold**\n\nSecond line")
        compose.onNodeWithTag("comment-edit-reload").performClick()
        compose.onNodeWithTag("comment-edit-save").assertIsEnabled()
        compose.onNodeWithTag("comment-edit-field").assertTextContains("New **bold**\n\nSecond line")
        compose.runOnIdle{assertEquals(1,saves);assertEquals(1,reloads)}
        compose.onNodeWithTag("comment-edit-back").performClick()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithTag("comment-edit-panel").assertDoesNotExist()
    }
    @Test fun ownCommentEntryUsesRealReaderEditorAndNeverReplaysConflict() {
        val header="""<header><div class="tools"><a id="inbox" data-csrf="nonce"></a><a class="login" href="/account"><span>fixture</span></a></div></header>"""
        fun feed(text:String)="""$header<main id="main"><article class="comment" id="c21" data-own><a class="source" href="/item/20">Story</a><div class="comment-row"><div class="comment-content"><div class="comment-heading"><div class="meta"><a class="author" href="/u/fixture"><span>fixture</span></a><span class="comment-links"><a class="comment-time">now</a><a href="/edit?id=21">Edit</a></span></div></div><div class="body">$text</div></div></div></article></main>"""
        fun editor(version:Int,text:String)="""$header<main id="main"><form method="post" action="/edit" id="edit-comment"><input type="hidden" name="csrf" value="nonce"><input type="hidden" name="id" value="21"><input type="hidden" name="version" value="$version"><textarea name="text" maxlength="4000" required>$text</textarea><section><div id="comment-preview" class="body">$text</div></section><div class="stack"><div class="inline"><button>Save</button><a href="/item/20#c21">Back to thread</a></div></div></form></main>"""
        val cert=HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val serverTls=HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientTls=HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        MockWebServer().use{server->
            server.useHttps(serverTls.sslSocketFactory(),false);server.start(InetAddress.getByName("127.0.0.1"),0)
            val client=FixtureClient.create(server.url("/").newBuilder().host("127.0.0.1").build(),OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(),clientTls.trustManager).build())
            val store=ViewModelStore();val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
            lateinit var model:MzViewModel
            server.enqueue(MockResponse().setBody(feed("Original")))
            compose.runOnIdle{model=ViewModelProvider(store,object:ViewModelProvider.Factory{
                @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T=MzViewModel(app,client) as T
            })[MzViewModel::class.java];model.setReaderVisible(true)}
            try {
                compose.setContent{val state by model.state.collectAsState();val edit by model.editor.collectAsState();MzTheme{Box{
                    state.page?.let{PageContent(it,state,model::more,model::navigate,model::navigate,model::vote,reply={},login={},share={},markRead=model::markRead,editComment=model::openCommentEditor)}
                    edit?.let{CommentEditDialog(it,model::editCommentDraft,model::saveCommentEditor,model::reloadCommentEditor,model::closeEditor)}
                }}}
                compose.waitUntil(7000){model.state.value.page!=null}
                server.enqueue(MockResponse().setBody(editor(2,"Original")))
                compose.onNodeWithTag("reader-list").performScrollToNode(hasTestTag("edit-comment-21"))
                compose.onNodeWithTag("edit-comment-21").performClick()
                compose.waitUntil(7000){model.editor.value?.form!=null}
                compose.onNodeWithTag("comment-edit-field").assertTextContains("Original")
                compose.onNodeWithTag("comment-edit-field").performTextReplacement("New draft\nnext")
                server.enqueue(MockResponse().setResponseCode(409).addHeader("Content-Type","text/plain").setBody("This draft is out of date."))
                compose.onNodeWithTag("comment-edit-save").performClick()
                compose.waitUntil(7000){model.editor.value?.blocked==true}
                compose.onNodeWithTag("comment-edit-save").assertIsNotEnabled()
                compose.onNodeWithTag("comment-edit-field").assertTextContains("New draft\nnext")
                assertEquals(3,server.requestCount)
                server.enqueue(MockResponse().setBody(editor(3,"Concurrent text")))
                compose.onNodeWithTag("comment-edit-reload").performClick()
                compose.waitUntil(7000){model.editor.value?.form?.version==3L&&model.editor.value?.loading==false}
                compose.onNodeWithTag("comment-edit-field").assertTextContains("New draft\nnext")
                server.enqueue(MockResponse().setResponseCode(303).addHeader("Location","/edit?id=21&saved=4"))
                server.enqueue(MockResponse().setBody(feed("New draft\nnext")))
                compose.onNodeWithTag("comment-edit-save").performClick()
                compose.waitUntil(7000){model.editor.value==null&&!model.state.value.loading&&!model.state.value.refreshing}
                compose.onNodeWithText("New draft\nnext").assertExists()
                val requests=List(6){server.takeRequest(1,TimeUnit.SECONDS)!!}
                assertEquals(listOf("/","/edit?id=21","/edit","/edit?id=21","/edit","/"),requests.map{it.path})
                assertEquals(listOf("GET","GET","POST","GET","POST","GET"),requests.map{it.method})
                assertTrue(requests[2].body.readUtf8().contains("version=2"));assertTrue(requests[4].body.readUtf8().contains("version=3"))
                assertEquals(6,server.requestCount)
            }finally{compose.runOnIdle{store.clear()};runBlocking{client.close()}}
        }
    }

}
