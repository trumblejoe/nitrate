package dev.nitrate.tv.ui.settings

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
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.setup.Checkup
import dev.nitrate.core.setup.CheckupItem
import dev.nitrate.core.setup.CheckupPart
import dev.nitrate.core.setup.CheckupState
import dev.nitrate.core.setup.SettingsUndo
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
) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(null)
    val facts by produceState<dev.nitrate.core.setup.CheckupFacts?>(null, settings) { value = container.checkupFacts(tv = true) }
    val items = facts?.let(Checkup::items).orEmpty()
    val snapshot by container.playbackSettings.snapshot.collectAsState(null)
    val newSteps by produceState(emptyList<dev.nitrate.core.setup.SetupStep>()) {
        value = Checkup.newSetupSteps(container.setup.seenSteps(), dev.nitrate.core.setup.SetupStep.entries)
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
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Text("Checkup", style = MaterialTheme.typography.headlineMedium)
            Text(
                when {
                    facts == null -> "Loading…"
                    Checkup.dueCount(items) == 0 -> "All up to date"
                    else -> "${Checkup.dueCount(items)} to run · results are kept, changes are only offered"
                },
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            val due = Checkup.runOrder(items)
            if (due.isNotEmpty() || phonePlan != null) Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                if (due.isNotEmpty()) Button(onClick = onRunDue, modifier = Modifier.focusRequester(first)) {
                    Text("Run due checks (${due.size})")
                }
                // The parts a phone can do, asked of the household's phones: fewer questions here.
                if (phonePlan != null) OutlinedButton(
                    onClick = { phoneFrom = phoneButton; phoneWait = phonePlan },
                    modifier = Modifier.focusRequester(phoneButton).then(if (due.isEmpty()) Modifier.focusRequester(first) else Modifier),
                ) { Text(dev.nitrate.core.setup.PhoneCheck.TITLE) }
            }
            phonePlan?.let { Text(dev.nitrate.core.setup.PhoneCheck.words(it) + if (it.tvCheck) " · with your phone: fewer questions" else " · timed by your phone", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp)) }
        }
        // Your setup first: what the box reads and the checks found, one line each; the checks below confirm it.
        if (onYourSetup != null && s != null) item(key = "your-setup") {
            val output by dev.nitrate.android.playback.SoundOutputs.current(androidx.compose.ui.platform.LocalContext.current).collectAsState()
            val verdicts = dev.nitrate.core.playback.YourSetup.verdicts(rememberDisplaySeen(), output, s, facts?.report, caps = container.capabilities)
            Heading("Your setup")
            androidx.tv.material3.ListItem(
                selected = false,
                onClick = onYourSetup,
                headlineContent = {
                    Text(verdicts.joinToString("   ") { "${it.mark} ${it.area.title}" })
                },
                supportingContent = {
                    // Each with where it came from ("measured by your phone", "you answered"…).
                    Text(verdicts.filter { it.state != dev.nitrate.core.playback.YourSetup.State.GOOD }.joinToString(" · ") { it.brief }.ifEmpty { "Nothing to fix" })
                },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = if (Checkup.runOrder(items).isEmpty() && phonePlan == null) Modifier.focusRequester(first) else Modifier,
            )
        }
        val groups = listOf(
            "To run" to items.filter { it.due },
            "Up to date" to items.filter { it.state == CheckupState.UP_TO_DATE },
            "Not available here" to items.filter { it.state == CheckupState.NOT_HERE },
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
            item(key = "outputs") { Heading("Audio outputs") }
            items(outputs, key = { "out/${it.key}" }) { o ->
                ListItem(
                    selected = false, onClick = { if (o.inUse) onOpen(CheckupPart.SPEAKERS) },
                    headlineContent = { Text(o.label + if (o.inUse) " · in use" else "") },
                    supportingContent = { Text(Checkup.outputDetail(o, ::dateOf)) },
                    modifier = Modifier.widthIn(max = 860.dp),
                )
            }
        }
        // Software the Checkup watches, and a way to say an update it can't see happened.
        item(key = "software") {
            Heading("Software")
            settings?.versions?.let { v ->
                listOfNotNull(v[Checkup.VERSION_RECEIVER], v[Checkup.VERSION_SYSTEM]).forEach { stamp ->
                    ListItem(
                        selected = false, onClick = {},
                        headlineContent = { Text(stamp.label) },
                        supportingContent = { Text(stamp.version + (stamp.sinceMs.takeIf { it > 0 }?.let { " · since ${dateOf(it)}" } ?: "")) },
                        modifier = Modifier.widthIn(max = 860.dp),
                    )
                }
            }
            ListItem(
                selected = false, onClick = { confirmUpdated = true },
                headlineContent = { Text("TV or receiver updated") },
                supportingContent = { Text("For devices that do not report it · their timing checks become due") },
                trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                modifier = Modifier.widthIn(max = 860.dp),
            )
        }
        val disagree = settings?.let { dev.nitrate.core.playback.DevicePlays.disagreements(dev.nitrate.core.playback.DevicePlays.rows(container.capabilities, it)) } ?: 0
        if (disagree > 0) {
            item(key = "formats") {
                Heading("Formats")
                ListItem(
                    selected = false, onClick = onFormats,
                    headlineContent = { Text("Warning: $disagree disagree") },
                    supportingContent = { Text("What this device plays") },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        val plays = settings?.let(Checkup::fromPlays) ?: 0
        if (plays > 0) {
            item(key = "plays") {
                Heading("From your plays")
                ListItem(
                    selected = false, onClick = onFromPlays,
                    headlineContent = { Text("$plays ${if (plays == 1) "suggestion" else "suggestions"}") },
                    supportingContent = { Text("Picture & Sound") },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        if (newSteps.isNotEmpty()) {
            item(key = "setup") {
                Heading("New since your setup")
                ListItem(
                    selected = false, onClick = { container.setup.runOnly(newSteps.toSet()) },
                    headlineContent = { Text(newSteps.joinToString(" · ") { it.title }) },
                    supportingContent = { Text("Only these · nothing else is asked again") },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
        if (snap != null && undo.isNotEmpty()) {
            item(key = "undo") {
                Heading("Undo")
                ListItem(
                    selected = false, onClick = { confirmUndo = true },
                    headlineContent = { Text("Settings from before ${partTitle(snap.part)}") },
                    supportingContent = { Text("${dateOf(snap.atMs)} · ${undo.size} ${if (undo.size == 1) "change" else "changes"}") },
                    trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    modifier = Modifier.widthIn(max = 720.dp),
                )
            }
        }
    }

    if (confirmUpdated) dev.nitrate.tv.ui.lists.TvDialog(onDismiss = { confirmUpdated = false }) {
        val focus = remember { FocusRequester() }
        Text("TV or receiver updated?", style = MaterialTheme.typography.headlineSmall)
        Text("TV & receiver check, sound timing and audio sync come due", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
            Button(onClick = {
                confirmUpdated = false
                scope.launch { container.saidUpdated() }
                runCatching { first.requestFocus() }
            }, modifier = Modifier.focusRequester(focus)) { Text("Updated") }
            OutlinedButton(onClick = { confirmUpdated = false }) { Text("Cancel") }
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
        Text("Put these back?", style = MaterialTheme.typography.headlineSmall)
        Text("As before ${partTitle(snap.part)} · ${dateOf(snap.atMs)}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        undo.forEach { d ->
            Text("${d.setting}: ${d.from} → ${d.to}", style = MaterialTheme.typography.bodyLarge)
        }
        Text("Check results are kept", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
            Button(onClick = {
                confirmUndo = false
                scope.launch { container.playbackSettings.undoChecks() }
                runCatching { first.requestFocus() }
            }, modifier = Modifier.focusRequester(focus)) { Text("Put back") }
            OutlinedButton(onClick = { confirmUndo = false }) { Text("Keep them") }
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
    val detail = buildList {
        if (item.reasons.isNotEmpty()) addAll(item.reasons) else if (item.state == CheckupState.TO_DO) add(item.part.covers)
        item.lastMs?.let { add("Last run ${dateOf(it)}") }
        if (item.due) add(item.part.takes)
        // A part the phone can do says so ("With your phone: fewer questions").
        dev.nitrate.core.setup.PhoneCheck.line(item)?.let(::add)
    }.joinToString(" · ")
    ListItem(
        selected = false, onClick = onClick, enabled = item.state != CheckupState.NOT_HERE,
        headlineContent = { Text(item.part.title) },
        supportingContent = { Text(detail) },
        trailingContent = { Text(if (item.due) item.state.label else "›", color = dev.nitrate.tv.ui.theme.accentText()) },
        modifier = modifier.widthIn(max = 860.dp),
    )
}

private fun partTitle(id: String) = Checkup.partTitle(id)

private fun dateOf(ms: Long): String = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(ms))
