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
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.stats.ServerStats
import dev.nitrate.core.stats.StatsOrder
import dev.nitrate.core.stats.StatsPeriod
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
import dev.nitrate.showviews.TimeBars
import dev.nitrate.showviews.WeekGrid
import kotlinx.coroutines.CancellationException
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private const val DAY_MS = 86_400_000L

/**
 * Settings → Tools → Server stats (admins, Companion feature `serverstats`): what the whole server
 * watched, as totals: never who, nor a title only one person watched. A tap on a bar reads its
 * time; a title opens its page.
 */
@Composable
fun ServerStatsScreen(actions: AppActions) {
    val container = actions.container
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(ServerStats.FEATURE) == true
    var period by rememberSaveable { mutableStateOf(container.lastServerStats?.first ?: StatsPeriod.MONTH) }
    var order by rememberSaveable { mutableStateOf(StatsOrder.TIME) }
    var shown by remember { mutableStateOf(container.lastServerStats) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    LaunchedEffect(available, period, tries) {
        if (!available) return@LaunchedEffect
        error = null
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
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatsPeriod.entries.forEach { p -> FilterChip(period == p, { period = p }, label = { Text(p.label.text()) }) }
                }
                if (shown == null && error == null) Text(stringResource(Res.string.server_stats_reading), color = quiet)
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { tries++ }) { Text(stringResource(Res.string.server_stats_try_again)) }
                }
            }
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
                Modifier.fillMaxWidth().then(if (id == null) Modifier else Modifier.pressable({ actions.nav.navigate(DetailsRoute(id)) })).padding(horizontal = ScreenPadding, vertical = 8.dp),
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
