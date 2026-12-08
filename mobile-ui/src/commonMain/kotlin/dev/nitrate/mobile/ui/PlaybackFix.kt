package dev.nitrate.mobile.ui

import dev.nitrate.android.words.saidText
import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaKind
import dev.nitrate.core.playback.PlaybackDiagnosis
import dev.nitrate.core.playback.PlaybackFix
import dev.nitrate.core.playback.PlaybackQuality
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.playback_fix_choose_in_player
import dev.nitrate.mobile.ui.res.playback_fix_contacting
import dev.nitrate.mobile.ui.res.playback_fix_for_admin
import dev.nitrate.mobile.ui.res.playback_fix_media_info
import dev.nitrate.mobile.ui.res.playback_fix_nothing_here
import dev.nitrate.mobile.ui.res.playback_fix_on_device
import dev.nitrate.mobile.ui.res.playback_fix_send_failed
import dev.nitrate.mobile.ui.res.playback_fix_send_log
import dev.nitrate.mobile.ui.res.playback_fix_sending
import dev.nitrate.mobile.ui.res.playback_fix_sent
import dev.nitrate.mobile.ui.res.playback_fix_title
import dev.nitrate.mobile.ui.res.server_unreachable
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

/**
 * "Why is this converting?": what the server does with the item, why, in plain words, and fixes.
 * [canApply] leaves out fixes that only work in the player (choosing a track) on a details page.
 */
@Composable
fun PlaybackFixDialog(
    diagnosis: PlaybackDiagnosis?,
    error: String?,
    onFix: (PlaybackFix) -> Unit,
    onDismiss: () -> Unit,
    canApply: (PlaybackFix) -> Boolean = { true },
    /** Opens the extended media information, when there's a file to describe. */
    onMediaInfo: (() -> Unit)? = null,
    /** Saves the last playback's log of this title in the server's logs (only when one is kept on the device). */
    sendLog: (suspend () -> Result<String>)? = null,
) {
    val logScope = rememberCoroutineScope()
    var logMessage by remember { mutableStateOf<String?>(null) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(diagnosis?.quality?.label?.text() ?: stringResource(Res.string.playback_fix_title)) },
        text = {
            when {
                error != null -> Text(stringResource(Res.string.server_unreachable, error.toString()), color = MaterialTheme.colorScheme.error)
                diagnosis == null -> Text(stringResource(Res.string.playback_fix_contacting), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> FadingLazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item { Text(diagnosis.summary.text(), style = MaterialTheme.typography.bodyLarge) }
                    // On this device: decoder, HDR, sound, subtitles (the server's part is the summary above).
                    diagnosis.prediction?.rows()?.filter { it.first.key != "predict_server" }?.takeIf { it.isNotEmpty() }?.let { rows ->
                        item {
                            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(Res.string.playback_fix_on_device), style = MaterialTheme.typography.titleSmall, color = accentColor())
                                rows.forEach { (label, text) ->
                                    Text("${label.text()}: ${text.text()}", style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    if (diagnosis.findings.isEmpty() && diagnosis.quality != PlaybackQuality.ORIGINAL) {
                        item { Text(stringResource(Res.string.playback_fix_nothing_here), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    diagnosis.findings.forEach { f ->
                        item {
                            Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(f.title.text(), style = MaterialTheme.typography.titleSmall, color = accentColor())
                                Text(f.text.text(), style = MaterialTheme.typography.bodyMedium)
                                f.adminTip?.let {
                                    Text(stringResource(Res.string.playback_fix_for_admin, it.text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        f.fixes.forEach { fix ->
                            item {
                                val applies = canApply(fix)
                                Column(Modifier.padding(top = 4.dp)) {
                                    OutlinedButton(onClick = { onFix(fix) }, enabled = applies) { Text(fix.label.text()) }
                                    (if (applies) fix.detail?.text() else stringResource(Res.string.playback_fix_choose_in_player))?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp))
                                    }
                                }
                            }
                        }
                    }
                    if (sendLog != null) item {
                        Column(Modifier.padding(top = 12.dp)) {
                            val sending = stringResource(Res.string.playback_fix_sending)
                            OutlinedButton(onClick = {
                                logMessage = sending
                                logScope.launch {
                                    logMessage = sendLog().fold(
                                        { name -> getString(Res.string.playback_fix_sent, name) },
                                        { e -> getString(Res.string.playback_fix_send_failed, (e.said() ?: e::class.simpleName).toString()) },
                                    )
                                }
                            }) { Text(stringResource(Res.string.playback_fix_send_log)) }
                            logMessage?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
        dismissButton = { if (onMediaInfo != null && diagnosis != null) TextButton(onClick = onMediaInfo) { Text(stringResource(Res.string.playback_fix_media_info)) } },
    )
}

/** The fixer for an item on its details page: asks the server, and again after each fix. */
@Composable
fun CheckPlaybackDialog(actions: AppActions, item: MediaItem, onDismiss: () -> Unit) {
    var round by remember { mutableIntStateOf(0) }
    val result by produceState<Result<PlaybackDiagnosis>?>(null, item.id, round) {
        value = null
        value = runCatching { actions.container.checkPlayback(item.id, item.mediaKind == MediaKind.AUDIO, item) }
    }
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf(false) }
    val plan = result?.getOrNull()?.plan
    if (info && plan != null) {
        MediaInfoDialog(dev.nitrate.core.playback.MediaInfo.render(item, plan.source)) { info = false }
        return
    }
    PlaybackFixDialog(
        diagnosis = result?.getOrNull(),
        error = result?.exceptionOrNull()?.let { it.saidText() ?: it::class.simpleName },
        onFix = { fix -> scope.launch { actions.container.applyPlaybackFix(item.id, fix); round++ } },
        onDismiss = onDismiss,
        canApply = { it is PlaybackFix.Change || it is PlaybackFix.UseVersion },
        onMediaInfo = { info = true }.takeIf { plan != null },
        sendLog = actions.container.takeIf { it.lastPlaybackLog(item.id) != null }?.let { c -> { c.sendLastPlaybackLog(item.id) } },
    )
}
