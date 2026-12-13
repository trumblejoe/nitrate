package dev.nitrate.tv.ui.player

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.playback.PlaybackDiagnosis
import dev.nitrate.core.playback.PlaybackFix
import dev.nitrate.core.playback.PlaybackQuality
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import dev.nitrate.tv.R

/**
 * "Why is this converting?": what the server does with the item, why, in plain words, and the
 * fixes that can be applied from here. [canApply] leaves out fixes that only work in the player
 * (choosing a track) when shown from a details page; they're still listed as advice.
 */
@Composable
fun PlaybackFixDialog(
    diagnosis: PlaybackDiagnosis?,
    error: String?,
    onFix: (PlaybackFix) -> Unit,
    onDismiss: () -> Unit,
    canApply: (PlaybackFix) -> Boolean = { true },
    /** Saves the last playback's log of this title in the server's logs (only when one is kept on the device). */
    sendLog: (suspend () -> Result<String>)? = null,
) {
    val focus = remember { FocusRequester() }
    val logScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = LocalContext.current
    var logMessage by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // Focus starts on the first fix that can be applied here, else on Close.
    val firstFix = diagnosis?.findings?.flatMap { it.fixes }?.firstOrNull(canApply)
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 680) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(diagnosis?.quality?.label?.text() ?: stringResource(R.string.playback_fix_title), style = MaterialTheme.typography.headlineSmall)
            when {
                error != null -> Text(stringResource(R.string.server_unreachable, error), color = MaterialTheme.colorScheme.error)
                diagnosis == null -> Text(stringResource(R.string.contacting_server), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    Text(diagnosis.summary.text(), style = MaterialTheme.typography.bodyLarge)
                    if (diagnosis.findings.isEmpty() && diagnosis.quality != PlaybackQuality.ORIGINAL) {
                        Text(stringResource(R.string.playback_fix_nothing_here), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // On this device: decoder, HDR, sound, refresh rate, subtitles (the server's part is above).
                        diagnosis.prediction?.rows()?.filter { it.first.key != "predict_server" }?.takeIf { it.isNotEmpty() }?.let { rows ->
                            item {
                                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(stringResource(R.string.playback_fix_on_this_device), style = MaterialTheme.typography.titleMedium)
                                    rows.forEach { (label, text) ->
                                        androidx.compose.foundation.layout.Row {
                                            Text(label.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(130.dp))
                                            Text(text.text(), style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                            }
                        }
                        diagnosis.findings.forEach { f ->
                            item {
                                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(f.title.text(), style = MaterialTheme.typography.titleMedium)
                                    Text(f.text.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    f.adminTip?.let {
                                        Text(stringResource(R.string.playback_fix_admin_tip, it.text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            f.fixes.forEach { fix ->
                                item {
                                    val applies = canApply(fix)
                                    val first = fix === firstFix
                                    ListItem(
                                        selected = false,
                                        enabled = applies,
                                        onClick = { onFix(fix) },
                                        headlineContent = { Text(fix.label.text()) },
                                        supportingContent = (if (applies) fix.detail?.text() else stringResource(R.string.playback_fix_choose_in_player))?.let { { Text(it) } },
                                        modifier = if (first) Modifier.focusRequester(focus) else Modifier,
                                    )
                                }
                            }
                        }
                        if (sendLog != null) item {
                            ListItem(
                                selected = false,
                                onClick = {
                                    logMessage = context.getString(R.string.playback_fix_sending)
                                    logScope.launch {
                                        logMessage = sendLog().fold(
                                            { name -> context.getString(R.string.playback_fix_log_saved, name) },
                                            { e -> context.getString(R.string.playback_fix_log_failed, (e.said() ?: e::class.simpleName).toString()) },
                                        )
                                    }
                                },
                                headlineContent = { Text(stringResource(R.string.playback_fix_send_log)) },
                                supportingContent = { Text(logMessage ?: stringResource(R.string.playback_fix_to_server_logs)) },
                            )
                        }
                        item {
                            ListItem(
                                selected = false,
                                onClick = onDismiss,
                                headlineContent = { Text(stringResource(R.string.close)) },
                                modifier = if (firstFix == null) Modifier.focusRequester(focus) else Modifier,
                            )
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(diagnosis, error) {
        if (diagnosis != null || error != null) {
            kotlinx.coroutines.delay(50)
            runCatching { focus.requestFocus() }
        }
    }
}
