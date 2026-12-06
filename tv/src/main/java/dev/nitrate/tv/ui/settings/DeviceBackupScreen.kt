package dev.nitrate.tv.ui.settings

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
import dev.nitrate.android.backup.DeviceBackupManager
import dev.nitrate.android.backup.RestorePreview
import dev.nitrate.core.backup.BackupSummary
import dev.nitrate.tv.ui.lists.TvDialog
import kotlinx.coroutines.launch

internal fun age(savedAtMs: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = (now - savedAtMs) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "$minutes min ago"
        minutes < 48 * 60 -> "${minutes / 60} h ago"
        else -> "${minutes / (24 * 60)} days ago"
    }
}

internal fun title(b: BackupSummary, thisDevice: String) = if (b.deviceId == thisDevice) "This TV (saved before)" else b.deviceName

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
        title = "Set this TV up like…",
        intro = null,
        backups = o.backups,
        manager = manager,
        dismissLabel = "Not now",
        onDismiss = { scope.launch { manager.notNow() } },
        onApplied = {},
    )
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
    preview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); preview = null; onApplied() } }, onBack = { preview = null })
        return
    }
    TvDialog(onDismiss) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        intro?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        backups.forEachIndexed { i, b ->
            ListItem(
                selected = false,
                onClick = { message = null; scope.launch { preview = runCatching { manager.preview(b) }.getOrNull() ?: run { message = "Could not read that backup"; null } } },
                headlineContent = { Text(title(b, manager.deviceId)) },
                supportingContent = { Text("${b.appLabel} · ${b.model} · saved ${age(b.savedAtMs)}") },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
        ListItem(selected = false, onClick = onDismiss, headlineContent = { Text(dismissLabel) })
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** What restoring would change, setting by setting. */
@Composable
internal fun DifferencesDialog(preview: RestorePreview, onApply: () -> Unit, onBack: () -> Unit) = DifferencesPanel(
    intro = "${preview.source.deviceName} · ${age(preview.source.savedAtMs)}" +
        if (preview.sameModel) " · same model: includes test results" else "",
    differences = preview.differences,
    onApply = onApply,
    onBack = onBack,
)

/**
 * A Differences list before anything is applied: Apply and Back first, then every change grouped
 * by section; each line is focusable so the D-pad scrolls through them.
 */
@Composable
internal fun DifferencesPanel(intro: String, differences: List<dev.nitrate.core.backup.Difference>, onApply: () -> Unit, onBack: () -> Unit) {
    val apply = remember { FocusRequester() }
    TvDialog(onBack, width = 720) {
        Text("Differences", style = MaterialTheme.typography.headlineSmall)
        Text(intro, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val n = differences.size
        ListItem(
            selected = false,
            onClick = onApply,
            headlineContent = { Text(if (n == 0) "OK" else "Apply $n change${if (n == 1) "" else "s"}") },
            modifier = Modifier.focusRequester(apply),
        )
        ListItem(selected = false, onClick = onBack, headlineContent = { Text("Back") })
        if (n == 0) Text("Already the same")
        differences.groupBy { it.section }.forEach { (section, list) ->
            Text(section, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
            list.forEach { d ->
                ListItem(
                    selected = false,
                    onClick = {},
                    headlineContent = { Text(d.setting) },
                    supportingContent = { Text("${d.from}  →  ${d.to}") },
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { apply.requestFocus() } }
}

/**
 * Settings → Device backup: when this TV last backed up, back up now, restore from another device; and
 * saved backups (up to three per display profile, locked once saved, grouped by the device that saved
 * them): Save a backup, and for each Restore… (differences first) or Unlock, then Delete… (asked first).
 */
@Composable
fun DeviceBackupScreen(manager: DeviceBackupManager) {
    val scope = rememberCoroutineScope()
    val saved by manager.lastSaved.collectAsState(null)
    var status by remember { mutableStateOf<String?>(null) }
    var choosing by remember { mutableStateOf<List<BackupSummary>?>(null) }
    val first = remember { FocusRequester() }
    // Saved backups: every profile's, read again after a save or a delete; this device's profile.
    var refresh by remember { mutableStateOf(0) }
    val savedBackups by androidx.compose.runtime.produceState<List<dev.nitrate.core.backup.SavedBackup>?>(null, refresh) { value = runCatching { manager.savedBackups() }.getOrNull() }
    val profile by androidx.compose.runtime.produceState<Pair<String, String>?>(null, refresh) { value = manager.currentProfile() }
    // Unlocked only while this page is open: leaving it locks them all again.
    var unlocked by remember { mutableStateOf(emptySet<String>()) }
    var acting by remember { mutableStateOf<dev.nitrate.core.backup.SavedBackup?>(null) }
    var deleting by remember { mutableStateOf<dev.nitrate.core.backup.SavedBackup?>(null) }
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
                Text("Device backup", style = MaterialTheme.typography.headlineMedium)
            }
        }
        item {
            ListItem(
                selected = false,
                onClick = {
                    status = "Saving…"
                    scope.launch { status = manager.backUpNow().fold({ "Saved" }, { "Could not save: ${it.message ?: "the server is unreachable"}" }) }
                },
                headlineContent = { Text("Back up now") },
                supportingContent = { Text(status ?: saved?.let { "Last saved ${age(it)}" } ?: "Not saved yet from this TV") },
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
                            .onSuccess { if (it.isEmpty()) status = "No other devices have backed up yet" else choosing = it }
                            .onFailure { status = "Could not reach your server" }
                    }
                },
                headlineContent = { Text("Restore from another device") },
                modifier = Modifier.widthIn(max = 720.dp),
            )
        }
        // Saved backups: up to three per display profile, saved by hand and kept locked.
        item {
            val mine = savedBackups.orEmpty().count { it.profileId == profile?.first }
            Column(Modifier.padding(top = 24.dp, bottom = 4.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Saved backups", style = MaterialTheme.typography.titleLarge)
                Text("Up to ${dev.nitrate.core.backup.SavedBackups.MAX} per display profile, kept locked on your server until you unlock and delete one.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                profile?.let { (_, name) -> Text("“$name” has $mine of ${dev.nitrate.core.backup.SavedBackups.MAX}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
            }
        }
        item {
            val full = savedBackups.orEmpty().count { it.profileId == profile?.first } >= dev.nitrate.core.backup.SavedBackups.MAX
            ListItem(
                selected = false,
                onClick = {
                    if (full) { status = "“${profile?.second}” already has ${dev.nitrate.core.backup.SavedBackups.MAX}: unlock and delete one to save another"; return@ListItem }
                    status = "Saving…"
                    scope.launch { status = manager.saveBackup().fold({ "Saved ${it.name}" }, { "Could not save: ${it.message ?: "the server is unreachable"}" }); refresh++ }
                },
                headlineContent = { Text("Save a backup") },
                supportingContent = { Text(if (full) "Full: unlock and delete one to save another" else "This TV's settings and its display profile's, locked once saved") },
                modifier = Modifier.widthIn(max = 720.dp).focusRequester(saveFocus),
            )
        }
        val groups = dev.nitrate.core.backup.SavedBackups.byDevice(savedBackups.orEmpty())
        if (savedBackups != null && groups.isEmpty()) item {
            Text("None saved yet", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
        }
        groups.forEach { (device, list) ->
            item(key = "dev-" + device.deviceId) {
                Text((if (device.deviceId == manager.deviceId) "This TV" else device.deviceName) + " · " + device.appLabel,
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            }
            items(list, key = { it.profileId + "|" + it.slot }) { b ->
                val open = (b.profileId + "|" + b.slot) in unlocked
                ListItem(
                    selected = false, onClick = { acting = b },
                    headlineContent = { Text(b.name) },
                    supportingContent = { Text("${b.profileName} · saved ${age(b.savedAtMs)} · ${if (open) "Unlocked" else "Locked"}") },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    savedPreview?.let { p ->
        DifferencesDialog(p, onApply = { scope.launch { manager.apply(p); savedPreview = null; status = "Restored" } }, onBack = { savedPreview = null })
    }
    acting?.let { b ->
        val key = b.profileId + "|" + b.slot
        TvDialog({ acting = null }) {
            Text(b.name, style = MaterialTheme.typography.headlineSmall)
            Text("${b.profileName} · ${b.device.deviceName} · saved ${age(b.savedAtMs)} · ${if (key in unlocked) "unlocked" else "locked"}",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ListItem(
                selected = false,
                onClick = { scope.launch { savedPreview = runCatching { manager.preview(b) }.getOrNull(); if (savedPreview == null) status = "Could not read that backup"; acting = null } },
                headlineContent = { Text("Restore…") },
                supportingContent = { Text("Shows what would change before restoring") },
                modifier = Modifier.focusRequester(actFirst),
            )
            if (key !in unlocked) ListItem(
                selected = false, onClick = { unlocked = unlocked + key },
                headlineContent = { Text("Unlock") },
                supportingContent = { Text("Allows deletion; it locks again when you leave this page") },
            ) else ListItem(
                selected = false, onClick = { deleting = b; acting = null },
                headlineContent = { Text("Delete…") },
                modifier = Modifier.focusRequester(deleteFocus),
            )
        }
        // Unlock is replaced by Delete: focus goes with it rather than being left nowhere.
        if (key in unlocked) LaunchedEffect(key) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { deleteFocus.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
        // The dialog's window comes up a frame or two later: asked until it's there.
        LaunchedEffect(b) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { actFirst.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(30) } }
    }
    deleting?.let { b ->
        dev.nitrate.tv.ui.pages.ConfirmChange(
            "Delete ${b.name}?",
            listOf("${b.profileName}'s saved backup from ${b.device.deviceName} is removed from your server. It cannot be recovered."),
            action = "Delete",
            onConfirm = { scope.launch { status = manager.deleteSaved(b).fold({ "Deleted ${b.name}" }, { "Could not delete: ${it.message ?: "the server is unreachable"}" }); refresh++; refocus = true } },
            onDismiss = { deleting = null },
        )
    }
    choosing?.let { list ->
        RestoreChooser(
            title = "Restore from…", intro = null, backups = list, manager = manager, dismissLabel = "Cancel",
            onDismiss = { choosing = null }, onApplied = { choosing = null; status = "Restored" },
        )
    }
}
