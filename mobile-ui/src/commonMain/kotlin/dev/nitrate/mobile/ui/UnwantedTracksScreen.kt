package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.admin.UnwantedTracksModel
import dev.nitrate.android.nowMs
import dev.nitrate.android.words.said
import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import dev.nitrate.core.admin.DryRunReach
import dev.nitrate.core.admin.FilePlan
import dev.nitrate.core.admin.PlanState
import dev.nitrate.core.admin.TrackDryRun
import dev.nitrate.core.admin.TrackRules
import dev.nitrate.core.admin.TrackSpace
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.Words
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.unwanted_audio
import dev.nitrate.mobile.ui.res.unwanted_cancel
import dev.nitrate.mobile.ui.res.unwanted_changed
import dev.nitrate.mobile.ui.res.unwanted_commentary
import dev.nitrate.mobile.ui.res.unwanted_confirm_files
import dev.nitrate.mobile.ui.res.unwanted_confirm_title
import dev.nitrate.mobile.ui.res.unwanted_copied
import dev.nitrate.mobile.ui.res.unwanted_copy
import dev.nitrate.mobile.ui.res.unwanted_day
import dev.nitrate.mobile.ui.res.unwanted_delete
import dev.nitrate.mobile.ui.res.unwanted_delete_ask
import dev.nitrate.mobile.ui.res.unwanted_delete_detail
import dev.nitrate.mobile.ui.res.unwanted_delete_kept
import dev.nitrate.mobile.ui.res.unwanted_dry_run
import dev.nitrate.mobile.ui.res.unwanted_free
import dev.nitrate.mobile.ui.res.unwanted_failed
import dev.nitrate.mobile.ui.res.unwanted_find
import dev.nitrate.mobile.ui.res.unwanted_keep
import dev.nitrate.mobile.ui.res.unwanted_kept
import dev.nitrate.mobile.ui.res.unwanted_kept_days
import dev.nitrate.mobile.ui.res.unwanted_left
import dev.nitrate.mobile.ui.res.unwanted_looked_at
import dev.nitrate.mobile.ui.res.unwanted_no_files
import dev.nitrate.mobile.ui.res.unwanted_not_kept
import dev.nitrate.mobile.ui.res.unwanted_open_title
import dev.nitrate.mobile.ui.res.unwanted_preview_title
import dev.nitrate.mobile.ui.res.unwanted_progress
import dev.nitrate.mobile.ui.res.unwanted_removal
import dev.nitrate.mobile.ui.res.unwanted_remove
import dev.nitrate.mobile.ui.res.unwanted_remove_files
import dev.nitrate.mobile.ui.res.unwanted_remove_one
import dev.nitrate.mobile.ui.res.unwanted_removing
import dev.nitrate.mobile.ui.res.unwanted_rules_changed
import dev.nitrate.mobile.ui.res.unwanted_sdh
import dev.nitrate.mobile.ui.res.unwanted_show_more
import dev.nitrate.mobile.ui.res.unwanted_state_count
import dev.nitrate.mobile.ui.res.unwanted_stop
import dev.nitrate.mobile.ui.res.unwanted_stopped
import dev.nitrate.mobile.ui.res.unwanted_subtitles
import dev.nitrate.mobile.ui.res.unwanted_title
import dev.nitrate.mobile.ui.res.unwanted_undo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val TRACK_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * Settings → Tools → Unwanted tracks (admins, Companion feature `unwantedtracks`): one group for the
 * tracks to keep (the rules themselves), another for the dry run with only what it goes through (one
 * title, or part or all of a library) and what it found. What a dry run listed can then be removed, after
 * asking; the files changed are listed with Undo while the removed tracks are kept.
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
    var words by remember { mutableStateOf("") }
    // One title found and chosen instead of a library.
    var picked by remember { mutableStateOf<MediaItem?>(null) }
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    var opened by remember { mutableStateOf<FilePlan?>(null) }
    // What is asked about before anything is removed: one file, or (null) all that would change.
    var asking by remember { mutableStateOf(false) }
    var only by remember { mutableStateOf<FilePlan?>(null) }
    var history by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(available) { if (available) model.open() }

    LazyColumn(Modifier.fillMaxSize()) {
        item("head") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.unwanted_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (!available) Text(stringResource(Res.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant)
                state.error?.let { Text(it.saidText() ?: stringResource(Res.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
                if (available && state.rules == null && state.error == null) CircularProgressIndicator()
            }
        }
        val rules = state.rules?.takeIf { available } ?: return@LazyColumn
        item("rules") {
            Panel(stringResource(Res.string.unwanted_keep)) {
                LanguagesLine(stringResource(Res.string.unwanted_audio), rules.said(audio = true).text()) { choosing = true }
                LanguagesLine(stringResource(Res.string.unwanted_subtitles), rules.said(audio = false).text()) { choosing = false }
                KeepLine(stringResource(Res.string.unwanted_sdh), rules.keepSdh) { model.change(rules.copy(keepSdh = it)) }
                KeepLine(stringResource(Res.string.unwanted_commentary), rules.keepCommentary) { model.change(rules.copy(keepCommentary = it)) }
            }
        }
        item("run") {
            Panel(stringResource(Res.string.unwanted_dry_run)) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val run = state.run
                    if (run != null && state.running) {
                        LinearProgressIndicator(progress = { if (run.total > 0) run.done / run.total.toFloat() else 0f }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(Res.string.unwanted_progress, run.done, run.total), style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = model::stop) { Text(stringResource(Res.string.unwanted_stop)) }
                    } else {
                        OutlinedTextField(
                            words, { words = it; model.find(it) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(Res.string.unwanted_find)) }, leadingIcon = { Icon(Icons.Filled.Search, null) },
                        )
                        state.found.forEach { t ->
                            Text(t.named(), Modifier.fillMaxWidth().pressable({ picked = t; words = ""; model.find("") }).padding(vertical = 10.dp))
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            picked?.let { t -> FilterChip(true, {}, label = { Text(t.named()) }) }
                            libraries.forEach { l -> FilterChip(picked == null && library == l.id, { chosen = l.id; picked = null }, label = { Text(l.name) }) }
                        }
                        if (picked == null) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            DryRunReach.entries.forEach { r -> FilterChip(reach == r, { reach = r }, label = { Text(r.label.text()) }) }
                        }
                        Button(onClick = { picked?.let(model::start) ?: library?.let { model.start(it, reach) } }, enabled = (picked != null || library != null) && !state.busy) { Text(stringResource(Res.string.unwanted_dry_run)) }
                    }
                }
            }
        }
        state.removals?.let { r ->
            item("removed") {
                Panel(stringResource(Res.string.unwanted_removal)) {
                    val line = if (state.removing) stringResource(Res.string.unwanted_removing, r.run?.done ?: 0, r.run?.total ?: 0)
                        else stringResource(Res.string.unwanted_state_count, stringResource(Res.string.unwanted_changed), r.changed.size)
                    if (r.run != null || r.changed.isNotEmpty()) Column(Modifier.fillMaxWidth().pressable({ history = true }).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(line)
                        if (state.removing) LinearProgressIndicator(progress = { r.run?.part ?: 0f }, modifier = Modifier.fillMaxWidth())
                    }
                    Sizes(stringResource(Res.string.unwanted_day), TrackSpace.DAY, r.space.dayBytes, TrackSpace::dayLabel) { model.change(r.space.copy(dayBytes = it)) }
                    Sizes(stringResource(Res.string.unwanted_free), TrackSpace.FREE, r.space.leaveFree, TrackSpace::freeLabel) { model.change(r.space.copy(leaveFree = it)) }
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
                if (state.removable) Button(onClick = { only = null; asking = true }, enabled = !state.busy) { Text(pluralStringResource(Res.plurals.unwanted_remove_files, run.counts.change, run.counts.change)) }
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
            stringResource(if (audio) Res.string.unwanted_audio else Res.string.unwanted_subtitles), rules, audio,
            onToggle = { model.change(rules.toggle(audio, it)) }, onDismiss = { choosing = null },
        )
    }
    opened?.let { f ->
        NitrateDialog(
            onDismissRequest = { opened = null },
            title = { CopiedTitle(f.title.text(), listOf(f)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { FileTracks(f) } },
            confirmButton = {
                if (state.removable && f.planState == PlanState.CHANGE) TextButton(onClick = { opened = null; only = f; asking = true }) { Text(stringResource(Res.string.unwanted_remove_one)) }
                TextButton(onClick = { opened = null }) { Text(stringResource(Res.string.close)) }
            },
            dismissButton = { TextButton(onClick = { opened = null; actions.nav.navigate(DetailsRoute(f.itemId)) }) { Text(stringResource(Res.string.unwanted_open_title)) } },
        )
    }
    if (asking && rules != null) NitrateDialog(
        onDismissRequest = { asking = false },
        title = { Text(only?.let { stringResource(Res.string.unwanted_confirm_title, it.title.text()) } ?: (state.run?.counts?.change ?: 0).let { pluralStringResource(Res.plurals.unwanted_confirm_files, it, it) }) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                @Composable fun kept(on: Boolean) = stringResource(if (on) Res.string.unwanted_kept else Res.string.unwanted_not_kept)
                Text(stringResource(Res.string.unwanted_keep), style = MaterialTheme.typography.titleMedium)
                Fact(stringResource(Res.string.unwanted_audio), rules.said(audio = true).text())
                Fact(stringResource(Res.string.unwanted_subtitles), rules.said(audio = false).text())
                Fact(stringResource(Res.string.unwanted_sdh), kept(rules.keepSdh))
                Fact(stringResource(Res.string.unwanted_commentary), kept(rules.keepCommentary))
                Text(stringResource(Res.string.unwanted_kept_days))
            }
        },
        confirmButton = { TextButton(onClick = { asking = false; model.remove(only); history = true }) { Text(stringResource(Res.string.unwanted_remove), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(Res.string.unwanted_cancel)) } },
    )
    if (deleting) NitrateDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(Res.string.unwanted_delete_ask)) },
        text = { Text(stringResource(Res.string.unwanted_delete_detail, state.removals?.kept?.text().orEmpty())) },
        confirmButton = { TextButton(onClick = { deleting = false; model.deleteKept(); history = true }) { Text(stringResource(Res.string.unwanted_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(Res.string.unwanted_cancel)) } },
    )
    if (history) NitrateDialog(
        onDismissRequest = { history = false },
        title = { Text(stringResource(Res.string.unwanted_removal)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { Removals(state, model::undo) { history = false; deleting = true } } },
        confirmButton = { TextButton(onClick = { history = false }) { Text(stringResource(Res.string.close)) } },
        dismissButton = if (state.removing) ({ TextButton(onClick = model::stopRemoving) { Text(stringResource(Res.string.unwanted_stop)) } }) else null,
    )
}

/** Sizes to choose one from, under what they are for. */
@Composable
private fun Sizes(label: String, sizes: List<Long>, chosen: Long, said: (Long) -> Words, onChoose: (Long) -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            sizes.forEach { s -> FilterChip(s == chosen, { onChoose(s) }, label = { Text(said(s).text()) }) }
        }
    }
}

@Composable
private fun Fact(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

/** Removing as it goes, then the files left as they were with why, and those changed with Undo. */
@Composable
private fun Removals(state: UnwantedTracksModel.State, onUndo: (String) -> Unit, onDelete: () -> Unit) {
    val run = state.removals?.run
    state.error?.let { Text(it.saidText() ?: stringResource(Res.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
    if (run?.running == true) {
        LinearProgressIndicator(progress = { run.part }, modifier = Modifier.fillMaxWidth())
        Text(stringResource(Res.string.unwanted_removing, run.done, run.total), style = MaterialTheme.typography.bodySmall)
    } else if (state.busy) CircularProgressIndicator()
    run?.tested?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall) }
    if (run != null && run.stopped) Text(stringResource(Res.string.unwanted_stopped, run.done, run.total), style = MaterialTheme.typography.bodySmall)
    run?.note?.words()?.let { Text(it.text()) }
    if (run != null && run.left.isNotEmpty()) {
        Text(stringResource(Res.string.unwanted_left), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        run.left.forEach { l -> TitleLine(l.title, l.note?.words()) }
    }
    val changed = state.removals?.changed.orEmpty()
    if (changed.isNotEmpty()) Text(stringResource(Res.string.unwanted_changed), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    state.removals?.takeIf { it.keptBytes > 0 }?.let { k -> OutlinedButton(onClick = onDelete, enabled = !state.busy && !state.removing) { Text(stringResource(Res.string.unwanted_delete_kept, k.kept.text())) } }
    changed.forEach { r ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { TitleLine(r.title, r.removed, r.detail(nowMs())) }
            if (r.undoable) TextButton(onClick = { onUndo(r.id) }, enabled = !state.busy && !state.removing) { Text(stringResource(Res.string.unwanted_undo)) }
        }
    }
}

@Composable
private fun TitleLine(title: Words, vararg under: Words?) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(title.text(), style = MaterialTheme.typography.titleSmall)
        under.filterNotNull().forEach { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A group of settings under its heading, set apart from the others. */
@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 14.dp)) {
        Text(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

/** "Silver Screen (2019)". */
private fun MediaItem.named() = productionYear?.let { "$name ($it)" } ?: name

@Composable
private fun LanguagesLine(label: String, kept: String, onClick: () -> Unit) {
    ListItem(modifier = Modifier.pressable(onClick), headlineContent = { Text(label) }, supportingContent = { Text(kept) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent))
}

@Composable
private fun KeepLine(label: String, kept: Boolean, onToggle: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.toggleable(kept, role = Role.Switch, onValueChange = onToggle), headlineContent = { Text(label) },
        trailingContent = { Switch(kept, onCheckedChange = null) }, colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

@Composable
private fun LanguagesDialog(title: String, rules: TrackRules, audio: Boolean, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    // The list stays as it opened: a language unticked doesn't vanish from under the finger.
    val seen = remember { if (audio) rules.audio else rules.subtitles }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                rules.lines(audio, seen).forEach { l ->
                    Row(Modifier.fillMaxWidth().toggleable(l.ticked, enabled = !l.fixed, role = Role.Checkbox) { onToggle(l.key) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Checkbox(l.ticked, onCheckedChange = null, enabled = !l.fixed)
                        Text(l.name.text())
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

/** A track list's heading, with a button that copies the [files]' tracks as text. */
@Composable
private fun CopiedTitle(title: String, files: List<FilePlan>) {
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f))
        IconButton(
            onClick = { scope.launch { platformActions.copy(files.map { f -> f.copied.map { it.string() }.joinToString("\n") }.joinToString("\n\n"), title); copied = true } },
            enabled = files.isNotEmpty(),
        ) { Icon(if (copied) Icons.Filled.Check else CopyIcon, stringResource(if (copied) Res.string.unwanted_copied else Res.string.unwanted_copy)) }
    }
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
        title = { CopiedTitle(stringResource(Res.string.unwanted_preview_title), files.orEmpty()) },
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
