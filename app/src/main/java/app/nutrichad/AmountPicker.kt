package app.nutrichad

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource as tr
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val amountSaver=Saver<MutableState<AmountDraft>,String>(
    save={ Json.encodeToString(it.value) },
    restore={ mutableStateOf(Json.decodeFromString<AmountDraft>(it)) }
)

@Composable
internal fun rememberAmount(initial:()->AmountDraft) =
    rememberSaveable(saver=amountSaver) { mutableStateOf(initial()) }

// Keep the original amount selected until the user supplies a valid missing link.
// The existing density/equivalence fields apply to the requested unit only.
@Composable
internal fun MissingEquivalent(draft:AmountDraft,change:(AmountDraft)->Unit) {
    val target=draft.pending ?: return
    val ctx=LocalContext.current
    if(unitRatio(target,draft.base,"1")!=null) {
        Field(tr(R.string.density),draft.density,Modifier.fillMaxWidth(),true) {
            change(draft.copy(density=it,equivalent=""))
        }
    }
    Field(tr(R.string.equivalent)+" · "+ctx.unitName(draft.base)+" / "+ctx.unitName(target),
        draft.equivalent,Modifier.fillMaxWidth(),true) { change(draft.copy(equivalent=it,density="")) }
    Action(tr(R.string.manual_ratio)) { change(draft.copy(equivalent="1",density="")) }
}
