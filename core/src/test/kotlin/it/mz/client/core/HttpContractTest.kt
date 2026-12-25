package it.mz.client.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*

class HttpContractTest {
    @Test fun loginUsesRealFormAndSession(): Unit = runBlocking {
        MockWebServer().use { server ->
            val base=server.url("/")
            val store=MemorySessionStore()
            val client=MzClient(base,SiteCookieJar(base,store))
            server.enqueue(MockResponse().addHeader("Set-Cookie","__Host-mz-guest=guest; Path=/; HttpOnly")
                .setBody("""<form method="post" action="/login"><input name="csrf" value="login-nonce"><input name="name"><input name="key"></form>"""))
            server.enqueue(MockResponse().setResponseCode(303).addHeader("Location","/").addHeader("Set-Cookie","__Host-mz-session=session; Path=/; HttpOnly"))
            server.enqueue(MockResponse().setBody("""<header><div class="tools"><a id="inbox" data-csrf="reader-nonce"></a><a class="login" href="/account"><span>reader</span><b data-balance>12</b></a></div></header>"""))
            assertEquals("reader",client.login("reader","synthetic-access-key").name)
            val form=server.takeRequest();val login=server.takeRequest();val verify=server.takeRequest()
            assertEquals("/login?next=%2F",form.path)
            assertEquals("POST",login.method);assertEquals("/login",login.path)
            assertEquals("__Host-mz-guest=guest",login.getHeader("Cookie"))
            assertTrue(login.body.readUtf8().contains("csrf=login-nonce"))
            assertTrue(verify.getHeader("Cookie")!!.contains("__Host-mz-session=session"))
            assertTrue(store.read()!!.startsWith("__Host-mz-session=session"))
            assertFalse(store.read()!!.contains("synthetic-access-key"))
        }
    }

    @Test fun voteAndCommentNeverRetryOnFailure(): Unit = runBlocking {
        MockWebServer().use { server ->
            val base=server.url("/")
            val store=MemorySessionStore().apply { write("__Host-mz-session=session; path=/; httponly") }
            val client=MzClient(base,SiteCookieJar(base,store))
            val user=Viewer("reader","reader-nonce",20)
            val story=Story(20,"Synthetic",1,null,"","/item/20",null,null,0,null,false,Controls(up=true,downCost=3))
            server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After","30"))
            val failure=assertFailsWith<SiteException>{client.vote(user,story,VoteAction.Down,"/item/20")}
            assertEquals(429,failure.status);assertEquals(30,failure.retryAfter)
            val vote=server.takeRequest()
            assertEquals("/vote",vote.path);assertEquals("POST",vote.method);assertEquals("vote",vote.getHeader("X-Fragment"))
            assertTrue(vote.body.readUtf8().contains("cost=3"))
            assertEquals(1,server.requestCount)
            server.enqueue(MockResponse().setResponseCode(201).addHeader("Location","/item/20#c21"))
            assertEquals(21L,client.comment(user,CommentTarget(20,20),"Synthetic comment"))
            val comment=server.takeRequest()
            assertEquals("POST",comment.method);assertEquals("/comment",comment.path);assertEquals("comment",comment.getHeader("X-Fragment"))
            assertTrue(comment.body.readUtf8().contains("byline=named"))
            assertEquals(2,server.requestCount)
        }
    }
}
