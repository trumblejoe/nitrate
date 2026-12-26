package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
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
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import dev.nitrate.tv.ui.theme.ThemedSwitch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val TRACK_LIBRARIES = setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.MIXED)

/**
 * Settings → Tools → Unwanted tracks (admins, Companion feature `unwantedtracks`): one group for the
 * tracks to keep (the rules themselves), another for the dry run with only what it goes through (one
 * title, or part or all of a library) and what it found. What a dry run listed can then be removed, after
 * asking; the files changed are listed with Undo while the removed tracks are kept.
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
    var words by remember { mutableStateOf("") }
    // One title found and chosen instead of a library.
    var picked by remember { mutableStateOf<MediaItem?>(null) }
    val go = remember { FocusRequester() }
    // The best match, where Down from the search field lands.
    val best = remember { FocusRequester() }
    var choosing by remember { mutableStateOf<Boolean?>(null) }
    var opened by remember { mutableStateOf<FilePlan?>(null) }
    val first = remember { FocusRequester() }
    // What is asked about before anything is removed: one file, or (null) all that would change.
    var asking by remember { mutableStateOf(false) }
    var only by remember { mutableStateOf<FilePlan?>(null) }
    var history by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val historyLine = remember { FocusRequester() }
    val list = rememberLazyListState()
    LaunchedEffect(available) { if (available) model.open() }

    LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val rules = state.rules?.takeIf { available }
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.unwanted_title), style = MaterialTheme.typography.headlineMedium)
                // Focus has somewhere to be while there is nothing to choose.
                if (rules == null) Text(
                    stringResource(if (available) R.string.working else R.string.companion_required), color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.widthIn(max = 820.dp).focusRequester(first).focusable(),
                )
                state.error?.let { Text(it.saidText() ?: stringResource(R.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
            }
        }
        if (rules == null) return@LazyColumn
        item(key = "rules") {
            Panel(stringResource(R.string.unwanted_keep)) {
                LanguagesLine(stringResource(R.string.unwanted_audio), rules.said(audio = true).text(), Modifier.focusRequester(first)) { choosing = true }
                LanguagesLine(stringResource(R.string.unwanted_subtitles), rules.said(audio = false).text()) { choosing = false }
                ToggleRow(stringResource(R.string.unwanted_sdh), rules.keepSdh, null) { model.change(rules.copy(keepSdh = it)) }
                ToggleRow(stringResource(R.string.unwanted_commentary), rules.keepCommentary, null) { model.change(rules.copy(keepCommentary = it)) }
            }
        }
        item(key = "run") {
            Panel(stringResource(R.string.unwanted_dry_run)) {
                TvTextField(words, { words = it; model.find(it) }, placeholder = stringResource(R.string.unwanted_find), modifier = Modifier.widthIn(max = 520.dp))
                if (state.found.isNotEmpty()) Chips(Modifier.focusRestorer(best)) {
                    itemsIndexed(state.found, key = { _, t -> t.id }) { i, t ->
                        // What was found goes away once one is chosen: focus moves on to the button.
                        FilterChip(false, { picked = t; runCatching { go.requestFocus() }; words = ""; model.find("") }, modifier = if (i == 0) Modifier.focusRequester(best) else Modifier) { Text(t.named()) }
                    }
                }
                Chips {
                    picked?.let { t -> item(key = "picked") { FilterChip(true, {}) { Text(t.named()) } } }
                    items(libraries, key = { it.id }) { l -> FilterChip(picked == null && library == l.id, { chosen = l.id; picked = null }) { Text(l.name) } }
                }
                if (picked == null) Chips { items(DryRunReach.entries) { r -> FilterChip(reach == r, { reach = r }) { Text(r.label.text()) } } }
                val run = state.run
                // One button for both, so focus stays on it as the run starts and ends.
                Button(onClick = { if (state.running) model.stop() else if (!state.busy) picked?.let(model::start) ?: library?.let { model.start(it, reach) } }, modifier = Modifier.focusRequester(go)) {
                    Text(stringResource(if (state.running) R.string.unwanted_stop else R.string.unwanted_dry_run))
                }
                if (run != null && state.running) Text(stringResource(R.string.unwanted_progress, run.done, run.total))
            }
        }
        state.removals?.let { r ->
            item(key = "removed") {
                Panel(stringResource(R.string.unwanted_removal)) {
                    val line = if (state.removing) stringResource(R.string.unwanted_removing, r.run?.done ?: 0, r.run?.total ?: 0)
                        else stringResource(R.string.unwanted_state_count, stringResource(R.string.unwanted_changed), r.changed.size)
                    if (r.run != null || r.changed.isNotEmpty()) ListItem(selected = false, onClick = { history = true }, modifier = Modifier.focusRequester(historyLine), headlineContent = { Text(line) })
                    Text(stringResource(R.string.unwanted_day), style = MaterialTheme.typography.bodyMedium)
                    Chips { items(TrackSpace.DAY) { s -> FilterChip(s == r.space.dayBytes, { model.change(r.space.copy(dayBytes = s)) }) { Text(TrackSpace.dayLabel(s).text()) } } }
                    Text(stringResource(R.string.unwanted_free), style = MaterialTheme.typography.bodyMedium)
                    Chips { items(TrackSpace.FREE) { s -> FilterChip(s == r.space.leaveFree, { model.change(r.space.copy(leaveFree = s)) }) { Text(TrackSpace.freeLabel(s).text()) } } }
                }
            }
        }
        val run = state.run?.takeIf { !it.running } ?: return@LazyColumn
        item(key = "totals") {
            Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(run.counts.summary.text(), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.unwanted_looked_at, run.counts.files, run.counts.nothing), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.stopped) Text(stringResource(R.string.unwanted_stopped, run.done, run.total), color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (run.rulesChanged) Text(stringResource(R.string.unwanted_rules_changed), color = MaterialTheme.colorScheme.primary)
                if (state.removable) Button(onClick = { only = null; asking = true }) { Text(pluralStringResource(R.plurals.unwanted_remove_files, run.counts.change, run.counts.change)) }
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
            stringResource(if (audio) R.string.unwanted_audio else R.string.unwanted_subtitles), rules, audio,
            onToggle = { model.change(rules.toggle(audio, it)) }, onDismiss = { choosing = null },
        )
    }
    opened?.let { f ->
        val close = remember { FocusRequester() }
        TvDialog({ opened = null }, width = 600) {
            TakeFocus(close)
            Text(f.title.text(), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { opened = null }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.close)) }
                OutlinedButton(onClick = { opened = null; onOpen(f.itemId) }) { Text(stringResource(R.string.unwanted_open_title)) }
                if (state.removable && f.planState == PlanState.CHANGE) OutlinedButton(onClick = { opened = null; only = f; asking = true }) { Text(stringResource(R.string.unwanted_remove_one)) }
                CopyButton(listOf(f))
            }
            FileTracks(f)
        }
    }
    if (asking && rules != null) {
        val cancel = remember { FocusRequester() }
        TvDialog({ asking = false }) {
            TakeFocus(cancel)
            Text(
                only?.let { stringResource(R.string.unwanted_confirm_title, it.title.text()) } ?: (state.run?.counts?.change ?: 0).let { pluralStringResource(R.plurals.unwanted_confirm_files, it, it) },
                style = MaterialTheme.typography.headlineSmall,
            )
            @Composable fun kept(on: Boolean) = stringResource(if (on) R.string.unwanted_kept else R.string.unwanted_not_kept)
            Text(stringResource(R.string.unwanted_keep), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
            Fact(stringResource(R.string.unwanted_audio), rules.said(audio = true).text())
            Fact(stringResource(R.string.unwanted_subtitles), rules.said(audio = false).text())
            Fact(stringResource(R.string.unwanted_sdh), kept(rules.keepSdh))
            Fact(stringResource(R.string.unwanted_commentary), kept(rules.keepCommentary))
            Text(stringResource(R.string.unwanted_kept_days))
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { asking = false }, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.unwanted_cancel)) }
                Button(onClick = { asking = false; model.remove(only); history = true }) { Text(stringResource(R.string.unwanted_remove)) }
            }
        }
    }
    if (deleting) {
        val cancel = remember { FocusRequester() }
        TvDialog({ deleting = false; history = true }) {
            TakeFocus(cancel)
            Text(stringResource(R.string.unwanted_delete_ask), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.unwanted_delete_detail, state.removals?.kept?.text().orEmpty()))
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { deleting = false; history = true }, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.unwanted_cancel)) }
                Button(onClick = { deleting = false; model.deleteKept(); history = true }) { Text(stringResource(R.string.unwanted_delete)) }
            }
        }
    }
    if (history) {
        val close = remember { FocusRequester() }
        val leave: () -> Unit = {
            history = false
            // The button or file it was opened from may be gone by now: back to the line that opens it.
            scope.launch {
                runCatching { list.scrollToItem(HISTORY_AT) }
                repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { historyLine.requestFocus() }.getOrDefault(false)) return@launch }
            }
        }
        TvDialog(leave, width = 600) {
            // Stop goes away at the end: its focus moves back to Close.
            TakeFocus(close, state.removing)
            Text(stringResource(R.string.unwanted_removal), style = MaterialTheme.typography.headlineSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = leave, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.close)) }
                if (state.removing) OutlinedButton(onClick = model::stopRemoving) { Text(stringResource(R.string.unwanted_stop)) }
                else state.removals?.takeIf { it.keptBytes > 0 }?.let { k -> OutlinedButton(onClick = { history = false; deleting = true }) { Text(stringResource(R.string.unwanted_delete_kept, k.kept.text())) } }
            }
            Removals(state, model::undo)
        }
    }
}

/** Where the removed tracks' line is on the page: after the heading, the rules and the dry run. */
private const val HISTORY_AT = 3

@Composable
private fun Fact(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

/** Removing as it goes, then the files left as they were with why, and those changed: OK on one puts its tracks back. */
@Composable
private fun Removals(state: UnwantedTracksModel.State, onUndo: (String) -> Unit) {
    val run = state.removals?.run
    state.error?.let { Text(it.saidText() ?: stringResource(R.string.unwanted_failed), color = MaterialTheme.colorScheme.error) }
    if (run?.running == true) {
        Text(stringResource(R.string.unwanted_removing, run.done, run.total))
        val bar = MaterialTheme.colorScheme.primary
        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f), MaterialTheme.shapes.small)) {
            androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth(run.part.coerceIn(0.01f, 1f)).height(6.dp).background(bar, MaterialTheme.shapes.small))
        }
    } else if (state.busy) Text(stringResource(R.string.working))
    run?.tested?.let { Text(it.text()) }
    if (run != null && run.stopped) Text(stringResource(R.string.unwanted_stopped, run.done, run.total))
    run?.note?.words()?.let { Text(it.text()) }
    if (run != null && run.left.isNotEmpty()) {
        Text(stringResource(R.string.unwanted_left), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
        run.left.forEach { l -> ListItem(selected = false, onClick = {}, headlineContent = { Text(l.title.text()) }, supportingContent = { l.note?.words()?.let { Text(it.text()) } }) }
    }
    val changed = state.removals?.changed.orEmpty()
    if (changed.isNotEmpty()) Text(stringResource(R.string.unwanted_changed), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium)
    changed.forEach { r ->
        ListItem(
            selected = false, onClick = { if (r.undoable && !state.busy && !state.removing) onUndo(r.id) }, headlineContent = { Text(r.title.text()) },
            supportingContent = { Column { listOf<Words>(r.removed, r.detail(nowMs())).forEach { Text(it.text()) } } },
            trailingContent = if (r.undoable) ({ Text(stringResource(R.string.unwanted_undo)) }) else null,
        )
    }
}

/** A group of settings under its heading, set apart from the others. */
@Composable
private fun Panel(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.padding(vertical = 6.dp).fillMaxWidth().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.5f), MaterialTheme.shapes.medium).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        content()
    }
}

/** A line of chips, with room for a focused one to grow at either end. */
@Composable
private fun Chips(modifier: Modifier = Modifier, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) =
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(start = 8.dp, end = 20.dp), modifier = modifier.offset(x = (-8).dp), content = content)

/** "Silver Screen (2019)". */
private fun MediaItem.named() = productionYear?.let { "$name ($it)" } ?: name

@Composable
private fun LanguagesLine(label: String, kept: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    ListItem(selected = false, onClick = onClick, modifier = modifier, headlineContent = { Text(label) }, supportingContent = { Text(kept) })
}

@Composable
private fun LanguagesDialog(title: String, rules: TrackRules, audio: Boolean, onToggle: (String) -> Unit, onDismiss: () -> Unit) {
    // The list stays as it opened: a language unticked doesn't vanish from under focus.
    val seen = remember { if (audio) rules.audio else rules.subtitles }
    val first = remember { FocusRequester() }
    TvDialog(onDismiss) {
        TakeFocus(first)
        Text(title, style = MaterialTheme.typography.headlineSmall)
        OutlinedButton(onClick = onDismiss) { Text(stringResource(R.string.close)) }
        val lines = rules.lines(audio, seen)
        val free = lines.indexOfFirst { !it.fixed }
        lines.forEachIndexed { i, l ->
            ListItem(
                selected = false, enabled = !l.fixed, onClick = { onToggle(l.key) }, headlineContent = { Text(l.name.text()) },
                trailingContent = { ThemedSwitch(checked = l.ticked, onCheckedChange = null, enabled = !l.fixed) },
                modifier = if (i == free) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
}

/** Two overlapping sheets (Material "Content copy", Apache 2.0). */
private val CopyIcon: ImageVector by lazy {
    ImageVector.Builder("Copy", 24.dp, 24.dp, 24f, 24f)
        .addPath(addPathNodes("M16,1H4C2.9,1 2,1.9 2,3v14h2V3h12V1zM19,5H8C6.9,5 6,5.9 6,7v14c0,1.1 0.9,2 2,2h11c1.1,0 2,-0.9 2,-2V7C21,5.9 20.1,5 19,5zM19,21H8V7h11V21z"), fill = SolidColor(Color.Black))
        .build()
}

/** Copies the [files]' tracks as text; a tick once it has. */
@Composable
private fun CopyButton(files: List<FilePlan>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.unwanted_title)
    var copied by remember { mutableStateOf(false) }
    IconButton(onClick = {
        scope.launch {
            val text = files.map { f -> f.copied.map { it.string() }.joinToString("\n") }.joinToString("\n\n")
            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java) ?: return@launch
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(title, text))
            copied = true
        }
    }) { Icon(if (copied) Icons.Filled.Check else CopyIcon, stringResource(if (copied) R.string.unwanted_copied else R.string.unwanted_copy)) }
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
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.close)) }
            files?.takeIf { it.isNotEmpty() }?.let { CopyButton(it) }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (files == null && error == null) Text(stringResource(R.string.working))
        FileList(files.orEmpty())
    }
}
