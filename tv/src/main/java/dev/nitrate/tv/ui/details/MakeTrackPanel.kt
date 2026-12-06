package dev.nitrate.tv.ui.details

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
    var working by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(item.id) {
        val setup = runCatching { container.trackSetup(item) }.getOrNull()
        val full = setup?.labels?.kinds?.values.orEmpty()
            .filter { it.kind == SubtitleContent.FULL && it.stream.codec?.lowercase() !in PICTURE_SUBTITLES }
            .map { it.stream.index }.toSet()
        sources = setup?.subtitleChoices().orEmpty().filter { it.index in full }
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
                list == null -> Text(stringResource(R.string.working), color = MaterialTheme.colorScheme.onSurfaceVariant)
                list.isEmpty() -> {
                    Text(stringResource(R.string.make_track_no_source))
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                }
                else -> {
                    listOf(
                        Triple(TrackFixes.SIGNS, R.string.make_track_signs, R.string.make_track_signs_detail),
                        Triple(TrackFixes.FOREIGN, R.string.make_track_foreign, R.string.make_track_foreign_detail),
                    ).forEach { (k, title, detail) ->
                        ListItem(
                            selected = kind == k,
                            onClick = { kind = k },
                            headlineContent = { Text(stringResource(title)) },
                            supportingContent = { Text(stringResource(detail)) },
                            trailingContent = if (kind == k) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                            modifier = if (k == TrackFixes.SIGNS) Modifier.focusRequester(first) else Modifier,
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
                            working = true
                            scope.launch {
                                result = runCatching { container.makeTrack(item, kind, source!!) }
                                    .fold({ context.resources.getQuantityString(R.plurals.make_track_done, it.lines, it.lines) }, { it.message ?: "" })
                                working = false
                            }
                        }) { Text(stringResource(R.string.make_track_go)) }
                        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    }
                }
            }
        }
    }
    LaunchedEffect(sources == null, result == null) { runCatching { first.requestFocus() } }
}
