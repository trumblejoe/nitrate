package dev.raven.tv.ui.settings

import dev.raven.android.words.said
import dev.raven.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.backup.DeviceBackupManager
import dev.raven.android.backup.RestorePreview
import dev.raven.android.backup.SettingsRepairs
import dev.raven.core.backup.BackupSummary
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.lists.TvDialog
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.platform.LocalContext
import dev.raven.tv.R

@Composable
internal fun age(savedAtMs: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = (now - savedAtMs) / 60_000
    return when {
        minutes < 1 -> stringResource(R.string.device_backup_age_just_now)
        minutes < 60 -> stringResource(R.string.device_backup_age_minutes, minutes)
        minutes < 48 * 60 -> stringResource(R.string.device_backup_age_hours, minutes / 60)
        else -> stringResource(R.string.device_backup_age_days, minutes / (24 * 60))
    }
}

@Composable
internal fun title(b: BackupSummary, thisDevice: String) = if (b.deviceId == thisDevice) stringResource(R.string.device_backup_this_tv_before) else b.deviceName

/**
 * Asked once after signing in on a TV that hasn't backed up for this account: set it up like one
 * of the user's other devices (after seeing the differences), or not now.
 */
@Composable
fun BackupPrompt(manager: DeviceBackupManager) {
    val offer by manager.offer.collectAsState()
    val scope = rememberCoroutineScope()
    val o = offer ?: return
    RestoreChooser(
        title = stringResource(R.string.device_backup_set_up_like),
        intro = null,
        backups = o.backups,
        manager = manager,
        dismissLabel = stringResource(R.string.device_backup_not_now),
        onDismiss = { scope.launch { manager.notNow() } },
        onApplied = {},
    )
}

/** Said once after a settings file on this TV was damaged: what became of it (`SettingsRepairs`). */
@Composable
fun SettingsRepairPrompt(repairs: SettingsRepairs) {
    val lines = repairs.notice.collectAsState(null).value ?: return
    val scope = rememberCoroutineScope()
    val done: () -> Unit = { scope.launch { repairs.dismiss() } }
    val ok = remember { FocusRequester() }
    TvDialog(done) {
        Text(stringResource(R.string.settings_repair_title), style = MaterialTheme.typography.headlineSmall)
        lines.forEach { Text(it.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        ListItem(selected = false, onClick = done, headlineContent = { Text(stringResource(R.string.device_backup_ok)) }, modifier = Modifier.focusRequester(ok))
        // Inside the panel: it's a window of its own, and OK is only there once that is drawn.
        TakeFocus(ok)
    }
}

@Composable
internal fun RestoreChooser(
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
    val first = remember { FocusRequester() }
    val unreadable = stringResource(R.string.device_backup_unreadable)
    preview?.let { p ->
        DifferencesDialog(p, onApply = { chosen -> scope.launch { manager.apply(chosen); preview = null; onApplied() } }, onBack = { preview = null })
        return
    }
    TvDialog(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        intro?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        backups.forEachIndexed { i, b ->
            ListItem(
                selected = false,
                onClick = { message = null; scope.launch { preview = runCatching { manager.preview(b) }.getOrNull() ?: run { message = unreadable; null } } },
                headlineContent = { Text(title(b, manager.deviceId)) },
                supportingContent = { Text(stringResource(R.string.device_backup_backup_line, b.appLabel.text(), b.model, age(b.savedAtMs))) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
        ListItem(selected = false, onClick = onDismiss, headlineContent = { Text(dismissLabel) })
        TakeFocus(first)
    }
}

/**
 * What restoring would change, setting by setting. Another device's TV and sound system are left out
 * unless "Same TV and sound system" is turned on; [onApply] gets the restore as chosen.
 */
@Composable
internal fun DifferencesDialog(preview: RestorePreview, onApply: (RestorePreview) -> Unit, onBack: () -> Unit) {
    var sameRoom by remember(preview) { mutableStateOf(false) }
    val room = preview.withRoom
    val chosen = room?.takeIf { sameRoom } ?: preview
    DifferencesPanel(
        intro = "${preview.source.deviceName} · ${age(preview.source.savedAtMs)}".let { if (preview.sameModel) stringResource(R.string.device_backup_same_model, it) else it },
        differences = chosen.differences,
        onApply = { onApply(chosen) },
        onBack = onBack,
        choice = room?.let {
            { ToggleRow(stringResource(R.string.device_backup_same_room), sameRoom, stringResource(R.string.device_backup_same_room_detail)) { on -> sameRoom = on } }
        },
    )
}

/**
 * A Differences list before anything is applied: Apply and Back first, then every change grouped
 * by section, after [choice] (what else to bring) where there is one; each line is focusable so the D-pad scrolls through them.
 */
@Composable
internal fun DifferencesPanel(intro: String, differences: List<dev.raven.core.backup.Difference>, onApply: () -> Unit, onBack: () -> Unit, choice: (@Composable () -> Unit)? = null) {
    val apply = remember { FocusRequester() }
    TvDialog(onBack, width = 720) {
        Text(stringResource(R.string.device_backup_differences), style = MaterialTheme.typography.headlineSmall)
        Text(intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        choice?.invoke()
        val n = differences.size
        ListItem(
            selected = false,
            onClick = onApply,
            headlineContent = { Text(if (n == 0) stringResource(R.string.device_backup_ok) else pluralStringResource(R.plurals.device_backup_apply_changes, n, n)) },
            modifier = Modifier.focusRequester(apply),
        )
        ListItem(selected = false, onClick = onBack, headlineContent = { Text(stringResource(R.string.device_backup_back)) })
        if (n == 0) Text(stringResource(R.string.device_backup_already_same))
        differences.groupBy { it.section }.forEach { (section, list) ->
            Text(section.text(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            list.forEach { d ->
                ListItem(
                    selected = false,
                    onClick = {},
                    headlineContent = { Text(d.setting.text()) },
                    supportingContent = { Text(stringResource(R.string.device_backup_from_to, d.from.text(), d.to.text())) },
                )
            }
        }
        TakeFocus(apply)
    }
}

/**
 * Settings → Device backup: when this TV last backed up, back up now, restore from another device; and
 * saved backups (up to three per display profile, locked once saved, grouped by the device that saved
 * them): Save a backup, and for each Restore… (differences first) or Unlock, then Delete… (asked first).
 */
@Composable
fun DeviceBackupScreen(manager: DeviceBackupManager) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val saved by manager.lastSaved.collectAsState(null)
    var status by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<List<BackupSummary>?>(null) }
    val first = remember { FocusRequester() }
    // Saved backups: every profile's, read again after a save or a delete; this device's profile.
    var refresh by remember { mutableStateOf(0) }
    val savedBackups by androidx.compose.runtime.produceState<List<dev.raven.core.backup.SavedBackup>?>(null, refresh) { value = runCatching { manager.savedBackups() }.getOrNull() }
    val profile by androidx.compose.runtime.produceState<Pair<String, String>?>(null, refresh) { value = manager.currentProfile() }
    // Unlocked only while this page is open: leaving it locks them all again.
    var unlocked by remember { mutableStateOf(emptySet<String>()) }
    var acting by remember { mutableStateOf<dev.raven.core.backup.SavedBackup?>(null) }
    var deleting by remember { mutableStateOf<dev.raven.core.backup.SavedBackup?>(null) }
    var savedPreview by remember { mutableStateOf<RestorePreview?>(null) }
    val actFirst = remember { FocusRequester() }
    val deleteFocus = remember { FocusRequester() }
    // After a delete the line focused is gone: focus goes back to Save a backup.
    val saveFocus = remember { FocusRequester() }
    var refocus by remember { mutableStateOf(false) }
    LaunchedEffect(savedBackups, refocus) { if (refocus) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { saveFocus.requestFocus() }.getOrDefault(false)) { refocus = false; return@LaunchedEffect } } } }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 16.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.device_backup_title), style = MaterialTheme.typography.headlineMedium)
            }
        }
        item {
            ListItem(
                selected = false,
                onClick = {
                    status = context.getString(R.string.device_backup_saving)
                    scope.launch { status = manager.backUpNow().fold({ context.getString(R.string.device_backup_saved) }, { context.getString(R.string.save_failed, it.said() ?: context.getString(R.string.device_backup_server_unreachable)) }) }
                },
                headlineContent = { Text(stringResource(R.string.device_backup_back_up_now)) },
                supportingContent = { Text(status ?: saved?.let { stringResource(R.string.device_backup_last_saved, age(it)) } ?: stringResource(R.string.device_backup_not_saved_yet)) },
                modifier = Modifier.widthIn(max = 720.dp).focusRequester(first),
            )
        }
        item {
            ListItem(
                selected = false,
                onClick = {
                    status = null
                    scope.launch {
                        runCatching { manager.backups().filter { it.deviceId != manager.deviceId } }
                            .onSuccess { if (it.isEmpty()) status = context.getString(R.string.device_backup_no_other_devices) else choosing = it }
                            .onFailure { status = context.getString(R.string.device_backup_unreachable) }
                    }
                },
                headlineContent = { Text(stringResource(R.string.device_backup_restore_other)) },
                modifier = Modifier.widthIn(max = 720.dp),
            )
        }
        // Saved backups: up to three per display profile, saved by hand and kept locked.
        item {
            val mine = savedBackups.orEmpty().count { it.profileId == profile?.first }
            Column(Modifier.padding(top = 24.dp, bottom = 4.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.device_backup_saved_backups), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.device_backup_saved_note, dev.raven.core.backup.SavedBackups.MAX),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                profile?.let { (_, name) -> Text(stringResource(R.string.device_backup_profile_count, name, mine, dev.raven.core.backup.SavedBackups.MAX), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            }
        }
        item {
            val full = savedBackups.orEmpty().count { it.profileId == profile?.first } >= dev.raven.core.backup.SavedBackups.MAX
            ListItem(
                selected = false,
                onClick = {
                    if (full) { status = context.getString(R.string.device_backup_profile_full, profile?.second.toString(), dev.raven.core.backup.SavedBackups.MAX); return@ListItem }
                    status = context.getString(R.string.device_backup_saving)
                    scope.launch { status = manager.saveBackup().fold({ context.getString(R.string.device_backup_saved_named, it.name) }, { context.getString(R.string.save_failed, it.said() ?: context.getString(R.string.device_backup_server_unreachable)) }); refresh++ }
                },
                headlineContent = { Text(stringResource(R.string.device_backup_save)) },
                supportingContent = { Text(if (full) stringResource(R.string.device_backup_save_full) else stringResource(R.string.device_backup_save_detail)) },
                modifier = Modifier.widthIn(max = 720.dp).focusRequester(saveFocus),
            )
        }
        val groups = dev.raven.core.backup.SavedBackups.byDevice(savedBackups.orEmpty())
        if (savedBackups != null && groups.isEmpty()) item {
            Text(stringResource(R.string.device_backup_none_saved), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
        }
        groups.forEach { (device, list) ->
            item(key = "dev-" + device.deviceId) {
                Text((if (device.deviceId == manager.deviceId) stringResource(R.string.device_backup_this_tv) else device.deviceName) + " · " + device.appLabel.text(),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            }
            items(list, key = { it.profileId + "|" + it.slot }) { b ->
                val open = (b.profileId + "|" + b.slot) in unlocked
                ListItem(
                    selected = false, onClick = { acting = b },
                    headlineContent = { Text(b.name) },
                    supportingContent = { Text(if (open) stringResource(R.string.device_backup_saved_line_unlocked, b.profileName, age(b.savedAtMs)) else stringResource(R.string.device_backup_saved_line_locked, b.profileName, age(b.savedAtMs))) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    savedPreview?.let { p ->
        DifferencesDialog(p, onApply = { chosen -> scope.launch { manager.apply(chosen); savedPreview = null; status = context.getString(R.string.device_backup_restored) } }, onBack = { savedPreview = null })
    }
    acting?.let { b ->
        val key = b.profileId + "|" + b.slot
        TvDialog({ acting = null }) {
            Text(b.name, style = MaterialTheme.typography.headlineSmall)
            Text(if (key in unlocked) stringResource(R.string.device_backup_detail_unlocked, b.profileName, b.device.deviceName, age(b.savedAtMs)) else stringResource(R.string.device_backup_detail_locked, b.profileName, b.device.deviceName, age(b.savedAtMs)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ListItem(
                selected = false,
                onClick = { scope.launch { savedPreview = runCatching { manager.preview(b) }.getOrNull(); if (savedPreview == null) status = context.getString(R.string.device_backup_unreadable); acting = null } },
                headlineContent = { Text(stringResource(R.string.device_backup_restore)) },
                supportingContent = { Text(stringResource(R.string.device_backup_restore_detail)) },
                modifier = Modifier.focusRequester(actFirst),
            )
            if (key !in unlocked) ListItem(
                selected = false, onClick = { unlocked = unlocked + key },
                headlineContent = { Text(stringResource(R.string.device_backup_unlock)) },
                supportingContent = { Text(stringResource(R.string.device_backup_unlock_detail)) },
            ) else ListItem(
                selected = false, onClick = { deleting = b; acting = null },
                headlineContent = { Text(stringResource(R.string.device_backup_delete_more)) },
                modifier = Modifier.focusRequester(deleteFocus),
            )
        }
        // Unlock is replaced by Delete: focus goes with it rather than being left nowhere.
        if (key in unlocked) LaunchedEffect(key) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { deleteFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
        // The dialog's window comes up a frame or two later: asked until it's there.
        LaunchedEffect(b) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { actFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(30) } }
    }
    deleting?.let { b ->
        dev.raven.tv.ui.pages.ConfirmChange(
            stringResource(R.string.device_backup_delete_title, b.name),
            listOf(stringResource(R.string.device_backup_delete_body, b.profileName, b.device.deviceName)),
            action = stringResource(R.string.device_backup_delete),
            onConfirm = { scope.launch { status = manager.deleteSaved(b).fold({ context.getString(R.string.device_backup_deleted, b.name) }, { context.getString(R.string.device_backup_delete_failed, it.said() ?: context.getString(R.string.device_backup_server_unreachable)) }); refresh++; refocus = true } },
            onDismiss = { deleting = null },
        )
    }
    choosing?.let { list ->
        RestoreChooser(
            title = stringResource(R.string.device_backup_restore_from), intro = null, backups = list, manager = manager, dismissLabel = stringResource(R.string.cancel),
            onDismiss = { choosing = null }, onApplied = { choosing = null; status = context.getString(R.string.device_backup_restored) },
        )
    }
}
