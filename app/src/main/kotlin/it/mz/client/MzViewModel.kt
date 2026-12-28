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
    // path always identifies the actually displayed page. A different requested
    // path remains separate until the server returns a verified page.
    val requestedPath:String?=null,val readerRetry:Boolean=false,
)
data class CommentEditorState(val target:CommentEditTarget,val actor:String,val readerPath:String,val form:CommentEditForm?=null,val draft:String="",
    val loading:Boolean=false,val saving:Boolean=false,val blocked:Boolean=false,val error:String?=null,val reviewRequired:Boolean=false) {
    val dirty get()=form!=null&&CommentDraft.normalized(draft)!=form.text
}
class MzViewModel internal constructor(application:Application,private val client:MzClient): AndroidViewModel(application) {
    constructor(application:Application):this(application,MzClient(EncryptedSessionStore(application)))
    private val notifications=NotificationSettings(application)
    private val _state = MutableStateFlow(ReaderState())
    val state = _state.asStateFlow()
    private val history = ArrayDeque<Pair<String,Page?>>()
    private var read: Job? = null
    private var generation = 0L
    private var activityCheckedEpoch = -1L
    private val usedPages = mutableSetOf<String>()
    private enum class LoadKind { Navigate, Home, Refresh }
    private data class ReaderRequest(val path:String,val kind:LoadKind)
    private var pendingRequest:ReaderRequest?=null
    private var retryPagination=false
    private var readerVisible=false
    private val _editor=MutableStateFlow<CommentEditorState?>(null)
    val editor=_editor.asStateFlow()
    private var editJob:Job?=null
    private var editEpoch=0L

    private fun currentComment(target:CommentEditTarget):Comment? {
        val s=_state.value
        return when(val page=s.page){is ThreadPage->page.comments.find{it.edit==target};is FeedPage->page.items.filterIsInstance<Comment>().find{it.edit==target};else->null}
            ?.takeIf{it.status==Comment.Status.Live&&it.author?.name==s.viewer?.name&&s.viewer!=null}
    }
    fun openCommentEditor(target:CommentEditTarget) {
        val s=_state.value;val actor=s.viewer?:return
        if(_editor.value!=null||s.working||s.loading||s.refreshing||s.loadingMore||s.refreshNeeded||currentComment(target)==null)return
        _editor.value=CommentEditorState(target,actor.name,s.path,loading=true)
        fetchEditor(false)
    }
    private fun fetchEditor(retainDraft:Boolean) {
        val before=_editor.value?:return;val viewer=_state.value.viewer?:return
        if(viewer.name!=before.actor||_state.value.path!=before.readerPath||currentComment(before.target)==null){closeEditor();return}
        val mine=++editEpoch;editJob?.cancel()
        _editor.value=before.copy(loading=true,error=null)
        editJob=viewModelScope.launch {
            try {
                val form=client.openCommentEditor(viewer,before.target)
                if(mine!=editEpoch||_state.value.viewer?.name!=before.actor||_state.value.path!=before.readerPath)return@launch
                _editor.value=before.copy(form=form,draft=if(retainDraft)before.draft else form.text,loading=false,blocked=false,reviewRequired=retainDraft,
                    error=if(retainDraft)"Latest saved version loaded. Review it before saving your retained draft." else null)
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(mine!=editEpoch)return@launch
                if(e is SiteException&&e.status==401){closeEditor();invalidateReadAccess(e,before.readerPath)}
                else _editor.value=before.copy(loading=false,blocked=true,error=error(e))
            }
        }
    }
    fun reloadCommentEditor(){val edit=_editor.value?:return;if(!edit.loading&&!edit.saving)fetchEditor(edit.form!=null)}
    fun editCommentDraft(text:String){val edit=_editor.value?:return;if(!edit.loading&&!edit.saving&&edit.form!=null&&text.codePointCount(0,text.length)<=4000)_editor.value=edit.copy(draft=text)}
    fun closeEditor(){if(_editor.value?.saving==true)return;editEpoch++;editJob?.cancel();_editor.value=null}
    fun saveCommentEditor(){
        val edit=_editor.value?:return;val form=edit.form?:return;val viewer=_state.value.viewer?:return
        if(edit.loading||edit.saving||edit.blocked||!edit.dirty||!CommentDraft.valid(edit.draft)||viewer.name!=edit.actor||_state.value.path!=edit.readerPath||currentComment(edit.target)==null)return
        _editor.value=edit.copy(saving=true,error=null)
        generation++;read?.cancel();update{it.copy(working=true,error=null,notice=null)}
        val mine=++editEpoch
        editJob=viewModelScope.launch {
            try {
                client.saveCommentEdit(viewer,form,edit.draft)
                if(mine!=editEpoch)return@launch
                _editor.value=null
                update{it.copy(working=false,refreshNeeded=true)}
                load(ReaderRequest(edit.readerPath,LoadKind.Refresh))
                update{it.copy(notice="Comment saved. Reload the discussion if the updated text is not visible.")}
            }catch(e:CancellationException){throw e}catch(e:Exception){
                if(mine!=editEpoch)return@launch
                update{it.copy(working=false)}
                if(e is SiteException&&e.status==401){_editor.value=null;invalidateReadAccess(e,edit.readerPath)}
                else _editor.value=edit.copy(saving=false,blocked=true,error=error(e)+" Reload the saved version before another attempt. Your draft is retained; nothing is retried automatically.")
            }
        }
    }
    init { load(ReaderRequest("/",LoadKind.Home)) }

    /** The in-progress foreground request may finish; no additional retry
     * starts after the Activity leaves the foreground. */
    fun setReaderVisible(visible:Boolean){readerVisible=visible}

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
        if (_state.value.working||_editor.value!=null) return
        val target = Routes.native(path) ?: return
        val current = _state.value
        if (target == current.path && pendingRequest==null && !current.refreshNeeded) return
        val kind=if(target==current.path)LoadKind.Refresh else LoadKind.Navigate
        load(ReaderRequest(target,kind))
    }
    fun home(path: String) {
        if (_state.value.working||_editor.value!=null) return
        val target=Routes.native(path)?:return
        load(ReaderRequest(target,LoadKind.Home))
    }
    fun back(): Boolean {
        val current=_state.value
        if (current.working||_editor.value!=null) return true
        // Cancel a not-yet-displayed destination without popping the history of
        // the page still on screen. Revalidate it before enabling mutations.
        if(current.page!=null&&pendingRequest?.path?.let{it!=current.path}==true) {
            load(ReaderRequest(current.path,LoadKind.Refresh))
            return true
        }
        val previous = history.removeLastOrNull() ?: return false
        generation++;read?.cancel();pendingRequest=null;retryPagination=false;usedPages.clear()
        val page = previous.second
        // Never restore another account's previously cached page. A previous
        // failed read or uncertain mutation requires fresh authorization first.
        if (page != null && page.viewer?.name == current.viewer?.name && !current.refreshNeeded) {
            usedPages+=page.path.substringBefore('#')
            update { it.copy(path = page.path,page = page,loading = false,refreshing = false,loadingMore = false,error = null,notice = null,canBack = history.isNotEmpty(),refreshNeeded = false,chatActive=false,chatActivityEpoch=0,requestedPath=null,readerRetry=false) }
        } else load(ReaderRequest(previous.first,LoadKind.Refresh))
        return true
    }
    fun refresh() {
        if (!_state.value.working&&_editor.value==null) load(pendingRequest?:ReaderRequest(_state.value.path,LoadKind.Refresh))
    }
    fun retryReader() {
        val current=_state.value
        if(current.working||current.loading||current.refreshing||current.loadingMore||!current.readerRetry)return
        if(retryPagination)more()else refresh()
    }
    fun dismissMessage() {
        if(_state.value.readerRetry) {
            // Dismissing a failed navigation abandons its destination. The
            // displayed page remains read-only until its own explicit refresh.
            pendingRequest=null;retryPagination=false
            update { it.copy(error=null,notice=null,requestedPath=null,readerRetry=false,canBack=history.isNotEmpty()) }
        } else update { it.copy(error=null,notice=null) }
    }

    private fun invalidateReadAccess(e:SiteException,path:String) {
        if(e.status==401){notifications.cancel();client.forgetSession()}
        history.clear();usedPages.clear();pendingRequest=null;retryPagination=false
        update { it.copy(path=path,viewer=if(e.status==401)null else it.viewer,page=null,loading=false,refreshing=false,loadingMore=false,
            working=false,canBack=false,error=error(e),refreshNeeded=true,requestedPath=null,readerRetry=false,chatActive=false,chatActivityEpoch=0) }
    }

    private fun load(request:ReaderRequest) {
        val mine=++generation
        read?.cancel()
        pendingRequest=request;retryPagination=false
        val before=_state.value
        val samePage=before.page!=null&&before.path.substringBefore('#')==request.path.substringBefore('#')
        update { s -> s.copy(path=if(s.page!=null)s.page.path else request.path,requestedPath=request.path,page=s.page,
            loading=!samePage,refreshing=samePage,loadingMore=false,error=null,notice=null,
            canBack=history.isNotEmpty()||(s.page!=null&&s.path!=request.path),readerRetry=false,chatActive=false,chatActivityEpoch=0) }
        read=viewModelScope.launch {
            try {
                val page=client.load(request.path){mine==generation&&readerVisible}
                if(mine!=generation)return@launch
                val previous=_state.value
                val sameActor=previous.viewer?.name==page.viewer?.name
                freshIdentity(page)
                when(request.kind) {
                    LoadKind.Home->history.clear()
                    LoadKind.Navigate->if(sameActor&&previous.page!=null&&previous.path!=page.path){
                        history.addLast(previous.path to previous.page)
                        while(history.size>24)history.removeFirst()
                    }
                    LoadKind.Refresh->Unit
                }
                usedPages.clear();usedPages+=page.path.substringBefore('#')
                pendingRequest=null;retryPagination=false
                update { it.copy(path=page.path,page=page,viewer=page.viewer,loading=false,refreshing=false,canBack=history.isNotEmpty(),refreshNeeded=false,
                    requestedPath=null,readerRetry=false,chatActivityEpoch=if(page.path=="/"&&page.chatAvailable)mine else 0) }
            } catch(e:CancellationException){throw e}
            catch(e:Exception) {
                if(mine!=generation)return@launch
                if(e is SiteException&&e.status in setOf(401,403))invalidateReadAccess(e,request.path)
                else update { s -> s.copy(loading=false,refreshing=false,error=error(e)+(if(s.page!=null&&s.path!=request.path)" Previous page kept." else ""),
                    refreshNeeded=true,requestedPath=request.path,readerRetry=true,canBack=history.isNotEmpty()||(s.page!=null&&s.path!=request.path)) }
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
        if (before.loadingMore || before.loading || before.refreshing || before.working || before.refreshNeeded || pendingRequest!=null) return
        val next = when(val page=before.page) { is FeedPage -> page.next; is DirectoryPage -> page.next; else -> null } ?: return
        if (next.substringBefore('#') in usedPages) { update { it.copy(error="The site returned a repeated page; reload to continue.") }; return }
        val mine = generation
        retryPagination=false
        update { it.copy(loadingMore=true,error=null,readerRetry=false) }
        read = viewModelScope.launch {
            try {
                val loaded = client.load(next){mine==generation&&readerVisible}
                if (mine != generation) return@launch
                if (loaded.viewer?.name != before.viewer?.name) {
                    // A fresh response belongs to a different or expired identity.
                    // Clear the old private page before reloading the requested feed.
                    freshIdentity(loaded)
                    update{it.copy(page=null,viewer=loaded.viewer,loadingMore=false,refreshNeeded=true)}
                    load(ReaderRequest(before.path,LoadKind.Home));return@launch
                }
                val combined = when {
                    before.page is FeedPage && loaded is FeedPage -> before.page.copy(items=(before.page.items+loaded.items).distinctBy { it.id },next=loaded.next,viewer=loaded.viewer,unreadIds=before.page.unreadIds+loaded.unreadIds)
                    before.page is DirectoryPage && loaded is DirectoryPage -> before.page.copy(communities=(before.page.communities+loaded.communities).distinctBy { it.path },next=loaded.next,viewer=loaded.viewer)
                    else -> throw ProtocolException("The next page has a different type.")
                }
                usedPages += next.substringBefore('#')
                update { it.copy(page=combined,viewer=loaded.viewer,loadingMore=false,readerRetry=false) }
            } catch (e: CancellationException) { throw e }
            catch(e:Exception) {
                if(mine!=generation)return@launch
                if(e is SiteException&&e.status in setOf(401,403))invalidateReadAccess(e,before.path)
                else {retryPagination=true;update{it.copy(loadingMore=false,error=error(e),readerRetry=true)}}
            }
        }
    }

    fun login(name: String,key: String) {
        if (_state.value.working) return
        val target=pendingRequest?.path?:_state.value.path
        notifications.cancel();generation++;read?.cancel();history.clear();usedPages.clear();pendingRequest=null;retryPagination=false
        update { it.copy(working=true,loading=false,refreshing=false,loadingMore=false,error=null,notice=null,requestedPath=null,readerRetry=false) }
        viewModelScope.launch {
            try {
                val viewer=client.login(name,key)
                update { it.copy(viewer=viewer,page=null,working=false,canBack=false) }
                load(ReaderRequest(target,LoadKind.Home))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { update { it.copy(working=false,error=error(e)) } }
        }
    }
    fun logout() {
        val viewer = _state.value.viewer ?: return
        if (_state.value.working) return
        notifications.cancel();generation++;read?.cancel();history.clear();usedPages.clear();pendingRequest=null;retryPagination=false
        update { it.copy(working=true,error=null,notice=null,requestedPath=null,readerRetry=false,loading=false,refreshing=false,loadingMore=false) }
        viewModelScope.launch {
            var failure: String?=null
            try { client.logout(viewer) } catch (e: CancellationException) { client.forgetSession();throw e }
            catch (_: Exception) { failure="Signed out locally. The server sign-out could not be confirmed." }
            update { ReaderState(working=false,notice=failure) }
            load(ReaderRequest("/",LoadKind.Home))
            if(failure!=null) update { it.copy(notice=failure) }
        }
    }
    fun vote(item: Item,action: VoteAction) {
        val s=_state.value; val viewer=s.viewer ?: return
        if(s.working || s.loading || s.refreshing || s.refreshNeeded) return
        // A stale captured UI row cannot authorize a different current item.
        val actual=when(val page=s.page) { is FeedPage -> page.items.find{it.id==item.id};is ThreadPage -> page.story?.takeIf{it.id==item.id} ?: page.comments.find{it.id==item.id};else->null }
        if(actual!=item) return
        perform(if(action.reactionLabel!=null)"Reaction sent. Refresh to confirm it." else "Action sent. Refresh to confirm the latest score or bookmark.") { client.vote(viewer,item,action,s.path);null }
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
        generation++;read?.cancel();pendingRequest=null;retryPagination=false
        update { it.copy(working=true,loadingMore=false,error=null,notice=null,requestedPath=null,readerRetry=false) }
        viewModelScope.launch {
            try {
                val target=action() ?: _state.value.path
                update { it.copy(working=false,notice=success,refreshNeeded=true) }
                load(ReaderRequest(target,LoadKind.Refresh))
                update { it.copy(notice=success) }
            } catch(e:CancellationException){throw e}
            catch(e:Exception) {
                if (e is SiteException && e.status == 401) {
                    invalidateReadAccess(e,_state.value.path)
                } else update { it.copy(working=false,refreshNeeded=true,error=error(e)+" Reload before trying again; no request is retried automatically.") }
            }
        }
    }
}
