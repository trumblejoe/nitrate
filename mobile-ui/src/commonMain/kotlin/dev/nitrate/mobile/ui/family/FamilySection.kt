package dev.nitrate.mobile.ui.family

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.android.family.FamilyLock
import dev.nitrate.core.family.TitleLock
import dev.nitrate.core.family.TitleLockSettings
import dev.nitrate.mobile.ui.NitrateDialog
import dev.nitrate.mobile.ui.PinDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** How a lock's age reads: "12", "13 (PG-13)", or "Off". */
fun lockAgeLabel(age: Int?): String = age?.let { a -> TitleLock.AGES.firstOrNull { it.first == a }?.second ?: "$a" } ?: "Off"

/**
 * Settings → Family: the parent PIN and the lock on grown-up titles on this device (kept here only,
 * never synced or sent). With a parent PIN set, the page opens only with it, so a child can't change it.
 */
@Composable
fun FamilySection(container: dev.nitrate.android.AppContainer, onLeave: () -> Unit, startOpen: Boolean = false) {
    val family = container.family
    val scope = rememberCoroutineScope()
    val userId = container.server.userId
    val displayProfiles by remember(userId) { userId?.let { container.displaySettings.profiles(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()) }.collectAsState(emptyList())
    val children by container.childTime.allLimits.collectAsState(emptyMap())
    var editing by remember { mutableStateOf<dev.nitrate.core.pages.DisplayProfile?>(null) }
    var suggestEasy by remember { mutableStateOf<String?>(null) }
    val hasPin by family.hasParentPin.collectAsState(null)
    val lock by family.settings.collectAsState(TitleLockSettings())
    val unlocks by family.unlocks.collectAsState()
    var open by remember { mutableStateOf(startOpen) }
    var setting by remember { mutableStateOf(false) }
    var choosingAge by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }

    if (hasPin == null) return
    if (hasPin == true && !open) {
        PinDialog("Parent PIN", check = family::checkParent, onDone = { open = true }, onDismiss = onLeave, tryAgainAt = family.tryAgainAt)
        return
    }
    Column {
        if (hasPin != true) {
            Line("Set a parent PIN", "Needed to lock grown-up titles") { setting = true }
        } else {
            Heading("Locked titles")
            Line("Lock titles rated above", lockAgeLabel(lock.aboveAge)) { choosingAge = true }
            if (lock.on) {
                ListItem(
                    modifier = Modifier.toggleable(lock.lockUnrated, role = androidx.compose.ui.semantics.Role.Switch) { v -> scope.launch { family.setSettings(lock.copy(lockUnrated = v)) } },
                    headlineContent = { Text("Lock unrated films and shows") },
                    trailingContent = { Switch(checked = lock.lockUnrated, onCheckedChange = null) },
                )
                val shown = unlocks.everything(dev.nitrate.android.nowMs())
                Line(if (shown) "Lock them again now" else "Show locked titles", if (shown) "Shown for now" else "For 2 hours, or until this device sleeps") {
                    if (shown) family.relock() else family.unlockEverything()
                }
            }
            Heading("Children's profiles")
            if (displayProfiles.isEmpty()) ListItem(headlineContent = { Text("Make a display profile for each child first") }, supportingContent = { Text("Settings → Display profile") })
            displayProfiles.forEach { p ->
                val limits = userId?.let { children[container.childKey(it, p.id)] }
                Line(p.name, limits?.let { "Child · " + dev.nitrate.core.family.ChildChoices.summary(it) } ?: "Grown-up") { editing = p }
            }
            Heading("Parent PIN")
            Line("Change parent PIN", null) { setting = true }
            Line("Remove parent PIN", "Unlocks every title") { removing = true }
        }
    }
    if (setting) PinDialog("New parent PIN", confirm = true, check = { true }, onDone = { pin -> open = true; setting = false; scope.launch { family.setParentPin(pin) } }, onDismiss = { setting = false })
    if (choosingAge) NitrateDialog(
        onDismissRequest = { choosingAge = false },
        title = { Text("Lock titles rated above") },
        text = {
            Column {
                (listOf<Int?>(null) + TitleLock.AGES.map { it.first }).forEach { age ->
                    ListItem(
                        modifier = Modifier.clickable { scope.launch { family.setSettings(lock.copy(aboveAge = age)); choosingAge = false } },
                        headlineContent = { Text(if (age == 0) "Lock everything rated" else lockAgeLabel(age)) },
                        trailingContent = if (age == lock.aboveAge) { { Text("Chosen", color = MaterialTheme.colorScheme.primary) } } else null,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosingAge = false }) { Text("Close") } },
    )
    editing?.let { p ->
        val key = userId?.let { container.childKey(it, p.id) } ?: return@let
        ChildLimitsDialog(p.name, children[key], onChange = { limits ->
            val wasChild = children[key] != null
            scope.launch {
                container.childTime.setLimits(key, limits)
                // A child's profile in use here: easy mode suggested once, never turned on by itself.
                if (!wasChild && limits != null && container.displaySettings.activeProfile(userId).first() == p.id &&
                    !container.displaySettings.prefs(userId).first().easyMode) suggestEasy = p.name
            }
        }, onDismiss = { editing = null })
    }
    suggestEasy?.let { name ->
        NitrateDialog(
            onDismissRequest = { suggestEasy = null },
            title = { Text("Easy mode for $name too?") },
            text = { Text("Bigger words, fewer menus.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { userId?.let { u -> container.displaySettings.savePrefs(u, container.displaySettings.prefs(u).first().withEasyMode(true)) }; suggestEasy = null }
                }) { Text("Use easy mode") }
            },
            dismissButton = { TextButton(onClick = { suggestEasy = null }) { Text("Not now") } },
        )
    }
    if (removing) NitrateDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove the parent PIN?") },
        text = { Text("Every title unlocks on this device.") },
        confirmButton = { TextButton(onClick = { removing = false; scope.launch { family.setParentPin(null); onLeave() } }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Keep it") } },
    )
}

@Composable
private fun Heading(title: String) =
    Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp))

@Composable
private fun Line(title: String, detail: String?, onClick: () -> Unit) = ListItem(
    modifier = Modifier.clickable(onClick = onClick),
    headlineContent = { Text(title) },
    supportingContent = detail?.let { { Text(it) } },
)

/** One display profile's limits: whether it's a child's, then each limit tapped through its choices. */
@Composable
fun ChildLimitsDialog(name: String, limits: dev.nitrate.core.family.ChildLimits?, onChange: (dev.nitrate.core.family.ChildLimits?) -> Unit, onDismiss: () -> Unit) {
    val c = dev.nitrate.core.family.ChildChoices
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(name) },
        text = {
            Column {
                ListItem(
                    modifier = Modifier.toggleable(limits != null, role = androidx.compose.ui.semantics.Role.Switch) { on -> onChange(if (on) dev.nitrate.core.family.ChildLimits() else null) },
                    headlineContent = { Text("Child's profile") },
                    supportingContent = { Text("Screen time and bedtime") },
                    trailingContent = { Switch(checked = limits != null, onCheckedChange = null) },
                )
                if (limits != null) {
                    @Composable fun Choice(label: String, value: String, next: () -> dev.nitrate.core.family.ChildLimits) = ListItem(
                        modifier = Modifier.clickable { onChange(next()) },
                        headlineContent = { Text(label) },
                        trailingContent = { Text(value, color = MaterialTheme.colorScheme.primary) },
                    )
                    Choice("School days", c.allowanceLabel(limits.schoolDayMinutes)) { limits.copy(schoolDayMinutes = c.next(c.allowance, limits.schoolDayMinutes)) }
                    Choice("Weekends", c.allowanceLabel(limits.weekendMinutes)) { limits.copy(weekendMinutes = c.next(c.allowance, limits.weekendMinutes)) }
                    Choice("Bedtime", c.bedtimeLabel(limits.bedtime)) { limits.copy(bedtime = c.next(c.bedtime, limits.bedtime)) }
                    Choice("Wake up", dev.nitrate.core.family.ScreenTime.clockLabel(limits.wakeUp)) { limits.copy(wakeUp = c.next(c.wakeUp, limits.wakeUp)) }
                    Choice("One more at bedtime", c.oneMoreLabel(limits.oneMoreMinutes)) { limits.copy(oneMoreMinutes = c.next(c.oneMore, limits.oneMoreMinutes)) }
                    ListItem(
                        modifier = Modifier.toggleable(limits.windDown, role = androidx.compose.ui.semantics.Role.Switch) { onChange(limits.copy(windDown = it)) },
                        headlineContent = { Text("Wind down") },
                        supportingContent = { Text("The last minutes dimmer and quieter") },
                        trailingContent = { Switch(checked = limits.windDown, onCheckedChange = null) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}
