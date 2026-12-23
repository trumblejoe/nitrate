package dev.nitrate.tv.ui.settings

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.setup.Checkup
import dev.nitrate.core.setup.CheckupItem
import dev.nitrate.core.setup.CheckupPart
import dev.nitrate.core.setup.CheckupState
import dev.nitrate.core.setup.SettingsUndo
import dev.nitrate.tv.R
import kotlinx.coroutines.launch

/**
 * Settings → Checkup: every check this TV can run, in one list, each saying whether it's been run
 * and why it's worth running again (core `setup/Checkup`): a new sound output, a new TV or
 * receiver, clips or formats an update added (run on their own, the rest kept), a starting point
 * not yet timed. Fixes from real plays, setup steps an update added, and Undo for the last sitting
 * of checks (settings put back, results kept). Where a phone can do a due part (the TV & receiver
 * check with fewer questions, audio sync), Check with your phone asks the household's phones to
 * open it for this TV ([PhoneCheckWaiting]). Nothing here changes a setting by itself.
 */
@Composable
fun CheckupScreen(
    container: AppContainer,
    onOpen: (CheckupPart) -> Unit,
    onFromPlays: () -> Unit,
    onRunDue: () -> Unit = {},
    /** What this device plays, where its formats disagree. */
    onFormats: () -> Unit = {},
    /** Your setup, whose verdicts lead the page (null: not offered). */
    onYourSetup: (() -> Unit)? = null,
    /** The checks that aren't parts (what this device plays, the audio channel test, the library overview, the guide). */
    onPlace: (dev.nitrate.core.settings.SettingsPlace) -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(null)
    val facts by produceState<dev.nitrate.core.setup.CheckupFacts?>(null, settings) { value = container.checkupFacts(tv = true) }
    val items = facts?.let(Checkup::items).orEmpty()
    val snapshot by container.playbackSettings.snapshot.collectAsState(null)
    val newSteps by produceState(emptyList<dev.nitrate.core.setup.SetupStep>()) {
        val asked = container.setupQuestions(tv = true)
        value = Checkup.newSetupSteps(container.setup.seenSteps(), dev.nitrate.core.setup.SetupStep.entries.filter { it !in Checkup.QUESTIONS || it in asked })
    }
    // Waiting for a phone to run Check with your phone (what it's asked to run), and where focus goes back to.
    var phoneWait by remember { mutableStateOf<dev.nitrate.core.setup.PhoneCheckPlan?>(null) }
    val phoneButton = remember { FocusRequester() }
    val syncLine = remember { FocusRequester() }
    var phoneFrom by remember { mutableStateOf<FocusRequester?>(null) }
    val phonePlan = facts?.let { dev.nitrate.core.setup.PhoneCheck.plan(items, it) }
    var confirmUndo by remember { mutableStateOf(false) }
    var confirmUpdated by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(items.isNotEmpty()) { if (items.isNotEmpty()) runCatching { first.requestFocus() } }
    // Opened: what it says now has been seen, and the menu's mark goes.
    LaunchedEffect(items) { if (facts != null) container.checkupSeen(items) }

    val s = settings
    val snap = snapshot
    val undo = if (s != null && snap != null) SettingsUndo.changes(s, snap) else emptyList()
    val toRunTitle = stringResource(R.string.checkup_screen_to_run)
    val upToDateTitle = stringResource(R.string.checkup_screen_up_to_date)
    val notHereTitle = stringResource(R.string.checkup_screen_not_here)
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text(stringResource(R.string.checkup_screen_title), style = MaterialTheme.typography.headlineMedium)
            Text(
                when {
                    facts == null -> stringResource(R.string.checkup_screen_loading)
                    Checkup.dueCount(items) == 0 -> stringResource(R.string.checkup_screen_all_up_to_date)
                    else -> stringResource(R.string.checkup_screen_due_summary, Checkup.dueCount(items))
                },
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            val due = Checkup.runOrder(items)
            if (due.isNotEmpty() || phonePlan != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                if (due.isNotEmpty()) Button(onClick = onRunDue, modifier = Modifier.focusRequester(first)) {
                    Text(stringResource(R.string.checkup_screen_run_due, due.size))
                }
                // The parts a phone can do, asked of the household's phones: fewer questions here.
                if (phonePlan != null) OutlinedButton(
                    onClick = { phoneFrom = phoneButton; phoneWait = phonePlan },
                    modifier = Modifier.focusRequester(phoneButton).then(if (due.isEmpty()) Modifier.focusRequester(first) else Modifier),
                ) { Text(dev.nitrate.core.setup.PhoneCheck.TITLE.text()) }
            }
            phonePlan?.let { Text(if (it.tvCheck) stringResource(R.string.checkup_screen_phone_fewer, dev.nitrate.core.setup.PhoneCheck.words(it).text()) else stringResource(R.string.checkup_screen_phone_timed, dev.nitrate.core.setup.PhoneCheck.words(it).text()), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp)) }
        }
        // Your setup first: what the box reads and the checks found, one line each; the checks below confirm it.
        if (onYourSetup != null && s != null) item(key = "your-setup") {
            val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
            val verdicts = dev.nitrate.core.playback.YourSetup.verdicts(rememberDisplaySeen(), output, s, facts?.report, caps = container.capabilities)
            Heading(stringResource(R.string.checkup_screen_your_setup))
            androidx.tv.material3.ListItem(
                selected = false,
                onClick = onYourSetup,
                headlineContent = {
                    Text(verdicts.map { "${it.mark} ${it.area.title.text()}" }.joinToString("   "))
                },
                supportingContent = {
                    // Each with where it came from ("measured by your phone", "you answered"…).
                    Text(verdicts.filter { it.state != dev.nitrate.core.playback.YourSetup.State.GOOD }.map { it.brief.text() }.joinToString(" · ").ifEmpty { stringResource(R.string.checkup_screen_nothing_to_fix) })
                },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = if (Checkup.runOrder(items).isEmpty() && phonePlan == null) Modifier.focusRequester(first) else Modifier,
            )
        }
        val groups = listOf(
            toRunTitle to items.filter { it.due },
            upToDateTitle to items.filter { it.state == CheckupState.UP_TO_DATE },
            notHereTitle to items.filter { it.state == CheckupState.NOT_HERE },
        ).filter { it.second.isNotEmpty() }
        groups.forEachIndexed { g, (title, list) ->
            item(key = "h/$title") { Heading(title) }
            items(list, key = { it.part.id }) { item ->
                CheckupLine(
                    item,
                    Modifier.then(if (g == 0 && item == list.first() && Checkup.runOrder(items).isEmpty() && phonePlan == null && (onYourSetup == null || s == null)) Modifier.focusRequester(first) else Modifier)
                        .then(if (item.part == CheckupPart.AUDIO_SYNC) Modifier.focusRequester(syncLine) else Modifier),
                ) {
                    // Audio sync is only ever timed by a phone: the phones are asked for it.
                    if (item.part == CheckupPart.AUDIO_SYNC) { phoneFrom = syncLine; phoneWait = dev.nitrate.core.setup.PhoneCheckPlan(tvCheck = false, audioSync = true) } else onOpen(item.part)
                }
            }
        }
        val outputs = settings?.let { Checkup.outputs(it, facts?.output) }.orEmpty()
        if (outputs.size > 1 || outputs.any { !it.inUse }) {
            item(key = "outputs") { Heading(stringResource(R.string.checkup_screen_audio_outputs)) }
            items(outputs, key = { "out/${it.key}" }) { o ->
                ListItem(
                    selected = false, onClick = { if (o.inUse) onOpen(CheckupPart.SPEAKERS) },
                    headlineContent = { Text(if (o.inUse) stringResource(R.string.checkup_screen_output_in_use, o.label.text()) else o.label.text()) },
                    supportingContent = { Text(Checkup.outputDetail(o, ::dateOf).text()) },
                    modifier = Modifier.widthIn(max = 860.dp),
                )
            }
        }
        // Software the Checkup watches, and a way to say an update it can't see happened.
        item(key = "software") {
            Heading(stringResource(R.string.checkup_screen_software))
            settings?.versions?.let { v ->
                listOfNotNull(v[Checkup.VERSION_RECEIVER], v[Checkup.VERSION_SYSTEM]).forEach { stamp ->
                    ListItem(
                        selected = false, onClick = {},
                        headlineContent = { Text(stamp.label) },
                        supportingContent = { Text(stamp.sinceMs.takeIf { it > 0 }?.let { stringResource(R.string.checkup_screen_version_since, stamp.version, dateOf(it)) } ?: stamp.version) },
                        modifier = Modifier.widthIn(max = 860.dp),
                    )
                }
            }
            ListItem(
                selected = false, onClick = { confirmUpdated = true },
                headlineContent = { Text(stringResource(R.string.checkup_screen_updated_item)) },
                supportingContent = { Text(stringResource(R.string.checkup_screen_updated_item_detail)) },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = Modifier.widthIn(max = 860.dp),
            )
        }
        val disagree = settings?.let { dev.nitrate.core.playback.DevicePlays.disagreements(dev.nitrate.core.playback.DevicePlays.rows(container.capabilities, it)) } ?: 0
        if (disagree > 0) {
            item(key = "formats") {
                Heading(stringResource(R.string.checkup_screen_formats))
                ListItem(
                    selected = false, onClick = onFormats,
                    headlineContent = { Text(stringResource(R.string.checkup_screen_disagree, disagree)) },
                    supportingContent = { Text(stringResource(R.string.checkup_screen_device_plays)) },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        val plays = settings?.let(Checkup::fromPlays) ?: 0
        if (plays > 0) {
            item(key = "plays") {
                Heading(stringResource(R.string.checkup_screen_from_plays))
                ListItem(
                    selected = false, onClick = onFromPlays,
                    headlineContent = { Text(pluralStringResource(R.plurals.checkup_screen_suggestions, plays, plays)) },
                    supportingContent = { Text(stringResource(R.string.checkup_screen_picture_sound)) },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        if (newSteps.isNotEmpty()) {
            item(key = "setup") {
                Heading(stringResource(R.string.checkup_screen_new_since_setup))
                ListItem(
                    selected = false, onClick = { container.setup.runOnly(newSteps.toSet()) },
                    headlineContent = { Text(newSteps.map { it.title.text() }.joinToString(" · ")) },
                    supportingContent = { Text(stringResource(R.string.checkup_screen_only_these)) },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        // Every other check lives here too, not in Tools (docs/map.md).
        item(key = "more") { Heading(stringResource(R.string.checkup_screen_more_checks)) }
        listOf(
            Triple(dev.nitrate.core.settings.SettingsPlace.DEVICE_PLAYS, R.string.settings_hub_device_plays, R.string.settings_hub_device_plays_detail),
            Triple(dev.nitrate.core.settings.SettingsPlace.AUDIO_TEST, R.string.settings_hub_audio_test, null),
            Triple(dev.nitrate.core.settings.SettingsPlace.OVERVIEW, R.string.settings_hub_playback_overview, null),
            Triple(dev.nitrate.core.settings.SettingsPlace.GUIDE, R.string.settings_hub_guide, R.string.settings_hub_guide_detail),
        ).forEach { (place, name, detail) ->
            item(key = "more/$place") {
                ListItem(
                    selected = false, onClick = { onPlace(place) },
                    headlineContent = { Text(stringResource(name)) },
                    supportingContent = detail?.let { { Text(stringResource(it)) } },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        if (snap != null && undo.isNotEmpty()) {
            item(key = "undo") {
                Heading(stringResource(R.string.checkup_screen_undo))
                ListItem(
                    selected = false, onClick = { confirmUndo = true },
                    headlineContent = { Text(stringResource(R.string.checkup_screen_settings_before, partTitle(snap.part))) },
                    supportingContent = { Text(pluralStringResource(R.plurals.checkup_screen_undo_changes, undo.size, undo.size, dateOf(snap.atMs))) },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
    }

    if (confirmUpdated) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { confirmUpdated = false }) {
        val focus = remember { FocusRequester() }
        Text(stringResource(R.string.checkup_screen_updated_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.checkup_screen_updated_note), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
            Button(onClick = {
                confirmUpdated = false
                scope.launch { container.saidUpdated() }
                runCatching { first.requestFocus() }
            }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.checkup_screen_updated)) }
            OutlinedButton(onClick = { confirmUpdated = false }) { Text(stringResource(R.string.checkup_screen_cancel)) }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }

    phoneWait?.let { plan ->
        fun closeWait() {
            phoneWait = null
            // Focus back on what opened it (the button, or Audio sync's line).
            runCatching { (phoneFrom ?: first).requestFocus() }
        }
        PhoneCheckWaiting(
            container, plan,
            // Without a phone: Run what's due as before (audio sync alone needs one).
            onWithout = if (plan.tvCheck && Checkup.runOrder(items).isNotEmpty()) ({ phoneWait = null; onRunDue() }) else null,
            onClose = ::closeWait,
        )
    }

    if (confirmUndo && s != null && snap != null) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { confirmUndo = false }, width = 640) {
        val focus = remember { FocusRequester() }
        Text(stringResource(R.string.checkup_screen_put_back_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.checkup_screen_as_before, partTitle(snap.part), dateOf(snap.atMs)), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        undo.forEach { d ->
            Text(stringResource(R.string.checkup_run_screen_change_line, d.setting.text(), d.from.text(), d.to.text()), style = MaterialTheme.typography.bodyLarge)
        }
        Text(stringResource(R.string.checkup_screen_results_kept), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
            Button(onClick = {
                confirmUndo = false
                scope.launch { container.playbackSettings.undoChecks() }
                runCatching { first.requestFocus() }
            }, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.checkup_screen_put_back)) }
            OutlinedButton(onClick = { confirmUndo = false }) { Text(stringResource(R.string.checkup_screen_keep)) }
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp, bottom = 4.dp))
}

@Composable
private fun CheckupLine(item: CheckupItem, modifier: Modifier, onClick: () -> Unit) {
    val lastRun = item.lastMs?.let { stringResource(R.string.checkup_screen_last_run, dateOf(it)) }
    val detail = buildList {
        if (item.reasons.isNotEmpty()) addAll(item.reasons) else if (item.state == CheckupState.TO_DO) add(item.part.covers)
        lastRun?.let { add(Words.plain(it)) }
        if (item.due) add(item.part.takes)
        // A part the phone can do says so ("With your phone: fewer questions").
        dev.nitrate.core.setup.PhoneCheck.line(item)?.let { add(it) }
    }.joined().text()
    ListItem(
        selected = false, onClick = onClick, enabled = item.state != CheckupState.NOT_HERE,
        headlineContent = { Text(item.part.title.text()) },
        supportingContent = { Text(detail) },
        trailingContent = { Text(if (item.due) item.state.label.text() else "›", color = dev.nitrate.tv.ui.theme.accentText()) },
        modifier = modifier.widthIn(max = 860.dp),
    )
}

@Composable
private fun partTitle(id: String) = Checkup.partTitle(id).text()

private fun dateOf(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
