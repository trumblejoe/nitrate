package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.account.TrustedDevice
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.trusted_admin_note
import dev.nitrate.mobile.ui.res.trusted_approve
import dev.nitrate.mobile.ui.res.trusted_auto_detail
import dev.nitrate.mobile.ui.res.trusted_auto_switch
import dev.nitrate.mobile.ui.res.trusted_failed
import dev.nitrate.mobile.ui.res.trusted_heading
import dev.nitrate.mobile.ui.res.trusted_keep
import dev.nitrate.mobile.ui.res.trusted_not_now
import dev.nitrate.mobile.ui.res.trusted_prompt
import dev.nitrate.mobile.ui.res.trusted_prompt_title
import dev.nitrate.mobile.ui.res.trusted_remove
import dev.nitrate.mobile.ui.res.trusted_remove_question
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private val Amber = Color(0xFFFFB74D)

/** Household devices' first part: the devices trusted to sign back in, those waiting first. */
internal fun LazyListScope.trustedDevices(devices: List<TrustedDevice>, nowMs: Long, onOpen: (TrustedDevice) -> Unit) {
    if (devices.isEmpty()) return
    item { SectionHeader(stringResource(Res.string.trusted_heading)) }
    items(devices, key = { "t" + it.key }) { d ->
        Column(Modifier.fillMaxWidth().clickable { onOpen(d) }.padding(horizontal = ScreenPadding, vertical = 8.dp)) {
            Text(d.title.text(), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(d.status(nowMs).text(), style = MaterialTheme.typography.bodySmall, color = if (d.waiting) Amber else MaterialTheme.colorScheme.onSurfaceVariant)
            d.history(nowMs)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun AutoLine(on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = on, role = Role.Switch, onValueChange = onChange).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.trusted_auto_switch))
            Text(stringResource(Res.string.trusted_auto_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = null)
    }
}

/** One trusted device: approving it, letting it sign itself back in, and removing it (which asks first). */
@Composable
internal fun TrustedDeviceDialog(actions: AppActions, device: TrustedDevice, nowMs: Long, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var auto by remember(device.key) { mutableStateOf(device.auto) }
    var removing by remember(device.key) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun act(then: () -> Unit = {}, what: suspend () -> Unit) {
        error = null
        scope.launch {
            runCatching { what() }.onSuccess { onChanged(); then() }.onFailure { error = it.said() ?: getString(Res.string.trusted_failed) }
        }
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(device.title.text()) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (removing) Text(stringResource(Res.string.trusted_remove_question))
                else {
                    // The switch says it otherwise.
                    if (device.waiting || device.approved) Text(device.status(nowMs).text())
                    device.history(nowMs)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall) }
                    if (device.canAuto) AutoLine(auto) { on -> act({ auto = on }) { actions.server.setTrustedAuto(device.userId, device.deviceId, on) } }
                    else Text(stringResource(Res.string.trusted_admin_note), style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            when {
                removing -> TextButton(onClick = { act(onDismiss) { actions.server.removeTrusted(device.userId, device.deviceId) } }) { Text(stringResource(Res.string.trusted_remove)) }
                device.waiting -> TextButton(onClick = { act(onDismiss) { actions.server.approveTrusted(device.userId, device.deviceId) } }) { Text(stringResource(Res.string.trusted_approve)) }
                else -> TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
            }
        },
        dismissButton = {
            if (removing) TextButton(onClick = { removing = false }) { Text(stringResource(Res.string.trusted_keep)) }
            else TextButton(onClick = { removing = true }) { Text(stringResource(Res.string.trusted_remove)) }
        },
    )
}

/**
 * Administrators: a device that lost its sign-in asks to come back. Approve signs it in, and the
 * switch lets it do so by itself from then on; Not now leaves it waiting in Household devices.
 */
@Composable
fun ReturnPrompt(actions: AppActions, hidden: Boolean) {
    val waiting by actions.container.returnsWaiting.collectAsState()
    var later by remember { mutableStateOf(setOf<String>()) }
    val device = waiting.firstOrNull { "${it.key}:${it.askedAtMs}" !in later } ?: return
    if (hidden) return
    val scope = rememberCoroutineScope()
    var auto by remember(device.key) { mutableStateOf(false) }
    var error by remember(device.key) { mutableStateOf<String?>(null) }
    fun notNow() { later = later + "${device.key}:${device.askedAtMs}" }
    NitrateDialog(
        onDismissRequest = ::notNow,
        title = { Text(stringResource(Res.string.trusted_prompt_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.trusted_prompt, device.title.text()))
                if (device.canAuto) AutoLine(auto) { auto = it }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch {
                    runCatching {
                        // Approved first: turned on alone it might sign in before the approval, which would then find nobody asking.
                        actions.server.approveTrusted(device.userId, device.deviceId)
                        if (auto) actions.server.setTrustedAuto(device.userId, device.deviceId, true)
                    }.onSuccess { notNow() }.onFailure { error = it.said() ?: getString(Res.string.trusted_failed) }
                    actions.container.refreshReturns()
                }
            }) { Text(stringResource(Res.string.trusted_approve)) }
        },
        dismissButton = { TextButton(onClick = ::notNow) { Text(stringResource(Res.string.trusted_not_now)) } },
    )
}
