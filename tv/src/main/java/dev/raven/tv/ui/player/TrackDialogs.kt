package dev.raven.tv.ui.player

import dev.raven.tv.ui.theme.errorText
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import dev.raven.core.playback.TrackChoice
import androidx.compose.ui.res.stringResource
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.R

@Composable
fun TrackDialog(
    title: String,
    choices: List<TrackChoice>,
    selected: Int?,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    /** Admins on a details page: removes a track Raven made (a second press confirms). */
    onRemove: ((TrackChoice) -> Unit)? = null,
    /** The button it opened from (its bounds in the window): the list opens beside it, else in the side panel. */
    anchor: androidx.compose.ui.geometry.Rect? = null,
    /** Drawn in the page rather than in a window of its own: the player's. */
    inPage: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    var confirming by remember { mutableStateOf<Int?>(null) }
    dev.raven.tv.ui.lists.ChoicesPanel(anchor, onDismiss, width = 520, inPage = inPage) {
        Column(Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
            if (choices.isEmpty()) Text(stringResource(R.string.track_dialogs_no_tracks), color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(choices, key = { it.index }) { choice ->
                    val isSelected = choice.index == selected
                    ListItem(
                        selected = isSelected,
                        onClick = { onSelect(choice.index) },
                        // The labels first, from what Raven knows; the track's own title in the file underneath.
                        headlineContent = { if (choice.off) Text(stringResource(R.string.track_off)) else TrackPills(choice) },
                        supportingContent = trackSecondLine(choice)?.let { n -> { Text(n) } },
                        trailingContent = if (isSelected) ({ Text("✓", color = dev.raven.tv.ui.theme.accentText()) }) else null,
                        modifier = if (isSelected || (selected == null && choice == choices.first())) Modifier.focusRequester(focus) else Modifier,
                    )
                    if (onRemove != null && choice.madeFix != null) {
                        val sure = confirming == choice.index
                        ListItem(
                            selected = false,
                            onClick = { if (sure) { confirming = null; onRemove(choice) } else confirming = choice.index },
                            headlineContent = { Text(if (sure) stringResource(R.string.track_remove_confirm) else stringResource(R.string.track_remove), color = errorText()) },
                            supportingContent = { Text(stringResource(R.string.track_remove_note)) },
                        )
                    }
                }
            }
        }
        // Inside the panel: its window composes after the caller, so asked from outside, focus has nothing to land on.
        TakeFocus(focus)
    }
}

/** A track choice's title, "Off" in this app's words. */
@Composable
internal fun trackTitle(choice: dev.raven.core.playback.TrackChoice): String =
    if (choice.off) stringResource(R.string.track_off) else choice.title.text()

/** A track's labels as pills, each in this app's words, wrapping onto a second row when they don't fit. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun TrackPills(choice: dev.raven.core.playback.TrackChoice) {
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

/** A track's second line: its own title, and its place where tracks would otherwise look exactly alike ("English 2"). */
@Composable
internal fun trackSecondLine(choice: dev.raven.core.playback.TrackChoice): String? {
    val place = choice.alike ?: return choice.name
    // Tracks otherwise alike: numbered in file order, after their title or else their language.
    val base = choice.name ?: choice.pills.filterIsInstance<dev.raven.core.playback.TrackPill.Language>().firstOrNull()?.let { pillWords(it) }
    return if (base != null) stringResource(R.string.track_alike, base, place) else stringResource(R.string.track_alike_plain, place)
}

/** One pill's words: a language by name, a kind or mark from the strings file, a format as it is. */
@Composable
internal fun pillWords(pill: dev.raven.core.playback.TrackPill): String = when (pill) {
    is dev.raven.core.playback.TrackPill.Language -> dev.raven.core.playback.languageName(pill.code).text()
    is dev.raven.core.playback.TrackPill.Kind -> stringResource(kindWords(pill.kind))
    is dev.raven.core.playback.TrackPill.Mark -> stringResource(trackMarkWords(pill.mark))
    is dev.raven.core.playback.TrackPill.Format -> pill.text.text()
}

/** A track's labels in one line, for places with room for only a line (chips). */
@Composable
internal fun trackDetail(choice: dev.raven.core.playback.TrackChoice): String? =
    choice.pills.map { pillWords(it) }.joinToString(" · ").ifEmpty { null }

internal fun kindWords(kind: dev.raven.core.playback.SubtitleContent): Int = when (kind) {
    dev.raven.core.playback.SubtitleContent.FULL -> R.string.subtitle_kind_full
    dev.raven.core.playback.SubtitleContent.SIGNS -> R.string.subtitle_kind_signs
    dev.raven.core.playback.SubtitleContent.FOREIGN_LINES -> R.string.subtitle_kind_foreign
    dev.raven.core.playback.SubtitleContent.HEARING_IMPAIRED -> R.string.subtitle_kind_hearing_impaired
    dev.raven.core.playback.SubtitleContent.COMMENTARY -> R.string.subtitle_kind_commentary
    dev.raven.core.playback.SubtitleContent.EMPTY -> R.string.subtitle_kind_empty
}

internal fun trackMarkWords(mark: dev.raven.core.playback.TrackMark): Int = when (mark) {
    dev.raven.core.playback.TrackMark.RAVEN -> R.string.track_mark_raven
    dev.raven.core.playback.TrackMark.ORIGINAL -> R.string.track_mark_original
    dev.raven.core.playback.TrackMark.DUB -> R.string.track_mark_dub
    dev.raven.core.playback.TrackMark.DEFAULT -> R.string.track_mark_default
    dev.raven.core.playback.TrackMark.FORCED -> R.string.track_mark_forced
    dev.raven.core.playback.TrackMark.EXTERNAL -> R.string.track_mark_external
    dev.raven.core.playback.TrackMark.COMMENTARY -> R.string.track_mark_commentary
    dev.raven.core.playback.TrackMark.AUDIO_DESCRIPTION -> R.string.track_mark_audio_description
    dev.raven.core.playback.TrackMark.NOT_SCANNED -> R.string.track_mark_not_scanned
}
