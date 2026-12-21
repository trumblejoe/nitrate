package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.admin.SpaceOverview
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.stats.GenreOrder
import dev.nitrate.core.stats.LibraryUse
import dev.nitrate.core.stats.PlayLine
import dev.nitrate.core.stats.PlaybackStats
import dev.nitrate.core.stats.ServerStats
import dev.nitrate.core.stats.StatsOrder
import dev.nitrate.core.stats.StatsPart
import dev.nitrate.core.stats.StatsPeriod
import dev.nitrate.core.stats.UseSplit
import dev.nitrate.showviews.TimeBars
import dev.nitrate.showviews.UseBar
import dev.nitrate.showviews.UseKey
import dev.nitrate.showviews.WeekGrid
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.theme.OutlinedButton

private const val DAY_MS = 86_400_000L

/**
 * Settings → Tools → Server stats (admins, Companion feature `serverstats`): what the whole server
 * watched, as totals: never who, nor a title only one person watched. ◀ ▶ on the bars reads each
 * one's time; OK on a title opens its page. Its other part, Library use (feature `libraryuse`), is
 * how much of the libraries gets watched; its third, Playback (`playbackstats`), is what the server
 * had to do to play everything.
 */
@Composable
fun ServerStatsScreen(container: AppContainer, onOpen: (String) -> Unit, onFreeSpace: () -> Unit) {
    val context = LocalContext.current
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(ServerStats.FEATURE) == true
    val parts = StatsPart.entries.filter { companion?.features?.contains(it.feature) == true }
    var chosenPart by rememberSaveable { mutableStateOf(StatsPart.VIEWING) }
    val part = chosenPart.takeIf { it in parts } ?: StatsPart.VIEWING
    var played by remember { mutableStateOf(container.lastPlaybackStats) }
    var genreOrder by rememberSaveable { mutableStateOf(GenreOrder.LEAST_WATCHED) }
    var use by remember { mutableStateOf(container.lastLibraryUse) }
    var period by rememberSaveable { mutableStateOf(container.lastServerStats?.first ?: StatsPeriod.MONTH) }
    var order by rememberSaveable { mutableStateOf(StatsOrder.TIME) }
    var shown by remember { mutableStateOf(container.lastServerStats) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    LaunchedEffect(available, part, period, tries) {
        if (!available) return@LaunchedEffect
        error = null
        if (part == StatsPart.LIBRARY) {
            runCatching { container.libraryUse() }
                .onSuccess { use = it }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = context.getString(R.string.server_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
            return@LaunchedEffect
        }
        if (part == StatsPart.PLAYBACK) {
            if (played?.first != period) played = null
            runCatching { container.playbackStats(period) }
                .onSuccess { played = period to it }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = context.getString(R.string.server_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
            return@LaunchedEffect
        }
        // What was read last stays while the same period is read again.
        if (shown?.first != period) shown = null
        runCatching { container.serverStats(period) }
            .onSuccess { shown = period to it }
            .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it; error = context.getString(R.string.server_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
    }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(key = "head") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.server_stats_title), style = MaterialTheme.typography.headlineMedium)
                if (!available) {
                    // Focus has somewhere to be.
                    Text(stringResource(R.string.companion_required), modifier = Modifier.focusRequester(first).focusable())
                    return@Column
                }
                Text(stringResource(R.string.server_stats_intro), color = quiet)
                if (parts.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    parts.forEachIndexed { i, p ->
                        FilterChip(part == p, { chosenPart = p }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text(p.label.text()) }
                    }
                }
                if (part != StatsPart.LIBRARY) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatsPeriod.entries.forEachIndexed { i, p ->
                        FilterChip(period == p, { period = p }, modifier = if (i == 0 && parts.size <= 1) Modifier.focusRequester(first) else Modifier) { Text(p.label.text()) }
                    }
                }
                val reading = when (part) {
                    StatsPart.VIEWING -> R.string.server_stats_reading.takeIf { shown == null }
                    StatsPart.LIBRARY -> R.string.library_use_reading.takeIf { use == null }
                    StatsPart.PLAYBACK -> R.string.playback_stats_reading.takeIf { played == null }
                }
                if (error == null && reading != null) Text(stringResource(reading), color = quiet)
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { tries++ }) { Text(stringResource(R.string.server_stats_try_again)) }
                }
            }
        }
        if (part == StatsPart.LIBRARY) {
            use?.let { libraryUse(it, genreOrder, { o -> genreOrder = o }, onOpen, onFreeSpace.takeIf { companion?.features?.contains(SpaceOverview.FEATURE) == true }) }
            return@LazyColumn
        }
        if (part == StatsPart.PLAYBACK) {
            played?.let { playbackStats(it.second) }
            return@LazyColumn
        }
        val (of, s) = shown?.takeIf { available } ?: return@LazyColumn
        if (s.viewings == 0) {
            item(key = "none") { Text(stringResource(if (s.recordedSinceMs == null) R.string.server_stats_none_yet else R.string.server_stats_none)) }
            return@LazyColumn
        }
        item(key = "totals") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Big(ServerStats.time(s.watchedMs).text(), stringResource(R.string.server_stats_watched), Modifier.weight(1f))
                    Big("${s.viewings}", pluralStringResource(R.plurals.server_stats_viewings, s.viewings), Modifier.weight(1f))
                    Big("${s.people}", pluralStringResource(R.plurals.server_stats_active, s.people), Modifier.weight(1f))
                    Big("${s.mostAtOnce}", s.mostAtOnceDay?.let { stringResource(R.string.server_stats_at_once_on, AirDates.short(it * DAY_MS).text()) } ?: stringResource(R.string.server_stats_at_once), Modifier.weight(1f))
                }
                s.change(of)?.let { Text(it.text(), color = quiet) }
            }
        }
        item(key = "bars") {
            val bars = remember(s, of) { s.bars(of) }
            // Opens on the tallest: the one most asked about.
            var chosen by remember(bars) { mutableIntStateOf(bars.indices.maxByOrNull { bars[it].watchedMs } ?: 0) }
            Stop(
                Modifier.onKeyEvent { e ->
                    val to = when (e.key) { Key.DirectionLeft -> chosen - 1; Key.DirectionRight -> chosen + 1; else -> return@onKeyEvent false }
                    if (to !in bars.indices) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyDown) chosen = to
                    true
                },
            ) {
                Heading(stringResource(R.string.server_stats_over_time))
                Text(bars[chosen].said.text(), color = quiet)
                TimeBars(bars, chosen, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.3f), MaterialTheme.typography.labelMedium.copy(color = quiet), maxTicks = 13)
            }
        }
        item(key = "when") {
            Stop {
                Heading(stringResource(R.string.server_stats_when))
                s.busiest?.let { Text(it.text(), color = quiet) }
                WeekGrid(s.averageWeek, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.12f), MaterialTheme.typography.labelMedium.copy(color = quiet), Modifier.widthIn(max = 760.dp), cell = 18.dp)
                Text(stringResource(R.string.server_stats_when_detail), style = MaterialTheme.typography.bodySmall, color = quiet)
            }
        }
        item(key = "titles") {
            Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Heading(stringResource(R.string.server_stats_most_watched))
                if (s.titles.isEmpty()) Text(stringResource(R.string.server_stats_no_titles), color = quiet)
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatsOrder.entries.forEach { o -> FilterChip(order == o, { order = o }) { Text(o.label.text()) } }
                }
            }
        }
        // By place, not by title: a line keeps focus as the order changes.
        itemsIndexed(s.top(order), key = { i, _ -> "title/$i" }) { i, t ->
            ListItem(
                selected = false,
                onClick = { t.id?.let(onOpen) },
                headlineContent = { Text(t.name, maxLines = 1) },
                supportingContent = { Text(t.detail.text()) },
                leadingContent = { Text("${i + 1}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black) },
                modifier = Modifier.widthIn(max = 860.dp),
            )
        }
        s.recordedSinceMs?.let { since ->
            item(key = "note") {
                Stop { Text(stringResource(R.string.server_stats_note, AirDates.full(since).text()), style = MaterialTheme.typography.bodySmall, color = quiet, modifier = Modifier.widthIn(max = 820.dp)) }
            }
        }
    }
    LaunchedEffect(available) {
        // The list places its first line a frame or more later: asked again until it takes.
        repeat(20) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(50) }
    }
}

/** How much of each library gets watched, what became of new titles, the genres, and the shows people stopped watching. */
private fun LazyListScope.libraryUse(u: LibraryUse, order: GenreOrder, onOrder: (GenreOrder) -> Unit, onOpen: (String) -> Unit, onFreeSpace: (() -> Unit)?) {
    if (u.libraries.isEmpty()) {
        item(key = "use/none") { Text(stringResource(R.string.library_use_none)) }
        return
    }
    val watched = listOf(R.string.library_use_key_recent, R.string.library_use_key_earlier, R.string.library_use_key_never)
    item(key = "use/libraries") { UseHead(stringResource(R.string.library_use_libraries), stringResource(R.string.library_use_libraries_detail), watched) }
    items(u.libraries, key = { "use/library/${it.id ?: it.name}" }) { l -> Use(l.name, l.size.text(), l.said.text(), l) }
    onFreeSpace?.let { item(key = "use/space") { OutlinedButton(onClick = it, modifier = Modifier.padding(horizontal = 12.dp)) { Text(stringResource(R.string.library_use_free_space)) } } }
    item(key = "use/additions") {
        val since = u.addedSinceMs
        if (u.additions.isEmpty() || since == null) Stop { Heading(stringResource(R.string.library_use_additions)); Text(stringResource(R.string.library_use_no_additions), color = MaterialTheme.colorScheme.onSurfaceVariant) }
        else UseHead(
            stringResource(R.string.library_use_additions), stringResource(R.string.library_use_additions_detail, AirDates.full(since).text()),
            listOf(R.string.library_use_key_soon, R.string.library_use_key_later, R.string.library_use_key_not_yet),
        )
    }
    if (u.addedSinceMs != null) items(u.additions, key = { "use/added/${it.kind}" }) { a -> Use(a.name.text(), null, a.said.text(), a) }
    if (u.genres.isNotEmpty()) {
        item(key = "use/genres") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                UseHead(stringResource(R.string.library_use_genres), stringResource(R.string.library_use_genres_detail), watched)
                // Coming down from a line as wide as the page lands on the order chosen, not whichever chip is nearest its middle.
                val chosen = remember { FocusRequester() }
                Row(Modifier.padding(horizontal = 12.dp).focusProperties { onEnter = { chosen.requestFocus() } }.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GenreOrder.entries.forEach { o -> FilterChip(order == o, { onOrder(o) }, modifier = if (order == o) Modifier.focusRequester(chosen) else Modifier) { Text(o.label.text()) } }
                }
            }
        }
        // By place, so a line keeps focus as the order changes.
        itemsIndexed(u.genres(order), key = { i, _ -> "use/genre/$i" }) { _, g -> Use(g.name, g.size.text(), g.said.text(), g) }
    }
    item(key = "use/stopped") {
        val none = u.stopped.isEmpty()
        val body: @Composable () -> Unit = {
            Heading(stringResource(R.string.library_use_stopped))
            Text(stringResource(if (none) R.string.library_use_no_stopped else R.string.library_use_stopped_detail), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 820.dp))
        }
        // With nothing under it to land on, the words are the stop.
        if (none) Stop { body() } else Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { body() }
    }
    items(u.stopped, key = { "use/stopped/${it.id}" }) { t ->
        ListItem(
            selected = false,
            onClick = { onOpen(t.id) },
            headlineContent = { Text(t.name, maxLines = 1) },
            supportingContent = { Text(t.detail.text()) },
            modifier = Modifier.widthIn(max = 860.dp),
        )
    }
}

/** What the server had to do to play everything, why, and by which app and format. */
private fun LazyListScope.playbackStats(p: PlaybackStats) {
    if (p.plays == 0) {
        item(key = "play/none") { Text(stringResource(if (p.recordedSinceMs == null) R.string.playback_stats_none_yet else R.string.playback_stats_none)) }
        return
    }
    val ways = listOf(R.string.playback_stats_key_as_is, R.string.playback_stats_key_light, R.string.playback_stats_key_heavy)
    item(key = "play/totals") {
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Big("${p.plays}", pluralStringResource(R.plurals.playback_stats_played, p.plays), Modifier.weight(1f))
            Big("${p.asIsPercent}%", stringResource(R.string.playback_stats_as_is), Modifier.weight(1f))
            Big("${p.mostAtOnce}", p.mostAtOnceDay?.let { stringResource(R.string.playback_stats_at_once_on, AirDates.short(it * DAY_MS).text()) } ?: stringResource(R.string.playback_stats_at_once), Modifier.weight(1f))
        }
    }
    item(key = "play/all") {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Stop {
            Heading(stringResource(R.string.playback_stats_all))
            Text(stringResource(R.string.playback_stats_all_detail), color = quiet)
            UseKey(ways.map { stringResource(it) }, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f), MaterialTheme.typography.labelMedium.copy(color = quiet))
            UseBar(p.all, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f))
            Text(p.said.text(), color = quiet)
            p.hardwareSaid?.let { Text(it.text(), color = quiet) }
        }
    }
    item(key = "play/reasons") {
        val quiet = MaterialTheme.colorScheme.onSurfaceVariant
        Stop(Modifier.widthIn(max = 860.dp)) {
            Heading(stringResource(R.string.playback_stats_reasons))
            Text(stringResource(if (p.reasons.isEmpty()) R.string.playback_stats_no_reasons else R.string.playback_stats_reasons_detail), color = quiet)
            p.reasons.forEach { r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(r.label.text(), modifier = Modifier.weight(1f))
                    Text("${r.plays}", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    fun lines(key: String, title: Int, names: List<Int>, of: List<PlayLine>) {
        if (of.isEmpty()) return
        item(key = "play/$key") { UseHead(stringResource(title), null, names) }
        itemsIndexed(of, key = { i, _ -> "play/$key/$i" }) { _, l -> Use(l.label.text(), l.count.text(), l.said.text(), l) }
    }
    lines("apps", R.string.playback_stats_apps, ways, p.apps)
    lines("video", R.string.playback_stats_video, ways, p.video)
    lines("audio", R.string.playback_stats_audio, listOf(R.string.playback_stats_key_as_is, R.string.playback_stats_key_converted), p.audio)
    p.recordedSinceMs?.let { since ->
        item(key = "play/note") {
            Stop { Text(stringResource(R.string.playback_stats_note, AirDates.full(since).text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 820.dp)) }
        }
    }
}

@Composable
private fun UseHead(title: String, detail: String?, key: List<Int>) = Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Heading(title)
    detail?.let { Text(it, color = quiet) }
    UseKey(key.map { stringResource(it) }, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f), MaterialTheme.typography.labelMedium.copy(color = quiet))
}

/** One library, genre or kind of new title: its name, its bar and the shares in words. */
@Composable
private fun Use(name: String, size: String?, said: String, split: UseSplit) = Stop(Modifier.widthIn(max = 860.dp)) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, modifier = Modifier.weight(1f))
        size?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = quiet) }
    }
    UseBar(split, MaterialTheme.colorScheme.primary, quiet.copy(alpha = 0.25f))
    Text(said, style = MaterialTheme.typography.bodyMedium, color = quiet)
}

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

/** A part of the page the D-pad can land on (a faint outline shows where), so the page scrolls to it. */
@Composable
internal fun Stop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Column(
        modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .semantics(mergeDescendants = true) {}
            .focusable()
            .border(2.dp, if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.Transparent, MaterialTheme.shapes.large)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable
private fun Big(value: String, label: String, modifier: Modifier) {
    Column(modifier.fillMaxHeight().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceVariant).padding(20.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
