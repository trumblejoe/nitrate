package dev.nitrate.mobile.ui

import dev.nitrate.mobile.ui.res.checkup_screen_change_line
import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.checkup_screen_device_plays
import dev.nitrate.mobile.ui.res.checkup_screen_disagree
import dev.nitrate.mobile.ui.res.checkup_screen_group_formats
import dev.nitrate.mobile.ui.res.checkup_screen_group_new
import dev.nitrate.mobile.ui.res.checkup_screen_group_more
import dev.nitrate.mobile.ui.res.settings_screen_device_plays
import dev.nitrate.mobile.ui.res.settings_screen_device_plays_detail
import dev.nitrate.mobile.ui.res.settings_screen_guide
import dev.nitrate.mobile.ui.res.settings_screen_overview
import dev.nitrate.mobile.ui.res.checkup_screen_group_outputs
import dev.nitrate.mobile.ui.res.checkup_screen_group_this_device
import dev.nitrate.mobile.ui.res.checkup_screen_group_tv
import dev.nitrate.mobile.ui.res.checkup_screen_group_undo
import dev.nitrate.mobile.ui.res.checkup_screen_in_use
import dev.nitrate.mobile.ui.res.checkup_screen_keep_them
import dev.nitrate.mobile.ui.res.checkup_screen_nothing_to_run
import dev.nitrate.mobile.ui.res.checkup_screen_only_these
import dev.nitrate.mobile.ui.res.checkup_screen_phone_check_detail
import dev.nitrate.mobile.ui.res.checkup_screen_put_back
import dev.nitrate.mobile.ui.res.checkup_screen_settings_before
import dev.nitrate.mobile.ui.res.checkup_screen_title
import dev.nitrate.mobile.ui.res.checkup_screen_to_run
import dev.nitrate.mobile.ui.res.checkup_screen_tv_other_checks
import dev.nitrate.mobile.ui.res.checkup_screen_undo_line
import dev.nitrate.mobile.ui.res.checkup_screen_undo_note
import dev.nitrate.mobile.ui.res.checkup_screen_undo_title
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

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
        val asked = c.setupQuestions(tv = false)
        value = Checkup.newSetupSteps(c.setup.seenSteps(), dev.nitrate.core.setup.SetupStep.entries.filter { it != dev.nitrate.core.setup.SetupStep.MENU && it != dev.nitrate.core.setup.SetupStep.WIRING && (it !in Checkup.QUESTIONS || it in asked) })
    }
    val phoneChecks = dev.nitrate.mobile.platform.rememberSyncMeter() != null || dev.nitrate.mobile.platform.rememberCheckWatcher() != null
    var confirmUndo by remember { mutableStateOf(false) }
    val openSettings = rememberOpenSettingsPage(actions)
    val groupThisDevice = stringResource(Res.string.checkup_screen_group_this_device)
    val groupFormats = stringResource(Res.string.checkup_screen_group_formats)
    val groupOutputs = stringResource(Res.string.checkup_screen_group_outputs)
    val groupTv = stringResource(Res.string.checkup_screen_group_tv)
    val groupNew = stringResource(Res.string.checkup_screen_group_new)
    val groupUndo = stringResource(Res.string.checkup_screen_group_undo)
    val groupMore = stringResource(Res.string.checkup_screen_group_more)

    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.checkup_screen_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (Checkup.dueCount(items) == 0) stringResource(Res.string.checkup_screen_nothing_to_run) else stringResource(Res.string.checkup_screen_to_run, Checkup.dueCount(items)),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (items.isNotEmpty()) group(groupThisDevice)
        items(items, key = { it.part.id }) { item ->
            ListItem(
                modifier = Modifier.clickable { if (item.part == CheckupPart.SPEAKERS) openSettings(SettingsPage.EQUIPMENT) },
                headlineContent = { Text(item.part.title.text()) },
                supportingContent = { Text(item.reasons.ifEmpty { listOf(item.part.covers) }.joined().text()) },
                trailingContent = { Text(if (item.due) item.state.label.text() else "›", color = MaterialTheme.colorScheme.primary) },
            )
        }
        // Formats whose sources disagree (What this device plays).
        val disagree = settings?.let { dev.nitrate.core.playback.DevicePlays.disagreements(dev.nitrate.core.playback.DevicePlays.rows(c.capabilities, it)) } ?: 0
        if (disagree > 0) {
            group(groupFormats)
            item {
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(DevicePlaysRoute) },
                    headlineContent = { Text(stringResource(Res.string.checkup_screen_disagree, disagree)) },
                    supportingContent = { Text(stringResource(Res.string.checkup_screen_device_plays)) },
                    trailingContent = { Chevron() },
                )
            }
        }
        val outputs = settings?.let { Checkup.outputs(it, facts?.output) }.orEmpty()
        if (outputs.size > 1 || outputs.any { !it.inUse }) {
            group(groupOutputs)
            items(outputs, key = { "out/${it.key}" }) { o ->
                ListItem(
                    headlineContent = { Text(o.label.text() + if (o.inUse) " · " + stringResource(Res.string.checkup_screen_in_use) else "") },
                    supportingContent = { Text(Checkup.outputDetail(o) { ms -> dev.nitrate.mobile.platform.formatDate(ms) }.text()) },
                )
            }
        }
        if (phoneChecks) {
            group(groupTv)
            item {
                ListItem(
                    modifier = Modifier.clickable { actions.nav.navigate(PhoneCheckRoute()) },
                    headlineContent = { Text(dev.nitrate.core.setup.PhoneCheck.TITLE.text()) },
                    supportingContent = { Text(stringResource(Res.string.checkup_screen_phone_check_detail)) },
                    trailingContent = { Chevron() },
                )
            }
            item {
                Text(
                    stringResource(Res.string.checkup_screen_tv_other_checks),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }
        if (newSteps.isNotEmpty()) {
            group(groupNew)
            item {
                ListItem(
                    modifier = Modifier.clickable { c.setup.runOnly(newSteps.toSet()) },
                    headlineContent = { Text(newSteps.map { it.title.text() }.joinToString(" · ")) },
                    supportingContent = { Text(stringResource(Res.string.checkup_screen_only_these)) },
                    trailingContent = { Chevron() },
                )
            }
        }
        // Every other check lives here too, not in Tools (docs/map.md).
        group(groupMore)
        item {
            ListItem(
                modifier = Modifier.clickable { actions.nav.navigate(DevicePlaysRoute) },
                headlineContent = { Text(stringResource(Res.string.settings_screen_device_plays)) },
                supportingContent = { Text(stringResource(Res.string.settings_screen_device_plays_detail)) },
                trailingContent = { Chevron() },
            )
        }
        item {
            ListItem(
                modifier = Modifier.clickable { actions.nav.navigate(PlaybackOverviewRoute) },
                headlineContent = { Text(stringResource(Res.string.settings_screen_overview)) },
                trailingContent = { Chevron() },
            )
        }
        item {
            ListItem(
                modifier = Modifier.clickable { actions.nav.navigate(GuideRoute) },
                headlineContent = { Text(stringResource(Res.string.settings_screen_guide)) },
                trailingContent = { Chevron() },
            )
        }
        val s = settings
        val snap = snapshot
        val undo = if (s != null && snap != null) SettingsUndo.changes(s, snap) else emptyList()
        if (snap != null && undo.isNotEmpty()) {
            group(groupUndo)
            item {
                ListItem(
                    modifier = Modifier.clickable { confirmUndo = true },
                    headlineContent = { Text(stringResource(Res.string.checkup_screen_settings_before, Checkup.partTitle(snap.part).text())) },
                    supportingContent = { Text(pluralStringResource(Res.plurals.checkup_screen_undo_line, undo.size, dev.nitrate.mobile.platform.formatDate(snap.atMs), undo.size)) },
                )
            }
        }
        item { Spacer(Modifier.padding(bottom = NavBarClearance)) }
    }

    val s = settings
    val snap = snapshot
    if (confirmUndo && s != null && snap != null) NitrateDialog(
        onDismissRequest = { confirmUndo = false },
        title = { Text(stringResource(Res.string.checkup_screen_undo_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                SettingsUndo.changes(s, snap).forEach { d -> Text(stringResource(Res.string.checkup_screen_change_line, d.setting.text(), d.from.text(), d.to.text()), style = MaterialTheme.typography.bodyMedium) }
                Text(stringResource(Res.string.checkup_screen_undo_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { confirmUndo = false; scope.launch { c.playbackSettings.undoChecks() } }) { Text(stringResource(Res.string.checkup_screen_put_back)) } },
        dismissButton = { TextButton(onClick = { confirmUndo = false }) { Text(stringResource(Res.string.checkup_screen_keep_them)) } },
    )
}
