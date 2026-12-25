package it.mz.client

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import it.mz.client.core.Inbox
import it.mz.client.core.InboxScan
import it.mz.client.core.MemorySessionStore
import it.mz.client.core.MzClient
import it.mz.client.core.SiteException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import it.mz.client.core.ProtocolException
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Opt-in, local-only notification preferences. No content or credentials in WorkManager input.
 * Account fingerprint, random generation, bounded item IDs; every publication rechecks generation
 * AND the exact encrypted session snapshot. A cancelled/signed-out worker cannot resurrect it. */
class NotificationSettings(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("mz_notifications", Context.MODE_PRIVATE)
    private val manager = app.getSystemService(NotificationManager::class.java)

    internal data class Scope(val generation: String, val accountKey: String)
    internal class WorkScope(val scope: Scope, var cookie: String)

    val enabled: Boolean get() = synchronized(lock) { scope() != null }
    private fun scope(): Scope? {
        if (!prefs.getBoolean("enabled", false)) return null
        val generation = prefs.getString("generation", null) ?: return null
        val account = prefs.getString("account", null) ?: return null
        return Scope(generation, account)
    }

    fun canNotify(): Boolean = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 || app.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
        (manager.getNotificationChannel(CHANNEL_ID)?.importance != NotificationManager.IMPORTANCE_NONE)

    fun setEnabled(enabled: Boolean, accountName: String? = null): Boolean = synchronized(lock) {
        if (!enabled) { cancelLocked(); return@synchronized false }
        if (accountName.isNullOrBlank() || EncryptedSessionStore(app).read() == null) return@synchronized false
        createChannel()
        if (!canNotify()) return@synchronized false
        val account = Inbox.accountKey(accountName)
        if (scope()?.accountKey != account) {
            cancelLocked()
            if (!prefs.edit().putBoolean("enabled", true).putString("generation", UUID.randomUUID().toString())
                    .putString("account", account).commit()) return@synchronized false
        }
        WorkManager.getInstance(app).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReplyNotificationWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build()).build())
        true
    }

    /** Call on logout, explicit disable or any verified identity change before clearing/replacing session. */
    fun cancel() = synchronized(lock) { cancelLocked() }
    fun validateAccount(accountName: String?) = synchronized(lock) {
        val current = scope() ?: return@synchronized
        if (accountName == null || Inbox.accountKey(accountName) != current.accountKey || !canNotify()) cancelLocked()
    }
    private fun cancelLocked() {
        prefs.edit().clear().commit()
        manager.cancel(NOTIFICATION_ID)
        WorkManager.getInstance(app).cancelUniqueWork(WORK_NAME)
    }

    internal fun capture(): WorkScope? = synchronized(lock) {
        val current = scope() ?: return@synchronized null
        if (!canNotify()) { cancelLocked(); return@synchronized null }
        val cookie = EncryptedSessionStore(app).read()
        if (cookie == null) { cancelLocked(); return@synchronized null }
        WorkScope(current, cookie)
    }

    private fun sameSession(work: WorkScope): Boolean = scope() == work.scope && EncryptedSessionStore(app).read() == work.cookie

    internal fun renew(work: WorkScope, replacement: String): Boolean = synchronized(lock) {
        if (!sameSession(work)) return@synchronized false
        if (replacement != work.cookie && !EncryptedSessionStore(app).compareAndSwap(work.cookie, replacement)) return@synchronized false
        work.cookie = replacement
        true
    }

    internal fun expire(work: WorkScope) = synchronized(lock) {
        if (sameSession(work)) cancelLocked()
    }

    internal fun publish(work: WorkScope, scan: InboxScan) = synchronized(lock) {
        if (!sameSession(work) || !canNotify()) return@synchronized
        val raw = prefs.getStringSet("seen", emptySet()).orEmpty()
        val seen = raw.mapNotNull { it.toLongOrNull()?.takeIf { id -> id > 0 } }.toSet()
        if (raw.size != seen.size || seen.size > Inbox.MAX_SEEN) return@synchronized // corrupt state: fail closed
        val plan = Inbox.plan(seen, scan)
        if (!prefs.edit().putStringSet("seen", plan.seen.map(Long::toString).toSet()).commit()) return@synchronized
        if (scan.complete && scan.ids.isEmpty()) manager.cancel(NOTIFICATION_ID)
        if (plan.newIds.isEmpty()) return@synchronized
        // Lock-screen public content is generic; no usernames, reply excerpts, counts, or story titles.
        val intent = Intent(app, MainActivity::class.java).setAction(INBOX_ACTION)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(app, NOTIFICATION_ID, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Macchina Zero")
            .setContentText("New unread replies")
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setCategory(Notification.CATEGORY_SOCIAL)
            .build()
        try { manager.notify(NOTIFICATION_ID, note) } catch (_: SecurityException) { /* permission changed; never log */ }
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Replies", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Unread replies checked periodically while signed in"
            lockscreenVisibility = Notification.VISIBILITY_SECRET
            setShowBadge(true)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val INBOX_ACTION = "io.github.lucanori.mzandroidclient.OPEN_UNREAD_REPLIES"
        const val CHANNEL_ID = "mz_unread_replies"
        private const val WORK_NAME = "mz_unread_reply_poll"
        private const val NOTIFICATION_ID = 127
        private val lock = Any()
    }
}

class ReplyNotificationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val settings = NotificationSettings(applicationContext)
        val work = settings.capture() ?: return Result.success()
        // Keep network cookies isolated; persist a legitimate rotation only by exact CAS.
        val isolated = MemorySessionStore().apply { write(work.cookie) }
        val client = MzClient(isolated)
        return try {
            withTimeoutOrNull(12_000) {
                val scan = Inbox.scan(work.scope.accountKey) { path ->
                    val page = client.unreadInbox(path)
                    if (Inbox.accountKey(page.accountName) != work.scope.accountKey) throw SiteException(401, "Inbox account changed.")
                    val renewed = isolated.read() ?: throw SiteException(401, "Sign in to continue.")
                    if (!settings.renew(work, renewed)) throw ProtocolException("Notification scope changed.")
                    page
                }
                settings.publish(work, scan)
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: SiteException) {
            if (e.status == 401 || e.status == 403) settings.expire(work)
            // No immediate retries on rate limit or permission failure. OS periodic schedule resumes.
            Result.success()
        } catch (_: Exception) {
            // Network, HTML schema, permission, and storage errors do not leak data or acknowledge replies.
            Result.success()
        } finally {
            client.close()
        }
    }
}
