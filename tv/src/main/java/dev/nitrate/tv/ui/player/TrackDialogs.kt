package dev.nitrate.tv.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.playback.TrackChoice
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

@Composable
fun TrackDialog(
    title: String,
    choices: List<TrackChoice>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    /** Admins on a details page: removes a track Nitrate made (a second press confirms). */
    onRemove: ((TrackChoice) -> Unit)? = null,
) {
    val focus = remember { FocusRequester() }
    var confirming by remember { mutableStateOf<Int?>(null) }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 520) {
        Column(Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            if (choices.isEmpty()) Text(stringResource(R.string.track_dialogs_no_tracks), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn {
                items(choices, key = { it.index }) { choice ->
                    val isSelected = choice.index == selected
                    ListItem(
                        selected = isSelected,
                        onClick = { onSelect(choice.index) },
                        // The labels first, from what Nitrate knows; the track's own title in the file underneath.
                        headlineContent = { if (choice.off) Text(stringResource(R.string.track_off)) else TrackPills(choice) },
                        supportingContent = choice.name?.let { n -> { Text(n) } },
                        trailingContent = if (isSelected) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        modifier = if (isSelected || (selected == null && choice == choices.first())) Modifier.focusRequester(focus) else Modifier,
                    )
                    if (onRemove != null && choice.madeFix != null) {
                        val sure = confirming == choice.index
                        ListItem(
                            selected = false,
                            onClick = { if (sure) { confirming = null; onRemove(choice) } else confirming = choice.index },
                            headlineContent = { Text(if (sure) stringResource(R.string.track_remove_confirm) else stringResource(R.string.track_remove), color = MaterialTheme.colorScheme.error) },
                            supportingContent = { Text(stringResource(R.string.track_remove_note)) },
                        )
                    }
                }
            }
        }
        // Inside the panel: its window composes after the caller, so asked from outside, focus has nothing to land on.
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/**
 * "How you watch <show>": each way the show offers in plain words, focus on the current one (else
 * the first). One choice for every episode, on every device.
 */
@Composable
fun WayOfWatchingPanel(
    show: String,
    setup: dev.nitrate.core.playback.TrackSetup,
    onChoose: (dev.nitrate.core.playback.WayOfWatching) -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 520) {
        Column(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.track_dialogs_way_title, show), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            setup.ways.forEachIndexed { i, way ->
                val chosen = way == setup.way
                ListItem(
                    selected = chosen,
                    onClick = { onChoose(way) },
                    headlineContent = { Text(way.label) },
                    supportingContent = { Text(setup.describe(way)) },
                    trailingContent = if (chosen) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                    modifier = if (chosen || (setup.way !in setup.ways && i == 0)) Modifier.focusRequester(focus) else Modifier,
                )
            }
            Text(stringResource(R.string.track_dialogs_way_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** A track choice's title, "Off" in this app's words. */
@Composable
internal fun trackTitle(choice: dev.nitrate.core.playback.TrackChoice): String =
    if (choice.off) stringResource(R.string.track_off) else choice.title

/** A track's labels as pills, each in this app's words, wrapping onto a second row when they don't fit. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TrackPills(choice: dev.nitrate.core.playback.TrackChoice) {
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp)) {
        choice.pills.forEach { pill ->
            // Drawn in the row's own colour, so a pill reads on the focused row as on the others.
            val tone = androidx.tv.material3.LocalContentColor.current
            Text(
                pillWords(pill),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier
                    .background(tone.copy(alpha = 0.14f), RoundedCornerShape(50))
                    .padding(horizontal = 10.dp, vertical = 2.dp),
            )
        }
    }
}

/** One pill's words: a language by name, a kind or mark from the strings file, a format as it is. */
@Composable
internal fun pillWords(pill: dev.nitrate.core.playback.TrackPill): String = when (pill) {
    is dev.nitrate.core.playback.TrackPill.Language -> dev.nitrate.core.playback.languageName(pill.code)
    is dev.nitrate.core.playback.TrackPill.Kind -> stringResource(kindWords(pill.kind))
    is dev.nitrate.core.playback.TrackPill.Mark -> stringResource(trackMarkWords(pill.mark))
    is dev.nitrate.core.playback.TrackPill.Format -> pill.text
}

/** A track's labels in one line, for places with room for only a line (chips). */
@Composable
internal fun trackDetail(choice: dev.nitrate.core.playback.TrackChoice): String? =
    choice.pills.map { pillWords(it) }.joinToString(" · ").ifEmpty { null }

internal fun kindWords(kind: dev.nitrate.core.playback.SubtitleContent): Int = when (kind) {
    dev.nitrate.core.playback.SubtitleContent.FULL -> R.string.subtitle_kind_full
    dev.nitrate.core.playback.SubtitleContent.SIGNS -> R.string.subtitle_kind_signs
    dev.nitrate.core.playback.SubtitleContent.FOREIGN_LINES -> R.string.subtitle_kind_foreign
    dev.nitrate.core.playback.SubtitleContent.HEARING_IMPAIRED -> R.string.subtitle_kind_hearing_impaired
    dev.nitrate.core.playback.SubtitleContent.COMMENTARY -> R.string.subtitle_kind_commentary
    dev.nitrate.core.playback.SubtitleContent.EMPTY -> R.string.subtitle_kind_empty
}

internal fun trackMarkWords(mark: dev.nitrate.core.playback.TrackMark): Int = when (mark) {
    dev.nitrate.core.playback.TrackMark.NITRATE -> R.string.track_mark_nitrate
    dev.nitrate.core.playback.TrackMark.ORIGINAL -> R.string.track_mark_original
    dev.nitrate.core.playback.TrackMark.DUB -> R.string.track_mark_dub
    dev.nitrate.core.playback.TrackMark.DEFAULT -> R.string.track_mark_default
    dev.nitrate.core.playback.TrackMark.FORCED -> R.string.track_mark_forced
    dev.nitrate.core.playback.TrackMark.EXTERNAL -> R.string.track_mark_external
    dev.nitrate.core.playback.TrackMark.COMMENTARY -> R.string.track_mark_commentary
    dev.nitrate.core.playback.TrackMark.AUDIO_DESCRIPTION -> R.string.track_mark_audio_description
    dev.nitrate.core.playback.TrackMark.NOT_SCANNED -> R.string.track_mark_not_scanned
}
