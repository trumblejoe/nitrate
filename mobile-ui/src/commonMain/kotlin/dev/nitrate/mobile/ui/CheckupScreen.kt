package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.setup.Checkup
import dev.nitrate.core.setup.CheckupPart
import dev.nitrate.core.setup.CheckupState
import dev.nitrate.core.setup.SettingsUndo
import kotlinx.coroutines.launch

/**
 * Settings → Tools → Checkup on a phone, tablet or computer (core `setup/Checkup`): this device's
 * speakers, Check with your phone (the TV & receiver check and audio sync this phone runs for a TV), setup steps an
 * update added, and Undo for the last sitting of checks. The TV's own checks are on the TV.
 */
@Composable
fun CheckupScreen(actions: AppActions) {
    val c = actions.container
    val scope = rememberCoroutineScope()
    val settings by c.playbackSettings.settings.collectAsState(null)
    val facts by produceState<dev.nitrate.core.setup.CheckupFacts?>(null, settings) { value = c.checkupFacts(tv = false) }
    val items = facts?.let(Checkup::items).orEmpty()
    val snapshot by c.playbackSettings.snapshot.collectAsState(null)
    val newSteps by produceState(emptyList<dev.nitrate.core.setup.SetupStep>()) {
        value = Checkup.newSetupSteps(c.setup.seenSteps(), dev.nitrate.core.setup.SetupStep.entries.filter { it != dev.nitrate.core.setup.SetupStep.MENU && it != dev.nitrate.core.setup.SetupStep.WIRING })
    }
    val phoneChecks = dev.nitrate.mobile.platform.rememberSyncMeter() != null || dev.nitrate.mobile.platform.rememberCheckWatcher() != null
    var confirmUndo by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Checkup", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (Checkup.dueCount(items) == 0) "Nothing to run here" else "${Checkup.dueCount(items)} to run",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (items.isNotEmpty()) group("This device")
        items(items, key = { it.part.id }) { item ->
            ListItem(
                modifier = Modifier.clickable { if (item.part == CheckupPart.SPEAKERS) actions.nav.navigate(SettingsPageRoute(SettingsPage.SOUND.name)) },
                headlineContent = { Text(item.part.title) },
                supportingContent = { Text((item.reasons.ifEmpty { listOf(item.part.covers) }).joinToString(" · ")) },
                trailingContent = { Text(if (item.due) item.state.label else "›", color = MaterialTheme.colorScheme.primary) },
            )
        }
        // Formats whose sources disagree (What this device plays).
        val disagree = settings?.let { dev.nitrate.core.playback.DevicePlays.disagreements(dev.nitrate.core.playback.DevicePlays.rows(c.capabilities, it)) } ?: 0
        if (disagree > 0) {
            group("Formats")
            item {
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(DevicePlaysRoute) },
                    headlineContent = { Text("Warning: $disagree disagree") },
                    supportingContent = { Text("What this device plays") },
                    trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
                )
            }
        }
        val outputs = settings?.let { Checkup.outputs(it, facts?.output) }.orEmpty()
        if (outputs.size > 1 || outputs.any { !it.inUse }) {
            group("Audio outputs")
            items(outputs, key = { "out/${it.key}" }) { o ->
                ListItem(
                    headlineContent = { Text(o.label + if (o.inUse) " · in use" else "") },
                    supportingContent = { Text(Checkup.outputDetail(o) { ms -> dev.nitrate.mobile.platform.formatDate(ms) }) },
                )
            }
        }
        if (phoneChecks) {
            group("Your TV")
            item {
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(PhoneCheckRoute()) },
                    headlineContent = { Text(dev.nitrate.core.setup.PhoneCheck.TITLE) },
                    supportingContent = { Text("TV and receiver check, then audio sync · with Nitrate open on the TV") },
                    trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
                )
            }
            item {
                Text(
                    "The TV's other checks: Settings › Checkup on the TV",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        if (newSteps.isNotEmpty()) {
            group("New since your setup")
            item {
                ListItem(
                    modifier = Modifier.clickable { c.setup.runOnly(newSteps.toSet()) },
                    headlineContent = { Text(newSteps.joinToString(" · ") { it.title }) },
                    supportingContent = { Text("Only these · nothing else asked again") },
                    trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
                )
            }
        }
        val s = settings
        val snap = snapshot
        val undo = if (s != null && snap != null) SettingsUndo.changes(s, snap) else emptyList()
        if (snap != null && undo.isNotEmpty()) {
            group("Undo")
            item {
                ListItem(
                    modifier = Modifier.clickable { confirmUndo = true },
                    headlineContent = { Text("Settings from before ${Checkup.partTitle(snap.part)}") },
                    supportingContent = { Text("${dev.nitrate.mobile.platform.formatDate(snap.atMs)} · ${undo.size} ${if (undo.size == 1) "change" else "changes"}") },
                )
            }
        }
        item { Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }

    val s = settings
    val snap = snapshot
    if (confirmUndo && s != null && snap != null) NitrateDialog(
        onDismissRequest = { confirmUndo = false },
        title = { Text("Put these back?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SettingsUndo.changes(s, snap).forEach { d -> Text("${d.setting}: ${d.from} → ${d.to}", style = MaterialTheme.typography.bodyMedium) }
                Text("Check results are kept", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { confirmUndo = false; scope.launch { c.playbackSettings.undoChecks() } }) { Text("Put back") } },
        dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text("Keep them") } },
    )
}
