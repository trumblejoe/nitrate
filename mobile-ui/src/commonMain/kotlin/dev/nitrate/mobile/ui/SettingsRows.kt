package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.core.words.code
import dev.nitrate.android.words.text
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.CardTitles
import dev.nitrate.core.pages.AccentMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.core.episodes.EpisodeOrder.Scope
import dev.nitrate.core.episodes.PreviousEpisodePlugin
import dev.nitrate.core.episodes.PreviousEpisodeSettings
import dev.nitrate.core.playback.CapabilityRules
import dev.nitrate.core.playback.EffectiveCapability
import dev.nitrate.core.playback.MaxResolution
import dev.nitrate.core.playback.Override
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.capabilityLabel
import dev.nitrate.core.playback.formatBitrate
import dev.nitrate.core.playback.SoundMode
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import dev.nitrate.core.playback.soundMode
import dev.nitrate.core.playback.withSoundMode
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import dev.nitrate.core.plugins.settings
import dev.nitrate.core.plugins.update
import dev.nitrate.core.writing.WritingPlugin
import dev.nitrate.core.writing.WritingSettings
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.settings_rows_approve
import dev.nitrate.mobile.ui.res.settings_rows_quick_connect
import dev.nitrate.mobile.ui.res.settings_rows_approve_failed
import dev.nitrate.mobile.ui.res.settings_rows_approved
import dev.nitrate.mobile.ui.res.settings_rows_code
import dev.nitrate.mobile.ui.res.settings_rows_copy
import dev.nitrate.mobile.ui.res.settings_rows_crashed
import dev.nitrate.mobile.ui.res.settings_rows_done
import dev.nitrate.mobile.ui.res.settings_rows_forget
import dev.nitrate.mobile.ui.res.settings_rows_report_failed
import dev.nitrate.mobile.ui.res.settings_rows_report_saved
import dev.nitrate.mobile.ui.res.settings_rows_report_where
import dev.nitrate.mobile.ui.res.settings_rows_send_report
import dev.nitrate.mobile.ui.res.settings_rows_send_report_row
import dev.nitrate.mobile.ui.res.settings_rows_sending
import dev.nitrate.mobile.ui.res.settings_rows_sign_in_device
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.getString

internal fun LazyListScope.group(title: String) {
    // A quiet heading a step below the page's, as More's groups (docs/design.md): no divider, no link colour.
    item(key = "g-$title") {
        Text(
            title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 28.dp, bottom = 6.dp).semantics { heading() },
        )
    }
}

/** A row's quiet chevron: a place to go, not a link in the accent (docs/design.md). */
@Composable
internal fun Chevron() {
    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Link(title: String, detail: String?, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        headlineContent = { Text(title) },
        supportingContent = detail?.let { { Text(it) } },
        // A quiet chevron: a place to go, not a link in the accent.
        trailingContent = { Chevron() },
        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}

/** Where a page's settings apply: this phone only, its display profile, or every device. */
@Composable
internal fun ScopeTag(scope: dev.nitrate.core.settings.SettingScope, profile: String? = null) {
    Text(
        scope.label(tv = false, profile).text(),
        style = MaterialTheme.typography.labelMedium,
        color = accentColor(),
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(accentColor().copy(alpha = 0.12f), MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

internal fun LazyListScope.heading(title: String, scope: dev.nitrate.core.settings.SettingScope? = null, profile: String? = null) {
    item(key = "h-$title") {
        Column(Modifier.padding(top = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            scope?.let { ScopeTag(it, profile) }
        }
    }
}

internal fun LazyListScope.heading(title: dev.nitrate.core.words.Words, scope: dev.nitrate.core.settings.SettingScope? = null) {
    item(key = "h-${title.code()}") {
        Column(Modifier.padding(top = 12.dp)) {
            Text(title.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            scope?.let { ScopeTag(it) }
        }
    }
}

/** Signs in a TV (or any device showing a Quick Connect code) as this account. */
@Composable
internal fun QuickConnectRow(actions: AppActions) {
    var open by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.settings_rows_sign_in_device)) },
        supportingContent = { Text(stringResource(Res.string.settings_rows_quick_connect)) },
        trailingContent = { Chevron() },
    )
    if (open) QuickConnectDialog(actions) { open = false }
}

@Composable
fun QuickConnectDialog(actions: AppActions, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var busy by remember { mutableStateOf(false) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.settings_rows_sign_in_device)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                androidx.compose.material3.OutlinedTextField(
                    code,
                    { code = it.filter(Char::isLetterOrDigit).take(8); status = null },
                    label = { Text(stringResource(Res.string.settings_rows_code)) },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                )
                status?.let { (ok, text) -> Text(text, color = if (ok) accentColor() else MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (status?.first == true) {
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(Res.string.settings_rows_done)) }
            } else {
                androidx.compose.material3.TextButton(
                    enabled = code.length >= 6 && !busy,
                    onClick = {
                        busy = true
                        scope.launch {
                            status = runCatching { actions.server.authorizeQuickConnect(code) }
                                .fold({ true to getString(Res.string.settings_rows_approved) }, { false to (it.said() ?: getString(Res.string.settings_rows_approve_failed)) })
                            busy = false
                        }
                    },
                ) { Text(stringResource(Res.string.settings_rows_approve)) }
            }
        },
        dismissButton = { if (status?.first != true) androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** Sends what this device can play (and what Nitrate allows) to the server's logs, for diagnosing playback. */
@Composable
internal fun DeviceReportRow(actions: AppActions) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    val sendingText = stringResource(Res.string.settings_rows_sending)
    ListItem(
        modifier = Modifier.clickable {
            message = sendingText
            scope.launch {
                message = actions.container.sendPlaybackReport().fold(
                    { name -> getString(Res.string.settings_rows_report_saved, name) },
                    { e -> getString(Res.string.settings_rows_report_failed, (e.said() ?: e::class.simpleName).toString()) },
                )
            }
        },
        headlineContent = { Text(stringResource(Res.string.settings_rows_send_report_row)) },
        supportingContent = { Text(message ?: stringResource(Res.string.settings_rows_report_where)) },
        trailingContent = { Chevron() },
    )
}

/**
 * "Nitrate closed unexpectedly", only after it did: what went wrong (kept on this device, written as
 * it closed), to copy or save in the server's logs for a bug report, or forget.
 */
@Composable
internal fun LastCrashRow(actions: AppActions) {
    var crash by remember { mutableStateOf(actions.container.lastCrash()) }
    val text = crash ?: return
    var open by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    val platform = dev.nitrate.mobile.platform.rememberPlatformActions()
    // Sent with everything else a report holds; the note is forgotten once it's on the server.
    if (sending) SendReportDialog(actions.container, crash = true, onDismiss = { sending = false; crash = actions.container.lastCrash() })
    ListItem(
        modifier = Modifier.clickable { open = true },
        headlineContent = { Text(stringResource(Res.string.settings_rows_crashed)) },
        trailingContent = { Chevron() },
    )
    if (open) NitrateDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(Res.string.settings_rows_crashed)) },
        text = {
            androidx.compose.foundation.layout.Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(text, style = MaterialTheme.typography.bodySmall, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
            }
        },
        confirmButton = {
            androidx.compose.foundation.layout.Row {
                TextButton(onClick = { platform.copy(text, "Nitrate crash") }) { Text(stringResource(Res.string.settings_rows_copy)) }
                TextButton(onClick = { open = false; sending = true }) { Text(stringResource(Res.string.settings_rows_send_report)) }
            }
        },
        dismissButton = { TextButton(onClick = { actions.container.clearLastCrash(); crash = null; open = false }) { Text(stringResource(Res.string.settings_rows_forget)) } },
    )
}
