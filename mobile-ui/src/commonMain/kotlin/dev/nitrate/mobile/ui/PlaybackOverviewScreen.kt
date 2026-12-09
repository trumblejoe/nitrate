package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.core.words.code
import dev.nitrate.android.words.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.OverviewEntry
import dev.nitrate.core.playback.OverviewFilter
import dev.nitrate.core.playback.PlaybackOverview
import dev.nitrate.mobile.ui.res.letter_filter_hint
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.playback_overview_all
import dev.nitrate.mobile.ui.res.playback_overview_all_libraries
import dev.nitrate.mobile.ui.res.playback_overview_change_it
import dev.nitrate.mobile.ui.res.playback_overview_done_test_again
import dev.nitrate.mobile.ui.res.playback_overview_dropped
import dev.nitrate.mobile.ui.res.playback_overview_empty
import dev.nitrate.mobile.ui.res.playback_overview_last_test
import dev.nitrate.mobile.ui.res.playback_overview_not_shared
import dev.nitrate.mobile.ui.res.playback_overview_open
import dev.nitrate.mobile.ui.res.playback_overview_played
import dev.nitrate.mobile.ui.res.playback_overview_read_again
import dev.nitrate.mobile.ui.res.playback_overview_read_failed
import dev.nitrate.mobile.ui.res.playback_overview_reading
import dev.nitrate.mobile.ui.res.playback_overview_reading_count
import dev.nitrate.mobile.ui.res.playback_overview_sample_note
import dev.nitrate.mobile.ui.res.playback_overview_see_what_happened
import dev.nitrate.mobile.ui.res.playback_overview_send
import dev.nitrate.mobile.ui.res.playback_overview_send_failed
import dev.nitrate.mobile.ui.res.playback_overview_sending
import dev.nitrate.mobile.ui.res.playback_overview_sent
import dev.nitrate.mobile.ui.res.playback_overview_shared
import dev.nitrate.mobile.ui.res.playback_overview_start
import dev.nitrate.mobile.ui.res.playback_overview_test_again
import dev.nitrate.mobile.ui.res.playback_overview_test_play
import dev.nitrate.mobile.ui.res.playback_overview_test_play_title
import dev.nitrate.mobile.ui.res.playback_overview_test_plays
import dev.nitrate.mobile.ui.res.playback_overview_test_sample
import dev.nitrate.mobile.ui.res.playback_overview_tested
import dev.nitrate.mobile.ui.res.playback_overview_title
import dev.nitrate.mobile.ui.res.playback_overview_what_to_do
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings → Library playback overview: every film and episode the user can see and how each would
 * play on this phone, and why; "Send to server log" saves the list for the server's admin.
 */
@Composable
fun PlaybackOverviewScreen(actions: AppActions) {
    val container = actions.container
    val scope = rememberCoroutineScope()
    val libraries by produceState(emptyList<MediaItem>()) {
        value = runCatching { actions.server.views() }.getOrDefault(emptyList()).filter { it.collection == CollectionKind.MOVIES || it.collection == CollectionKind.TV_SHOWS }
    }
    var libraryId by rememberSaveable { mutableStateOf(container.lastOverview?.first) }
    // Nothing is read until a letter (or All titles) is chosen: a big library is read a part at a time.
    var letter by rememberSaveable { mutableStateOf(container.lastOverview?.let { container.lastOverviewLetter ?: ALL_LETTERS }) }
    var overview by remember { mutableStateOf(container.lastOverview?.second) }
    val tests by container.testPlays.collectAsState()
    LaunchedEffect(Unit) { container.loadTestPlays() }
    // The titles of the test (or sample) that was started, shown together once back here.
    var testing by rememberSaveable { mutableStateOf(emptyList<String>()) }
    var testStarted by rememberSaveable { mutableStateOf(0L) }
    var sample by remember { mutableStateOf<List<OverviewEntry>?>(null) }
    var showTrail by remember { mutableStateOf<dev.nitrate.core.playback.TestPlayResult?>(null) }
    fun startTests(ids: List<String>) {
        if (ids.isEmpty()) return
        testing = ids
        testStarted = dev.nitrate.android.nowMs()
        // Straight to the player: no guards, recaps or Up Next.
        actions.nav.navigate(PlayerRoute(ids.first(), queue = ids.drop(1).joinToString(","), test = true))
    }
    var reading by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var filter by rememberSaveable { mutableStateOf(OverviewFilter.ALL) }
    var detail by remember { mutableStateOf<OverviewEntry?>(null) }
    var sent by remember { mutableStateOf<String?>(null) }
    fun load() {
        error = null
        sent = null
        reading = 0 to 0
        scope.launch {
            val name = libraries.firstOrNull { it.id == libraryId }?.name ?: getString(Res.string.playback_overview_all_libraries)
            runCatching { container.playbackOverview(libraryId, name, { done, total -> reading = done to total }, serverLetter(letter)) }
                .onSuccess { overview = it }
                .onFailure { error = it.said() ?: getString(Res.string.playback_overview_read_failed) }
            reading = null
        }
    }
    LaunchedEffect(libraryId, letter) {
        if (letter == null) return@LaunchedEffect
        if (overview == null || container.lastOverview?.first != libraryId || container.lastOverviewLetter != serverLetter(letter)) load()
    }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.playback_overview_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(libraryId == null, { libraryId = null }, label = { Text(stringResource(Res.string.playback_overview_all)) })
                    libraries.forEach { l -> FilterChip(libraryId == l.id, { libraryId = l.id }, label = { Text(l.name) }) }
                }
                LetterFilter(letter, { letter = it })
                if (letter == null) Text(stringResource(Res.string.letter_filter_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                reading?.let { (done, total) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CircularProgressIndicator(Modifier.padding(4.dp))
                        Text(if (total > 0) stringResource(Res.string.playback_overview_reading_count, done, total) else stringResource(Res.string.playback_overview_reading), style = MaterialTheme.typography.bodySmall)
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
        overview?.takeIf { reading == null && letter != null }?.let { o ->
            item {
                Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(o.settings.map { (k, v) -> "${k.text()}: ${v.text()}" }.joinToString("  ·  "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OverviewFilter.entries.forEach { f -> FilterChip(filter == f, { filter = f }, label = { Text("${f.label.text()} · ${o.count(f)}") }) }
                    }
                    val sending = stringResource(Res.string.playback_overview_sending)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = {
                            sent = sending
                            scope.launch {
                                sent = container.sendPlaybackOverview(o).fold(
                                    { name -> getString(Res.string.playback_overview_sent, name) },
                                    { e -> getString(Res.string.playback_overview_send_failed, (e.said() ?: e::class.simpleName).toString()) },
                                )
                            }
                        }) { Text(stringResource(Res.string.playback_overview_send)) }
                        OutlinedButton(onClick = ::load) { Text(stringResource(Res.string.playback_overview_read_again)) }
                    }
                    OutlinedButton(onClick = { sample = dev.nitrate.core.playback.TestPlay.sample(o.entries) }) { Text(stringResource(Res.string.playback_overview_test_sample)) }
                    // This device's summary goes to the server's admin (Household devices) unless switched off.
                    val share = container.playbackSettings.settings.collectAsState(null).value?.shareWithAdmin ?: true
                    FilterChip(share, { scope.launch { container.playbackSettings.update { it.copy(shareWithAdmin = !share) } } },
                        label = { Text(if (share) stringResource(Res.string.playback_overview_shared) else stringResource(Res.string.playback_overview_not_shared)) })
                    sent?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accentColor()) }
                }
            }
            val shown = o.entries.filter(filter::matches)
            if (shown.isEmpty()) item { Text(stringResource(Res.string.playback_overview_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(ScreenPadding)) }
            items(shown, key = { it.item.id }) { e ->
                Column(Modifier.fillMaxWidth().clickable { detail = e }.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                    Text(e.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(e.prediction.summary.text(), style = MaterialTheme.typography.bodySmall)
                    e.prediction.reasons.firstOrNull()?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2) }
                    tests[e.item.id]?.let { t -> Text(stringResource(Res.string.playback_overview_tested, t.summary.text()), style = MaterialTheme.typography.bodySmall, color = if (t.ok) accentColor() else androidx.compose.ui.graphics.Color(0xFFFFB74D)) }
                }
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
    detail?.let { e ->
        NitrateDialog(
            onDismissRequest = { detail = null },
            title = { Text(e.name) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    e.prediction.rows().forEach { (label, text) -> Text("$label: $text", style = MaterialTheme.typography.bodyMedium) }
                    tests[e.item.id]?.let { t ->
                        Text(stringResource(Res.string.playback_overview_last_test, t.summary), style = MaterialTheme.typography.bodyMedium, color = if (t.ok) accentColor() else androidx.compose.ui.graphics.Color(0xFFFFB74D), modifier = Modifier.padding(top = 6.dp))
                        TextButton(onClick = { detail = null; showTrail = t }) { Text(stringResource(Res.string.playback_overview_see_what_happened)) }
                    }
                    if (dev.nitrate.mobile.platform.canTestPlay) TextButton(onClick = { detail = null; startTests(listOf(e.item.id)) }) { Text(stringResource(Res.string.playback_overview_test_play)) }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null; actions.nav.navigate(DetailsRoute(e.item.id)) }) { Text(stringResource(Res.string.playback_overview_open)) } },
            dismissButton = { TextButton(onClick = { detail = null }) { Text(stringResource(Res.string.close)) } },
        )
    }
    sample?.let { list ->
        NitrateDialog(
            onDismissRequest = { sample = null },
            title = { Text(stringResource(Res.string.playback_overview_test_sample)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        pluralStringResource(Res.plurals.playback_overview_sample_note, list.size, list.size),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    list.forEach { e ->
                        Text(e.source?.let(dev.nitrate.core.playback.TestPlay::describe)?.text() ?: e.name, style = MaterialTheme.typography.bodyMedium)
                        Text("${e.name} · ${e.prediction.delivery.label.text()}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            },
            confirmButton = { if (dev.nitrate.mobile.platform.canTestPlay) TextButton(onClick = { sample = null; startTests(list.map { it.item.id }) }) { Text(stringResource(Res.string.playback_overview_start)) } },
            dismissButton = { TextButton(onClick = { sample = null }) { Text(stringResource(Res.string.close)) } },
        )
    }
    // Back from a test: what each one did.
    val finished = testing.mapNotNull { id -> tests[id]?.takeIf { it.atMs >= testStarted } }
    if (testing.isNotEmpty() && finished.isNotEmpty() && showTrail == null) {
        if (finished.size == 1 && testing.size == 1) LaunchedEffect(finished) { showTrail = finished.single(); testing = emptyList() }
        else NitrateDialog(
            onDismissRequest = { testing = emptyList() },
            title = { Text(stringResource(Res.string.playback_overview_test_plays, finished.size, testing.size)) },
            text = {
                Column(Modifier.heightIn(max = 480.dp).fadingScroll()) {
                    finished.forEach { t ->
                        Column(Modifier.fillMaxWidth().clickable { showTrail = t }.padding(vertical = 6.dp)) {
                            Text(t.name, style = MaterialTheme.typography.titleSmall)
                            Text(t.summary.text(), style = MaterialTheme.typography.bodySmall, color = if (t.ok) accentColor() else androidx.compose.ui.graphics.Color(0xFFFFB74D))
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { testing = emptyList() }) { Text(stringResource(Res.string.close)) } },
        )
    }
    showTrail?.let { t ->
        NitrateDialog(
            onDismissRequest = { showTrail = null },
            title = { Text(stringResource(Res.string.playback_overview_test_play_title, t.name)) },
            text = {
                Column(Modifier.heightIn(max = 520.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(listOf(t.summary.text(), stringResource(Res.string.playback_overview_played, t.playedMs / 1000), pluralStringResource(Res.plurals.playback_overview_dropped, t.droppedFrames, t.droppedFrames)).joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
                    TestQuestionsAndAdvice(container, t) { showTrail = it }
                    t.trail?.let { TrailView(it) }
                }
            },
            confirmButton = { TextButton(onClick = { showTrail = null }) { Text(stringResource(Res.string.close)) } },
            dismissButton = { if (dev.nitrate.mobile.platform.canTestPlay) TextButton(onClick = { val id = t.itemId; showTrail = null; startTests(listOf(id)) }) { Text(stringResource(Res.string.playback_overview_test_again)) } },
        )
    }
}


/**
 * What the app can't see on its own, asked of the user (did the TV switch to HDR, what did the
 * receiver show), then what to do: settings to change (applied at once) and advice.
 */
@Composable
private fun TestQuestionsAndAdvice(container: dev.nitrate.android.AppContainer, t: dev.nitrate.core.playback.TestPlayResult, onChanged: (dev.nitrate.core.playback.TestPlayResult) -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(dev.nitrate.core.playback.PlaybackSettings())
    var applied by remember(t) { mutableStateOf(emptySet<String>()) }
    dev.nitrate.core.playback.TestPlay.questions(t).forEach { q ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
            Text(q.text.text(), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                dev.nitrate.core.playback.Answer.entries.forEach { a ->
                    FilterChip(t.answers[q.id] == a, {
                        val updated = t.copy(answers = t.answers + (q.id to a))
                        onChanged(updated)
                        scope.launch { container.saveTestPlay(updated) }
                    }, label = { Text(a.label.text()) })
                }
            }
        }
    }
    val advice = dev.nitrate.core.playback.TestPlay.advice(t, settings, container.capabilities)
    if (advice.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
        Text(stringResource(Res.string.playback_overview_what_to_do), style = MaterialTheme.typography.titleSmall)
        advice.forEach { a ->
            Text(a.text.text(), style = MaterialTheme.typography.bodyMedium)
            val change = a.change
            if (change != null) {
                val key = (a.changeLabel ?: a.text).code()
                if (key in applied) Text(stringResource(Res.string.playback_overview_done_test_again), style = MaterialTheme.typography.labelMedium, color = accentColor())
                else OutlinedButton(onClick = { scope.launch { container.playbackSettings.update(change::apply); applied = applied + key } }) { Text(a.changeLabel?.text() ?: stringResource(Res.string.playback_overview_change_it)) }
            }
        }
    }
}
