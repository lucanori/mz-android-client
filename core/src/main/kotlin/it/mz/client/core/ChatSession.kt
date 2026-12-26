package it.mz.client.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull

interface ChatTransport {
    suspend fun enter(actor:String):ChatTerms
    suspend fun sync(terms:ChatTerms,action:ChatAction,cursor:String,revision:String):ChatPage
    suspend fun close()
}

data class ChatState(
    val terms:ChatTerms?=null,val log:ChatLog=ChatLog(),val running:Boolean=false,val connected:Boolean=false,
    val busy:Boolean=false,val error:String?=null,val denied:Boolean=false,val draft:String="",
    val uncertain:Boolean=false,val paidIntent:ChatAction.Send?=null,val paidIntentAt:Long=0
) {
    val canWrite get()=running&&connected&&!busy&&terms!=null&&log.participating
    val canJoin get()=running&&connected&&!busy&&terms!=null&&!log.participating
}

/** One foreground owner. There is no coroutine until run() is called by the visible chat route.
 * The caller cancels run when the route leaves RESUMED. No queued action survives cancellation. */
class ChatSession(private val create:()->ChatTransport,private val pollMillis:Long=2_000) {
    private val _state=MutableStateFlow(ChatState())
    val state=_state.asStateFlow()
    private var queue:Channel<ChatAction>?=null
    private var owner:String?=null
    private fun update(block:(ChatState)->ChatState){_state.value=block(_state.value)}
    fun draft(text:String) {
        if(_state.value.busy)return
        update { s ->
            val same=s.paidIntent?.text==text
            s.copy(draft=text,error=if(s.uncertain)s.error else null,paidIntent=if(same)s.paidIntent else null,paidIntentAt=if(same)s.paidIntentAt else 0,uncertain=if(text==s.draft)s.uncertain else false)
        }
    }
    private fun offer(action:ChatAction,prepare:(ChatState)->ChatState={it}):Boolean {
        val channel=queue?:return false
        val before=_state.value
        if(!before.running||!before.connected||before.busy)return false
        // A waiting receiver may resume inline on Main.immediate. Publish pending
        // state (including the paid nonce) BEFORE sending, so its receipt is final.
        val pending=prepare(before).copy(busy=true,error=null)
        if(!_state.compareAndSet(before,pending))return false
        if(!channel.trySend(action).isSuccess) {
            _state.compareAndSet(pending,before)
            return false
        }
        return true
    }
    fun older():Boolean {
        val s=_state.value
        return s.running&&s.connected&&s.log.older.isNotEmpty()&&offer(ChatAction.Older)
    }
    fun join(confirmedCost:Int):Boolean {
        val s=_state.value
        val terms=s.terms?:return false
        if(!s.canJoin||confirmedCost!=terms.joinCost)return false
        return offer(ChatAction.Join(confirmedCost))
    }
    fun send(confirmedLongCost:Int?=null):Boolean {
        val s=_state.value
        val terms=s.terms?:return false
        if(!s.canWrite||!ChatText.valid(s.draft,terms.limit))return false
        val paid=ChatText.long(s.draft,terms.included)
        if(paid&&confirmedLongCost!=terms.longCost||!paid&&confirmedLongCost!=null)return false
        if(paid&&s.uncertain&&s.paidIntent?.text==s.draft&&System.nanoTime()-s.paidIntentAt>=60L*60*1_000_000_000L) {
            update{it.copy(error="The paid retry window expired. Check the room before editing your draft.")};return false
        }
        val action=if(paid) s.paidIntent?.takeIf{it.text==s.draft&&it.cost==terms.longCost}
            ?:ChatAction.Send(s.draft,terms.longCost,ChatText.nonce()) else ChatAction.Send(s.draft)
        return offer(action){before->
            if(paid)before.copy(paidIntent=action,paidIntentAt=if(before.paidIntent==action)before.paidIntentAt else System.nanoTime()) else before
        }
    }
    private fun clearConversation(denied:Boolean,error:String?) {
        update{it.copy(log=ChatLog(),terms=null,connected=false,busy=false,denied=denied,error=error,draft=if(denied)"" else it.draft,
            paidIntent=if(denied)null else it.paidIntent,paidIntentAt=if(denied)0 else it.paidIntentAt,uncertain=if(denied)false else it.uncertain)}
    }
    suspend fun run(actor:String) {
        check(queue==null){"Chat already has a visible owner"}
        if(owner!=actor){_state.value=ChatState();owner=actor}
        val channel=Channel<ChatAction>(1)
        queue=channel
        var transport:ChatTransport?=null
        var inFlight:ChatAction?=null
        update{it.copy(running=true,connected=false,log=ChatLog(),terms=null,busy=false,denied=false,error=if(it.uncertain)"No confirmation received. Check the room before retrying." else null)}
        try {
            val current=create()
            transport=current
            val terms=current.enter(actor)
            if(!terms.actor.equals(actor,true))throw SiteException(401,"Chat account changed. Sign in again.")
            update{it.copy(terms=terms)}
            var next:ChatAction=ChatAction.Read
            while(true) {
                val action=next
                inFlight=action
                var wait=pollMillis
                try {
                    val log=_state.value.log
                    val cursor=if(action==ChatAction.Older)log.older else log.cursor
                    val page=current.sync(terms,action,cursor,log.revision)
                    val combined=log.apply(page,action)
                    update{it.copy(log=combined,connected=true,busy=if(action==ChatAction.Read)it.busy else false,
                        error=if(action==ChatAction.Read&&it.uncertain)it.error else null,
                        draft=if(action is ChatAction.Send&&it.draft==action.text)"" else it.draft,
                        paidIntent=if(action is ChatAction.Send)null else it.paidIntent,paidIntentAt=if(action is ChatAction.Send)0 else it.paidIntentAt,
                        uncertain=if(action is ChatAction.Send||action is ChatAction.Join)false else it.uncertain)}
                    inFlight=null
                } catch(e:TimeoutCancellationException) {
                    update{it.copy(connected=false,busy=false,uncertain=it.uncertain||action is ChatAction.Send||action is ChatAction.Join,
                        error=if(action is ChatAction.Send||action is ChatAction.Join)"No confirmation received. Check the room before retrying." else "Chat timed out. Reconnecting…")}
                    inFlight=null;channel.tryReceive();wait=5_000
                } catch(e:CancellationException){throw e}
                catch(e:SiteException) {
                    inFlight=null
                    if(e.status==401||e.status==403){clearConversation(true,e.message);return}
                    if(e.status==402)update{it.copy(log=it.log.copy(passUntil=0),busy=false,error=e.message,connected=true)}
                    else update{it.copy(connected=false,busy=false,error=e.message,uncertain=it.uncertain||(e.status>=500&&(action is ChatAction.Send||action is ChatAction.Join)))}
                    channel.tryReceive()
                    wait=maxOf(5_000,(e.retryAfter?.toLong()?:0)*1_000)
                } catch(e:ProtocolException) {
                    val possible=action is ChatAction.Send||action is ChatAction.Join
                    update{it.copy(uncertain=it.uncertain||possible)}
                    inFlight=null
                    clearConversation(false,if(possible)"No confirmation received. Check the room before retrying." else e.message)
                    return
                } catch(_:Exception) {
                    update{it.copy(connected=false,busy=false,uncertain=it.uncertain||action is ChatAction.Send||action is ChatAction.Join,
                        error=if(action is ChatAction.Send||action is ChatAction.Join)"No confirmation received. Check the room before retrying." else "Chat unavailable. Reconnecting…")}
                    inFlight=null;channel.tryReceive();wait=5_000
                }
                next=withTimeoutOrNull(wait){channel.receive()}?:ChatAction.Read
            }
        } catch(e:TimeoutCancellationException){clearConversation(false,"Chat unavailable. Reopen to retry.")}
        catch(e:CancellationException){throw e}
        catch(e:SiteException){clearConversation(e.status==401||e.status==403,e.message)}
        catch(_:Exception){clearConversation(false,"Chat unavailable. Reopen to retry.")}
        finally {
            // An action may have reached the server just before foreground cancellation.
            // Never replay it. Keep a paid nonce only for the exact unchanged text.
            val possible=inFlight is ChatAction.Send||inFlight is ChatAction.Join
            channel.cancel()
            // Clear conversation before cleanup and reject any new action. Retain
            // ownership (and running=true, suppressing reconnect) until the
            // cancelled transport has actually been closed.
            update{it.copy(connected=false,busy=false,terms=null,log=ChatLog(),
                uncertain=it.uncertain||possible,error=if(possible)"No confirmation received. Check the room before retrying." else it.error)}
            try { withContext(NonCancellable + Dispatchers.IO) { transport?.close() } }
            finally {
                queue=null
                update{it.copy(running=false)}
            }
        }
    }
}
