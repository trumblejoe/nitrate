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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.clickable
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.player_no_tracks
import dev.nitrate.mobile.ui.res.track_off
import dev.nitrate.mobile.ui.res.track_remove
import dev.nitrate.mobile.ui.res.track_remove_confirm
import dev.nitrate.mobile.ui.res.track_remove_note
import dev.nitrate.mobile.ui.res.track_mark_name
import dev.nitrate.mobile.ui.res.track_mark_made
import dev.nitrate.mobile.ui.res.track_mark_original
import dev.nitrate.mobile.ui.res.track_mark_default
import dev.nitrate.mobile.ui.res.track_mark_forced
import dev.nitrate.mobile.ui.res.track_mark_external
import dev.nitrate.mobile.ui.res.track_mark_commentary
import dev.nitrate.mobile.ui.res.track_mark_audio_description
import dev.nitrate.mobile.ui.res.track_mark_not_read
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
fun TrackPicker(
    title: String,
    choices: List<TrackChoice>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    /** Admins on a details page: removes a track Nitrate made (a second tap confirms). */
    onRemove: ((TrackChoice) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var confirming by remember { mutableStateOf<Int?>(null) }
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
                        headlineContent = { Text(trackTitle(choice)) },
                        // "Recommended": what the household's starting way picks here (an admin's choice), for everyone.
                        supportingContent = trackDetail(choice)?.let { d -> { Text(d) } },
                    )
                    if (onRemove != null && choice.madeFix != null) {
                        val sure = confirming == choice.index
                        ListItem(
                            modifier = Modifier.clickable { if (sure) { confirming = null; onRemove(choice) } else confirming = choice.index },
                            headlineContent = { Text(if (sure) stringResource(Res.string.track_remove_confirm) else stringResource(Res.string.track_remove), color = MaterialTheme.colorScheme.error) },
                            supportingContent = { Text(stringResource(Res.string.track_remove_note)) },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

/** A track choice's title, "Off" in the app's words. */
@Composable
fun trackTitle(choice: TrackChoice): String =
    if (choice.off) stringResource(Res.string.track_off) else choice.title

/** What tells a track choice from its neighbours, in the app's words: its marks, the file's own name for it, its format, and "Recommended". */
@Composable
fun trackDetail(choice: TrackChoice): String? {
    val parts = choice.marks.map { stringResource(trackMarkWords(it)) } +
        listOfNotNull(
            choice.name?.let { stringResource(Res.string.track_mark_name, it) },
            choice.format,
            stringResource(Res.string.player_recommended).takeIf { choice.recommended },
        )
    return parts.joinToString(" · ").ifEmpty { null }
}

fun trackMarkWords(mark: dev.nitrate.core.playback.TrackMark): org.jetbrains.compose.resources.StringResource = when (mark) {
    dev.nitrate.core.playback.TrackMark.MADE_BY_NITRATE -> Res.string.track_mark_made
    dev.nitrate.core.playback.TrackMark.ORIGINAL -> Res.string.track_mark_original
    dev.nitrate.core.playback.TrackMark.DEFAULT -> Res.string.track_mark_default
    dev.nitrate.core.playback.TrackMark.FORCED -> Res.string.track_mark_forced
    dev.nitrate.core.playback.TrackMark.EXTERNAL -> Res.string.track_mark_external
    dev.nitrate.core.playback.TrackMark.COMMENTARY -> Res.string.track_mark_commentary
    dev.nitrate.core.playback.TrackMark.AUDIO_DESCRIPTION -> Res.string.track_mark_audio_description
    dev.nitrate.core.playback.TrackMark.NOT_READ -> Res.string.track_mark_not_read
}
