package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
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
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.ThemedSwitch
import kotlinx.coroutines.CancellationException

private val TRACK_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * Settings → Tools → Unwanted tracks (admins, Companion feature `unwantedtracks`): which audio and
 * subtitle languages to keep, and a dry run over part or all of one library showing what would be removed and which
 * files would wait or be left alone. No file is changed.
 */
@Composable
fun UnwantedTracksScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(TrackDryRun.FEATURE) == true
    val model = remember { UnwantedTracksModel(container.server, scope) }
    val state by model.now.collectAsState()
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { container.server.views() }.getOrDefault(emptyList()).filter { it.collection in TRACK_LIBRARIES }
    }
    var chosen by remember { mutableStateOf<String?>(null) }
    val library = chosen ?: libraries.firstOrNull()?.id
    var reach by remember { mutableStateOf(DryRunReach.FEW) }
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    var opened by remember { mutableStateOf<FilePlan?>(null) }
    val first = remember { FocusRequester() }
    LaunchedEffect(available) { if (available) model.open() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val rules = state.rules?.takeIf { available }
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.unwanted_title), style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(if (available) R.string.unwanted_intro else R.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // Focus has somewhere to be while there is nothing to choose.
                    modifier = Modifier.widthIn(max = 820.dp).then(if (rules == null) Modifier.focusRequester(first).focusable() else Modifier),
                )
                state.error?.let { Text(it.saidText() ?: stringResource(R.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
                if (available && rules == null && state.error == null) Text(stringResource(R.string.working))
            }
        }
        if (rules == null) return@LazyColumn
        item(key = "audio") { LanguagesLine(stringResource(R.string.unwanted_audio), rules.audio, Modifier.focusRequester(first)) { choosing = true } }
        item(key = "original") { ToggleRow(stringResource(R.string.unwanted_original), rules.keepOriginal, stringResource(R.string.unwanted_original_detail)) { model.change(rules.copy(keepOriginal = it)) } }
        item(key = "subtitles") { LanguagesLine(stringResource(R.string.unwanted_subtitles), rules.subtitles) { choosing = false } }
        item(key = "sdh") { ToggleRow(stringResource(R.string.unwanted_sdh), rules.keepSdh, stringResource(R.string.unwanted_sdh_detail)) { model.change(rules.copy(keepSdh = it)) } }
        item(key = "commentary") { ToggleRow(stringResource(R.string.unwanted_commentary), rules.keepCommentary, null) { model.change(rules.copy(keepCommentary = it)) } }
        item(key = "run") {
            Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.unwanted_dry_run), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(if (rules.empty) R.string.unwanted_choose_first else R.string.unwanted_dry_run_detail), color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 20.dp), modifier = Modifier.offset(x = (-8).dp)) {
                    items(libraries, key = { it.id }) { l -> FilterChip(library == l.id, { chosen = l.id }) { Text(l.name) } }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 20.dp), modifier = Modifier.offset(x = (-8).dp)) {
                    items(DryRunReach.entries) { r -> FilterChip(reach == r, { reach = r }) { Text(r.label.text()) } }
                }
                val run = state.run
                // One button for both, so focus stays on it as the run starts and ends.
                Button(onClick = { if (state.running) model.stop() else if (!rules.empty && !state.busy) library?.let { model.start(it, reach) } }) {
                    Text(stringResource(if (state.running) R.string.unwanted_stop else R.string.unwanted_dry_run))
                }
                if (run != null && state.running) Text(stringResource(R.string.unwanted_progress, run.done, run.total))
            }
        }
        val run = state.run?.takeIf { !it.running } ?: return@LazyColumn
        item(key = "totals") {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(run.counts.summary.text(), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.unwanted_looked_at, run.counts.files, run.counts.nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.stopped) Text(stringResource(R.string.unwanted_stopped, run.done, run.total), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.rulesChanged) Text(stringResource(R.string.unwanted_rules_changed), color = MaterialTheme.colorScheme.primary)
                if (run.counts.listed.isEmpty()) Text(stringResource(R.string.unwanted_no_files))
                else LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 20.dp), modifier = Modifier.offset(x = (-8).dp)) {
                    items(run.counts.listed) { s -> FilterChip(state.showing == s, { model.show(s) }) { Text(stringResource(R.string.unwanted_state_count, s.label.text(), run.counts.of(s))) } }
                }
            }
        }
        itemsIndexed(run.files) { _, f ->
            ListItem(selected = false, onClick = { opened = f }, headlineContent = { Text(f.title.text()) }, supportingContent = { Text(f.detail.text()) })
        }
        if (state.more) item(key = "more") { OutlinedButton(onClick = model::more) { Text(stringResource(R.string.unwanted_show_more)) } }
    }
    LaunchedEffect(available, state.rules == null) {
        // The list places its first line a frame or more later: asked again until it takes.
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }

    val rules = state.rules
    choosing?.let { audio ->
        if (rules != null) LanguagesDialog(
            stringResource(if (audio) R.string.unwanted_audio else R.string.unwanted_subtitles), if (audio) rules.audio else rules.subtitles,
            onToggle = { model.change(if (audio) rules.toggleAudio(it) else rules.toggleSubtitles(it)) }, onDismiss = { choosing = null },
        )
    }
    opened?.let { f ->
        val close = remember { FocusRequester() }
        TvDialog({ opened = null }, width = 600) {
            TakeFocus(close)
            Text(f.title.text(), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { opened = null }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.close)) }
                OutlinedButton(onClick = { opened = null; onOpen(f.itemId) }) { Text(stringResource(R.string.unwanted_open_title)) }
            }
            FileTracks(f)
        }
    }
}

@Composable
private fun LanguagesLine(label: String, chosen: List<String>, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(selected = false, onClick = onClick, modifier = modifier, headlineContent = { Text(label) }, supportingContent = { Text(TrackRules.said(chosen).text()) })
}

@Composable
private fun LanguagesDialog(title: String, chosen: List<String>, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    // The list stays as it opened: a language unticked doesn't vanish from under focus.
    val offered = remember { TrackRules.offered(chosen) }
    val first = remember { FocusRequester() }
    TvDialog(onDismiss) {
        TakeFocus(first)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        offered.forEachIndexed { i, l ->
            ListItem(
                selected = false, onClick = { onToggle(l) }, headlineContent = { Text(languageName(l).text()) },
                trailingContent = { ThemedSwitch(checked = l in chosen, onCheckedChange = null) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
}

/** One file: what would happen to it, then each track with whether it stays and why (each a stop, so a long list scrolls). */
@Composable
private fun FileTracks(f: FilePlan) {
    Text(f.detail.text())
    f.tracks.forEach { t ->
        ListItem(
            selected = false, onClick = {}, headlineContent = { Text(t.track.label.text()) },
            supportingContent = { Text(t.said.text(), color = if (t.remove) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant) },
        )
    }
}

/** One file's tracks, or several files (a season, versions) each opening its tracks under it. */
@Composable
private fun FileList(files: List<FilePlan>) {
    var open by remember { mutableStateOf<Int?>(null) }
    if (files.size == 1) FileTracks(files.single())
    else files.forEachIndexed { i, f ->
        ListItem(selected = false, onClick = { open = if (open == i) null else i }, headlineContent = { Text(f.title.text()) }, supportingContent = { Text(f.detail.text()) })
        if (open == i) FileTracks(f)
    }
}

/** A film's, an episode's or a season's More → Preview unwanted tracks: what the saved rules would remove from it. No file is changed. */
@Composable
internal fun UnwantedTracksPreview(container: AppContainer, item: MediaItem, onDismiss: () -> Unit) {
    var files by remember { mutableStateOf<List<FilePlan>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val failed = stringResource(R.string.unwanted_failed)
    val close = remember { FocusRequester() }
    LaunchedEffect(item.id) {
        runCatching { container.server.previewUnwantedTracks(item.id) }
            .onSuccess { files = it }
            .onFailure { if (it is CancellationException) throw it; error = it.said() ?: failed }
    }
    TvDialog(onDismiss, width = 600) {
        TakeFocus(close)
        Text(stringResource(R.string.unwanted_preview_title), style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.close)) }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (files == null && error == null) Text(stringResource(R.string.working))
        FileList(files.orEmpty())
    }
}
