package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.diagnostics.HealthCheck
import dev.nitrate.core.diagnostics.HealthFinding
import dev.nitrate.core.diagnostics.HealthFix
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.diagnostics.TrackFix
import dev.nitrate.core.diagnostics.TrackFixOutcome
import dev.nitrate.core.diagnostics.TrackFixes
import dev.nitrate.tv.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch

/**
 * Library health (Settings, admins): checks a library for missing artwork, descriptions and
 * matches, copies to merge, what this TV always converts, and missing episodes, with a fix for
 * each where Jellyfin has one. Identify and "how it plays" open the item's own screens.
 */
@Composable
fun LibraryHealthScreen(container: AppContainer, onOpen: (String) -> Unit, onManage: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { container.server.views() }.getOrDefault(emptyList()).filter { it.collection == CollectionKind.MOVIES || it.collection == CollectionKind.TV_SHOWS }
    }
    val account by container.account.collectAsState()
    val admin = account?.isAdmin == true
    var libraryId by remember { mutableStateOf(container.lastHealth?.first) }
    // All titles, or one letter at a time for a big library (checked when Check is pressed).
    var letter by remember { mutableStateOf(container.lastHealthLetter ?: ALL_LETTERS) }
    var found by remember { mutableStateOf(container.lastHealth?.second) }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // The first group of findings starts open.
    var open by remember { mutableStateOf(container.lastHealth?.second?.keys?.firstOrNull()) }
    var done by remember { mutableStateOf(setOf<String>()) }
    var confirmMerge by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    // Fixing tags and making tracks (admins with the Companion's track fixes; not in easy mode).
    val context = LocalContext.current
    val readFailed = stringResource(R.string.library_health_read_failed)
    val companion by container.companion.collectAsState()
    val fixesFiles = admin && companion?.features?.contains(TrackFixes.FEATURE) == true && !dev.nitrate.tv.ui.components.LocalDisplayPrefs.current.easyMode
    var confirmTags by remember { mutableStateOf<List<HealthFinding>?>(null) }
    var confirmSigns by remember { mutableStateOf<HealthFinding?>(null) }
    var working by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf(mapOf<String, String>()) }
    var changes by remember { mutableStateOf<List<Pair<TrackFix, dev.nitrate.core.words.Words>>?>(null) }
    var showChanges by remember { mutableStateOf(false) }
    suspend fun outcome(o: TrackFixOutcome, made: Boolean): String =
        (listOf(context.resources.getQuantityString(if (made) R.plurals.track_made else R.plurals.track_fixed, o.done.size, o.done.size)) +
            o.refused.map { (label, why) -> context.getString(R.string.track_fix_refused, label.string(), why.string()) }).joinToString("\n")
    fun runTags(list: List<HealthFinding>) {
        working = true
        scope.launch {
            for (f in list) {
                val o = container.fixTags(f)
                results = results + ("${f.check}:${f.item.id}" to outcome(o, made = false))
                if (o.refused.isEmpty()) done = done + "${f.check}:${f.item.id}"
            }
            working = false
        }
    }
    fun check() {
        checking = true
        error = null
        scope.launch {
            runCatching { container.checkLibraryHealth(libraryId, serverLetter(letter)) }
                .onSuccess { found = it; open = it.keys.firstOrNull(); done = emptySet() }
                .onFailure { error = it.said() ?: readFailed }
            checking = false
        }
    }
    fun fix(f: HealthFinding, x: HealthFix) {
        val key = "${f.check}:${f.item.id}"
        when (x) {
            HealthFix.IDENTIFY -> onManage(f.item.id)
            HealthFix.HOW_IT_PLAYS, HealthFix.OPEN -> onOpen(f.item.id)
            HealthFix.MERGE -> if (confirmMerge != key) { confirmMerge = key; return } else Unit
            HealthFix.FIX_TAGS -> { confirmTags = listOf(f); return }
            HealthFix.MAKE_SIGNS -> { confirmSigns = f; return }
            else -> Unit
        }
        if (x == HealthFix.FIND_IMAGES || x == HealthFix.FIND_METADATA || x == HealthFix.MERGE) scope.launch {
            confirmMerge = null
            runCatching { container.applyHealthFix(f, x) }
                .onSuccess { done = done + key }
                .onFailure { error = it.said() }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.library_health_title), style = MaterialTheme.typography.headlineMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item { FilterChip(libraryId == null, { libraryId = null }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.library_health_all_libraries)) } }
                    items(libraries, key = { it.id }) { l -> FilterChip(libraryId == l.id, { libraryId = l.id }) { Text(l.name) } }
                }
                LetterFilter(letter, { letter = it })
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = ::check, enabled = !checking) { Text(if (found == null) stringResource(R.string.library_health_check) else stringResource(R.string.library_health_check_again)) }
                    if (checking) Text(stringResource(R.string.library_health_reading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (found?.isEmpty() == true) Text(stringResource(R.string.library_health_no_problems), color = MaterialTheme.colorScheme.primary)
                if (fixesFiles) OutlinedButton(onClick = {
                    showChanges = true
                    scope.launch { changes = runCatching { container.trackFixes() }.getOrDefault(emptyList()) }
                }) { Text(stringResource(R.string.track_changes)) }
                if (working) Text(stringResource(R.string.working), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        found?.forEach { (check, list) ->
            item(key = "h-$check") {
                ListItem(
                    selected = open == check,
                    onClick = { open = if (open == check) null else check },
                    headlineContent = { Text("${check.title.text()} · ${list.size}") },
                    supportingContent = { Text(check.explain.text()) },
                    trailingContent = { Text(if (open == check) "▲" else "▼") },
                )
            }
            // Every listed file's tags fixed at once, after asking.
            val fixable = list.filter { it.tagFixes.isNotEmpty() && "${it.check}:${it.item.id}" !in done }
            if (open == check && fixesFiles && fixable.size > 1) item(key = "all-$check") {
                OutlinedButton(onClick = { confirmTags = fixable }, enabled = !working, modifier = Modifier.padding(start = 24.dp)) { Text(stringResource(R.string.track_fix_all)) }
            }
            if (open == check) items(list, key = { "$check:${it.item.id}" }) { f ->
                val key = "${f.check}:${f.item.id}"
                val fixed = key in done
                Column(Modifier.padding(start = 24.dp, top = 4.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Never an episode's own name: "Show · S2 E5" (core HealthLabels).
                    Text(f.label.text(), style = MaterialTheme.typography.titleMedium)
                    Text(
                        results[key] ?: if (fixed) stringResource(R.string.library_health_request_sent) else f.detail.text(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (fixed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    f.instead?.takeIf { !fixed }?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        f.fixes.filter { (admin || !it.needsAdmin) && (fixesFiles || (it != HealthFix.FIX_TAGS && it != HealthFix.MAKE_SIGNS)) }.forEach { x ->
                            OutlinedButton(onClick = { fix(f, x) }, enabled = !fixed) {
                                Text(if (x == HealthFix.MERGE && confirmMerge == key) pluralStringResource(R.plurals.library_health_confirm_merge, f.related.size + 1, f.related.size + 1) else x.label.text())
                            }
                        }
                        if (HealthFix.OPEN !in f.fixes && HealthFix.HOW_IT_PLAYS !in f.fixes) OutlinedButton(onClick = { onOpen(f.item.id) }) { Text(stringResource(R.string.library_health_open)) }
                    }
                }
            }
        }
    }
    confirmTags?.let { list ->
        val files = list.sumOf { it.tagFixes.size }
        val go = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ confirmTags = null }) {
            Text(if (list.size == 1) stringResource(R.string.track_fix_tags_title, list.single().label.text()) else stringResource(R.string.track_fix_all_title), style = MaterialTheme.typography.headlineSmall)
            // Each change once, in words: "English · Full: Forced → not forced".
            list.flatMap { f -> f.tagFixes.values.flatten().map { it.line.text() } }.distinct().take(12).forEach { Text(it) }
            Text(stringResource(R.string.track_fix_tags_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = { confirmTags = null; runTags(list) }, modifier = Modifier.focusRequester(go)) { Text(pluralStringResource(R.plurals.track_fix_files, files, files)) }
                OutlinedButton(onClick = { confirmTags = null }) { Text(stringResource(R.string.cancel)) }
            }
        }
        LaunchedEffect(list) { runCatching { go.requestFocus() } }
    }
    confirmSigns?.let { f ->
        val files = f.signsFrom.size
        val go = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvDialog({ confirmSigns = null }) {
            Text(stringResource(R.string.track_make_signs_title, f.label.text()), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.track_make_signs_note))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(onClick = {
                    confirmSigns = null
                    working = true
                    scope.launch {
                        val o = container.makeSigns(f)
                        results = results + ("${f.check}:${f.item.id}" to outcome(o, made = true))
                        if (o.refused.isEmpty()) done = done + "${f.check}:${f.item.id}"
                        working = false
                    }
                }, modifier = Modifier.focusRequester(go)) { Text(pluralStringResource(R.plurals.track_make_files, files, files)) }
                OutlinedButton(onClick = { confirmSigns = null }) { Text(stringResource(R.string.cancel)) }
            }
        }
        LaunchedEffect(f) { runCatching { go.requestFocus() } }
    }
    if (showChanges) {
        val close = remember { FocusRequester() }
        var removing by remember { mutableStateOf(false) }
        var removedNote by remember { mutableStateOf<String?>(null) }
        dev.nitrate.tv.ui.lists.TvPanel({ showChanges = false }, width = 640) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.track_changes), style = MaterialTheme.typography.headlineSmall)
                val list = changes
                when {
                    list == null -> Text(stringResource(R.string.working), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    list.isEmpty() -> Text(stringResource(R.string.track_changes_empty))
                    else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // Made tracks the Companion flags (copies, duplicates, files gone): removed together.
                        val flagged = list.count { it.first.flagged }
                        if (flagged > 0 || removedNote != null) item(key = "flagged") {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                removedNote?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                                if (flagged > 0) {
                                    Text(pluralStringResource(R.plurals.track_changes_flagged, flagged, flagged), color = MaterialTheme.colorScheme.error)
                                    Button(enabled = !removing, onClick = {
                                        removing = true
                                        scope.launch {
                                            val (removed, refusal) = container.removeFlaggedTracks()
                                            removedNote = context.resources.getQuantityString(R.plurals.track_changes_removed, removed, removed) + (refusal?.let { " $it" } ?: "")
                                            changes = runCatching { container.trackFixes() }.getOrDefault(emptyList())
                                            removing = false
                                        }
                                    }) { Text(pluralStringResource(R.plurals.track_changes_remove_flagged, flagged, flagged)) }
                                }
                            }
                        }
                        items(list, key = { it.first.id }) { (fix, name) ->
                            ListItem(
                                selected = false,
                                enabled = !fix.undone,
                                onClick = {
                                    scope.launch {
                                        runCatching { container.undoTrackFix(fix.id) }.onFailure { e -> error = e.said() }
                                        changes = runCatching { container.trackFixes() }.getOrDefault(emptyList())
                                    }
                                },
                                headlineContent = { Text(name.text()) },
                                supportingContent = {
                                    Column {
                                        Text(stringResource(R.string.track_change_line, trackFixSummary(fix), fix.user))
                                        if (fix.flagged) Text(fix.knownProblems.map { stringResource(trackProblemWords(it)) }.joinToString(" "), color = MaterialTheme.colorScheme.error)
                                    }
                                },
                                trailingContent = if (!fix.undone) ({ Text(stringResource(R.string.track_change_undo), color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                            )
                        }
                    }
                }
                OutlinedButton(onClick = { showChanges = false }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.close)) }
            }
        }
        LaunchedEffect(Unit) { runCatching { close.requestFocus() } }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** What a change to files did, in this app's words ("Signs and songs track made · 42 lines"). */
@Composable
private fun trackFixSummary(fix: TrackFix): String {
    val what = when (fix.kind) {
        "tags" -> pluralStringResource(R.plurals.track_change_tags, fix.changes.size, fix.changes.size)
        TrackFixes.SIGNS -> pluralStringResource(R.plurals.track_change_signs, fix.lines, fix.lines)
        TrackFixes.STYLED -> pluralStringResource(R.plurals.track_change_styled, fix.lines, fix.lines)
        TrackFixes.FORCED -> pluralStringResource(R.plurals.track_change_forced, fix.lines, fix.lines)
        else -> pluralStringResource(R.plurals.track_change_foreign, fix.lines, fix.lines)
    }
    return if (fix.undone) stringResource(R.string.track_change_undone, what) else what
}

private fun trackProblemWords(problem: dev.nitrate.core.diagnostics.TrackProblem): Int = when (problem) {
    dev.nitrate.core.diagnostics.TrackProblem.GONE -> R.string.track_problem_gone
    dev.nitrate.core.diagnostics.TrackProblem.COPY -> R.string.track_problem_copy
    dev.nitrate.core.diagnostics.TrackProblem.DUPLICATE -> R.string.track_problem_duplicate
}
