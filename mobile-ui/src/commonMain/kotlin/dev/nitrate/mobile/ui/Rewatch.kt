package dev.nitrate.mobile.ui

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import dev.nitrate.android.words.text
import dev.nitrate.core.playlists.PlaylistRuns
import dev.nitrate.core.playlists.RewatchChoice
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.rewatch_cancel
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Starts, moves and stops a show's rewatch from its page (core `Rewatches`), asking first where its progress would go. */
internal class RewatchControl(private val underWay: () -> Boolean, private val act: (RewatchChoice) -> Unit) {
    internal var asking by mutableStateOf<RewatchChoice?>(null)

    fun choose(choice: RewatchChoice) {
        if (choice.asks(underWay()) != null) asking = choice else act(choice)
    }

    internal fun confirmed(choice: RewatchChoice) {
        asking = null
        act(choice)
    }
}

/**
 * One for show [showId]'s page, with its question ([fromId]: the episode or season "Rewatch from here" begins
 * with; [underWay]: there is a rewatch now). The page then shows the rewatch, or the user's own marks once it's stopped.
 */
@Composable
internal fun rememberRewatchControl(actions: AppActions, showId: String?, fromId: String?, underWay: Boolean): RewatchControl {
    val tell = dev.nitrate.mobile.platform.rememberPlatformActions().toast
    val viewing by rememberUpdatedState(LocalViewing.current)
    val there by rememberUpdatedState(underWay)
    val control = remember(actions, showId, fromId) {
        var busy = false
        RewatchControl({ there }) { choice ->
            if (showId != null && !busy) {
                busy = true
                actions.scope.launch {
                    val failed = try { actions.container.rewatchSaid(choice, showId, fromId) } finally { busy = false }
                    if (failed != null) tell(failed) else viewing?.switch?.invoke(PlaylistRuns.rewatch(showId).takeIf { choice != RewatchChoice.STOP })
                }
            }
        }
    }
    control.asking?.let { choice ->
        val (title, text) = choice.asks(underWay) ?: return@let
        NitrateDialog(
            onDismissRequest = { control.asking = null },
            title = { Text(title.text()) },
            text = { Text(text.text()) },
            confirmButton = { TextButton(onClick = { control.confirmed(choice) }) { Text(choice.label.text()) } },
            dismissButton = { TextButton(onClick = { control.asking = null }) { Text(stringResource(Res.string.rewatch_cancel)) } },
        )
    }
    return control
}
