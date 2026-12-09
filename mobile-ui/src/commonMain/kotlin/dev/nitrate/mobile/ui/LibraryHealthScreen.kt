package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.diagnostics.HealthCheck
import dev.nitrate.core.diagnostics.HealthFinding
import dev.nitrate.core.diagnostics.HealthFix
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.diagnostics.TrackFix
import dev.nitrate.core.diagnostics.TrackFixOutcome
import dev.nitrate.core.diagnostics.TrackFixes
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.library_health_all
import dev.nitrate.mobile.ui.res.library_health_check
import dev.nitrate.mobile.ui.res.library_health_check_again
import dev.nitrate.mobile.ui.res.library_health_merge
import dev.nitrate.mobile.ui.res.library_health_merge_text
import dev.nitrate.mobile.ui.res.library_health_merge_title
import dev.nitrate.mobile.ui.res.library_health_no_problems
import dev.nitrate.mobile.ui.res.library_health_open
import dev.nitrate.mobile.ui.res.library_health_read_failed
import dev.nitrate.mobile.ui.res.library_health_reading
import dev.nitrate.mobile.ui.res.library_health_request_sent
import dev.nitrate.mobile.ui.res.library_health_title
import dev.nitrate.mobile.ui.res.track_change_line
import dev.nitrate.mobile.ui.res.track_change_undo
import dev.nitrate.mobile.ui.res.track_changes
import dev.nitrate.mobile.ui.res.track_changes_empty
import dev.nitrate.mobile.ui.res.track_changes_flagged
import dev.nitrate.mobile.ui.res.track_change_tags
import dev.nitrate.mobile.ui.res.track_change_signs
import dev.nitrate.mobile.ui.res.track_change_styled
import dev.nitrate.mobile.ui.res.track_change_forced
import dev.nitrate.mobile.ui.res.track_change_foreign
import dev.nitrate.mobile.ui.res.track_change_undone
import dev.nitrate.mobile.ui.res.track_problem_gone
import dev.nitrate.mobile.ui.res.track_problem_copy
import dev.nitrate.mobile.ui.res.track_problem_duplicate
import dev.nitrate.mobile.ui.res.track_changes_remove_flagged
import dev.nitrate.mobile.ui.res.track_changes_removed
import dev.nitrate.mobile.ui.res.track_fix_all
import dev.nitrate.mobile.ui.res.track_fix_all_title
import dev.nitrate.mobile.ui.res.track_fix_files
import dev.nitrate.mobile.ui.res.track_fix_refused
import dev.nitrate.mobile.ui.res.track_fix_tags_note
import dev.nitrate.mobile.ui.res.track_fix_tags_title
import dev.nitrate.mobile.ui.res.track_fixed
import dev.nitrate.mobile.ui.res.track_made
import dev.nitrate.mobile.ui.res.track_make_files
import dev.nitrate.mobile.ui.res.track_make_signs_note
import dev.nitrate.mobile.ui.res.track_make_signs_title
import dev.nitrate.mobile.ui.res.working
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Library health (Settings, admins): checks a library for missing artwork, descriptions and
 * matches, copies to merge, what this phone always converts, and missing episodes, with a fix
 * for each where Jellyfin has one.
 */
@Composable
fun LibraryHealthScreen(actions: AppActions) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { actions.server.views() }.getOrDefault(emptyList()).filter { it.collection == CollectionKind.MOVIES || it.collection == CollectionKind.TV_SHOWS }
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
    val done = remember { mutableStateOf(setOf<String>()) }
    var merging by remember { mutableStateOf<HealthFinding?>(null) }
    // Fixing tags and making tracks (admins with the Companion's track fixes; not in easy mode).
    val companion by container.companion.collectAsState()
    val fixesFiles = admin && companion?.features?.contains(TrackFixes.FEATURE) == true && !LocalDisplayPrefs.current.easyMode
    var confirmTags by remember { mutableStateOf<List<HealthFinding>?>(null) }
    var confirmSigns by remember { mutableStateOf<HealthFinding?>(null) }
    var working by remember { mutableStateOf(false) }
    val results = remember { mutableStateOf(mapOf<String, String>()) }
    var changes by remember { mutableStateOf<List<Pair<TrackFix, dev.nitrate.core.words.Words>>?>(null) }
    var showChanges by remember { mutableStateOf(false) }
    suspend fun outcome(o: TrackFixOutcome, made: Boolean): String =
        (listOf(if (made) getPluralString(Res.plurals.track_made, o.done.size, o.done.size) else getPluralString(Res.plurals.track_fixed, o.done.size, o.done.size)) +
            o.refused.map { (label, why) -> getString(Res.string.track_fix_refused, label.string(), why.string()) }).joinToString("\n")
    fun runTags(list: List<HealthFinding>) {
        working = true
        scope.launch {
            for (f in list) {
                val o = container.fixTags(f)
                results.value = results.value + ("${f.check}:${f.item.id}" to outcome(o, made = false))
                if (o.refused.isEmpty()) done.value = done.value + "${f.check}:${f.item.id}"
            }
            working = false
        }
    }
    fun check() {
        checking = true
        error = null
        scope.launch {
            runCatching { container.checkLibraryHealth(libraryId, serverLetter(letter)) }
                .onSuccess { found = it; open = it.keys.firstOrNull(); done.value = emptySet() }
                .onFailure { error = it.said() ?: getString(Res.string.library_health_read_failed) }
            checking = false
        }
    }
    fun fix(f: HealthFinding, x: HealthFix) {
        when (x) {
            HealthFix.IDENTIFY -> actions.nav.navigate(ManageItemRoute(f.item.id))
            HealthFix.HOW_IT_PLAYS, HealthFix.OPEN -> actions.nav.navigate(DetailsRoute(f.item.id))
            HealthFix.MERGE -> merging = f
            HealthFix.FIX_TAGS -> confirmTags = listOf(f)
            HealthFix.MAKE_SIGNS -> confirmSigns = f
            else -> scope.launch {
                runCatching { container.applyHealthFix(f, x) }
                    .onSuccess { done.value = done.value + "${f.check}:${f.item.id}" }
                    .onFailure { error = it.said() }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.library_health_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(libraryId == null, { libraryId = null }, label = { Text(stringResource(Res.string.library_health_all)) })
                    libraries.forEach { l -> FilterChip(libraryId == l.id, { libraryId = l.id }, label = { Text(l.name) }) }
                }
                LetterFilter(letter, { letter = it })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(onClick = ::check, enabled = !checking) { Text(if (found == null) stringResource(Res.string.library_health_check) else stringResource(Res.string.library_health_check_again)) }
                    if (checking) { CircularProgressIndicator(Modifier.padding(4.dp)); Text(stringResource(Res.string.library_health_reading), style = MaterialTheme.typography.bodySmall) }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (found?.isEmpty() == true) Text(stringResource(Res.string.library_health_no_problems), color = accentColor())
                if (fixesFiles) TextButton(onClick = {
                    showChanges = true
                    scope.launch { changes = runCatching { container.trackFixes() }.getOrDefault(emptyList()) }
                }) { Text(stringResource(Res.string.track_changes)) }
                if (working) Text(stringResource(Res.string.working), style = MaterialTheme.typography.bodySmall)
            }
        }
        found?.forEach { (check, list) ->
            item(key = "h-$check") {
                Row(
                    Modifier.fillMaxWidth().clickable { open = if (open == check) null else check }.padding(horizontal = ScreenPadding, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("${check.title.text()} · ${list.size}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(check.explain.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(if (open == check) "▲" else "▼", color = accentColor())
                }
            }
            // Every listed file's tags fixed at once, after asking.
            val fixable = list.filter { it.tagFixes.isNotEmpty() && "${it.check}:${it.item.id}" !in done.value }
            if (open == check && fixesFiles && fixable.size > 1) item(key = "all-$check") {
                OutlinedButton(onClick = { confirmTags = fixable }, enabled = !working, modifier = Modifier.padding(horizontal = ScreenPadding + 8.dp)) {
                    Text(stringResource(Res.string.track_fix_all))
                }
            }
            if (open == check) items(list, key = { "$check:${it.item.id}" }) { f ->
                val fixed = "${f.check}:${f.item.id}" in done.value
                Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding + 8.dp, vertical = 6.dp)) {
                    // Never an episode's own name: "Show · S2 E5" (core HealthLabels).
                    Text(f.label.text(), style = MaterialTheme.typography.bodyLarge)
                    Text(if (fixed) stringResource(Res.string.library_health_request_sent) else f.detail.text(), style = MaterialTheme.typography.bodySmall, color = if (fixed) accentColor() else MaterialTheme.colorScheme.onSurfaceVariant)
                    f.instead?.takeIf { !fixed }?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = accentColor()) }
                    results.value["${f.check}:${f.item.id}"]?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        f.fixes.filter { (admin || !it.needsAdmin) && (fixesFiles || (it != HealthFix.FIX_TAGS && it != HealthFix.MAKE_SIGNS)) }.forEach { x ->
                            OutlinedButton(onClick = { fix(f, x) }, enabled = !fixed) { Text(x.label.text()) }
                        }
                        if (HealthFix.OPEN !in f.fixes && HealthFix.HOW_IT_PLAYS !in f.fixes) TextButton(onClick = { fix(f, HealthFix.OPEN) }) { Text(stringResource(Res.string.library_health_open)) }
                    }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
    confirmTags?.let { list ->
        val files = list.sumOf { it.tagFixes.size }
        NitrateDialog(
            onDismissRequest = { confirmTags = null },
            title = { Text(if (list.size == 1) stringResource(Res.string.track_fix_tags_title, list.single().label.text()) else stringResource(Res.string.track_fix_all_title)) },
            text = {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    // Each change once, in words: "English · Full: Forced → not forced".
                    items(list.flatMap { f -> f.tagFixes.values.flatten().map { it.line } }.distinct()) { Text(it.text()) }
                    item { Text(stringResource(Res.string.track_fix_tags_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            },
            confirmButton = { TextButton(onClick = { confirmTags = null; runTags(list) }) { Text(pluralStringResource(Res.plurals.track_fix_files, files, files)) } },
            dismissButton = { TextButton(onClick = { confirmTags = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    confirmSigns?.let { f ->
        val files = f.signsFrom.size
        NitrateDialog(
            onDismissRequest = { confirmSigns = null },
            title = { Text(stringResource(Res.string.track_make_signs_title, f.label.text())) },
            text = { Text(stringResource(Res.string.track_make_signs_note)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmSigns = null
                    working = true
                    scope.launch {
                        val o = container.makeSigns(f)
                        results.value = results.value + ("${f.check}:${f.item.id}" to outcome(o, made = true))
                        if (o.refused.isEmpty()) done.value = done.value + "${f.check}:${f.item.id}"
                        working = false
                    }
                }) { Text(pluralStringResource(Res.plurals.track_make_files, files, files)) }
            },
            dismissButton = { TextButton(onClick = { confirmSigns = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
    var removing by remember { mutableStateOf(false) }
    var removedNote by remember { mutableStateOf<String?>(null) }
    if (showChanges) NitrateDialog(
        onDismissRequest = { showChanges = false },
        title = { Text(stringResource(Res.string.track_changes)) },
        text = {
            val list = changes
            when {
                list == null -> CircularProgressIndicator()
                list.isEmpty() -> Text(stringResource(Res.string.track_changes_empty))
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Made tracks the Companion flags (copies, duplicates, files gone): removed together.
                    val flagged = list.count { it.first.flagged }
                    if (flagged > 0 || removedNote != null) item(key = "flagged") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            removedNote?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                            if (flagged > 0) {
                                Text(pluralStringResource(Res.plurals.track_changes_flagged, flagged, flagged), color = MaterialTheme.colorScheme.error)
                                Button(enabled = !removing, onClick = {
                                    removing = true
                                    scope.launch {
                                        val (removed, refusal) = container.removeFlaggedTracks()
                                        removedNote = org.jetbrains.compose.resources.getPluralString(Res.plurals.track_changes_removed, removed, removed) + (refusal?.let { " $it" } ?: "")
                                        changes = runCatching { container.trackFixes() }.getOrDefault(emptyList())
                                        removing = false
                                    }
                                }) { Text(pluralStringResource(Res.plurals.track_changes_remove_flagged, flagged, flagged)) }
                            }
                        }
                    }
                    items(list, key = { it.first.id }) { (fix, name) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(name.text(), style = MaterialTheme.typography.bodyLarge)
                                Text(stringResource(Res.string.track_change_line, trackFixSummary(fix), fix.user), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (fix.flagged) Text(fix.knownProblems.map { stringResource(trackProblemWords(it)) }.joinToString(" "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                            }
                            if (!fix.undone) TextButton(onClick = {
                                scope.launch {
                                    runCatching { container.undoTrackFix(fix.id) }
                                        .onFailure { e -> error = e.said() }
                                    changes = runCatching { container.trackFixes() }.getOrDefault(emptyList())
                                }
                            }) { Text(stringResource(Res.string.track_change_undo)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showChanges = false }) { Text(stringResource(Res.string.close)) } },
    )
    merging?.let { f ->
        NitrateDialog(
            onDismissRequest = { merging = null },
            title = { Text(pluralStringResource(Res.plurals.library_health_merge_title, f.related.size + 1, f.related.size + 1)) },
            text = { Text(pluralStringResource(Res.plurals.library_health_merge_text, f.related.size + 1, f.item.name, f.related.size + 1)) },
            confirmButton = {
                TextButton(onClick = {
                    merging = null
                    scope.launch {
                        runCatching { container.applyHealthFix(f, HealthFix.MERGE) }
                            .onSuccess { done.value = done.value + "${f.check}:${f.item.id}" }
                            .onFailure { e -> error = e.said() }
                    }
                }) { Text(stringResource(Res.string.library_health_merge)) }
            },
            dismissButton = { TextButton(onClick = { merging = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/** What a change to files did, in the app's words ("Signs and songs track made · 42 lines"). */
@Composable
private fun trackFixSummary(fix: dev.nitrate.core.diagnostics.TrackFix): String {
    val what = when (fix.kind) {
        "tags" -> pluralStringResource(Res.plurals.track_change_tags, fix.changes.size, fix.changes.size)
        dev.nitrate.core.diagnostics.TrackFixes.SIGNS -> pluralStringResource(Res.plurals.track_change_signs, fix.lines, fix.lines)
        dev.nitrate.core.diagnostics.TrackFixes.STYLED -> pluralStringResource(Res.plurals.track_change_styled, fix.lines, fix.lines)
        dev.nitrate.core.diagnostics.TrackFixes.FORCED -> pluralStringResource(Res.plurals.track_change_forced, fix.lines, fix.lines)
        else -> pluralStringResource(Res.plurals.track_change_foreign, fix.lines, fix.lines)
    }
    return if (fix.undone) stringResource(Res.string.track_change_undone, what) else what
}

private fun trackProblemWords(problem: dev.nitrate.core.diagnostics.TrackProblem): org.jetbrains.compose.resources.StringResource = when (problem) {
    dev.nitrate.core.diagnostics.TrackProblem.GONE -> Res.string.track_problem_gone
    dev.nitrate.core.diagnostics.TrackProblem.COPY -> Res.string.track_problem_copy
    dev.nitrate.core.diagnostics.TrackProblem.DUPLICATE -> Res.string.track_problem_duplicate
}
