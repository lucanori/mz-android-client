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
    fun local(value: String, current: String = "/"): String? = url(value, current)?.takeIf(::sameOrigin)?.let(::relative)
    fun relative(u: HttpUrl): String = u.encodedPath + (u.encodedQuery?.let { "?$it" } ?: "") + (u.encodedFragment?.let { "#$it" } ?: "")
    fun search(query: String): String = relative(base.newBuilder().encodedPath("/search").addQueryParameter("q", query.trim().take(259)).build())
    fun communitySearch(query: String): String = relative(base.newBuilder().encodedPath("/communities").addQueryParameter("q", query.trim().take(128)).build())
    fun commentAnchor(path: String): Long? = path.substringAfter('#', "").takeIf { it.startsWith('c') }?.drop(1)?.toLongOrNull()
}
