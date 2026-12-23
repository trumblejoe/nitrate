package dev.nitrate.tv.ui.details

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.diagnostics.PreviewGroup
import dev.nitrate.core.diagnostics.TrackFixes
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.SubtitleContent
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.tv.R
import kotlinx.coroutines.launch

/** A line's time as the player shows it ("5:12", "1:02:07"). */
private fun previewTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

/** Picture-based subtitle codecs: only Blu-ray ones (PGS) give a track, from the subtitles they mark forced. */
private val PICTURE_SUBTITLES = setOf("pgssub", "hdmv_pgs_subtitle", "pgs", "dvdsub", "dvd_subtitle", "vobsub", "dvbsub", "dvb_subtitle")

/** What a found line is, in words. */
@Composable
private fun groupWords(group: PreviewGroup?): String = stringResource(
    when (group) {
        PreviewGroup.SONG -> R.string.make_track_group_song
        PreviewGroup.FOREIGN -> R.string.make_track_group_foreign
        PreviewGroup.FORCED -> R.string.make_track_group_forced
        PreviewGroup.SIGN, null -> R.string.make_track_group_sign
    },
)

/**
 * Details page → More → Make a subtitle track… (admins, Companion `trackfixes`): a forced track
 * made from one of the title's full text subtitle tracks for the audio chosen (signs, songs not
 * sung in the audio's language, and lines spoken in another language), or from a Blu-ray picture
 * track's own forced subtitles, written beside the video. The lines found are listed first, by
 * group, with their words hidden until asked for; a group or a single line can be left out before
 * Make track writes the rest. Focus starts on the first subtitle track.
 */
@Composable
internal fun MakeTrackPanel(container: AppContainer, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var setup by remember { mutableStateOf<dev.nitrate.core.playback.TrackSetup?>(null) }
    var sources by remember { mutableStateOf<List<TrackChoice>?>(null) }
    var source by remember { mutableStateOf<Int?>(null) }
    var audio by remember { mutableStateOf<Int?>(null) }
    var pictures by remember { mutableStateOf(emptySet<Int>()) }
    // The audio the track goes with, as the Companion would choose it, until the admin picks another.
    LaunchedEffect(source, setup) { setup?.let { audio = TrackFixes.audioFor(it.source, source) } }
    var finding by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<dev.nitrate.core.diagnostics.TrackPreview?>(null) }
    var kept by remember { mutableStateOf(emptySet<Int>()) }
    var showWords by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(item.id) {
        val s = runCatching { container.trackSetup(item, usingFile = true) }.getOrNull()
        val kinds = s?.labels?.kinds?.values.orEmpty().filter { !it.made }
        val full = kinds.filter { it.kind == SubtitleContent.FULL && it.stream.codec?.lowercase() !in PICTURE_SUBTITLES }.map { it.stream.index }.toSet()
        // Blu-ray picture tracks (PGS): their own forced subtitles can be taken out as a track.
        pictures = kinds.filter { it.kind.dialogue && TrackFixes.isPgs(it.stream.codec) }.map { it.stream.index }.toSet()
        sources = s?.subtitleChoices().orEmpty().filter { it.index in full || it.index in pictures }
        source = sources?.firstOrNull()?.index
        setup = s
    }
    val picture = source in pictures
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 600) {
        // The found lines can run long: the panel scrolls to follow focus.
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                    found.note?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    // Each group in or out at once.
                    found.lines.withIndex().groupBy { it.value.kind }.forEach { (group, lines) ->
                        val places = lines.map { it.index }.toSet()
                        val all = places.all { it in kept }
                        ListItem(
                            selected = all,
                            onClick = { kept = if (all) kept - places else kept + places },
                            headlineContent = { Text(groupWords(group)) },
                            supportingContent = { Text(stringResource(R.string.make_track_group_count, places.count { it in kept }, places.size)) },
                            trailingContent = if (all) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        )
                    }
                    Text(pluralStringResource(R.plurals.make_track_kept, kept.size, kept.size), style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = kept.isNotEmpty(), modifier = Modifier.focusRequester(first), onClick = {
                            working = true
                            scope.launch {
                                result = runCatching {
                                    container.makeTrack(item, TrackFixes.FORCED, source!!, found.id, audio.takeIf { !picture }, TrackFixes.leftOut(found, kept))
                                }.fold({ context.resources.getQuantityString(R.plurals.make_track_done, it.lines, it.lines) }, { it.said() ?: "" })
                                working = false
                            }
                        }) { Text(stringResource(R.string.make_track_go)) }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    }
                    if (!picture) {
                        // The words can give the episode away: hidden until asked for.
                        ListItem(
                            selected = showWords,
                            onClick = { showWords = !showWords },
                            headlineContent = { Text(stringResource(R.string.make_track_show_words)) },
                            supportingContent = { Text(stringResource(R.string.make_track_show_words_note)) },
                            trailingContent = if (showWords) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        )
                        found.lines.forEachIndexed { i, line ->
                            val keep = i in kept
                            ListItem(
                                selected = keep,
                                onClick = { kept = if (keep) kept - i else kept + i },
                                headlineContent = { Text(stringResource(R.string.make_track_line_heading, previewTime(line.startMs), groupWords(line.kind))) },
                                supportingContent = { Text(if (showWords) line.text else line.reason.text(), maxLines = 2) },
                                trailingContent = { Text(stringResource(if (keep) R.string.make_track_line_kept else R.string.make_track_line_left_out), color = if (keep) dev.nitrate.tv.ui.theme.accentText() else MaterialTheme.colorScheme.onSurfaceVariant) },
                            )
                        }
                    }
                }
                list == null -> Text(stringResource(R.string.working), color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> {
                    Text(stringResource(R.string.make_track_no_source))
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                }
                else -> {
                    Text(stringResource(if (picture) R.string.make_track_forced else R.string.make_track_forced_text), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(if (picture) R.string.make_track_forced_detail else R.string.make_track_forced_text_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    list.forEachIndexed { i, choice ->
                        ListItem(
                            selected = source == choice.index,
                            onClick = { source = choice.index },
                            headlineContent = { Text(stringResource(R.string.make_track_source, choice.title.text())) },
                            trailingContent = if (source == choice.index) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                            modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                        )
                    }
                    // A picture track's forced marks were set for every audio; a text track's lines depend on it.
                    if (!picture) setup?.audioChoices().orEmpty().forEach { choice ->
                        ListItem(
                            selected = audio == choice.index,
                            onClick = { audio = choice.index },
                            headlineContent = { Text(stringResource(R.string.make_track_audio, choice.title.text())) },
                            trailingContent = if (audio == choice.index) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                        )
                    }
                    Text(stringResource(R.string.make_track_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(enabled = source != null, onClick = {
                            finding = true
                            scope.launch {
                                runCatching { container.previewTrack(item, TrackFixes.FORCED, source!!, audio.takeIf { !picture }) }
                                    .onSuccess { preview = it; kept = it.lines.indices.toSet(); showWords = false }
                                    .onFailure { result = it.said() ?: "" }
                                finding = false
                            }
                        }) { Text(stringResource(R.string.make_track_find)) }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
    TakeFocus(first, sources == null, result == null, preview == null)
}
