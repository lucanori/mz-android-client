package it.mz.client.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object Routes {
    const val SITE = "https://macchinazero.com"
    private val base = "$SITE/".toHttpUrlOrNull()!!
    private val item = Regex("^/item/([1-9][0-9]{0,18})(?:/[a-z0-9_]{1,80})?$")
    private val community = Regex("^/s/[a-zA-Z0-9_\\-]{1,64}$")
    private val profile = Regex("^/u/[a-zA-Z0-9_]{3,16}$")
    private val roots = setOf("/", "/new", "/comments", "/search", "/communities", "/saved", "/following", "/replies", "/activity")

    fun storyId(path: String): Long? = item.matchEntire(path.substringBefore('?').substringBefore('#'))?.groupValues?.get(1)?.toLongOrNull()
    fun isDirectory(path: String) = path.substringBefore('?').substringBefore('#') == "/communities"
    fun isCommunity(path: String) = community.matches(path.substringBefore('?').substringBefore('#'))
    fun isProfile(path: String) = profile.matches(path.substringBefore('?').substringBefore('#'))
    private fun sameOrigin(url: HttpUrl) = url.scheme == base.scheme && url.host == base.host && url.port == base.port && url.username.isEmpty() && url.password.isEmpty()
    private fun url(value: String, current: String): HttpUrl? {
        if (value.isBlank() || value.any { it.code < 32 || it == '\\' }) return null
        val from = base.resolve(current) ?: base
        return from.resolve(value)?.takeIf { it.username.isEmpty() && it.password.isEmpty() }
    }
    /** Only actual read-only site routes are opened in the native client. */
    fun native(value: String, current: String = "/"): String? {
        val u = url(value, current)?.takeIf(::sameOrigin) ?: return null
        val p = u.encodedPath
        if (p !in roots && !item.matches(p) && !community.matches(p) && !profile.matches(p)) return null
        return relative(u)
    }
    /** Explicitly opened links may use HTTP or HTTPS in the system browser.
     * Javascript, data, intent and credential-bearing URLs are never accepted. */
    fun link(value: String, current: String = "/"): String? = url(value, current)?.toString()
    /** A public profile website must be a complete explicit HTTP(S) URL,
     * never a relative path, executable scheme, credentials or inferred bio text.
     * The visible label is derived from the same parsed destination as on web. */
    fun profileWebsite(raw:String):ProfileWebsite? {
        if(raw.length !in 1..2048||raw.any{it.isWhitespace()||it.isISOControl()||it=='\\'})return null
        if(!raw.startsWith("https://",ignoreCase=true)&&!raw.startsWith("http://",ignoreCase=true))return null
        val uri=runCatching{java.net.URI(raw)}.getOrNull()?:return null
        if(uri.host.isNullOrBlank()||uri.rawUserInfo!=null||uri.rawAuthority.isNullOrBlank()||uri.rawAuthority.endsWith(':')||uri.port==0||uri.port>65535)return null
        val target=raw.toHttpUrlOrNull()?.takeIf{it.username.isEmpty()&&it.password.isEmpty()}?:return null
        val path=uri.rawPath.orEmpty()
        val shortened=if(path.codePointCount(0,path.length)>35)path.substring(0,path.offsetByCodePoints(0,34))+"…" else path
        return ProfileWebsite(target.toString(),uri.rawAuthority.lowercase(java.util.Locale.ROOT)+shortened)
    }
    fun local(value: String, current: String = "/"): String? = url(value, current)?.takeIf(::sameOrigin)?.let(::relative)
    fun relative(u: HttpUrl): String = u.encodedPath + (u.encodedQuery?.let { "?$it" } ?: "") + (u.encodedFragment?.let { "#$it" } ?: "")
    fun search(query: String): String = relative(base.newBuilder().encodedPath("/search").addQueryParameter("q", query.trim().take(259)).build())
    fun communitySearch(query: String): String = relative(base.newBuilder().encodedPath("/communities").addQueryParameter("q", query.trim().take(23)).build())
    fun commentAnchor(path: String): Long? = path.substringAfter('#', "").takeIf { it.startsWith('c') }?.drop(1)?.toLongOrNull()
}
