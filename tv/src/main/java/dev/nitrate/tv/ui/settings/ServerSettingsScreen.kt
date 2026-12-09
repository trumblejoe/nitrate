package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import dev.nitrate.android.words.string
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.account.ServerSettings
import dev.nitrate.core.account.SettingReach
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Settings → Server-side settings: this account's settings as the Jellyfin server keeps them
 * (languages, subtitles, permissions, Home), each marked with whether it applies in Nitrate, and
 * where to change it. Can be sent to the server's logs or copied.
 */
@Composable
fun ServerSettingsScreen(container: AppContainer) {
    val result by produceState<Result<ServerSettings>?>(null) { value = runCatching { container.server.serverSettings() } }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val first = remember { FocusRequester() }
    var message by remember { mutableStateOf<String?>(null) }
    LazyColumn(
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Column(Modifier.padding(bottom = 12.dp).widthIn(max = 900.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.server_settings_title), style = MaterialTheme.typography.headlineMedium)
                ScopeTag(dev.nitrate.core.settings.SettingScope.EVERYWHERE)
                val settings = result?.getOrNull()
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                    OutlinedButton(onClick = {
                        settings ?: return@OutlinedButton
                        message = context.getString(R.string.server_settings_saving)
                        scope.launch {
                            message = runCatching { container.server.sendClientLog("Nitrate server-side settings\n\n" + settings.render { it.string() }) }
                                .fold({ context.getString(R.string.server_settings_saved_as, it) }, { context.getString(R.string.save_failed, it.said().toString()) })
                        }
                    }, enabled = settings != null, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.server_settings_save_to_logs)) }
                    OutlinedButton(onClick = {
                        settings ?: return@OutlinedButton
                        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                        scope.launch { clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Nitrate server-side settings", settings.render { it.string() })) }
                        message = if (clipboard != null) context.getString(R.string.server_settings_copied) else context.getString(R.string.server_settings_no_clipboard)
                    }, enabled = settings != null) { Text(stringResource(R.string.server_settings_copy)) }
                }
                message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
                result?.exceptionOrNull()?.let { Text(stringResource(R.string.server_settings_unreachable, it.saidText().toString()), color = MaterialTheme.colorScheme.error) }
                if (result == null) Text(stringResource(R.string.server_settings_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        result?.getOrNull()?.groups?.forEach { g ->
            item(key = g.title.toString()) {
                Column(Modifier.padding(top = 16.dp, bottom = 4.dp)) {
                    Text(g.title.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    g.where?.let { Text(stringResource(R.string.server_settings_change_in, it.text()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            g.settings.forEach { s ->
                item(key = g.title.toString() + s.label) {
                    // Focusable, so the list scrolls with the D-pad.
                    ListItem(
                        selected = false,
                        onClick = {},
                        headlineContent = { Text(s.label.text()) },
                        supportingContent = {
                            Text(
                                s.note?.let { stringResource(R.string.server_settings_reach_note, s.reach.label.text(), it.text()) } ?: s.reach.label.text(),
                                color = if (s.reach == SettingReach.JELLYFIN_APPS) Color(0xFF9AA0A6) else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingContent = { Text(s.value.text(), style = MaterialTheme.typography.titleMedium) },
                        modifier = Modifier.widthIn(max = 900.dp),
                    )
                }
            }
        }
    }
    LaunchedEffect(result != null) { runCatching { first.requestFocus() } }
}
