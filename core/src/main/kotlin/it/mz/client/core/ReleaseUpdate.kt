package it.mz.client.core

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl

/** Stable, bounded numeric versions only; no prerelease or arbitrary URL. */
data class StableRelease private constructor(val major:Int,val minor:Int,val patch:Int):Comparable<StableRelease> {
    override fun compareTo(other:StableRelease)=compareValuesBy(this,other,{it.major},{it.minor},{it.patch})
    val tag get()="v$major.$minor.$patch"
    val page get()="https://github.com/lucanori/mz-android-client/releases/tag/$tag"
    companion object {
        fun parse(tag:String?):StableRelease? {
            val match=Regex("v(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})\\.(0|[1-9][0-9]{0,8})").matchEntire(tag?:return null)?:return null
            return StableRelease(match.groupValues[1].toInt(),match.groupValues[2].toInt(),match.groupValues[3].toInt())
        }
    }
}

data class ReleaseCheckState(val lastAttempt:Long?=null,val verifiedTag:String?=null) {
    fun due(now:Long)=now>=0&&(lastAttempt==null||(now>=lastAttempt&&now-lastAttempt>=86_400_000L))
    fun newerThan(installed:String)=StableRelease.parse(verifiedTag)?.takeIf{release->StableRelease.parse("v$installed")?.let{release>it}==true}
}
interface ReleaseCheckStore {
    fun read():ReleaseCheckState
    /** Atomically reserve a durable attempt before starting a network request. */
    fun beginAttempt(now:Long):ReleaseCheckState?
    /** Commit only if this is still the reserved attempt. */
    fun finishAttempt(now:Long,verifiedTag:String):Boolean
}

/** An isolated anonymous metadata request; does not use any MZ session or transport. */
class ReleaseLookup internal constructor(private val endpoint:HttpUrl) {
    constructor():this("https://api.github.com/repos/lucanori/mz-android-client/releases/latest".toHttpUrl())
    suspend fun latest():StableRelease? {
        val http=OkHttpClient.Builder().cookieJar(CookieJar.NO_COOKIES).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).connectTimeout(3,TimeUnit.SECONDS).readTimeout(3,TimeUnit.SECONDS)
            .callTimeout(5,TimeUnit.SECONDS).build()
        val request=Request.Builder().url(endpoint).header("Accept","application/vnd.github+json")
            .header("User-Agent","mz-android-client").header("X-GitHub-Api-Version","2022-11-28").build()
        return try {
            suspendCancellableCoroutine { continuation ->
                val call=http.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object:Callback {
                    override fun onFailure(call:Call,e:IOException){if(continuation.isActive)continuation.resume(null)}
                    override fun onResponse(call:Call,response:Response){
                        val release=response.use { r ->
                            try {
                                if(r.code!=200)null else r.body?.source()?.let { source ->
                                    // Request at most one extra byte to detect oversized responses.
                                    if(source.request(MAX_BYTES+1))null else parseRelease(source.readUtf8())
                                }
                            } catch(_:IOException){null}
                        }
                        if(continuation.isActive)continuation.resume(release)
                    }
                })
            }
        } finally {
            // Cancel promptly; the separate transport's TLS pool must never close on UI.
            withContext(kotlinx.coroutines.NonCancellable+Dispatchers.IO){
                try { http.dispatcher.cancelAll();http.connectionPool.evictAll() }
                finally { http.dispatcher.executorService.shutdown() }
            }
        }
    }
    companion object {
        private const val MAX_BYTES=1024L*1024L
        internal fun parseRelease(body:String):StableRelease?=try {
            val obj=Json.parseToJsonElement(body).jsonObject
            if(obj["draft"]!=JsonPrimitive(false)||obj["prerelease"]!=JsonPrimitive(false))null
            else StableRelease.parse(obj["tag_name"]?.jsonPrimitive?.takeIf{it.isString}?.content)?.takeIf { version ->
                obj["assets"]?.jsonArray?.any{ element ->
                    val asset=element.jsonObject
                    asset["name"]==JsonPrimitive("mz-android-client-${version.tag}.apk") &&
                        asset["state"]==JsonPrimitive("uploaded") &&
                        (asset["size"]?.jsonPrimitive?.takeUnless{it.isString}?.longOrNull?:0)>0
                }==true
            }
        } catch(_:IllegalArgumentException){null} catch(_:IllegalStateException){null}
    }
}

/** Foreground caller owns cancellation. At most one durable attempt per 24h,
 * including failed requests; a failed check never replaces a verified result. */
class ReleaseUpdateChecker(private val store:ReleaseCheckStore,private val lookup:suspend ()->StableRelease?,private val now:()->Long=System::currentTimeMillis) {
    private val lock=Mutex()
    fun cached(installed:String)=store.read().newerThan(installed)
    suspend fun check(installed:String):StableRelease?=lock.withLock {
        val time=now()
        val previous=withContext(Dispatchers.IO){store.beginAttempt(time)}?:return cached(installed)
        currentCoroutineContext().ensureActive()
        val result=try{lookup()}catch(e:CancellationException){throw e}catch(_:IOException){null}
        currentCoroutineContext().ensureActive()
        if(result==null)return previous.newerThan(installed)
        withContext(Dispatchers.IO){store.finishAttempt(time,result.tag)}
        cached(installed)
    }
}
