package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.make_track_more
import dev.nitrate.mobile.ui.res.make_track_line
import dev.nitrate.mobile.ui.res.make_track_reason
import dev.nitrate.mobile.ui.res.make_track_found
import dev.nitrate.mobile.ui.res.make_track_finding
import dev.nitrate.mobile.ui.res.make_track_find
import dev.nitrate.core.diagnostics.TrackPreview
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.make_track_done
import dev.nitrate.mobile.ui.res.make_track_foreign
import dev.nitrate.mobile.ui.res.make_track_foreign_detail
import dev.nitrate.mobile.ui.res.make_track_go
import dev.nitrate.mobile.ui.res.make_track_no_source
import dev.nitrate.mobile.ui.res.make_track_note
import dev.nitrate.mobile.ui.res.make_track_signs
import dev.nitrate.mobile.ui.res.make_track_signs_detail
import dev.nitrate.mobile.ui.res.make_track_source
import dev.nitrate.mobile.ui.res.make_track_title
import dev.nitrate.mobile.ui.res.make_track_working
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** Picture-based subtitle codecs: tracks are made from text subtitles only. */
private val PICTURE_SUBTITLES = setOf("pgssub", "hdmv_pgs_subtitle", "pgs", "dvdsub", "dvd_subtitle", "vobsub", "dvbsub", "dvb_subtitle")

/** At most this many of the found lines are listed; the rest are counted. */
internal const val PREVIEW_LINES_SHOWN = 12

/** A line's time as the player shows it ("5:12", "1:02:07"). */
internal fun previewTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = (s % 60).toString().padStart(2, '0')
    return if (h > 0) "$h:${m.toString().padStart(2, '0')}:$sec" else "$m:$sec"
}

/**
 * Details page → More → Make a subtitle track… (admins, Companion `trackfixes`): a signs and
 * songs track or a foreign-language lines track made from one of the title's full text subtitle
 * tracks, written beside the video as a forced track. First the lines are found and listed, with
 * why each was picked (Find lines; nothing written), then Make track writes those same lines. The
 * Companion says why when it can't.
 */
@Composable
fun MakeTrackDialog(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<TrackChoice>?>(null) }
    var source by remember { mutableStateOf<Int?>(null) }
    var kind by remember { mutableStateOf(TrackFixes.SIGNS) }
    var finding by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<TrackPreview?>(null) }
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(item.id) {
        val setup = runCatching { actions.container.trackSetup(item) }.getOrNull()
        // The full text subtitle tracks, named by language and kind.
        val full = setup?.labels?.kinds?.values.orEmpty()
            .filter { it.kind == SubtitleContent.FULL && it.stream.codec?.lowercase() !in PICTURE_SUBTITLES }
            .map { it.stream.index }.toSet()
        sources = setup?.subtitleChoices().orEmpty().filter { it.index in full }
        source = sources?.firstOrNull()?.index
    }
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
                        found.evidence.forEach { (why, n) -> Text(stringResource(Res.string.make_track_reason, why, n), style = MaterialTheme.typography.bodySmall) }
                        found.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        found.lines.take(PREVIEW_LINES_SHOWN).forEach { line ->
                            Text(stringResource(Res.string.make_track_line, previewTime(line.startMs), line.text), style = MaterialTheme.typography.bodyMedium)
                        }
                        val more = found.lines.size - PREVIEW_LINES_SHOWN
                        if (more > 0) Text(pluralStringResource(Res.plurals.make_track_more, more, more), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    list == null -> CircularProgressIndicator()
                    list.isEmpty() -> Text(stringResource(Res.string.make_track_no_source))
                    else -> {
                        listOf(
                            Triple(TrackFixes.SIGNS, Res.string.make_track_signs, Res.string.make_track_signs_detail),
                            Triple(TrackFixes.FOREIGN, Res.string.make_track_foreign, Res.string.make_track_foreign_detail),
                        ).forEach { (k, title, detail) ->
                            ListItem(
                                modifier = Modifier.selectable(selected = kind == k, role = Role.RadioButton) { kind = k },
                                leadingContent = { RadioButton(selected = kind == k, onClick = null) },
                                headlineContent = { Text(stringResource(title)) },
                                supportingContent = { Text(stringResource(detail)) },
                            )
                        }
                        list.forEach { choice ->
                            ListItem(
                                modifier = Modifier.selectable(selected = source == choice.index, role = Role.RadioButton) { source = choice.index },
                                leadingContent = { RadioButton(selected = source == choice.index, onClick = null) },
                                headlineContent = { Text(stringResource(Res.string.make_track_source, choice.title)) },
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
                found != null -> TextButton(enabled = !working, onClick = {
                    working = true
                    scope.launch {
                        result = runCatching { actions.container.makeTrack(item, kind, source!!, found.id) }
                            .fold({ getPluralString(Res.plurals.make_track_done, it.lines, it.lines) }, { it.message ?: "" })
                        working = false
                    }
                }) { Text(stringResource(Res.string.make_track_go)) }
                else -> TextButton(enabled = !finding && source != null, onClick = {
                    finding = true
                    scope.launch {
                        runCatching { actions.container.previewTrack(item, kind, source!!) }
                            .onSuccess { preview = it }
                            .onFailure { result = it.message ?: "" }
                        finding = false
                    }
                }) { Text(stringResource(Res.string.make_track_find)) }
            }
        },
        dismissButton = if (result == null && !sources.isNullOrEmpty()) ({ TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }) else null,
    )
}
