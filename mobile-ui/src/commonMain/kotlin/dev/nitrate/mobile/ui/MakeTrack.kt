package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.mobile.ui.res.make_track_found
import dev.nitrate.mobile.ui.res.make_track_finding
import dev.nitrate.mobile.ui.res.make_track_find
import dev.nitrate.core.diagnostics.TrackPreview
import dev.nitrate.core.diagnostics.PreviewGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import dev.nitrate.mobile.ui.res.make_track_forced_text
import dev.nitrate.mobile.ui.res.make_track_forced_text_detail
import dev.nitrate.mobile.ui.res.make_track_audio
import dev.nitrate.mobile.ui.res.make_track_group_sign
import dev.nitrate.mobile.ui.res.make_track_group_song
import dev.nitrate.mobile.ui.res.make_track_group_foreign
import dev.nitrate.mobile.ui.res.make_track_group_forced
import dev.nitrate.mobile.ui.res.make_track_group_count
import dev.nitrate.mobile.ui.res.make_track_show_words
import dev.nitrate.mobile.ui.res.make_track_show_words_note
import dev.nitrate.mobile.ui.res.make_track_line_heading
import dev.nitrate.mobile.ui.res.make_track_kept
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.nitrate.core.diagnostics.TrackFixes
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.SubtitleContent
import dev.nitrate.core.playback.TrackChoice
import dev.nitrate.mobile.ui.res.make_track_forced
import dev.nitrate.mobile.ui.res.make_track_forced_detail
import dev.nitrate.mobile.ui.res.make_tracks_title
import dev.nitrate.mobile.ui.res.make_tracks_progress
import dev.nitrate.mobile.ui.res.make_tracks_note
import dev.nitrate.mobile.ui.res.make_tracks_now
import dev.nitrate.mobile.ui.res.make_tracks_refused
import dev.nitrate.mobile.ui.res.make_tracks_no_episodes
import dev.nitrate.mobile.ui.res.make_tracks_no_language
import dev.nitrate.mobile.ui.res.make_tracks_language
import dev.nitrate.mobile.ui.res.make_tracks_count
import dev.nitrate.mobile.ui.res.make_tracks_start
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.make_track_done
import dev.nitrate.mobile.ui.res.make_track_go
import dev.nitrate.mobile.ui.res.make_track_no_source
import dev.nitrate.mobile.ui.res.make_track_note
import dev.nitrate.mobile.ui.res.make_track_source
import dev.nitrate.mobile.ui.res.make_track_title
import dev.nitrate.mobile.ui.res.make_track_working
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Picture-based subtitle codecs: only Blu-ray ones (PGS) give a track, from the subtitles they mark forced. */
private val PICTURE_SUBTITLES = setOf("pgssub", "hdmv_pgs_subtitle", "pgs", "dvdsub", "dvd_subtitle", "vobsub", "dvbsub", "dvb_subtitle")

/** A line's time as the player shows it ("5:12", "1:02:07"). */
internal fun previewTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

/** What a found line is, in words. */
@Composable
private fun groupWords(group: PreviewGroup?): String = stringResource(
    when (group) {
        PreviewGroup.SONG -> Res.string.make_track_group_song
        PreviewGroup.FOREIGN -> Res.string.make_track_group_foreign
        PreviewGroup.FORCED -> Res.string.make_track_group_forced
        PreviewGroup.SIGN, null -> Res.string.make_track_group_sign
    },
)

/**
 * Details page → More → Make a subtitle track… (admins, Companion `trackfixes`): a forced track
 * made from one of the title's full text subtitle tracks for the audio chosen (signs, songs not
 * sung in the audio's language, and lines spoken in another language), or from a Blu-ray picture
 * track's own forced subtitles, written beside the video. First the lines are found and listed by
 * group, with why each was picked and the words hidden until asked for (Find lines; nothing
 * written); a group or a single line can be left out, then Make track writes the rest. The
 * Companion says why when it can't.
 */
@Composable
fun MakeTrackDialog(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var setup by remember { mutableStateOf<dev.nitrate.core.playback.TrackSetup?>(null) }
    var sources by remember { mutableStateOf<List<TrackChoice>?>(null) }
    var source by remember { mutableStateOf<Int?>(null) }
    var audio by remember { mutableStateOf<Int?>(null) }
    var pictures by remember { mutableStateOf(emptySet<Int>()) }
    // The audio the track goes with, as the Companion would choose it, until the admin picks another.
    LaunchedEffect(source, setup) { setup?.let { audio = TrackFixes.audioFor(it.source, source) } }
    var finding by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<TrackPreview?>(null) }
    var kept by remember { mutableStateOf(emptySet<Int>()) }
    var showWords by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(item.id) {
        val s = runCatching { actions.container.trackSetup(item, usingFile = true) }.getOrNull()
        // The full text subtitle tracks, named by language and kind.
        val kinds = s?.labels?.kinds?.values.orEmpty().filter { !it.made }
        val full = kinds.filter { it.kind == SubtitleContent.FULL && it.stream.codec?.lowercase() !in PICTURE_SUBTITLES }.map { it.stream.index }.toSet()
        // Blu-ray picture tracks (PGS): their own forced subtitles can be taken out as a track.
        pictures = kinds.filter { it.kind.dialogue && TrackFixes.isPgs(it.stream.codec) }.map { it.stream.index }.toSet()
        sources = s?.subtitleChoices().orEmpty().filter { it.index in full || it.index in pictures }
        source = sources?.firstOrNull()?.index
        setup = s
    }
    val picture = source in pictures
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.make_track_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val list = sources
                val found = preview
                when {
                    result != null -> Text(result!!)
                    working -> { CircularProgressIndicator(); Text(stringResource(Res.string.make_track_working)) }
                    finding -> { CircularProgressIndicator(); Text(stringResource(Res.string.make_track_finding)) }
                    found != null -> {
                        Text(pluralStringResource(Res.plurals.make_track_found, found.lines.size, found.lines.size), style = MaterialTheme.typography.titleSmall)
                        found.note?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        // Each group in or out at once.
                        found.lines.withIndex().groupBy { it.value.kind }.forEach { (group, lines) ->
                            val places = lines.map { it.index }.toSet()
                            val all = places.all { it in kept }
                            ListItem(
                                modifier = Modifier.toggleable(value = all, role = Role.Checkbox) { kept = if (all) kept - places else kept + places },
                                leadingContent = { Checkbox(checked = all, onCheckedChange = null) },
                                headlineContent = { Text(groupWords(group)) },
                                supportingContent = { Text(stringResource(Res.string.make_track_group_count, places.count { it in kept }, places.size)) },
                            )
                        }
                        if (!picture) {
                            // The words can give the episode away: hidden until asked for.
                            ListItem(
                                modifier = Modifier.toggleable(value = showWords, role = Role.Switch) { showWords = it },
                                headlineContent = { Text(stringResource(Res.string.make_track_show_words)) },
                                supportingContent = { Text(stringResource(Res.string.make_track_show_words_note)) },
                                trailingContent = { Switch(checked = showWords, onCheckedChange = null) },
                            )
                            found.lines.forEachIndexed { i, line ->
                                val keep = i in kept
                                ListItem(
                                    modifier = Modifier.toggleable(value = keep, role = Role.Checkbox) { kept = if (keep) kept - i else kept + i },
                                    leadingContent = { Checkbox(checked = keep, onCheckedChange = null) },
                                    headlineContent = { Text(stringResource(Res.string.make_track_line_heading, previewTime(line.startMs), groupWords(line.kind))) },
                                    supportingContent = { Text(if (showWords) line.text else line.reason.text(), maxLines = 2) },
                                )
                            }
                        }
                        Text(pluralStringResource(Res.plurals.make_track_kept, kept.size, kept.size), style = MaterialTheme.typography.bodyMedium)
                    }
                    list == null -> CircularProgressIndicator()
                    list.isEmpty() -> Text(stringResource(Res.string.make_track_no_source))
                    else -> {
                        Text(stringResource(if (picture) Res.string.make_track_forced else Res.string.make_track_forced_text), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(if (picture) Res.string.make_track_forced_detail else Res.string.make_track_forced_text_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        list.forEach { choice ->
                            ListItem(
                                modifier = Modifier.selectable(selected = source == choice.index, role = Role.RadioButton) { source = choice.index },
                                leadingContent = { RadioButton(selected = source == choice.index, onClick = null) },
                                headlineContent = { Text(stringResource(Res.string.make_track_source, choice.title.text())) },
                            )
                        }
                        // A picture track's forced marks were set for every audio; a text track's lines depend on it.
                        if (!picture) setup?.audioChoices().orEmpty().forEach { choice ->
                            ListItem(
                                modifier = Modifier.selectable(selected = audio == choice.index, role = Role.RadioButton) { audio = choice.index },
                                leadingContent = { RadioButton(selected = audio == choice.index, onClick = null) },
                                headlineContent = { Text(stringResource(Res.string.make_track_audio, choice.title.text())) },
                            )
                        }
                        Text(stringResource(Res.string.make_track_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        },
        confirmButton = {
            val found = preview
            when {
                result != null || sources.isNullOrEmpty() -> TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
                found != null -> TextButton(enabled = !working && kept.isNotEmpty(), onClick = {
                    working = true
                    scope.launch {
                        result = runCatching {
                            actions.container.makeTrack(item, TrackFixes.FORCED, source!!, found.id, audio.takeIf { !picture }, TrackFixes.leftOut(found, kept))
                        }.fold({ getPluralString(Res.plurals.make_track_done, it.lines, it.lines) }, { it.said() ?: "" })
                        working = false
                    }
                }) { Text(stringResource(Res.string.make_track_go)) }
                else -> TextButton(enabled = !finding && source != null, onClick = {
                    finding = true
                    scope.launch {
                        runCatching { actions.container.previewTrack(item, TrackFixes.FORCED, source!!, audio.takeIf { !picture }) }
                            .onSuccess { preview = it; kept = it.lines.indices.toSet(); showWords = false }
                            .onFailure { result = it.said() ?: "" }
                        finding = false
                    }
                }) { Text(stringResource(Res.string.make_track_find)) }
            }
        },
        dismissButton = if (result == null && !sources.isNullOrEmpty()) ({ TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }) else null,
    )
}

/**
 * Show or season details → More → Make subtitle tracks for this season… (admins, Companion
 * `trackbatch`): signs and songs or foreign-language lines for every episode, from its full text
 * subtitles in one language, made one at a time on the server (it goes on if this is closed); how
 * far it has got, and each episode refused with why.
 */
@Composable
fun MakeTracksDialog(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    var episodes by remember { mutableStateOf<List<MediaItem>?>(null) }
    var languages by remember { mutableStateOf<List<String>>(emptyList()) }
    var language by remember { mutableStateOf<String?>(null) }
    var batch by remember { mutableStateOf<dev.nitrate.core.diagnostics.TrackBatch?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(item.id) {
        val list = runCatching { container.episodesOf(item) }.getOrDefault(emptyList())
        languages = container.batchLanguages(list)
        language = languages.firstOrNull()
        episodes = list
        batch = container.trackBatch()?.takeIf { it.running }
    }
    LaunchedEffect(batch?.running) {
        while (batch?.running == true) {
            kotlinx.coroutines.delay(3_000)
            container.trackBatch()?.let { batch = it }
        }
    }
    val numbers = remember(episodes) { episodes.orEmpty().associate { it.id to dev.nitrate.core.diagnostics.HealthLabels.of(it) } }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.make_tracks_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val list = episodes
                val b = batch
                when {
                    b != null -> {
                        Text(stringResource(Res.string.make_tracks_progress, b.done, b.total, b.made))
                        if (b.running) Text(stringResource(Res.string.make_tracks_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        b.current?.let { id -> numbers[id]?.let { Text(stringResource(Res.string.make_tracks_now, it.text()), style = MaterialTheme.typography.bodySmall) } }
                        b.refused.forEach { r -> Text(stringResource(Res.string.make_tracks_refused, numbers[r.itemId]?.text() ?: r.itemId, r.message), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                    }
                    list == null -> CircularProgressIndicator()
                    list.isEmpty() || languages.isEmpty() -> Text(stringResource(if (list.isEmpty()) Res.string.make_tracks_no_episodes else Res.string.make_tracks_no_language))
                    else -> {
                        // Each episode's forced track goes with its audio in the subtitles' language.
                        Text(stringResource(Res.string.make_track_forced_text), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(Res.string.make_track_forced_text_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        languages.forEach { l ->
                            ListItem(
                                modifier = Modifier.selectable(selected = language == l, role = Role.RadioButton) { language = l },
                                leadingContent = { RadioButton(selected = language == l, onClick = null) },
                                headlineContent = { Text(stringResource(Res.string.make_tracks_language, dev.nitrate.core.playback.languageName(l).text())) },
                            )
                        }
                        Text(pluralStringResource(Res.plurals.make_tracks_count, list.size, list.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        },
        confirmButton = {
            val list = episodes
            if (batch == null && !list.isNullOrEmpty() && languages.isNotEmpty()) TextButton(onClick = {
                scope.launch {
                    runCatching { container.startTrackBatch(list, TrackFixes.FORCED, language) }
                        .onSuccess { batch = it }
                        .onFailure { error = it.said() }
                }
            }) { Text(stringResource(Res.string.make_tracks_start)) }
            else TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
        },
        dismissButton = if (batch == null && !episodes.isNullOrEmpty() && languages.isNotEmpty()) ({ TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }) else null,
    )
}
