package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.core.MediaServer
import dev.nitrate.core.account.TrustedDevice
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.launch

/** Household devices' first part: the devices trusted to sign back in, those waiting first. */
internal fun LazyListScope.trustedDevices(devices: List<TrustedDevice>, nowMs: Long, onOpen: (TrustedDevice) -> Unit) {
    if (devices.isEmpty()) return
    item { Text(stringResource(R.string.trusted_heading), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 14.dp)) }
    items(devices, key = { "t" + it.key }) { d ->
        ListItem(
            selected = false,
            onClick = { onOpen(d) },
            headlineContent = { Text(d.title.text()) },
            supportingContent = {
                Column {
                    Text(d.status(nowMs).text(), style = MaterialTheme.typography.bodySmall, color = if (d.waiting) TrustedAmber else androidx.compose.ui.graphics.Color.Unspecified)
                    d.history(nowMs)?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall) }
                }
            },
        )
    }
}

private val TrustedAmber = androidx.compose.ui.graphics.Color(0xFFFFB74D)

/** One trusted device: approving it, letting it sign itself back in, and removing it (which asks first). */
@Composable
internal fun TrustedDeviceDialog(server: MediaServer, device: TrustedDevice, nowMs: Long, onChanged: () -> Unit, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var auto by remember(device.key) { mutableStateOf(device.auto) }
    var removing by remember(device.key) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    fun act(then: () -> Unit = {}, what: suspend () -> Unit) {
        error = null
        scope.launch {
            runCatching { what() }.onSuccess { onChanged(); then() }.onFailure { error = it.said() ?: context.getString(R.string.trusted_failed) }
        }
    }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss = onDismiss, width = 760) {
        Text(device.title.text(), style = MaterialTheme.typography.headlineSmall)
        if (removing) {
            Text(stringResource(R.string.trusted_remove_question), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            // The switch says it otherwise.
            if (device.waiting || device.approved) Text(device.status(nowMs).text(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            device.history(nowMs)?.let { Text(it.text(), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (device.canAuto) {
                ToggleRow(stringResource(R.string.trusted_auto_switch), auto, stringResource(R.string.trusted_auto_detail)) { on ->
                    act({ auto = on }) { server.setTrustedAuto(device.userId, device.deviceId, on) }
                }
            } else Text(stringResource(R.string.trusted_admin_note), style = MaterialTheme.typography.bodySmall)
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 10.dp)) {
            if (removing) {
                OutlinedButton(onClick = { removing = false }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.trusted_keep)) }
                Button(onClick = { act(onDismiss) { server.removeTrusted(device.userId, device.deviceId) } }) { Text(stringResource(R.string.trusted_remove)) }
            } else {
                if (device.waiting) Button(onClick = { act(onDismiss) { server.approveTrusted(device.userId, device.deviceId) } }, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.trusted_approve)) }
                OutlinedButton(onClick = onDismiss, modifier = if (device.waiting) Modifier else Modifier.focusRequester(first)) { Text(stringResource(R.string.close)) }
                OutlinedButton(onClick = { removing = true }) { Text(stringResource(R.string.trusted_remove)) }
            }
        }
        // Again when it asks: the button that had focus is gone.
        TakeFocus(first, removing)
    }
}
