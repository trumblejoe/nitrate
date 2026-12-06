package dev.nitrate.tv.ui.details

import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.diagnostics.TrackFixes
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.SubtitleContent
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.tv.R
import kotlinx.coroutines.launch

/** Picture-based subtitle codecs: tracks are made from text subtitles only. */
/** At most this many of the found lines are listed; the rest are counted. */
private const val PREVIEW_LINES_SHOWN = 12

/** A line's time as the player shows it ("5:12", "1:02:07"). */
private fun previewTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

private val PICTURE_SUBTITLES = setOf("pgssub", "hdmv_pgs_subtitle", "pgs", "dvdsub", "dvd_subtitle", "vobsub", "dvbsub", "dvb_subtitle")

/**
 * Details page → More → Make a subtitle track… (admins, Companion `trackfixes`): a signs and
 * songs track or a foreign-language lines track made from one of the title's full text subtitle
 * tracks, written beside the video as a forced track. Focus starts on the kind chosen.
 */
@Composable
internal fun MakeTrackPanel(container: AppContainer, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var sources by remember { mutableStateOf<List<TrackChoice>?>(null) }
    var source by remember { mutableStateOf<Int?>(null) }
    var kind by remember { mutableStateOf(TrackFixes.SIGNS) }
    var pictures by remember { mutableStateOf(emptySet<Int>()) }
    // A picture track gives only its forced subtitles; a text track signs and songs or foreign lines.
    LaunchedEffect(source, pictures) {
        kind = if (source in pictures) TrackFixes.FORCED else if (kind == TrackFixes.FORCED) TrackFixes.SIGNS else kind
    }
    var finding by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<dev.nitrate.core.diagnostics.TrackPreview?>(null) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(item.id) {
        val setup = runCatching { container.trackSetup(item) }.getOrNull()
        val kinds = setup?.labels?.kinds?.values.orEmpty().filter { !it.made }
        val full = kinds.filter { it.kind == SubtitleContent.FULL && it.stream.codec?.lowercase() !in PICTURE_SUBTITLES }.map { it.stream.index }.toSet()
        // Blu-ray picture tracks (PGS): their own forced subtitles can be taken out as a track.
        pictures = kinds.filter { it.kind.dialogue && TrackFixes.isPgs(it.stream.codec) }.map { it.stream.index }.toSet()
        sources = setup?.subtitleChoices().orEmpty().filter { it.index in full || it.index in pictures }
        source = sources?.firstOrNull()?.index
    }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 560) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.make_track_title), style = MaterialTheme.typography.headlineSmall)
            val list = sources
            when {
                result != null -> {
                    Text(result!!)
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                }
                working -> Text(stringResource(R.string.make_track_working), color = MaterialTheme.colorScheme.onSurfaceVariant)
                finding -> Text(stringResource(R.string.make_track_finding), color = MaterialTheme.colorScheme.onSurfaceVariant)
                preview != null -> {
                    // What would be written, and why; nothing is written until Make track.
                    val found = preview!!
                    Text(pluralStringResource(R.plurals.make_track_found, found.lines.size, found.lines.size), style = MaterialTheme.typography.titleMedium)
                    found.evidence.forEach { (why, n) -> Text(stringResource(R.string.make_track_reason, why, n), style = MaterialTheme.typography.bodySmall) }
                    found.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    found.lines.take(PREVIEW_LINES_SHOWN).forEach { line ->
                        Text(stringResource(R.string.make_track_line, previewTime(line.startMs), line.text), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    }
                    val more = found.lines.size - PREVIEW_LINES_SHOWN
                    if (more > 0) Text(pluralStringResource(R.plurals.make_track_more, more, more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(modifier = Modifier.focusRequester(first), onClick = {
                            working = true
                            scope.launch {
                                result = runCatching { container.makeTrack(item, kind, source!!, found.id) }
                                    .fold({ context.resources.getQuantityString(R.plurals.make_track_done, it.lines, it.lines) }, { it.message ?: "" })
                                working = false
                            }
                        }) { Text(stringResource(R.string.make_track_go)) }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    }
                }
                list == null -> Text(stringResource(R.string.working), color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> {
                    Text(stringResource(R.string.make_track_no_source))
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                }
                else -> {
                    (if (source in pictures) listOf(Triple(TrackFixes.FORCED, R.string.make_track_forced, R.string.make_track_forced_detail))
                    else listOf(
                        Triple(TrackFixes.SIGNS, R.string.make_track_signs, R.string.make_track_signs_detail),
                        Triple(TrackFixes.FOREIGN, R.string.make_track_foreign, R.string.make_track_foreign_detail),
                    )).forEach { (k, title, detail) ->
                        ListItem(
                            selected = kind == k,
                            onClick = { kind = k },
                            headlineContent = { Text(stringResource(title)) },
                            supportingContent = { Text(stringResource(detail)) },
                            trailingContent = if (kind == k) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                            modifier = if (k == TrackFixes.SIGNS || k == TrackFixes.FORCED) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                    list.forEach { choice ->
                        ListItem(
                            selected = source == choice.index,
                            onClick = { source = choice.index },
                            headlineContent = { Text(stringResource(R.string.make_track_source, choice.title)) },
                            trailingContent = if (source == choice.index) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        )
                    }
                    Text(stringResource(R.string.make_track_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = source != null, onClick = {
                            finding = true
                            scope.launch {
                                runCatching { container.previewTrack(item, kind, source!!) }
                                    .onSuccess { preview = it }
                                    .onFailure { result = it.message ?: "" }
                                finding = false
                            }
                        }) { Text(stringResource(R.string.make_track_find)) }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
    LaunchedEffect(sources == null, result == null, preview == null) { runCatching { first.requestFocus() } }
}
