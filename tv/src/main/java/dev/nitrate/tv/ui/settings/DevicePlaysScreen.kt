package dev.nitrate.tv.ui.settings

import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.DevicePlays
import kotlinx.coroutines.launch
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * Settings → Tools → What this device plays ([DevicePlays]): every format with what Android reports,
 * what the TV's HDMI report lists, what the checks found, the choice in Formats and what happens.
 * A ⚠ marks a format whose sources disagree; OK on it makes the change that settles it, where
 * there is one, else opens Formats.
 */
@Composable
fun DevicePlaysScreen(
    container: AppContainer,
    onFormats: () -> Unit,
    /** Settings → Subtitles, for a subtitle row ("Server burns it in" lives there). */
    onSubtitles: () -> Unit = onFormats,
    /** What this device reports (tests give their own). */
    caps: dev.nitrate.core.playback.DeviceCapabilities = container.capabilities,
) {
    val scope = rememberCoroutineScope()
    val settings by container.playbackSettings.settings.collectAsState(null)
    val s = settings ?: return
    val rows = remember(s, caps) { DevicePlays.rows(caps, s) }
    val disagree = DevicePlays.disagreements(rows)
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { repeat(5) { runCatching { first.requestFocus() }; kotlinx.coroutines.delay(60) } }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 58.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                Text(stringResource(R.string.device_plays_title), style = MaterialTheme.typography.headlineMedium)
                Text(
                    if (disagree == 0) stringResource(R.string.device_plays_all_agree) else pluralStringResource(R.plurals.device_plays_disagree, disagree, disagree),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (disagree == 0) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                )
            }
        }
        DevicePlays.Group.entries.forEach { group ->
            val inGroup = rows.filter { it.group == group }
            if (inGroup.isEmpty()) return@forEach
            item(key = "h-${group.name}") {
                Text(group.title.text(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
            }
            items(inGroup, key = { it.id }) { r ->
                val isFirst = r == rows.first()
                ListItem(
                    selected = false,
                    onClick = {
                        val fix = r.fix
                        if (fix != null) scope.launch { container.playbackSettings.updateBy(dev.nitrate.core.playback.SetBySource.PLAYBACK_TEST, fix::apply) }
                        else if (r.group == DevicePlays.Group.SUBTITLES) onSubtitles() else onFormats()
                    },
                    headlineContent = { Text(if (r.disagreement != null) stringResource(R.string.device_plays_row_warning, r.name.text()) else r.name.text()) },
                    supportingContent = {
                        Column {
                            Text(
                                listOfNotNull(stringResource(R.string.device_plays_android, r.android.text()), r.hdmi?.let { stringResource(R.string.device_plays_hdmi_report, it.text()) }, r.checks?.text()).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            r.disagreement?.let { Text(it.text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                            r.fixLabel?.let { Text(stringResource(R.string.device_plays_fix, it.text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                        }
                    },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(r.choiceLabel.text(), color = MaterialTheme.colorScheme.primary)
                            Text(r.result.text(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    modifier = Modifier.widthIn(max = 1200.dp).then(if (isFirst) Modifier.focusRequester(first) else Modifier),
                )
            }
        }
    }
}
