package it.mz.client

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import it.mz.client.core.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** The entire reader state is memory-only and bound to the current session. */
data class ReaderState(
    val path: String = "/", val page: Page? = null, val viewer: Viewer? = null,
    val loading: Boolean = false, val refreshing: Boolean = false, val loadingMore: Boolean = false,
    val working: Boolean = false, val error: String? = null, val notice: String? = null,
    val canBack: Boolean = false, val refreshNeeded: Boolean = false,val chatActive:Boolean=false,val chatActivityEpoch:Long=0,
)
class MzViewModel(application: Application): AndroidViewModel(application) {
    private val client = MzClient(EncryptedSessionStore(application))
    private val notifications=NotificationSettings(application)
    private val _state = MutableStateFlow(ReaderState())
    val state = _state.asStateFlow()
    private val history = ArrayDeque<Pair<String,Page?>>()
    private var read: Job? = null
    private var generation = 0L
    private var activityCheckedEpoch = -1L
    private val usedPages = mutableSetOf<String>()
    init { load("/", false) }

    private fun error(e: Exception): String = when (e) {
        is SiteException -> e.message.orEmpty() + (e.retryAfter?.let { " Try again in $it seconds." } ?: "")
        is ProtocolException -> e.message.orEmpty()
        is IllegalArgumentException -> e.message ?: "Check your input."
        else -> "Could not reach Macchina Zero. Check your connection and try again."
    }
    private fun update(block: (ReaderState)->ReaderState) { _state.value = block(_state.value) }
    private fun freshIdentity(page: Page) {
        notifications.validateAccount(page.viewer?.name)
        val old = _state.value.viewer?.name
        if (old != page.viewer?.name) { if(old!=null)notifications.cancel(); history.clear(); usedPages.clear() }
    }
    fun navigate(path: String) {
        if (_state.value.working) return
        val target = Routes.native(path) ?: return
        val current = _state.value
        if (target == current.path) return
        history.addLast(current.path to current.page)
        while (history.size > 24) history.removeFirst()
        load(target, false)
    }
    fun home(path: String) {
        if (_state.value.working) return
        history.clear()
        load(path, false)
    }
    fun back(): Boolean {
        if (_state.value.working) return true
        val previous = history.removeLastOrNull() ?: return false
        generation++;read?.cancel();usedPages.clear()
        val page = previous.second
        // Never restore another account's previously cached page.
        if (page != null && page.viewer?.name == _state.value.viewer?.name) {
            update { it.copy(path = previous.first,page = page,loading = false,refreshing = false,loadingMore = false,error = null,notice = null,canBack = history.isNotEmpty(),refreshNeeded = false,chatActive=false,chatActivityEpoch=0) }
        } else load(previous.first,false)
        return true
    }
    fun refresh() { if (!_state.value.working) load(_state.value.path, true) }
    fun dismissMessage() = update { it.copy(error=null,notice=null) }

    private fun load(path: String, preserve: Boolean) {
        val mine = ++generation
        read?.cancel()
        usedPages.clear();usedPages += path.substringBefore('#')
        update { s -> s.copy(path=path,page=if(preserve)s.page else null,loading=!preserve,refreshing=preserve,
            loadingMore=false,error=null,notice=null,canBack=history.isNotEmpty(),chatActive=false,chatActivityEpoch=0) }
        read = viewModelScope.launch {
            try {
                val page = client.load(path)
                if (mine != generation) return@launch
                freshIdentity(page)
                update { it.copy(page=page,viewer=page.viewer,loading=false,refreshing=false,canBack=history.isNotEmpty(),refreshNeeded=false,
                    chatActivityEpoch=if(path=="/"&&page.chatAvailable)mine else 0) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                if (mine != generation) return@launch
                if (e is SiteException && e.status == 401) {
                    notifications.cancel();client.forgetSession();history.clear();usedPages.clear()
                    update { it.copy(viewer=null,page=null,loading=false,refreshing=false,canBack=false,error=error(e),refreshNeeded=true) }
                } else update { it.copy(loading=false,refreshing=false,error=error(e),refreshNeeded=true) }
            }
        }
    }
    /** Called only by the visible Home composition once per fresh page epoch. */
    suspend fun checkChatActivity(epoch:Long) {
        if(epoch!=generation||_state.value.path!="/"||_state.value.chatActivityEpoch!=epoch||activityCheckedEpoch==epoch)return
        activityCheckedEpoch=epoch
        val active=try{client.chatActivity()}catch(e:CancellationException){throw e}catch(_:Exception){false}
        if(epoch==generation&&_state.value.chatActivityEpoch==epoch)update{it.copy(chatActive=active)}
    }
    fun more() {
        val before = _state.value
        if (before.loadingMore || before.loading || before.refreshing || before.working) return
        val next = when(val page=before.page) { is FeedPage -> page.next; is DirectoryPage -> page.next; else -> null } ?: return
        if (next.substringBefore('#') in usedPages) { update { it.copy(error="The site returned a repeated page; reload to continue.") }; return }
        val mine = generation
        update { it.copy(loadingMore=true,error=null) }
        read = viewModelScope.launch {
            try {
                val loaded = client.load(next)
                if (mine != generation) return@launch
                if (loaded.viewer?.name != before.viewer?.name) { history.clear();load(before.path,false);return@launch }
                val combined = when {
                    before.page is FeedPage && loaded is FeedPage -> before.page.copy(items=(before.page.items+loaded.items).distinctBy { it.id },next=loaded.next,viewer=loaded.viewer,unreadIds=before.page.unreadIds+loaded.unreadIds)
                    before.page is DirectoryPage && loaded is DirectoryPage -> before.page.copy(communities=(before.page.communities+loaded.communities).distinctBy { it.path },next=loaded.next,viewer=loaded.viewer)
                    else -> throw ProtocolException("The next page has a different type.")
                }
                usedPages += next.substringBefore('#')
                update { it.copy(page=combined,viewer=loaded.viewer,loadingMore=false) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (mine==generation) update { it.copy(loadingMore=false,error=error(e)) } }
        }
    }

    fun login(name: String,key: String) {
        if (_state.value.working) return
        notifications.cancel();generation++;read?.cancel();history.clear();usedPages.clear()
        val target = _state.value.path
        update { it.copy(working=true,loading=false,refreshing=false,loadingMore=false,error=null,notice=null) }
        viewModelScope.launch {
            try {
                val viewer=client.login(name,key)
                update { it.copy(viewer=viewer,page=null,working=false,canBack=false) }
                load(target,false)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { update { it.copy(working=false,error=error(e)) } }
        }
    }
    fun logout() {
        val viewer = _state.value.viewer ?: return
        if (_state.value.working) return
        notifications.cancel();generation++;read?.cancel();history.clear();usedPages.clear()
        update { it.copy(working=true,error=null,notice=null) }
        viewModelScope.launch {
            var failure: String?=null
            try { client.logout(viewer) } catch (e: CancellationException) { client.forgetSession();throw e }
            catch (_: Exception) { failure="Signed out locally. The server sign-out could not be confirmed." }
            update { ReaderState(working=false,notice=failure) }
            load("/",false)
            if(failure!=null) update { it.copy(notice=failure) }
        }
    }
    fun vote(item: Item,action: VoteAction) {
        val s=_state.value; val viewer=s.viewer ?: return
        if(s.working || s.loading || s.refreshing || s.refreshNeeded) return
        // A stale captured UI row cannot authorize a different current item.
        val actual=when(val page=s.page) { is FeedPage -> page.items.find{it.id==item.id};is ThreadPage -> page.story?.takeIf{it.id==item.id} ?: page.comments.find{it.id==item.id};else->null }
        if(actual!=item) return
        perform("Action sent. Refresh to confirm the latest score or bookmark.") { client.vote(viewer,item,action,s.path);null }
    }
    fun comment(target: CommentTarget,body: String) {
        val s=_state.value; val viewer=s.viewer ?: return
        val page=s.page as? ThreadPage ?: return
        if(s.working || s.refreshNeeded || s.loading || s.refreshing) return
        if(target!=page.reply && page.comments.none{it.reply==target}) return
        perform("Comment sent. Refresh the discussion to confirm it.") { client.comment(viewer,target,body).let { "/item/${target.root}#c$it" } }
    }
    fun markRead() {
        val state=_state.value;val viewer=state.viewer?:return;val page=state.page as? FeedPage?:return
        if(state.working||state.refreshNeeded||state.loading||state.refreshing||!Inbox.validUnreadPath(page.path))return
        val ids=page.unreadIds.take(100).toSet();if(ids.isEmpty())return
        perform("Read acknowledgement sent."){client.markRead(viewer,ids);Inbox.UNREAD_PATH}
    }
    private fun perform(success: String, action: suspend ()->String?) {
        generation++;read?.cancel()
        update { it.copy(working=true,loadingMore=false,error=null,notice=null) }
        viewModelScope.launch {
            try {
                val target=action() ?: _state.value.path
                update { it.copy(working=false,notice=success,refreshNeeded=true) }
                load(target,true)
                update { it.copy(notice=success) }
            } catch(e:CancellationException){throw e}
            catch(e:Exception) {
                if (e is SiteException && e.status == 401) {
                    notifications.cancel();client.forgetSession();history.clear();usedPages.clear()
                    update { it.copy(viewer=null,page=null,working=false,canBack=false,error=error(e),refreshNeeded=true) }
                } else update { it.copy(working=false,refreshNeeded=true,error=error(e)+" Reload before trying again; no request is retried automatically.") }
            }
        }
    }
}
