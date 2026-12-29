package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.companion_required
import dev.nitrate.mobile.ui.res.server_stats_title
import dev.nitrate.mobile.ui.res.server_stats_intro
import dev.nitrate.mobile.ui.res.server_stats_reading
import dev.nitrate.mobile.ui.res.server_stats_failed
import dev.nitrate.mobile.ui.res.server_stats_try_again
import dev.nitrate.mobile.ui.res.server_stats_none_yet
import dev.nitrate.mobile.ui.res.server_stats_none
import dev.nitrate.mobile.ui.res.server_stats_watched
import dev.nitrate.mobile.ui.res.server_stats_viewings
import dev.nitrate.mobile.ui.res.server_stats_active
import dev.nitrate.mobile.ui.res.server_stats_at_once
import dev.nitrate.mobile.ui.res.server_stats_at_once_on
import dev.nitrate.mobile.ui.res.server_stats_over_time
import dev.nitrate.mobile.ui.res.server_stats_when
import dev.nitrate.mobile.ui.res.server_stats_when_detail
import dev.nitrate.mobile.ui.res.server_stats_most_watched
import dev.nitrate.mobile.ui.res.server_stats_no_titles
import dev.nitrate.mobile.ui.res.server_stats_note
import dev.nitrate.mobile.ui.res.playback_stats_reading
import dev.nitrate.mobile.ui.res.playback_stats_none_yet
import dev.nitrate.mobile.ui.res.playback_stats_none
import dev.nitrate.mobile.ui.res.playback_stats_as_is
import dev.nitrate.mobile.ui.res.playback_stats_at_once
import dev.nitrate.mobile.ui.res.playback_stats_at_once_on
import dev.nitrate.mobile.ui.res.playback_stats_all
import dev.nitrate.mobile.ui.res.playback_stats_all_detail
import dev.nitrate.mobile.ui.res.playback_stats_reasons
import dev.nitrate.mobile.ui.res.playback_stats_reasons_detail
import dev.nitrate.mobile.ui.res.playback_stats_no_reasons
import dev.nitrate.mobile.ui.res.playback_stats_apps
import dev.nitrate.mobile.ui.res.playback_stats_video
import dev.nitrate.mobile.ui.res.playback_stats_audio
import dev.nitrate.mobile.ui.res.playback_stats_key_as_is
import dev.nitrate.mobile.ui.res.playback_stats_key_light
import dev.nitrate.mobile.ui.res.playback_stats_key_heavy
import dev.nitrate.mobile.ui.res.playback_stats_key_converted
import dev.nitrate.mobile.ui.res.playback_stats_note
import dev.nitrate.mobile.ui.res.playback_stats_played
import dev.nitrate.mobile.ui.res.library_use_libraries
import dev.nitrate.mobile.ui.res.library_use_libraries_detail
import dev.nitrate.mobile.ui.res.library_use_free_space
import dev.nitrate.mobile.ui.res.library_use_additions
import dev.nitrate.mobile.ui.res.library_use_additions_detail
import dev.nitrate.mobile.ui.res.library_use_no_additions
import dev.nitrate.mobile.ui.res.library_use_genres
import dev.nitrate.mobile.ui.res.library_use_genres_detail
import dev.nitrate.mobile.ui.res.library_use_stopped
import dev.nitrate.mobile.ui.res.library_use_stopped_detail
import dev.nitrate.mobile.ui.res.library_use_no_stopped
import dev.nitrate.mobile.ui.res.library_use_key_recent
import dev.nitrate.mobile.ui.res.library_use_key_earlier
import dev.nitrate.mobile.ui.res.library_use_key_never
import dev.nitrate.mobile.ui.res.library_use_key_soon
import dev.nitrate.mobile.ui.res.library_use_key_later
import dev.nitrate.mobile.ui.res.library_use_key_not_yet
import dev.nitrate.mobile.ui.res.library_use_reading
import dev.nitrate.mobile.ui.res.library_use_none
import dev.nitrate.showviews.TimeBars
import dev.nitrate.showviews.UseBar
import dev.nitrate.showviews.UseKey
import dev.nitrate.showviews.WeekGrid
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val DAY_MS = 86_400_000L

/**
 * Settings → Tools → Server stats (admins, Companion feature `serverstats`): what the whole server
 * watched, as totals: never who, nor a title only one person watched. A tap on a bar reads its
 * time; a title opens its page. Its other part, Library use (feature `libraryuse`), is how much of
 * the libraries gets watched; its third, Playback (`playbackstats`), is what the server had to do to
 * play everything.
 */
@Composable
fun ServerStatsScreen(actions: AppActions) {
    val container = actions.container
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
    LaunchedEffect(available, part, period, tries) {
        if (!available) return@LaunchedEffect
        error = null
        if (part == StatsPart.LIBRARY) {
            runCatching { container.libraryUse() }
                .onSuccess { use = it }
                .onFailure { if (it is CancellationException) throw it; error = getString(Res.string.server_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
            return@LaunchedEffect
        }
        if (part == StatsPart.PLAYBACK) {
            if (played?.first != period) played = null
            runCatching { container.playbackStats(period) }
                .onSuccess { played = period to it }
                .onFailure { if (it is CancellationException) throw it; error = getString(Res.string.server_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
            return@LaunchedEffect
        }
        // What was read last stays while the same period is read again.
        if (shown?.first != period) shown = null
        runCatching { container.serverStats(period) }
            .onSuccess { shown = period to it }
            .onFailure { if (it is CancellationException) throw it; error = getString(Res.string.server_stats_failed, it.said() ?: it::class.simpleName.orEmpty()) }
    }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    LazyColumn(Modifier.fillMaxSize()) {
        item("head") {
            Part {
                Text(stringResource(Res.string.server_stats_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (!available) {
                    Text(stringResource(Res.string.companion_required), color = quiet)
                    return@Part
                }
                Text(stringResource(Res.string.server_stats_intro), style = MaterialTheme.typography.bodySmall, color = quiet)
                if (parts.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    parts.forEach { p -> FilterChip(part == p, { chosenPart = p }, label = { Text(p.label.text()) }) }
                }
                if (part != StatsPart.LIBRARY) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatsPeriod.entries.forEach { p -> FilterChip(period == p, { period = p }, label = { Text(p.label.text()) }) }
                }
                val reading = when (part) {
                    StatsPart.VIEWING -> Res.string.server_stats_reading.takeIf { shown == null }
                    StatsPart.LIBRARY -> Res.string.library_use_reading.takeIf { use == null }
                    StatsPart.PLAYBACK -> Res.string.playback_stats_reading.takeIf { played == null }
                }
                if (error == null && reading != null) Text(stringResource(reading), color = quiet)
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { tries++ }) { Text(stringResource(Res.string.server_stats_try_again)) }
                }
            }
        }
        if (part == StatsPart.LIBRARY) {
            use?.let {
                libraryUse(
                    it, genreOrder, { o -> genreOrder = o }, onOpen = { id -> actions.nav.openDetails(DetailsRoute(id)) },
                    onFreeSpace = { actions.nav.navigate(FreeSpaceRoute) }.takeIf { companion?.features?.contains(SpaceOverview.FEATURE) == true },
                )
            }
            return@LazyColumn
        }
        if (part == StatsPart.PLAYBACK) {
            played?.let { playbackStats(it.second) }
            return@LazyColumn
        }
        val (of, s) = shown?.takeIf { available } ?: return@LazyColumn
        if (s.viewings == 0) {
            item("none") { Part { Text(stringResource(if (s.recordedSinceMs == null) Res.string.server_stats_none_yet else Res.string.server_stats_none)) } }
            return@LazyColumn
        }
        item("totals") {
            Part {
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big(ServerStats.time(s.watchedMs).text(), stringResource(Res.string.server_stats_watched), Modifier.weight(1f))
                    Big("${s.viewings}", pluralStringResource(Res.plurals.server_stats_viewings, s.viewings), Modifier.weight(1f))
                }
                Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Big("${s.people}", pluralStringResource(Res.plurals.server_stats_active, s.people), Modifier.weight(1f))
                    Big("${s.mostAtOnce}", s.mostAtOnceDay?.let { stringResource(Res.string.server_stats_at_once_on, AirDates.short(it * DAY_MS).text()) } ?: stringResource(Res.string.server_stats_at_once), Modifier.weight(1f))
                }
                s.change(of)?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = quiet) }
            }
        }
        item("bars") {
            val bars = remember(s, of) { s.bars(of) }
            // Opens on the tallest: the one most asked about.
            var chosen by remember(bars) { mutableIntStateOf(bars.indices.maxByOrNull { bars[it].watchedMs } ?: 0) }
            Part {
                Heading(stringResource(Res.string.server_stats_over_time))
                Text(bars[chosen].said.text(), style = MaterialTheme.typography.bodyMedium, color = quiet)
                TimeBars(bars, chosen, accentColor(), quiet.copy(alpha = 0.3f), MaterialTheme.typography.labelSmall.copy(color = quiet)) { chosen = it }
            }
        }
        item("when") {
            Part {
                Heading(stringResource(Res.string.server_stats_when))
                s.busiest?.let { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = quiet) }
                WeekGrid(s.averageWeek, accentColor(), quiet.copy(alpha = 0.12f), MaterialTheme.typography.labelSmall.copy(color = quiet), names = 34.dp)
                Text(stringResource(Res.string.server_stats_when_detail), style = MaterialTheme.typography.bodySmall, color = quiet)
            }
        }
        item("titles") {
            Part {
                Heading(stringResource(Res.string.server_stats_most_watched))
                if (s.titles.isEmpty()) Text(stringResource(Res.string.server_stats_no_titles), color = quiet)
                else Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatsOrder.entries.forEach { o -> FilterChip(order == o, { order = o }, label = { Text(o.label.text()) }) }
                }
            }
        }
        itemsIndexed(s.top(order)) { i, t ->
            val id = t.id
            Row(
                Modifier.fillMaxWidth().then(if (id == null) Modifier else Modifier.pressable({ actions.nav.openDetails(DetailsRoute(id)) })).padding(horizontal = ScreenPadding, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("${i + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black)
                Column(Modifier.weight(1f)) {
                    Text(t.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(t.detail.text(), style = MaterialTheme.typography.bodySmall, color = quiet)
                }
            }
        }
        s.recordedSinceMs?.let { since ->
            item("note") { Part { Text(stringResource(Res.string.server_stats_note, AirDates.full(since).text()), style = MaterialTheme.typography.bodySmall, color = quiet) } }
        }
    }
}

/** How much of each library gets watched, what became of new titles, the genres, and the shows people stopped watching. */
private fun LazyListScope.libraryUse(u: LibraryUse, order: GenreOrder, onOrder: (GenreOrder) -> Unit, onOpen: (String) -> Unit, onFreeSpace: (() -> Unit)?) {
    if (u.libraries.isEmpty()) {
        item("use/none") { Part { Text(stringResource(Res.string.library_use_none)) } }
        return
    }
    val watched = listOf(Res.string.library_use_key_recent, Res.string.library_use_key_earlier, Res.string.library_use_key_never)
    item("use/libraries") {
        Part {
            UseHead(stringResource(Res.string.library_use_libraries), stringResource(Res.string.library_use_libraries_detail), watched)
            u.libraries.forEach { Use(it.name, it.size.text(), it.said.text(), it) }
            onFreeSpace?.let { OutlinedButton(onClick = it) { Text(stringResource(Res.string.library_use_free_space)) } }
        }
    }
    item("use/additions") {
        Part {
            val since = u.addedSinceMs
            if (u.additions.isEmpty() || since == null) UseHead(stringResource(Res.string.library_use_additions), stringResource(Res.string.library_use_no_additions), emptyList())
            else {
                UseHead(
                    stringResource(Res.string.library_use_additions), stringResource(Res.string.library_use_additions_detail, AirDates.full(since).text()),
                    listOf(Res.string.library_use_key_soon, Res.string.library_use_key_later, Res.string.library_use_key_not_yet),
                )
                u.additions.forEach { Use(it.name.text(), null, it.said.text(), it) }
            }
        }
    }
    if (u.genres.isNotEmpty()) item("use/genres") {
        Part {
            UseHead(stringResource(Res.string.library_use_genres), stringResource(Res.string.library_use_genres_detail), watched)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GenreOrder.entries.forEach { o -> FilterChip(order == o, { onOrder(o) }, label = { Text(o.label.text()) }) }
            }
            u.genres(order).forEach { Use(it.name, it.size.text(), it.said.text(), it) }
        }
    }
    item("use/stopped") {
        Part { UseHead(stringResource(Res.string.library_use_stopped), stringResource(if (u.stopped.isEmpty()) Res.string.library_use_no_stopped else Res.string.library_use_stopped_detail), emptyList()) }
    }
    items(u.stopped, key = { "use/stopped/${it.id}" }) { t ->
        Column(Modifier.fillMaxWidth().pressable({ onOpen(t.id) }).padding(horizontal = ScreenPadding, vertical = 8.dp)) {
            Text(t.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(t.detail.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** What the server had to do to play everything, why, and by which app and format. */
private fun LazyListScope.playbackStats(p: PlaybackStats) {
    if (p.plays == 0) {
        item("play/none") { Part { Text(stringResource(if (p.recordedSinceMs == null) Res.string.playback_stats_none_yet else Res.string.playback_stats_none)) } }
        return
    }
    val ways = listOf(Res.string.playback_stats_key_as_is, Res.string.playback_stats_key_light, Res.string.playback_stats_key_heavy)
    item("play/totals") {
        Part {
            Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Big("${p.plays}", pluralStringResource(Res.plurals.playback_stats_played, p.plays), Modifier.weight(1f))
                Big("${p.asIsPercent}%", stringResource(Res.string.playback_stats_as_is), Modifier.weight(1f))
            }
            Big("${p.mostAtOnce}", p.mostAtOnceDay?.let { stringResource(Res.string.playback_stats_at_once_on, AirDates.short(it * DAY_MS).text()) } ?: stringResource(Res.string.playback_stats_at_once), Modifier.fillMaxWidth())
        }
    }
    item("play/all") {
        Part {
            val quiet = MaterialTheme.colorScheme.onSurfaceVariant
            UseHead(stringResource(Res.string.playback_stats_all), stringResource(Res.string.playback_stats_all_detail), ways)
            UseBar(p.all, accentColor(), quiet.copy(alpha = 0.25f), height = 10.dp)
            Text(p.said.text(), style = MaterialTheme.typography.bodySmall, color = quiet)
            p.hardwareSaid?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = quiet) }
        }
    }
    item("play/reasons") {
        Part {
            UseHead(stringResource(Res.string.playback_stats_reasons), stringResource(if (p.reasons.isEmpty()) Res.string.playback_stats_no_reasons else Res.string.playback_stats_reasons_detail), emptyList())
            p.reasons.forEach { r ->
                Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(r.label.text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text("${r.plays}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
    fun lines(key: String, title: StringResource, names: List<StringResource>, of: List<PlayLine>) {
        if (of.isNotEmpty()) item("play/$key") {
            Part {
                UseHead(stringResource(title), null, names)
                of.forEach { Use(it.label.text(), it.count.text(), it.said.text(), it) }
            }
        }
    }
    lines("apps", Res.string.playback_stats_apps, ways, p.apps)
    lines("video", Res.string.playback_stats_video, ways, p.video)
    lines("audio", Res.string.playback_stats_audio, listOf(Res.string.playback_stats_key_as_is, Res.string.playback_stats_key_converted), p.audio)
    p.recordedSinceMs?.let { since ->
        item("play/note") { Part { Text(stringResource(Res.string.playback_stats_note, AirDates.full(since).text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } }
    }
}

@Composable
private fun UseHead(title: String, detail: String?, key: List<StringResource>) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Heading(title)
    detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = quiet) }
    if (key.isNotEmpty()) UseKey(key.map { stringResource(it) }, accentColor(), quiet.copy(alpha = 0.25f), MaterialTheme.typography.labelSmall.copy(color = quiet))
}

/** One library, genre or kind of new title: its name, its bar and the shares in words. */
@Composable
private fun Use(name: String, size: String?, said: String, split: UseSplit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            size?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = quiet) }
        }
        UseBar(split, accentColor(), quiet.copy(alpha = 0.25f), height = 10.dp)
        Text(said, style = MaterialTheme.typography.bodySmall, color = quiet)
    }
}

@Composable
private fun Part(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })

@Composable
private fun Big(value: String, label: String, modifier: Modifier) {
    Column(modifier.fillMaxHeight().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
