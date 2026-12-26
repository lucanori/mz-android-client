package it.mz.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import it.mz.client.core.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReactionSmokeTest {
    @get:Rule val compose=createComposeRule()
    private val viewer=Viewer("fixture","synthetic",0)
    private val counts=VoteAction.reactions.mapIndexed{index,kind->ReactionCount(kind,6-index,kind==VoteAction.Love)}
    private fun comment(controls:Controls)=Comment(21,0,Author("writer"),"now","/item/20#c21",null,0,listOf(RichBlock(listOf(RichSpan("Synthetic comment")))),null,Comment.Status.Live,controls,null)
    @Test fun actualCommentFeedAndThreadReactionPickerShowsSixIconsCountsAndExactFreeChoice() {
        val initial=Controls(reactions=counts,reactionChoices=VoteAction.reactions.toSet())
        var row by mutableStateOf(comment(initial));var enabled by mutableStateOf(true);var feed by mutableStateOf(false)
        var width by mutableIntStateOf(360);var theme by mutableStateOf(ThemeMode.Light)
        val chosen=mutableListOf<Pair<Long,VoteAction>>()
        compose.setContent{MzTheme(theme){Box(Modifier.requiredWidth(width.dp)){
            if(feed)FeedCommentRow(row,enabled,{}, {item,kind->chosen+=item.id to kind},{},{},{},{})
            else ThreadCommentRow(row,false,enabled,{}, {item,kind->chosen+=item.id to kind},{},{},{},{},{})
        }}}
        for(px in listOf(360,412,430)) {
            compose.runOnIdle{width=px}
            for(kind in VoteAction.reactions)compose.onNodeWithTag("reaction-count-21-${kind.value}").assertIsDisplayed()
        }
        val picker=compose.onNodeWithTag("reaction-picker-21")
        picker.assertContentDescriptionEquals("React · You chose Love")
        picker.performClick()
        for(kind in VoteAction.reactions)compose.onNodeWithTag("reaction-choice-21-${kind.value}").assertIsDisplayed()
        compose.onNodeWithTag("reaction-choice-21-love").assertIsSelected().performClick()
        compose.runOnIdle{assertEquals(listOf(21L to VoteAction.Love),chosen)}
        // Refresh from the server removes personal selection; this is not an optimistic count alteration.
        compose.runOnIdle{row=comment(initial.copy(reactions=counts.map{it.copy(mine=false)}));feed=true;theme=ThemeMode.Dark}
        picker.assertContentDescriptionEquals("React").performClick()
        compose.onNodeWithTag("reaction-choice-21-thanks").performClick()
        compose.runOnIdle{assertEquals(listOf(21L to VoteAction.Love,21L to VoteAction.Thanks),chosen);enabled=false}
        picker.assertIsNotEnabled()
        compose.runOnIdle{row=comment(Controls(reactions=counts.map{it.copy(mine=false)}));enabled=true}
        picker.assertDoesNotExist()
        compose.onNodeWithTag("reaction-count-21-love").assertIsDisplayed()
        compose.runOnIdle{row=comment(initial).copy(status=Comment.Status.Deleted)}
        compose.onNodeWithTag("comment-reactions-21").assertDoesNotExist()
    }
}
