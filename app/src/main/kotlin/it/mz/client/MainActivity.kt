@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.material3.ExperimentalMaterial3Api::class)
package it.mz.client

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
        val themePreference=ThemePreference(this)
        setContent {
            var theme by remember { mutableStateOf(themePreference.read()) }
            MzTheme(theme) { MzApp(model,theme){choice->themePreference.write(choice);theme=choice} }
        }
    }
    override fun onStart() {
        super.onStart()
        if(::model.isInitialized)model.setReaderVisible(true)
    }
    override fun onStop() {
        if(::model.isInitialized)model.setReaderVisible(false)
        super.onStop()
    }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if(intent.action==NotificationSettings.INBOX_ACTION) model.home(Inbox.UNREAD_PATH)
    }
}

private val Night=Color(0xFF1F1B48)
private val light=lightColorScheme(primary=Color(0xFF5245A8),onPrimary=Color.White,
    surface=Color(0xFFFFFEFA),onSurface=Color(0xFF24243E),surfaceVariant=Color(0xFFF5F4FA),onSurfaceVariant=Color(0xFF63647A),
    background=Color(0xFFE7E6F0),onBackground=Color(0xFF24243E),outline=Color(0xFFC6C5D6))
private val dark=darkColorScheme(primary=Color(0xFFC2B6FF),onPrimary=Night,
    surface=Color(0xFF20212C),onSurface=Color(0xFFF1F0EB),surfaceVariant=Color(0xFF2C2D3E),onSurfaceVariant=Color(0xFFB9BACE),
    background=Color(0xFF14151D),onBackground=Color(0xFFF1F0EB),outline=Color(0xFF59596F))
@Composable internal fun MzTheme(mode:ThemeMode=ThemeMode.System,content:@Composable ()->Unit) = MaterialTheme(
    colorScheme=if(mode==ThemeMode.Dark||(mode==ThemeMode.System&&isSystemInDarkTheme()))dark else light,content=content)

private fun openBrowser(context: Context,url: String) {
    val safe=Routes.link(url) ?: return
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(safe)).addCategory(Intent.CATEGORY_BROWSABLE)) }
}
private fun share(context: Context,url: String) {
    val safe=Routes.link(url) ?: return
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,safe),"Share link"))
}
@Composable internal fun Pixel(id:Int,description:String?,modifier:Modifier=Modifier,stretch:Boolean=false,tint:Color?=null) {
    Image(bitmap=ImageBitmap.imageResource(id),contentDescription=description,modifier=modifier,
        contentScale=if(stretch)ContentScale.FillBounds else ContentScale.Fit,filterQuality=FilterQuality.None,colorFilter=tint?.let{ColorFilter.tint(it)})
}
@Composable internal fun Avatar(author:Author?,modifier:Modifier=Modifier.size(28.dp)) {
    val artwork=author?.avatar
    if(artwork!=null) {
        val image=remember(artwork) { Bitmap.createBitmap(artwork.argb.toIntArray(),16,16,Bitmap.Config.ARGB_8888).asImageBitmap() }
        Image(image,contentDescription=null,modifier=modifier,filterQuality=FilterQuality.None)
    } else if(author!=null) {
        Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant),contentAlignment=Alignment.Center) {
            Text(author.name.take(1).uppercase(),fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,fontSize=13.sp)
        }
    }
}

private data class ConfirmVote(val item:Item,val action:VoteAction)
private data class ReplyDraft(val target:CommentTarget,val initial:String="",val fromInline:Boolean=false)
@Composable private fun MzApp(model:MzViewModel,theme:ThemeMode,onTheme:(ThemeMode)->Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val editor by model.editor.collectAsStateWithLifecycle()
    val context=LocalContext.current
    val installedVersion=remember(context){context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()}
    val updates=remember(context){ReleaseUpdateChecker(UpdatePreference(context),ReleaseLookup()::latest)}
    var availableUpdate by remember(updates,installedVersion){mutableStateOf(updates.cached(installedVersion))}
    var login by remember { mutableStateOf(false) }
    val lifecycleOwner=LocalLifecycleOwner.current
    // No timer, WorkManager, or dependency on MZ reader/chat/network. The
    // lifecycle cancels an in-flight metadata call when the app leaves foreground.
    LaunchedEffect(updates,installedVersion,lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED){
            availableUpdate=updates.check(installedVersion)
        }
    }
    var activityChecked by remember{mutableLongStateOf(-1L)}
    var confirmation by remember { mutableStateOf<ConfirmVote?>(null) }
    val threadId=(state.page as? ThreadPage)?.id
    // Drafts are memory-only and scoped to the exact visible discussion and actor.
    var rootDraft by remember(threadId,state.viewer?.name){mutableStateOf("")}
    var reply by remember(threadId,state.viewer?.name){mutableStateOf<ReplyDraft?>(null)}
    var submittedComment by remember(threadId,state.viewer?.name){mutableStateOf(false)}
    val link:(String)->Unit = { url -> Routes.native(url,state.path)?.let(model::navigate) ?: openBrowser(context,url) }
    val action:(Item,VoteAction)->Unit = { item,vote ->
        if(state.viewer==null) login=true
        else if(vote==VoteAction.Save || vote==VoteAction.Undo || vote.reactionLabel!=null) model.vote(item,vote)
        else confirmation=ConfirmVote(item,vote)
    }
    ReaderChatHost(actor=state.viewer?.name,canReaderBack=state.canBack||state.working,onReaderBack={model.back()},
        onReturnToReader=model::refresh,openLink={openBrowser(context,it)}){openChat,returningFromChat ->
    LaunchedEffect(state.chatActivityEpoch,lifecycleOwner,returningFromChat) {
        val epoch=state.chatActivityEpoch
        if(epoch>0&&!returningFromChat)lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if(activityChecked!=epoch){activityChecked=epoch;model.checkChatActivity(epoch)}
        }
    }
    LaunchedEffect(state.notice,state.working) {
        if(submittedComment && !state.working && state.notice?.startsWith("Comment sent.")==true) {
            if(reply?.fromInline==true)rootDraft=""
            reply=null;submittedComment=false
        }
    }
    Surface(Modifier.fillMaxSize(),color=MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Masthead(state,login={login=true},navigate=model::home,back={model.back()},logout=model::logout,
                open=link,openChat={if(state.viewer==null)login=true else openChat()},theme=theme,onTheme=onTheme,update=availableUpdate)
            if(state.error!=null) MessageBar(state.error!!,true,model::dismissMessage,retry=if(state.readerRetry&&state.page!=null)model::retryReader else null)
            if(state.notice!=null) MessageBar(state.notice!!,false,model::dismissMessage)
            if(state.working||(state.loading&&state.page!=null)) LinearProgressIndicator(Modifier.fillMaxWidth())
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
                        reply={reply=ReplyDraft(it);submittedComment=false},login={login=true},share={share(context,it)},markRead=model::markRead,openExternal={openBrowser(context,it)},
                        rootDraft=rootDraft,onRootDraft={rootDraft=it},reviewRoot={target,draft->reply=ReplyDraft(target,draft,true);submittedComment=false},editComment=model::openCommentEditor) }
                }
            }
        }
    }
    editor?.let{edit->key(edit.target.id,edit.actor){CommentEditDialog(edit,model::editCommentDraft,model::saveCommentEditor,model::reloadCommentEditor,model::closeEditor)}}
    if(login) LoginDialog(onDismiss={login=false},onSubmit={name,key->login=false;model.login(name,key)})
    confirmation?.let { c ->
        val description=if(c.action==VoteAction.Down) "Downvote for ${c.item.controls.downCost} streetcred?" else "Upvote for 2 streetcred?"
        AlertDialog(onDismissRequest={confirmation=null},title={Text(description)},text={Text("The real site applies the vote and its current rules. A vote is not retried automatically.")},
            confirmButton={Button(onClick={confirmation=null;model.vote(c.item,c.action)}){Text("Confirm")}},
            dismissButton={TextButton(onClick={confirmation=null}){Text("Cancel")}})
    }
    reply?.let { draft ->
        val current=state.page as? ThreadPage
        val eligible=current?.reply==draft.target||current?.comments?.any{it.reply==draft.target}==true
        key(draft.target) { CommentDialog(state.working,state.refreshNeeded||state.loading||state.refreshing||!eligible,state.error,state.viewer?.name.orEmpty(),
            onDismiss={if(!state.working){reply=null;submittedComment=false}},onSubmit={body->
                if(draft.fromInline)rootDraft=body
                submittedComment=true;model.comment(draft.target,body)
            },initialDraft=draft.initial,onDraftChanged={if(draft.fromInline)rootDraft=it}) }
    }
    }
}

@Composable internal fun MessageBar(text:String,error:Boolean,dismiss:()->Unit,retry:(()->Unit)?=null) {
    Surface(color=if(error)MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(start=12.dp,top=5.dp,bottom=5.dp),verticalAlignment=Alignment.CenterVertically) {
            Text(text,Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
            if(retry!=null)TextButton(onClick=retry,contentPadding=PaddingValues(horizontal=6.dp)){Text("Retry")}
            TextButton(onClick=dismiss,contentPadding=PaddingValues(horizontal=6.dp)){Text("Dismiss")}
        }
    }
}
@Composable internal fun PageContent(page:Page,state:ReaderState,more:()->Unit,navigate:(String)->Unit,link:(String)->Unit,
    action:(Item,VoteAction)->Unit,reply:(CommentTarget)->Unit,login:()->Unit,share:(String)->Unit,markRead:()->Unit,openExternal:(String)->Unit=link,
    rootDraft:String?=null,onRootDraft:(String)->Unit={},reviewRoot:(CommentTarget,String)->Unit={target,_->reply(target)},editComment:(CommentEditTarget)->Unit={}) {
    val lazy=rememberLazyListState()
    var communitiesExpanded by remember(page.path.substringBefore('#'),page.viewer?.name){mutableStateOf(true)}
    val collapsed=remember(page.path.substringBefore('#')){mutableStateListOf<Long>()}
    val thread=page as? ThreadPage
    var localDraft by remember(thread?.id,thread?.viewer?.name){mutableStateOf("")}
    val composerDraft=rootDraft?:localDraft
    val updateComposer:(String)->Unit={if(rootDraft==null)localDraft=it else onRootDraft(it)}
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
    LaunchedEffect(state.path,anchor,thread?.id,visible.size) {
        if(thread!=null) {
            if(anchor!=null) {
                val byId=thread.comments.associateBy{it.id}
                var parent=byId[anchor]?.parent;var steps=0
                while(parent!=null&&steps++<thread.comments.size){collapsed.remove(parent);parent=byId[parent]?.parent}
                val index=visible.indexOfFirst{it.id==anchor}
                if(index>=0)lazy.scrollToItem(index+3)
            } else if(state.path.substringAfter('#',"")=="comments")lazy.scrollToItem(1)
        }
    }
    val enabled=!state.working && !state.loading && !state.refreshing && !state.refreshNeeded
    LazyColumn(state=lazy,modifier=Modifier.fillMaxSize().testTag("reader-list").background(MaterialTheme.colorScheme.surface),contentPadding=PaddingValues(bottom=18.dp)) {
        when(page) {
            is FeedPage -> {
                // The mobile website's Top/New/Comments/Search headings are visually hidden.
                val primaryFeed=page.path.substringBefore('?').substringBefore('#') in setOf("/","/new","/comments","/search")
                if(page.profile!=null || (page.title!=null&&!primaryFeed)) item("heading") { ProfileHeading(page.title,page.profile,openExternal) }
                if(page.path.startsWith("/replies")) item("inbox-tabs") {
                    InboxTabs(page.path,navigate)
                    if(page.unreadIds.isNotEmpty() && state.viewer!=null)TextButton(onClick=markRead,enabled=enabled,modifier=Modifier.padding(horizontal=10.dp)){Text("Mark ${page.unreadIds.size.coerceAtMost(100)} loaded replies read")}
                }
                val search=page.path.substringBefore('?').substringBefore('#')=="/search"
                if(search)item("search-form"){CompactSearchForm(page.path,false,navigate)}
                if(page.items.isEmpty()) item("empty") {
                    if(search&&readerQuery(page.path).isBlank())EmptySearchHint(page.message) else Empty(page.message?:"Nothing here yet.")
                }
                items(page.items,key={"item-${it.id}"}) { item ->
                    when(item) {
                        is Story -> FeedStoryRow(item,enabled,link,action,login,share,openExternal)
                        is Comment -> FeedCommentRow(item,enabled,link,action,reply,login,share,openExternal,editComment)
                    }
                    FeedDivider()
                }
                if(page.next!=null) item("more") { FeedMore(state.loadingMore,more) }
                if(page.communityStories.isNotEmpty()&&page.viewer?.name?.let{it==state.viewer?.name}==true) {
                    item("home-communities-header"){CommunityStoriesHeader(page.communityStories.size,communitiesExpanded,{communitiesExpanded=!communitiesExpanded},link)}
                    if(communitiesExpanded)items(page.communityStories,key={"home-community-${it.path}"}){CommunityStoryRow(it,link)}
                }
            }
            is DirectoryPage -> {
                val query=readerQuery(page.path)
                item("title"){DirectoryIntro(page.path,link);CompactSearchForm(page.path,true,navigate);DirectoryHeading(query)}
                items(page.communities,key={it.path}){CommunityDirectoryRow(it,link)}
                if(page.communities.isEmpty())item("empty"){Empty(page.message ?: if(query.isBlank())"No community has posted a story in the past 7 days." else "No open communities found for “$query”.")}
                if(page.next!=null)item("more"){FeedMore(state.loadingMore,more)}
                if(query.isNotBlank())item("back-directory"){TextButton(onClick={navigate("/communities")},modifier=Modifier.padding(horizontal=14.dp)){Text("← Back to popular communities")}}
                else item("proposals-website"){TextButton(onClick={openExternal(Routes.SITE+"/communities#proposals")},modifier=Modifier.padding(horizontal=14.dp)){Text("Proposals and community creation on website")}}
            }
            is ThreadPage -> {
                item("thread-lead") { ThreadLead(page,enabled,link,action,login,share,openExternal) }
                item("thread-tabs") { ThreadTabs(page,state.path,navigate,collapsed.isNotEmpty(),expandAll={collapsed.clear()}) }
                item("thread-compose") {
                    ThreadComposer(page,enabled,composerDraft,updateComposer,reviewRoot,login)
                    if(page.comments.isEmpty())Empty(page.message?:"No comments yet.")
                }
                itemsIndexed(visible,key={_,comment->"c${comment.id}"}) { index,comment ->
                    ThreadCommentRow(comment,comment.id in collapsed,enabled,link,action,reply,login,share,openExternal,{if(comment.id in collapsed)collapsed.remove(comment.id)else collapsed.add(comment.id)},editComment)
                    // Separate complete conversations, never a parent from its branch.
                    // Newest is delivered flat by the server, so every following row is a root.
                    if(visible.getOrNull(index+1)?.depth==0)FeedDivider(Modifier.testTag("thread-group-divider-${comment.id}"))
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
@Composable private fun ProfileHeading(title:String?,profile:Profile?,openExternal:(String)->Unit) {
    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            if(profile!=null)Avatar(Author(profile.name,avatar=profile.avatar))
            Text(profile?.name ?: title.orEmpty(),style=MaterialTheme.typography.titleLarge,fontWeight=FontWeight.Bold)
        }
        profile?.description?.let{Text(it,Modifier.fillMaxWidth().testTag("profile-description"),fontSize=16.sp,lineHeight=24.sp)}
        profile?.website?.let{website->
            // A dedicated profile website always opens the chosen browser,
            // including same-origin addresses; no background fetch or mutation.
            val colors=MaterialTheme.colorScheme
            Box(Modifier.fillMaxWidth().heightIn(min=44.dp).clickable(role=Role.Button){openExternal(website.url)}
                .semantics{contentDescription="Open website ${website.label}"}.testTag("profile-website"),contentAlignment=Alignment.TopStart) {
                Row(Modifier.padding(top=2.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Pixel(R.drawable.mz_feed_external,null,Modifier.size(16.dp),tint=colors.primary)
                    Text(website.label,Modifier.weight(1f,fill=false),fontSize=14.sp,lineHeight=20.sp,color=colors.primary)
                }
            }
        }
    }
}
@Composable private fun Empty(text:String){Text(text,Modifier.fillMaxWidth().padding(16.dp),color=MaterialTheme.colorScheme.onSurfaceVariant,style=MaterialTheme.typography.bodyMedium)}
@Composable private fun More(busy:Boolean,more:()->Unit){Box(Modifier.fillMaxWidth().padding(10.dp),contentAlignment=Alignment.Center){if(busy)CircularProgressIndicator(Modifier.size(26.dp))else OutlinedButton(onClick=more){Text("More")}}}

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
@Composable internal fun CommentDialog(busy:Boolean,refreshNeeded:Boolean,error:String?,name:String,onDismiss:()->Unit,onSubmit:(String)->Unit,
    initialDraft:String="",onDraftChanged:(String)->Unit={}) {
    var body by remember(initialDraft){mutableStateOf(initialDraft)}
    AlertDialog(onDismissRequest={if(!busy)onDismiss()},title={Text("Write a comment")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Posting as $name costs 1 streetcred. Review the text and the site's posting rules before submitting.")
        CommentTextEditor(body,{body=it;onDraftChanged(it)},!busy,"Write a comment","comment-dialog-field",minLines=4,maxLines=8,showHelp=true)
        Text("${body.codePointCount(0,body.length)}/4000",style=MaterialTheme.typography.bodySmall)
        if(error!=null)Text(error,color=MaterialTheme.colorScheme.error,fontSize=13.sp)
        if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    }},confirmButton={Button(onClick={onSubmit(body)},modifier=Modifier.testTag("comment-confirm"),enabled=CommentDraft.valid(body)&&!busy&&!refreshNeeded){Text("Comment · 1")}},dismissButton={TextButton(onClick=onDismiss,enabled=!busy){Text("Cancel")}})
}
