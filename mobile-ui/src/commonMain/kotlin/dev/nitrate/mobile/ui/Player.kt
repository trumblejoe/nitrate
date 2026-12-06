package dev.nitrate.mobile.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.player_no_tracks
import dev.nitrate.mobile.ui.res.player_recommended
import org.jetbrains.compose.resources.stringResource

/**
 * The player, per platform: Media3 on Android, Apple's player on iOS. Plays [itemId] from its
 * resume point (or the start, or [startMs]); [local] plays a download.
 */
@Composable
expect fun PlayerScreen(
    actions: AppActions,
    itemId: String,
    fromStart: Boolean,
    onExit: () -> Unit,
    onEnded: () -> Unit,
    local: Boolean = false,
    /** Start here instead of the resume point (e.g. handed over from another device). */
    startMs: Long? = null,
    /** Plays the following episode; null turns Up Next off (e.g. playlists, which queue their own). */
    onPlayNext: ((MediaItem) -> Unit)? = null,
    /** A recap clip: plays from [startMs] to here, unreported, then ends. */
    clipEndMs: Long? = null,
    /** A test play from the playback overview: a short stretch, then what happened (Android; ignored elsewhere). */
    testPlay: ((dev.nitrate.core.playback.TestPlayResult) -> Unit)? = null,
)

@Composable
fun TrackPicker(title: String, choices: List<TrackChoice>, selected: Int?, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (choices.isEmpty()) Text(stringResource(Res.string.player_no_tracks))
            LazyColumn {
                items(choices, key = { it.index }) { choice ->
                    ListItem(
                        // One target per row: the radio button is part of it, so a screen reader reads the track with it.
                        modifier = Modifier.selectable(choice.index == selected, role = Role.RadioButton) { onSelect(choice.index) },
                        leadingContent = { RadioButton(selected = choice.index == selected, onClick = null) },
                        headlineContent = { Text(choice.title) },
                        // "Recommended": what the household's starting way picks here (an admin's choice), for everyone.
                        supportingContent = if (choice.detail == null && !choice.recommended) null else ({
                            Text(listOfNotNull(choice.detail, stringResource(Res.string.player_recommended).takeIf { choice.recommended }).joinToString(" · "))
                        }),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
