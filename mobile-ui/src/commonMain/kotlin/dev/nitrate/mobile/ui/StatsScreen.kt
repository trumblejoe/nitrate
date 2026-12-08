package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.stats_screen_past_group
import dev.nitrate.mobile.ui.res.stats_screen_unknown_show
import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.stats.Tally
import dev.nitrate.core.stats.WatchStats
import dev.nitrate.core.stats.WatchStatsBuilder
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.stats_screen_by_group
import dev.nitrate.mobile.ui.res.stats_screen_episodes_of_shows
import dev.nitrate.mobile.ui.res.stats_screen_episodes_time
import dev.nitrate.mobile.ui.res.stats_screen_films
import dev.nitrate.mobile.ui.res.stats_screen_films_and_episodes
import dev.nitrate.mobile.ui.res.stats_screen_from_diary
import dev.nitrate.mobile.ui.res.stats_screen_from_history
import dev.nitrate.mobile.ui.res.stats_screen_history_failed
import dev.nitrate.mobile.ui.res.stats_screen_month_apr
import dev.nitrate.mobile.ui.res.stats_screen_month_aug
import dev.nitrate.mobile.ui.res.stats_screen_month_by_month
import dev.nitrate.mobile.ui.res.stats_screen_month_dec
import dev.nitrate.mobile.ui.res.stats_screen_month_feb
import dev.nitrate.mobile.ui.res.stats_screen_month_jan
import dev.nitrate.mobile.ui.res.stats_screen_month_jul
import dev.nitrate.mobile.ui.res.stats_screen_month_jun
import dev.nitrate.mobile.ui.res.stats_screen_month_mar
import dev.nitrate.mobile.ui.res.stats_screen_month_may
import dev.nitrate.mobile.ui.res.stats_screen_month_nov
import dev.nitrate.mobile.ui.res.stats_screen_month_oct
import dev.nitrate.mobile.ui.res.stats_screen_month_sep
import dev.nitrate.mobile.ui.res.stats_screen_plays
import dev.nitrate.mobile.ui.res.stats_screen_songs
import dev.nitrate.mobile.ui.res.stats_screen_times
import dev.nitrate.mobile.ui.res.stats_screen_top_artists
import dev.nitrate.mobile.ui.res.stats_screen_top_genres
import dev.nitrate.mobile.ui.res.stats_screen_top_shows
import dev.nitrate.mobile.ui.res.stats_screen_watched_again
import dev.nitrate.mobile.ui.res.stats_screen_watched_time
import dev.nitrate.mobile.ui.res.stats_screen_watching
import dev.nitrate.mobile.ui.res.stats_screen_with_groups
import dev.nitrate.mobile.ui.res.stats_screen_your_watching
import dev.nitrate.mobile.ui.res.stats_screen_your_year
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.stats_screen_all_time
import dev.nitrate.mobile.ui.res.stats_screen_back
import dev.nitrate.mobile.ui.res.stats_screen_calculating
import dev.nitrate.mobile.ui.res.stats_screen_nothing_finished
import dev.nitrate.mobile.ui.res.stats_screen_screen_time
import dev.nitrate.mobile.ui.res.stats_screen_with_watch_groups

private val MONTHS = listOf(
    Res.string.stats_screen_month_jan, Res.string.stats_screen_month_feb, Res.string.stats_screen_month_mar, Res.string.stats_screen_month_apr, Res.string.stats_screen_month_may, Res.string.stats_screen_month_jun,
    Res.string.stats_screen_month_jul, Res.string.stats_screen_month_aug, Res.string.stats_screen_month_sep, Res.string.stats_screen_month_oct, Res.string.stats_screen_month_nov, Res.string.stats_screen_month_dec,
)

/** "Your year": what you watched and listened to, from your server's record. */
@Composable
fun StatsScreen(actions: AppActions) {
    // With the watch diary (Companion plugin), every watch counts on its own date.
    var fromDiary by remember { mutableStateOf<Long?>(null) }
    // The server's record and the diary (whose entries say which were watched with a group).
    val history by produceState<Result<Pair<List<MediaItem>, List<dev.nitrate.core.diary.DiaryEntry>?>>?>(null) {
        value = runCatching {
            val record = actions.server.watchHistory()
            val diary = if (actions.server.companion()?.features?.contains(dev.nitrate.core.diary.Diary.FEATURE) == true) runCatching { actions.server.diary() }.getOrNull() else null
            fromDiary = diary?.minOfOrNull { it.watchedAtMs }
            record to diary?.takeIf { it.isNotEmpty() }
        }
    }
    val offset = remember { dev.nitrate.mobile.platform.timeZoneOffsetMs() }
    val groupsInfo by actions.container.partners.collectAsState()
    val loaded = history?.getOrNull()
    // Years with any watching, the user's own or with groups.
    val list = remember(loaded) { loaded?.let { (record, diary) -> if (diary == null) record else dev.nitrate.core.diary.Diary.asHistory(diary, record) } }
    val years = remember(list) { list?.let { WatchStatsBuilder.years(it, offset) }.orEmpty() }
    var year by remember(years) { mutableStateOf(years.firstOrNull()) }
    val groupNames = groupsInfo?.groups.orEmpty().associate { it.id to dev.nitrate.core.partners.WithChip.nameOf(it).text() }
    val split = remember(loaded, year, groupNames) {
        loaded?.let { (record, diary) ->
            dev.nitrate.core.stats.SplitStatsBuilder.build(diary, record, year, offset) { id -> groupNames[id] }
        }
    }
    val stats = split?.own
    // Real watch time (Companion `watching`): every sitting, pauses left out.
    val sittings by produceState(emptyList<dev.nitrate.core.companion.Sitting>()) {
        value = runCatching { actions.server.sittings(0, dev.nitrate.android.nowMs()) }.getOrDefault(emptyList())
    }
    val watchTime = remember(sittings, year) { dev.nitrate.core.companion.WatchTime.forYear(sittings, year, offset) }

    Column(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).fadingScroll().padding(ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { actions.nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.stats_screen_back)) }
            Text(year?.let { stringResource(Res.string.stats_screen_your_year, it) } ?: stringResource(Res.string.stats_screen_your_watching), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
        }
        when {
            history == null -> Text(stringResource(Res.string.stats_screen_calculating), color = MaterialTheme.colorScheme.onSurfaceVariant)
            history?.isFailure == true -> Text(stringResource(Res.string.stats_screen_history_failed, history?.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error)
            stats == null || (stats.isEmpty && years.isEmpty()) -> Text(stringResource(Res.string.stats_screen_nothing_finished), color = MaterialTheme.colorScheme.onSurfaceVariant)
            else -> {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    years.forEach { y -> FilterChip(selected = year == y, onClick = { year = y }, label = { Text("$y") }) }
                    FilterChip(selected = year == null, onClick = { year = null }, label = { Text(stringResource(Res.string.stats_screen_all_time)) })
                }
                StatsBody(stats)
                split?.takeIf { it.groups.isNotEmpty() || !it.withGroups.isEmpty }?.let { GroupsBody(it) }
                watchTime?.let { w ->
                    Column {
                        Text(stringResource(Res.string.stats_screen_screen_time), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(dev.nitrate.core.companion.WatchTime.line(w).text(), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text(
                    fromDiary?.let { stringResource(Res.string.stats_screen_from_diary, dev.nitrate.mobile.platform.formatDate(it)) } ?: stringResource(Res.string.stats_screen_from_history),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatsBody(s: WatchStats) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigNumber(WatchStatsBuilder.duration(s.watchMinutes).text(), stringResource(Res.string.stats_screen_watching), Modifier.weight(1f))
        BigNumber("${s.films}", pluralStringResource(Res.plurals.stats_screen_films, s.films), Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigNumber("${s.episodes}", pluralStringResource(Res.plurals.stats_screen_episodes_of_shows, s.shows, s.shows), Modifier.weight(1f))
        BigNumber("${s.songs}", pluralStringResource(Res.plurals.stats_screen_songs, s.songs), Modifier.weight(1f))
    }
    if (s.byMonth.any { it > 0 }) Months(s.byMonth)
    Tallies(stringResource(Res.string.stats_screen_top_shows), s.topShows) { pluralStringResource(Res.plurals.stats_screen_episodes_time, it.count, it.count, WatchStatsBuilder.duration(it.minutes).text()) }
    Tallies(stringResource(Res.string.stats_screen_top_genres), s.topGenres) { WatchStatsBuilder.duration(it.minutes).text() }
    Tallies(stringResource(Res.string.stats_screen_watched_again), s.rewatched) { pluralStringResource(Res.plurals.stats_screen_times, it.count, it.count) }
    Tallies(stringResource(Res.string.stats_screen_top_artists), s.topArtists) { pluralStringResource(Res.plurals.stats_screen_plays, it.count, it.count) }
}

/** Watching with groups, kept apart from the user's own: the total, then each group's share. */
@Composable
private fun GroupsBody(s: dev.nitrate.core.stats.SplitStats) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(Res.string.stats_screen_with_watch_groups), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigNumber(WatchStatsBuilder.duration(s.withGroups.watchMinutes).text(), stringResource(Res.string.stats_screen_with_groups), Modifier.weight(1f))
            BigNumber("${s.withGroups.films + s.withGroups.episodes}", stringResource(Res.string.stats_screen_films_and_episodes), Modifier.weight(1f))
        }
        Tallies(stringResource(Res.string.stats_screen_by_group), s.groups.map { Tally(it.name ?: stringResource(Res.string.stats_screen_past_group), it.count, it.minutes, it.groupId) }) { stringResource(Res.string.stats_screen_watched_time, it.count, WatchStatsBuilder.duration(it.minutes).text()) }
    }
}

@Composable
private fun BigNumber(value: String, label: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp)) {
        Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, color = accentColor())
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Months(months: List<Int>) {
    val most = (months.maxOrNull() ?: 0).coerceAtLeast(1)
    Column {
        SectionLabel(stringResource(Res.string.stats_screen_month_by_month))
        Row(Modifier.fillMaxWidth().height(110.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            months.forEachIndexed { i, n ->
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Box(
                        Modifier.fillMaxWidth().fillMaxHeight(0.8f * n / most + 0.02f).clip(RoundedCornerShape(6.dp))
                            .background(if (n > 0) accentColor() else Color.White.copy(alpha = 0.08f)),
                    )
                    Text(stringResource(MONTHS[i]), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun Tallies(title: String, items: List<Tally>, detail: @Composable (Tally) -> String) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionLabel(title)
        items.forEachIndexed { i, t ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = accentColor(), modifier = Modifier.padding(end = 14.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.name ?: stringResource(Res.string.stats_screen_unknown_show), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(detail(t), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) =
    Text(text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 6.dp))
