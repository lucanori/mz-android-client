package it.mz.client

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.*
import it.mz.client.core.ChatSession

/**
 * Reader and Home chat are mutually exclusive routes. The chat owns its own
 * BackHandler and foreground session; reader Back is disabled while it is
 * mounted. Closing is idempotent and refreshes the reader after that route
 * has been restored, rather than doing network/navigation work from the
 * platform Back callback during chat disposal.
 */
@Composable
internal fun ReaderChatHost(
    actor:String?,
    canReaderBack:Boolean,
    onReaderBack:()->Unit,
    onReturnToReader:()->Unit,
    openLink:(String)->Unit,
    chatSessionOverride:ChatSession?=null,
    reader:@Composable (openChat:()->Unit,returningFromChat:Boolean)->Unit
) {
    var enteredActor by remember{mutableStateOf<String?>(null)}
    var refreshAfterClose by remember{mutableStateOf(false)}
    val chatOpen=enteredActor!=null&&enteredActor==actor
    val currentReturn by rememberUpdatedState(onReturnToReader)
    LaunchedEffect(actor,enteredActor) {
        if(enteredActor!=null&&!chatOpen)enteredActor=null
    }
    LaunchedEffect(chatOpen,refreshAfterClose) {
        if(!chatOpen&&refreshAfterClose) {
            refreshAfterClose=false
            currentReturn()
        }
    }
    BackHandler(enabled=!chatOpen&&canReaderBack,onBack=onReaderBack)
    if(chatOpen&&actor!=null) {
        key(actor) {
            ChatScreen(actor,onClose={
                if(enteredActor==actor) {
                    enteredActor=null
                    refreshAfterClose=true
                }
            },link=openLink,sessionOverride=chatSessionOverride)
        }
    } else {
        reader({if(actor!=null)enteredActor=actor},refreshAfterClose)
    }
}
