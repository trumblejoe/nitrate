package dev.nitrate.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.playback.StillWatching
import dev.nitrate.tv.R
import kotlinx.coroutines.delay

/**
 * "Still watching?": episodes have played on with nothing pressed, so the next one waits. Keep
 * watching, go back to where the last press was (undoing what played since), or stop. No answer
 * for a while: back to the last press, and stop.
 */
@Composable
fun StillWatchingDialog(
    next: MediaItem,
    rewind: StillWatching.Rewind?,
    onKeepWatching: () -> Unit,
    onGoBack: () -> Unit,
    onStop: () -> Unit,
    onNoAnswer: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    TakeFocus(focus, next.id)
    LaunchedEffect(next.id) {
        delay(StillWatching.PROMPT_MS)
        onNoAnswer()
    }
    Dialog(onDismissRequest = onStop) {
        Column(
            Modifier.width(640.dp).background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.large).padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(stringResource(R.string.still_watching_title), style = MaterialTheme.typography.headlineMedium)
            Text(if (next.isEpisode) stringResource(R.string.still_watching_up_next_episode, next.displayTitle, "S${next.seasonNumber ?: "?"}:E${next.indexNumber ?: "?"}") else stringResource(R.string.still_watching_up_next, next.displayTitle), style = MaterialTheme.typography.bodyLarge)
            if (rewind != null) Text(
                if (rewind.unwatch.isNotEmpty()) stringResource(R.string.still_watching_idle_unwatch, formatClock(rewind.back.positionMs))
                else stringResource(R.string.still_watching_idle, formatClock(rewind.back.positionMs)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = onKeepWatching, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.still_watching_keep)) }
                if (rewind != null) OutlinedButton(onClick = onGoBack) { Text(stringResource(R.string.still_watching_go_back)) }
                OutlinedButton(onClick = onStop) { Text(stringResource(R.string.still_watching_stop)) }
            }
        }
    }
}
