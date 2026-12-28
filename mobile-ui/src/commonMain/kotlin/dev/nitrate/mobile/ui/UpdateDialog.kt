package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.nitrate.android.update.AppUpdater
import dev.nitrate.android.update.UpdateState
import dev.nitrate.core.update.AppRelease
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.update_dialog_available
import dev.nitrate.mobile.ui.res.update_dialog_downloading
import dev.nitrate.mobile.ui.res.update_dialog_later
import dev.nitrate.mobile.ui.res.update_dialog_not_now
import dev.nitrate.mobile.ui.res.update_dialog_ok
import dev.nitrate.mobile.ui.res.update_dialog_open_settings
import dev.nitrate.mobile.ui.res.update_dialog_permission_text
import dev.nitrate.mobile.ui.res.update_dialog_permission_title
import dev.nitrate.mobile.ui.res.update_dialog_update
import dev.nitrate.mobile.ui.res.update_dialog_whats_new
import org.jetbrains.compose.resources.stringResource

/** Offers a newer Nitrate from the releases, then shows the download until Android's installer takes over. */
@Composable
fun UpdatePrompt(updater: AppUpdater) {
    val state by updater.state.collectAsState()
    UpdateDialog(state, onUpdate = updater::install, onLater = updater::skip, onDismiss = updater::dismiss, onReoffer = updater::offer)
}

@Composable
fun UpdateDialog(state: UpdateState, onUpdate: (AppRelease) -> Unit, onLater: (AppRelease) -> Unit, onDismiss: () -> Unit, onReoffer: (AppRelease) -> Unit = {}) {
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    when (state) {
        is UpdateState.Available -> NitrateDialog(
            onDismissRequest = { onLater(state.release) },
            title = { Text(stringResource(Res.string.update_dialog_available)) },
            text = { ReleaseNotes(state.release) },
            confirmButton = { TextButton(onClick = { onUpdate(state.release) }) { Text(stringResource(Res.string.update_dialog_update)) } },
            dismissButton = { TextButton(onClick = { onLater(state.release) }) { Text(stringResource(Res.string.update_dialog_later)) } },
        )
        is UpdateState.Downloading -> NitrateDialog(
            onDismissRequest = {},
            title = { Text(stringResource(Res.string.update_dialog_downloading, state.release.title)) },
            text = { LinearProgressIndicator(progress = { state.progress }, color = accentColor(), modifier = Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
        is UpdateState.NeedsPermission -> NitrateDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.update_dialog_permission_title)) },
            text = { Text(stringResource(Res.string.update_dialog_permission_text)) },
            confirmButton = { TextButton(onClick = { platformActions.launch(state.settings); onReoffer(state.release) }) { Text(stringResource(Res.string.update_dialog_open_settings)) } },
            dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.update_dialog_not_now)) } },
        )
        is UpdateState.Failed -> NitrateDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(Res.string.update_dialog_update)) },
            text = { Text(state.why.text()) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.update_dialog_ok)) } },
        )
        else -> Unit
    }
}

@Composable
fun ReleaseNotes(release: AppRelease) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(release.title, style = MaterialTheme.typography.titleSmall)
        if (release.changes.isNotEmpty()) {
            Text(stringResource(Res.string.update_dialog_whats_new), style = MaterialTheme.typography.labelLarge, color = accentColor())
            // Scrolls within a fixed height, so a long list never pushes the buttons away.
            Column(
                Modifier.heightIn(max = 240.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                release.changes.forEachIndexed { i, version ->
                    // Each version under its own name when the update skips some.
                    if (release.changes.size > 1) Text(
                        version.title, style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(top = if (i == 0) 0.dp else 10.dp).semantics { heading() },
                    )
                    version.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
}
