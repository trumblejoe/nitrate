package dev.nitrate.tv.ui.settings

import dev.nitrate.core.words.code
import dev.nitrate.core.words.joined
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Settings → Checkup → Run what's due: the due checks one after another, in the Checkup's order
 * (speakers, playback test, TV & receiver check, sound timing, then the phone's audio sync check,
 * whose step asks the household's phones to open Check with your phone for it, [PhoneCheckWaiting]),
 * each started at once and only its new parts where that's all that's due. A strip at the top says
 * where it is and holds Next (or Skip); the check's own page is below it, with whatever it offers
 * to change. Then a summary: each check as it stands now, what changed in Picture & Sound in this
 * sitting, and Undo.
 */
@Composable
fun CheckupRunScreen(
    container: AppContainer,
    onDone: () -> Unit,
    /** The checks to run (tests); null: what's due here now. */
    fixed: List<CheckupItem>? = null,
) {
    // Which checks, worked out once as the run starts (they stop being due as they run).
    val plan by produceState(fixed) {
        container.beforeCheck("run")
        if (fixed == null) value = Checkup.runOrder(Checkup.items(container.checkupFacts(tv = true)))
    }
    var at by rememberSaveable { mutableStateOf(0) }
    val parts = plan ?: return Box(Modifier.fillMaxSize().padding(58.dp)) { Text(stringResource(R.string.checkup_run_screen_loading), style = MaterialTheme.typography.titleLarge) }
    if (parts.isEmpty() || at >= parts.size) {
        CheckupSummary(container, parts.map { it.part }, onDone)
        return
    }
    val item = parts[at]
    val nextFocus = remember { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 58.dp, end = 58.dp, top = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(stringResource(R.string.checkup_run_screen_progress, at + 1, parts.size), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            val next = parts.getOrNull(at + 1)?.part?.title?.text()
            OutlinedButton(onClick = { at += 1 }, modifier = Modifier.focusRequester(nextFocus)) {
                Text(if (next != null) stringResource(R.string.checkup_run_screen_next, next) else stringResource(R.string.checkup_run_screen_finish))
            }
        }
        Box(Modifier.weight(1f)) {
            val onlyNew = item.state == CheckupState.NEW_PARTS
            when (item.part) {
                CheckupPart.SPEAKERS -> Column(Modifier.padding(horizontal = 58.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val primary = remember { FocusRequester() }
                    dev.nitrate.tv.ui.setup.SoundStep(container, container.soundOutputOrHdmi(), primary) { at += 1 }
                    LaunchedEffect(Unit) { runCatching { primary.requestFocus() } }
                }
                CheckupPart.PLAYBACK_TEST -> PlaybackTestScreen(container.playbackSettings, container.capabilities, container.server, start = true, onlyNew = onlyNew)
                CheckupPart.TV_CHECK -> TvCheckScreen(container, start = true, onlyNew = onlyNew)
                CheckupPart.SOUND_TIMING -> SoundTimingScreen(container, start = true, onlyNew = onlyNew)
                CheckupPart.AUDIO_SYNC -> Column(Modifier.padding(horizontal = 58.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // Only a phone times it: the household's phones are asked to open Check with your phone for this TV.
                    val ask = remember { FocusRequester() }
                    var waiting by remember { mutableStateOf(false) }
                    Text(stringResource(R.string.checkup_run_screen_audio_sync_title), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.checkup_run_screen_on_phone, dev.nitrate.core.setup.PhoneCheck.TITLE.text()), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.checkup_run_screen_keep_open, CheckupPart.AUDIO_SYNC.takes.text()), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.checkup_run_screen_arrives), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = { waiting = true }, modifier = Modifier.focusRequester(ask)) { Text(stringResource(R.string.checkup_run_screen_ask_phone)) }
                    if (waiting) PhoneCheckWaiting(
                        container, dev.nitrate.core.setup.PhoneCheckPlan(tvCheck = false, audioSync = true), onWithout = null,
                        onClose = { waiting = false; runCatching { ask.requestFocus() } },
                    )
                    LaunchedEffect(Unit) { runCatching { ask.requestFocus() } }
                }
            }
        }
    }
}

/** The end of Run what's due: each check as it stands now, what changed in this sitting, and Undo. */
@Composable
private fun CheckupSummary(container: AppContainer, ran: List<CheckupPart>, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(null)
    val snapshot by container.playbackSettings.snapshot.collectAsState(null)
    val now by produceState<List<CheckupItem>>(emptyList(), settings) { value = Checkup.items(container.checkupFacts(tv = true)) }
    val s = settings
    val snap = snapshot
    val changes = if (s != null && snap != null) SettingsUndo.changes(s, snap) else emptyList()
    var undone by remember { mutableStateOf(false) }
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { done.requestFocus() } }
    LaunchedEffect(now) { if (now.isNotEmpty()) container.checkupSeen(now) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Text(stringResource(R.string.checkup_run_screen_done_title), style = MaterialTheme.typography.headlineMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)) {
                Button(onClick = onDone, modifier = Modifier.focusRequester(done)) { Text(stringResource(R.string.checkup_run_screen_done)) }
                if (changes.isNotEmpty() && !undone) OutlinedButton(onClick = {
                    undone = true
                    scope.launch { container.playbackSettings.undoChecks() }
                    runCatching { done.requestFocus() }
                }) { Text(stringResource(R.string.checkup_run_screen_undo)) }
            }
        }
        item { Text(stringResource(R.string.checkup_run_screen_checks), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp)) }
        items(now.filter { it.part in ran }, key = { it.part.id }) { i ->
            ListItem(
                selected = false, onClick = {},
                headlineContent = { Text(i.part.title.text()) },
                supportingContent = { Text((listOf(i.state.label) + i.reasons).joined().text()) },
                modifier = Modifier.widthIn(max = 860.dp),
            )
        }
        item {
            Text(
                if (changes.isEmpty() || undone) stringResource(R.string.checkup_run_screen_nothing_changed) else stringResource(R.string.checkup_run_screen_changed),
                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 16.dp),
            )
        }
        if (!undone) items(changes, key = { "${it.section.code()}/${it.setting.code()}" }) { d ->
            // Undo's list runs now → before; what changed reads before → now.
            Text(stringResource(R.string.checkup_run_screen_change_line, d.setting.text(), d.to.text(), d.from.text()), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 2.dp))
        }
    }
}
