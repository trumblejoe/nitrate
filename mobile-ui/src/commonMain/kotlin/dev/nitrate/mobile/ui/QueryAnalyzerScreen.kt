package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.diagnostics.QueryLog
import dev.nitrate.core.diagnostics.QuerySummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.query_analyzer_clear
import dev.nitrate.mobile.ui.res.query_analyzer_cleared
import dev.nitrate.mobile.ui.res.query_analyzer_copied
import dev.nitrate.mobile.ui.res.query_analyzer_copy
import dev.nitrate.mobile.ui.res.query_analyzer_from
import dev.nitrate.mobile.ui.res.query_analyzer_household_note
import dev.nitrate.mobile.ui.res.query_analyzer_no_response
import dev.nitrate.mobile.ui.res.query_analyzer_not_recording
import dev.nitrate.mobile.ui.res.query_analyzer_record_visit
import dev.nitrate.mobile.ui.res.query_analyzer_recording
import dev.nitrate.mobile.ui.res.query_analyzer_save_to_logs
import dev.nitrate.mobile.ui.res.query_analyzer_saved_as
import dev.nitrate.mobile.ui.res.query_analyzer_saving
import dev.nitrate.mobile.ui.res.query_analyzer_server_ms
import dev.nitrate.mobile.ui.res.query_analyzer_server_times
import dev.nitrate.mobile.ui.res.query_analyzer_server_times_added
import dev.nitrate.mobile.ui.res.query_analyzer_server_times_added_companion
import dev.nitrate.mobile.ui.res.query_analyzer_show_everything
import dev.nitrate.mobile.ui.res.query_analyzer_show_visit
import dev.nitrate.mobile.ui.res.query_analyzer_stop_recording
import dev.nitrate.mobile.ui.res.query_analyzer_this_run
import dev.nitrate.mobile.ui.res.query_analyzer_title
import dev.nitrate.mobile.ui.res.query_analyzer_trends_note
import dev.nitrate.mobile.ui.res.query_analyzer_view_by_page
import dev.nitrate.mobile.ui.res.query_analyzer_view_costliest
import dev.nitrate.mobile.ui.res.query_analyzer_view_household
import dev.nitrate.mobile.ui.res.query_analyzer_view_latest
import dev.nitrate.mobile.ui.res.query_analyzer_view_over_time
import dev.nitrate.mobile.ui.res.query_analyzer_visit
import dev.nitrate.mobile.ui.res.save_failed
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val HintColor = Color(0xFFFFB74D)

/**
 * Settings → Tools → Query analyzer: every request this device made to the server this run, which
 * page or feature made it, what it cost and what makes it costly, and what sharing saved. "Record a
 * visit" narrows it to what's asked until Stop (open a page in between); the summary can be saved in
 * the server's logs or copied. With the Companion plugin, the server's own times too.
 */
@Composable
fun QueryAnalyzerScreen(actions: AppActions) {
    val container = actions.container
    val log = container.queryLog
    val scope = rememberCoroutineScope()
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    val all by (log?.records ?: remember { MutableStateFlow(emptyList()) }).collectAsState()
    val recording by (log?.recording ?: remember { MutableStateFlow(null) }).collectAsState()
    var everything by remember { mutableStateOf(false) }
    var view by remember { mutableStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    var household by remember { mutableStateOf(emptyList<dev.nitrate.core.diagnostics.HouseholdQuery>()) }
    LaunchedEffect(Unit) { household = container.householdQueries() }
    var trends by remember { mutableStateOf(emptyList<dev.nitrate.core.companion.QueryTrend>()) }
    LaunchedEffect(Unit) { trends = container.queryTrends() }
    LaunchedEffect(Unit) {
        names = container.queryNames()
        if (container.fetchServerQueryTimes()) message = getString(Res.string.query_analyzer_server_times_added_companion)
    }
    val shown = recording?.takeIf { !everything }?.let { r -> all.filter(r::covers) } ?: all
    val readable = remember(shown, names) { shown.map { it.copy(origin = QueryLog.readable(it.origin, names)) } }
    val summary = remember(readable) { QuerySummary.of(readable) }
    val title = recording?.takeIf { !everything }?.let { stringResource(Res.string.query_analyzer_visit, it.label) } ?: stringResource(Res.string.query_analyzer_this_run)
    val recordingMessage = stringResource(Res.string.query_analyzer_recording)
    val savingMessage = stringResource(Res.string.query_analyzer_saving)
    val copiedMessage = stringResource(Res.string.query_analyzer_copied)
    val clearedMessage = stringResource(Res.string.query_analyzer_cleared)

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.query_analyzer_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                if (log == null) Text(stringResource(Res.string.query_analyzer_not_recording))
                // Every action in sight: they wrap onto a second line rather than run off the screen.
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val r = recording
                    Button(onClick = {
                        if (r == null || !r.recording) {
                            log?.startRecording("visit at ${dev.nitrate.mobile.platform.formatTime(dev.nitrate.android.nowMs())}")
                            everything = false
                            message = recordingMessage
                        } else { log?.stopRecording(); message = null }
                    }) { Text(if (r?.recording == true) stringResource(Res.string.query_analyzer_stop_recording) else stringResource(Res.string.query_analyzer_record_visit)) }
                    if (r != null) OutlinedButton(onClick = { everything = !everything }) { Text(if (everything) stringResource(Res.string.query_analyzer_show_visit) else stringResource(Res.string.query_analyzer_show_everything)) }
                    OutlinedButton(onClick = {
                        message = savingMessage
                        scope.launch { message = container.sendQueryReport(title, shown).fold({ getString(Res.string.query_analyzer_saved_as, it) }, { getString(Res.string.save_failed, it.said().toString()) }) }
                    }) { Text(stringResource(Res.string.query_analyzer_save_to_logs)) }
                    OutlinedButton(onClick = { platformActions.copy(summary.render(title), "Nitrate query analyzer"); message = copiedMessage }) { Text(stringResource(Res.string.query_analyzer_copy)) }
                    if (container.serverTimesQueries()) OutlinedButton(onClick = {
                        scope.launch { message = if (container.fetchServerQueryTimes()) getString(Res.string.query_analyzer_server_times_added) else getString(Res.string.query_analyzer_no_response) }
                    }) { Text(stringResource(Res.string.query_analyzer_server_times)) }
                    OutlinedButton(onClick = { log?.clear(); message = clearedMessage }) { Text(stringResource(Res.string.query_analyzer_clear)) }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accentColor()) }
                Text("$title: ${summary.headline.text()}", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf(stringResource(Res.string.query_analyzer_view_costliest), stringResource(Res.string.query_analyzer_view_by_page), stringResource(Res.string.query_analyzer_view_latest)) + (if (household.isNotEmpty()) listOf(stringResource(Res.string.query_analyzer_view_household)) else emptyList()) + (if (trends.isNotEmpty()) listOf(stringResource(Res.string.query_analyzer_view_over_time)) else emptyList())).forEachIndexed { i, label -> FilterChip(view == i, { view = i }, label = { Text(label) }) }
                }
            }
        }
        when (view) {
            0 -> items(summary.groups.take(80), key = { "g" + it.shape }) { g ->
                Column(Modifier.fillMaxWidth().copyOnLongPress(g.shape).padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                    Text(g.shape, style = MaterialTheme.typography.titleSmall, maxLines = 3)
                    Text(g.counts.text(), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(Res.string.query_analyzer_from, g.origins.take(4).joinToString("; ")), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    g.hints.forEach { Text("•  ${it.text()}", style = MaterialTheme.typography.bodySmall, color = HintColor) }
                }
            }
            1 -> items(summary.origins, key = { "o" + it.origin }) { o ->
                Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                    Text(o.origin, style = MaterialTheme.typography.titleSmall)
                    Text(o.counts.text(), style = MaterialTheme.typography.bodySmall)
                }
            }
            3 -> {
                item {
                    Text(
                        stringResource(Res.string.query_analyzer_household_note),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ScreenPadding),
                    )
                }
                items(household.take(40), key = { "h" + it.shape }) { h ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                        Text(h.shape, style = MaterialTheme.typography.titleSmall, maxLines = 3)
                        Text(h.counts.text(), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            4 -> {
                item {
                    Text(
                        stringResource(Res.string.query_analyzer_trends_note),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ScreenPadding),
                    )
                }
                items(trends.take(40), key = { "t" + it.shape }) { t ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                        Text(t.shape, style = MaterialTheme.typography.titleSmall, maxLines = 3)
                        Text(t.line().text(), style = MaterialTheme.typography.bodySmall, color = if ((t.change() ?: 0) >= 25) HintColor else Color.Unspecified)
                    }
                }
            }
            else -> items(readable.takeLast(80).reversed(), key = { "r" + it.id }) { r ->
                Column(Modifier.fillMaxWidth().padding(horizontal = ScreenPadding, vertical = 6.dp)) {
                    Text("${r.method} ${r.endpoint}", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                    Text(
                        listOfNotNull(r.origin, r.outcome.label.text(), "${r.ms} ms", r.serverMs?.let { stringResource(Res.string.query_analyzer_server_ms, it) }, r.bytes?.let { QuerySummary.size(it) }).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    r.hints.forEach { Text("•  ${it.text()}", style = MaterialTheme.typography.bodySmall, color = HintColor) }
                }
            }
        }
        item { Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }
}
