package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.core.words.code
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
import dev.nitrate.android.backup.SettingsRepairs
import dev.nitrate.core.backup.BackupSummary
import dev.nitrate.core.backup.Difference
import dev.nitrate.mobile.platform.rememberFilePickers
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.device_backup_age_days
import dev.nitrate.mobile.ui.res.device_backup_age_hours
import dev.nitrate.mobile.ui.res.device_backup_age_just_now
import dev.nitrate.mobile.ui.res.device_backup_age_minutes
import dev.nitrate.mobile.ui.res.device_backup_apply_changes
import dev.nitrate.mobile.ui.res.device_backup_back
import dev.nitrate.mobile.ui.res.device_backup_back_up_now
import dev.nitrate.mobile.ui.res.device_backup_backed_up
import dev.nitrate.mobile.ui.res.device_backup_backup_line
import dev.nitrate.mobile.ui.res.device_backup_could_not_reach
import dev.nitrate.mobile.ui.res.device_backup_delete
import dev.nitrate.mobile.ui.res.device_backup_delete_failed
import dev.nitrate.mobile.ui.res.device_backup_delete_text
import dev.nitrate.mobile.ui.res.device_backup_delete_title
import dev.nitrate.mobile.ui.res.device_backup_deleted
import dev.nitrate.mobile.ui.res.device_backup_differences
import dev.nitrate.mobile.ui.res.device_backup_export
import dev.nitrate.mobile.ui.res.device_backup_export_detail
import dev.nitrate.mobile.ui.res.device_backup_from_saved
import dev.nitrate.mobile.ui.res.device_backup_from_saved_codec
import dev.nitrate.mobile.ui.res.device_backup_full
import dev.nitrate.mobile.ui.res.device_backup_import
import dev.nitrate.mobile.ui.res.device_backup_last_saved
import dev.nitrate.mobile.ui.res.device_backup_locked
import dev.nitrate.mobile.ui.res.device_backup_no_differences
import dev.nitrate.mobile.ui.res.device_backup_no_other_devices
import dev.nitrate.mobile.ui.res.device_backup_none_saved
import dev.nitrate.mobile.ui.res.device_backup_not_a_backup
import dev.nitrate.mobile.ui.res.device_backup_not_now
import dev.nitrate.mobile.ui.res.device_backup_not_saved_yet
import dev.nitrate.mobile.ui.res.device_backup_ok
import dev.nitrate.mobile.ui.res.device_backup_read_failed
import dev.nitrate.mobile.ui.res.device_backup_restore
import dev.nitrate.mobile.ui.res.device_backup_restore_from
import dev.nitrate.mobile.ui.res.device_backup_restore_from_other
import dev.nitrate.mobile.ui.res.device_backup_restored
import dev.nitrate.mobile.ui.res.device_backup_save
import dev.nitrate.mobile.ui.res.device_backup_save_a_backup
import dev.nitrate.mobile.ui.res.device_backup_save_detail
import dev.nitrate.mobile.ui.res.device_backup_saved
import dev.nitrate.mobile.ui.res.device_backup_saved_backups
import dev.nitrate.mobile.ui.res.device_backup_saved_line
import dev.nitrate.mobile.ui.res.device_backup_saved_name
import dev.nitrate.mobile.ui.res.device_backup_saved_note
import dev.nitrate.mobile.ui.res.device_backup_saved_note_profile
import dev.nitrate.mobile.ui.res.device_backup_saving
import dev.nitrate.mobile.ui.res.device_backup_server_unreachable
import dev.nitrate.mobile.ui.res.device_backup_set_up_like
import dev.nitrate.mobile.ui.res.device_backup_this_device
import dev.nitrate.mobile.ui.res.device_backup_this_device_saved_before
import dev.nitrate.mobile.ui.res.device_backup_unlock
import dev.nitrate.mobile.ui.res.device_backup_unlocked
import dev.nitrate.mobile.ui.res.save_failed
import dev.nitrate.mobile.ui.res.settings_repair_title
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** "When" in words, for backups. */
@Composable
fun backupAge(savedAtMs: Long, now: Long = dev.nitrate.android.nowMs()): String {
    val minutes = (now - savedAtMs) / 60_000
    return when {
        minutes < 1 -> stringResource(Res.string.device_backup_age_just_now)
        minutes < 60 -> stringResource(Res.string.device_backup_age_minutes, minutes)
        minutes < 48 * 60 -> stringResource(Res.string.device_backup_age_hours, minutes / 60)
        else -> (minutes / (24 * 60)).toInt().let { pluralStringResource(Res.plurals.device_backup_age_days, it, it) }
    }
}

@Composable
fun backupTitle(b: BackupSummary, thisDevice: String) =
    if (b.deviceId == thisDevice) stringResource(Res.string.device_backup_this_device_saved_before) else b.deviceName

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
        title = stringResource(Res.string.device_backup_set_up_like),
        intro = null,
        backups = o.backups,
        manager = manager,
        dismissLabel = stringResource(Res.string.device_backup_not_now),
        onDismiss = { scope.launch { manager.notNow() } },
        onApplied = {},
    )
}

/** Said once after a settings file on this device was damaged: what became of it (`SettingsRepairs`). */
@Composable
fun SettingsRepairPrompt(repairs: SettingsRepairs) {
    val lines = repairs.notice.collectAsState(null).value ?: return
    val scope = rememberCoroutineScope()
    val done: () -> Unit = { scope.launch { repairs.dismiss() } }
    NitrateDialog(
        onDismissRequest = done,
        title = { Text(stringResource(Res.string.settings_repair_title)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { lines.forEach { Text(it.text()) } } },
        confirmButton = { TextButton(onClick = done) { Text(stringResource(Res.string.device_backup_ok)) } },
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
                                scope.launch { preview = runCatching { manager.preview(b) }.getOrNull() ?: run { message = getString(Res.string.device_backup_read_failed); null } }
                            },
                            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                            headlineContent = { Text(backupTitle(b, manager.deviceId)) },
                            supportingContent = { Text(stringResource(Res.string.device_backup_backup_line, b.appLabel.text(), b.model, backupAge(b.savedAtMs))) },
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
        title = { Text(stringResource(Res.string.device_backup_differences)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (preview.sameModel) stringResource(Res.string.device_backup_from_saved_codec, preview.source.deviceName, backupAge(preview.source.savedAtMs))
                    else stringResource(Res.string.device_backup_from_saved, preview.source.deviceName, backupAge(preview.source.savedAtMs)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (preview.differences.isEmpty()) {
                    Text(stringResource(Res.string.device_backup_no_differences))
                } else {
                    DifferenceList(preview.differences, Modifier.heightIn(max = 380.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onApply) {
                Text(if (preview.differences.isEmpty()) stringResource(Res.string.device_backup_ok) else pluralStringResource(Res.plurals.device_backup_apply_changes, preview.differences.size, preview.differences.size))
            }
        },
        dismissButton = { TextButton(onClick = onBack) { Text(stringResource(Res.string.device_backup_back)) } },
    )
}

@Composable
fun DifferenceList(differences: List<Difference>, modifier: Modifier = Modifier) {
    FadingLazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        differences.groupBy { it.section }.forEach { (section, list) ->
            item(key = "h:${section.code()}") {
                Text(section.text(), style = MaterialTheme.typography.labelLarge, color = accentColor(), modifier = Modifier.padding(top = 6.dp))
            }
            items(list, key = { "${it.section.code()}:${it.setting.code()}" }) { d ->
                Column {
                    Text(d.setting.text(), style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(d.from.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("→", style = MaterialTheme.typography.bodySmall)
                        Text(d.to.text(), style = MaterialTheme.typography.bodySmall, color = accentColor())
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
        onOpened = { bytes -> scope.launch { filePreview = manager.previewFile(bytes) ?: run { status = getString(Res.string.device_backup_not_a_backup); null } } },
        onResult = { status = it },
    )
    val savingText = stringResource(Res.string.device_backup_saving)
    val restoredText = stringResource(Res.string.device_backup_restored)
    Column {
        ListItem(
            headlineContent = { Text(stringResource(Res.string.device_backup_backed_up)) },
            supportingContent = { Text(status ?: saved?.let { stringResource(Res.string.device_backup_last_saved, backupAge(it)) } ?: stringResource(Res.string.device_backup_not_saved_yet)) },
            trailingContent = {
                OutlinedButton(onClick = {
                    status = savingText
                    scope.launch { status = manager.backUpNow().fold({ getString(Res.string.device_backup_saved) }, { getString(Res.string.save_failed, it.said() ?: getString(Res.string.device_backup_server_unreachable)) }) }
                }) { Text(stringResource(Res.string.device_backup_back_up_now)) }
            },
        )
        ListItem(
            modifier = Modifier.clickable {
                status = null
                scope.launch {
                    runCatching { manager.backups().filter { it.deviceId != manager.deviceId } }
                        .onSuccess { if (it.isEmpty()) status = getString(Res.string.device_backup_no_other_devices) else choosing = it }
                        .onFailure { status = getString(Res.string.device_backup_could_not_reach) }
                }
            },
            headlineContent = { Text(stringResource(Res.string.device_backup_restore_from_other)) },
            trailingContent = { Chevron() },
        )
        ListItem(
            modifier = Modifier.clickable { scope.launch { pickers.save("nitrate-settings.json", "text/plain", manager.exportFile()) } },
            headlineContent = { Text(stringResource(Res.string.device_backup_export)) },
            supportingContent = { Text(stringResource(Res.string.device_backup_export_detail)) },
        )
        ListItem(
            modifier = Modifier.clickable { status = null; pickers.open() },
            headlineContent = { Text(stringResource(Res.string.device_backup_import)) },
        )
        SavedBackupsSection(manager, onStatus = { status = it })
    }
    choosing?.let { list ->
        RestoreChooser(
            title = stringResource(Res.string.device_backup_restore_from), intro = null, backups = list, manager = manager, dismissLabel = stringResource(Res.string.cancel),
            onDismiss = { choosing = null }, onApplied = { choosing = null; status = restoredText },
        )
    }
    filePreview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); filePreview = null; status = getString(Res.string.device_backup_restored) } }, onBack = { filePreview = null })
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
    val savingText = stringResource(Res.string.device_backup_saving)
    Column(Modifier.padding(top = 16.dp)) {
        Text(stringResource(Res.string.device_backup_saved_backups), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
        Text(profile?.let { stringResource(Res.string.device_backup_saved_note_profile, max, it.second, mine) } ?: stringResource(Res.string.device_backup_saved_note, max),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        ListItem(
            headlineContent = { Text(stringResource(Res.string.device_backup_save_a_backup)) },
            supportingContent = { Text(if (mine >= max) stringResource(Res.string.device_backup_full) else stringResource(Res.string.device_backup_save_detail)) },
            trailingContent = {
                OutlinedButton(enabled = profile != null && mine < max, onClick = {
                    onStatus(savingText)
                    scope.launch { onStatus(manager.saveBackup().fold({ getString(Res.string.device_backup_saved_name, it.name) }, { getString(Res.string.save_failed, it.said() ?: getString(Res.string.device_backup_server_unreachable)) })); refresh++ }
                }) { Text(stringResource(Res.string.device_backup_save)) }
            },
        )
        val groups = dev.nitrate.core.backup.SavedBackups.byDevice(saved.orEmpty())
        if (saved != null && groups.isEmpty()) Text(stringResource(Res.string.device_backup_none_saved), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        groups.forEach { (device, list) ->
            Text((if (device.deviceId == manager.deviceId) stringResource(Res.string.device_backup_this_device) else device.deviceName) + " · " + device.appLabel.text(),
                style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            list.forEach { b ->
                val key = b.profileId + "|" + b.slot
                val open = key in unlocked
                ListItem(
                    headlineContent = { Text(b.name) },
                    supportingContent = { Text(stringResource(Res.string.device_backup_saved_line, b.profileName, backupAge(b.savedAtMs), if (open) stringResource(Res.string.device_backup_unlocked) else stringResource(Res.string.device_backup_locked))) },
                    trailingContent = {
                        androidx.compose.foundation.layout.Row {
                            TextButton(onClick = { scope.launch { preview = runCatching { manager.preview(b) }.getOrNull(); if (preview == null) onStatus(getString(Res.string.device_backup_read_failed)) } }) { Text(stringResource(Res.string.device_backup_restore)) }
                            if (open) TextButton(onClick = { deleting = b }) { Text(stringResource(Res.string.device_backup_delete)) }
                            else TextButton(onClick = { unlocked = unlocked + key }) { Text(stringResource(Res.string.device_backup_unlock)) }
                        }
                    },
                )
            }
        }
    }
    preview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); preview = null; onStatus(getString(Res.string.device_backup_restored)) } }, onBack = { preview = null })
    }
    deleting?.let { b ->
        NitrateDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(Res.string.device_backup_delete_title, b.name)) },
            text = { Text(stringResource(Res.string.device_backup_delete_text, b.profileName, b.device.deviceName)) },
            confirmButton = { TextButton(onClick = { deleting = null; scope.launch { onStatus(manager.deleteSaved(b).fold({ getString(Res.string.device_backup_deleted, b.name) }, { getString(Res.string.device_backup_delete_failed, it.said() ?: getString(Res.string.device_backup_server_unreachable)) })); refresh++ } }) { Text(stringResource(Res.string.device_backup_delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
