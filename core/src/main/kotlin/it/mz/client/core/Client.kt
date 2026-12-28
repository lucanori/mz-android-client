package it.mz.client.core

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Persist only the encrypted session cookie; the guest nonce is in memory. */
interface SessionStore { fun read(): String?; fun write(value: String?); fun compareAndSwap(expected: String?, replacement: String?): Boolean }
class MemorySessionStore: SessionStore {
    private var value: String? = null
    @Synchronized override fun read(): String? = value
    @Synchronized override fun write(value: String?) { this.value = value }
    @Synchronized override fun compareAndSwap(expected: String?, replacement: String?): Boolean {
        if (value != expected) return false
        value = replacement; return true
    }
}

class SiteCookieJar internal constructor(private val base: HttpUrl, private val storage: SessionStore) : CookieJar {
    private val sessionName = "__Host-mz-session"
    private val guestName = "__Host-mz-guest"
    private val cookies = mutableMapOf<String, Cookie>()
    init { storage.read()?.let { Cookie.parse(base, it) }?.takeIf(::allowed)?.takeIf { it.name == sessionName }?.let { cookies[it.name] = it } }
    private fun sameOrigin(url: HttpUrl) = url.scheme == base.scheme && url.host == base.host && url.port == base.port
    private fun allowed(cookie: Cookie): Boolean = cookie.name in setOf(sessionName, guestName) &&
        cookie.hostOnly && cookie.domain == base.host && cookie.path == "/" && cookie.httpOnly &&
        (base.scheme != "https" || cookie.secure)
    @Synchronized override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) =
        acceptResponse(url, cookies, this.cookies[sessionName]?.toString())
    internal data class Snapshot(val header: String, val expected: String?)
    @Synchronized internal fun snapshot(url: HttpUrl): Snapshot {
        val current = loadForRequest(url)
        return Snapshot(current.joinToString("; ") { "${it.name}=${it.value}" }, this.cookies[sessionName]?.toString())
    }
    @Synchronized internal fun acceptResponse(url: HttpUrl, cookies: List<Cookie>, expected: String?) {
        if (!sameOrigin(url)) return
        for (c in cookies.filter(::allowed)) {
            val replacement = c.takeIf { it.expiresAt > System.currentTimeMillis() }
            if (c.name == sessionName) {
                if (expected == null && url.encodedPath != "/login") continue
                if (!storage.compareAndSwap(expected, replacement?.toString())) { syncSession(); continue }
            }
            if (replacement == null) this.cookies.remove(c.name) else this.cookies[c.name] = replacement
        }
    }
    private fun syncSession() {
        val persisted = storage.read()
        if (persisted == cookies[sessionName]?.toString()) return
        cookies.remove(sessionName)
        persisted?.let { Cookie.parse(base, it) }?.takeIf(::allowed)?.takeIf { it.name == sessionName }?.let { cookies[it.name] = it }
    }
    @Synchronized override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!sameOrigin(url)) return emptyList()
        syncSession()
        val expired = cookies.values.filter { it.expiresAt <= System.currentTimeMillis() }.map { it.name }
        expired.forEach { val previous = cookies.remove(it); if (it == sessionName) storage.compareAndSwap(previous?.toString(), null) }
        return cookies.values.filter { it.matches(url) }
    }
    @Synchronized fun signedIn(): Boolean = loadForRequest(base).any { it.name == sessionName }
    @Synchronized fun clear() { cookies.clear(); storage.write(null) }
}

/** A bounded native HTTP client for the site's own documented HTML/forms.
 * No redirects to third parties, implicit POST replay, web view or fake API. */
class MzClient internal constructor(private val base: HttpUrl, private val cookies: SiteCookieJar, transport: OkHttpClient? = null):ChatTransport {
    private object PublicActivityRequest {}
    constructor(store: SessionStore): this("${Routes.SITE}/".toHttpUrl(), SiteCookieJar("${Routes.SITE}/".toHttpUrl(), store))
    private val http = (transport ?: OkHttpClient()).newBuilder().cookieJar(CookieJar.NO_COOKIES)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if(request.tag(PublicActivityRequest::class.java)!=null) return@addNetworkInterceptor chain.proceed(request.newBuilder().removeHeader("Cookie").build())
            val before = cookies.snapshot(request.url)
            val outgoing = request.newBuilder().removeHeader("Cookie").apply {
                if (before.header.isNotEmpty()) header("Cookie", before.header)
            }.build()
            val response = chain.proceed(outgoing)
            cookies.acceptResponse(response.request.url, Cookie.parseAll(response.request.url,response.headers),before.expected)
            response
        }
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).callTimeout(35, TimeUnit.SECONDS).build()
    /** Cancellation and TLS socket shutdown may perform network I/O on Android.
     * Complete only this finite resource cleanup even if the caller is cancelled;
     * never perform close/eviction on the UI thread or start another request. */
    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        try {
            http.dispatcher.cancelAll()
            http.connectionPool.evictAll()
        } finally {
            http.dispatcher.executorService.shutdown()
        }
    }
    private val origin = "${base.scheme}://${base.host}" + if ((base.scheme == "https" && base.port == 443) || (base.scheme == "http" && base.port == 80)) "" else ":${base.port}"
    private data class Wire(val status: Int, val headers: Headers, val body: String, val url: HttpUrl)
    private fun safePath(path: String): HttpUrl {
        if (!path.startsWith('/') || path.startsWith("//") || path.any { it == '\\' || it.code < 32 }) throw ProtocolException("Invalid site path.")
        return base.resolve(path)?.takeIf(::sameOrigin)?.newBuilder()?.fragment(null)?.build() ?: throw ProtocolException("Navigation outside the site was refused.")
    }
    private fun sameOrigin(url: HttpUrl) = url.scheme == base.scheme && url.host == base.host && url.port == base.port && url.username.isEmpty() && url.password.isEmpty()
    private fun readBody(response: Response): String {
        val body = response.body ?: return ""
        val max = 8 * 1024 * 1024
        if (body.contentLength() > max) throw ProtocolException("This page is too large to read safely.")
        return body.byteStream().use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (bytes.size() + n > max) throw ProtocolException("This page is too large to read safely.")
                bytes.write(buffer,0,n)
            }
            bytes.toString(Charsets.UTF_8.name())
        }
    }
    private suspend fun send(request: Request): Wire = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
            override fun onResponse(call: Call, response: Response) {
                response.use {
                    try {
                        val wire = Wire(it.code, it.headers, readBody(it), it.request.url)
                        if (continuation.isActive) continuation.resume(wire)
                    } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
                }
            }
        })
    }
    private fun request(url: HttpUrl) = Request.Builder().url(url).header("User-Agent", "mz-android-client/0.2.0 (+https://github.com/lucanori/mz-android-client)")
        .header("Accept", "text/html, text/plain;q=0.8")
    private fun redirect(wire: Wire): HttpUrl = wire.headers["Location"]?.let { wire.url.resolve(it) }?.takeIf(::sameOrigin)
        ?: throw ProtocolException("The site redirected outside the allowed origin or without a location.")
    private fun refusal(wire: Wire): SiteException {
        val retryHeader=wire.headers["Retry-After"]
        val retry = retryHeader?.toIntOrNull()?.takeIf { it > 0 }
        if (wire.status == 429) return SiteException(429, "The site asks you to slow down.", retry, retryHeader!=null)
        val message = if (wire.headers["Content-Type"]?.startsWith("text/plain") == true && wire.body.length <= 500) wire.body.trim().takeIf(String::isNotBlank)
            else HtmlParser.error(wire.body)
        return SiteException(wire.status, message ?: "Macchina Zero returned HTTP ${wire.status}.", retry, retryHeader!=null)
    }
    private suspend fun get(path: String, search: Boolean = false): Wire {
        var url = safePath(path)
        repeat(5) {
            val wire = send(request(url).get().build())
            if (wire.status == 200 || (search && wire.status == 400)) return wire
            if (wire.status in setOf(301,302,303,307,308)) { url = redirect(wire).newBuilder().fragment(null).build(); return@repeat }
            throw refusal(wire)
        }
        throw ProtocolException("Too many site redirects.")
    }
    private suspend fun post(path: String, fields: List<Pair<String,String>>, fragment: String? = null): Wire {
        val form = FormBody.Builder().apply { fields.forEach { add(it.first, it.second) } }.build()
        val request = request(safePath(path)).header("Origin", origin).post(form)
        if (fragment != null) request.header("X-Fragment", fragment)
        return send(request.build())
    }

    /** Only explicit reader loads use this short, cancellable retry window.
     * Login, chat, notifications, activity checks and every POST bypass it. */
    private suspend fun readerGet(path:String,allowRetry:()->Boolean):Wire {
        val delays=listOf(250L,750L)
        for(attempt in 0..delays.size) {
            currentCoroutineContext().ensureActive()
            try {
                return withTimeoutOrNull(5_000){get(path,path.startsWith("/search?"))}
                    ?:throw SocketTimeoutException("Reader GET timed out")
            } catch(e:Exception) {
                // Cancellation of the caller never becomes a network retry.
                currentCoroutineContext().ensureActive()
                if(attempt==delays.size||!readerFailureCanRetry(e)||!allowRetry())throw e
                delay(delays[attempt])
                currentCoroutineContext().ensureActive()
                if(!allowRetry())throw e
            }
        }
        error("Unreachable reader retry state")
    }

    suspend fun load(path: String,allowRetry:()->Boolean = {true}): Page {
        val canonical = Routes.native(path) ?: throw ProtocolException("This page is not supported by the native reader.")
        val wire = readerGet(canonical,allowRetry)
        val landing = Routes.relative(wire.url)
        if (landing.startsWith("/login")) throw SiteException(401,"Sign in to continue.")
        // Canonical slug redirects are allowed, but do not silently adopt a different story.
        val requestedId = Routes.storyId(canonical)
        if (requestedId != null && Routes.storyId(landing) != requestedId)
            throw ProtocolException("The story moved or is unavailable. Open its link on the website.")
        val page = HtmlParser.page(wire.body, landing + canonical.substringAfter('#', "").takeIf { it.isNotBlank() }?.let { "#$it" }.orEmpty())
        if (page.viewer == null && cookies.signedIn()) {
            // Public guest pages after session expiry must not retain stale account controls.
            cookies.clear()
        }
        return page
    }

    /** Optional, credential-free snapshot only on an explicit Home fetch. Never a presence poll. */
    suspend fun chatActivity():Boolean = withTimeoutOrNull(5_000) {
        val wire=send(request(safePath("/miniere/queues")).tag(PublicActivityRequest::class.java,PublicActivityRequest).get().build())
        wire.status==200&&wire.headers["X-Chat-Active"]=="1"
    }?:false

    override suspend fun enter(actor:String):ChatTerms=withTimeout(10_000) {
        val wire=get("/chat")
        val landing=Routes.relative(wire.url)
        if(landing.startsWith("/login"))throw SiteException(401,"Sign in to join Home chat.")
        if(landing!="/chat")throw ProtocolException("Home chat is unavailable or posting rules must be accepted on the website.")
        withContext(Dispatchers.Default){ChatProtocol.terms(wire.body,actor)}
    }
    override suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage=withTimeout(10_000) {
        ChatProtocol.validate(terms,action,cursor,revision)
        val wire=post("/chat/sync",listOf("csrf" to terms.csrf,"revision" to revision,"cursor" to cursor)+action.fields())
        if(wire.status!=200)throw refusal(wire)
        if(wire.headers["Content-Type"]?.startsWith("application/json")!=true)throw ProtocolException("Chat response unavailable.")
        withContext(Dispatchers.Default){ChatProtocol.parse(wire.body)}
    }

    /** Background-only read; never acknowledges or mutates replies. */
    suspend fun unreadInbox(path: String = Inbox.UNREAD_PATH): InboxPage {
        if (!Inbox.validUnreadPath(path)) throw ProtocolException("Invalid unread inbox route.")
        val wire = send(request(safePath(path)).get().build())
        if (wire.status in 300..399 && wire.headers["Location"]?.let { wire.url.resolve(it) }?.encodedPath == "/login") throw SiteException(401,"Sign in to continue.")
        if(wire.status != 200) throw refusal(wire)
        val landing=Routes.relative(wire.url)
        if(landing!=path) throw ProtocolException("The unread inbox redirected unexpectedly.")
        return Inbox.parse(wire.body,path)
    }

    /** Explicit foreground acknowledgement of the exact IDs the user chooses. */
    suspend fun markRead(viewer:Viewer,ids:Set<Long>):Int {
        require(ids.isNotEmpty() && ids.size<=100 && ids.all{it>0})
        val wire=post("/replies/read",listOf("csrf" to viewer.csrf)+ids.map{"id" to it.toString()})
        if(wire.status!=200)throw refusal(wire)
        return wire.body.trim().toIntOrNull()?.takeIf{it>=0} ?: throw ProtocolException("Unread receipt unavailable. Reload the inbox.")
    }

    suspend fun login(name: String, key: String): Viewer {
        require(name.trim().length in 3..16 && key.trim().length in 1..64) { "Check username and access key." }
        val form = HtmlParser.loginForm(get("/login?next=%2F").body)
        val wire = post("/login", listOf("csrf" to form.csrf, "next" to "/", "name" to name.trim(), "key" to key.trim()))
        if (wire.status !in 300..399) throw refusal(wire)
        redirect(wire)
        if (!cookies.signedIn()) throw ProtocolException("No valid sign-in session was returned.")
        val viewer = HtmlParser.viewer(get("/").body)
        if (viewer == null || !viewer.name.equals(name.trim(), ignoreCase=true)) {
            cookies.clear(); throw ProtocolException("The sign-in session could not be verified.")
        }
        return viewer
    }

    /** Local sign-out always clears encrypted and in-memory state, even if the server reply is lost. */
    suspend fun logout(viewer: Viewer) {
        try {
            val wire = post("/logout", listOf("csrf" to viewer.csrf))
            if (wire.status !in 200..399) throw refusal(wire)
            if (wire.status in 300..399) redirect(wire)
        } finally { cookies.clear() }
    }
    fun forgetSession() = cookies.clear()

    suspend fun vote(viewer: Viewer, item: Item, action: VoteAction, current: String): String {
        val controls = item.controls
        val cost = when (action) {
            VoteAction.Up -> if (controls.up) null else throw ProtocolException("Upvote unavailable.")
            VoteAction.Down -> controls.downCost ?: throw ProtocolException("Downvote unavailable.")
            VoteAction.Undo -> if (controls.undo) null else throw ProtocolException("Undo unavailable.")
            VoteAction.Save -> if (controls.canSave) null else throw ProtocolException("Bookmark unavailable.")
            in VoteAction.reactions -> if(item is Comment&&item.status==Comment.Status.Live&&action in controls.reactionChoices&&item.author?.name?.equals(viewer.name,ignoreCase=true)==false) null else throw ProtocolException("Reaction unavailable.")
            else -> throw ProtocolException("Unknown action.")
        }
        val next = Routes.native(current) ?: "/"
        val fields = mutableListOf("csrf" to viewer.csrf, "id" to item.id.toString(), "next" to next, "action" to action.value)
        if (cost != null) fields += "cost" to cost.toString()
        val wire = post("/vote", fields, "vote")
        if (wire.status == 204) return "No change."
        if (wire.status != 200) throw refusal(wire)
        val result = org.jsoup.Jsoup.parseBodyFragment(wire.body).selectFirst("[data-result][data-balance]")?.attr("data-result")?.takeIf(String::isNotBlank)
            ?: throw ProtocolException("The vote receipt was not recognized. Reload before continuing.")
        return result.take(120)
    }
    /** A fresh exact author form; no redirects to another resource, no retries. */
    suspend fun openCommentEditor(viewer:Viewer,target:CommentEditTarget):CommentEditForm {
        require(target.id>0&&Routes.storyId(target.permalink)!=null&&Routes.commentAnchor(target.permalink)==target.id)
        val wire=send(request(safePath("/edit?id=${target.id}")).get().build())
        if(wire.status in 300..399&&redirect(wire).encodedPath=="/login")throw SiteException(401,"Sign in to continue.")
        if(wire.status!=200)throw refusal(wire)
        return HtmlParser.commentEditForm(wire.body,target,viewer.name)
    }
    /** Only the exact versioned comment form is submitted, once. A missing or
     * mismatched receipt is uncertain, never a reason to repeat the write. */
    suspend fun saveCommentEdit(viewer:Viewer,form:CommentEditForm,text:String) {
        require(viewer.name==form.actor&&form.target.id>0&&CommentDraft.valid(text)&&CommentDraft.normalized(text)!=form.text)
        val wire=post("/edit",listOf("csrf" to form.csrf,"id" to form.target.id.toString(),"version" to form.version.toString(),"text" to text))
        if(wire.status!=303)throw refusal(wire)
        val receipt=redirect(wire)
        if(receipt.encodedPath=="/login")throw SiteException(401,"Sign in to continue.")
        if(receipt.encodedPath!="/edit"||receipt.encodedQuery!="id=${form.target.id}&saved=${form.version+1}"||receipt.encodedFragment!=null)
            throw ProtocolException("The edit receipt could not be verified. Reload the comment before continuing.")
    }

    suspend fun comment(viewer: Viewer, target: CommentTarget, text: String): Long {
        require(text.isNotBlank() && text.codePointCount(0, text.length) <= 4000) { "Enter a comment of up to 4,000 characters." }
        require(target.root > 0 && target.parent > 0)
        val wire = post("/comment", listOf("csrf" to viewer.csrf, "root" to target.root.toString(), "parent" to target.parent.toString(),
            "text" to text, "comment_policy" to "1", "byline" to "named"), "comment")
        if (wire.status !in 200..299) throw refusal(wire)
        val location = redirect(wire)
        val path = Routes.relative(location)
        if (Routes.storyId(path) != target.root) throw ProtocolException("The comment receipt was outside this discussion. Reload before continuing.")
        return Routes.commentAnchor(path)?.takeIf { it > 0 } ?: throw ProtocolException("The comment receipt was incomplete. Reload before continuing.")
    }
}
