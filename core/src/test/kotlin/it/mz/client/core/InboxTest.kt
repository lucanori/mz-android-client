package it.mz.client.core

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class InboxTest {
    private fun html(account: String? = "reader", ids: List<Long> = listOf(12, 9), next: Long? = null,
                     extra: String = "", receiptIds: List<Long> = ids): String = """
      <html><body><header><div class="tools">${if (account != null) """
       <a id="inbox" href="/replies" data-csrf="synthetic-token" aria-label="2 unread replies"></a>
       <a class="login" href="/account"><span>$account</span><b><span data-balance>12</span></b></a>
      """ else "<a class=\"login\" href=\"/login\">Log in</a>"}</div></header>
      <main><div class="bar" data-replies><h1>Replies</h1><div class="view-tabs">
       <a href="/replies?show=unread" aria-current="page">Unread</a>
       <a href="/replies?show=all">All replies</a></div></div>
      ${if (receiptIds.isEmpty()) "" else """<form method="post" action="/replies/read" data-mark-read>
       <input type="hidden" name="csrf" value="synthetic-token">
       ${receiptIds.joinToString("") { "<input type=\"hidden\" name=\"id\" value=\"$it\">" }}</form>"""}
      <article class="comment" id="c7" data-own><div class="comment-row"><div class="comment-content">
         <div class="body">Original parent; no alert</div></div></div>
       <div class="branch">${ids.joinToString("") { """<article class="comment" id="c$it" data-seq="$it">
         <div class="comment-row"><div class="comment-content"><div class="body" data-unread="$it">Synthetic reply</div></div></div></article>""" }}
        <article class="comment" id="c8"><div class="comment-row"><div class="comment-content"><div class="body">Read already; no alert</div></div></div></article>
       </div></article>
       $extra
       ${next?.let { """<div class="pager"><a href="/replies?show=unread&amp;before=$it">More →</a></div>""" }.orEmpty()}
      </main></body></html>
    """.trimIndent()

    @Test fun `parses only live server unread markers from genuine inbox`() {
        val parsed = Inbox.parse(html(next = 8, extra = "<div data-unread=\"88\">No alert</div>"), Inbox.UNREAD_PATH)
        assertEquals("reader", parsed.accountName)
        assertEquals(setOf(12L,9L), parsed.ids)
        assertEquals("/replies?show=unread&before=8", parsed.next)
        assertEquals(emptySet(), Inbox.parse(html(ids=emptyList()), Inbox.UNREAD_PATH).ids)
    }

    @Test fun `rejects invalid ID and receipt disagreement and non-unread page`() {
        assertFailsWith<ProtocolException> { Inbox.parse(html(receiptIds=listOf(999)), Inbox.UNREAD_PATH) }
        assertFailsWith<ProtocolException> { Inbox.parse(html().replace("data-unread=\"12\"", "data-unread=\"-1\""), Inbox.UNREAD_PATH) }
        assertFailsWith<ProtocolException> { Inbox.parse(html().replace("id=\"c12\"", "id=\"c99\""), Inbox.UNREAD_PATH) }
        assertFailsWith<ProtocolException> { Inbox.parse(html().replace("aria-current=\"page\"", ""), Inbox.UNREAD_PATH) }
        assertFailsWith<ProtocolException> { Inbox.parse(html(), "/replies?show=all") }
        assertFailsWith<SiteException> { Inbox.parse(html(account=null), Inbox.UNREAD_PATH) }.also { assertEquals(401,it.status) }
        assertFalse(Inbox.validUnreadPath("https://other.invalid/replies?show=unread"))
        assertFalse(Inbox.validUnreadPath("/replies?show=unread&before=0"))
    }

    @Test fun `scan uses only one unread GET and verifies current account`(): Unit = runBlocking {
        val paths = mutableListOf<String>()
        val scan = Inbox.scan(Inbox.accountKey("reader")) { path ->
            paths += path
            val n = 10L - paths.size
            Inbox.parse(html(ids=listOf(n), next=n), path)
        }
        assertEquals(listOf(Inbox.UNREAD_PATH),paths)
        assertEquals(setOf(9L),scan.ids)
        assertFalse(scan.complete)
        assertFailsWith<SiteException> { Inbox.scan(Inbox.accountKey("reader")) { Inbox.parse(html(account="another"), it) } }.also { assertEquals(401,it.status) }
        assertFailsWith<ProtocolException> { Inbox.scan(Inbox.accountKey("reader")) { InboxPage("reader",setOf(1),"/replies?show=all") } }
    }


    @Test fun `actual client GET polls current unread pages without posting a receipt`() = runBlocking {
        MockWebServer().use { server ->
            val base = server.url("/")
            val store = MemorySessionStore().apply { write("__Host-mz-session=synthetic-fixture; path=/; httponly") }
            val client = MzClient(base, SiteCookieJar(base,store))
            server.enqueue(MockResponse().setBody(html(ids=listOf(12),next=8)))
            val result = Inbox.scan(Inbox.accountKey("reader"), client::unreadInbox)
            assertEquals(InboxScan(setOf(12),false),result)
            val first = server.takeRequest()
            assertEquals("GET",first.method); assertEquals(Inbox.UNREAD_PATH,first.path)
            assertTrue(first.getHeader("Cookie")?.contains("__Host-mz-session=synthetic-fixture") == true)
            assertEquals(1,server.requestCount)
            // Authentication loss is not a successful empty scan and never triggers a POST.
            server.enqueue(MockResponse().setBody(html(account=null,ids=emptyList())))
            assertFailsWith<SiteException> { client.unreadInbox() }.also { assertEquals(401,it.status) }
            assertEquals("GET",server.takeRequest().method)
            assertEquals(2,server.requestCount)
        }
    }

    @Test fun `no repeated notifications and no old IDs pruned from partial scans`() {
        val first = Inbox.plan(emptySet(), InboxScan(setOf(1,2),true))
        assertEquals(setOf(1L,2L),first.newIds)
        val second = Inbox.plan(first.seen,InboxScan(setOf(2,3),false))
        assertEquals(setOf(3L),second.newIds)
        assertEquals(setOf(1L,2L,3L),second.seen)
        val complete = Inbox.plan(second.seen,InboxScan(setOf(2,3),true))
        assertTrue(complete.newIds.isEmpty())
        assertEquals(setOf(2L,3L),complete.seen)
        val bounded = (1L..Inbox.MAX_SEEN.toLong()).toSet()
        assertEquals(InboxReceiptPlan(emptySet(),bounded), Inbox.plan(bounded,InboxScan(setOf(9999),false)))
    }
}
