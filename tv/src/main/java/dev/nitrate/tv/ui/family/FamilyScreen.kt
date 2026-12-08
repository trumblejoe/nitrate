package dev.nitrate.tv.ui.family

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.family.TitleLock
import dev.nitrate.core.family.TitleLockSettings
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.profiles.PinPad
import dev.nitrate.tv.ui.settings.ScopeTag
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/** How a lock's age reads: "12", "13 (PG-13)", or "Off". */
@Composable
fun lockAgeLabel(age: Int?): String = age?.let { a -> TitleLock.AGES.firstOrNull { it.first == a }?.second?.text() ?: "$a" } ?: stringResource(R.string.family_lock_off)

/**
 * Settings → Family: the parent PIN and the lock on grown-up titles on this TV (kept here only, never
 * synced or sent). Once a parent PIN is set, the page opens only with it, so a child can't change it.
 */
@Composable
fun FamilyScreen(container: AppContainer, onBack: () -> Unit, startOpen: Boolean = false) {
    val family = container.family
    val scope = rememberCoroutineScope()
    val hasPin by family.hasParentPin.collectAsState(null)
    val lock by family.settings.collectAsState(TitleLockSettings())
    val unlocks by family.unlocks.collectAsState()
    var open by remember { mutableStateOf(startOpen) }
    var pad by remember { mutableStateOf<String?>(null) }
    var choosingAge by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val userId = container.server.userId
    val displayProfiles by remember(userId) { userId?.let { container.displaySettings.profiles(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList()) }.collectAsState(emptyList())
    val children by container.childTime.allLimits.collectAsState(emptyMap())
    var editing by remember { mutableStateOf<dev.nitrate.core.pages.DisplayProfile?>(null) }
    var suggestEasy by remember { mutableStateOf<String?>(null) }
    var refused by remember { mutableStateOf<String?>(null) }
    val onServer = container.familyOnServer()

    // With a parent PIN, the page opens only with it.
    if (hasPin == null) return
    if (hasPin == true && !open) {
        PinPad(stringResource(R.string.family_parent_pin), check = family::checkParent, onDone = { open = true }, onDismiss = onBack, tryAgainAt = family.tryAgainAt)
        return
    }

    LazyColumn(contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp), verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.family_title), style = MaterialTheme.typography.headlineMedium)
                ScopeTag(dev.nitrate.core.settings.SettingScope.DEVICE)
            }
        }
        if (hasPin != true) {
            item {
                ListItem(selected = false, onClick = { pad = "set" }, modifier = Modifier.focusRequester(first),
                    headlineContent = { Text(stringResource(R.string.family_set_pin)) },
                    supportingContent = { Text(stringResource(R.string.family_set_pin_detail)) })
            }
        } else {
            item { Text(stringResource(R.string.family_locked_titles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
            item {
                ListItem(selected = false, onClick = { choosingAge = true }, modifier = Modifier.focusRequester(first),
                    headlineContent = { Text(stringResource(R.string.family_lock_above)) },
                    supportingContent = { Text(stringResource(R.string.family_lock_above_detail)) },
                    trailingContent = { Text(lockAgeLabel(lock.aboveAge)) })
            }
            if (lock.on) {
                item {
                    ListItem(selected = false, onClick = { scope.launch { family.setSettings(lock.copy(lockUnrated = !lock.lockUnrated)) } },
                        headlineContent = { Text(stringResource(R.string.family_lock_unrated)) },
                        trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = lock.lockUnrated, onCheckedChange = null) })
                }
                item {
                    val shown = unlocks.everything(dev.nitrate.android.nowMs())
                    ListItem(selected = false, onClick = { if (shown) family.relock() else family.unlockEverything() },
                        headlineContent = { Text(if (shown) stringResource(R.string.family_relock) else stringResource(R.string.family_show_locked)) },
                        supportingContent = { Text(if (shown) stringResource(R.string.family_shown_for_now) else stringResource(R.string.family_show_locked_detail)) })
                }
            }
            item { Text(stringResource(R.string.family_children_profiles), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
            // With the Companion: kept there for every one of the child's devices; set by accounts that manage the server.
            if (onServer) item { Text(stringResource(R.string.family_on_all_devices), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
            if (displayProfiles.isEmpty()) item {
                ListItem(selected = false, onClick = {}, enabled = false, headlineContent = { Text(stringResource(R.string.family_make_profiles_first)) },
                    supportingContent = { Text(stringResource(R.string.family_make_profiles_where)) })
            }
            displayProfiles.forEach { p ->
                item(key = "child-" + p.id) {
                    val limits = userId?.let { children[container.childKey(it, p.id)] }
                    ListItem(selected = false, onClick = { editing = p },
                        headlineContent = { Text(p.name) },
                        supportingContent = { Text(limits?.let { stringResource(R.string.family_child_summary, dev.nitrate.core.family.ChildChoices.summary(it).text()) } ?: stringResource(R.string.family_grown_up)) })
                }
            }
            item { Text(stringResource(R.string.family_parent_pin), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) }
            item { ListItem(selected = false, onClick = { pad = "set" }, headlineContent = { Text(stringResource(R.string.family_change_pin)) }) }
            item { ListItem(selected = false, onClick = { removing = true }, headlineContent = { Text(stringResource(R.string.family_remove_pin)) }, supportingContent = { Text(stringResource(R.string.family_remove_pin_detail)) }) }
        }
    }
    LaunchedEffect(hasPin) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }

    if (pad == "set") PinPad(stringResource(R.string.family_new_pin), confirm = true, check = { true }, onDone = { pin -> open = true; scope.launch { family.setParentPin(pin); pad = null } }, onDismiss = { pad = null })
    if (choosingAge) {
        val top = remember { FocusRequester() }
        TvDialog({ choosingAge = false }) {
            Text(stringResource(R.string.family_lock_above), style = MaterialTheme.typography.headlineSmall)
            val choices = listOf<Int?>(null) + TitleLock.AGES.map { it.first }
            choices.forEachIndexed { i, age ->
                ListItem(selected = age == lock.aboveAge, onClick = { scope.launch { family.setSettings(lock.copy(aboveAge = age)); choosingAge = false } },
                    headlineContent = { Text(if (age == 0) stringResource(R.string.family_lock_everything_rated) else lockAgeLabel(age)) },
                    modifier = if (age == lock.aboveAge || (i == 0 && choices.none { it == lock.aboveAge })) Modifier.focusRequester(top) else Modifier)
            }
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { top.requestFocus() } }
    }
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
        val yes = remember { FocusRequester() }
        TvDialog({ suggestEasy = null }) {
            Text(stringResource(R.string.family_easy_mode_title, name), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.family_easy_mode_detail), style = MaterialTheme.typography.bodyMedium)
            ListItem(selected = false, onClick = {
                scope.launch { userId?.let { u -> container.displaySettings.savePrefs(u, container.displaySettings.prefs(u).first().withEasyMode(true)) }; suggestEasy = null }
            }, headlineContent = { Text(stringResource(R.string.family_use_easy_mode)) }, modifier = Modifier.focusRequester(yes))
            ListItem(selected = false, onClick = { suggestEasy = null }, headlineContent = { Text(stringResource(R.string.family_not_now)) })
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { yes.requestFocus() } }
    }
    refused?.let { why ->
        val ok = remember { FocusRequester() }
        TvDialog({ refused = null }) {
            Text(why, style = MaterialTheme.typography.titleMedium)
            ListItem(selected = false, onClick = { refused = null }, headlineContent = { Text(stringResource(R.string.family_ok)) }, modifier = Modifier.focusRequester(ok))
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { ok.requestFocus() } }
    }
    if (removing) {
        val no = remember { FocusRequester() }
        TvDialog({ removing = false }) {
            Text(stringResource(R.string.family_remove_title), style = MaterialTheme.typography.headlineSmall)
            ListItem(selected = false, onClick = { removing = false }, headlineContent = { Text(stringResource(R.string.family_keep_it)) }, modifier = Modifier.focusRequester(no))
            ListItem(selected = false, onClick = { scope.launch { family.setParentPin(null); removing = false; onBack() } }, headlineContent = { Text(stringResource(R.string.family_remove_confirm)) })
        }
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { no.requestFocus() } }
    }
}

/**
 * One display profile's limits: whether it's a child's, then each limit pressed through its choices
 * (OK moves to the next). Turning "Child's profile" on starts from 1 h 30 on school days, 3 h at
 * weekends and bedtime at 7:30 PM.
 */
@Composable
fun ChildLimitsDialog(name: String, limits: dev.nitrate.core.family.ChildLimits?, onChange: (dev.nitrate.core.family.ChildLimits?) -> Unit, onDismiss: () -> Unit) {
    val c = dev.nitrate.core.family.ChildChoices
    val first = remember { FocusRequester() }
    TvDialog(onDismiss, width = 600) {
        Text(name, style = MaterialTheme.typography.headlineSmall)
        ListItem(selected = false, onClick = { onChange(if (limits == null) dev.nitrate.core.family.ChildLimits() else null) }, modifier = Modifier.focusRequester(first),
            headlineContent = { Text(stringResource(R.string.family_child_profile)) },
            supportingContent = { Text(stringResource(R.string.family_child_profile_detail)) },
            trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = limits != null, onCheckedChange = null) })
        if (limits != null) {
            @Composable fun Choice(label: String, value: String, next: () -> dev.nitrate.core.family.ChildLimits) =
                ListItem(selected = false, onClick = { onChange(next()) }, headlineContent = { Text(label) }, trailingContent = { Text(value) })
            Choice(stringResource(R.string.family_school_days), c.allowanceLabel(limits.schoolDayMinutes).text()) { limits.copy(schoolDayMinutes = c.next(c.allowance, limits.schoolDayMinutes)) }
            Choice(stringResource(R.string.family_weekends), c.allowanceLabel(limits.weekendMinutes).text()) { limits.copy(weekendMinutes = c.next(c.allowance, limits.weekendMinutes)) }
            Choice(stringResource(R.string.family_bedtime), c.bedtimeLabel(limits.bedtime).text()) { limits.copy(bedtime = c.next(c.bedtime, limits.bedtime)) }
            Choice(stringResource(R.string.family_wake_up), dev.nitrate.core.family.ScreenTime.clockLabel(limits.wakeUp).text()) { limits.copy(wakeUp = c.next(c.wakeUp, limits.wakeUp)) }
            Choice(stringResource(R.string.family_one_more), c.oneMoreLabel(limits.oneMoreMinutes).text()) { limits.copy(oneMoreMinutes = c.next(c.oneMore, limits.oneMoreMinutes)) }
            ListItem(selected = false, onClick = { onChange(limits.copy(windDown = !limits.windDown)) },
                headlineContent = { Text(stringResource(R.string.family_wind_down)) }, supportingContent = { Text(stringResource(R.string.family_wind_down_detail)) },
                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = limits.windDown, onCheckedChange = null) })
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
}
