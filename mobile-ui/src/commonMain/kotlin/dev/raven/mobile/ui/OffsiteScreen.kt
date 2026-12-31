package dev.raven.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import dev.raven.android.words.saidText
import dev.raven.android.words.text
import dev.raven.core.admin.BackedUpPerson
import dev.raven.core.admin.OffsiteFile
import dev.raven.core.admin.OffsiteStatus
import dev.raven.core.admin.OpenedBackup
import dev.raven.core.admin.bytesLabel
import dev.raven.mobile.platform.formatDateTime
import dev.raven.mobile.platform.rememberPlatformActions
import dev.raven.mobile.ui.res.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** What the Settings row says of it: when the last was made, or that it failed. */
@Composable
internal fun offsiteDetail(actions: AppActions): String {
    val status by produceState<OffsiteStatus?>(null) { value = runCatching { actions.server.offsite() }.getOrNull() }
    val s = status
    return when {
        s == null || s.repository == null && !s.restartNeeded -> stringResource(Res.string.offsite_detail)
        s.restartNeeded -> stringResource(Res.string.offsite_restart_title)
        s.failedAtMs != null -> stringResource(Res.string.offsite_detail_failed)
        else -> s.last?.let { stringResource(Res.string.offsite_detail_last, formatDateTime(it.atMs)) } ?: stringResource(Res.string.offsite_detail)
    }
}

/**
 * Settings → Tools → Off-site backup (admins; Companion `offsite`): an encrypted copy of everything Raven keeps, in
 * the admin's private GitHub repository once a week; setting it up, how it's going, and restoring one.
 */
@Composable
fun OffsiteScreen(actions: AppActions) {
    val server = actions.server
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<OffsiteStatus?>(null) }
    var failed by remember { mutableStateOf<Throwable?>(null) }
    var busy by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    var stopping by remember { mutableStateOf(false) }
    var restarting by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf<OffsiteFile?>(null) }
    // The list is asked of GitHub: when it's shown, and after a backup.
    var again by remember { mutableIntStateOf(0) }
    fun ask(then: () -> Unit = {}, what: suspend () -> OffsiteStatus) {
        if (busy) return
        busy = true
        failed = null
        scope.launch {
            try { status = what(); then() } catch (e: CancellationException) { throw e } catch (e: Exception) { failed = e } finally { busy = false }
        }
    }
    LaunchedEffect(Unit) { ask { server.offsite() } }
    LaunchedEffect(status?.working) {
        val was = status?.working ?: return@LaunchedEffect
        while (status?.working != null) {
            delay(2_000)
            runCatching { server.offsite() }.onSuccess { status = it }
        }
        if (was == OffsiteStatus.Work.BACKUP) again++
    }
    val s = status

    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(Res.string.offsite_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        if (s?.opened == null && s?.restartNeeded != true) Text(stringResource(Res.string.offsite_intro), color = MaterialTheme.colorScheme.onSurfaceVariant)
        failed?.let { Text(it.saidText() ?: stringResource(Res.string.offsite_failed), color = MaterialTheme.colorScheme.error) }
        if (s == null) {
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else OutlinedButton(onClick = { ask { server.offsite() } }) { Text(stringResource(Res.string.offsite_try_again)) }
            return@Column
        }
        when {
            restarting -> Text(stringResource(Res.string.offsite_restarting), style = MaterialTheme.typography.titleMedium)
            s.restartNeeded -> RestartPart(
                busy,
                onRestart = { ask(then = { restarting = true }) { server.restartForOffsite() } },
                onCallOff = { ask { server.discardOffsite() } },
            )
            s.opened != null -> OpenedPart(s.opened!!, busy, onRestore = { settings -> ask { server.restoreOffsite(settings) } }, onCancel = { ask { server.discardOffsite() } })
            s.repository == null || changing -> ConnectPart(s.repository, busy, onCancel = { changing = false }.takeIf { s.repository != null }) { repository, token, passphrase ->
                ask(then = { changing = false; again++ }) { server.connectOffsite(repository, token, passphrase) }
            }
            else -> {
                StatusPart(s, busy, onBackUp = { ask { server.backUpOffsite() } }, onChange = { failed = null; changing = true }, onStop = { stopping = true })
                Files(actions, again, enabled = s.working == null && !busy) { opening = it }
            }
        }
    }
    if (stopping) RavenDialog(
        onDismissRequest = { stopping = false },
        title = { Text(stringResource(Res.string.offsite_stop_title)) },
        text = { Text(stringResource(Res.string.offsite_stop_text)) },
        confirmButton = { TextButton(onClick = { stopping = false; ask { server.disconnectOffsite() } }) { Text(stringResource(Res.string.offsite_stop)) } },
        dismissButton = { TextButton(onClick = { stopping = false }) { Text(stringResource(Res.string.cancel)) } },
    )
    opening?.let { file ->
        PassphraseDialog(file, onDismiss = { opening = null }) { passphrase -> opening = null; ask { server.openOffsite(file.id, passphrase) } }
    }
}

/** Setting it up: the repository, the token and the passphrase, with where GitHub makes the first two. */
@Composable
private fun ColumnScope.ConnectPart(now: String?, busy: Boolean, onCancel: (() -> Unit)?, onConnect: (String, String, String) -> Unit) {
    val platform = rememberPlatformActions()
    var repository by remember { mutableStateOf(now.orEmpty()) }
    var token by remember { mutableStateOf("") }
    var passphrase by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    @Composable fun Step(title: String, text: String) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Step(stringResource(Res.string.offsite_step_repository), stringResource(Res.string.offsite_step_repository_text))
    OutlinedButton(onClick = { platform.openUrl(OffsiteStatus.NEW_REPOSITORY) }) { Text(stringResource(Res.string.offsite_make_repository)) }
    OutlinedTextField(repository, { repository = it }, label = { Text(stringResource(Res.string.offsite_repository)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
    Step(stringResource(Res.string.offsite_step_token), stringResource(Res.string.offsite_step_token_text))
    OutlinedButton(onClick = { platform.openUrl(OffsiteStatus.NEW_TOKEN) }) { Text(stringResource(Res.string.offsite_make_token)) }
    Secret(token, { token = it }, stringResource(Res.string.offsite_token))
    Step(stringResource(Res.string.offsite_step_passphrase), stringResource(Res.string.offsite_step_passphrase_text))
    Secret(passphrase, { passphrase = it }, stringResource(Res.string.offsite_passphrase))
    Secret(repeated, { repeated = it }, stringResource(Res.string.offsite_passphrase_again))
    val short = passphrase.length < OffsiteStatus.SHORTEST_PASSPHRASE
    if (passphrase.isNotEmpty() && short) Text(stringResource(Res.string.offsite_passphrase_short, OffsiteStatus.SHORTEST_PASSPHRASE), color = MaterialTheme.colorScheme.error)
    else if (repeated.isNotEmpty() && repeated != passphrase) Text(stringResource(Res.string.offsite_passphrase_differs), color = MaterialTheme.colorScheme.error)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { onConnect(repository, token, passphrase) }, enabled = !busy && repository.isNotBlank() && token.isNotBlank() && !short && repeated == passphrase) {
            Text(stringResource(if (busy) Res.string.offsite_connecting else Res.string.offsite_connect))
        }
        onCancel?.let { TextButton(onClick = it) { Text(stringResource(Res.string.cancel)) } }
    }
}

@Composable
private fun Secret(value: String, onChange: (String) -> Unit, label: String) = OutlinedTextField(
    value, onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
)

/** How it's going, a backup now, and changing or stopping it. */
@Composable
private fun StatusPart(s: OffsiteStatus, busy: Boolean, onBackUp: () -> Unit, onChange: () -> Unit, onStop: () -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(s.repository.orEmpty(), style = MaterialTheme.typography.titleMedium)
        Text(s.last?.let { stringResource(Res.string.offsite_last, formatDateTime(it.atMs), bytesLabel(it.bytes).text()) } ?: stringResource(Res.string.offsite_none_yet), color = quiet)
        s.nextAtMs?.let { Text(stringResource(Res.string.offsite_next, formatDateTime(it)), color = quiet) }
        s.failedAtMs?.let {
            Text(stringResource(Res.string.offsite_failed_at, formatDateTime(it)), color = MaterialTheme.colorScheme.error)
            s.problem?.let { why -> Text(why.text(), color = MaterialTheme.colorScheme.error) }
        }
    }
    s.openProblem?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
    s.working?.let {
        Text(stringResource(if (it == OffsiteStatus.Work.BACKUP) Res.string.offsite_backing_up else Res.string.offsite_opening))
        LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    Button(onClick = onBackUp, enabled = !busy && s.working == null) { Text(stringResource(Res.string.offsite_back_up)) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = onChange, enabled = !busy) { Text(stringResource(Res.string.offsite_change)) }
        TextButton(onClick = onStop, enabled = !busy) { Text(stringResource(Res.string.offsite_stop)) }
    }
}

/** The backups on GitHub, each to be restored. */
@Composable
private fun Files(actions: AppActions, again: Int, enabled: Boolean, onOpen: (OffsiteFile) -> Unit) {
    val files by produceState<Result<List<OffsiteFile>>?>(null, again) { value = runCatching { actions.server.offsiteFiles() } }
    Text(stringResource(Res.string.offsite_files), style = MaterialTheme.typography.titleMedium)
    val read = files
    when {
        read == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        read.isFailure -> Text(read.exceptionOrNull()?.saidText() ?: stringResource(Res.string.offsite_failed), color = MaterialTheme.colorScheme.error)
        read.getOrThrow().isEmpty() -> Text(stringResource(Res.string.offsite_none_yet), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> read.getOrThrow().forEach { f ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(formatDateTime(f.atMs))
                    Text(bytesLabel(f.bytes).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val spoken = stringResource(Res.string.offsite_restore_named, formatDateTime(f.atMs))
                TextButton(onClick = { onOpen(f) }, enabled = enabled, modifier = Modifier.labelled(spoken)) { Text(stringResource(Res.string.offsite_restore_choose)) }
            }
        }
    }
}

@Composable
private fun PassphraseDialog(file: OffsiteFile, onDismiss: () -> Unit, onOpen: (String) -> Unit) {
    var passphrase by remember { mutableStateOf("") }
    RavenDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.offsite_open_title, formatDateTime(file.atMs))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.offsite_open_text))
                Secret(passphrase, { passphrase = it }, stringResource(Res.string.offsite_passphrase))
            }
        },
        confirmButton = { TextButton(onClick = { onOpen(passphrase) }, enabled = passphrase.isNotEmpty()) { Text(stringResource(Res.string.offsite_open)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** An opened backup: whose data it has and who gets it, then Restore. */
@Composable
private fun OpenedPart(o: OpenedBackup, busy: Boolean, onRestore: (Boolean) -> Unit, onCancel: () -> Unit) {
    var settings by remember(o) { mutableStateOf(o.newServer) }
    Text(stringResource(Res.string.offsite_opened, formatDateTime(o.atMs)), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(Res.string.offsite_opened_text))
    @Composable fun People(here: BackedUpPerson.Here, line: @Composable (String) -> String) {
        val names = o.people.filter { it.here == here }.map { it.name }
        if (names.isNotEmpty()) Text(line(names.joinToString()), color = if (here == BackedUpPerson.Here.MISSING) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
    }
    People(BackedUpPerson.Here.SAME) { stringResource(Res.string.offsite_people_same, it) }
    People(BackedUpPerson.Here.RENAMED) { stringResource(Res.string.offsite_people_renamed, it) }
    People(BackedUpPerson.Here.MISSING) { stringResource(Res.string.offsite_people_missing, it) }
    Row(Modifier.fillMaxWidth().toggleable(settings, role = Role.Switch) { settings = it }.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.offsite_settings_too))
            Text(stringResource(Res.string.offsite_settings_too_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(settings, null)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = { onRestore(settings) }, enabled = !busy) { Text(stringResource(Res.string.offsite_restore)) }
        TextButton(onClick = onCancel, enabled = !busy) { Text(stringResource(Res.string.cancel)) }
    }
}

@Composable
private fun RestartPart(busy: Boolean, onRestart: () -> Unit, onCallOff: () -> Unit) {
    Text(stringResource(Res.string.offsite_restart_title), style = MaterialTheme.typography.titleMedium)
    Text(stringResource(Res.string.offsite_restart_text))
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onRestart, enabled = !busy) { Text(stringResource(Res.string.offsite_restart)) }
        TextButton(onClick = onCallOff, enabled = !busy) { Text(stringResource(Res.string.offsite_call_off)) }
    }
}
