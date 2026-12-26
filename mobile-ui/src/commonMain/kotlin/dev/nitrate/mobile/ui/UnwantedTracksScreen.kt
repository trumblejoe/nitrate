package dev.nitrate.mobile.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.admin.UnwantedTracksModel
import dev.nitrate.android.words.said
import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.text
import dev.nitrate.core.admin.DryRunReach
import dev.nitrate.core.admin.FilePlan
import dev.nitrate.core.admin.TrackDryRun
import dev.nitrate.core.admin.TrackRules
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.languageName
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.unwanted_audio
import dev.nitrate.mobile.ui.res.unwanted_choose_first
import dev.nitrate.mobile.ui.res.unwanted_commentary
import dev.nitrate.mobile.ui.res.unwanted_dry_run
import dev.nitrate.mobile.ui.res.unwanted_dry_run_detail
import dev.nitrate.mobile.ui.res.unwanted_failed
import dev.nitrate.mobile.ui.res.unwanted_intro
import dev.nitrate.mobile.ui.res.unwanted_looked_at
import dev.nitrate.mobile.ui.res.unwanted_no_files
import dev.nitrate.mobile.ui.res.unwanted_open_title
import dev.nitrate.mobile.ui.res.unwanted_original
import dev.nitrate.mobile.ui.res.unwanted_original_detail
import dev.nitrate.mobile.ui.res.unwanted_preview_title
import dev.nitrate.mobile.ui.res.unwanted_progress
import dev.nitrate.mobile.ui.res.unwanted_rules_changed
import dev.nitrate.mobile.ui.res.unwanted_sdh
import dev.nitrate.mobile.ui.res.unwanted_sdh_detail
import dev.nitrate.mobile.ui.res.unwanted_show_more
import dev.nitrate.mobile.ui.res.unwanted_state_count
import dev.nitrate.mobile.ui.res.unwanted_stop
import dev.nitrate.mobile.ui.res.unwanted_stopped
import dev.nitrate.mobile.ui.res.unwanted_subtitles
import dev.nitrate.mobile.ui.res.unwanted_title
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.stringResource

private val TRACK_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * Settings → Tools → Unwanted tracks (admins, Companion feature `unwantedtracks`): which audio and
 * subtitle languages to keep, and a dry run over part or all of one library showing what would be removed and which
 * files would wait or be left alone. No file is changed.
 */
@Composable
fun UnwantedTracksScreen(actions: AppActions) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(TrackDryRun.FEATURE) == true
    val model = remember { UnwantedTracksModel(actions.server, scope) }
    val state by model.now.collectAsState()
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { actions.server.views() }.getOrDefault(emptyList()).filter { it.collection in TRACK_LIBRARIES }
    }
    var chosen by remember { mutableStateOf<String?>(null) }
    val library = chosen ?: libraries.firstOrNull()?.id
    var reach by remember { mutableStateOf(DryRunReach.FEW) }
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    var opened by remember { mutableStateOf<FilePlan?>(null) }
    LaunchedEffect(available) { if (available) model.open() }

    LazyColumn(Modifier.fillMaxSize()) {
        item("head") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.unwanted_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(if (available) Res.string.unwanted_intro else Res.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.error?.let { Text(it.saidText() ?: stringResource(Res.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
                if (available && state.rules == null && state.error == null) CircularProgressIndicator()
            }
        }
        val rules = state.rules?.takeIf { available } ?: return@LazyColumn
        item("rules") {
            Column {
                LanguagesLine(stringResource(Res.string.unwanted_audio), rules.audio) { choosing = true }
                Toggle(stringResource(Res.string.unwanted_original), stringResource(Res.string.unwanted_original_detail), rules.keepOriginal) { model.change(rules.copy(keepOriginal = it)) }
                LanguagesLine(stringResource(Res.string.unwanted_subtitles), rules.subtitles) { choosing = false }
                Toggle(stringResource(Res.string.unwanted_sdh), stringResource(Res.string.unwanted_sdh_detail), rules.keepSdh) { model.change(rules.copy(keepSdh = it)) }
                Toggle(stringResource(Res.string.unwanted_commentary), null, rules.keepCommentary) { model.change(rules.copy(keepCommentary = it)) }
            }
        }
        item("run") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.unwanted_dry_run), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(stringResource(if (rules.empty) Res.string.unwanted_choose_first else Res.string.unwanted_dry_run_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val run = state.run
                if (run != null && state.running) {
                    LinearProgressIndicator(progress = { if (run.total > 0) run.done / run.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(Res.string.unwanted_progress, run.done, run.total), style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = model::stop) { Text(stringResource(Res.string.unwanted_stop)) }
                } else {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        libraries.forEach { l -> FilterChip(library == l.id, { chosen = l.id }, label = { Text(l.name) }) }
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DryRunReach.entries.forEach { r -> FilterChip(reach == r, { reach = r }, label = { Text(r.label.text()) }) }
                    }
                    Button(onClick = { library?.let { model.start(it, reach) } }, enabled = library != null && !rules.empty && !state.busy) { Text(stringResource(Res.string.unwanted_dry_run)) }
                }
            }
        }
        val run = state.run?.takeIf { !it.running } ?: return@LazyColumn
        item("totals") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(run.counts.summary.text(), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.unwanted_looked_at, run.counts.files, run.counts.nothing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.stopped) Text(stringResource(Res.string.unwanted_stopped, run.done, run.total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.rulesChanged) Text(stringResource(Res.string.unwanted_rules_changed), style = MaterialTheme.typography.bodySmall, color = accentColor())
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    run.counts.listed.forEach { s ->
                        FilterChip(state.showing == s, { model.show(s) }, label = { Text(stringResource(Res.string.unwanted_state_count, s.label.text(), run.counts.of(s))) })
                    }
                }
                if (run.counts.listed.isEmpty()) Text(stringResource(Res.string.unwanted_no_files))
            }
        }
        itemsIndexed(run.files) { _, f ->
            Column(Modifier.fillMaxWidth().pressable({ opened = f }).padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                Text(f.title.text(), style = MaterialTheme.typography.titleSmall)
                Text(f.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (state.more) item("more") {
            OutlinedButton(onClick = model::more, enabled = !state.busy, modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp)) { Text(stringResource(Res.string.unwanted_show_more)) }
        }
    }

    val rules = state.rules
    choosing?.let { audio ->
        if (rules != null) LanguagesDialog(
            stringResource(if (audio) Res.string.unwanted_audio else Res.string.unwanted_subtitles), if (audio) rules.audio else rules.subtitles,
            onToggle = { model.change(if (audio) rules.toggleAudio(it) else rules.toggleSubtitles(it)) }, onDismiss = { choosing = null },
        )
    }
    opened?.let { f ->
        NitrateDialog(
            onDismissRequest = { opened = null },
            title = { Text(f.title.text()) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { FileTracks(f) } },
            confirmButton = { TextButton(onClick = { opened = null }) { Text(stringResource(Res.string.close)) } },
            dismissButton = { TextButton(onClick = { opened = null; actions.nav.navigate(DetailsRoute(f.itemId)) }) { Text(stringResource(Res.string.unwanted_open_title)) } },
        )
    }
}

@Composable
private fun LanguagesLine(label: String, chosen: List<String>, onClick: () -> Unit) {
    ListItem(modifier = Modifier.pressable(onClick), headlineContent = { Text(label) }, supportingContent = { Text(TrackRules.said(chosen).text()) })
}

@Composable
private fun LanguagesDialog(title: String, chosen: List<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    // The list stays as it opened: a language unticked doesn't vanish from under the finger.
    val offered = remember { TrackRules.offered(chosen) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                offered.forEach { l ->
                    Row(Modifier.fillMaxWidth().toggleable(l in chosen, role = Role.Checkbox) { onToggle(l) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Checkbox(l in chosen, onCheckedChange = null)
                        Text(languageName(l).text())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

/** One file: what would happen to it, then each track with whether it stays and why. */
@Composable
private fun FileTracks(f: FilePlan) {
    Text(f.detail.text(), Modifier.padding(bottom = 8.dp))
    f.tracks.forEach { t ->
        Column(Modifier.padding(vertical = 6.dp)) {
            Text(t.track.label.text(), style = MaterialTheme.typography.titleSmall)
            Text(t.said.text(), style = MaterialTheme.typography.bodySmall, color = if (t.remove) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One file's tracks, or several files (a season, versions) each opening its tracks. */
@Composable
private fun FileList(files: List<FilePlan>) {
    var open by remember { mutableStateOf<Int?>(null) }
    if (files.size == 1) FileTracks(files.single())
    else files.forEachIndexed { i, f ->
        Column(Modifier.fillMaxWidth().pressable({ open = if (open == i) null else i }).padding(vertical = 6.dp)) {
            Text(f.title.text(), style = MaterialTheme.typography.titleSmall)
            if (open == i) FileTracks(f) else Text(f.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A film's, an episode's or a season's More → Preview unwanted tracks: what the saved rules would remove from it. No file is changed. */
@Composable
fun UnwantedTracksPreview(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    var files by remember { mutableStateOf<List<FilePlan>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(Res.string.unwanted_failed)
    LaunchedEffect(item.id) {
        runCatching { actions.server.previewUnwantedTracks(item.id) }
            .onSuccess { files = it }
            .onFailure { if (it is CancellationException) throw it; error = it.said() ?: failed }
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.unwanted_preview_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (files == null && error == null) CircularProgressIndicator()
                FileList(files.orEmpty())
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        dismissButton = { TextButton(onClick = { onDismiss(); actions.nav.navigate(UnwantedTracksRoute) }) { Text(stringResource(Res.string.unwanted_title)) } },
    )
}
