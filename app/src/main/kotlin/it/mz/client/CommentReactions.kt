@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
package it.mz.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import it.mz.client.core.Comment
import it.mz.client.core.Item
import it.mz.client.core.VoteAction

private fun reactionImage(action:VoteAction):Int=when(action){
    VoteAction.Love->R.drawable.mz_reaction_love
    VoteAction.Fun->R.drawable.mz_reaction_fun
    VoteAction.Insightful->R.drawable.mz_reaction_insightful
    VoteAction.Thanks->R.drawable.mz_reaction_thanks
    VoteAction.Wtf->R.drawable.mz_reaction_wtf
    VoteAction.Sad->R.drawable.mz_reaction_sad
    else->error("Not a reaction")
}

/** Read-only public counters are distinct from the explicit, free picker. No
 * optimistic counts; a successful POST is followed by the normal reader refresh. */
@Composable internal fun CommentReactions(comment:Comment,enabled:Boolean,action:(Item,VoteAction)->Unit) {
    if(comment.status!=Comment.Status.Live)return
    val counts=comment.controls.reactions
    val options=VoteAction.reactions.filter{it in comment.controls.reactionChoices}
    if(counts.isEmpty()&&options.isEmpty())return
    val selected=counts.singleOrNull{it.mine}?.action
    var open by remember(comment.id,comment.controls,enabled){mutableStateOf(false)}
    val colors=MaterialTheme.colorScheme
    val active=colors.primary
    FlowRow(modifier=Modifier.fillMaxWidth().testTag("comment-reactions-${comment.id}"),horizontalArrangement=Arrangement.spacedBy(7.dp),verticalArrangement=Arrangement.Center) {
        counts.forEach{count->
            val label=count.action.reactionLabel.orEmpty()
            Row(Modifier.heightIn(min=26.dp).then(if(count.mine)Modifier.drawBehind{drawLine(active,Offset(0f,size.height-1.dp.toPx()),Offset(size.width,size.height-1.dp.toPx()),2.dp.toPx())}else Modifier)
                .semantics(mergeDescendants=true){contentDescription="$label, ${count.count}${if(count.mine)", including yours" else ""}"}.testTag("reaction-count-${comment.id}-${count.action.value}"),
                horizontalArrangement=Arrangement.spacedBy(3.dp),verticalAlignment=Alignment.CenterVertically){
                Pixel(reactionImage(count.action),null,Modifier.size(16.dp))
                Text(count.count.toString(),fontFamily=FontFamily.Monospace,fontWeight=FontWeight.SemiBold,fontSize=12.sp,lineHeight=16.sp,color=if(count.mine)active else colors.onSurfaceVariant)
            }
        }
        if(options.isNotEmpty())Box(Modifier.align(Alignment.CenterVertically)) {
            Row(Modifier.heightIn(min=44.dp).widthIn(min=44.dp).clickable(enabled=enabled,role=Role.Button){open=true}.semantics{contentDescription=if(selected==null)"React" else "React · You chose ${selected.reactionLabel}"}.testTag("reaction-picker-${comment.id}"),
                horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.CenterHorizontally),verticalAlignment=Alignment.CenterVertically) {
                Pixel(if(counts.isEmpty())R.drawable.mz_reaction_react else R.drawable.mz_reaction_react_plus,null,Modifier.size(16.dp),tint=colors.onSurfaceVariant)
                if(counts.isEmpty())Text("React",fontSize=12.sp,lineHeight=16.sp,color=colors.onSurfaceVariant)
            }
            DropdownMenu(expanded=open&&enabled,onDismissRequest={open=false},modifier=Modifier.width(225.dp).testTag("reaction-options-${comment.id}")) {
                options.chunked(3).forEach{row->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach{choice->
                            val mine=choice==selected
                            val count=counts.firstOrNull{it.action==choice}?.count
                            Column(Modifier.weight(1f).selectable(selected=mine,role=Role.Button){open=false;action(comment,choice)}.semantics(mergeDescendants=true){contentDescription="${if(mine)"Remove " else ""}${choice.reactionLabel}${if(count!=null)", $count" else ""}"}.testTag("reaction-choice-${comment.id}-${choice.value}")
                                .then(if(mine)Modifier.background(colors.surfaceVariant).drawBehind{drawLine(active,Offset(0f,size.height-1.dp.toPx()),Offset(size.width,size.height-1.dp.toPx()),2.dp.toPx())}else Modifier).padding(vertical=7.dp,horizontal=2.dp),
                                horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Box(Modifier.size(40.dp,34.dp),contentAlignment=Alignment.Center){
                                    Pixel(reactionImage(choice),null,Modifier.size(32.dp))
                                    if(count!=null)Text(count.toString(),Modifier.align(Alignment.TopEnd).background(colors.inverseSurface).padding(horizontal=2.dp),fontFamily=FontFamily.Monospace,fontSize=10.sp,fontWeight=FontWeight.SemiBold,color=colors.inverseOnSurface)
                                }
                                Text(choice.reactionLabel.orEmpty(),fontSize=11.sp,lineHeight=14.sp,maxLines=1,fontWeight=if(mine)FontWeight.SemiBold else FontWeight.Normal,color=if(mine)active else colors.onSurface)
                            }
                        }
                    }
                }
            }
        }
    }
}
