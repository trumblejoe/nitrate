package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.DevicePlays
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.device_plays_agree
import dev.nitrate.mobile.ui.res.device_plays_change
import dev.nitrate.mobile.ui.res.device_plays_device
import dev.nitrate.mobile.ui.res.device_plays_disagree
import dev.nitrate.mobile.ui.res.device_plays_hdmi
import dev.nitrate.mobile.ui.res.device_plays_title
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings → Tools → What this device plays on a phone, tablet or computer ([DevicePlays]): every
 * format with what the device reports, what its checks found, the choice in Formats and what
 * happens, a ⚠ where they disagree and the change that settles it. Tapping a format without one
 * opens Formats.
 */
@Composable
fun DevicePlaysScreen(
    actions: AppActions,
    /** What this device reports (tests give their own). */
    caps: dev.nitrate.core.playback.DeviceCapabilities = actions.container.capabilities,
) {
    val c = actions.container
    val scope = rememberCoroutineScope()
    val openSettings = rememberOpenSettingsPage(actions)
    val settings by c.playbackSettings.settings.collectAsState(null)
    val s = settings ?: return
    val rows = remember(s, caps) { DevicePlays.rows(caps, s) }
    val disagree = DevicePlays.disagreements(rows)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Column(Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(Res.string.device_plays_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    if (disagree == 0) stringResource(Res.string.device_plays_agree) else pluralStringResource(Res.plurals.device_plays_disagree, disagree, disagree),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (disagree == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
        }
        DevicePlays.Group.entries.forEach { group ->
            val inGroup = rows.filter { it.group == group }
            if (inGroup.isEmpty()) return@forEach
            item(key = "h-${group.name}") {
                Text(
                    group.title.text(), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 8.dp),
                )
            }
            items(inGroup, key = { it.id }) { r ->
                ListItem(
                    modifier = Modifier.clickable {
                        if (r.fix == null) openSettings(if (r.group == DevicePlays.Group.SUBTITLES) SettingsPage.SUBTITLES else SettingsPage.ADVANCED)
                    },
                    headlineContent = { Text((if (r.disagreement != null) "⚠ " else "") + r.name.text()) },
                    supportingContent = {
                        Column {
                            Text(listOfNotNull(stringResource(Res.string.device_plays_device, r.android.text()), r.hdmi?.let { stringResource(Res.string.device_plays_hdmi, it.text()) }, r.checks?.text()).joinToString(" · "))
                            r.disagreement?.let { Text(it.text(), color = MaterialTheme.colorScheme.error) }
                            val fix = r.fix
                            if (fix != null) TextButton(onClick = { scope.launch { c.playbackSettings.updateBy(dev.nitrate.core.playback.SetBySource.PLAYBACK_TEST, fix::apply) } }) { Text(r.fixLabel?.text() ?: stringResource(Res.string.device_plays_change)) }
                        }
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(r.choiceLabel.text(), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                            Text(r.result.text(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
        }
    }
}
