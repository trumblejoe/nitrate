package dev.nitrate.mobile.ui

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

/**
 * Details page → More → Make a subtitle track… (admins, Companion `trackfixes`): a signs and
 * songs track or a foreign-language lines track made from one of the title's full text subtitle
 * tracks, written beside the video as a forced track. The Companion says why when it can't.
 */
@Composable
fun MakeTrackDialog(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var sources by remember { mutableStateOf<List<TrackChoice>?>(null) }
    var source by remember { mutableStateOf<Int?>(null) }
    var kind by remember { mutableStateOf(TrackFixes.SIGNS) }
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
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val list = sources
                when {
                    result != null -> Text(result!!)
                    working -> { CircularProgressIndicator(); Text(stringResource(Res.string.make_track_working)) }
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
            if (result != null || sources.isNullOrEmpty()) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
            else TextButton(enabled = !working && source != null, onClick = {
                working = true
                scope.launch {
                    result = runCatching { actions.container.makeTrack(item, kind, source!!) }
                        .fold({ getPluralString(Res.plurals.make_track_done, it.lines, it.lines) }, { it.message ?: "" })
                    working = false
                }
            }) { Text(stringResource(Res.string.make_track_go)) }
        },
        dismissButton = if (result == null && !sources.isNullOrEmpty()) ({ TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } }) else null,
    )
}
