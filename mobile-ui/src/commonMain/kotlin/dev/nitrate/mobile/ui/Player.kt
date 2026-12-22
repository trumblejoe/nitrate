package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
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
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.mobile.ui.res.track_mark_nitrate
import dev.nitrate.mobile.ui.res.track_mark_dub
import dev.nitrate.mobile.ui.res.track_mark_not_scanned
import dev.nitrate.mobile.ui.res.track_alike
import dev.nitrate.mobile.ui.res.track_alike_plain
import dev.nitrate.mobile.ui.res.subtitle_kind_full
import dev.nitrate.mobile.ui.res.subtitle_kind_signs
import dev.nitrate.mobile.ui.res.subtitle_kind_foreign
import dev.nitrate.mobile.ui.res.subtitle_kind_hearing_impaired
import dev.nitrate.mobile.ui.res.subtitle_kind_commentary
import dev.nitrate.mobile.ui.res.subtitle_kind_empty
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.player_no_tracks
import dev.nitrate.mobile.ui.res.track_off
import dev.nitrate.mobile.ui.res.track_remove
import dev.nitrate.mobile.ui.res.track_remove_confirm
import dev.nitrate.mobile.ui.res.track_remove_note
import dev.nitrate.mobile.ui.res.track_mark_original
import dev.nitrate.mobile.ui.res.track_mark_default
import dev.nitrate.mobile.ui.res.track_mark_forced
import dev.nitrate.mobile.ui.res.track_mark_external
import dev.nitrate.mobile.ui.res.track_mark_commentary
import dev.nitrate.mobile.ui.res.track_mark_audio_description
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
    /** A stretch from [startMs] to here ("Watch from here" in Catch up), unreported, then it ends. */
    clipEndMs: Long? = null,
    /** Opens Catch up over this, given where to carry on from afterwards; null: not offered. */
    onCatchUp: ((Long) -> Unit)? = null,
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
                        // The labels first, from what Nitrate knows; the track's own title in the file underneath.
                        headlineContent = { if (choice.off) Text(stringResource(Res.string.track_off)) else TrackPills(choice) },
                        supportingContent = trackSecondLine(choice)?.let { n -> { Text(n) } },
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
    if (choice.off) stringResource(Res.string.track_off) else choice.title.text()

/** A track's labels as pills, each in the app's words, wrapping onto a second row when they don't fit. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun TrackPills(choice: TrackChoice) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
        choice.pills.forEach { pill ->
            val tone = androidx.compose.material3.LocalContentColor.current
            Text(
                pillWords(pill),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .background(tone.copy(alpha = 0.12f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
    }
}

/** A track's second line: its own title, and its place where tracks would otherwise look exactly alike ("English 2"). */
@Composable
fun trackSecondLine(choice: dev.nitrate.core.playback.TrackChoice): String? {
    val place = choice.alike ?: return choice.name
    // Tracks otherwise alike: numbered in file order, after their title or else their language.
    val base = choice.name ?: choice.pills.filterIsInstance<dev.nitrate.core.playback.TrackPill.Language>().firstOrNull()?.let { pillWords(it) }
    return if (base != null) stringResource(Res.string.track_alike, base, place) else stringResource(Res.string.track_alike_plain, place)
}

/** One pill's words: a language by name, a kind or mark from the strings file, a format as it is. */
@Composable
fun pillWords(pill: dev.nitrate.core.playback.TrackPill): String = when (pill) {
    is dev.nitrate.core.playback.TrackPill.Language -> dev.nitrate.core.playback.languageName(pill.code).text()
    is dev.nitrate.core.playback.TrackPill.Kind -> stringResource(kindWords(pill.kind))
    is dev.nitrate.core.playback.TrackPill.Mark -> stringResource(trackMarkWords(pill.mark))
    is dev.nitrate.core.playback.TrackPill.Format -> pill.text.text()
}

/** A track's labels in one line, for places with room for only a line (chips). */
@Composable
fun trackDetail(choice: TrackChoice): String? = choice.pills.map { pillWords(it) }.joinToString(" · ").ifEmpty { null }

fun kindWords(kind: dev.nitrate.core.playback.SubtitleContent): org.jetbrains.compose.resources.StringResource = when (kind) {
    dev.nitrate.core.playback.SubtitleContent.FULL -> Res.string.subtitle_kind_full
    dev.nitrate.core.playback.SubtitleContent.SIGNS -> Res.string.subtitle_kind_signs
    dev.nitrate.core.playback.SubtitleContent.FOREIGN_LINES -> Res.string.subtitle_kind_foreign
    dev.nitrate.core.playback.SubtitleContent.HEARING_IMPAIRED -> Res.string.subtitle_kind_hearing_impaired
    dev.nitrate.core.playback.SubtitleContent.COMMENTARY -> Res.string.subtitle_kind_commentary
    dev.nitrate.core.playback.SubtitleContent.EMPTY -> Res.string.subtitle_kind_empty
}

fun trackMarkWords(mark: dev.nitrate.core.playback.TrackMark): org.jetbrains.compose.resources.StringResource = when (mark) {
    dev.nitrate.core.playback.TrackMark.NITRATE -> Res.string.track_mark_nitrate
    dev.nitrate.core.playback.TrackMark.ORIGINAL -> Res.string.track_mark_original
    dev.nitrate.core.playback.TrackMark.DUB -> Res.string.track_mark_dub
    dev.nitrate.core.playback.TrackMark.DEFAULT -> Res.string.track_mark_default
    dev.nitrate.core.playback.TrackMark.FORCED -> Res.string.track_mark_forced
    dev.nitrate.core.playback.TrackMark.EXTERNAL -> Res.string.track_mark_external
    dev.nitrate.core.playback.TrackMark.COMMENTARY -> Res.string.track_mark_commentary
    dev.nitrate.core.playback.TrackMark.AUDIO_DESCRIPTION -> Res.string.track_mark_audio_description
    dev.nitrate.core.playback.TrackMark.NOT_SCANNED -> Res.string.track_mark_not_scanned
}
