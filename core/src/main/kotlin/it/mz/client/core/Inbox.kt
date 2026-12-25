package it.mz.client.core

import org.jsoup.Jsoup
import java.security.MessageDigest
import java.util.Locale

/** Only Macchina Zero's actual unread replies, not the general reply feed or votes. */
data class InboxPage(val accountName: String, val ids: Set<Long>, val next: String?)
data class InboxScan(val ids: Set<Long>, val complete: Boolean)
data class InboxReceiptPlan(val newIds: Set<Long>, val seen: Set<Long>)

object Inbox {
    const val UNREAD_PATH = "/replies?show=unread"
    private val cursor = Regex("^/replies\\?show=unread&before=([1-9][0-9]{0,18})$")
    private val positive = Regex("^[1-9][0-9]{0,18}$")
    const val MAX_PAGES = 1
    const val MAX_PAGE_IDS = 25
    const val MAX_SEEN = 4096

    fun validUnreadPath(path: String): Boolean = path == UNREAD_PATH || cursor.matchEntire(path)?.groupValues?.get(1)?.toLongOrNull() != null
    private fun before(path: String): Long? = cursor.matchEntire(path)?.groupValues?.get(1)?.toLongOrNull()
    private fun id(value: String): Long? = value.takeIf(positive::matches)?.toLongOrNull()

    /** A notification never trusts a headline, reply count, or arbitrary attribute in user content. */
    fun parse(html: String, path: String): InboxPage {
        if (!validUnreadPath(path)) throw ProtocolException("Invalid unread inbox route.")
        val viewer = HtmlParser.viewer(html) ?: throw SiteException(401, "Sign in to continue.")
        val doc = Jsoup.parse(html, Routes.SITE)
        val unreadTab = doc.select("main [data-replies] .view-tabs a[aria-current=page]").singleOrNull()
        if (unreadTab?.attr("href") != UNREAD_PATH) throw ProtocolException("Unread inbox view not recognized.")
        val ids = linkedSetOf<Long>()
        for (marker in doc.select("main article.comment > .comment-row > .comment-content > .body[data-unread]")) {
            val value = id(marker.attr("data-unread")) ?: throw ProtocolException("Invalid unread reply ID.")
            val article = marker.closest("article.comment") ?: throw ProtocolException("Unknown reply.")
            if (article.id() != "c$value" || article.hasAttr("data-own") || !ids.add(value) || ids.size > MAX_PAGE_IDS)
                throw ProtocolException("Unrecognized unread reply marker.")
        }
        // The server exposes both native visible markers and a no-JS form for exact IDs.
        // It can omit a top-level row from the form, but must never add an unrelated ID.
        val forms = doc.select("main form[data-mark-read][method=post][action=/replies/read]")
        if (forms.size > 1) throw ProtocolException("Unrecognized read-receipt form.")
        if (forms.isNotEmpty()) {
            val formIds = forms.single().select("input[type=hidden][name=id]").map {
                id(it.attr("value")) ?: throw ProtocolException("Invalid receipt ID.")
            }
            if (formIds.size > MAX_PAGE_IDS || formIds.toSet().size != formIds.size || !ids.containsAll(formIds))
                throw ProtocolException("Unread reply IDs do not agree.")
        }
        val nextLinks = doc.select("main .pager a[href]").filter { it.attr("href").startsWith("/replies?show=unread&before=") }
        if (nextLinks.size > 1) throw ProtocolException("Unread pagination not recognized.")
        val next = nextLinks.singleOrNull()?.attr("href")
        if (next != null && (!validUnreadPath(next) || before(next) == null || before(path)?.let { before(next)!! >= it } == true))
            throw ProtocolException("Invalid unread inbox cursor.")
        return InboxPage(viewer.name, ids, next)
    }

    /** Pure bounded scan; fetch is supplied by the same-origin GET-only client. */
    suspend fun scan(expectedAccount: String, fetch: suspend (String) -> InboxPage): InboxScan {
        val ids = linkedSetOf<Long>()
        var path = UNREAD_PATH
        repeat(MAX_PAGES) {
            val page = fetch(path)
            if (accountKey(page.accountName) != expectedAccount) throw SiteException(401, "Inbox account changed.")
            if (page.ids.size > MAX_PAGE_IDS || page.ids.any { it <= 0 }) throw ProtocolException("Invalid unread batch.")
            ids += page.ids
            val next = page.next ?: return InboxScan(ids, complete = true)
            if (!validUnreadPath(next) || before(next) == null || before(path)?.let { before(next)!! >= it } == true)
                throw ProtocolException("Invalid unread inbox cursor.")
            path = next
        }
        return InboxScan(ids, complete = false)
    }

    /** Read receipts are one-way. Only prune older IDs after a complete scan;
     * when intentionally bounded, retain them so older pages cannot re-alert.
     * At capacity suppress a new batch rather than evict IDs and spam duplicates. */
    fun plan(seen: Set<Long>, scan: InboxScan): InboxReceiptPlan {
        require(seen.size <= MAX_SEEN && seen.all { it > 0 })
        require(scan.ids.size <= MAX_PAGES * MAX_PAGE_IDS && scan.ids.all { it > 0 })
        val retained = if (scan.complete) seen.intersect(scan.ids) else seen
        val fresh = scan.ids - seen
        if (retained.size + fresh.size > MAX_SEEN) return InboxReceiptPlan(emptySet(), retained)
        return InboxReceiptPlan(fresh, retained + fresh)
    }

    /** Store only a scoped account fingerprint, never a username or content. */
    fun accountKey(name: String): String = MessageDigest.getInstance("SHA-256")
        .digest((Routes.SITE + "\u0000" + name.lowercase(Locale.ROOT)).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }
}
