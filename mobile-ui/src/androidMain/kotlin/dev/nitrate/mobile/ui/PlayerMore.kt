package dev.nitrate.mobile.ui

import dev.nitrate.core.playback.withSoundMode
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.core.admin.ServerSession
import dev.nitrate.core.playback.RemoteSubtitle
import kotlinx.coroutines.launch

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
private val SLEEP_MINUTES = listOf(15, 30, 45, 60, 90)

private enum class MorePage { MAIN, SUBTITLES, PLAY_ON }

/** Speed, sleep timer, sound (normal, clearer dialogue, night), subtitle timing and search, play elsewhere, picture-in-picture. */
@Composable
fun PlayerMoreSheet(
    actions: AppActions,
    session: PlaybackSession,
    sleepAt: Long?,
    sleepAtEnd: Boolean,
    onSleep: (at: Long?, atEnd: Boolean) -> Unit,
    onPictureInPicture: () -> Unit,
    onPlayedElsewhere: () -> Unit,
    onDismiss: () -> Unit,
    /** The Group chat switch, when there's a group to chat with in this playback. */
    groupChat: (@Composable () -> Unit)? = null,
) {
    var page by remember { mutableStateOf(MorePage.MAIN) }
    val speed by session.speed.collectAsState()
    val sound by session.soundMode.collectAsState()
    val offset by session.subtitleOffsetMs.collectAsState()
    val audioDelay by session.audioDelayMs.collectAsState()
    val scope = rememberCoroutineScope()
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (page) {
                    MorePage.MAIN -> "Playback"
                    MorePage.SUBTITLES -> "Find subtitles"
                    MorePage.PLAY_ON -> "Play on another device"
                },
            )
        },
        text = {
            when (page) {
                MorePage.MAIN -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    // Dual subtitles: another language at the top while the usual one stays below.
                    val plan by session.plan.collectAsState()
                    val second by session.secondSubtitle.collectAsState()
                    val seconds = plan?.let { dev.nitrate.core.playback.SecondSubtitles.choices(it.source, it.subtitleIndex) }.orEmpty()
                    if (seconds.isNotEmpty()) Section("Second subtitles (at the top)") {
                        FilterChip(selected = second == null, onClick = { session.setSecondSubtitle(null) }, label = { Text("Off") })
                        seconds.forEach { c -> FilterChip(selected = second?.index == c.index, onClick = { session.setSecondSubtitle(c.index) }, label = { Text(c.title + (c.detail?.let { " · $it" } ?: "")) }) }
                    }
                    groupChat?.invoke()
                    Section("Speed") {
                        SPEEDS.forEach { s -> FilterChip(selected = speed == s, onClick = { session.setSpeed(s) }, label = { Text(if (s == 1f) "Normal" else "${s}×") }) }
                    }
                    Section("Sleep timer" + (sleepAt?.let { " · stops at ${java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it))}" } ?: if (sleepAtEnd) " · end of this" else "")) {
                        FilterChip(selected = sleepAt == null && !sleepAtEnd, onClick = { onSleep(null, false) }, label = { Text("Off") })
                        SLEEP_MINUTES.forEach { m -> FilterChip(selected = false, onClick = { onSleep(System.currentTimeMillis() + m * 60_000L, false) }, label = { Text("$m min") }) }
                        FilterChip(selected = sleepAtEnd, onClick = { onSleep(null, true) }, label = { Text("End of this") })
                    }
                    Section("Sound") {
                        dev.nitrate.core.playback.SoundMode.entries.forEach { m -> FilterChip(selected = sound == m, onClick = { setSound(actions, session, m) }, label = { Text(m.label) }) }
                    }
                    val playbackNow by actions.container.playbackSettings.settings.collectAsState(dev.nitrate.core.playback.PlaybackSettings())
                    val output by session.soundOutput.collectAsState()
                    if (output?.stereoOnly == false) SpeakersSettings(playbackNow, output) { f -> actions.scope.launch { actions.container.playbackSettings.update(f) } }
                    Section("Subtitle timing · " + if (offset != 0L) "${if (offset > 0) "+" else ""}${offset / 1000.0}s" else "In sync") {
                        listOf(-1000L, -250L, 250L, 1000L).forEach { d -> androidx.compose.material3.AssistChip(onClick = { session.setSubtitleOffset(offset + d) }, label = { Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d) / 1000.0}s") }) }
                        if (offset != 0L) androidx.compose.material3.AssistChip(onClick = { session.setSubtitleOffset(0) }, label = { Text("Reset") })
                    }
                    // Remembered for this device (Bluetooth headphones, a receiver that adds lag).
                    Section("Audio sync · " + dev.nitrate.core.playback.AudioSync.label(audioDelay)) {
                        dev.nitrate.core.playback.AudioSync.STEPS.forEach { d ->
                            androidx.compose.material3.AssistChip(onClick = { setAudioDelay(actions, session, audioDelay + d) }, label = { Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d)} ms") })
                        }
                        if (audioDelay != 0) androidx.compose.material3.AssistChip(onClick = { setAudioDelay(actions, session, 0) }, label = { Text("Reset") })
                    }
                    HorizontalDivider()
                    PlayerMenuRow("Find subtitles…", null) { page = MorePage.SUBTITLES }
                    PlayerMenuRow("Play on another device…", null) { page = MorePage.PLAY_ON }
                    PlayerMenuRow("Picture-in-picture", null, onPictureInPicture)
                }
                MorePage.SUBTITLES -> SubtitleSearch(actions.server, session.item.collectAsState().value?.id, onDone = { language ->
                    session.reloadWithNewSubtitle(language)
                    onDismiss()
                })
                MorePage.PLAY_ON -> PlayOnDevices(actions, session.item.collectAsState().value, positionMs = { session.player.currentPosition }, plan = { session.plan.value }, onPlayed = onPlayedElsewhere)
            }
        },
        confirmButton = { TextButton(onClick = { if (page == MorePage.MAIN) onDismiss() else page = MorePage.MAIN }) { Text(if (page == MorePage.MAIN) "Close" else "Back") } },
    )
}

private fun setAudioDelay(actions: AppActions, session: PlaybackSession, ms: Int) {
    session.setAudioDelay(ms)
    actions.scope.launch { actions.container.playbackSettings.update { it.copy(audioDelayMs = session.audioDelayMs.value) } }
}

private fun setSound(actions: AppActions, session: PlaybackSession, mode: dev.nitrate.core.playback.SoundMode) {
    session.setSoundMode(mode)
    // Remembered for next time on this device.
    actions.scope.launch { actions.container.playbackSettings.update { it.withSoundMode(mode) } }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
    }
}

