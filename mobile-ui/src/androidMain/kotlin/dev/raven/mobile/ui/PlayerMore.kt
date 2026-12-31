package dev.raven.mobile.ui

import dev.raven.android.words.said
import dev.raven.android.words.text
import dev.raven.mobile.ui.res.subtitle_look_save_note
import dev.raven.mobile.ui.res.subtitle_look_save
import dev.raven.mobile.ui.res.subtitle_look_saved
import dev.raven.mobile.ui.res.subtitle_look_saving
import dev.raven.mobile.ui.res.subtitle_look_smart_mine
import dev.raven.mobile.ui.res.subtitle_look_mine
import dev.raven.mobile.ui.res.subtitle_look_file
import dev.raven.mobile.ui.res.subtitle_look_smart
import dev.raven.mobile.ui.res.subtitle_look_title
import dev.raven.core.playback.withSoundMode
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
import dev.raven.android.playback.PlaybackSession
import dev.raven.core.admin.ServerSession
import dev.raven.core.playback.RemoteSubtitle
import kotlinx.coroutines.launch
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.close
import dev.raven.mobile.ui.res.player_more_audio_sync
import dev.raven.mobile.ui.res.player_more_back
import dev.raven.mobile.ui.res.player_more_in_sync
import dev.raven.mobile.ui.res.player_more_minutes
import dev.raven.mobile.ui.res.player_more_normal
import dev.raven.mobile.ui.res.player_more_sleep_end_of_this
import dev.raven.mobile.ui.res.player_more_sleep_stops_at
import dev.raven.mobile.ui.res.player_more_sleep_timer
import dev.raven.mobile.ui.res.player_more_subtitle_timing
import dev.raven.mobile.ui.res.player_more_title_playback
import org.jetbrains.compose.resources.stringResource
import dev.raven.mobile.ui.res.player_more_end_of_this
import dev.raven.mobile.ui.res.player_more_find_subtitles
import dev.raven.mobile.ui.res.player_more_find_subtitles_more
import dev.raven.mobile.ui.res.player_more_off
import dev.raven.mobile.ui.res.player_more_pip
import dev.raven.mobile.ui.res.player_more_play_on
import dev.raven.mobile.ui.res.player_more_play_on_more
import dev.raven.mobile.ui.res.player_more_reset
import dev.raven.mobile.ui.res.player_more_second_subtitles
import dev.raven.mobile.ui.res.player_more_sound
import dev.raven.mobile.ui.res.player_more_speed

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
    /** Playback info, Write and Send a report, first ([PlayerTools]). */
    tools: (@Composable () -> Unit)? = null,
    /** False for a test play, which plays the file as it is. */
    choosesQuality: Boolean = true,
) {
    var page by remember { mutableStateOf(MorePage.MAIN) }
    val speed by session.speed.collectAsState()
    val sound by session.soundMode.collectAsState()
    val offset by session.subtitleOffsetMs.collectAsState()
    val audioDelay by session.audioDelayMs.collectAsState()
    val scope = rememberCoroutineScope()
    RavenDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (page) {
                    MorePage.MAIN -> stringResource(Res.string.player_more_title_playback)
                    MorePage.SUBTITLES -> stringResource(Res.string.player_more_find_subtitles)
                    MorePage.PLAY_ON -> stringResource(Res.string.player_more_play_on)
                },
            )
        },
        text = {
            when (page) {
                MorePage.MAIN -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    tools?.invoke()
                    // Dual subtitles: another language at the top while the usual one stays below.
                    val plan by session.plan.collectAsState()
                    val second by session.secondSubtitle.collectAsState()
                    val seconds = plan?.let { dev.raven.core.playback.SecondSubtitles.choices(it.source, it.subtitleIndex) }.orEmpty()
                    if (seconds.isNotEmpty()) Section(stringResource(Res.string.player_more_second_subtitles)) {
                        FilterChip(selected = second == null, onClick = { session.setSecondSubtitle(null) }, label = { Text(stringResource(Res.string.player_more_off)) })
                        seconds.forEach { c -> FilterChip(selected = second?.index == c.index, onClick = { session.setSecondSubtitle(c.index) }, label = { Text(trackTitle(c) + (trackDetail(c)?.let { " · $it" } ?: "")) }) }
                    }
                    // The subtitle look for this show (every episode), and Save as a track for admins.
                    val look by session.subtitleLook.collectAsState()
                    val subtitle = plan?.let { p -> p.source.streams.firstOrNull { it.kind == dev.raven.core.model.StreamKind.SUBTITLE && it.index == p.subtitleIndex } }
                    if (subtitle != null) {
                        Section(stringResource(Res.string.subtitle_look_title)) {
                            listOf(
                                dev.raven.core.playback.SubtitleLook.SMART to Res.string.subtitle_look_smart,
                                dev.raven.core.playback.SubtitleLook.FILE to Res.string.subtitle_look_file,
                                dev.raven.core.playback.SubtitleLook.MINE to Res.string.subtitle_look_mine,
                                dev.raven.core.playback.SubtitleLook.SMART_MINE to Res.string.subtitle_look_smart_mine,
                            ).forEach { (value, label) -> FilterChip(selected = look == value, onClick = { session.chooseSubtitleLook(value) }, label = { Text(stringResource(label)) }) }
                        }
                        val fromHousehold by session.lookFromHousehold.collectAsState()
                        SubtitleLookNote(fromHousehold)
                        if (look == dev.raven.core.playback.SubtitleLook.SMART) {
                            val accent by session.subtitleAccent.collectAsState()
                            SubtitleAccentChoice(accent, session::chooseSubtitleAccent)
                        }
                        val account by actions.container.account.collectAsState()
                        val companion by actions.container.companion.collectAsState()
                        val canSave = account?.isAdmin == true && companion?.features?.contains(dev.raven.core.diagnostics.TrackFixes.FEATURE) == true &&
                            dev.raven.core.playback.isPlainTextSubtitle(subtitle.codec) &&
                            (look == dev.raven.core.playback.SubtitleLook.SMART || look == dev.raven.core.playback.SubtitleLook.SMART_MINE)
                        if (canSave) {
                            var saved by remember { mutableStateOf<String?>(null) }
                            val savingText = stringResource(Res.string.subtitle_look_saving)
                            val savedText = stringResource(Res.string.subtitle_look_saved)
                            androidx.compose.material3.OutlinedButton(enabled = saved == null, onClick = {
                                saved = savingText
                                val title = session.item.value
                                val p = plan
                                actions.scope.launch {
                                    saved = if (title == null || p == null) null
                                    else runCatching { actions.container.saveStyledTrack(title, p.source, p.subtitleIndex, look) }.fold({ savedText }, { it.said() ?: "" })
                                }
                            }) { Text(stringResource(Res.string.subtitle_look_save)) }
                            Text(saved ?: stringResource(Res.string.subtitle_look_save_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    groupChat?.invoke()
                    val playing by session.item.collectAsState()
                    if (choosesQuality) plan?.let { PlayerQualityChoice(actions.container, it, playing?.runtimeMs, onChosen = session::qualityChosen) }
                    Section(stringResource(Res.string.player_more_speed)) {
                        SPEEDS.forEach { s -> FilterChip(selected = speed == s, onClick = { session.setSpeed(s) }, label = { Text(if (s == 1f) stringResource(Res.string.player_more_normal) else "${s}×") }) }
                    }
                    Section(sleepAt?.let { stringResource(Res.string.player_more_sleep_stops_at, java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(it))) } ?: if (sleepAtEnd) stringResource(Res.string.player_more_sleep_end_of_this) else stringResource(Res.string.player_more_sleep_timer)) {
                        FilterChip(selected = sleepAt == null && !sleepAtEnd, onClick = { onSleep(null, false) }, label = { Text(stringResource(Res.string.player_more_off)) })
                        SLEEP_MINUTES.forEach { m -> FilterChip(selected = false, onClick = { onSleep(System.currentTimeMillis() + m * 60_000L, false) }, label = { Text(stringResource(Res.string.player_more_minutes, m)) }) }
                        FilterChip(selected = sleepAtEnd, onClick = { onSleep(null, true) }, label = { Text(stringResource(Res.string.player_more_end_of_this)) })
                    }
                    Section(stringResource(Res.string.player_more_sound)) {
                        dev.raven.core.playback.SoundMode.entries.forEach { m -> FilterChip(selected = sound == m, onClick = { setSound(actions, session, m) }, label = { Text(m.label.text()) }) }
                    }
                    val playbackNow by actions.container.playbackSettings.settings.collectAsState(dev.raven.core.playback.PlaybackSettings())
                    val output by session.soundOutput.collectAsState()
                    if (output?.stereoOnly == false) SpeakersSettings(playbackNow, output) { f -> actions.scope.launch { actions.container.playbackSettings.update(f) } }
                    Section(stringResource(Res.string.player_more_subtitle_timing, if (offset != 0L) "${if (offset > 0) "+" else ""}${offset / 1000.0}s" else stringResource(Res.string.player_more_in_sync))) {
                        listOf(-1000L, -250L, 250L, 1000L).forEach { d -> androidx.compose.material3.AssistChip(onClick = { session.setSubtitleOffset(offset + d) }, label = { Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d) / 1000.0}s") }) }
                        if (offset != 0L) androidx.compose.material3.AssistChip(onClick = { session.setSubtitleOffset(0) }, label = { Text(stringResource(Res.string.player_more_reset)) })
                    }
                    // Remembered for this device (Bluetooth headphones, a receiver that adds lag).
                    Section(stringResource(Res.string.player_more_audio_sync, dev.raven.core.playback.AudioSync.label(audioDelay).text())) {
                        dev.raven.core.playback.AudioSync.STEPS.forEach { d ->
                            androidx.compose.material3.AssistChip(onClick = { setAudioDelay(actions, session, audioDelay + d) }, label = { Text((if (d > 0) "+" else "−") + "${kotlin.math.abs(d)} ms") })
                        }
                        if (audioDelay != 0) androidx.compose.material3.AssistChip(onClick = { setAudioDelay(actions, session, 0) }, label = { Text(stringResource(Res.string.player_more_reset)) })
                    }
                    HorizontalDivider()
                    PlayerMenuRow(stringResource(Res.string.player_more_find_subtitles_more), null) { page = MorePage.SUBTITLES }
                    PlayerMenuRow(stringResource(Res.string.player_more_play_on_more), null) { page = MorePage.PLAY_ON }
                    PlayerMenuRow(stringResource(Res.string.player_more_pip), null, onPictureInPicture)
                }
                MorePage.SUBTITLES -> SubtitleSearch(actions.server, session.item.collectAsState().value?.id, onDone = { language ->
                    session.reloadWithNewSubtitle(language)
                    onDismiss()
                })
                MorePage.PLAY_ON -> PlayOnDevices(actions, session.item.collectAsState().value, positionMs = { session.player.currentPosition }, plan = { session.plan.value }, onPlayed = onPlayedElsewhere)
            }
        },
        confirmButton = { TextButton(onClick = { if (page == MorePage.MAIN) onDismiss() else page = MorePage.MAIN }) { Text(if (page == MorePage.MAIN) stringResource(Res.string.close) else stringResource(Res.string.player_more_back)) } },
    )
}

private fun setAudioDelay(actions: AppActions, session: PlaybackSession, ms: Int) {
    session.setAudioDelay(ms)
    actions.scope.launch { actions.container.playbackSettings.update { it.copy(audioDelayMs = session.audioDelayMs.value) } }
}

private fun setSound(actions: AppActions, session: PlaybackSession, mode: dev.raven.core.playback.SoundMode) {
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

