package it.mz.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import it.mz.client.core.*

/** Shared native text area. Standard text selection, paste and IME behavior;
 * syntax help matches MZ's existing comment form, not a fictional toolbar. */
@Composable internal fun CommentTextEditor(text:String,onText:(String)->Unit,enabled:Boolean,placeholder:String,tag:String,minLines:Int=3,maxLines:Int=8,showHelp:Boolean=true) {
    val colors=MaterialTheme.colorScheme
    val style=TextStyle(fontSize=16.sp,lineHeight=24.sp)
    Column(Modifier.fillMaxWidth()) {
        BasicTextField(text,{if(enabled&&it.codePointCount(0,it.length)<=4000)onText(it)},
            modifier=Modifier.fillMaxWidth().heightIn(min=(minLines*24+8).dp).testTag(tag).semantics{contentDescription="Comment"},enabled=enabled,
            textStyle=style.copy(color=if(enabled)colors.onSurface else colors.onSurfaceVariant),minLines=minLines,maxLines=maxLines,cursorBrush=SolidColor(colors.primary),decorationBox={inner->
                Box(Modifier.fillMaxWidth().heightIn(min=(minLines*24+8).dp).background(if(enabled)colors.surface else colors.surfaceVariant)
                    .border(1.dp,colors.outline,RectangleShape).padding(horizontal=8.dp,vertical=7.dp)) {
                    if(text.isEmpty())Text(placeholder,style=style,color=colors.onSurfaceVariant)
                    inner()
                }
            })
        if(showHelp)FormattingHelp()
    }
}
@Composable private fun FormattingHelp() {
    var expanded by remember{mutableStateOf(false)}
    TextButton(onClick={expanded=!expanded},modifier=Modifier.testTag("comment-formatting-help"),contentPadding=PaddingValues(horizontal=2.dp)){
        Text(if(expanded)"Formatting help ▾" else "Formatting help ▸",fontSize=13.sp)
    }
    if(expanded)Text("**bold** · *italic* or _italic_ · ***both*** · `code` · \\* literal star\n\n- bullets: start with -, * or + and a space; indent by one space for a nested list.\n[label](https://example.com) for a link.\n> quote · four spaces or ``` on separate lines for code.",
        Modifier.fillMaxWidth().padding(bottom=6.dp).testTag("comment-formatting-examples"),fontSize=13.sp,lineHeight=19.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable internal fun EditCommentAction(target:CommentEditTarget,enabled:Boolean,edit:(CommentEditTarget)->Unit) {
    Box(Modifier.heightIn(min=40.dp).clickable(enabled=enabled,role=Role.Button){edit(target)}
        .semantics{contentDescription="Edit comment"}.testTag("edit-comment-${target.id}").padding(horizontal=3.dp),contentAlignment=Alignment.Center){
        Text("Edit",fontSize=13.sp,color=MaterialTheme.colorScheme.primary)
    }
}
@Composable internal fun CommentEditDialog(edit:CommentEditorState,onDraft:(String)->Unit,save:()->Unit,reload:()->Unit,close:()->Unit) {
    var discard by remember{mutableStateOf(false)}
    val closeRequested:()->Unit={if(!edit.saving){if(edit.dirty)discard=true else close()}}
    Dialog(onDismissRequest=closeRequested,properties=DialogProperties(usePlatformDefaultWidth=false,dismissOnBackPress=!edit.saving,dismissOnClickOutside=false)) {
        Surface(Modifier.fillMaxWidth().fillMaxHeight(.95f).padding(horizontal=10.dp),shape=RectangleShape,color=MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(12.dp).testTag("comment-edit-panel")) {
                Text("Edit comment",fontSize=22.sp,lineHeight=29.sp,fontWeight=FontWeight.Bold)
                if(edit.loading||edit.saving)LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=8.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    if(edit.form==null)Text(if(edit.loading)"Loading comment…" else "The comment editor is unavailable.")
                    else {
                        Text("Comment",fontSize=14.sp,fontWeight=FontWeight.SemiBold)
                        CommentTextEditor(edit.draft,onDraft,!edit.loading&&!edit.saving,"Write a comment","comment-edit-field",minLines=5,maxLines=9,showHelp=false)
                        Text("${edit.draft.codePointCount(0,edit.draft.length)}/4000",fontSize=12.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if(edit.dirty)"Live preview" else "Saved",fontSize=17.sp,fontWeight=FontWeight.Bold)
                        // Preview links are visually rendered, but the draft never opens a link
                        // or triggers a preview request while the editor is active.
                        val preview=remember(edit.draft,edit.form){if(edit.dirty)CommentDraft.preview(edit.draft)else edit.form.savedPreview}
                        RichBody(preview,{},Modifier.fillMaxWidth().testTag("comment-edit-preview"),detail=true,interactiveLinks=false)
                        if((edit.blocked||edit.reviewRequired)&&edit.dirty){Text("Last verified saved version",fontSize=17.sp,fontWeight=FontWeight.Bold);RichBody(edit.form.savedPreview,{},detail=true,interactiveLinks=false)}
                        FormattingHelp()
                        Text("Only Save publishes your changes. No streetcred is spent for editing.",fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    edit.error?.let{Text(it,color=MaterialTheme.colorScheme.error,fontSize=14.sp,modifier=Modifier.testTag("comment-edit-error"))}
                }
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp),verticalAlignment=Alignment.CenterVertically) {
                    Button(onClick=save,enabled=edit.dirty&&CommentDraft.valid(edit.draft)&&!edit.loading&&!edit.saving&&!edit.blocked,shape=RectangleShape,modifier=Modifier.testTag("comment-edit-save")){Text(if(edit.dirty)"Save" else "Saved")}
                    if(edit.blocked)TextButton(onClick=reload,enabled=!edit.loading&&!edit.saving,modifier=Modifier.testTag("comment-edit-reload")){Text("Reload")}
                    TextButton(onClick=closeRequested,enabled=!edit.saving,modifier=Modifier.testTag("comment-edit-back")){Text(if(Routes.storyId(edit.readerPath)!=null)"Back to thread" else "Back")}
                }
            }
        }
    }
    if(discard)AlertDialog(onDismissRequest={discard=false},title={Text("Discard unsaved changes?")},text={Text("Your draft will not be published.")},confirmButton={TextButton(onClick={discard=false;close()}){Text("Discard")}},dismissButton={TextButton(onClick={discard=false}){Text("Keep editing")}})
}
