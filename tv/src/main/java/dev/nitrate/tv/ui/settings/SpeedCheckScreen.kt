package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import dev.nitrate.core.diagnostics.Rating
import dev.nitrate.core.diagnostics.SpeedReport
import dev.nitrate.core.diagnostics.SpeedStep
import kotlinx.coroutines.launch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** Colour for a step's rating. */
internal fun ratingColor(r: Rating): Color = when (r) {
    Rating.GOOD -> Color(0xFF7BD88F)
    Rating.OK -> Color(0xFFE8C35A)
    Rating.SLOW, Rating.FAILED -> Color(0xFFFF7A6B)
}

private const val TOTAL_STEPS = 7

/**
 * Settings → Server speed check: times typical requests from this TV, shows each result as it
 * comes in and what they add up to, and can save the report to the server's logs.
 */
@Composable
fun SpeedCheckScreen(container: AppContainer, startNow: Boolean = false) {
    val scope = rememberCoroutineScope()
    val steps = remember { mutableStateListOf<SpeedStep>() }
    var report by remember { mutableStateOf<SpeedReport?>(null) }
    var running by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val context = androidx.compose.ui.platform.LocalContext.current
    var timing by remember { mutableStateOf<dev.nitrate.core.diagnostics.WatchTimingReport?>(null) }
    LaunchedEffect(Unit) { if (container.canTimeWatched()) timing = runCatching { container.server.watchTimingReport() }.getOrNull() }
    LaunchedEffect(timing?.running) {
        while (timing?.running == true) {
            kotlinx.coroutines.delay(3_000)
            runCatching { container.server.watchTimingReport() }.getOrNull()?.let { timing = it }
        }
    }

    fun run() {
        if (running) return
        steps.clear(); report = null; saved = null; running = true
        scope.launch {
            report = runCatching {
                container.speedCheck { s -> val i = steps.indexOfFirst { it.id == s.id }; if (i >= 0) steps[i] = s else steps += s }
            }.getOrNull()
            running = false
        }
    }
    LaunchedEffect(Unit) { if (startNow) run() }

    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp).widthIn(max = 820.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.speed_check_title), style = MaterialTheme.typography.headlineMedium)
                Text(
                    stringResource(R.string.speed_check_duration),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Button(onClick = { run() }, enabled = !running, modifier = Modifier.focusRequester(first)) {
                        Text(if (running) stringResource(R.string.speed_check_checking, steps.size, TOTAL_STEPS) else if (report == null) stringResource(R.string.speed_check_run) else stringResource(R.string.speed_check_run_again))
                    }
                    report?.let { r ->
                        OutlinedButton(onClick = {
                            saved = context.getString(R.string.speed_check_saving)
                            scope.launch { saved = container.sendSpeedReport(r).fold({ context.getString(R.string.speed_check_saved_as, it) }, { context.getString(R.string.speed_check_could_not_save, it.said()) }) }
                        }) { Text(stringResource(R.string.speed_check_save_logs)) }
                        OutlinedButton(onClick = {
                            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                            scope.launch { clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Nitrate speed check", r.render { it.string() })) }
                            saved = if (clipboard != null) context.getString(R.string.speed_check_copied) else context.getString(R.string.speed_check_no_clipboard)
                        }) { Text(stringResource(R.string.speed_check_copy)) }
                    }
                }
                saved?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            }
        }
        report?.let { r ->
            item { Text(stringResource(R.string.speed_check_what_it_shows), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp)) }
            items(r.findings) { f -> Text("•  ${f.text()}", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.widthIn(max = 900.dp).padding(vertical = 2.dp)) }
            item { Text(stringResource(R.string.speed_check_each_step), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp)) }
        }
        items(steps, key = { it.id }) { s ->
            ListItem(
                selected = false,
                onClick = {},
                headlineContent = { Text(stringResource(R.string.speed_check_step_line, s.label.text(), s.result.text())) },
                supportingContent = {
                    Column {
                        Text(listOfNotNull(s.detail.text(), s.extra?.text()).joinToString(" · "))
                        s.parts.forEach { (name, ms) -> Text(stringResource(R.string.speed_check_step_part, name, ms), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                },
                trailingContent = { Text(s.rating.label.text(), color = ratingColor(s.rating), style = MaterialTheme.typography.titleMedium) },
                modifier = Modifier.widthIn(max = 900.dp),
            )
        }
        if (container.canTimeWatched()) watchTiming(container, timing, { timing = it }, scope)
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/**
 * "Why is Watched slow?" (admins with the Companion): the server times this admin's own
 * Watched/Unwatched presses for three minutes, in any app, and each plugin Jellyfin runs when a
 * title's watched state changes; what it finds shows as it comes in.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.watchTiming(
    container: AppContainer,
    report: dev.nitrate.core.diagnostics.WatchTimingReport?,
    onReport: (dev.nitrate.core.diagnostics.WatchTimingReport?) -> Unit,
    scope: kotlinx.coroutines.CoroutineScope,
) {
    item {
        Column(Modifier.padding(top = 24.dp).widthIn(max = 820.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.speed_check_watched_title), style = MaterialTheme.typography.titleLarge)
            Text(
                if (report?.running == true) stringResource(R.string.speed_check_watched_timing)
                else stringResource(R.string.speed_check_watched_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (report?.running == true) {
                OutlinedButton(onClick = { scope.launch { runCatching { container.server.stopWatchTiming() }; onReport(runCatching { container.server.watchTimingReport() }.getOrNull()) } }) { Text(stringResource(R.string.speed_check_stop_timing)) }
            } else {
                Button(onClick = { scope.launch { runCatching { container.server.startWatchTiming(3) }.onSuccess(onReport) } }) {
                    Text(if (report == null) stringResource(R.string.speed_check_time_presses) else stringResource(R.string.speed_check_time_again))
                }
            }
        }
    }
    report?.let { r ->
        items(dev.nitrate.core.diagnostics.WatchTiming.findings(r)) { f ->
            ListItem(selected = false, onClick = {}, headlineContent = { Text(f.text()) }, modifier = Modifier.widthIn(max = 900.dp))
        }
        items(r.listeners) { l ->
            ListItem(
                selected = false,
                onClick = {},
                headlineContent = { Text(l.name) },
                supportingContent = { Text(pluralStringResource(R.plurals.speed_check_saves, l.saves, l.saves)) },
                trailingContent = { Text(stringResource(R.string.speed_check_listener_times, dev.nitrate.core.diagnostics.WatchTiming.ms(l.medianMs), dev.nitrate.core.diagnostics.WatchTiming.ms(l.maxMs))) },
                modifier = Modifier.widthIn(max = 900.dp),
            )
        }
    }
}
