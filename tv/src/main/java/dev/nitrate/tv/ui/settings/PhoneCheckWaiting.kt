package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.remote.RemoteSync
import dev.nitrate.core.setup.PhoneCheck
import dev.nitrate.core.setup.PhoneCheckPlan
import kotlinx.coroutines.flow.first
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * The Checkup asking for a phone (core [PhoneCheck]): while this shows, the household's phones are
 * asked to open "Check with your phone" for this TV with [plan] ([dev.nitrate.tv.ui.player.AskPhones],
 * a [dev.nitrate.core.remote.RemotePrompt.Kind.CHECK_WITH_PHONE] question, repeated for a phone
 * opening Nitrate meanwhile). It says whether a phone answered; the phone starting (its WATCH or
 * first sync clip) closes it, as this TV's pages for the check open by themselves. Go on without it
 * runs the checks here as before ([onWithout]; null where only a phone can do them); Back or Cancel
 * closes it ([onClose]) and the phones stop being asked. [needs]: what opened it that only a phone
 * answers (the TV check's film motion), said first.
 */
@Composable
fun PhoneCheckWaiting(container: AppContainer, plan: PhoneCheckPlan, onWithout: (() -> Unit)?, onClose: () -> Unit, needs: String? = null) {
    val close by rememberUpdatedState(onClose)
    // Asked again (a new question) after a phone said Not now.
    var round by remember { mutableIntStateOf(0) }
    val prompt = remember(plan, round) {
        PhoneCheck.prompt("phonecheck-${System.currentTimeMillis()}", container.server.deviceId.orEmpty(), container.platform.identity.deviceName, plan)
    }
    var answer by remember(round) { mutableStateOf<String?>(null) }
    dev.nitrate.tv.ui.player.AskPhones(container.remote, prompt.takeIf { answer == null }) { answer = it }
    // The phone has started: this TV's check (or its first sync clip) is opening.
    LaunchedEffect(Unit) {
        container.remote.syncAsks.first { it.kind == RemoteSync.Kind.WATCH || it.kind == RemoteSync.Kind.PLAY }
        close()
    }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = onClose, width = 640) {
        // Back closes it, handled as a key as well as by the dialog (focus goes back to what opened it).
        androidx.compose.foundation.layout.Column(
            Modifier.onPreviewKeyEvent { e ->
                if (e.key != Key.Back) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) close()
                true
            },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val primary = remember { FocusRequester() }
            val again = remember { FocusRequester() }
            needs?.let { Text(stringResource(R.string.phone_check_waiting_requires, it), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Text(PhoneCheck.TITLE.text(), style = MaterialTheme.typography.headlineSmall)
            Text(
                when (answer) {
                    null -> stringResource(R.string.phone_check_waiting_waiting)
                    PhoneCheck.CHOICE_OPEN -> stringResource(R.string.phone_check_waiting_opened)
                    else -> stringResource(R.string.phone_check_waiting_declined)
                },
                style = MaterialTheme.typography.titleLarge,
            )
            Text(PhoneCheck.words(plan).text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.phone_check_waiting_on_phone, PhoneCheck.TITLE.text()), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.phone_check_waiting_keep_open), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 12.dp)) {
                if (answer != null && answer != PhoneCheck.CHOICE_OPEN) {
                    Button(onClick = { round += 1; runCatching { primary.requestFocus() } }, modifier = Modifier.focusRequester(again)) { Text(stringResource(R.string.phone_check_waiting_ask_again)) }
                }
                if (onWithout != null) {
                    Button(onClick = onWithout, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.phone_check_waiting_continue_without)) }
                    OutlinedButton(onClick = onClose) { Text(stringResource(R.string.cancel)) }
                } else {
                    OutlinedButton(onClick = onClose, modifier = Modifier.focusRequester(primary)) { Text(stringResource(R.string.cancel)) }
                }
            }
            LaunchedEffect(Unit) { runCatching { primary.requestFocus() } }
            // A phone saying Not now: Ask again takes focus.
            LaunchedEffect(answer) { if (answer != null && answer != PhoneCheck.CHOICE_OPEN) runCatching { again.requestFocus() } }
        }
    }
}
