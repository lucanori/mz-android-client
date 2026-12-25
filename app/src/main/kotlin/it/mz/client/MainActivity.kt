@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package it.mz.client

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import it.mz.client.core.*

class MainActivity : ComponentActivity() {
    private lateinit var model: MzViewModel
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),navigationBarStyle=SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        model=ViewModelProvider(this)[MzViewModel::class.java]
        if(intent.action==NotificationSettings.INBOX_ACTION) model.home(Inbox.UNREAD_PATH)
        setContent { MzTheme { MzApp(model) } }
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.action==NotificationSettings.INBOX_ACTION) model.home(Inbox.UNREAD_PATH)
    }
}

private val Night=Color(0xFF1F1B48)
private val Sun=Color(0xFFFFDC76)
private val Sky=Color(0xFF372F81)
private val light=lightColorScheme(primary=Color(0xFF5245A8),onPrimary=Color.White,
    surface=Color(0xFFFFFEFA),onSurface=Color(0xFF24243E),surfaceVariant=Color(0xFFF5F4FA),onSurfaceVariant=Color(0xFF63647A),
    background=Color(0xFFE7E6F0),onBackground=Color(0xFF24243E),outline=Color(0xFFC6C5D6))
private val dark=darkColorScheme(primary=Color(0xFFC2B6FF),onPrimary=Night,
    surface=Color(0xFF20212C),onSurface=Color(0xFFF1F0EB),surfaceVariant=Color(0xFF2C2D3E),onSurfaceVariant=Color(0xFFB9BACE),
    background=Color(0xFF14151D),onBackground=Color(0xFFF1F0EB),outline=Color(0xFF59596F))
@Composable internal fun MzTheme(content:@Composable ()->Unit) = MaterialTheme(colorScheme=if(isSystemInDarkTheme())dark else light,content=content)

private fun openBrowser(context: Context,url: String) {
    val safe=Routes.link(url) ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(safe)).addCategory(Intent.CATEGORY_BROWSABLE)) }
}
private fun share(context: Context,url: String) {
    val safe=Routes.link(url) ?: return
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,safe),"Share link"))
}
@Composable private fun Pixel(id:Int,description:String?,modifier:Modifier=Modifier,stretch:Boolean=false) {
    Image(bitmap=ImageBitmap.imageResource(id),contentDescription=description,modifier=modifier,
        contentScale=if(stretch)ContentScale.FillBounds else ContentScale.Fit,filterQuality=FilterQuality.None)
}
@Composable internal fun Avatar(author:Author?) {
    val artwork=author?.avatar
    if(artwork!=null) {
        val image=remember(artwork) { Bitmap.createBitmap(artwork.argb.toIntArray(),16,16,Bitmap.Config.ARGB_8888).asImageBitmap() }
        Image(image,contentDescription=null,modifier=Modifier.size(28.dp),filterQuality=FilterQuality.None)
    } else if(author!=null) {
        Box(Modifier.size(28.dp).background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
            Text(author.name.take(1).uppercase(),fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,fontSize=13.sp)
        }
    }
}

private data class ConfirmVote(val item:Item,val action:VoteAction)
@Composable private fun MzApp(model:MzViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val context=LocalContext.current
    var login by remember { mutableStateOf(false) }
    var enteredChatActor by remember { mutableStateOf<String?>(null) }
    val chatOpen=enteredChatActor!=null&&enteredChatActor==state.viewer?.name
    LaunchedEffect(state.viewer?.name,enteredChatActor){if(enteredChatActor!=null&&!chatOpen)enteredChatActor=null}
    val lifecycleOwner=LocalLifecycleOwner.current
    var activityChecked by remember{mutableLongStateOf(-1L)}
    LaunchedEffect(state.chatActivityEpoch,chatOpen,lifecycleOwner) {
        val epoch=state.chatActivityEpoch
        if(!chatOpen&&epoch>0)lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if(activityChecked!=epoch){activityChecked=epoch;model.checkChatActivity(epoch)}
        }
    }
    var confirmation by remember { mutableStateOf<ConfirmVote?>(null) }
    var reply by remember { mutableStateOf<CommentTarget?>(null) }
    var submittedComment by remember { mutableStateOf(false) }
    val link:(String)->Unit = { url -> Routes.native(url,state.path)?.let(model::navigate) ?: openBrowser(context,url) }
    val action:(Item,VoteAction)->Unit = { item,vote ->
        if(state.viewer==null) login=true
        else if(vote==VoteAction.Save || vote==VoteAction.Undo) model.vote(item,vote)
        else confirmation=ConfirmVote(item,vote)
    }
    BackHandler(enabled=!chatOpen&&(state.canBack || state.working)) { model.back() }
    val chatActor=state.viewer?.name
    if(chatOpen&&chatActor!=null) {
        ChatScreen(chatActor,onClose={enteredChatActor=null;model.refresh()},link={openBrowser(context,it)})
        return
    }
    LaunchedEffect(state.notice,state.working) {
        if(submittedComment && !state.working && state.notice?.startsWith("Comment sent.")==true) { reply=null;submittedComment=false }
    }
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Masthead(state,model,login={login=true},open={link(it)},openChat={if(state.viewer==null)login=true else enteredChatActor=state.viewer?.name})
            if(state.error!=null) MessageBar(state.error!!,true,model::dismissMessage)
            if(state.notice!=null) MessageBar(state.notice!!,false,model::dismissMessage)
            if(state.working) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(state.path.substringBefore('?')=="/search") SearchBar(state.path, false,model::navigate)
            if(Routes.isDirectory(state.path)) SearchBar(state.path,true,model::navigate)
            if(state.loading && state.page==null) Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){CircularProgressIndicator()}
            else if(state.page==null) Box(Modifier.fillMaxSize().padding(20.dp),contentAlignment=Alignment.Center){
                Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("Nothing to display yet",style=MaterialTheme.typography.titleMedium)
                    Button(onClick=model::refresh,enabled=!state.working){Text("Retry")}
                    if(state.viewer==null) TextButton(onClick={login=true}){Text("Log in")}
                    TextButton(onClick={openBrowser(context,Routes.SITE+state.path)}){Text("Open website")}
                }
            } else {
                val page=state.page!!
                PullToRefreshBox(isRefreshing=state.refreshing,onRefresh=model::refresh,modifier=Modifier.weight(1f).fillMaxWidth()) {
                    key(state.path.substringBefore('#')) { PageContent(page,state,model::more,model::navigate,link,action,
                        reply={reply=it;submittedComment=false},login={login=true},share={share(context,it)},markRead=model::markRead) }
                }
            }
        }
    }
    if(login) LoginDialog(onDismiss={login=false},onSubmit={name,key->login=false;model.login(name,key)})
    confirmation?.let { c ->
        val description=if(c.action==VoteAction.Down) "Downvote for ${c.item.controls.downCost} streetcred?" else "Upvote for 2 streetcred?"
        AlertDialog(onDismissRequest={confirmation=null},title={Text(description)},text={Text("The real site applies the vote and its current rules. A vote is not retried automatically.")},
            confirmButton={Button(onClick={confirmation=null;model.vote(c.item,c.action)}){Text("Confirm")}},
            dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})
    }
    reply?.let { target ->
        key(target) { CommentDialog(state.working,state.refreshNeeded,state.error, state.viewer?.name.orEmpty(),
            onDismiss={if(!state.working){reply=null;submittedComment=false}},onSubmit={body->submittedComment=true;model.comment(target,body)}) }
    }
}

@Composable private fun Masthead(state:ReaderState,model:MzViewModel,login:()->Unit,open:(String)->Unit,openChat:()->Unit) {
    var accountMenu by remember { mutableStateOf(false) }
    val context=LocalContext.current
    val notificationSettings=remember(context){NotificationSettings(context)}
    var notificationsEnabled by remember { mutableStateOf(notificationSettings.enabled) }
    val permission=androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()){granted->
        if(granted)state.viewer?.let{notificationsEnabled=notificationSettings.setEnabled(true,it.name)}
    }
    LaunchedEffect(state.viewer?.name){notificationsEnabled=notificationSettings.enabled}
    val current=state.path.substringBefore('?').substringBefore('#')
    Column(Modifier.fillMaxWidth().background(Night)) {
        Box(Modifier.height(78.dp).fillMaxWidth().background(Sky)) {
            Pixel(R.drawable.mz_sky,null,Modifier.matchParentSize(),stretch=true)
            Row(Modifier.fillMaxSize().padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(Modifier.weight(1f).clickable(enabled=!state.working){model.home("/")}.semantics{contentDescription="Macchina Zero home"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Pixel(R.drawable.mz_computer,null,Modifier.size(48.dp,43.dp))
                    Column(Modifier.weight(1f)) {
                        Pixel(R.drawable.mz_logo,"Macchina Zero",Modifier.fillMaxWidth().height(24.dp))
                        Text("News & discussion from Italy",color=Color(0xFFE3DDFA),fontFamily=FontFamily.Monospace,fontSize=11.sp,maxLines=2)
                    }
                }
                if(state.page?.chatAvailable==true) Box {
                    IconButton(onClick=openChat,enabled=!state.working&&!state.loading&&!state.refreshing,modifier=Modifier.semantics{contentDescription=if(state.chatActive)"Home chat, active" else "Home chat"}) {
                        Pixel(R.drawable.mz_chat,null,Modifier.size(28.dp))
                    }
                    if(state.chatActive)Box(Modifier.align(Alignment.TopEnd).padding(top=7.dp,end=5.dp).size(8.dp).background(Color(0xFF9CEDDB),androidx.compose.foundation.shape.CircleShape))
                }
                Box {
                    TextButton(onClick={if(state.viewer==null)login() else accountMenu=true},enabled=!state.working,
                        colors=ButtonDefaults.textButtonColors(contentColor=Sun)) {
                        Text(state.viewer?.name ?: "Log in",fontFamily=FontFamily.Monospace,maxLines=1)
                    }
                    DropdownMenu(expanded=accountMenu,onDismissRequest={accountMenu=false}) {
                        val viewer=state.viewer
                        if(viewer!=null) {
                            DropdownMenuItem(text={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)){Pixel(R.drawable.mz_coin,null,Modifier.size(18.dp));Text("${viewer.balance ?: "—"} streetcred")}},onClick={accountMenu=false},enabled=false)
                            DropdownMenuItem(text={Text("My profile")},onClick={accountMenu=false;open("/u/${viewer.name}")})
                            DropdownMenuItem(text={Text("Bookmarked stories")},onClick={accountMenu=false;model.home("/saved")})
                            DropdownMenuItem(text={Text("Following")},onClick={accountMenu=false;model.home("/following")})
                            DropdownMenuItem(text={Text("Replies / inbox")},onClick={accountMenu=false;model.home(Inbox.UNREAD_PATH)})
                            DropdownMenuItem(text={Text(if(notificationsEnabled)"Reply notifications: on" else "Reply notifications: off")},
                                onClick={accountMenu=false
                                    if(notificationsEnabled){notificationSettings.cancel();notificationsEnabled=false}
                                    else if(android.os.Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
                                        permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                    else notificationsEnabled=notificationSettings.setEnabled(true,viewer.name)
                                })
                            DropdownMenuItem(text={Text("Account on website")},onClick={accountMenu=false;openBrowser(context,Routes.SITE+"/account")})
                            DropdownMenuItem(text={Text("Log out")},onClick={accountMenu=false;model.logout()})
                        }
                    }
                }
            }
        }
        val tabs=listOf("Top" to "/","New" to "/new","Comments" to "/comments","Communities" to "/communities","Search" to "/search")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
            if(state.canBack) TextButton(onClick={model.back()},enabled=!state.working,colors=ButtonDefaults.textButtonColors(contentColor=Sun)){Text("‹ Back")}
            for((label,path) in tabs) {
                val selected=current==path || (path=="/communities" && Routes.isCommunity(current))
                Column(Modifier.selectable(selected=selected,enabled=!state.working,role=Role.Tab,onClick={model.home(path)}).height(48.dp).padding(horizontal=10.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
                    Spacer(Modifier.weight(1f));Text(label,color=if(selected)Sun else Color(0xFFE5E3FC),fontSize=13.sp,fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold);Spacer(Modifier.weight(1f));Box(Modifier.height(3.dp).width(28.dp).background(if(selected)Sun else Color.Transparent))
                }
            }
        }
    }
}
@Composable private fun MessageBar(text:String,error:Boolean,dismiss:()->Unit) {
    Surface(color=if(error)MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(start=12.dp,top=5.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(text,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
            TextButton(onClick=dismiss){Text("Dismiss")}
        }
    }
}
@Composable private fun SearchBar(path:String,directory:Boolean,go:(String)->Unit) {
    val initial=remember(path){runCatching{Uri.parse(Routes.SITE+path).getQueryParameter("q")}.getOrNull().orEmpty()}
    var query by remember(path){mutableStateOf(initial)}
    val search={if(query.isNotBlank())go(if(directory)Routes.communitySearch(query) else Routes.search(query))}
    Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(10.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query,{query=it.take(259)},Modifier.weight(1f),label={Text(if(directory)"Find a community" else "Search story titles")},singleLine=true,
            keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),keyboardActions=KeyboardActions(onSearch={search()}))
        Button(onClick=search,enabled=query.isNotBlank()){Text("Search")}
    }
    if(!directory) Text("Keyword, site:example.com, or author:name",Modifier.padding(horizontal=12.dp,vertical=4.dp),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable internal fun PageContent(page:Page,state:ReaderState,more:()->Unit,navigate:(String)->Unit,link:(String)->Unit,
    action:(Item,VoteAction)->Unit,reply:(CommentTarget)->Unit,login:()->Unit,share:(String)->Unit,markRead:()->Unit) {
    val lazy=rememberLazyListState()
    val collapsed=remember(page.path.substringBefore('#')){mutableStateListOf<Long>()}
    val thread=page as? ThreadPage
    val visible=remember(thread?.comments,collapsed.toList()) {
        if(thread==null)emptyList() else {
            val byId=thread.comments.associateBy{it.id}
            thread.comments.filter { comment ->
                var parent=comment.parent; var steps=0; var hidden=false
                while(parent!=null && steps++<thread.comments.size) {
                    if(parent in collapsed){hidden=true;break};parent=byId[parent]?.parent
                }
                !hidden
            }
        }
    }
    val anchor=Routes.commentAnchor(state.path)
    LaunchedEffect(anchor,thread?.id,visible.size) {
        if(anchor!=null && thread!=null){val index=visible.indexOfFirst{it.id==anchor};if(index>=0)lazy.scrollToItem(index+1)}
    }
    val enabled=!state.working && !state.loading && !state.refreshing && !state.refreshNeeded
    LazyColumn(state=lazy,modifier=Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),contentPadding=PaddingValues(bottom=18.dp)) {
        when(page) {
            is FeedPage -> {
                if(page.title!=null || page.profile!=null) item("heading") { ProfileHeading(page.title,page.profile) }
                if(page.path.startsWith("/replies")) item("inbox-tabs") {
                    InboxTabs(page.path,navigate)
                    if(page.unreadIds.isNotEmpty() && state.viewer!=null)TextButton(onClick=markRead,enabled=enabled,modifier=Modifier.padding(horizontal=10.dp)){Text("Mark ${page.unreadIds.size.coerceAtMost(100)} loaded replies read")}
                }
                if(page.items.isEmpty()) item("empty") { Empty(page.message ?: "Nothing here yet.") }
                items(page.items,key={"item-${it.id}"}) { item ->
                    when(item) {
                        is Story -> StoryRow(item,enabled,link,action,share)
                        is Comment -> CommentRow(item,false,false,enabled,link,action,reply,share,{})
                    }
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.45f))
                }
                if(page.next!=null) item("more") { More(state.loadingMore,more) }
            }
            is DirectoryPage -> {
                item("title"){Text("Communities",Modifier.padding(14.dp),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)}
                items(page.communities,key={it.path}) { community ->
                    Row(Modifier.fillMaxWidth().clickable{link(community.path)}.padding(horizontal=14.dp,vertical=14.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(community.name,Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
                        Text(community.postCount.orEmpty(),fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    };HorizontalDivider()
                }
                if(page.communities.isEmpty())item("empty"){Empty(page.message ?: "No communities found.")}
                if(page.next!=null)item("more"){More(state.loadingMore,more)}
            }
            is ThreadPage -> {
                item("thread-lead") {
                    page.story?.let { StoryRow(it,enabled,link,action,share,detail=true) } ?: Empty("Discussion of a deleted story")
                    if(page.body.isNotEmpty()) RichBody(page.body,link,Modifier.padding(horizontal=14.dp,vertical=6.dp))
                    HorizontalDivider()
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.Center) {
                        Text(page.count?.let{"$it comments"}?:"Comments",Modifier.align(Alignment.CenterVertically).padding(horizontal=4.dp),fontWeight=FontWeight.Bold)
                        TextButton(onClick={navigate("/item/${page.id}")}){Text("Thread")}
                        TextButton(onClick={navigate("/item/${page.id}?show=new")}){Text("Newest")}
                        if(collapsed.isNotEmpty())TextButton(onClick={collapsed.clear()}){Text("Expand all")}
                        if(page.reply!=null)page.reply?.let { target -> TextButton(onClick={reply(target)},enabled=enabled){Text("Comment · 1")} }
                        else if(page.viewer==null && !page.closed)TextButton(onClick=login){Text("Log in to comment")}
                    }
                    if(page.closed)Empty("This discussion is closed.")
                    else if(page.viewer!=null && page.reply==null)Empty("Commenting is unavailable under the site's current rules.")
                    if(page.comments.isEmpty())Empty(page.message?:"No comments yet.")
                }
                items(visible,key={"c${it.id}"}) { comment ->
                    CommentRow(comment,true,comment.id in collapsed,enabled,link,action,reply,share,{if(comment.id in collapsed)collapsed.remove(comment.id)else collapsed.add(comment.id)})
                    HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.35f))
                }
            }
        }
    }
}
@Composable private fun InboxTabs(path:String,navigate:(String)->Unit) {
    val tabs=listOf("Unread" to "unread","My comments" to "comments","Subscribed" to "subscribed","All replies" to "all")
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        for((label,mode)in tabs) FilterChip(selected=path.contains("show=$mode"),onClick={navigate("/replies?show=$mode")},label={Text(label)})
    }
}
@Composable private fun ProfileHeading(title:String?,profile:Profile?) {
    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(profile!=null)Avatar(Author(profile.name,avatar=profile.avatar))
            Text(profile?.name ?: title.orEmpty(),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        }
        profile?.description?.let{Text(it,style=MaterialTheme.typography.bodyMedium)}
    }
}
@Composable private fun Empty(text:String){Text(text,Modifier.fillMaxWidth().padding(16.dp),color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)}
@Composable private fun More(busy:Boolean,more:()->Unit){Box(Modifier.fillMaxWidth().padding(10.dp),contentAlignment=Alignment.Center){if(busy)CircularProgressIndicator(Modifier.size(26.dp))else OutlinedButton(onClick=more){Text("More")}}}

@Composable private fun StoryRow(story:Story,enabled:Boolean,link:(String)->Unit,action:(Item,VoteAction)->Unit,share:(String)->Unit,detail:Boolean=false) {
    Row(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=13.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.Top) {
        Score(story,enabled,action)
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            if(story.pinned)Text("PINNED",fontSize=11.sp,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.primary)
            Text(story.title,if(detail)Modifier.fillMaxWidth() else Modifier.fillMaxWidth().clickable{link(story.path)},style=if(detail)MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
            story.external?.let { external -> Text(story.domain?.let{"$it ↗"}?:"Open source ↗",Modifier.clickable{link(external)}.padding(vertical=4.dp),fontSize=13.sp,color=MaterialTheme.colorScheme.primary,textDecoration=TextDecoration.Underline) }
            Byline(story.author,story.age,link,story.community)
            FlowRow(horizontalArrangement=Arrangement.spacedBy(4.dp),verticalArrangement=Arrangement.Center) {
                if(!detail)TextButton(onClick={link(story.path)}){Text(story.commentCount?.let{"$it comments"}?:"Discussion")}
                if(story.controls.canSave)TextButton(onClick={action(story,VoteAction.Save)},enabled=enabled){Text(if(story.controls.saved)"Saved" else "Save")}
                TextButton(onClick={share(Routes.SITE+story.path)}){Text("Share")}
            }
        }
    }
}
@Composable private fun Score(item:Item,enabled:Boolean,action:(Item,VoteAction)->Unit) {
    Column(Modifier.widthIn(min=40.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        if(item.controls.up) TextButton(onClick={action(item,VoteAction.Up)},enabled=enabled,modifier=Modifier.size(48.dp).semantics{contentDescription="Upvote"},contentPadding=PaddingValues(0.dp)){Text("▲")}
        Text(item.score?.toString()?:"—",fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onSurfaceVariant,modifier=Modifier.semantics{contentDescription="Score ${item.score?:"unavailable"}"})
        if(item.controls.downCost!=null) TextButton(onClick={action(item,VoteAction.Down)},enabled=enabled,modifier=Modifier.size(48.dp).semantics{contentDescription="Downvote"},contentPadding=PaddingValues(0.dp)){Text("▼")}
        if(item.controls.undo)TextButton(onClick={action(item,VoteAction.Undo)},enabled=enabled,modifier=Modifier.size(48.dp).semantics{contentDescription="Undo vote"},contentPadding=PaddingValues(0.dp)){Text("↶")}
    }
}
@Composable private fun Byline(author:Author?,age:String,link:(String)->Unit,community:String?=null) {
    FlowRow(verticalArrangement=Arrangement.Center,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        if(author!=null) {
            val modifier=author.path?.let{Modifier.clickable{link(it)}}?:Modifier
            Row(modifier.padding(vertical=3.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                Avatar(author);Text(author.name,color=MaterialTheme.colorScheme.primary,fontSize=13.sp,fontWeight=FontWeight.Medium)
                if(author.moderator)Text("MOD",fontSize=10.sp,fontWeight=FontWeight.Bold)
            }
        }
        if(age.isNotBlank())Text(age,Modifier.align(Alignment.CenterVertically),fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
        if(community!=null)Text(community,Modifier.clickable{link(community)}.padding(vertical=4.dp),fontFamily=FontFamily.Monospace,fontSize=12.sp,color=MaterialTheme.colorScheme.primary)
    }
}
@Composable private fun CommentRow(comment:Comment,inThread:Boolean,collapsed:Boolean,enabled:Boolean,link:(String)->Unit,
    action:(Item,VoteAction)->Unit,reply:(CommentTarget)->Unit,share:(String)->Unit,toggle:()->Unit) {
    val indent=if(inThread)comment.depth.coerceIn(0,6)*8 else 0
    Column(Modifier.fillMaxWidth().padding(start=(12+indent).dp,end=12.dp,top=10.dp,bottom=8.dp)) {
        if(!inThread)comment.source?.let { source -> Text(source,Modifier.clickable(enabled=comment.path!=null){comment.path?.let(link)}.padding(bottom=4.dp),color=MaterialTheme.colorScheme.primary,fontSize=13.sp,fontWeight=FontWeight.SemiBold) }
        Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            Score(comment,enabled&&!collapsed,action)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)){Byline(comment.author,comment.age,link)}
                    if(inThread)TextButton(onClick=toggle,modifier=Modifier.size(48.dp).semantics{contentDescription=if(collapsed)"Expand comment" else "Collapse comment"},contentPadding=PaddingValues(0.dp)){Text(if(collapsed)"[+]" else "[−]",fontFamily=FontFamily.Monospace)}
                }
                if(collapsed)Text("Collapsed comment",fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                else {
                    when(comment.status){
                        Comment.Status.Live -> RichBody(comment.body,link)
                        Comment.Status.Deleted -> Text("This comment was deleted",fontStyle=FontStyle.Italic)
                        Comment.Status.Moderated -> Text("This comment was hidden by a moderator",fontStyle=FontStyle.Italic)
                        Comment.Status.Unavailable -> Text("This comment is unavailable",fontStyle=FontStyle.Italic)
                    }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                        if(!inThread)comment.path?.let { path -> TextButton(onClick={link(path)}){Text("Context")} }
                        comment.reply?.let { target -> TextButton(onClick={reply(target)},enabled=enabled){Text("Reply · 1")} }
                        if(comment.controls.canSave)TextButton(onClick={action(comment,VoteAction.Save)},enabled=enabled){Text(if(comment.controls.saved)"Saved" else "Save")}
                        comment.path?.let { path -> TextButton(onClick={share(Routes.SITE+path)}){Text("Share")} }
                    }
                }
            }
        }
    }
}
@Composable internal fun RichBody(blocks:List<RichBlock>,link:(String)->Unit,modifier:Modifier=Modifier) {
    val colors=MaterialTheme.colorScheme
    Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        for(block in blocks) {
            val annotated=buildAnnotatedString {
                for(span in block.spans) {
                    val style=SpanStyle(fontWeight=if(span.bold)FontWeight.Bold else null,fontStyle=if(span.italic)FontStyle.Italic else null,
                        fontFamily=if(span.code)FontFamily.Monospace else null)
                    val url=span.url
                    if(url!=null) withLink(LinkAnnotation.Clickable(url,TextLinkStyles(style=SpanStyle(color=colors.primary,textDecoration=TextDecoration.Underline)),linkInteractionListener={link(url)})){withStyle(style){append(span.text)}}
                    else withStyle(style){append(span.text)}
                }
            }
            if(block.kind==RichBlock.Kind.Code) Text(annotated,Modifier.fillMaxWidth().background(colors.surfaceVariant).horizontalScroll(rememberScrollState()).padding(8.dp),fontFamily=FontFamily.Monospace,fontSize=13.sp,softWrap=false)
            else Text(annotated,Modifier.fillMaxWidth().then(if(block.kind==RichBlock.Kind.Quote)Modifier.border(1.dp,colors.outline).padding(8.dp)else Modifier),style=if(block.kind==RichBlock.Kind.Heading)MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,fontWeight=if(block.kind==RichBlock.Kind.Heading)FontWeight.Bold else FontWeight.Normal)
        }
    }
}
@Composable private fun LoginDialog(onDismiss:()->Unit,onSubmit:(String,String)->Unit) {
    var name by remember{mutableStateOf("")};var key by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest=onDismiss,title={Text("Log in to Macchina Zero")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text("Use your existing username and access key. The key is never stored in the app.")
            OutlinedTextField(name,{name=it.take(16)},label={Text("Username")},singleLine=true)
            OutlinedTextField(key,{key=it.take(64)},label={Text("Access key")},singleLine=true,visualTransformation=PasswordVisualTransformation())
        }
    },confirmButton={Button(onClick={val secret=key;key="";onSubmit(name,secret)},enabled=name.trim().length>=3&&key.isNotBlank()){Text("Log in")}},dismissButton={TextButton(onClick={key="";onDismiss()}){Text("Cancel")}})
}
@Composable private fun CommentDialog(busy:Boolean,refreshNeeded:Boolean,error:String?,name:String,onDismiss:()->Unit,onSubmit:(String)->Unit) {
    var body by remember{mutableStateOf("")}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("Write a comment")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Posting as $name costs 1 streetcred. Review the text and the site's posting rules before submitting.")
        OutlinedTextField(body,{if(it.codePointCount(0,it.length)<=4000)body=it},label={Text("Comment")},minLines=4,maxLines=8,enabled=!busy)
        Text("${body.codePointCount(0,body.length)}/4000",style=MaterialTheme.typography.bodySmall)
        if(error!=null)Text(error,color=MaterialTheme.colorScheme.error,fontSize=13.sp)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    }},confirmButton={Button(onClick={onSubmit(body)},enabled=body.isNotBlank()&&!busy&&!refreshNeeded){Text("Comment · 1")}},dismissButton={TextButton(onClick=onDismiss,enabled=!busy){Text("Cancel")}})
}
