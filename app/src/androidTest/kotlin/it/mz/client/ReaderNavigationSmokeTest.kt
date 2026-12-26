package it.mz.client

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.mz.client.core.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ReaderNavigationSmokeTest {
    @get:Rule val compose=createComposeRule()
    private fun html(title:String,signedIn:Boolean=false):String {
        val header=if(signedIn)"""<header><div class="tools"><a id="inbox" href="/replies" data-csrf="synthetic"></a><a class="login" href="/account"><span>fixture</span><b data-balance>12</b></a></div></header>""" else ""
        val voting=if(signedIn)"""<form method="post" action="/vote"><input name="id" value="20"><input name="csrf" value="synthetic"><button name="action" value="up">Up</button></form>""" else ""
        return "$header<main id='main'><article class='story' id='i20'><div class='score'><b>2</b>$voting</div><div class='story-main'><a class='headline' href='/item/20'>$title</a></div></article></main>"
    }
    private fun failure(code:Int)=MockResponse().setResponseCode(code).addHeader("Content-Type","text/plain").setBody("Synthetic failure")
    private fun fixture(block:(MockWebServer,MzClient)->Unit) {
        val loopback=InetAddress.getByName("127.0.0.1")
        val cert=HeldCertificate.Builder().commonName("localhost").addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val serverTls=HandshakeCertificates.Builder().heldCertificate(cert).build()
        val clientTls=HandshakeCertificates.Builder().addTrustedCertificate(cert.certificate).build()
        MockWebServer().use {server->
            server.useHttps(serverTls.sslSocketFactory(),false);server.start(loopback,0)
            val http=OkHttpClient.Builder().sslSocketFactory(clientTls.sslSocketFactory(),clientTls.trustManager).build()
            val client=FixtureClient.create(server.url("/").newBuilder().host("127.0.0.1").build(),http)
            try{block(server,client)}finally{runBlocking{client.close()}}
        }
    }
    private fun createModel(client:MzClient,store:ViewModelStore):MzViewModel {
        var model:MzViewModel?=null
        val app=InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        compose.runOnIdle {
            val factory=object:ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T:ViewModel> create(modelClass:Class<T>):T = MzViewModel(app,client) as T
            }
            model=ViewModelProvider(store,factory)[MzViewModel::class.java]
            model!!.setReaderVisible(true)
        }
        return model!!
    }
    private fun waitFor(label:String,condition:()->Boolean) {
        try{compose.waitUntil(7_000,condition)}catch(e:ComposeTimeoutException){throw AssertionError("Reader fixture checkpoint: $label",e)}
    }
    @Test fun failedNavigationKeepsExactOldPageAndRetryTargetsDestinationWithoutDuplicateHistory() {
        fixture {server,client->
            server.enqueue(MockResponse().setBody(html("Original home")))
            repeat(3){server.enqueue(failure(503))}
            server.enqueue(MockResponse().setBody(html("New destination")))
            val store=ViewModelStore();val model=createModel(client,store)
            try {
                compose.setContent {
                    val state by model.state.collectAsState()
                    MzTheme { Column {
                        state.error?.let{MessageBar(it,true,model::dismissMessage,retry=if(state.readerRetry)model::retryReader else null)}
                        state.page?.let{PageContent(it,state,model::more,model::navigate,model::navigate,model::vote,reply={},login={},share={},markRead=model::markRead)}
                    } }
                }
                waitFor("initial Home loaded"){model.state.value.page!=null&&!model.state.value.loading}
                compose.onNodeWithText("Original home").assertIsDisplayed()
                compose.runOnIdle {model.navigate("/new")}
                waitFor("all three reader GETs exhausted"){model.state.value.readerRetry&&!model.state.value.loading}
                compose.runOnIdle {
                    val s=model.state.value;assertEquals("/",s.path);assertEquals("/",s.page?.path);assertEquals("/new",s.requestedPath)
                    assertTrue(s.refreshNeeded);assertEquals(4,server.requestCount)
                }
                compose.onNodeWithText("Original home").assertIsDisplayed()
                compose.onNodeWithText("Retry").performClick()
                waitFor("explicit Retry loads failed destination"){model.state.value.path=="/new"&&!model.state.value.loading}
                compose.onNodeWithText("New destination").assertIsDisplayed()
                compose.runOnIdle {
                    assertNull(model.state.value.requestedPath);assertFalse(model.state.value.refreshNeeded);assertTrue(model.back())
                    assertEquals("/",model.state.value.path);assertFalse(model.state.value.canBack)
                }
                compose.onNodeWithText("Original home").assertIsDisplayed()
                assertEquals(listOf("/","/new","/new","/new","/new"),List(5){server.takeRequest(1,TimeUnit.SECONDS)!!.path})
                // A superseded slow GET must not replace the newer page or retry after cancellation.
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                server.enqueue(MockResponse().setBody(html("Comments destination")))
                compose.runOnIdle{model.navigate("/search?q=lost")}
                assertEquals("/search?q=lost",server.takeRequest(3,TimeUnit.SECONDS)!!.path)
                compose.runOnIdle{model.navigate("/comments")}
                waitFor("newer navigation wins"){model.state.value.path=="/comments"&&!model.state.value.loading}
                compose.onNodeWithText("Comments destination").assertIsDisplayed()
                Thread.sleep(800);assertEquals(7,server.requestCount)
                assertEquals("/comments",server.takeRequest(1,TimeUnit.SECONDS)!!.path)
            }finally{compose.runOnIdle{store.clear()}}
        }
    }
    @Test fun backgroundStopsReaderRetriesAndUnauthorizedResponseClearsOldPrivatePage() {
        fixture {server,client->
            server.enqueue(MockResponse().setBody(html("Private fixture",signedIn=true)))
            server.enqueue(failure(503).setBodyDelay(300,TimeUnit.MILLISECONDS))
            server.enqueue(failure(401))
            val store=ViewModelStore();val model=createModel(client,store)
            try {
                compose.setContent { val state by model.state.collectAsState();MzTheme{state.page?.let{PageContent(it,state,model::more,model::navigate,model::navigate,model::vote,reply={},login={},share={},markRead=model::markRead)}} }
                waitFor("signed-in fixture"){model.state.value.viewer?.name=="fixture"&&model.state.value.page!=null}
                compose.onNodeWithText("Private fixture").assertIsDisplayed()
                compose.onNodeWithContentDescription("Upvote").assertIsEnabled()
                compose.runOnIdle {model.navigate("/new");model.setReaderVisible(false)}
                waitFor("background ends retry loop"){model.state.value.readerRetry&&!model.state.value.loading}
                assertEquals(2,server.requestCount)
                compose.onNodeWithContentDescription("Upvote").assertIsNotEnabled()
                compose.runOnIdle {
                    val s=model.state.value;assertEquals("/",s.path)
                    val old=(s.page as FeedPage).items.single();assertTrue(old.controls.up)
                    model.vote(old,VoteAction.Up) // even a direct stale callback cannot submit
                    assertFalse(model.state.value.working)
                }
                assertEquals(2,server.requestCount)
                compose.runOnIdle{model.setReaderVisible(true);model.retryReader()}
                waitFor("401 invalidates identity and page"){model.state.value.viewer==null&&model.state.value.page==null&&model.state.value.error!=null}
                compose.onNodeWithText("Private fixture").assertDoesNotExist()
                compose.runOnIdle{assertFalse(model.state.value.readerRetry);assertNull(model.state.value.requestedPath);assertFalse(model.back())}
                assertEquals(3,server.requestCount)
            }finally{compose.runOnIdle{store.clear()}}
        }
    }
}
