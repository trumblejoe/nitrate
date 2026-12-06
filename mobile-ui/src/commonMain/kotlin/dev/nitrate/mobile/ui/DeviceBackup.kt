package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import dev.nitrate.android.backup.DeviceBackupManager
import dev.nitrate.android.backup.RestorePreview
import dev.nitrate.core.backup.BackupSummary
import dev.nitrate.core.backup.Difference
import dev.nitrate.mobile.platform.rememberFilePickers
import kotlinx.coroutines.launch

/** "When" in words, for backups. */
fun backupAge(savedAtMs: Long, now: Long = dev.nitrate.android.nowMs()): String {
    val minutes = (now - savedAtMs) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

fun backupTitle(b: BackupSummary, thisDevice: String) =
    if (b.deviceId == thisDevice) "This device (saved before)" else b.deviceName

/**
 * Asked once after signing in on a device that hasn't backed up for this account: set it up like
 * one of the user's other devices (after seeing the differences), or not now.
 */
@Composable
fun BackupPrompt(manager: DeviceBackupManager) {
    val offer by manager.offer.collectAsState()
    val scope = rememberCoroutineScope()
    val o = offer ?: return
    RestoreChooser(
        title = "Set this device up like…",
        intro = null,
        backups = o.backups,
        manager = manager,
        dismissLabel = "Not now",
        onDismiss = { scope.launch { manager.notNow() } },
        onApplied = {},
    )
}

/** The list of backups, then the differences for the chosen one, then apply. */
@Composable
fun RestoreChooser(
    title: String,
    intro: String?,
    backups: List<BackupSummary>,
    manager: DeviceBackupManager,
    dismissLabel: String,
    onDismiss: () -> Unit,
    onApplied: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    preview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); preview = null; onApplied() } }, onBack = { preview = null })
        return
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                intro?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                val diffList = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.heightIn(max = 360.dp).fadingEdges(diffList), state = diffList) {
                    items(backups, key = { it.deviceId }) { b ->
                        ListItem(
                            modifier = Modifier.clickable {
                                message = null
                                scope.launch { preview = runCatching { manager.preview(b) }.getOrNull() ?: run { message = "Could not read that backup"; null } }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(backupTitle(b, manager.deviceId)) },
                            supportingContent = { Text("${b.appLabel} · ${b.model} · saved ${backupAge(b.savedAtMs)}") },
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

/** What restoring would change, setting by setting, before anything is applied. */
@Composable
fun DifferencesDialog(preview: RestorePreview, onApply: () -> Unit, onBack: () -> Unit) {
    NitrateDialog(
        onDismissRequest = onBack,
        title = { Text("Differences") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "From ${preview.source.deviceName}, saved ${backupAge(preview.source.savedAtMs)}" +
                        if (preview.sameModel) " · with codec tests" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview.differences.isEmpty()) {
                    Text("No differences")
                } else {
                    DifferenceList(preview.differences, Modifier.heightIn(max = 380.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onApply) {
                Text(if (preview.differences.isEmpty()) "OK" else "Apply ${preview.differences.size} change${if (preview.differences.size == 1) "" else "s"}")
            }
        },
        dismissButton = { TextButton(onClick = onBack) { Text("Back") } },
    )
}

@Composable
fun DifferenceList(differences: List<Difference>, modifier: Modifier = Modifier) {
    FadingLazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        differences.groupBy { it.section }.forEach { (section, list) ->
            item(key = "h:$section") {
                Text(section, style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 6.dp))
            }
            items(list, key = { "${it.section}:${it.setting}" }) { d ->
                Column {
                    Text(d.setting, style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(d.from, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("→", style = MaterialTheme.typography.bodySmall)
                        Text(d.to, style = MaterialTheme.typography.bodySmall, color = accentColor())
                    }
                }
            }
        }
    }
}

/** Settings: when this device last backed up, back up now, restore from another device, and files. */
@Composable
fun DeviceBackupSection(manager: DeviceBackupManager) {
    val scope = rememberCoroutineScope()
    val saved by manager.lastSaved.collectAsState(null)
    var status by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<List<BackupSummary>?>(null) }
    var filePreview by remember { mutableStateOf<RestorePreview?>(null) }
    val pickers = rememberFilePickers(
        onOpened = { bytes -> scope.launch { filePreview = manager.previewFile(bytes) ?: run { status = "That file is not a Nitrate settings backup"; null } } },
        onResult = { status = it },
    )
    Column {
        ListItem(
            headlineContent = { Text("Backed up to your server") },
            supportingContent = { Text(status ?: saved?.let { "Last saved ${backupAge(it)}" } ?: "Not saved yet from this device") },
            trailingContent = {
                OutlinedButton(onClick = {
                    status = "Saving…"
                    scope.launch { status = manager.backUpNow().fold({ "Saved" }, { "Could not save: ${it.message ?: "server unreachable"}" }) }
                }) { Text("Back up now") }
            },
        )
        ListItem(
            modifier = Modifier.clickable {
                status = null
                scope.launch {
                    runCatching { manager.backups().filter { it.deviceId != manager.deviceId } }
                        .onSuccess { if (it.isEmpty()) status = "No other devices have backed up yet" else choosing = it }
                        .onFailure { status = "Could not reach your server" }
                }
            },
            headlineContent = { Text("Restore from another device") },
            trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
        )
        ListItem(
            modifier = Modifier.clickable { scope.launch { pickers.save("nitrate-settings.json", "text/plain", manager.exportFile()) } },
            headlineContent = { Text("Export to a file") },
            supportingContent = { Text("Excludes PINs and scripts") },
        )
        ListItem(
            modifier = Modifier.clickable { status = null; pickers.open() },
            headlineContent = { Text("Import from a file") },
        )
        SavedBackupsSection(manager, onStatus = { status = it })
    }
    choosing?.let { list ->
        RestoreChooser(
            title = "Restore from…", intro = null, backups = list, manager = manager, dismissLabel = "Cancel",
            onDismiss = { choosing = null }, onApplied = { choosing = null; status = "Restored" },
        )
    }
    filePreview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); filePreview = null; status = "Restored" } }, onBack = { filePreview = null })
    }
}

/**
 * Saved backups: up to three per display profile, saved by hand and kept locked on the server; listed
 * by the device that saved them. Each: Restore (differences first), or Unlock, then Delete (asked
 * first). Unlocked only while this page is open.
 */
@Composable
private fun SavedBackupsSection(manager: DeviceBackupManager, onStatus: (String?) -> Unit) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableStateOf(0) }
    val saved by androidx.compose.runtime.produceState<List<dev.nitrate.core.backup.SavedBackup>?>(null, refresh) { value = runCatching { manager.savedBackups() }.getOrNull() }
    val profile by androidx.compose.runtime.produceState<Pair<String, String>?>(null, refresh) { value = manager.currentProfile() }
    var unlocked by remember { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf<dev.nitrate.core.backup.SavedBackup?>(null) }
    var preview by remember { mutableStateOf<RestorePreview?>(null) }
    val max = dev.nitrate.core.backup.SavedBackups.MAX
    val mine = saved.orEmpty().count { it.profileId == profile?.first }
    Column(Modifier.padding(top = 16.dp)) {
        Text("Saved backups", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        Text("Up to $max per display profile, kept locked on your server until you unlock and delete one." + (profile?.let { " “${it.second}” has $mine of $max." } ?: ""),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        ListItem(
            headlineContent = { Text("Save a backup") },
            supportingContent = { Text(if (mine >= max) "Full: unlock and delete one to save another" else "This device's settings and its display profile's") },
            trailingContent = {
                OutlinedButton(enabled = profile != null && mine < max, onClick = {
                    onStatus("Saving…")
                    scope.launch { onStatus(manager.saveBackup().fold({ "Saved ${it.name}" }, { "Could not save: ${it.message ?: "server unreachable"}" })); refresh++ }
                }) { Text("Save") }
            },
        )
        val groups = dev.nitrate.core.backup.SavedBackups.byDevice(saved.orEmpty())
        if (saved != null && groups.isEmpty()) Text("None saved yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        groups.forEach { (device, list) ->
            Text((if (device.deviceId == manager.deviceId) "This device" else device.deviceName) + " · " + device.appLabel,
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            list.forEach { b ->
                val key = b.profileId + "|" + b.slot
                val open = key in unlocked
                ListItem(
                    headlineContent = { Text(b.name) },
                    supportingContent = { Text("${b.profileName} · saved ${backupAge(b.savedAtMs)} · ${if (open) "Unlocked" else "Locked"}") },
                    trailingContent = {
                        androidx.compose.foundation.layout.Row {
                            TextButton(onClick = { scope.launch { preview = runCatching { manager.preview(b) }.getOrNull(); if (preview == null) onStatus("Could not read that backup") } }) { Text("Restore") }
                            if (open) TextButton(onClick = { deleting = b }) { Text("Delete") }
                            else TextButton(onClick = { unlocked = unlocked + key }) { Text("Unlock") }
                        }
                    },
                )
            }
        }
    }
    preview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); preview = null; onStatus("Restored") } }, onBack = { preview = null })
    }
    deleting?.let { b ->
        NitrateDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete ${b.name}?") },
            text = { Text("${b.profileName}'s saved backup from ${b.device.deviceName} is removed from your server. It cannot be recovered.") },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { onStatus(manager.deleteSaved(b).fold({ "Deleted ${b.name}" }, { "Could not delete: ${it.message ?: "server unreachable"}" })); refresh++ } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } },
        )
    }
}
