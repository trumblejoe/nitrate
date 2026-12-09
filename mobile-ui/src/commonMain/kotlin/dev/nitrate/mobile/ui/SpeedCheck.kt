package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.android.words.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.diagnostics.Rating
import dev.nitrate.core.diagnostics.SpeedReport
import dev.nitrate.core.diagnostics.SpeedStep
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.save_failed
import dev.nitrate.mobile.ui.res.speed_check_checking
import dev.nitrate.mobile.ui.res.speed_check_copied
import dev.nitrate.mobile.ui.res.speed_check_copy
import dev.nitrate.mobile.ui.res.speed_check_saved_as
import dev.nitrate.mobile.ui.res.speed_check_saving
import dev.nitrate.mobile.ui.res.speed_check_start
import dev.nitrate.mobile.ui.res.speed_check_start_again
import dev.nitrate.mobile.ui.res.speed_check_start_failed
import dev.nitrate.mobile.ui.res.speed_check_timing_idle
import dev.nitrate.mobile.ui.res.speed_check_timing_running
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.speed_check_each_listener
import dev.nitrate.mobile.ui.res.speed_check_each_step
import dev.nitrate.mobile.ui.res.speed_check_row_detail
import dev.nitrate.mobile.ui.res.speed_check_run_again
import dev.nitrate.mobile.ui.res.speed_check_save_to_logs
import dev.nitrate.mobile.ui.res.speed_check_stop
import dev.nitrate.mobile.ui.res.speed_check_title
import dev.nitrate.mobile.ui.res.speed_check_watched_title
import dev.nitrate.mobile.ui.res.speed_check_what_it_shows

private const val TOTAL_STEPS = 7

@androidx.compose.runtime.Composable
private fun ratingColor(r: Rating): Color = when (r) {
    Rating.GOOD -> okColor()
    Rating.OK -> warnColor()
    Rating.SLOW, Rating.FAILED -> MaterialTheme.colorScheme.error
}

/** Settings row: opens the server speed check. */
@Composable
fun SpeedCheckRow(actions: AppActions) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.speed_check_title)) },
        supportingContent = { Text(stringResource(Res.string.speed_check_row_detail)) },
        trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
    )
    if (open) SpeedCheckDialog(actions) { open = false }
}

/**
 * Times what Nitrate asks the server for, from this device, showing each result as it comes in
 * and what they add up to; the report can be saved to the server's logs.
 */
@Composable
fun SpeedCheckDialog(actions: AppActions, startNow: Boolean = true, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    val steps = remember { mutableStateListOf<SpeedStep>() }
    var report by remember { mutableStateOf<SpeedReport?>(null) }
    var running by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<String?>(null) }
    fun run() {
        if (running) return
        steps.clear(); report = null; saved = null; running = true
        scope.launch {
            report = runCatching {
                actions.container.speedCheck { s -> val i = steps.indexOfFirst { it.id == s.id }; if (i >= 0) steps[i] = s else steps += s }
            }.getOrNull()
            running = false
        }
    }
    LaunchedEffect(Unit) { if (startNow) run() }

    NitrateDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text(stringResource(Res.string.speed_check_title)) },
        text = {
            FadingLazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (running) item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.speed_check_checking, steps.size, TOTAL_STEPS), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LinearProgressIndicator(progress = { steps.size / TOTAL_STEPS.toFloat() }, modifier = Modifier.fillMaxWidth())
                    }
                }
                report?.let { r ->
                    item { Text(stringResource(Res.string.speed_check_what_it_shows), style = MaterialTheme.typography.labelLarge, color = accentColor()) }
                    items(r.findings) { w -> val f = w.text(); Text("•  $f", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.copyOnLongPress(f)) }
                    item { Text(stringResource(Res.string.speed_check_each_step), style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 8.dp)) }
                }
                items(steps, key = { it.id }) { s ->
                    // Long-press copies this step.
                    val label = s.label.text()
                    val rating = s.rating.label.text()
                    val result = s.result.text()
                    val detail = listOfNotNull(s.detail.text(), s.extra?.text()).filter { it.isNotEmpty() }.joinToString(" · ")
                    val stepText = buildString {
                        append("$label: $rating\n$result")
                        detail.takeIf { it.isNotEmpty() }?.let { append("\n$it") }
                        s.parts.forEach { (name, ms) -> append("\n  $name: $ms ms") }
                    }
                    Column(Modifier.fillMaxWidth().copyOnLongPress(stepText)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, style = MaterialTheme.typography.titleSmall)
                            Text(rating, color = ratingColor(s.rating), style = MaterialTheme.typography.titleSmall)
                        }
                        Text(result, style = MaterialTheme.typography.bodyMedium)
                        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        s.parts.forEach { (name, ms) -> Text("   $name: $ms ms", style = MaterialTheme.typography.bodySmall) }
                    }
                }
                saved?.let { item { Text(it, color = accentColor(), modifier = Modifier.padding(top = 6.dp)) } }
            }
        },
        confirmButton = {
            Row {
                report?.let { r ->
                    val copiedMessage = stringResource(Res.string.speed_check_copied)
                    val savingMessage = stringResource(Res.string.speed_check_saving)
                    TextButton(onClick = { scope.launch { platformActions.copy(r.render { it.string() }, "Nitrate speed check") }; saved = copiedMessage }) { Text(stringResource(Res.string.speed_check_copy)) }
                    TextButton(onClick = {
                        saved = savingMessage
                        scope.launch { saved = actions.container.sendSpeedReport(r).fold({ getString(Res.string.speed_check_saved_as, it) }, { getString(Res.string.save_failed, it.said().toString()) }) }
                    }) { Text(stringResource(Res.string.speed_check_save_to_logs)) }
                }
                TextButton(onClick = { run() }, enabled = !running) { Text(stringResource(Res.string.speed_check_run_again)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !running) { Text(stringResource(Res.string.close)) } },
    )
}

/** Settings row (admins with the Companion): times Watched/Unwatched and the server's watch-change listeners. */
@Composable
fun WatchTimingRow(actions: AppActions) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.speed_check_watched_title)) },
        supportingContent = null,
        trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
    )
    if (open) WatchTimingDialog(actions) { open = false }
}

/**
 * Starts the Companion timing the admin's own Watched/Unwatched for three minutes, then shows what
 * it finds as presses come in (asked again every few seconds while it runs).
 */
@Composable
fun WatchTimingDialog(actions: AppActions, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    var report by remember { mutableStateOf<dev.nitrate.core.diagnostics.WatchTimingReport?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { report = runCatching { actions.server.watchTimingReport() }.getOrNull() }
    LaunchedEffect(report?.running) {
        while (report?.running == true) {
            kotlinx.coroutines.delay(3_000)
            runCatching { actions.server.watchTimingReport() }.getOrNull()?.let { report = it }
        }
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.speed_check_watched_title)) },
        text = {
            FadingLazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    Text(
                        if (report?.running == true) stringResource(Res.string.speed_check_timing_running)
                        else stringResource(Res.string.speed_check_timing_idle),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                problem?.let { item { Text(it, color = MaterialTheme.colorScheme.error) } }
                report?.let { r ->
                    item { Text(stringResource(Res.string.speed_check_what_it_shows), style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 6.dp)) }
                    items(dev.nitrate.core.diagnostics.WatchTiming.findings(r)) { w -> val f = w.text(); Text("•  $f", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.copyOnLongPress(f)) }
                    if (r.listeners.isNotEmpty()) {
                        item { Text(stringResource(Res.string.speed_check_each_listener), style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 6.dp)) }
                        items(r.listeners) { l ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(l.name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                Text("${dev.nitrate.core.diagnostics.WatchTiming.ms(l.medianMs)} · ${dev.nitrate.core.diagnostics.WatchTiming.ms(l.maxMs)}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                report?.takeIf { it.presses.isNotEmpty() || it.saves.isNotEmpty() }?.let { r ->
                    TextButton(onClick = { scope.launch { platformActions.copy(dev.nitrate.core.diagnostics.WatchTiming.render(r) { it.string() }, "Nitrate watch-change timing") } }) { Text(stringResource(Res.string.speed_check_copy)) }
                }
                if (report?.running == true) TextButton(onClick = { scope.launch { runCatching { actions.server.stopWatchTiming() }; report = runCatching { actions.server.watchTimingReport() }.getOrNull() } }) { Text(stringResource(Res.string.speed_check_stop)) }
                else TextButton(onClick = {
                    problem = null
                    scope.launch { runCatching { actions.server.startWatchTiming(3) }.onSuccess { report = it }.onFailure { problem = getString(Res.string.speed_check_start_failed, it.said().toString()) } }
                }) { Text(if (report == null) stringResource(Res.string.speed_check_start) else stringResource(Res.string.speed_check_start_again)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
