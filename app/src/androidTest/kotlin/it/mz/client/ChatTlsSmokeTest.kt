package it.mz.client

import android.os.StrictMode
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import it.mz.client.core.ChatSession
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.TlsVersion
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(AndroidJUnit4::class)
class ChatTlsSmokeTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    @Test fun systemBackClosesActualIdleTlsSocketOffMainThread() {
        // A private, ephemeral test CA: no trust-store changes or real account/network data.
        val loopback=InetAddress.getByName("127.0.0.1")
        val certificate=HeldCertificate.Builder().commonName("localhost")
            .addSubjectAlternativeName("localhost").addSubjectAlternativeName("127.0.0.1").build()
        val serverTls=HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val clientTls=HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        MockWebServer().use { server ->
            server.useHttps(serverTls.sslSocketFactory(),false)
            server.start(loopback,0)
            val http=OkHttpClient.Builder()
                .sslSocketFactory(clientTls.sslSocketFactory(),clientTls.trustManager)
                .connectionSpecs(listOf(ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_2).build()))
                .build()
            val client=FixtureClient.create(server.url("/"),http)
            val room=ChatSession({client},pollMillis=4000)
            val returns=AtomicInteger(0)
            server.enqueue(MockResponse().setBody("""
                <header><div class="tools"><a id="inbox" data-csrf="synthetic-csrf"></a><a class="login" href="/account"><span>fixture</span><b data-balance>12</b></a></div></header>
                <section id="chat" data-csrf="synthetic-csrf"><textarea id="draft" maxlength="1600" data-included-chars="480"></textarea></section>
                <h2 id="join-title">Join Home chat for 8 hours?</h2><button id="join-yes" value="1">Join</button>
                <h2 id="price-title">Send this message for 3 streetcred?</h2>
            """.trimIndent()))
            server.enqueue(MockResponse().addHeader("Content-Type","application/json").setBody("""
                {"Now":100,"PassUntil":0,"Balance":12,"Active":3,"Cursor":"100-1","First":"100-1","Revision":"opaque","Oldest":"100-1","More":false,"Reset":false,"Lines":[],"Avatars":{},"Muted":[]}
            """.trimIndent()))
            lateinit var previousPolicy:StrictMode.ThreadPolicy
            compose.runOnIdle {
                previousPolicy=StrictMode.getThreadPolicy()
                StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder(previousPolicy).detectNetwork().penaltyDeathOnNetwork().build())
            }
            try {
                compose.setContent {
                    MzTheme {
                        ReaderChatHost(actor="fixture",canReaderBack=false,onReaderBack={error("Unexpected reader Back")},
                            onReturnToReader={returns.incrementAndGet()},openLink={},chatSessionOverride=room){openChat,_->
                            Button(onClick=openChat){Text("Open TLS chat")}
                        }
                    }
                }
                compose.onNodeWithText("Open TLS chat").performClick()
                compose.waitUntil(5000){room.state.value.connected&&http.connectionPool.idleConnectionCount()==1}
                val entry=server.takeRequest(1,TimeUnit.SECONDS)?:error("No TLS entry")
                val read=server.takeRequest(1,TimeUnit.SECONDS)?:error("No TLS read")
                assertEquals("/chat",entry.path);assertNotNull(entry.handshake)
                assertEquals("/chat/sync",read.path);assertNotNull(read.handshake)
                assertEquals(1,read.sequenceNumber) // actual established connection was reused
                assertEquals(2,server.requestCount);assertEquals(1,http.connectionPool.idleConnectionCount())
                InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                compose.waitUntil(5000){ returns.get()==1&&!room.state.value.running&&http.connectionPool.connectionCount()==0&&http.dispatcher.executorService.isShutdown }
                compose.onNodeWithText("Open TLS chat").assertExists()
                assertTrue(room.state.value.log.lines.isEmpty())
                // Wait beyond the foreground interval: no off-screen chat request.
                Thread.sleep(4200)
                assertEquals(2,server.requestCount)
                assertEquals(1,returns.get())
            } finally {
                compose.runOnIdle {StrictMode.setThreadPolicy(previousPolicy)}
                http.dispatcher.cancelAll()
                http.connectionPool.evictAll()
                http.dispatcher.executorService.shutdown()
            }
        }
    }
}
