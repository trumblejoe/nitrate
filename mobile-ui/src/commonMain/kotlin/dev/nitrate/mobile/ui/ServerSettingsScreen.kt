package dev.nitrate.mobile.ui

import kotlinx.coroutines.launch
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.account.ServerSettings
import dev.nitrate.core.account.SettingReach
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.server_settings_change_in
import dev.nitrate.mobile.ui.res.server_settings_reach_note
import dev.nitrate.mobile.ui.res.server_settings_contacting
import dev.nitrate.mobile.ui.res.server_settings_copied
import dev.nitrate.mobile.ui.res.server_settings_copy
import dev.nitrate.mobile.ui.res.server_settings_failed
import dev.nitrate.mobile.ui.res.server_settings_row_detail
import dev.nitrate.mobile.ui.res.server_settings_title
import org.jetbrains.compose.resources.stringResource

/** Settings row (Account): what's set for this account on the Jellyfin server. */
@Composable
fun ServerSettingsRow(actions: AppActions) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.server_settings_title)) },
        supportingContent = { Text(stringResource(Res.string.server_settings_row_detail)) },
        trailingContent = { Text("›", color = MaterialTheme.colorScheme.primary) },
    )
    if (open) ServerSettingsDialog(actions) { open = false }
}

/**
 * The account's settings as the Jellyfin server keeps them, in groups, each marked with whether
 * it applies in Nitrate or only in Jellyfin's own apps, and where to change it. Copyable.
 */
@Composable
fun ServerSettingsDialog(actions: AppActions, onDismiss: () -> Unit) {
    val platformActions = dev.nitrate.mobile.platform.rememberPlatformActions()
    val result by produceState<Result<ServerSettings>?>(null) { value = runCatching { actions.server.serverSettings() } }
    var copied by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.server_settings_title), modifier = Modifier.weight(1f))
                val settings = result?.getOrNull()
                IconButton(onClick = { settings?.let { s -> scope.launch { platformActions.copy(s.render { it.string() }, "Nitrate server-side settings"); copied = true } } }, enabled = settings != null) {
                    Icon(CopyIcon, stringResource(Res.string.server_settings_copy))
                }
            }
        },
        text = {
            val r = result
            when {
                r == null -> Text(stringResource(Res.string.server_settings_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                r.isFailure -> Text(stringResource(Res.string.server_settings_failed, r.exceptionOrNull()?.message.toString()), color = MaterialTheme.colorScheme.error)
                else -> FadingLazyColumn(Modifier.heightIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (copied) item {
                        Text(stringResource(Res.string.server_settings_copied), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    r.getOrThrow().groups.forEach { g ->
                        item(key = g.title.toString()) {
                            Column(Modifier.padding(top = 14.dp)) {
                                Text(g.title.text(), style = MaterialTheme.typography.titleSmall, color = accentColor())
                                g.where?.let { Text(stringResource(Res.string.server_settings_change_in, it.text()), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                        }
                        g.settings.forEach { s ->
                            item(key = g.title.toString() + s.label) {
                                Column(Modifier.padding(top = 6.dp)) {
                                    Row(verticalAlignment = Alignment.Top) {
                                        Text(s.label.text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                        Text(s.value.text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
                                    }
                                    Text(
                                        s.note?.let { stringResource(Res.string.server_settings_reach_note, s.reach.label.text(), it.text()) } ?: s.reach.label.text(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (s.reach == SettingReach.JELLYFIN_APPS) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}
