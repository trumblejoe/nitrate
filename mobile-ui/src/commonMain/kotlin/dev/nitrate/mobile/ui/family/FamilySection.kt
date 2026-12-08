package dev.nitrate.mobile.ui.family

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.family_section_add_child
import dev.nitrate.mobile.ui.res.family_section_add_child_detail
import dev.nitrate.mobile.ui.res.family_section_add_none
import dev.nitrate.mobile.ui.res.family_section_add_profiles_of
import dev.nitrate.mobile.ui.res.family_section_add_whose
import dev.nitrate.mobile.ui.res.family_section_bedtime
import dev.nitrate.mobile.ui.res.family_section_change_limits
import dev.nitrate.mobile.ui.res.family_section_change_pin
import dev.nitrate.mobile.ui.res.family_section_child_profile
import dev.nitrate.mobile.ui.res.family_section_child_profile_detail
import dev.nitrate.mobile.ui.res.family_section_child_summary
import dev.nitrate.mobile.ui.res.family_section_children_heading
import dev.nitrate.mobile.ui.res.family_section_chosen
import dev.nitrate.mobile.ui.res.family_section_done
import dev.nitrate.mobile.ui.res.family_section_easy_text
import dev.nitrate.mobile.ui.res.family_section_easy_title
import dev.nitrate.mobile.ui.res.family_section_easy_use
import dev.nitrate.mobile.ui.res.family_section_every_device
import dev.nitrate.mobile.ui.res.family_section_give_15
import dev.nitrate.mobile.ui.res.family_section_give_30
import dev.nitrate.mobile.ui.res.family_section_give_failed
import dev.nitrate.mobile.ui.res.family_section_given
import dev.nitrate.mobile.ui.res.family_section_grown_up
import dev.nitrate.mobile.ui.res.family_section_keep_it
import dev.nitrate.mobile.ui.res.family_section_lock_above
import dev.nitrate.mobile.ui.res.family_section_lock_again
import dev.nitrate.mobile.ui.res.family_section_lock_everything
import dev.nitrate.mobile.ui.res.family_section_lock_off
import dev.nitrate.mobile.ui.res.family_section_lock_unrated
import dev.nitrate.mobile.ui.res.family_section_locked_heading
import dev.nitrate.mobile.ui.res.family_section_new_pin
import dev.nitrate.mobile.ui.res.family_section_no_limits_morning
import dev.nitrate.mobile.ui.res.family_section_no_profiles
import dev.nitrate.mobile.ui.res.family_section_no_profiles_where
import dev.nitrate.mobile.ui.res.family_section_not_now
import dev.nitrate.mobile.ui.res.family_section_ok
import dev.nitrate.mobile.ui.res.family_section_one_more
import dev.nitrate.mobile.ui.res.family_section_other_accounts
import dev.nitrate.mobile.ui.res.family_section_pin_heading
import dev.nitrate.mobile.ui.res.family_section_pin_title
import dev.nitrate.mobile.ui.res.family_section_remove
import dev.nitrate.mobile.ui.res.family_section_remove_pin
import dev.nitrate.mobile.ui.res.family_section_remove_pin_detail
import dev.nitrate.mobile.ui.res.family_section_remove_text
import dev.nitrate.mobile.ui.res.family_section_remove_title
import dev.nitrate.mobile.ui.res.family_section_school_days
import dev.nitrate.mobile.ui.res.family_section_set_pin
import dev.nitrate.mobile.ui.res.family_section_set_pin_detail
import dev.nitrate.mobile.ui.res.family_section_show_locked
import dev.nitrate.mobile.ui.res.family_section_show_locked_detail
import dev.nitrate.mobile.ui.res.family_section_shown_for_now
import dev.nitrate.mobile.ui.res.family_section_wake_up
import dev.nitrate.mobile.ui.res.family_section_watched_today
import dev.nitrate.mobile.ui.res.family_section_weekends
import dev.nitrate.mobile.ui.res.family_section_wind_down
import dev.nitrate.mobile.ui.res.family_section_wind_down_detail
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/** How a lock's age reads: "12", "13 (PG-13)", or "Off". */
@Composable
fun lockAgeLabel(age: Int?): String = age?.let { a -> TitleLock.AGES.firstOrNull { it.first == a }?.second?.text() ?: "$a" } ?: stringResource(Res.string.family_section_lock_off)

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
    var refused by remember { mutableStateOf<String?>(null) }
    val onServer = container.familyOnServer()
    val hasPin by family.hasParentPin.collectAsState(null)
    val lock by family.settings.collectAsState(TitleLockSettings())
    val unlocks by family.unlocks.collectAsState()
    var open by remember { mutableStateOf(startOpen) }
    var setting by remember { mutableStateOf(false) }
    var choosingAge by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }

    if (hasPin == null) return
    if (hasPin == true && !open) {
        PinDialog(stringResource(Res.string.family_section_pin_title), check = family::checkParent, onDone = { open = true }, onDismiss = onLeave, tryAgainAt = family.tryAgainAt)
        return
    }
    Column {
        if (hasPin != true) {
            Line(stringResource(Res.string.family_section_set_pin), stringResource(Res.string.family_section_set_pin_detail)) { setting = true }
        } else {
            Heading(stringResource(Res.string.family_section_locked_heading))
            Line(stringResource(Res.string.family_section_lock_above), lockAgeLabel(lock.aboveAge)) { choosingAge = true }
            if (lock.on) {
                ListItem(
                    modifier = Modifier.toggleable(lock.lockUnrated, role = androidx.compose.ui.semantics.Role.Switch) { v -> scope.launch { family.setSettings(lock.copy(lockUnrated = v)) } },
                    headlineContent = { Text(stringResource(Res.string.family_section_lock_unrated)) },
                    trailingContent = { Switch(checked = lock.lockUnrated, onCheckedChange = null) },
                )
                val shown = unlocks.everything(dev.nitrate.android.nowMs())
                Line(if (shown) stringResource(Res.string.family_section_lock_again) else stringResource(Res.string.family_section_show_locked), if (shown) stringResource(Res.string.family_section_shown_for_now) else stringResource(Res.string.family_section_show_locked_detail)) {
                    if (shown) family.relock() else family.unlockEverything()
                }
            }
            Heading(stringResource(Res.string.family_section_children_heading))
            // With the Companion: kept there for every one of the child's devices; set by accounts that manage the server.
            if (onServer) Text(stringResource(Res.string.family_section_every_device), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, bottom = 4.dp))
            if (displayProfiles.isEmpty()) ListItem(headlineContent = { Text(stringResource(Res.string.family_section_no_profiles)) }, supportingContent = { Text(stringResource(Res.string.family_section_no_profiles_where)) })
            displayProfiles.forEach { p ->
                val limits = userId?.let { children[container.childKey(it, p.id)] }
                Line(p.name, limits?.let { stringResource(Res.string.family_section_child_summary, dev.nitrate.core.family.ChildChoices.summary(it).text()) } ?: stringResource(Res.string.family_section_grown_up)) { editing = p }
            }
            if (container.account.collectAsState().value?.isAdmin == true && onServer) OtherChildren(container)
            Heading(stringResource(Res.string.family_section_pin_heading))
            Line(stringResource(Res.string.family_section_change_pin), null) { setting = true }
            Line(stringResource(Res.string.family_section_remove_pin), stringResource(Res.string.family_section_remove_pin_detail)) { removing = true }
        }
    }
    if (setting) PinDialog(stringResource(Res.string.family_section_new_pin), confirm = true, check = { true }, onDone = { pin -> open = true; setting = false; scope.launch { family.setParentPin(pin) } }, onDismiss = { setting = false })
    if (choosingAge) NitrateDialog(
        onDismissRequest = { choosingAge = false },
        title = { Text(stringResource(Res.string.family_section_lock_above)) },
        text = {
            Column {
                (listOf<Int?>(null) + TitleLock.AGES.map { it.first }).forEach { age ->
                    ListItem(
                        modifier = Modifier.clickable { scope.launch { family.setSettings(lock.copy(aboveAge = age)); choosingAge = false } },
                        headlineContent = { Text(if (age == 0) stringResource(Res.string.family_section_lock_everything) else lockAgeLabel(age)) },
                        trailingContent = if (age == lock.aboveAge) { { Text(stringResource(Res.string.family_section_chosen), color = MaterialTheme.colorScheme.primary) } } else null,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { choosingAge = false }) { Text(stringResource(Res.string.close)) } },
    )
    editing?.let { p ->
        val key = userId?.let { container.childKey(it, p.id) } ?: return@let
        ChildLimitsDialog(p.name, children[key], onChange = { limits ->
            val wasChild = children[key] != null
            scope.launch {
                container.saveChildLimits(userId, p, limits)?.let { refused = it; return@launch }
                // A child's profile in use here: easy mode suggested once, never turned on by itself.
                if (!wasChild && limits != null && container.displaySettings.activeProfile(userId).first() == p.id &&
                    !container.displaySettings.prefs(userId).first().easyMode) suggestEasy = p.name
            }
        }, onDismiss = { editing = null })
    }
    suggestEasy?.let { name ->
        NitrateDialog(
            onDismissRequest = { suggestEasy = null },
            title = { Text(stringResource(Res.string.family_section_easy_title, name)) },
            text = { Text(stringResource(Res.string.family_section_easy_text)) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { userId?.let { u -> container.displaySettings.savePrefs(u, container.displaySettings.prefs(u).first().withEasyMode(true)) }; suggestEasy = null }
                }) { Text(stringResource(Res.string.family_section_easy_use)) }
            },
            dismissButton = { TextButton(onClick = { suggestEasy = null }) { Text(stringResource(Res.string.family_section_not_now)) } },
        )
    }
    refused?.let { why ->
        NitrateDialog(onDismissRequest = { refused = null }, title = { Text(why) }, confirmButton = { TextButton(onClick = { refused = null }) { Text(stringResource(Res.string.family_section_ok)) } })
    }
    if (removing) NitrateDialog(
        onDismissRequest = { removing = false },
        title = { Text(stringResource(Res.string.family_section_remove_title)) },
        text = { Text(stringResource(Res.string.family_section_remove_text)) },
        confirmButton = { TextButton(onClick = { removing = false; scope.launch { family.setParentPin(null); onLeave() } }) { Text(stringResource(Res.string.family_section_remove)) } },
        dismissButton = { TextButton(onClick = { removing = false }) { Text(stringResource(Res.string.family_section_keep_it)) } },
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
                    headlineContent = { Text(stringResource(Res.string.family_section_child_profile)) },
                    supportingContent = { Text(stringResource(Res.string.family_section_child_profile_detail)) },
                    trailingContent = { Switch(checked = limits != null, onCheckedChange = null) },
                )
                if (limits != null) {
                    @Composable fun Choice(label: String, value: String, next: () -> dev.nitrate.core.family.ChildLimits) = ListItem(
                        modifier = Modifier.clickable { onChange(next()) },
                        headlineContent = { Text(label) },
                        trailingContent = { Text(value, color = MaterialTheme.colorScheme.primary) },
                    )
                    Choice(stringResource(Res.string.family_section_school_days), c.allowanceLabel(limits.schoolDayMinutes).text()) { limits.copy(schoolDayMinutes = c.next(c.allowance, limits.schoolDayMinutes)) }
                    Choice(stringResource(Res.string.family_section_weekends), c.allowanceLabel(limits.weekendMinutes).text()) { limits.copy(weekendMinutes = c.next(c.allowance, limits.weekendMinutes)) }
                    Choice(stringResource(Res.string.family_section_bedtime), c.bedtimeLabel(limits.bedtime).text()) { limits.copy(bedtime = c.next(c.bedtime, limits.bedtime)) }
                    Choice(stringResource(Res.string.family_section_wake_up), dev.nitrate.core.family.ScreenTime.clockLabel(limits.wakeUp).text()) { limits.copy(wakeUp = c.next(c.wakeUp, limits.wakeUp)) }
                    Choice(stringResource(Res.string.family_section_one_more), c.oneMoreLabel(limits.oneMoreMinutes).text()) { limits.copy(oneMoreMinutes = c.next(c.oneMore, limits.oneMoreMinutes)) }
                    ListItem(
                        modifier = Modifier.toggleable(limits.windDown, role = androidx.compose.ui.semantics.Role.Switch) { onChange(limits.copy(windDown = it)) },
                        headlineContent = { Text(stringResource(Res.string.family_section_wind_down)) },
                        supportingContent = { Text(stringResource(Res.string.family_section_wind_down_detail)) },
                        trailingContent = { Switch(checked = limits.windDown, onCheckedChange = null) },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.family_section_done)) } },
    )
}

/**
 * Admins with the Companion: children's profiles on other accounts (a shared family account, a child's
 * own), each day's minutes from every device, changing limits and giving more time from here; and
 * making another account's display profile a child's.
 */
@Composable
private fun OtherChildren(container: dev.nitrate.android.AppContainer) {
    val scope = rememberCoroutineScope()
    val me = container.server.userId
    var refresh by remember { mutableStateOf(0) }
    var children by remember { mutableStateOf<List<dev.nitrate.core.family.FamilyChild>>(emptyList()) }
    var days by remember { mutableStateOf<Map<String, dev.nitrate.core.family.FamilyDay>>(emptyMap()) }
    var open by remember { mutableStateOf<dev.nitrate.core.family.FamilyChild?>(null) }
    var editing by remember { mutableStateOf<dev.nitrate.core.family.FamilyChild?>(null) }
    var adding by remember { mutableStateOf(false) }
    var said by remember { mutableStateOf<String?>(null) }
    fun dayOf(c: dev.nitrate.core.family.FamilyChild): String {
        val now = dev.nitrate.android.nowMs()
        return dev.nitrate.core.family.ChildDay.dayOf(now + dev.nitrate.mobile.platform.timeZoneOffsetMsAt(now), c.limits.wakeUp)
    }
    androidx.compose.runtime.LaunchedEffect(refresh) {
        children = runCatching { container.server.familyChildren() }.getOrDefault(emptyList()).filter { it.userId != me }
        days = children.associate { c -> (c.userId + c.profileId) to (runCatching { container.server.familyDay(c.userId, c.profileId, dayOf(c)) }.getOrNull() ?: dev.nitrate.core.family.FamilyDay(0, 0, false, false)) }
    }
    Heading(stringResource(Res.string.family_section_other_accounts))
    children.forEach { c ->
        val day = days[c.userId + c.profileId]
        val watched = day?.let { " · " + stringResource(Res.string.family_section_watched_today, dev.nitrate.core.family.ScreenTime.minutesLabel((it.watchedMs / 60_000).toInt()).text()) }.orEmpty()
        Line("${c.name} (${c.userName})", dev.nitrate.core.family.ChildChoices.summary(c.limits).text() + watched) { open = c }
    }
    Line(stringResource(Res.string.family_section_add_child), stringResource(Res.string.family_section_add_child_detail)) { adding = true }
    open?.let { c ->
        fun give(minutes: Int?) {
            open = null
            scope.launch {
                said = runCatching { container.server.giveFamilyTime(c.userId, c.profileId, dayOf(c), minutes) }
                    .fold({ getString(Res.string.family_section_given, c.name) }, { it.said() ?: getString(Res.string.family_section_give_failed) })
                refresh++
            }
        }
        NitrateDialog(
            onDismissRequest = { open = null },
            title = { Text(c.name) },
            confirmButton = {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                    TextButton(onClick = { give(15) }) { Text(stringResource(Res.string.family_section_give_15)) }
                    TextButton(onClick = { give(30) }) { Text(stringResource(Res.string.family_section_give_30)) }
                    TextButton(onClick = { give(null) }) { Text(stringResource(Res.string.family_section_no_limits_morning)) }
                    TextButton(onClick = { editing = c; open = null }) { Text(stringResource(Res.string.family_section_change_limits)) }
                }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text(stringResource(Res.string.close)) } },
        )
    }
    editing?.let { c ->
        ChildLimitsDialog(c.name, c.limits, onChange = { limits ->
            scope.launch {
                runCatching { container.server.saveFamilyLimits(c.userId, c.profileId, c.name, limits) }.onFailure { said = it.said() }
                editing = if (limits == null) null else c.copy(limits = limits)
                refresh++
            }
        }, onDismiss = { editing = null })
    }
    if (adding) AddChild(container, onPicked = { user, profile ->
        adding = false
        scope.launch {
            runCatching { container.server.saveFamilyLimits(user, profile.id, profile.name, dev.nitrate.core.family.ChildLimits()) }.onFailure { said = it.said() }
            refresh++
        }
    }, onDismiss = { adding = false })
    said?.let { NitrateDialog(onDismissRequest = { said = null }, title = { Text(it) }, confirmButton = { TextButton(onClick = { said = null }) { Text(stringResource(Res.string.family_section_ok)) } }) }
}

/** Picks an account, then one of its display profiles. */
@Composable
private fun AddChild(container: dev.nitrate.android.AppContainer, onPicked: (String, dev.nitrate.core.pages.DisplayProfile) -> Unit, onDismiss: () -> Unit) {
    var user by remember { mutableStateOf<dev.nitrate.core.admin.UserAccount?>(null) }
    val users by androidx.compose.runtime.produceState<List<dev.nitrate.core.admin.UserAccount>>(emptyList()) {
        value = runCatching { container.server.users() }.getOrDefault(emptyList()).filter { it.id != container.server.userId }
    }
    val profiles by androidx.compose.runtime.produceState<List<dev.nitrate.core.pages.DisplayProfile>?>(null, user) {
        value = user?.let { u -> runCatching { container.server.displayProfilesOf(u.id) }.getOrDefault(emptyList()) }
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(user?.let { stringResource(Res.string.family_section_add_profiles_of, it.name) } ?: stringResource(Res.string.family_section_add_whose)) },
        text = {
            Column {
                val u = user
                if (u == null) users.forEach { a -> Line(a.name, null) { user = a } }
                else if (profiles?.isEmpty() == true) Text(stringResource(Res.string.family_section_add_none, u.name))
                else profiles.orEmpty().forEach { p -> Line(p.name, null) { onPicked(u.id, p) } }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
