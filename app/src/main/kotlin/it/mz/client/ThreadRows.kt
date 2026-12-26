@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package it.mz.client

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.mz.client.core.*

private val titleStyle=TextStyle(fontSize=18.sp,lineHeight=24.sp,fontWeight=FontWeight.SemiBold)
private val bodyStyle=TextStyle(fontSize=16.sp,lineHeight=24.sp)
private val metaStyle=TextStyle(fontSize=12.sp,lineHeight=16.sp)

@Composable internal fun ThreadLead(page:ThreadPage,enabled:Boolean,link:(String)->Unit,action:(Item,VoteAction)->Unit,
    login:()->Unit,share:(String)->Unit,openExternal:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("thread-lead")) {
        val story=page.story
        if(story==null)Text("Discussion of a deleted story",Modifier.padding(12.dp),style=titleStyle,color=colors.onSurface)
        else Row(Modifier.fillMaxWidth().padding(start=3.dp,end=8.dp,top=10.dp,bottom=6.dp).testTag("thread-story-row"),
            horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.Top) {
            CompactScore(story,enabled,action,login)
            Column(Modifier.weight(1f).padding(top=3.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                val title=buildAnnotatedString {
                    if(story.pinned)withStyle(SpanStyle(background=Color(0xFFFFDC76),color=Color(0xFF1F1B48),fontFamily=FontFamily.Monospace,fontWeight=FontWeight.Bold,fontSize=10.sp)){append(" Pinned ")}
                    if(story.pinned)append(" ")
                    append(story.title)
                }
                val source=story.external
                Text(title,Modifier.fillMaxWidth().testTag("thread-title").then(if(source!=null)Modifier.clickable(role=Role.Button){link(source)}else Modifier),style=titleStyle,color=colors.onSurface)
                if(source!=null)Row(Modifier.fillMaxWidth().clickable(role=Role.Button){link(source)}.semantics{contentDescription="Open story source"}.padding(vertical=2.dp),
                    verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text(source,Modifier.weight(1f),style=metaStyle,color=colors.onSurfaceVariant,maxLines=1,overflow=TextOverflow.Ellipsis)
                    Text("Open ↗",Modifier.background(colors.primary).padding(horizontal=5.dp,vertical=3.dp),style=metaStyle.copy(fontSize=11.sp,fontWeight=FontWeight.SemiBold),color=colors.onPrimary)
                }
                FeedByline(story,link,story.community,openExternal,share,includeShare=false)
            }
            Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(1.dp)) {
                FeedBookmark(story,enabled,action,login,Modifier.width(31.dp).heightIn(min=44.dp),alignIconTop=true)
                ThreadShare(story,share,Modifier.width(31.dp).heightIn(min=44.dp),alignIconTop=true)
            }
        }
        if(page.body.isNotEmpty())RichBody(page.body,link,Modifier.fillMaxWidth().padding(start=12.dp,end=12.dp,top=1.dp,bottom=13.dp).testTag("thread-body"),detail=true)
    }
}

@Composable internal fun ThreadTabs(page:ThreadPage,path:String,navigate:(String)->Unit,hasCollapsed:Boolean,expandAll:()->Unit) {
    val colors=MaterialTheme.colorScheme
    val newest=runCatching{Uri.parse(Routes.SITE+path).getQueryParameter("show")=="new"}.getOrDefault(false)
    val count=page.count
    Column(Modifier.fillMaxWidth().background(colors.surfaceVariant).padding(horizontal=12.dp,vertical=10.dp).testTag("thread-tabs"),verticalArrangement=Arrangement.spacedBy(1.dp)) {
        Text(if(count==null)"Comments" else if(count==1)"1 comment" else "$count comments",style=titleStyle.copy(fontWeight=FontWeight.Bold),color=colors.onSurface)
        FlowRow(horizontalArrangement=Arrangement.spacedBy(14.dp),verticalArrangement=Arrangement.Center) {
            ThreadTab("Thread",!newest){navigate("/item/${page.id}#comments")}
            ThreadTab("Newest",newest){navigate("/item/${page.id}?show=new#comments")}
            if(hasCollapsed)ThreadTab("Expand all",false,expandAll)
        }
    }
    FeedDivider()
}
@Composable private fun ThreadTab(text:String,selected:Boolean,onClick:()->Unit) {
    Box(Modifier.heightIn(min=36.dp).selectable(selected=selected,role=Role.Tab,onClick=onClick),contentAlignment=Alignment.Center) {
        Text(text,style=metaStyle.copy(fontWeight=if(selected)FontWeight.SemiBold else FontWeight.Normal,
            textDecoration=if(selected)TextDecoration.Underline else null),color=if(selected)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
    }
}

/** A visible native composer, not a submission: the explicit paid review
 * callback opens the existing confirmation dialog. Guest/denied fields are
 * disabled and no draft is sent until the user confirms the real form. */
@Composable internal fun ThreadComposer(page:ThreadPage,enabled:Boolean,draft:String,onDraft:(String)->Unit,
    review:(CommentTarget,String)->Unit,login:()->Unit) {
    val colors=MaterialTheme.colorScheme
    val target=page.reply
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=10.dp).testTag("thread-composer"),verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(page.closed)Text("This discussion is closed.",style=bodyStyle,color=colors.onSurfaceVariant)
        else {
            val editable=target!=null&&page.viewer!=null&&enabled
            val placeholder=if(page.viewer==null)"Log in to comment" else if(target==null)"Commenting is unavailable" else "Write a comment"
            val visibleDraft=if(page.viewer==null)"" else draft
            BasicTextField(value=visibleDraft,onValueChange={if(editable&&it.codePointCount(0,it.length)<=4000)onDraft(it)},
                modifier=Modifier.fillMaxWidth().heightIn(min=80.dp).testTag("thread-comment-field").semantics{contentDescription="Comment"},enabled=editable,
                textStyle=bodyStyle.copy(color=if(editable)colors.onSurface else colors.onSurfaceVariant),minLines=3,maxLines=6,
                cursorBrush=SolidColor(colors.primary),decorationBox={inner->
                    Box(Modifier.fillMaxWidth().heightIn(min=80.dp).background(if(editable)colors.surface else colors.surfaceVariant)
                        .border(1.dp,colors.outline,RectangleShape).padding(horizontal=8.dp,vertical=7.dp)) {
                        if(visibleDraft.isEmpty())Text(placeholder,style=bodyStyle,color=colors.onSurfaceVariant)
                        inner()
                    }
                })
            if(page.viewer==null)TextButton(onClick=login,modifier=Modifier.testTag("thread-login-comment"),contentPadding=PaddingValues(horizontal=2.dp)){Text("Log in to comment",style=metaStyle)}
            else if(target!=null)Button(onClick={review(target,draft)},enabled=editable&&draft.isNotBlank(),shape=RectangleShape,
                modifier=Modifier.testTag("thread-review-comment").heightIn(min=38.dp),contentPadding=PaddingValues(horizontal=10.dp,vertical=6.dp)) {
                Text("Comment · 1",style=metaStyle.copy(fontWeight=FontWeight.SemiBold));Spacer(Modifier.width(4.dp));Pixel(R.drawable.mz_coin,null,Modifier.size(14.dp))
            } else Text("Commenting is unavailable under the site's current rules.",style=metaStyle,color=colors.onSurfaceVariant)
        }
    }
    FeedDivider()
}

@Composable internal fun ThreadCommentRow(comment:Comment,collapsed:Boolean,enabled:Boolean,link:(String)->Unit,
    action:(Item,VoteAction)->Unit,reply:(CommentTarget)->Unit,login:()->Unit,share:(String)->Unit,openExternal:(String)->Unit,toggle:()->Unit) {
    val colors=MaterialTheme.colorScheme
    val depth=comment.depth.coerceIn(0,6)
    val branchColor=colors.outline
    val branch=if(depth>0)Modifier.drawBehind {
        val x=(3+(depth-1)*14+17).dp.toPx();val y=9.dp.toPx()
        drawLine(branchColor,Offset(x,0f),Offset(x,y),strokeWidth=1.dp.toPx())
        drawLine(branchColor,Offset(x,y),Offset(x+10.dp.toPx(),y),strokeWidth=1.dp.toPx())
    }else Modifier
    Column(Modifier.fillMaxWidth().testTag("thread-comment-${comment.id}").then(branch).padding(start=(3+depth*14).dp,end=8.dp,top=8.dp,bottom=6.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        comment.source?.let { source ->
            val path=comment.sourceLink
            Text(source,Modifier.padding(start=scoreWidth(comment)+5.dp).then(if(path!=null)Modifier.clickable(role=Role.Button){link(path)}else Modifier),style=metaStyle,color=colors.primary)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.Top) {
            CompactScore(comment,enabled&&!collapsed,action,login,collapsed=collapsed)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment=Alignment.Top) {
                    Box(Modifier.weight(1f)) {FeedByline(comment,link,null,openExternal,share,includeActions=false,threadMeta=true)}
                    Box(Modifier.width(36.dp).heightIn(min=34.dp).clickable(role=Role.Button,onClick=toggle).semantics{contentDescription=if(collapsed)"Expand comment" else "Collapse comment"}.testTag("thread-fold-${comment.id}"),contentAlignment=Alignment.Center) {
                        Text(if(collapsed)"[+]" else "[−]",fontSize=12.sp,lineHeight=16.sp,fontFamily=FontFamily.Monospace,color=colors.onSurfaceVariant)
                    }
                }
                if(!collapsed) {
                    when(comment.status) {
                        Comment.Status.Live->RichBody(comment.body,link,detail=true)
                        Comment.Status.Deleted->Text("This comment was deleted",style=bodyStyle,fontStyle=FontStyle.Italic,color=colors.onSurfaceVariant)
                        Comment.Status.Moderated->Text("This comment was hidden by a moderator",style=bodyStyle,fontStyle=FontStyle.Italic,color=colors.onSurfaceVariant)
                        Comment.Status.Unavailable->Text("This comment is unavailable",style=bodyStyle,fontStyle=FontStyle.Italic,color=colors.onSurfaceVariant)
                    }
                    if(comment.status==Comment.Status.Live)Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(0.dp)){
                    CommentReactions(comment,enabled,action)
                    FlowRow(verticalArrangement=Arrangement.Center,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.align(Alignment.CenterVertically)){FeedBookmark(comment,enabled,action,login,Modifier.width(29.dp).heightIn(min=40.dp))}
                        if(comment.path!=null)Box(Modifier.align(Alignment.CenterVertically)){ThreadShare(comment,share,Modifier.width(29.dp).heightIn(min=40.dp))}
                        if(comment.controls.canReport&&comment.path!=null)Box(Modifier.align(Alignment.CenterVertically)){FeedReport(comment,openExternal)}
                        val target=comment.reply
                        if(target!=null||comment.loginReply)Row(Modifier.align(Alignment.CenterVertically).heightIn(min=40.dp).clickable(enabled=enabled,role=Role.Button){if(target!=null)reply(target)else login()}.semantics{contentDescription=if(target!=null)"Reply, costs 1 streetcred" else "Log in to reply"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            Pixel(R.drawable.mz_feed_bubble,null,Modifier.size(16.dp),tint=colors.onSurfaceVariant)
                            Text(if(target!=null)"Reply · 1" else "Reply",style=metaStyle,color=colors.onSurfaceVariant)
                        }
                    }
                    }
                }
            }
        }
    }
}
@Composable private fun ThreadShare(item:Item,share:(String)->Unit,modifier:Modifier,alignIconTop:Boolean=false) {
    val path=item.path?:return
    Box(modifier.clickable(role=Role.Button){share(Routes.SITE+path)}.semantics{contentDescription="Share"}.testTag("thread-share-${item.id}"),contentAlignment=if(alignIconTop)Alignment.TopCenter else Alignment.Center) {
        Box(Modifier.padding(top=if(alignIconTop)5.dp else 0.dp)){Pixel(R.drawable.mz_feed_share,null,Modifier.size(17.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)}
    }
}
