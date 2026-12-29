package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.Household
import dev.nitrate.core.playback.HouseholdDevice
import dev.nitrate.core.playback.agoLabel
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.household_devices_app
import dev.nitrate.mobile.ui.res.household_devices_ask_checkup
import dev.nitrate.mobile.ui.res.household_devices_cannot_read
import dev.nitrate.mobile.ui.res.household_devices_checkup_asked
import dev.nitrate.mobile.ui.res.household_devices_checkup_requested
import dev.nitrate.mobile.ui.res.household_devices_converted_count
import dev.nitrate.mobile.ui.res.household_devices_converted_several
import dev.nitrate.mobile.ui.res.household_devices_devices
import dev.nitrate.mobile.ui.res.household_devices_forget
import dev.nitrate.mobile.ui.res.household_devices_group_converted
import dev.nitrate.mobile.ui.res.household_devices_group_device
import dev.nitrate.mobile.ui.res.household_devices_group_library
import dev.nitrate.mobile.ui.res.household_devices_group_library_of
import dev.nitrate.mobile.ui.res.household_devices_group_plays
import dev.nitrate.mobile.ui.res.household_devices_group_settings
import dev.nitrate.mobile.ui.res.household_devices_group_tests
import dev.nitrate.mobile.ui.res.household_devices_group_tv_check
import dev.nitrate.mobile.ui.res.household_devices_hdr_reports
import dev.nitrate.mobile.ui.res.household_devices_model
import dev.nitrate.mobile.ui.res.household_devices_no_summaries
import dev.nitrate.mobile.ui.res.household_devices_none
import dev.nitrate.mobile.ui.res.household_devices_on_devices
import dev.nitrate.mobile.ui.res.household_devices_problem_titles
import dev.nitrate.mobile.ui.res.household_devices_read_again
import dev.nitrate.mobile.ui.res.household_devices_read_failed
import dev.nitrate.mobile.ui.res.household_devices_sent
import dev.nitrate.mobile.ui.res.household_devices_title
import dev.nitrate.mobile.ui.res.household_devices_to_review
import dev.nitrate.mobile.ui.res.household_devices_to_review_count
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val Amber = Color(0xFFFFB74D)

/**
 * Settings → Tools → Household devices (admins, Companion feature `devices`): every device's own
 * playback summary; titles converted on several devices first.
 */
@Composable
fun HouseholdDevicesScreen(actions: AppActions) {
    val scope = rememberCoroutineScope()
    var devices by remember { mutableStateOf<List<HouseholdDevice>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<HouseholdDevice?>(null) }
    var trusted by remember { mutableStateOf(emptyList<dev.nitrate.core.account.TrustedDevice>()) }
    var openTrusted by remember { mutableStateOf<String?>(null) }
    fun loadTrusted() { scope.launch { runCatching { actions.server.trustedDevices() }.onSuccess { trusted = it } } }
    fun load() {
        loadTrusted()
        scope.launch {
            runCatching { actions.server.householdDevices() }
                .onSuccess { devices = it; error = null }
                .onFailure { error = getString(Res.string.household_devices_read_failed, (it.said() ?: it::class.simpleName).toString()) }
        }
    }
    LaunchedEffect(Unit) { load() }
    var trouble by remember { mutableStateOf(emptyList<dev.nitrate.core.companion.ProblemTitle>()) }
    LaunchedEffect(Unit) { trouble = actions.container.problemTitles() }
    val now = dev.nitrate.android.nowMs()
    val list = devices.orEmpty()
    val common = Household.mostConverted(list)

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.household_devices_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (devices?.isEmpty() == true) Text(stringResource(Res.string.household_devices_no_summaries), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = ::load) { Text(stringResource(Res.string.household_devices_read_again)) }
            }
        }
        trustedDevices(trusted, now) { openTrusted = it.key }
        if (common.isNotEmpty()) {
            item { SectionHeader(stringResource(Res.string.household_devices_converted_several)) }
            items(common.take(20), key = { "c" + it.first.itemId }) { (title, count) ->
                Column(Modifier.fillMaxWidth().clickable { actions.nav.openDetails(DetailsRoute(title.itemId)) }.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                    Text(title.name, style = MaterialTheme.typography.titleSmall)
                    Text(listOfNotNull(pluralStringResource(Res.plurals.household_devices_on_devices, count, count), title.delivery.text(), title.reason?.text()).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (trouble.isNotEmpty()) {
            item { SectionHeader(stringResource(Res.string.household_devices_problem_titles)) }
            items(trouble.take(30), key = { "p" + it.itemId }) { t ->
                Column(Modifier.fillMaxWidth().clickable { actions.nav.openDetails(DetailsRoute(t.itemId)) }.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                    Text(t.name, style = MaterialTheme.typography.titleSmall)
                    Text(t.line, style = MaterialTheme.typography.bodySmall, color = if (t.failed > 0) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (t.reasons.isNotEmpty()) Text(t.reasons.take(3).joinToString("; "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (list.isNotEmpty()) item { SectionHeader(stringResource(Res.string.household_devices_devices)) }
        items(list, key = { it.userId + it.deviceId }) { d ->
            val s = d.summary
            Column(Modifier.fillMaxWidth().clickable { open = d }.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
                Text("${d.userName} · ${d.deviceName}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull(s?.model, s?.app, agoLabel(d.atMs, now).text()).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                Text(
                    listOfNotNull(
                        d.convertedCount?.let { stringResource(Res.string.household_devices_converted_count, it) },
                        s?.let { stringResource(Res.string.household_devices_hdr_reports, it.displayHdr.joinToString().ifEmpty { stringResource(Res.string.household_devices_none) }) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (d.problems.isNotEmpty()) Text(stringResource(Res.string.household_devices_to_review_count, d.problems.size), style = MaterialTheme.typography.bodySmall, color = Amber)
            }
        }
        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }

    trusted.firstOrNull { it.key == openTrusted }?.let { d ->
        TrustedDeviceDialog(actions, d, now, onChanged = ::loadTrusted, onDismiss = { openTrusted = null })
    }

    open?.let { d ->
        val s = d.summary
        NitrateDialog(
            onDismissRequest = { open = null },
            title = { Text("${d.userName} · ${d.deviceName}") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (s == null) Text(stringResource(Res.string.household_devices_cannot_read))
                    s?.let {
                        @Composable
                        fun group(title: String, lines: List<String>) {
                            if (lines.isEmpty()) return
                            Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                            lines.forEach { line -> Text(line, style = MaterialTheme.typography.bodySmall) }
                        }
                        group(stringResource(Res.string.household_devices_group_device), listOfNotNull(stringResource(Res.string.household_devices_model, it.model.toString()), stringResource(Res.string.household_devices_app, it.app.toString()), stringResource(Res.string.household_devices_sent, agoLabel(d.atMs, now).text()), stringResource(Res.string.household_devices_hdr_reports, it.displayHdr.joinToString().ifEmpty { stringResource(Res.string.household_devices_none) }),
                            d.checkupAskedMs?.let { at -> stringResource(Res.string.household_devices_checkup_asked, agoLabel(at, now).text()) }))
                        var asked by remember(d.deviceId) { mutableStateOf(false) }
                        TextButton(onClick = {
                            asked = true
                            scope.launch { runCatching { actions.server.askCheckup(d.userId, d.deviceId) }; load() }
                        }, enabled = !asked) { Text(if (asked) stringResource(Res.string.household_devices_checkup_requested) else stringResource(Res.string.household_devices_ask_checkup)) }
                        group(stringResource(Res.string.household_devices_group_settings), it.settings.map { l -> "${l.label.text()}: ${l.value.text()}" })
                        group(it.library?.let { l -> stringResource(Res.string.household_devices_group_library_of, l) } ?: stringResource(Res.string.household_devices_group_library), it.counts.map { l -> "${l.label.text()}: ${l.value.text()}" })
                        group(stringResource(Res.string.household_devices_group_plays), it.quality.map { l -> "${l.label.text()}: ${l.value.text()}" })
                        group(stringResource(Res.string.household_devices_group_tv_check), it.seen.map { l -> "${l.label.text()}: ${l.value.text()}" })
                        if (d.problems.isNotEmpty()) {
                            Text(stringResource(Res.string.household_devices_to_review), style = MaterialTheme.typography.titleSmall, color = Amber, modifier = Modifier.padding(top = 8.dp))
                            d.problems.forEach { p -> Text(p.text(), style = MaterialTheme.typography.bodySmall) }
                        }
                        group(stringResource(Res.string.household_devices_group_tests), it.tests.flatMap { t -> listOf("${t.name}: ${t.summary.text()}") + (t.answers.map { a -> "   ${a.label.text()} ${a.value.text()}" } + t.differences.map { x -> "   ${x.text()}" }) })
                        group(stringResource(Res.string.household_devices_group_converted, it.converted.size), it.converted.take(60).map { c -> listOfNotNull(c.name, c.reason?.text()).joinToString(": ") })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { open = null }) { Text(stringResource(Res.string.close)) } },
            dismissButton = {
                TextButton(onClick = {
                    open = null
                    scope.launch { runCatching { actions.server.forgetHouseholdDevice(d.userId, d.deviceId) }; load() }
                }) { Text(stringResource(Res.string.household_devices_forget)) }
            },
        )
    }
}
