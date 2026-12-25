package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.HouseholdDevice
import dev.nitrate.core.playback.Household
import dev.nitrate.core.playback.agoLabel
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import dev.nitrate.tv.R

private val Amber = Color(0xFFFFB74D)

/**
 * Settings → Tools → Household devices (admins, Companion feature `devices`): every device's own
 * playback summary, sent after its overview, test plays or TV check: what it converts and why, what
 * Android reports for HDR, its tests and what its user saw at the TV and receiver. Titles converted
 * on several devices come first: they're worth a version every device plays as it is.
 */
@Composable
fun HouseholdDevicesScreen(container: AppContainer, onOpen: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<HouseholdDevice>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<HouseholdDevice?>(null) }
    var trusted by remember { mutableStateOf(emptyList<dev.nitrate.core.account.TrustedDevice>()) }
    var openTrusted by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val context = LocalContext.current
    fun loadTrusted() { scope.launch { runCatching { container.server.trustedDevices() }.onSuccess { trusted = it } } }
    fun load() {
        loadTrusted()
        scope.launch {
            runCatching { container.server.householdDevices() }
                .onSuccess { devices = it; error = null }
                .onFailure { error = context.getString(R.string.household_devices_read_failed, (it.said() ?: it::class.simpleName).toString()) }
        }
    }
    LaunchedEffect(Unit) { load() }
    var trouble by remember { mutableStateOf(emptyList<dev.nitrate.core.companion.ProblemTitle>()) }
    LaunchedEffect(Unit) { trouble = container.problemTitles() }
    val now = System.currentTimeMillis()

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 58.dp, vertical = 32.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(R.string.household_devices_title), style = MaterialTheme.typography.headlineMedium)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (devices?.isEmpty() == true) Text(stringResource(R.string.household_devices_no_summaries), color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = ::load, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.household_devices_read_again)) }
            }
        }
        trustedDevices(trusted, now) { openTrusted = it.key }
        val list = devices.orEmpty()
        val common = Household.mostConverted(list)
        if (common.isNotEmpty()) {
            item { Text(stringResource(R.string.household_devices_converted_several), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
            items(common.take(20), key = { "c" + it.first.itemId }) { (title, count) ->
                ListItem(
                    selected = false,
                    onClick = { onOpen(title.itemId) },
                    headlineContent = { Text(title.name) },
                    supportingContent = { Text(listOfNotNull(pluralStringResource(R.plurals.household_devices_on_devices, count, count), title.delivery.text(), title.reason?.text()).joinToString(" · "), style = MaterialTheme.typography.bodySmall) },
                )
            }
        }
        if (trouble.isNotEmpty()) {
            item { Text(stringResource(R.string.household_devices_problem_titles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
            items(trouble.take(20), key = { "p" + it.itemId }) { t ->
                ListItem(
                    selected = false,
                    onClick = { onOpen(t.itemId) },
                    headlineContent = { Text(t.name) },
                    supportingContent = {
                        Column {
                            Text(t.line, style = MaterialTheme.typography.bodySmall, color = if (t.failed > 0) Amber else Color.Unspecified)
                            if (t.reasons.isNotEmpty()) Text(t.reasons.take(3).joinToString("; "), style = MaterialTheme.typography.bodySmall)
                        }
                    },
                )
            }
        }
        if (list.isNotEmpty()) item { Text(stringResource(R.string.household_devices_devices), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
        items(list, key = { it.userId + it.deviceId }) { d ->
            val s = d.summary
            ListItem(
                selected = false,
                onClick = { open = d },
                headlineContent = { Text("${d.userName} · ${d.deviceName}") },
                supportingContent = {
                    Column {
                        Text(listOfNotNull(s?.model, s?.app, agoLabel(d.atMs, now).text()).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        Text(
                            listOfNotNull(
                                d.convertedCount?.let { n -> s?.library?.let { l -> stringResource(R.string.household_devices_converted_in, n, l) } ?: stringResource(R.string.household_devices_converted, n) },
                                s?.let { stringResource(R.string.household_devices_hdr_reports, it.displayHdr.joinToString().ifEmpty { stringResource(R.string.household_devices_none) }) },
                                s?.tests?.size?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.household_devices_test_plays, it, it) },
                            ).joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (d.problems.isNotEmpty()) Text(stringResource(R.string.household_devices_to_look_at_count, d.problems.size), style = MaterialTheme.typography.bodySmall, color = Amber)
                    }
                },
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    trusted.firstOrNull { it.key == openTrusted }?.let { d ->
        TrustedDeviceDialog(container.server, d, now, onChanged = ::loadTrusted, onDismiss = { openTrusted = null })
    }

    open?.let { d ->
        dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { open = null }, width = 900) {
            val s = d.summary
            Text("${d.userName} · ${d.deviceName}", style = MaterialTheme.typography.headlineSmall)
            // Everything scrolls in its own box, so it stays readable above the buttons.
            dev.nitrate.tv.ui.lists.ScrollBox(maxHeight = 440, takeFocus = true) {
            if (s == null) Text(stringResource(R.string.household_devices_unreadable), color = MaterialTheme.colorScheme.onSurfaceVariant)
            s?.let {
                Rows(stringResource(R.string.household_devices_row_device), listOfNotNull(stringResource(R.string.household_devices_row_model) to it.model, stringResource(R.string.household_devices_row_app) to it.app, stringResource(R.string.household_devices_row_sent) to agoLabel(d.atMs, now).text(), stringResource(R.string.household_devices_row_hdr) to it.displayHdr.joinToString().ifEmpty { stringResource(R.string.household_devices_none) },
                    d.checkupAskedMs?.let { at -> stringResource(R.string.household_devices_row_checkup) to agoLabel(at, now).text() }))
                Rows(stringResource(R.string.household_devices_settings), it.settings.map { l -> l.label.text() to l.value.text() })
                if (it.counts.isNotEmpty()) Rows(it.library?.let { l -> stringResource(R.string.household_devices_library_overview_named, l) } ?: stringResource(R.string.household_devices_library_overview), it.counts.map { l -> l.label.text() to l.value.text() })
                if (it.quality.isNotEmpty()) Rows(stringResource(R.string.household_devices_plays_30_days), it.quality.map { l -> l.label.text() to l.value.text() })
                if (it.seen.isNotEmpty()) Rows(stringResource(R.string.household_devices_tv_check), it.seen.map { l -> l.label.text() to l.value.text() })
                if (d.problems.isNotEmpty()) {
                    Text(stringResource(R.string.household_devices_to_look_at), style = MaterialTheme.typography.titleMedium, color = Amber, modifier = Modifier.padding(top = 8.dp))
                    d.problems.forEach { p -> Text(p.text(), style = MaterialTheme.typography.bodyMedium) }
                }
                if (it.tests.isNotEmpty()) {
                    Text(stringResource(R.string.household_devices_test_plays_heading), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    it.tests.forEach { t ->
                        Text("${t.name}: ${t.summary.text()}", style = MaterialTheme.typography.bodyMedium, color = if (t.ok) MaterialTheme.colorScheme.onSurface else Amber)
                        (t.answers.map { a -> "${a.label.text()} ${a.value.text()}" } + t.differences.map { x -> x.text() }).forEach { line -> Text("   $line", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (it.converted.isNotEmpty()) {
                    Text(stringResource(R.string.household_devices_converted_here, it.converted.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
                    it.converted.take(60).forEach { c -> Text(listOfNotNull(c.name, c.reason?.text()).joinToString(": "), style = MaterialTheme.typography.bodySmall) }
                }
            }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
                OutlinedButton(onClick = { open = null }) { Text(stringResource(R.string.close)) }
                // Its Checkup comes due and its Settings stop is marked; the device sees it at its next start.
                var asked by remember(d.deviceId) { mutableStateOf(false) }
                OutlinedButton(onClick = {
                    asked = true
                    scope.launch { runCatching { container.server.askCheckup(d.userId, d.deviceId) }; load() }
                }, enabled = !asked) { Text(if (asked) stringResource(R.string.household_devices_checkup_asked) else stringResource(R.string.household_devices_ask_checkup)) }
                OutlinedButton(onClick = {
                    open = null
                    scope.launch { runCatching { container.server.forgetHouseholdDevice(d.userId, d.deviceId) }; load() }
                }) { Text(stringResource(R.string.household_devices_forget)) }
            }
        }
    }
}

@Composable
private fun Rows(title: String, rows: List<Pair<String, String>>) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
    rows.forEach { (label, value) ->
        Row {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(260.dp))
            Text(value, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
