package it.mz.client.core

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import java.util.concurrent.TimeUnit
import kotlin.test.*

class ChatTest {
    private val terms=ChatTerms("reader","synthetic-csrf",1,8,480,1600,3)
    private fun html(actor:String="reader",cost:Int=1)="""
        <header><div class="tools"><a id="inbox" data-csrf="synthetic-csrf"></a><a class="login" href="/account"><span>$actor</span><b data-balance>12</b></a></div></header>
        <section id="chat" data-csrf="synthetic-csrf"><textarea id="draft" maxlength="1600" data-included-chars="480"></textarea></section>
        <h2 id="join-title">Join Home chat for 8 hours?</h2><button id="join-yes" value="$cost">Join</button>
        <h2 id="price-title">Send this message for 3 streetcred?</h2>
    """.trimIndent()
    private fun json(pass:Long=0,lines:String="null",more:Boolean=false,reset:Boolean=false,cursor:String="100-2",first:String="100-2",oldest:String="100-1",muted:String="[]")="""
      {"Now":100,"PassUntil":$pass,"Balance":12,"Active":3,"Cursor":"$cursor","First":"$first","Revision":"opaque","Oldest":"$oldest",
       "More":$more,"Reset":$reset,"Lines":$lines,"Avatars":{},"Muted":$muted}
    """.trimIndent()
    private fun line(id:String,name:String="reader",text:String="hello",extra:String="")=
        """{"ID":"$id","Name":"$name","Text":"$text","HTML":"<p>$text</p>","Counts":[0,0,0,0,0,0]$extra}"""
    @Test fun exactTerms() {
        assertEquals(terms,ChatProtocol.terms(html(),"reader"))
        assertFailsWith<SiteException>{ChatProtocol.terms(html("someone"),"reader")}
        assertFailsWith<ProtocolException>{ChatProtocol.terms(html(cost=2),"reader")}
        assertFailsWith<ProtocolException>{ChatProtocol.terms(html().replace("data-included-chars=\"480\"",""),"reader")}
    }
    @Test fun actualUnicodePricingAndPaidProtocol() {
        assertFalse(ChatText.long("🙂".repeat(480),480))
        assertTrue(ChatText.long("🙂".repeat(481),480))
        assertTrue(ChatText.long("a\nb\nc\nd",480))
        assertTrue(ChatText.long("a\u2028b\u2029c\nd",480))
        assertFalse(ChatText.long("a\n\u2800\n\u3164\nb",480))
        assertFalse(ChatText.valid("\u200d\u2800 \n",1600))
        assertFalse(ChatText.valid("a\u0000",1600))
        assertFalse(ChatText.valid("🙂".repeat(1601),1600))
        val text="🙂".repeat(481)
        assertFailsWith<IllegalArgumentException>{ChatProtocol.validate(terms,ChatAction.Send(text),"","")}
        val nonce=ChatText.nonce()
        ChatProtocol.validate(terms,ChatAction.Send(text,3,nonce),"100-1","opaque")
        assertFailsWith<IllegalArgumentException>{ChatProtocol.validate(terms,ChatAction.Send("short",3,nonce),"","")}
        assertFailsWith<IllegalArgumentException>{ChatProtocol.validate(terms,ChatAction.Join(2),"","")}
    }
    @Test fun transcriptCursorPrivacyAndRemoval() {
        val page=ChatProtocol.parse(json(lines="[${line("100-2")} ,${line("100-3","another","test")}]",more=true,cursor="100-2",first="100-3"))
        val log=ChatLog().apply(page,ChatAction.Read)
        assertEquals("100-3",log.cursor);assertEquals("100-2",log.older);assertEquals(2,log.lines.size)
        val older=log.apply(ChatProtocol.parse(json(lines="[${line("100-1")}]",
            cursor="100-1",first="100-3")),ChatAction.Older)
        assertEquals("100-3",older.cursor);assertEquals("",older.older);assertEquals(listOf("100-1","100-2","100-3"),older.lines.map{it.id})
        val removed=older.apply(ChatProtocol.parse(json(lines="""[{"ID":"100-2","Name":"","Change":true,"Removed":true,"Text":"secret","Counts":[9,0,0,0,0,0]}]""",cursor="100-4",first="100-4",muted="""["another"]""")),ChatAction.Read)
        assertEquals("100-4",removed.cursor);assertEquals(2,removed.lines.size)
        val tombstone=removed.lines.last();assertTrue(tombstone.removed);assertEquals("",tombstone.text);assertTrue(tombstone.body.isEmpty());assertEquals(List(6){0},tombstone.counts)
        assertEquals(emptyList(),removed.apply(ChatProtocol.parse(json(reset=true,oldest="100-5")),ChatAction.Read).lines)
        assertFailsWith<ProtocolException>{ChatProtocol.parse(json(cursor="arbitrary"))}
    }

    @Test fun exactHttpAndPublicActivityNoCookies():Unit=runBlocking {
        MockWebServer().use{server->
            val base=server.url("/")
            val original="__Host-mz-session=session; path=/; httponly"
            val store=MemorySessionStore().apply{write(original)}
            val client=MzClient(base,SiteCookieJar(base,store))
            server.enqueue(MockResponse().addHeader("X-Chat-Active","1").addHeader("Set-Cookie","__Host-mz-session=wrong; Path=/; HttpOnly").setBody("[0,0,0]"))
            assertTrue(client.chatActivity())
            val activity=server.takeRequest();assertEquals("GET",activity.method);assertEquals("/miniere/queues",activity.path);assertNull(activity.getHeader("Cookie"))
            assertEquals(original,store.read())
            server.enqueue(MockResponse().setBody(html()))
            val actual=client.enter("reader")
            val entry=server.takeRequest();assertEquals("/chat",entry.path);assertEquals("GET",entry.method);assertTrue(entry.getHeader("Cookie")!!.contains("session=session"))
            server.enqueue(MockResponse().addHeader("Content-Type","application/json").setBody(json()))
            val feed=client.sync(actual,ChatAction.Read,"","");assertEquals(3,feed.active)
            val read=server.takeRequest();assertEquals("/chat/sync",read.path);assertEquals("POST",read.method)
            assertEquals("csrf=synthetic-csrf&revision=&cursor=&op=read",read.body.readUtf8())
            server.enqueue(MockResponse().addHeader("Content-Type","application/json").setBody(json(pass=1000)))
            client.sync(actual,ChatAction.Join(1),"100-2","opaque")
            val join=server.takeRequest();assertTrue(join.body.readUtf8().contains("op=join&cost=1"))
            val nonce=ChatText.nonce();val send=ChatAction.Send("a".repeat(481),3,nonce)
            server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After","30").setBody("slow"))
            assertFailsWith<SiteException>{client.sync(actual,send,"100-2","opaque")}.also{assertEquals(30,it.retryAfter)}
            val post=server.takeRequest();assertTrue(post.body.readUtf8().contains("cost=3&nonce=$nonce"))
            assertEquals(5,server.requestCount)
            client.close()
        }
    }

    @Test fun foregroundGatesCallsAndCancelsOutstandingRead():Unit=runBlocking {
        val entered=Channel<String>(Channel.UNLIMITED);val calls=Channel<ChatAction>(Channel.UNLIMITED)
        val blocked=CompletableDeferred<Unit>();val closed=CompletableDeferred<Unit>()
        var count=0
        val session=ChatSession({
            object:ChatTransport{
                override suspend fun enter(actor:String):ChatTerms {entered.send(actor);return terms}
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    calls.send(action);count++
                    if(count>1)blocked.await()
                    return ChatProtocol.parse(json())
                }
                override suspend fun close(){closed.complete(Unit)}
            }
        },pollMillis=20)
        assertFalse(session.state.value.running);assertFalse(session.join(1));assertEquals(0,count)
        val job=launch{session.run("reader")}
        assertEquals("reader",withTimeout(1000){entered.receive()})
        assertEquals(ChatAction.Read,withTimeout(1000){calls.receive()})
        assertEquals(ChatAction.Read,withTimeout(1000){calls.receive()})
        job.cancelAndJoin();assertTrue(closed.isCompleted)
        assertFalse(session.state.value.running);assertTrue(session.state.value.log.lines.isEmpty())
        delay(100);assertEquals(2,count);assertFalse(session.send())
    }

    @Test fun confirmationAndNoAutomaticReplay():Unit=runBlocking {
        val calls=Channel<ChatAction>(Channel.UNLIMITED)
        val session=ChatSession({
            object:ChatTransport{
                override suspend fun enter(actor:String)=terms
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    calls.send(action)
                    if(action is ChatAction.Send)throw java.io.IOException("synthetic delivery unknown")
                    return ChatProtocol.parse(json(pass=if(action is ChatAction.Join||cursor.isNotEmpty())1000 else 0))
                }
                override suspend fun close(){}
            }
        },pollMillis=1000)
        val job=launch{session.run("reader")}
        assertEquals(ChatAction.Read,withTimeout(1000){calls.receive()})
        withTimeout(1000){session.state.first{it.connected}}
        session.draft("short");assertFalse(session.send());assertFalse(session.join(2));assertTrue(session.join(1))
        assertEquals(ChatAction.Join(1),withTimeout(1000){calls.receive()})
        withTimeout(1000){session.state.first{it.canWrite}}
        session.draft("x".repeat(481))
        assertFalse(session.send());assertFalse(session.send(2));assertTrue(session.send(3))
        val first=withTimeout(1000){calls.receive()} as ChatAction.Send
        assertEquals(3,first.cost);assertNotNull(first.nonce)
        withTimeout(1000){session.state.first{it.uncertain}}
        assertEquals(first,session.state.value.paidIntent)
        assertEquals("x".repeat(481),session.state.value.draft)
        assertNull(withTimeoutOrNull(200){calls.receive()})
        job.cancelAndJoin()
        assertFalse(session.state.value.running)
        assertEquals(first,session.state.value.paidIntent)
    }
    @Test fun revokedRoomPermissionClearsTranscriptAndStops():Unit=runBlocking {
        var count=0;var closed=false
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String)=terms
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    count++
                    if(count>1)throw SiteException(403,"Room revoked.",60)
                    return ChatProtocol.parse(json(lines="[${line("100-2")}]"))
                }
                override suspend fun close(){closed=true}
            }
        },pollMillis=30)
        val job=launch{session.run("reader")}
        withTimeout(1000){session.state.first{it.log.lines.isNotEmpty()}}
        withTimeout(1000){session.state.first{it.denied}}
        job.join()
        assertTrue(closed);assertFalse(session.state.value.running)
        assertTrue(session.state.value.log.lines.isEmpty());assertNull(session.state.value.terms)
        delay(100);assertEquals(2,count)
    }

    @Test fun paidNonceSurvivesOnlyUnchangedExplicitForegroundRetry():Unit=runBlocking {
        val calls=Channel<ChatAction>(Channel.UNLIMITED)
        val blocked=CompletableDeferred<Unit>()
        var connections=0;var closed=0
        val session=ChatSession({
            connections++
            object:ChatTransport {
                override suspend fun enter(actor:String)=terms
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    calls.send(action)
                    if(action is ChatAction.Send)blocked.await()
                    return ChatProtocol.parse(json(pass=1000))
                }
                override suspend fun close(){closed++}
            }
        },pollMillis=10_000)
        val firstJob=launch{session.run("reader")}
        assertEquals(ChatAction.Read,withTimeout(1000){calls.receive()})
        withTimeout(1000){session.state.first{it.canWrite}}
        session.draft("x".repeat(481));assertTrue(session.send(3))
        val first=withTimeout(1000){calls.receive()} as ChatAction.Send
        firstJob.cancelAndJoin()
        assertTrue(session.state.value.uncertain);assertEquals(first,session.state.value.paidIntent)
        assertEquals(1,closed);assertNull(withTimeoutOrNull(100){calls.receive()})
        val secondJob=launch{session.run("reader")}
        assertEquals(ChatAction.Read,withTimeout(1000){calls.receive()})
        withTimeout(1000){session.state.first{it.canWrite}}
        assertNull(withTimeoutOrNull(100){calls.receive()})
        assertFalse(session.send());assertTrue(session.send(3))
        assertEquals(first,withTimeout(1000){calls.receive()})
        secondJob.cancelAndJoin()
        assertEquals(2,connections);assertEquals(2,closed)
    }

    @Test fun synchronousReceiverCannotLeaveJoinOrSendBusy():Unit=runBlocking {
        var joined=false
        var failNextSend=false
        val actions=mutableListOf<ChatAction>()
        val session=ChatSession({
            object:ChatTransport {
                override suspend fun enter(actor:String)=terms
                override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                    actions+=action
                    if(action is ChatAction.Join)joined=true
                    if(action is ChatAction.Send&&failNextSend)throw java.io.IOException("Inline receipt lost")
                    return ChatProtocol.parse(json(pass=if(joined)1000 else 0))
                }
                override suspend fun close(){}
            }
        },pollMillis=10_000)
        val job=launch(Dispatchers.Unconfined){session.run("reader")}
        try {
            assertTrue(session.state.value.canJoin)
            assertTrue(session.join(1))
            assertEquals(ChatAction.Join(1),actions.last())
            assertTrue(session.state.value.canWrite,"Immediate Join receipt must leave controls usable, state=${session.state.value}")
            session.draft("x".repeat(481))
            assertTrue(session.send(3))
            assertTrue(actions.last() is ChatAction.Send)
            assertFalse(session.state.value.busy)
            assertEquals("",session.state.value.draft)
            assertNull(session.state.value.paidIntent)
            session.draft("y".repeat(481))
            failNextSend=true
            assertTrue(session.send(3))
            val unknown=actions.last() as ChatAction.Send
            assertFalse(session.state.value.busy)
            assertTrue(session.state.value.uncertain)
            assertEquals(unknown,session.state.value.paidIntent)
            assertEquals(unknown.text,session.state.value.draft)
        } finally {job.cancelAndJoin()}
    }

    @Test fun realHttpReadIsCanceledWhenChatRouteLeaves():Unit=runBlocking {
        MockWebServer().use { server->
            val base=server.url("/")
            val store=MemorySessionStore().apply{write("__Host-mz-session=session; path=/; httponly")}
            server.enqueue(MockResponse().setBody(html()))
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            val session=ChatSession({MzClient(base,SiteCookieJar(base,store))},pollMillis=100)
            val job=launch{session.run("reader")}
            try {
                val entry=withContext(Dispatchers.IO){server.takeRequest(3,TimeUnit.SECONDS)}?:error("Missing chat entry")
                assertEquals("/chat",entry.path)
                val read=withContext(Dispatchers.IO){server.takeRequest(3,TimeUnit.SECONDS)}?:error("Missing blocked chat read")
                assertEquals("/chat/sync",read.path)
                withTimeout(3_000){job.cancelAndJoin()}
                assertFalse(session.state.value.running)
                assertFalse(session.state.value.connected)
                assertTrue(session.state.value.log.lines.isEmpty())
                delay(350)
                assertEquals(2,server.requestCount)
            } finally {job.cancelAndJoin()}
        }
    }

    @Test fun cancelledForegroundAwaitsCleanupOffOwnerThread():Unit=runBlocking {
        val ownerThread=Thread.currentThread()
        val reading=CompletableDeferred<Unit>()
        val closing=CompletableDeferred<Thread>()
        val finish=CompletableDeferred<Unit>()
        val session=ChatSession({object:ChatTransport {
            override suspend fun enter(actor:String)=terms
            override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage {
                reading.complete(Unit)
                awaitCancellation()
            }
            override suspend fun close() {
                currentCoroutineContext().ensureActive()
                closing.complete(Thread.currentThread())
                finish.await()
            }
        }})
        val job=launch{session.run("reader")}
        try {
            withTimeout(1000){reading.await()}
            job.cancel()
            val cleanupThread=withTimeout(1000){closing.await()}
            assertNotSame(ownerThread,cleanupThread)
            assertTrue(session.state.value.running) // owner not released during cleanup
            assertFalse(session.state.value.connected)
            assertTrue(session.state.value.log.lines.isEmpty())
            assertFalse(session.join(1));assertFalse(job.isCompleted)
        } finally {
            finish.complete(Unit)
            withTimeout(1000){job.cancelAndJoin()}
        }
        assertFalse(session.state.value.running)
    }

}
