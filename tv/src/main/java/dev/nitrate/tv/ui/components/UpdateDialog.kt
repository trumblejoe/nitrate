package dev.nitrate.tv.ui.components

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import dev.nitrate.android.update.AppUpdater
import dev.nitrate.android.update.UpdateState
import dev.nitrate.core.update.AppRelease
import dev.nitrate.core.update.VersionChanges
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.R

/** Offers a newer Nitrate from the releases and shows the download until Android's installer takes over. */
@Composable
fun UpdatePrompt(updater: AppUpdater) {
    val state by updater.state.collectAsState()
    UpdateDialog(state, onUpdate = updater::install, onLater = updater::skip, onDismiss = updater::dismiss, onReoffer = updater::offer)
}

private data class Choice(val label: String, val action: () -> Unit)

@Composable
internal fun UpdateDialog(state: UpdateState, onUpdate: (AppRelease) -> Unit, onLater: (AppRelease) -> Unit, onDismiss: () -> Unit, onReoffer: (AppRelease) -> Unit = {}) {
    val context = LocalContext.current
    when (state) {
        is UpdateState.Available -> {
            val notesFocus = remember { FocusRequester() }
            val hasNotes = state.release.changes.isNotEmpty()
            Panel(
                stringResource(R.string.update_dialog_available), { onLater(state.release) },
                listOf(Choice(stringResource(R.string.update_dialog_update_now)) { onUpdate(state.release) }, Choice(stringResource(R.string.update_dialog_later)) { onLater(state.release) }),
                upFromChoices = notesFocus.takeIf { hasNotes },
            ) {
                Text(state.release.title, style = MaterialTheme.typography.titleMedium)
                if (hasNotes) {
                    Text(stringResource(R.string.update_dialog_whats_new), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 6.dp))
                    ReleaseNotes(state.release.changes, notesFocus)
                }
            }
        }
        is UpdateState.Downloading -> Panel(stringResource(R.string.update_dialog_downloading, state.release.title), {}, emptyList()) {
            Column(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth(state.progress.coerceIn(0.02f, 1f)).height(6.dp).background(MaterialTheme.colorScheme.primary)) {}
            }
        }
        is UpdateState.NeedsPermission -> Panel(
            stringResource(R.string.update_dialog_permission_title),
            onDismiss,
            listOf(Choice(stringResource(R.string.update_dialog_open_settings)) { runCatching { context.startActivity(state.settings as android.content.Intent) }; onReoffer(state.release) }, Choice(stringResource(R.string.update_dialog_not_now), onDismiss)),
        ) {
            Text(stringResource(R.string.update_dialog_permission_body), style = MaterialTheme.typography.bodyMedium)
        }
        UpdateState.UpToDate -> Panel(stringResource(R.string.update_dialog_up_to_date), onDismiss, listOf(Choice(stringResource(R.string.update_dialog_ok), onDismiss))) {
            Text(stringResource(R.string.update_dialog_up_to_date_body), style = MaterialTheme.typography.bodyMedium)
        }
        is UpdateState.Failed -> Panel(stringResource(R.string.update_dialog_failed_title), onDismiss, listOf(Choice(stringResource(R.string.update_dialog_ok), onDismiss))) {
            Text(state.why.text(), style = MaterialTheme.typography.bodyMedium)
        }
        else -> Unit
    }
}

/**
 * Every change, under each version's name when the update skips some, in a box of its own height so a long list never pushes the choices off the screen.
 * It rolls slowly by itself (a pause at the top, down to the end, a pause, back to the top) until
 * someone scrolls it with ▲▼, which works once it has focus (Up from the choices goes straight to it).
 */
@Composable
internal fun ReleaseNotes(changes: List<VersionChanges>, focus: FocusRequester = remember { FocusRequester() }, maxHeight: Int = 260) {
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var focused by remember { mutableStateOf(false) }
    var byHand by remember { mutableStateOf(false) }
    val notesLabel = stringResource(R.string.update_dialog_notes_label, changes.flatMap { v -> if (changes.size > 1) listOf(v.title) + v.notes else v.notes }.joinToString(". "))
    LaunchedEffect(changes, byHand) {
        if (byHand) return@LaunchedEffect
        while (true) {
            delay(3_000)
            if (scroll.maxValue <= 0) continue
            // About 40 px a second, so every line can be read as it passes.
            scroll.animateScrollTo(scroll.maxValue, tween(durationMillis = ((scroll.maxValue - scroll.value) * 25).coerceAtLeast(1), easing = LinearEasing))
            delay(3_000)
            scroll.animateScrollTo(0, tween(600))
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = maxHeight.dp)
                .border(2.dp, if (focused) MaterialTheme.colorScheme.primary else Color.Transparent, androidx.tv.material3.MaterialTheme.shapes.small)
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> if (scroll.value < scroll.maxValue) { byHand = true; scope.launch { scroll.animateScrollBy(160f) }; true } else false
                        Key.DirectionUp -> if (scroll.value > 0) { byHand = true; scope.launch { scroll.animateScrollBy(-160f) }; true } else false
                        else -> false
                    }
                }
                .semantics { contentDescription = notesLabel }
                .focusable()
                .verticalScroll(scroll)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            changes.forEachIndexed { i, version ->
                if (changes.size > 1) Text(version.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = if (i == 0) 0.dp else 8.dp))
                version.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (scroll.maxValue > 0) Text(
            if (focused) stringResource(R.string.update_dialog_scroll_focused) else stringResource(R.string.update_dialog_scroll_hint),
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Panel(title: String, onDismiss: () -> Unit, choices: List<Choice>, upFromChoices: FocusRequester? = null, body: @Composable () -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.width(600.dp).background(MaterialTheme.colorScheme.surface, androidx.tv.material3.MaterialTheme.shapes.medium).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 4.dp))
            body()
            if (choices.isNotEmpty()) Column(Modifier.padding(top = 10.dp)) {
                choices.forEachIndexed { i, c ->
                    ListItem(
                        selected = false, onClick = c.action, headlineContent = { Text(c.label) },
                        modifier = (if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .then(if (i == 0 && upFromChoices != null) Modifier.focusProperties { up = upFromChoices } else Modifier),
                    )
                }
            }
        }
        if (choices.isNotEmpty()) TakeFocus(first, title, choices.size)
    }
}
