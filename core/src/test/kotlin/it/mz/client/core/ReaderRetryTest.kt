package it.mz.client.core

import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.io.EOFException
import java.net.InetAddress
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlin.test.*

class ReaderRetryTest {
    private fun html(title:String="Synthetic")="""<main id="main"><article class="story" id="i20"><div class="score"><b>2</b></div><div class="story-main"><a class="headline" href="/item/20">$title</a></div></article></main>"""
    private fun client(server:MockWebServer):MzClient {
        server.start(InetAddress.getByName("127.0.0.1"),0)
        val base=server.url("/").newBuilder().host("127.0.0.1").build()
        return MzClient(base,SiteCookieJar(base,MemorySessionStore()))
    }
    private fun response(code:Int)=MockResponse().setResponseCode(code).addHeader("Content-Type","text/plain").setBody("Synthetic error")

    @Test fun droppedSocketAndTransientStatusRecoverOnThirdGet():Unit=runBlocking {
        MockWebServer().use { server ->
            val client=client(server)
            try {
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                server.enqueue(response(503));server.enqueue(MockResponse().setBody(html()))
                val page=withTimeout(6_000){client.load("/new")} as FeedPage
                assertEquals("/new",page.path);assertEquals("Synthetic",(page.items.single() as Story).title)
                assertEquals(3,server.requestCount)
                repeat(3){val req=server.takeRequest(1,TimeUnit.SECONDS)!!;assertEquals("GET",req.method);assertEquals("/new",req.path)}
            }finally{client.close()}
        }
    }
    @Test fun timedOutReaderGetRecoversWithoutUnboundedWait():Unit=runBlocking {
        MockWebServer().use {server->
            val client=client(server)
            try {
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE));server.enqueue(MockResponse().setBody(html("Recovered")))
                val page=withTimeout(9_000){client.load("/")} as FeedPage
                assertEquals("Recovered",(page.items.single() as Story).title);assertEquals(2,server.requestCount)
            }finally{client.close()}
        }
    }
    @Test fun exhaustedReaderRetriesAreBoundedAndForegroundGateStopsThem():Unit=runBlocking {
        MockWebServer().use {server->
            val client=client(server)
            try {
                repeat(3){server.enqueue(response(502))}
                val failure=assertFailsWith<SiteException>{withTimeout(4_000){client.load("/")}}
                assertEquals(502,failure.status);assertEquals(3,server.requestCount)
                server.enqueue(response(504))
                assertFailsWith<SiteException>{client.load("/new"){false}}
                assertEquals(4,server.requestCount)
            }finally{client.close()}
        }
    }
    @Test fun authorizationProtocolRateLimitAndRetryAfterNeverRepeat():Unit=runBlocking {
        MockWebServer().use {server->
            val client=client(server)
            try {
                for(code in listOf(401,403,429,404)) {
                    server.enqueue(response(code));assertEquals(code,assertFailsWith<SiteException>{client.load("/")}.status)
                }
                server.enqueue(response(503).addHeader("Retry-After","Wed, 30 Dec 2026 10:00:00 GMT"))
                assertTrue(assertFailsWith<SiteException>{client.load("/")}.hasRetryAfter)
                server.enqueue(response(503).addHeader("Retry-After","20"))
                assertEquals(20,assertFailsWith<SiteException>{client.load("/")}.retryAfter)
                server.enqueue(MockResponse().setBody("<html>not a recognizable feed</html>"))
                assertFailsWith<ProtocolException>{client.load("/")}
                assertEquals(7,server.requestCount)
            }finally{client.close()}
        }
        assertFalse(readerFailureCanRetry(SSLHandshakeException("bad certificate")))
        assertFalse(readerFailureCanRetry(java.net.ProtocolException("malformed response")))
        assertFalse(readerFailureCanRetry(ProtocolException("identity mismatch")))
        assertFalse(readerFailureCanRetry(CancellationException("navigated away")))
        assertTrue(readerFailureCanRetry(SocketException("connection reset")))
        assertTrue(readerFailureCanRetry(SocketTimeoutException("timed out")))
        assertTrue(readerFailureCanRetry(UnknownHostException("DNS temporarily unavailable")))
        assertTrue(readerFailureCanRetry(java.io.IOException("unexpected end of stream",EOFException())))
    }
    @Test fun cancellationOfReaderDoesNotStartAnotherRequest():Unit=runBlocking {
        MockWebServer().use {server->
            val client=client(server)
            try {
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
                val job=launch{client.load("/new")}
                val req=withContext(Dispatchers.IO){server.takeRequest(3,TimeUnit.SECONDS)}
                assertNotNull(req);assertEquals("/new",req.path)
                withTimeout(2_000){job.cancelAndJoin()};delay(400)
                assertEquals(1,server.requestCount)
            }finally{client.close()}
        }
    }
    @Test fun postAndNonReaderEndpointsDoNotInheritRetries():Unit=runBlocking {
        MockWebServer().use {server->
            val client=client(server)
            try {
                val user=Viewer("fixture","token",10)
                val story=Story(20,"Synthetic",1,null,"","/item/20",null,null,0,null,false,Controls(up=true,canSave=true))
                for(action in listOf(VoteAction.Up,VoteAction.Save)){
                    server.enqueue(response(503));assertFailsWith<SiteException>{client.vote(user,story,action,"/")}
                }
                server.enqueue(response(503));assertFailsWith<SiteException>{client.login("fixture","synthetic")}
                server.enqueue(response(503));assertFailsWith<SiteException>{client.enter("fixture")}
                server.enqueue(response(503));assertFailsWith<SiteException>{client.unreadInbox()}
                server.enqueue(response(503));assertFalse(client.chatActivity())
                assertEquals(6,server.requestCount)
                assertEquals(listOf("POST","POST","GET","GET","GET","GET"),List(6){server.takeRequest(1,TimeUnit.SECONDS)!!.method})
            }finally{client.close()}
        }
    }
}
