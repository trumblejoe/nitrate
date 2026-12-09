package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.stats.Tally
import dev.nitrate.core.stats.WatchStats
import dev.nitrate.core.stats.WatchStatsBuilder
import dev.nitrate.tv.R


/** "Your year" on TV: what you watched and listened to, from your server's record. */
@Composable
fun StatsScreen(server: MediaServer, groups: dev.nitrate.core.partners.PartnersInfo? = null) {
    // With the watch diary (Companion plugin), every watch counts on its own date.
    var fromDiary by remember { mutableStateOf<Long?>(null) }
    // The server's record and the diary (whose entries say which were watched with a group).
    val history by produceState<Result<Pair<List<MediaItem>, List<dev.nitrate.core.diary.DiaryEntry>?>>?>(null) {
        value = runCatching {
            val record = server.watchHistory()
            val diary = if (server.companion()?.features?.contains(dev.nitrate.core.diary.Diary.FEATURE) == true) runCatching { server.diary() }.getOrNull() else null
            fromDiary = diary?.minOfOrNull { it.watchedAtMs }
            record to diary?.takeIf { it.isNotEmpty() }
        }
    }
    val offset = remember { java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong() }
    val loaded = history?.getOrNull()
    // Years with any watching, the user's own or with groups.
    val list = remember(loaded) { loaded?.let { (record, diary) -> if (diary == null) record else dev.nitrate.core.diary.Diary.asHistory(diary, record) } }
    val years = remember(list) { list?.let { WatchStatsBuilder.years(it, offset) }.orEmpty() }
    var year by remember(years) { mutableStateOf(years.firstOrNull()) }
    val groupNames = groups?.groups.orEmpty().associate { it.id to dev.nitrate.core.partners.WithChip.nameOf(it).text() }
    val split = remember(loaded, year, groupNames) {
        loaded?.let { (record, diary) ->
            dev.nitrate.core.stats.SplitStatsBuilder.build(diary, record, year, offset) { id -> groupNames[id] }
        }
    }
    val stats = split?.own
    // Real watch time (Companion `watching`): every sitting, pauses left out.
    val sittings by produceState(emptyList<dev.nitrate.core.companion.Sitting>()) {
        value = runCatching { server.sittings(0, System.currentTimeMillis()) }.getOrDefault(emptyList())
    }
    val watchTime = remember(sittings, year) { dev.nitrate.core.companion.WatchTime.forYear(sittings, year, offset) }
    val first = remember { FocusRequester() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Text(year?.let { stringResource(R.string.stats_screen_title_year, "$it") } ?: stringResource(R.string.stats_screen_title), style = MaterialTheme.typography.displaySmall) }
        when {
            history == null -> item { Text(stringResource(R.string.stats_screen_calculating), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            history?.isFailure == true -> item { Text(stringResource(R.string.stats_screen_read_failed, history?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error) }
            stats == null || years.isEmpty() -> item { Text(stringResource(R.string.stats_screen_empty), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            else -> {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(years.size) { i ->
                            val y = years[i]
                            FilterChip(selected = year == y, onClick = { year = y }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text("$y") }
                        }
                        item { FilterChip(selected = year == null, onClick = { year = null }) { Text(stringResource(R.string.stats_screen_all_time)) } }
                    }
                    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
                }
                // Each part is a stop for the D-pad, so ▼ walks down the page and it scrolls.
                item { Stop { Totals(stats) } }
                watchTime?.let { w ->
                    item {
                        Stop {
                            Column {
                                Text(stringResource(R.string.stats_screen_screen_time), style = MaterialTheme.typography.titleLarge)
                                Text(dev.nitrate.core.companion.WatchTime.line(w).text(), style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                if (stats.byMonth.any { it > 0 }) item { Stop { Months(stats.byMonth) } }
                if (listOf(stats.topShows, stats.topGenres, stats.rewatched, stats.topArtists).any { it.isNotEmpty() }) item { Stop { Tops(stats) } }
                // Watching with groups, kept apart from the user's own.
                split?.takeIf { it.groups.isNotEmpty() || !it.withGroups.isEmpty }?.let { s ->
                    item {
                        Stop {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.stats_screen_with_groups), style = MaterialTheme.typography.titleLarge)
                                Text(
                                    stringResource(R.string.stats_screen_with_groups_line, WatchStatsBuilder.duration(s.withGroups.watchMinutes).text(), s.withGroups.films + s.withGroups.episodes),
                                    style = MaterialTheme.typography.bodyLarge,
                                )
                                s.groups.forEach { g -> Text(stringResource(R.string.stats_screen_group_line, g.name ?: stringResource(R.string.stats_screen_past_group), g.count, WatchStatsBuilder.duration(g.minutes).text()), style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }
                }
                item {
                    Stop { Text(
                        fromDiary?.let { stringResource(R.string.stats_screen_from_diary, java.text.DateFormat.getDateInstance().format(java.util.Date(it))) }
                        ?: stringResource(R.string.stats_screen_from_server),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) }
                }
            }
        }
    }
}

/** A part of the page the D-pad can land on (a faint outline shows where), so the page scrolls to it. */
@Composable
private fun Stop(content: @Composable () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth()
            .onFocusChanged { focused = it.isFocused }
            .semantics(mergeDescendants = true) {}
            .focusable()
            .border(2.dp, if (focused) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else Color.Transparent, androidx.tv.material3.MaterialTheme.shapes.large)
            .padding(12.dp),
    ) { content() }
}

@Composable
private fun Totals(s: WatchStats) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Big(WatchStatsBuilder.duration(s.watchMinutes).text(), stringResource(R.string.stats_screen_watching), Modifier.weight(1f))
        Big("${s.films}", pluralStringResource(R.plurals.stats_screen_films, s.films), Modifier.weight(1f))
        Big("${s.episodes}", pluralStringResource(R.plurals.stats_screen_episodes_of_shows, s.shows, s.shows), Modifier.weight(1f))
        Big("${s.songs}", pluralStringResource(R.plurals.stats_screen_songs, s.songs), Modifier.weight(1f))
    }
}

@Composable
private fun Tops(s: WatchStats) {
    val res = LocalContext.current.resources
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Tallies(stringResource(R.string.stats_screen_top_shows), s.topShows, Modifier.weight(1f)) { res.getQuantityString(R.plurals.stats_screen_top_show_detail, it.count, it.count, WatchStatsBuilder.duration(it.minutes).text()) }
        Tallies(stringResource(R.string.stats_screen_top_genres), s.topGenres, Modifier.weight(1f)) { WatchStatsBuilder.duration(it.minutes).text() }
        Tallies(stringResource(R.string.stats_screen_watched_again), s.rewatched, Modifier.weight(1f)) { res.getQuantityString(R.plurals.stats_screen_watched_again_detail, it.count, it.count) }
        Tallies(stringResource(R.string.stats_screen_top_artists), s.topArtists, Modifier.weight(1f)) { res.getQuantityString(R.plurals.stats_screen_top_artist_detail, it.count, it.count) }
    }
}

@Composable
private fun Big(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceVariant).padding(20.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Months(months: List<Int>) {
    val most = (months.maxOrNull() ?: 0).coerceAtLeast(1)
    val monthNames = stringArrayResource(R.array.stats_screen_months)
    Column {
        Text(stringResource(R.string.stats_screen_month_by_month), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 10.dp))
        Row(Modifier.fillMaxWidth(0.7f).height(110.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
            months.forEachIndexed { i, n ->
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight(0.8f * n / most + 0.02f).clip(androidx.tv.material3.MaterialTheme.shapes.small)
                        .background(if (n > 0) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.08f)))
                    Text(monthNames[i], style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun Tallies(title: String, items: List<Tally>, modifier: Modifier, detail: @Composable (Tally) -> String) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (items.isEmpty()) return@Column
        Text(title, style = MaterialTheme.typography.titleLarge)
        items.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 14.dp))
                Column {
                    Text(t.name ?: stringResource(R.string.stats_screen_unknown_show), style = MaterialTheme.typography.titleMedium, maxLines = 1)
                    Text(detail(t), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
