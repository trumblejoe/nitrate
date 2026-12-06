package dev.nitrate.mobile.ui

import dev.nitrate.core.playback.withSoundMode
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.DesktopPlayback

/**
 * The desktop player's More: speed, sleep timer, a second subtitle at the top, sound and subtitle
 * timing for this playback, and this PC's player choices (bitstreaming to a receiver, how the
 * picture is shown, hardware decoding; they apply from the next video), plus Media info.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DesktopPlayerMore(
    session: DesktopPlayerSession,
    settings: DesktopPlayerSettings,
    plan: dev.nitrate.core.model.PlaybackPlan,
    sleepAt: Long?,
    sleepAtEnd: Boolean,
    onSleep: (at: Long?, atEnd: Boolean) -> Unit,
    groupChat: (@Composable () -> Unit)? = null,
    actions: AppActions? = null,
    onPlayedElsewhere: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    // Find subtitles and Play on another device open in More's place, with Back (as on the phone).
    var page by remember { mutableStateOf(MorePage.MAIN) }
    val itemNow = session.item.collectAsState().value
    // A page in More's place: the same dialog, so a click that opens it can't land outside a new one.
    @Composable
    fun pageContent() {
        when (page) {
            MorePage.SUBTITLES -> SubtitleSearch(session.container.server, itemNow?.id, onDone = { language ->
                session.reloadWithNewSubtitle(language)
                onDismiss()
            })
            MorePage.PLAY_ON -> if (actions != null) PlayOnDevices(actions, itemNow, positionMs = { session.currentMs() }, plan = { session.plan.value }, onPlayed = onPlayedElsewhere)
            MorePage.MAIN -> {}
        }
    }
    val speed by session.speed.collectAsState()
    val second by session.secondSubtitle.collectAsState()
    val audioDelay by session.audioDelayMs.collectAsState()
    val subDelay by session.subtitleDelayMs.collectAsState()
    val item by session.item.collectAsState()
    val values by settings.values.collectAsState()
    var info by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    // A report from the player: what's playing and how goes in first, then the logs and this PC.
    if (reporting) {
        SendReportDialog(
            session.container, onDismiss = { reporting = false },
            extra = listOf(dev.nitrate.core.diagnostics.ReportPart("Playing now", listOfNotNull(item?.displayTitle, dev.nitrate.core.diagnostics.PlayedFile.describe(plan), "At ${session.currentMs() / 1000} s").joinToString("\n"), keepEnd = false)),
        )
        return
    }
    if (info) {
        val text = remember(plan, item) { dev.nitrate.core.playback.MediaInfo.render(item, plan.source, plan, local = plan.url.let { !it.startsWith("http") }) }
        MediaInfoDialog(text) { info = false }
        return
    }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(when (page) { MorePage.MAIN -> "More"; MorePage.SUBTITLES -> "Find subtitles"; MorePage.PLAY_ON -> "Play on another device" }) },
        text = {
            if (page != MorePage.MAIN) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) { pageContent() }
                return@NitrateDialog
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                groupChat?.invoke()
                // Normal, clearer dialogue or night, as on the phone: remembered for this PC, heard at once.
                val playback by session.container.playbackSettings.settings.collectAsState(null)
                val sound = playback?.let(dev.nitrate.core.playback.SoundMode::of) ?: dev.nitrate.core.playback.SoundMode.NORMAL
                val soundScope = androidx.compose.runtime.rememberCoroutineScope()
                Text("Sound", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dev.nitrate.core.playback.SoundMode.entries.forEach { m ->
                        FilterChip(selected = sound == m, onClick = {
                            soundScope.launch { session.container.playbackSettings.update { it.withSoundMode(m) } }
                        }, label = { Text(m.label) })
                    }
                }
                if (sound != dev.nitrate.core.playback.SoundMode.NORMAL && values.bitstream.isNotEmpty()) {
                    Text("Nothing goes to the receiver untouched while this is on (from the next video).", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Speed", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                        FilterChip(selected = speed == s, onClick = { session.setSpeed(s) }, label = { Text(if (s == 1f) "Normal" else "${s}×") })
                    }
                }
                Text(
                    "Sleep timer" + (sleepAt?.let { " · stops at ${dev.nitrate.mobile.platform.formatTime(it)}" } ?: if (sleepAtEnd) " · end of this" else ""),
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = sleepAt == null && !sleepAtEnd, onClick = { onSleep(null, false) }, label = { Text("Off") })
                    listOf(15, 30, 45, 60, 90).forEach { m ->
                        FilterChip(selected = false, onClick = { onSleep(dev.nitrate.android.nowMs() + m * 60_000L, false) }, label = { Text("$m min") })
                    }
                    FilterChip(selected = sleepAtEnd, onClick = { onSleep(null, true) }, label = { Text("End of this") })
                }
                val choices = dev.nitrate.core.playback.SecondSubtitles.choices(plan.source, plan.subtitleIndex)
                if (choices.isNotEmpty()) {
                    Text("Second subtitles", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = second == null, onClick = { session.setSecondSubtitle(null) }, label = { Text("Off") })
                        choices.forEach { c ->
                            FilterChip(selected = second?.index == c.index, onClick = { session.setSecondSubtitle(c.index) }, label = { Text(c.title + (c.detail?.let { " · $it" } ?: "")) })
                        }
                    }
                }
                Timing("Audio sync", audioDelay, "+ plays the audio later", session::setAudioDelay)
                Timing("Subtitle timing", subDelay, "+ shows subtitles later", session::setSubtitleDelay)

                Text("This PC", style = MaterialTheme.typography.titleSmall)
                Text("From the next video", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("Send to a receiver untouched (bitstream)", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Only with an AV receiver that decodes these",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopPlayback.BITSTREAM_CODECS.forEach { codec ->
                        val on = codec in values.bitstream
                        FilterChip(selected = on, onClick = { settings.update { v -> v.copy(bitstream = if (on) v.bitstream - codec else v.bitstream + codec) } }, label = { Text(BITSTREAM_NAMES.getValue(codec)) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = values.hardwareDecoding, onClick = { settings.update { it.copy(hardwareDecoding = !it.hardwareDecoding) } }, label = { Text("Hardware decoding") })
                    // Windows' media overlay (and the keyboard's media keys); from the next video.
                    if (DesktopMediaControls.system != null) {
                        FilterChip(selected = values.mediaOverlay, onClick = { settings.update { it.copy(mediaOverlay = !it.mediaOverlay) } }, label = { Text("Media overlay") })
                    }
                }
                PlayerMenuRow("Find subtitles…", "Search the server's subtitle providers") { page = MorePage.SUBTITLES }
                if (actions != null) PlayerMenuRow("Play on another device…", "Carry on watching on a TV or phone") { page = MorePage.PLAY_ON }
                androidx.compose.foundation.layout.Row {
                    TextButton(onClick = { info = true }) { Text("Media info") }
                    TextButton(onClick = { reporting = true }) { Text("Send report") }
                }
            }
        },
        confirmButton = {
            if (page == MorePage.MAIN) TextButton(onClick = onDismiss) { Text("Close") }
            else TextButton(onClick = { page = MorePage.MAIN }) { Text("Back") }
        },
    )
}

/** A timing in 25/100 ms steps, with where it is now and back to zero. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Timing(title: String, ms: Int, hint: String, onChange: (Int) -> Unit) {
    Text("$title · " + if (ms == 0) "In sync" else "${if (ms > 0) "+" else "−"}${kotlin.math.abs(ms)} ms", style = MaterialTheme.typography.titleSmall)
    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(-100, -25, 25, 100).forEach { step ->
            androidx.compose.material3.AssistChip(onClick = { onChange(ms + step) }, label = { Text("${if (step > 0) "+" else "−"}${kotlin.math.abs(step)} ms") })
        }
        if (ms != 0) androidx.compose.material3.AssistChip(onClick = { onChange(0) }, label = { Text("Reset") })
    }
}

private val BITSTREAM_NAMES = mapOf("ac3" to "Dolby Digital", "eac3" to "Dolby Digital Plus", "dts" to "DTS / DTS-HD", "truehd" to "Dolby TrueHD")

private enum class MorePage { MAIN, SUBTITLES, PLAY_ON }
