package dev.raven.mobile.ui

import dev.raven.android.words.text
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
import dev.raven.core.model.MediaItem
import dev.raven.core.playback.TrackChoice
import dev.raven.mobile.ui.res.track_mark_raven
import dev.raven.mobile.ui.res.track_mark_dub
import dev.raven.mobile.ui.res.track_mark_not_scanned
import dev.raven.mobile.ui.res.track_alike
import dev.raven.mobile.ui.res.track_alike_plain
import dev.raven.mobile.ui.res.subtitle_kind_full
import dev.raven.mobile.ui.res.subtitle_kind_signs
import dev.raven.mobile.ui.res.subtitle_kind_foreign
import dev.raven.mobile.ui.res.subtitle_kind_hearing_impaired
import dev.raven.mobile.ui.res.subtitle_kind_commentary
import dev.raven.mobile.ui.res.subtitle_kind_empty
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.close
import dev.raven.mobile.ui.res.player_no_tracks
import dev.raven.mobile.ui.res.track_off
import dev.raven.mobile.ui.res.track_remove
import dev.raven.mobile.ui.res.track_remove_confirm
import dev.raven.mobile.ui.res.track_remove_note
import dev.raven.mobile.ui.res.track_mark_original
import dev.raven.mobile.ui.res.track_mark_default
import dev.raven.mobile.ui.res.track_mark_forced
import dev.raven.mobile.ui.res.track_mark_external
import dev.raven.mobile.ui.res.track_mark_commentary
import dev.raven.mobile.ui.res.track_mark_audio_description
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
    /** A test play from the playback overview: a short stretch, then what happened (Android; ignored elsewhere). */
    testPlay: ((dev.raven.core.playback.TestPlayResult) -> Unit)? = null,
)

@Composable
fun TrackPicker(
    title: String,
    choices: List<TrackChoice>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    /** Admins on a details page: removes a track Raven made (a second tap confirms). */
    onRemove: ((TrackChoice) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var confirming by remember { mutableStateOf<Int?>(null) }
    RavenDialog(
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
                        // The labels first, from what Raven knows; the track's own title in the file underneath.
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
fun trackSecondLine(choice: dev.raven.core.playback.TrackChoice): String? {
    val place = choice.alike ?: return choice.name
    // Tracks otherwise alike: numbered in file order, after their title or else their language.
    val base = choice.name ?: choice.pills.filterIsInstance<dev.raven.core.playback.TrackPill.Language>().firstOrNull()?.let { pillWords(it) }
    return if (base != null) stringResource(Res.string.track_alike, base, place) else stringResource(Res.string.track_alike_plain, place)
}

/** One pill's words: a language by name, a kind or mark from the strings file, a format as it is. */
@Composable
fun pillWords(pill: dev.raven.core.playback.TrackPill): String = when (pill) {
    is dev.raven.core.playback.TrackPill.Language -> dev.raven.core.playback.languageName(pill.code).text()
    is dev.raven.core.playback.TrackPill.Kind -> stringResource(kindWords(pill.kind))
    is dev.raven.core.playback.TrackPill.Mark -> stringResource(trackMarkWords(pill.mark))
    is dev.raven.core.playback.TrackPill.Format -> pill.text.text()
}

/** A track's labels in one line, for places with room for only a line (chips). */
@Composable
fun trackDetail(choice: TrackChoice): String? = choice.pills.map { pillWords(it) }.joinToString(" · ").ifEmpty { null }

fun kindWords(kind: dev.raven.core.playback.SubtitleContent): org.jetbrains.compose.resources.StringResource = when (kind) {
    dev.raven.core.playback.SubtitleContent.FULL -> Res.string.subtitle_kind_full
    dev.raven.core.playback.SubtitleContent.SIGNS -> Res.string.subtitle_kind_signs
    dev.raven.core.playback.SubtitleContent.FOREIGN_LINES -> Res.string.subtitle_kind_foreign
    dev.raven.core.playback.SubtitleContent.HEARING_IMPAIRED -> Res.string.subtitle_kind_hearing_impaired
    dev.raven.core.playback.SubtitleContent.COMMENTARY -> Res.string.subtitle_kind_commentary
    dev.raven.core.playback.SubtitleContent.EMPTY -> Res.string.subtitle_kind_empty
}

fun trackMarkWords(mark: dev.raven.core.playback.TrackMark): org.jetbrains.compose.resources.StringResource = when (mark) {
    dev.raven.core.playback.TrackMark.RAVEN -> Res.string.track_mark_raven
    dev.raven.core.playback.TrackMark.ORIGINAL -> Res.string.track_mark_original
    dev.raven.core.playback.TrackMark.DUB -> Res.string.track_mark_dub
    dev.raven.core.playback.TrackMark.DEFAULT -> Res.string.track_mark_default
    dev.raven.core.playback.TrackMark.FORCED -> Res.string.track_mark_forced
    dev.raven.core.playback.TrackMark.EXTERNAL -> Res.string.track_mark_external
    dev.raven.core.playback.TrackMark.COMMENTARY -> Res.string.track_mark_commentary
    dev.raven.core.playback.TrackMark.AUDIO_DESCRIPTION -> Res.string.track_mark_audio_description
    dev.raven.core.playback.TrackMark.NOT_SCANNED -> Res.string.track_mark_not_scanned
}
