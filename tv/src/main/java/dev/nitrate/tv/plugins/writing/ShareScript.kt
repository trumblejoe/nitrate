package dev.nitrate.tv.plugins.writing

import dev.nitrate.android.words.text
import dev.nitrate.android.words.said
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.Checkbox
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.writing.SharedWriting
import dev.nitrate.core.writing.SharedScriptInfo
import dev.nitrate.core.writing.UserRef
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.launch

/**
 * Who a script is shared with, D-pad first: tick people (OK on each), then Share or Save. The
 * owner can stop sharing for everyone; an invited writer can leave. Everyone keeps their copy.
 */
@Composable
internal fun SharePanel(shared: SharedWriting, localId: String, onMessage: (String) -> Unit, onDone: () -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<SharedScriptInfo?>(null) }
    var people by remember { mutableStateOf<List<UserRef>>(emptyList()) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var byName by remember { mutableStateOf("") }
    var confirmStop by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val context = LocalContext.current
    LaunchedEffect(localId) {
        runCatching {
            info = shared.info(localId)
            people = shared.people()
            chosen = info?.members?.map { it.id }?.toSet().orEmpty()
        }.onFailure { error = it.said() ?: context.getString(R.string.share_script_unreachable) }
        loading = false
        runCatching { first.requestFocus() }
    }
    fun act(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            runCatching { block() }.onFailure { error = it.said() ?: context.getString(R.string.share_script_unreachable) }
            busy = false
        }
    }
    // Synced but with nobody invited yet: still "not shared" here.
    val current = info?.takeIf { it.members.isNotEmpty() || !it.isOwner(shared.userId) }
    val isOwner = current == null || current.isOwner(shared.userId)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (current == null) stringResource(R.string.share_script_title_share) else stringResource(R.string.share_script_title_shared), style = MaterialTheme.typography.titleLarge)
        when {
            loading -> Text(stringResource(R.string.share_script_contacting))
            current != null && !isOwner -> {
                Text(stringResource(R.string.share_script_shared_by, current.owner.name,
                    (listOf(current.owner) + current.members).filter { it.id != shared.userId }.joinToString { it.name }))
                Text(stringResource(R.string.share_script_leave_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { act { shared.leave(localId); onMessage(context.getString(R.string.share_script_left)); onDone() } }, enabled = !busy, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.share_script_leave)) }
                    OutlinedButton(onClick = onDone) { Text(stringResource(R.string.share_script_back)) }
                }
            }
            else -> {
                Text(
                    stringResource(R.string.share_script_only_selected),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (current == null) Button(onClick = {
                        act { val made = shared.share(localId, chosen.toList()); onMessage(context.getString(R.string.share_script_shared_with, made.members.joinToString { it.name })); onDone() }
                    }, enabled = !busy && chosen.isNotEmpty(), modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.share_script_share)) }
                    else Button(onClick = { act { shared.setMembers(localId, chosen.toList()); onMessage(context.getString(R.string.share_script_updated)); onDone() } }, enabled = !busy, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.share_script_save)) }
                    OutlinedButton(onClick = onDone) { Text(stringResource(R.string.share_script_back)) }
                    if (current != null) OutlinedButton(onClick = {
                        if (confirmStop) act { shared.stopSharing(localId); onMessage(context.getString(R.string.share_script_stopped)); onDone() } else confirmStop = true
                    }, enabled = !busy) { Text(if (confirmStop) stringResource(R.string.share_script_stop_confirm) else stringResource(R.string.share_script_stop)) }
                }
                // Servers can hide the list of people: invite by exact user name instead.
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvTextField(byName, { byName = it }, stringResource(R.string.share_script_add_by_name), modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        act {
                            val found = shared.findPerson(byName.trim())
                            if (found == null) error = context.getString(R.string.share_script_no_one_called, byName.trim())
                            else { people = (people + found).distinctBy { it.id }; chosen = chosen + found.id; byName = "" }
                        }
                    }, enabled = byName.isNotBlank() && !busy) { Text(stringResource(R.string.share_script_add)) }
                }
                val list = (people + current?.members.orEmpty()).distinctBy { it.id }.sortedBy { it.name.lowercase() }
                LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                    items(list, key = { it.id }) { p ->
                        ListItem(
                            selected = false,
                            onClick = { chosen = if (p.id in chosen) chosen - p.id else chosen + p.id },
                            headlineContent = { Text(p.name) },
                            trailingContent = { dev.nitrate.tv.ui.theme.ThemedCheckbox(checked = p.id in chosen, onCheckedChange = null) },
                        )
                    }
                }
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }
}

/** Scripts others shared with this user that aren't on this TV yet. */
@Composable
internal fun SharedWithYouItems(shared: SharedWriting, linked: Set<String>, onOpen: (SharedScriptInfo) -> Unit) {
    val list by produceState<List<SharedScriptInfo>>(emptyList(), linked) {
        value = runCatching { shared.list() }.getOrDefault(emptyList()).filter { it.id !in linked }
    }
    if (list.isEmpty()) return
    Text(stringResource(R.string.share_script_shared_with_you), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    list.forEach { s ->
        ListItem(
            selected = false,
            onClick = { onOpen(s) },
            headlineContent = { Text(s.shownTitle.text()) },
            supportingContent = { Text(stringResource(R.string.share_script_from, s.owner.name)) },
        )
    }
}
