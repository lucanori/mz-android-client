package it.mz.client

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import it.mz.client.core.*
import java.util.Date
import kotlinx.coroutines.launch

/** This screen alone owns the chat loop. RESUMED, rather than STARTED,
 * avoids presence requests while the app is obscured or in the background. */
@Composable internal fun ChatScreen(actor:String,onClose:()->Unit,link:(String)->Unit,sessionOverride:ChatSession?=null) {
    val context=LocalContext.current
    val owner=LocalLifecycleOwner.current
    val session=remember(actor,sessionOverride){sessionOverride?:ChatSession({MzClient(EncryptedSessionStore(context.applicationContext))})}
    val state by session.state.collectAsStateWithLifecycle()
    var reconnect by remember{mutableIntStateOf(0)}
    var confirmJoin by remember{mutableStateOf(false)}
    var confirmLong by remember{mutableStateOf(false)}
    var confirmLeave by remember{mutableStateOf(false)}
    val close={
        if(state.busy||state.uncertain)confirmLeave=true else onClose()
    }
    BackHandler(onBack=close)
    LaunchedEffect(owner,session,actor,reconnect) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){session.run(actor)}
    }
    val lazy=rememberLazyListState()
    val scrollScope=rememberCoroutineScope()
    var lastDisplayed by remember{mutableStateOf<String?>(null)}
    var oldCount by remember{mutableIntStateOf(0)}
    val rows=state.log.lines
    LaunchedEffect(rows.lastOrNull()?.id,rows.size) {
        val previous=lastDisplayed
        val lastVisible=lazy.layoutInfo.visibleItemsInfo.lastOrNull()?.index?:0
        if(rows.isNotEmpty()&&(previous==null||lastVisible>=oldCount-1)&&rows.last().id!=previous) {
            lazy.scrollToItem(rows.size)
        }
        lastDisplayed=rows.lastOrNull()?.id
        oldCount=rows.size
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal=8.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick=close){Text("‹ Back")}
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Text("Home chat",style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
                    Text(if(state.connected)"${state.log.active} active · last 1,000 messages" else if(state.running)"Connecting…" else "Disconnected",
                        style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
                }
                state.log.balance?.let{Text("$it streetcred",style=MaterialTheme.typography.labelMedium)}
            }
            if(state.error!=null) {
                Surface(color=MaterialTheme.colorScheme.errorContainer) {
                    Column(Modifier.fillMaxWidth().padding(10.dp)) {
                        Text(state.error!!,style=MaterialTheme.typography.bodySmall)
                        if(!state.running&&!state.denied)TextButton(onClick={reconnect++}){Text("Reconnect")}
                    }
                }
            }
            if(state.uncertain)Text("A previous action may have reached the server. Check the conversation before sending again. A paid retry must use the unchanged draft, within the room's deduplication window.",
                Modifier.padding(10.dp),style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.error)
            LazyColumn(state=lazy,modifier=Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(bottom=8.dp)) {
                item("history") {
                    Box(Modifier.fillMaxWidth().padding(4.dp),contentAlignment=Alignment.Center) {
                        if(state.log.older.isNotEmpty())TextButton(onClick={session.older()},enabled=state.connected&&!state.busy){Text("Load earlier messages")}
                        else if(state.connected)Text(if(rows.isEmpty())"No messages yet" else "Start of chat history",style=MaterialTheme.typography.bodySmall)
                    }
                }
                items(rows,key={it.id}) { row ->
                    ChatMessage(row,state.log.avatars[row.name],link)
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.28f))
                }
            }
            if(rows.isNotEmpty()&&lazy.canScrollForward) {
                TextButton(onClick={scrollScope.launch{lazy.animateScrollToItem(rows.size)}},modifier=Modifier.align(Alignment.End)){Text("Back to live")}
            }
            val terms=state.terms
            if(terms!=null&&!state.denied) {
                HorizontalDivider()
                if(state.log.participating) {
                    Column(Modifier.fillMaxWidth().padding(10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        val long=ChatText.long(state.draft,terms.included)
                        OutlinedTextField(value=state.draft,onValueChange={if(it.codePointCount(0,it.length)<=terms.limit)session.draft(it)},
                            label={Text("Message #home…")},modifier=Modifier.fillMaxWidth(),enabled=!state.busy,minLines=1,maxLines=5)
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text(if(long)"Long message · ${terms.longCost} streetcred" else "Anyone here can save a copy.",
                                Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                            Button(onClick={if(long)confirmLong=true else session.send()},enabled=state.canWrite&&ChatText.valid(state.draft,terms.limit)) {
                                Text(if(long)"Send · ${terms.longCost}" else "Send")
                            }
                        }
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(12.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text("Read only",fontWeight=FontWeight.Bold)
                            Text("Join for ${terms.hours} hours to write. No automatic renewal.",style=MaterialTheme.typography.bodySmall)
                        }
                        Button(onClick={confirmJoin=true},enabled=state.canJoin){Text("Join · ${terms.joinCost}")}
                    }
                }
            }
        }
        if(confirmJoin)state.terms?.let{terms->
            AlertDialog(onDismissRequest={confirmJoin=false},title={Text("Join Home chat?")},
                text={Text("Pay ${terms.joinCost} streetcred to write for ${terms.hours} hours. No automatic renewal. Anyone here can save a copy of the chat.")},
                confirmButton={Button(enabled=state.canJoin,onClick={confirmJoin=false;session.join(terms.joinCost)}){Text("Join for ${terms.joinCost} streetcred")}},
                dismissButton={TextButton(onClick={confirmJoin=false}){Text("Keep reading")}})
        }
        if(confirmLong)state.terms?.let{terms->
            AlertDialog(onDismissRequest={confirmLong=false},title={Text("Send this long message?")},
                text={Text("This message costs ${terms.longCost} streetcred. Messages up to ${terms.included} characters and three nonempty lines are included.")},
                confirmButton={Button(enabled=state.canWrite,onClick={confirmLong=false;session.send(terms.longCost)}){Text("Send · ${terms.longCost}")}},
                dismissButton={TextButton(onClick={confirmLong=false}){Text("Keep editing")}})
        }
        if(confirmLeave)AlertDialog(onDismissRequest={confirmLeave=false},title={Text("Leave chat?")},
            text={Text("Leaving stops all chat requests and discards the local draft. If a message or payment was submitted, check the room before sending again.")},
            confirmButton={Button(onClick={confirmLeave=false;onClose()}){Text("Leave")}},
            dismissButton={TextButton(onClick={confirmLeave=false}){Text("Stay")}})
    }
}

@Composable private fun ChatMessage(row:ChatLine,avatar:PixelAvatar?,link:(String)->Unit) {
    val context=LocalContext.current
    Row(Modifier.fillMaxWidth().padding(10.dp),horizontalArrangement=Arrangement.spacedBy(9.dp),verticalAlignment=Alignment.Top) {
        if(!row.removed)Avatar(Author(row.name,avatar=avatar))
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if(row.removed)"Message removed" else row.name,fontWeight=FontWeight.SemiBold,color=MaterialTheme.colorScheme.primary,modifier=Modifier.weight(1f))
                val stamp=row.id.substringBefore('-').toLongOrNull()?:0
                Text(android.text.format.DateFormat.getTimeFormat(context).format(Date(stamp)),fontFamily=FontFamily.Monospace,style=MaterialTheme.typography.labelSmall)
            }
            if(!row.removed)RichBody(row.body,link)
            val labels=listOf("♥","Funny","Insightful","Thanks","WTF","Sad")
            if(!row.removed&&row.counts.any{it>0})Text(row.counts.mapIndexedNotNull{i,n->if(n>0)"${labels[i]} $n" else null}.joinToString(" · "),style=MaterialTheme.typography.labelSmall)
        }
    }
}
