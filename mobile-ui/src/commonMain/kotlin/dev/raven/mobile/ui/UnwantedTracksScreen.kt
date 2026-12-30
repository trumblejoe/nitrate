package dev.raven.mobile.ui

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
import dev.raven.android.admin.UnwantedTracksModel
import dev.raven.android.nowMs
import dev.raven.android.words.said
import dev.raven.android.words.saidText
import dev.raven.android.words.string
import dev.raven.android.words.text
import dev.raven.core.admin.DryRunReach
import dev.raven.core.admin.FilePlan
import dev.raven.core.admin.TrackRules
import dev.raven.core.admin.TrackSpace
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem
import dev.raven.core.words.Words
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.close
import dev.raven.mobile.ui.res.tasks_title
import dev.raven.mobile.ui.res.unwanted_allow
import dev.raven.mobile.ui.res.unwanted_allow_ask
import dev.raven.mobile.ui.res.unwanted_allow_detail
import dev.raven.mobile.ui.res.unwanted_allow_yes
import dev.raven.mobile.ui.res.unwanted_audio
import dev.raven.mobile.ui.res.unwanted_cancel
import dev.raven.mobile.ui.res.unwanted_changed
import dev.raven.mobile.ui.res.unwanted_commentary
import dev.raven.mobile.ui.res.unwanted_confirm_files
import dev.raven.mobile.ui.res.unwanted_copied
import dev.raven.mobile.ui.res.unwanted_copy
import dev.raven.mobile.ui.res.unwanted_day
import dev.raven.mobile.ui.res.unwanted_delete
import dev.raven.mobile.ui.res.unwanted_delete_ask
import dev.raven.mobile.ui.res.unwanted_delete_detail
import dev.raven.mobile.ui.res.unwanted_delete_kept
import dev.raven.mobile.ui.res.unwanted_failed
import dev.raven.mobile.ui.res.unwanted_free
import dev.raven.mobile.ui.res.unwanted_keep
import dev.raven.mobile.ui.res.unwanted_kept
import dev.raven.mobile.ui.res.unwanted_kept_days
import dev.raven.mobile.ui.res.unwanted_last_check
import dev.raven.mobile.ui.res.unwanted_left
import dev.raven.mobile.ui.res.unwanted_libraries
import dev.raven.mobile.ui.res.unwanted_libraries_line
import dev.raven.mobile.ui.res.unwanted_libraries_none
import dev.raven.mobile.ui.res.unwanted_looked_at
import dev.raven.mobile.ui.res.unwanted_modifies
import dev.raven.mobile.ui.res.unwanted_no_files
import dev.raven.mobile.ui.res.unwanted_not_kept
import dev.raven.mobile.ui.res.unwanted_open_title
import dev.raven.mobile.ui.res.unwanted_preview_title
import dev.raven.mobile.ui.res.unwanted_removal
import dev.raven.mobile.ui.res.unwanted_remove
import dev.raven.mobile.ui.res.unwanted_removing
import dev.raven.mobile.ui.res.unwanted_rules_changed
import dev.raven.mobile.ui.res.unwanted_sdh
import dev.raven.mobile.ui.res.unwanted_show_more
import dev.raven.mobile.ui.res.unwanted_state_count
import dev.raven.mobile.ui.res.unwanted_stop
import dev.raven.mobile.ui.res.unwanted_new
import dev.raven.mobile.ui.res.unwanted_new_ask
import dev.raven.mobile.ui.res.unwanted_new_detail
import dev.raven.mobile.ui.res.unwanted_new_yes
import dev.raven.mobile.ui.res.unwanted_stopped
import dev.raven.mobile.ui.res.unwanted_subtitles
import dev.raven.mobile.ui.res.unwanted_undo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val TRACK_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * The page of the server's task "Check for unwanted tracks", which changes no file: when it runs,
 * the libraries it goes through, the tracks to keep, and what the last check found, each file opening its tracks.
 */
@Composable
internal fun UnwantedCheckScreen(actions: AppActions, parts: TaskParts) {
    val scope = rememberCoroutineScope()
    val model = remember { UnwantedTracksModel(actions.server, scope) }
    val state by model.now.collectAsState()
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { actions.server.views() }.getOrDefault(emptyList()).filter { it.collection in TRACK_LIBRARIES }
    }
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    var opened by remember { mutableStateOf<FilePlan?>(null) }
    // Read again as the task starts and ends.
    LaunchedEffect(parts.running, parts.task.lastRunEnded) { model.open() }

    LazyColumn(Modifier.fillMaxSize()) {
        head(parts, parts.onRun)
        schedule(parts)
        val rules = state.rules
        if (rules == null) {
            item("reading") { ReadingOr(state.error) }
            return@LazyColumn
        }
        item("libraries") {
            Panel(stringResource(Res.string.unwanted_libraries)) {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    state.error?.let { Text(it.saidText() ?: stringResource(Res.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
                    TicksLine(stringResource(Res.string.unwanted_libraries_line), libraries.map { it.id to it.name }, state.tasks.libraries, stringResource(Res.string.unwanted_libraries_none)) { model.change(state.tasks.toggle(it)) }
                    Choices(DryRunReach.entries, { it == state.tasks.reach }, { it.label.text() }) { model.change(state.tasks.copy(newest = it.newest)) }
                }
            }
        }
        item("rules") {
            Panel(stringResource(Res.string.unwanted_keep)) {
                LanguagesLine(stringResource(Res.string.unwanted_audio), rules.said(audio = true).text()) { choosing = true }
                LanguagesLine(stringResource(Res.string.unwanted_subtitles), rules.said(audio = false).text()) { choosing = false }
                KeepLine(stringResource(Res.string.unwanted_sdh), rules.keepSdh) { model.change(rules.copy(keepSdh = it)) }
                KeepLine(stringResource(Res.string.unwanted_commentary), rules.keepCommentary) { model.change(rules.copy(keepCommentary = it)) }
            }
        }
        val run = state.run?.takeIf { !it.running } ?: return@LazyColumn
        item("totals") {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(Res.string.unwanted_last_check), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(run.counts.summary.text(), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.unwanted_looked_at, run.counts.files, run.counts.nothing), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.stopped) Text(stringResource(Res.string.unwanted_stopped, run.done, run.total), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.rulesChanged) Text(stringResource(Res.string.unwanted_rules_changed), style = MaterialTheme.typography.bodySmall, color = accentColor())
                Choices(run.counts.listed, { it == state.showing }, { stringResource(Res.string.unwanted_state_count, it.label.text(), run.counts.of(it)) }) { model.show(it) }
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
        RavenDialog(
            onDismissRequest = { opened = null },
            title = { CopiedTitle(f.title.text(), listOf(f)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { FileTracks(f) } },
            confirmButton = { TextButton(onClick = { opened = null }) { Text(stringResource(Res.string.close)) } },
            dismissButton = { TextButton(onClick = { opened = null; actions.nav.openDetails(DetailsRoute(f.itemId)) }) { Text(stringResource(Res.string.unwanted_open_title)) } },
        )
    }
}

/**
 * The page of the server's task "Remove unwanted tracks", the only thing that changes files: the
 * switch that allows it (off until turned on, after asking), when it runs, how much room it may
 * take, and the files changed, with Undo while the removed tracks are kept.
 */
@Composable
internal fun UnwantedRemoveScreen(actions: AppActions, parts: TaskParts) {
    val scope = rememberCoroutineScope()
    val model = remember { UnwantedTracksModel(actions.server, scope) }
    val state by model.now.collectAsState()
    var allowing by remember { mutableStateOf(false) }
    var addingNew by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    LaunchedEffect(parts.running, parts.task.lastRunEnded) { model.open() }

    val rules = state.rules
    LazyColumn(Modifier.fillMaxSize()) {
        // Only what would really happen is asked about: with nothing to remove, the task just says so.
        head(parts, if (state.tasks.allowed) ({ if (state.removable) asking = true else parts.onRun() }) else null)
        item("allow") {
            Panel(stringResource(Res.string.unwanted_modifies)) {
                if (rules != null) KeepLine(stringResource(Res.string.unwanted_allow), state.tasks.allowed) { if (it) allowing = true else model.change(state.tasks.copy(allowed = false)) }
                if (rules != null && state.tasks.allowed) KeepLine(stringResource(Res.string.unwanted_new), state.tasks.newTitles) { if (it) addingNew = true else model.change(state.tasks.copy(newTitles = false)) }
                if (rules == null || state.error != null) ReadingOr(state.error)
            }
        }
        schedule(parts)
        val r = state.removals ?: return@LazyColumn
        item("removed") {
            Panel(stringResource(Res.string.unwanted_removal)) {
                val line = if (state.removing) stringResource(Res.string.unwanted_removing, r.run?.done ?: 0, r.run?.total ?: 0)
                    else stringResource(Res.string.unwanted_state_count, stringResource(Res.string.unwanted_changed), r.changed.size)
                Text(line, Modifier.fillMaxWidth().pressable({ history = true }).padding(horizontal = 16.dp, vertical = 12.dp))
                Sizes(stringResource(Res.string.unwanted_day), TrackSpace.DAY, r.space.dayBytes, TrackSpace::dayLabel) { model.change(r.space.copy(dayBytes = it)) }
                Sizes(stringResource(Res.string.unwanted_free), TrackSpace.FREE, r.space.leaveFree, TrackSpace::freeLabel) { model.change(r.space.copy(leaveFree = it)) }
            }
        }
    }

    if (allowing && rules != null) AskRemoval(
        stringResource(Res.string.unwanted_allow_ask), stringResource(Res.string.unwanted_allow_detail), rules, stringResource(Res.string.unwanted_allow_yes),
        onDismiss = { allowing = false }, onYes = { allowing = false; model.change(state.tasks.copy(allowed = true)) },
    )
    if (addingNew && rules != null) AskRemoval(
        stringResource(Res.string.unwanted_new_ask), stringResource(Res.string.unwanted_new_detail), rules, stringResource(Res.string.unwanted_new_yes),
        onDismiss = { addingNew = false }, onYes = { addingNew = false; model.change(state.tasks.copy(newTitles = true)) },
    )
    if (asking && rules != null) AskRemoval(
        (state.run?.counts?.change ?: 0).let { pluralStringResource(Res.plurals.unwanted_confirm_files, it, it) }, null, rules, stringResource(Res.string.unwanted_remove),
        onDismiss = { asking = false }, onYes = { asking = false; parts.onRun() },
    )
    if (deleting) RavenDialog(
        onDismissRequest = { deleting = false },
        title = { Text(stringResource(Res.string.unwanted_delete_ask)) },
        text = { Text(stringResource(Res.string.unwanted_delete_detail, state.removals?.kept?.text().orEmpty())) },
        confirmButton = { TextButton(onClick = { deleting = false; model.deleteKept(); history = true }) { Text(stringResource(Res.string.unwanted_delete), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text(stringResource(Res.string.unwanted_cancel)) } },
    )
    if (history) RavenDialog(
        onDismissRequest = { history = false },
        title = { Text(stringResource(Res.string.unwanted_removal)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) { Removals(state, model::undo) { history = false; deleting = true } } },
        confirmButton = { TextButton(onClick = { history = false }) { Text(stringResource(Res.string.close)) } },
        // An undo, or new titles having theirs removed, is no run of this task to stop.
        dismissButton = if (state.removing && parts.running) ({ TextButton(onClick = parts.onRun) { Text(stringResource(Res.string.unwanted_stop)) } }) else null,
    )
}

/** Asked before anything may be changed: [title], what that means, and the tracks that stay. */
@Composable
private fun AskRemoval(title: String, detail: String?, rules: TrackRules, yes: String, onDismiss: () -> Unit, onYes: () -> Unit) = RavenDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            detail?.let { Text(it) }
            @Composable fun kept(on: Boolean) = stringResource(if (on) Res.string.unwanted_kept else Res.string.unwanted_not_kept)
            Text(stringResource(Res.string.unwanted_keep), style = MaterialTheme.typography.titleMedium)
            Fact(stringResource(Res.string.unwanted_audio), rules.said(audio = true).text())
            Fact(stringResource(Res.string.unwanted_subtitles), rules.said(audio = false).text())
            Fact(stringResource(Res.string.unwanted_sdh), kept(rules.keepSdh))
            Fact(stringResource(Res.string.unwanted_commentary), kept(rules.keepCommentary))
            Text(stringResource(Res.string.unwanted_kept_days))
        }
    },
    confirmButton = { TextButton(onClick = onYes) { Text(yes, color = MaterialTheme.colorScheme.error) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.unwanted_cancel)) } },
)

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
internal fun Panel(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp).fillMaxWidth().clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainer).padding(vertical = 14.dp)) {
        Text(title, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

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
    RavenDialog(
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
    val platformActions = dev.raven.mobile.platform.rememberPlatformActions()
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
    RavenDialog(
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
        dismissButton = { TextButton(onClick = { onDismiss(); actions.nav.navigate(ScheduledTasksRoute) }) { Text(stringResource(Res.string.tasks_title)) } },
    )
}
