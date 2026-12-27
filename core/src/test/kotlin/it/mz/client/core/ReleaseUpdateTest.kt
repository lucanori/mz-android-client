package it.mz.client.core

import kotlinx.coroutines.*
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.*
import java.util.concurrent.TimeUnit

class ReleaseUpdateTest {
    private fun release(tag:String="v0.2.11",draft:Boolean=false,pre:Boolean=false,asset:String="mz-android-client-$tag.apk",state:String="uploaded",size:Long=42)=
        """{"tag_name":"$tag","draft":$draft,"prerelease":$pre,"html_url":"https://untrusted.invalid/asset","assets":[{"name":"$asset","state":"$state","size":$size,"browser_download_url":"https://untrusted.invalid/asset"}]}"""
    @Test fun strictNumericStableAndArtifactValidation() {
        val newer=ReleaseLookup.parseRelease(release("v0.2.10"))!!
        assertTrue(newer>StableRelease.parse("v0.2.9")!!)
        assertEquals("https://github.com/lucanori/mz-android-client/releases/tag/v0.2.10",newer.page)
        for(tag in listOf("0.2.11","v00.2.11","v0.2.11-rc.1","v0.2.11+metadata","v0.2.11/../x","v0.2.1000000000","v0.2.-1"))assertNull(StableRelease.parse(tag),tag)
        for(body in listOf(release(draft=true),release(pre=true),release(asset="wrong.apk"),release(state="new"),release(size=0),"{}","[]","not json"))assertNull(ReleaseLookup.parseRelease(body),body)
        assertNull(ReleaseCheckState(1,"v0.2.10").newerThan("0.2.10"))
        assertNull(ReleaseCheckState(1,"v0.2.9").newerThan("0.2.10"))
        assertNull(ReleaseCheckState(1,"v0.2.11").newerThan("0.2.10-dev"))
    }
    @Test fun anonymousMetadataOnlyAndNoRedirectOrRetry()=runBlocking {
        MockWebServer().use { server ->
            val lookup=ReleaseLookup(server.url("/repos/lucanori/mz-android-client/releases/latest"))
            server.enqueue(MockResponse().setBody(release()).addHeader("Set-Cookie","private=value"))
            assertEquals("v0.2.11",lookup.latest()?.tag)
            val request=server.takeRequest(1,TimeUnit.SECONDS)!!
            assertEquals("GET",request.method);assertEquals("/repos/lucanori/mz-android-client/releases/latest",request.path)
            assertNull(request.getHeader("Authorization"));assertNull(request.getHeader("Cookie"));assertNull(request.getHeader("Referer"))
            for(response in listOf(MockResponse().setResponseCode(429),MockResponse().setResponseCode(404),MockResponse().setResponseCode(302).addHeader("Location",server.url("/untrusted")),MockResponse().setBody("x".repeat(1024*1024+1)))) {
                server.enqueue(response);assertNull(lookup.latest())
                assertNull(server.takeRequest(1,TimeUnit.SECONDS)!!.getHeader("Cookie"))
            }
            assertEquals(5,server.requestCount)
        }
    }
    private class Store(var state:ReleaseCheckState=ReleaseCheckState()):ReleaseCheckStore {
        @Synchronized override fun read()=state
        @Synchronized override fun beginAttempt(now:Long):ReleaseCheckState?=state.takeIf{it.due(now)}?.also{state=it.copy(lastAttempt=now)}
        @Synchronized override fun finishAttempt(now:Long,verifiedTag:String):Boolean {
            if(state.lastAttempt!=now)return false
            state=state.copy(verifiedTag=verifiedTag);return true
        }
    }
    @Test fun durableDailyFailureThrottleAndCachedVersionFiltering()=runBlocking {
        val store=Store();var now=100L;var calls=0;var result:StableRelease?=StableRelease.parse("v0.2.11")
        fun checker()=ReleaseUpdateChecker(store,{calls++;result},{now})
        assertEquals("v0.2.11",checker().check("0.2.10")?.tag)
        assertNull(checker().cached("0.2.11"));assertNull(checker().check("0.2.12"));assertEquals(1,calls)
        now+=86_399_999;assertEquals("v0.2.11",checker().check("0.2.10")?.tag);assertEquals(1,calls)
        now++;result=null;assertEquals("v0.2.11",checker().check("0.2.10")?.tag);assertEquals(2,calls)
        now++;assertEquals("v0.2.11",checker().check("0.2.10")?.tag);assertEquals(2,calls)
        store.state=store.state.copy(lastAttempt=now+1000);assertEquals("v0.2.11",checker().check("0.2.10")?.tag);assertEquals(2,calls)
        now+=86_401_000;result=StableRelease.parse("v0.2.10");assertNull(checker().check("0.2.10"));assertEquals(3,calls)
    }
    @Test fun cancelledForegroundNeverPublishesAndStillReservesAttempt()=runBlocking {
        val store=Store();val started=CompletableDeferred<Unit>();var calls=0
        val checker=ReleaseUpdateChecker(store,{calls++;started.complete(Unit);awaitCancellation()},{100})
        val first=launch{checker.check("0.2.10")};started.await();first.cancelAndJoin()
        assertNull(checker.cached("0.2.10"));assertEquals(100L,store.read().lastAttempt)
        assertNull(checker.check("0.2.10"));assertEquals(1,calls)
    }
    @Test fun concurrentLaunchesDurablyReserveSingleAttempt()=runBlocking {
        val store=Store();val started=CompletableDeferred<Unit>();val done=CompletableDeferred<Unit>();var calls=0
        val first=async{ReleaseUpdateChecker(store,{calls++;started.complete(Unit);done.await();StableRelease.parse("v0.2.11")},{100}).check("0.2.10")}
        started.await()
        val second=ReleaseUpdateChecker(store,{error("Second launch requested")},{100}).check("0.2.10")
        assertNull(second);done.complete(Unit);assertEquals("v0.2.11",first.await()?.tag);assertEquals(1,calls)
    }
}
