package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.stats.ServerStats
import dev.nitrate.core.stats.StatsOrder
import dev.nitrate.core.stats.StatsPeriod
import dev.nitrate.showviews.TimeBars
import dev.nitrate.showviews.WeekGrid
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.theme.OutlinedButton

private const val DAY_MS = 86_400_000L

/**
 * Settings → Tools → Server stats (admins, Companion feature `serverstats`): what the whole server
 * watched, as totals: never who, nor a title only one person watched. ◀ ▶ on the bars reads each
 * one's time; OK on a title opens its page.
 */
@Composable
fun ServerStatsScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val companion by container.companion.collectAsState()
    val available = companion?.features?.contains(ServerStats.FEATURE) == true
    var period by rememberSaveable { mutableStateOf(container.lastServerStats?.first ?: StatsPeriod.MONTH) }
    var order by rememberSaveable { mutableStateOf(StatsOrder.TIME) }
    var shown by remember { mutableStateOf(container.lastServerStats) }
    var error by remember { mutableStateOf<String?>(null) }
    var tries by remember { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    LaunchedEffect(available, period, tries) {
        if (!available) return@LaunchedEffect
        error = null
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatsPeriod.entries.forEachIndexed { i, p ->
                        FilterChip(period == p, { period = p }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier) { Text(p.label.text()) }
                    }
                }
                if (shown == null && error == null) Text(stringResource(R.string.server_stats_reading), color = quiet)
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { tries++ }) { Text(stringResource(R.string.server_stats_try_again)) }
                }
            }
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

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })

/** A part of the page the D-pad can land on (a faint outline shows where), so the page scrolls to it. */
@Composable
private fun Stop(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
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
