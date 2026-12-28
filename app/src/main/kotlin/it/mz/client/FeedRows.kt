@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package it.mz.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.mz.client.core.*

private val Sun=Color(0xFFFFDC76)
private val Night=Color(0xFF1F1B48)
private val titleStyle=TextStyle(fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.SemiBold,letterSpacing=(-0.1).sp)
private val metaStyle=TextStyle(fontSize=11.sp,lineHeight=15.sp)
private val feedMetaStyle=TextStyle(fontSize=13.sp,lineHeight=18.sp)
private val scoreStyle=TextStyle(fontSize=12.sp,lineHeight=15.sp,fontFamily=FontFamily.Monospace,fontWeight=FontWeight.SemiBold)
internal fun scoreWidth(item:Item)=maxOf(36,(item.score?.toString()?.length?:1)*8+6).dp
private fun discussionWidth(story:Story)=maxOf(43,(story.commentCount?.toString()?.length?:1)*8+6).dp

@Composable internal fun FeedDivider(modifier:Modifier=Modifier) {
    HorizontalDivider(modifier=modifier,color=if(MaterialTheme.colorScheme.surface.luminance()<.5f)Color(0xFF414253)else Color(0xFFE4E3E8))
}
@Composable internal fun FeedMore(busy:Boolean,more:()->Unit) {
    Box(Modifier.fillMaxWidth().padding(horizontal=14.dp,vertical=5.dp),contentAlignment=Alignment.CenterStart) {
        if(busy)CircularProgressIndicator(Modifier.size(24.dp))
        else TextButton(onClick=more,contentPadding=PaddingValues(horizontal=4.dp,vertical=4.dp)){Text("More →",fontSize=12.sp,fontFamily=FontFamily.Monospace)}
    }
}

/** A shared, compact feed row. Thread details retain their distinct reading layout. */
@Composable internal fun FeedStoryRow(story:Story,enabled:Boolean,link:(String)->Unit,action:(Item,VoteAction)->Unit,
    login:()->Unit,share:(String)->Unit,openExternal:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag("feed-story-${story.id}").then(if(story.pinned)Modifier.background(colors.surfaceVariant)else Modifier).padding(start=3.dp,end=7.dp,top=10.dp,bottom=7.dp),horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.CenterVertically) {
        CompactScore(story,enabled,action,login,Modifier.align(Alignment.Top))
        Column(Modifier.weight(1f).align(Alignment.Top).padding(top=3.dp).testTag("feed-content-${story.id}"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            FeedHeadline(story,link)
            FeedByline(story,link,story.community,openExternal,share,feedPresentation=true)
        }
        Row(verticalAlignment=Alignment.Top,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
            Box(Modifier.width(discussionWidth(story)).heightIn(min=44.dp).clickable(role=Role.Button){link(story.path)}.semantics{
                contentDescription=story.commentCount?.let{"$it comments"}?:"Discussion"
            }.testTag("feed-discussion-${story.id}"),contentAlignment=Alignment.TopCenter) {
                Column(Modifier.padding(top=5.dp),horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    Pixel(R.drawable.mz_feed_bubble,null,Modifier.size(16.dp).testTag("feed-discussion-icon-${story.id}"),tint=colors.onSurfaceVariant)
                    story.commentCount?.let{Text(it.toString(),style=scoreStyle,color=colors.onSurfaceVariant,maxLines=1,softWrap=false)}
                }
            }
            FeedBookmark(story,enabled,action,login,Modifier.width(24.dp).heightIn(min=44.dp),alignIconTop=true)
        }
    }
}

@Composable private fun FeedHeadline(story:Story,link:(String)->Unit) {
    val colors=MaterialTheme.colorScheme
    val title=buildAnnotatedString {
        if(story.pinned)withStyle(SpanStyle(background=Sun,color=Night,fontWeight=FontWeight.Bold,fontFamily=FontFamily.Monospace,fontSize=10.sp)){
            append(" ");appendInlineContent("pin"," ");append(" Pinned ")
        }
        if(story.pinned)append(" ")
        if(story.external==null)append(story.title)
        else withLink(LinkAnnotation.Clickable("discussion",TextLinkStyles(style=SpanStyle(color=colors.onSurface)),linkInteractionListener={link(story.path)})){append(story.title)}
        story.external?.let { external ->
            append(" ")
            withLink(LinkAnnotation.Clickable("source",TextLinkStyles(style=SpanStyle(color=colors.onSurfaceVariant,fontSize=11.sp,fontWeight=FontWeight.Normal,textDecoration=TextDecoration.Underline)),
                linkInteractionListener={link(external)})){append(story.domain?.takeIf{it.isNotBlank()}?:"Open source")}
        }
    }
    // The title retains the app's established discussion behavior; the inline
    // domain has its own explicit safe external link, without overlapping taps.
    val modifier=Modifier.fillMaxWidth().testTag("feed-title-${story.id}").then(if(story.external==null)Modifier.clickable(role=Role.Button){link(story.path)}else Modifier)
    Text(title,modifier,style=titleStyle,color=colors.onSurface,inlineContent=if(story.pinned)mapOf("pin" to InlineTextContent(Placeholder(10.sp,10.sp,PlaceholderVerticalAlign.Center)){
        Pixel(R.drawable.mz_feed_pin,null,Modifier.fillMaxSize(),tint=Night)
    })else emptyMap())
}

@Composable internal fun FeedByline(item:Item,link:(String)->Unit,community:String?,openExternal:(String)->Unit,share:(String)->Unit,
    includeActions:Boolean=true,includeShare:Boolean=true,threadMeta:Boolean=false,feedPresentation:Boolean=false,editComment:(CommentEditTarget)->Unit={},editEnabled:Boolean=false) {
    val muted=MaterialTheme.colorScheme.onSurfaceVariant
    val ink=MaterialTheme.colorScheme.onSurface
    val bylineStyle=if(feedPresentation)feedMetaStyle else metaStyle
    FlowRow(verticalArrangement=Arrangement.Center,horizontalArrangement=Arrangement.spacedBy(if(feedPresentation)6.dp else 5.dp),modifier=Modifier.fillMaxWidth().testTag("feed-byline-${item.id}")) {
        item.author?.let { author ->
            val modifier=author.path?.let{path->Modifier.clickable(role=Role.Button){link(path)}}?:Modifier
            Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Avatar(author,Modifier.size(if(feedPresentation)30.dp else 26.dp).clip(CircleShape))
                Text(author.name,Modifier.widthIn(max=140.dp),style=bylineStyle,color=if(item is Comment)ink else muted,fontWeight=if(item is Comment)FontWeight.SemiBold else FontWeight.Medium,maxLines=1,overflow=TextOverflow.Ellipsis)
                if(author.moderator) Text("MOD",style=bylineStyle.copy(fontSize=9.sp,lineHeight=12.sp,fontWeight=FontWeight.Bold),color=MaterialTheme.colorScheme.onPrimary,modifier=Modifier.background(MaterialTheme.colorScheme.primary).padding(horizontal=2.dp))
            }
        }
        if(threadMeta&&item is Comment) {
            if(item.author==null)Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                Pixel(R.drawable.mz_deleted,null,Modifier.size(26.dp).clip(CircleShape))
                Text(when(item.status){Comment.Status.Deleted->"deleted comment";Comment.Status.Moderated->"moderated comment";else->"unavailable comment"},style=bylineStyle,color=muted)
            }
            if(item.originalPoster)Text("OP",Modifier.align(Alignment.CenterVertically),style=bylineStyle.copy(fontFamily=FontFamily.Monospace),color=MaterialTheme.colorScheme.primary)
            item.parentLink?.let{path->Text("↳ ${item.parentLabel?:"parent"}",Modifier.align(Alignment.CenterVertically).clickable(role=Role.Button){link(path)}.semantics{contentDescription="Go to parent comment"},style=bylineStyle,color=MaterialTheme.colorScheme.primary)}
        }
        if(item.age.isNotBlank()) {
            if(item.author!=null) Text("·",Modifier.align(Alignment.CenterVertically),style=bylineStyle,color=muted)
            val path=item.path
            Text(item.age,Modifier.align(Alignment.CenterVertically).then(if(path!=null)Modifier.clickable(role=Role.Button){link(path)}else Modifier),style=bylineStyle,color=muted)
        }
        if(community!=null) {
            Text("·",Modifier.align(Alignment.CenterVertically),style=bylineStyle,color=muted)
            Text(community.removePrefix("/"),Modifier.align(Alignment.CenterVertically).clickable(role=Role.Button){link(community)},style=bylineStyle.copy(fontFamily=FontFamily.Monospace),color=MaterialTheme.colorScheme.primary)
        }
        if(item is Comment)item.edit?.let{Box(Modifier.align(Alignment.CenterVertically)){EditCommentAction(it,editEnabled,editComment)}}
        if(threadMeta&&item is Comment)item.nextBranch?.let{path->Text("next ↓",Modifier.align(Alignment.CenterVertically).clickable(role=Role.Button){link(path)}.semantics{contentDescription="Next branch"},style=bylineStyle,color=MaterialTheme.colorScheme.primary)}
        if(includeActions&&item.path!=null) {
            if(item.controls.canReport)Box(Modifier.align(Alignment.CenterVertically)){FeedReport(item,openExternal,feedPresentation)}
            if(includeShare)Box(Modifier.align(Alignment.CenterVertically)){FeedOverflow(item,share)}
        }
    }
}

@Composable internal fun FeedReport(item:Item,openExternal:(String)->Unit,feedPresentation:Boolean=false) {
    val path=item.path?:return
    val muted=MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.heightIn(min=26.dp).clickable(role=Role.Button){openExternal(Routes.SITE+path)}.semantics{contentDescription="Report on website"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(2.dp)) {
        Text("Report",style=if(feedPresentation)feedMetaStyle else metaStyle,color=muted);Pixel(R.drawable.mz_feed_external,null,Modifier.size(10.dp),tint=muted)
    }
}
@Composable private fun FeedOverflow(item:Item,share:(String)->Unit) {
    val path=item.path?:return
    val colors=MaterialTheme.colorScheme
    var menu by remember{mutableStateOf(false)}
    Box {
        Box(Modifier.size(25.dp,28.dp).clickable(role=Role.Button){menu=true}.semantics{contentDescription="More actions"}.testTag("feed-more-${item.id}"),contentAlignment=Alignment.Center){
            Pixel(R.drawable.mz_feed_more,null,Modifier.size(14.dp),tint=colors.onSurfaceVariant)
        }
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}){DropdownMenuItem(text={Text("Share")},leadingIcon={Pixel(R.drawable.mz_feed_share,null,Modifier.size(16.dp),tint=colors.onSurface)},onClick={menu=false;share(Routes.SITE+path)})}
    }
}

@Composable internal fun FeedCommentRow(comment:Comment,enabled:Boolean,link:(String)->Unit,action:(Item,VoteAction)->Unit,
    reply:(CommentTarget)->Unit,login:()->Unit,share:(String)->Unit,openExternal:(String)->Unit,editComment:(CommentEditTarget)->Unit={}) {
    Column(Modifier.fillMaxWidth().padding(start=3.dp,end=8.dp,top=12.dp,bottom=7.dp).testTag("feed-comment-${comment.id}"),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        comment.source?.let { source ->
            val path=comment.sourceLink?:comment.path
            Text(source,Modifier.padding(start=scoreWidth(comment)+5.dp).then(if(path!=null)Modifier.clickable(role=Role.Button){link(path)} else Modifier),
                fontSize=13.sp,lineHeight=19.5.sp,color=MaterialTheme.colorScheme.primary)
        }
        Row(horizontalArrangement=Arrangement.spacedBy(5.dp),verticalAlignment=Alignment.Top) {
            CompactScore(comment,enabled,action,login)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                FeedByline(comment,link,null,openExternal,share,includeActions=false,feedPresentation=true,editComment=editComment,editEnabled=enabled)
                when(comment.status) {
                    Comment.Status.Live -> RichBody(comment.body,link,compact=true)
                    Comment.Status.Deleted -> Text("This comment was deleted",style=metaStyle,fontStyle=FontStyle.Italic)
                    Comment.Status.Moderated -> Text("This comment was hidden by a moderator",style=metaStyle,fontStyle=FontStyle.Italic)
                    Comment.Status.Unavailable -> Text("This comment is unavailable",style=metaStyle,fontStyle=FontStyle.Italic)
                }
                Column(Modifier.fillMaxWidth().testTag("feed-comment-controls-${comment.id}"),verticalArrangement=Arrangement.spacedBy(0.dp)){
                CommentReactions(comment,enabled,action)
                FlowRow(modifier=Modifier.testTag("feed-comment-actions-${comment.id}"),verticalArrangement=Arrangement.Center,horizontalArrangement=Arrangement.spacedBy(9.dp)) {
                    comment.path?.let { path ->
                        Row(Modifier.heightIn(min=40.dp).clickable(role=Role.Button){link(path)}.semantics{contentDescription="Comment context"},verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                            Pixel(R.drawable.mz_feed_bubble,null,Modifier.size(16.dp),tint=MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Context",style=metaStyle,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    comment.reply?.let{target->TextButton(onClick={reply(target)},enabled=enabled,contentPadding=PaddingValues(3.dp)){Text("Reply · 1",style=metaStyle)}}
                    Box(Modifier.align(Alignment.CenterVertically)){FeedBookmark(comment,enabled,action,login,Modifier.width(32.dp).heightIn(min=40.dp))}
                    if(comment.controls.canReport&&comment.path!=null)Box(Modifier.align(Alignment.CenterVertically)){FeedReport(comment,openExternal,true)}
                    if(comment.path!=null)Box(Modifier.align(Alignment.CenterVertically)){FeedOverflow(comment,share)}
                }
                }
            }
        }
    }
}

@Composable internal fun CompactScore(item:Item,enabled:Boolean,action:(Item,VoteAction)->Unit,login:()->Unit,modifier:Modifier=Modifier,collapsed:Boolean=false) {
    val colors=MaterialTheme.colorScheme
    val c=item.controls
    val votedColor=if(c.voted==VoteAction.Up)if(colors.surface.luminance()<.5f)Color(0xFFFFB885)else Color(0xFFB24C2B)
        else if(c.voted==VoteAction.Down)colors.primary else colors.onSurfaceVariant
    Column(modifier.width(scoreWidth(item)).testTag("feed-score-${item.id}"),horizontalAlignment=Alignment.CenterHorizontally) {
        val undoUp=c.undo&&c.voted!=VoteAction.Down
        val undoDown=c.undo&&c.voted==VoteAction.Down
        val upAction=when{undoUp->{ {action(item,VoteAction.Undo)} };c.up->{ {action(item,VoteAction.Up)} };c.loginUp->login;else->null}
        val downAction=when{undoDown->{ {action(item,VoteAction.Undo)} };c.downCost!=null->{ {action(item,VoteAction.Down)} };c.loginDown->login;else->null}
        if(!collapsed)FeedVoteArrow(R.drawable.mz_feed_up,if(undoUp)"Undo vote" else if(c.loginUp)"Log in to upvote" else "Upvote",enabled,upAction,if(c.voted==VoteAction.Up)votedColor else colors.onSurfaceVariant,c.voted==VoteAction.Up,c.undo&&c.voted==null)
        Text(item.score?.toString()?:"—",style=scoreStyle,color=votedColor,maxLines=1,softWrap=false,modifier=Modifier.heightIn(min=16.dp).semantics{contentDescription="Score ${item.score?:"unavailable"}"})
        if(!collapsed)FeedVoteArrow(R.drawable.mz_feed_down,if(undoDown)"Undo vote" else if(c.loginDown)"Log in to downvote" else "Downvote",enabled,downAction,if(c.voted==VoteAction.Down)votedColor else colors.onSurfaceVariant,c.voted==VoteAction.Down,false)
    }
}

@Composable private fun FeedVoteArrow(icon:Int,label:String,enabled:Boolean,action:(()->Unit)?,color:Color,selected:Boolean,unknownUndo:Boolean) {
    // The compact website rail is 28/16/28 dp; Compose expands each touch
    // target around its own center while the visual controls stay distinct.
    Box(Modifier.fillMaxWidth().height(28.dp).then(if(action!=null)Modifier.clickable(enabled=enabled,role=Role.Button,onClick=action).semantics{contentDescription=label}else Modifier)
        .alpha(if((action!=null&&enabled)||selected)1f else .38f),contentAlignment=Alignment.Center) {
        if(unknownUndo)Text("↶",style=scoreStyle,color=color)else Pixel(icon,null,Modifier.size(16.dp),tint=color)
    }
}

@Composable internal fun FeedBookmark(item:Item,enabled:Boolean,action:(Item,VoteAction)->Unit,login:()->Unit,modifier:Modifier,alignIconTop:Boolean=false) {
    val c=item.controls
    if(!c.canSave&&!c.loginSave){Spacer(modifier);return}
    Box(modifier.clickable(enabled=enabled,role=Role.Button){if(c.loginSave)login()else action(item,VoteAction.Save)}.semantics{
        contentDescription=if(c.loginSave)"Log in to save" else if(c.saved)"Remove bookmark" else "Save bookmark"
    }.alpha(if(enabled)1f else .5f).testTag("feed-bookmark-${item.id}"),contentAlignment=if(alignIconTop)Alignment.TopCenter else Alignment.Center) {
        Box(Modifier.padding(top=if(alignIconTop)5.dp else 0.dp)) {
            Pixel(if(c.saved)R.drawable.mz_feed_saved else R.drawable.mz_feed_save,null,Modifier.size(16.dp).testTag("feed-bookmark-icon-${item.id}"),tint=if(c.saved)MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
