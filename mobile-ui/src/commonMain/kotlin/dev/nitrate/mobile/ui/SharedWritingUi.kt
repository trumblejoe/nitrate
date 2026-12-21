package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import dev.nitrate.android.words.said
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.android.writing.SharedWriting
import dev.nitrate.core.writing.SharedScriptInfo
import dev.nitrate.core.writing.UserRef
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.shared_writing_from_owner
import dev.nitrate.mobile.ui.res.shared_writing_left
import dev.nitrate.mobile.ui.res.shared_writing_no_one_called
import dev.nitrate.mobile.ui.res.shared_writing_no_one_yet
import dev.nitrate.mobile.ui.res.shared_writing_shared_with
import dev.nitrate.mobile.ui.res.shared_writing_stopped
import dev.nitrate.mobile.ui.res.shared_writing_unreachable
import dev.nitrate.mobile.ui.res.shared_writing_updated
import dev.nitrate.mobile.ui.res.shared_writing_writing_with
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.shared_writing_add
import dev.nitrate.mobile.ui.res.shared_writing_add_by_name
import dev.nitrate.mobile.ui.res.shared_writing_contacting
import dev.nitrate.mobile.ui.res.shared_writing_leave
import dev.nitrate.mobile.ui.res.shared_writing_people
import dev.nitrate.mobile.ui.res.shared_writing_save
import dev.nitrate.mobile.ui.res.shared_writing_share
import dev.nitrate.mobile.ui.res.shared_writing_share_title
import dev.nitrate.mobile.ui.res.shared_writing_shared_title
import dev.nitrate.mobile.ui.res.shared_writing_shared_with_you
import dev.nitrate.mobile.ui.res.shared_writing_stop
import dev.nitrate.mobile.ui.res.shared_writing_stop_confirm

/**
 * Sharing a script: who it's shared with. Not shared yet: pick people and share. The owner
 * changes who's invited or stops sharing for everyone; an invited writer can leave. Everyone
 * always keeps their own copy of the script.
 */
@Composable
fun ShareScriptDialog(shared: SharedWriting, localId: String, onMessage: (String) -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf<SharedScriptInfo?>(null) }
    var people by remember { mutableStateOf<List<UserRef>?>(null) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var byName by remember { mutableStateOf("") }
    var confirmStop by remember { mutableStateOf(false) }
    LaunchedEffect(localId) {
        runCatching {
            info = shared.info(localId)
            people = shared.people()
            chosen = info?.members?.map { it.id }?.toSet().orEmpty()
        }.onFailure { error = it.said() ?: getString(Res.string.shared_writing_unreachable) }
        loading = false
    }
    fun act(block: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            runCatching { block() }.onFailure { error = it.said() ?: getString(Res.string.shared_writing_unreachable) }
            busy = false
        }
    }
    // Synced but with nobody invited yet: still "not shared" here.
    val current = info?.takeIf { it.members.isNotEmpty() || !it.isOwner(shared.userId) }
    val isOwner = current == null || current.isOwner(shared.userId)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (current == null) stringResource(Res.string.shared_writing_share_title) else stringResource(Res.string.shared_writing_shared_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    loading -> Text(stringResource(Res.string.shared_writing_contacting))
                    current != null && !isOwner -> {
                        Text(stringResource(Res.string.shared_writing_from_owner, current.owner.name), style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(Res.string.shared_writing_writing_with, (listOf(current.owner) + current.members).filter { it.id != shared.userId }.joinToString { it.name }))
                    }
                    else -> {
                        Text(stringResource(Res.string.shared_writing_people), style = MaterialTheme.typography.labelLarge)
                        val list = (people.orEmpty() + current?.members.orEmpty()).distinctBy { it.id }.sortedBy { it.name.lowercase() }
                        FadingLazyColumn(Modifier.heightIn(max = 300.dp)) {
                            items(list, key = { it.id }) { p ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { chosen = if (p.id in chosen) chosen - p.id else chosen + p.id }.padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(checked = p.id in chosen, onCheckedChange = null)
                                    Text(p.name, modifier = Modifier.padding(start = 8.dp))
                                }
                            }
                        }
                        // Servers can hide the list: invite by exact user name instead.
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(byName, { byName = it }, label = { Text(stringResource(Res.string.shared_writing_add_by_name)) }, singleLine = true, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                act {
                                    val found = shared.findPerson(byName.trim())
                                    if (found == null) error = getString(Res.string.shared_writing_no_one_called, byName.trim())
                                    else { people = (people.orEmpty() + found).distinctBy { it.id }; chosen = chosen + found.id; byName = "" }
                                }
                            }, enabled = byName.isNotBlank() && !busy) { Text(stringResource(Res.string.shared_writing_add)) }
                        }
                        if (current != null) {
                            if (confirmStop) {
                                TextButton(onClick = {
                                    act { shared.stopSharing(localId); onMessage(getString(Res.string.shared_writing_stopped)); onDismiss() }
                                }) { Text(stringResource(Res.string.shared_writing_stop_confirm), color = MaterialTheme.colorScheme.error) }
                            } else {
                                TextButton(onClick = { confirmStop = true }) { Text(stringResource(Res.string.shared_writing_stop), color = MaterialTheme.colorScheme.error) }
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            when {
                loading -> Unit
                current != null && !isOwner -> TextButton(onClick = {
                    act { shared.leave(localId); onMessage(getString(Res.string.shared_writing_left)); onDismiss() }
                }, enabled = !busy) { Text(stringResource(Res.string.shared_writing_leave)) }
                current == null -> TextButton(onClick = {
                    act {
                        val made = shared.share(localId, chosen.toList())
                        onMessage(getString(Res.string.shared_writing_shared_with, made.members.joinToString { it.name }.ifEmpty { getString(Res.string.shared_writing_no_one_yet) }))
                        onDismiss()
                    }
                }, enabled = !busy && chosen.isNotEmpty()) { Text(stringResource(Res.string.shared_writing_share)) }
                else -> TextButton(onClick = {
                    act { shared.setMembers(localId, chosen.toList()); onMessage(getString(Res.string.shared_writing_updated)); onDismiss() }
                }, enabled = !busy) { Text(stringResource(Res.string.shared_writing_save)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Scripts others shared with this user that aren't on this device yet. */
@Composable
fun SharedWithYou(shared: SharedWriting, linked: Set<String>, onOpen: (SharedScriptInfo) -> Unit) {
    val list by androidx.compose.runtime.produceState<List<SharedScriptInfo>>(emptyList(), linked) {
        value = runCatching { shared.list() }.getOrDefault(emptyList()).filter { it.id !in linked }
    }
    if (list.isEmpty()) return
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(Res.string.shared_writing_shared_with_you), style = MaterialTheme.typography.labelLarge, color = accentColor())
        list.forEach { s ->
            Column(Modifier.fillMaxWidth().clickable { onOpen(s) }.padding(vertical = 8.dp)) {
                Text(s.shownTitle.text(), style = MaterialTheme.typography.bodyLarge)
                Text(stringResource(Res.string.shared_writing_from_owner, s.owner.name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
