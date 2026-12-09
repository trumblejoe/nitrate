package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.diagnostics.QueryLog
import dev.nitrate.core.diagnostics.QueryOutcome
import dev.nitrate.core.diagnostics.QuerySummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Settings → Tools → Query analyzer: every request this TV made to the server this run, which
 * page or feature made it, what it cost and what makes it costly, with what sharing saved. "Record
 * a visit" narrows it to what's asked between starting and stopping (open a page in between); the
 * summary can be saved in the server's logs. With the Companion plugin, the server's own times too.
 */
@Composable
fun QueryAnalyzerScreen(container: AppContainer) {
    val log = container.queryLog
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val all by (log?.records ?: remember { MutableStateFlow(emptyList()) }).collectAsState()
    val recording by (log?.recording ?: remember { MutableStateFlow(null) }).collectAsState()
    var everything by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var names by remember { mutableStateOf(emptyMap<String, String>()) }
    val first = remember { FocusRequester() }
    var household by remember { mutableStateOf(emptyList<dev.nitrate.core.diagnostics.HouseholdQuery>()) }
    LaunchedEffect(Unit) { household = container.householdQueries() }
    var trends by remember { mutableStateOf(emptyList<dev.nitrate.core.companion.QueryTrend>()) }
    LaunchedEffect(Unit) { trends = container.queryTrends() }
    LaunchedEffect(Unit) {
        names = container.queryNames()
        if (container.fetchServerQueryTimes()) message = context.getString(R.string.query_analyzer_times_added_companion)
    }

    val shown = recording?.takeIf { !everything }?.let { r -> all.filter(r::covers) } ?: all
    val readable = remember(shown, names) { shown.map { it.copy(origin = QueryLog.readable(it.origin, names)) } }
    val summary = remember(readable) { QuerySummary.of(readable) }
    val title = recording?.takeIf { !everything }?.let { stringResource(R.string.query_analyzer_visit_title, it.label) } ?: stringResource(R.string.query_analyzer_this_run)

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.query_analyzer_title), style = MaterialTheme.typography.headlineMedium)
                if (log == null) Text(stringResource(R.string.query_analyzer_not_recorded))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                    val r = recording
                    Button(
                        onClick = {
                            when {
                                r == null || !r.recording -> { log?.startRecording(context.getString(R.string.query_analyzer_visit_label, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date()))); everything = false; message = context.getString(R.string.query_analyzer_recording) }
                                else -> { log?.stopRecording(); message = null }
                            }
                        },
                        modifier = Modifier.focusRequester(first),
                    ) { Text(if (r?.recording == true) stringResource(R.string.query_analyzer_stop_recording) else stringResource(R.string.query_analyzer_record_visit)) }
                    if (r != null) OutlinedButton(onClick = { everything = !everything }) { Text(if (everything) stringResource(R.string.query_analyzer_show_visit) else stringResource(R.string.query_analyzer_show_everything)) }
                    OutlinedButton(onClick = {
                        message = context.getString(R.string.query_analyzer_saving)
                        scope.launch {
                            message = container.sendQueryReport(title, shown).fold({ context.getString(R.string.query_analyzer_saved_as, it) }, { context.getString(R.string.query_analyzer_could_not_save, it.said()) })
                        }
                    }) { Text(stringResource(R.string.query_analyzer_save_logs)) }
                    if (container.serverTimesQueries()) OutlinedButton(onClick = {
                        scope.launch { message = if (container.fetchServerQueryTimes()) context.getString(R.string.query_analyzer_times_added) else context.getString(R.string.query_analyzer_no_response) }
                    }) { Text(stringResource(R.string.query_analyzer_server_times)) }
                    OutlinedButton(onClick = { log?.clear(); message = context.getString(R.string.query_analyzer_cleared) }) { Text(stringResource(R.string.query_analyzer_clear)) }
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                Text(stringResource(R.string.query_analyzer_headline, title, summary.headline.text()), style = MaterialTheme.typography.titleMedium)
            }
        }
        if (summary.groups.isNotEmpty()) item { QueryHeading(stringResource(R.string.query_analyzer_costliest)) }
        items(summary.groups.take(60), key = { "g" + it.shape }) { g ->
            ListItem(
                selected = false,
                onClick = {},
                headlineContent = { Text(g.shape, maxLines = 2) },
                supportingContent = {
                    Column {
                        Text(g.counts.text())
                        Text(stringResource(R.string.query_analyzer_from, g.origins.take(4).joinToString("; ")), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        g.hints.forEach { Text("•  ${it.text()}", color = HintColor) }
                    }
                },
                modifier = Modifier.widthIn(max = 1000.dp),
            )
        }
        if (summary.origins.isNotEmpty()) item { QueryHeading(stringResource(R.string.query_analyzer_by_origin)) }
        items(summary.origins, key = { "o" + it.origin }) { o ->
            ListItem(selected = false, onClick = {}, headlineContent = { Text(o.origin) }, supportingContent = { Text(o.counts.text()) }, modifier = Modifier.widthIn(max = 1000.dp))
        }
        if (household.isNotEmpty()) item {
            Column {
                QueryHeading(stringResource(R.string.query_analyzer_household))
                Text(stringResource(R.string.query_analyzer_household_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(household.take(25), key = { "h" + it.shape }) { h ->
            ListItem(selected = false, onClick = {}, headlineContent = { Text(h.shape, maxLines = 2) }, supportingContent = { Text(h.counts.text()) }, modifier = Modifier.widthIn(max = 1000.dp))
        }
        if (trends.isNotEmpty()) item {
            Column {
                QueryHeading(stringResource(R.string.query_analyzer_over_time))
                Text(stringResource(R.string.query_analyzer_over_time_note), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        items(trends.take(25), key = { "t" + it.shape }) { t ->
            ListItem(
                selected = false, onClick = {},
                headlineContent = { Text(t.shape, maxLines = 2) },
                supportingContent = { Text(t.line().text(), color = if ((t.change() ?: 0) >= 25) HintColor else Color.Unspecified) },
                modifier = Modifier.widthIn(max = 1000.dp),
            )
        }
        if (readable.isNotEmpty()) item { QueryHeading(stringResource(R.string.query_analyzer_latest)) }
        items(readable.takeLast(40).reversed(), key = { "r" + it.id }) { r ->
            ListItem(
                selected = false,
                onClick = {},
                headlineContent = { Text("${r.method} ${r.endpoint}", maxLines = 1) },
                supportingContent = {
                    Text(
                        listOfNotNull(
                            r.origin,
                            r.outcome.label.text(),
                            stringResource(R.string.query_analyzer_ms, r.ms),
                            r.serverMs?.let { stringResource(R.string.query_analyzer_server_ms, it) },
                            r.bytes?.let { QuerySummary.size(it) },
                            r.status?.takeIf { it >= 400 }?.let { stringResource(R.string.query_analyzer_status, it) },
                        ).joinToString(" · "),
                    )
                },
                trailingContent = { if (r.outcome == QueryOutcome.FETCHED && r.hints.isNotEmpty()) Text(pluralStringResource(R.plurals.query_analyzer_hints, r.hints.size, r.hints.size), color = HintColor) },
                modifier = Modifier.widthIn(max = 1000.dp),
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

private val HintColor = Color(0xFFE8C35A)

@Composable
private fun QueryHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp))
}
