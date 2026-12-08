package dev.nitrate.mobile.ui

import dev.nitrate.android.words.said
import dev.nitrate.android.words.text
import androidx.compose.material3.OutlinedButton
import dev.nitrate.mobile.ui.res.subtitle_look_save_note
import dev.nitrate.mobile.ui.res.subtitle_look_save
import dev.nitrate.mobile.ui.res.subtitle_look_saved
import dev.nitrate.mobile.ui.res.subtitle_look_saving
import dev.nitrate.mobile.ui.res.subtitle_look_smart_mine
import dev.nitrate.mobile.ui.res.subtitle_look_mine
import dev.nitrate.mobile.ui.res.subtitle_look_file
import dev.nitrate.mobile.ui.res.subtitle_look_smart
import dev.nitrate.mobile.ui.res.subtitle_look_title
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
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.desktop_player_more_audio_sync
import dev.nitrate.mobile.ui.res.desktop_player_more_audio_sync_hint
import dev.nitrate.mobile.ui.res.desktop_player_more_find_subtitles
import dev.nitrate.mobile.ui.res.desktop_player_more_find_subtitles_detail
import dev.nitrate.mobile.ui.res.desktop_player_more_find_subtitles_more
import dev.nitrate.mobile.ui.res.desktop_player_more_in_sync
import dev.nitrate.mobile.ui.res.desktop_player_more_minutes
import dev.nitrate.mobile.ui.res.desktop_player_more_normal
import dev.nitrate.mobile.ui.res.desktop_player_more_play_on
import dev.nitrate.mobile.ui.res.desktop_player_more_play_on_detail
import dev.nitrate.mobile.ui.res.desktop_player_more_play_on_more
import dev.nitrate.mobile.ui.res.desktop_player_more_sleep_end_of_this
import dev.nitrate.mobile.ui.res.desktop_player_more_sleep_stops_at
import dev.nitrate.mobile.ui.res.desktop_player_more_sleep_timer
import dev.nitrate.mobile.ui.res.desktop_player_more_subtitle_timing
import dev.nitrate.mobile.ui.res.desktop_player_more_subtitle_timing_hint
import dev.nitrate.mobile.ui.res.desktop_player_more_title_more
import org.jetbrains.compose.resources.stringResource
import dev.nitrate.mobile.ui.res.desktop_player_more_back
import dev.nitrate.mobile.ui.res.desktop_player_more_bitstream
import dev.nitrate.mobile.ui.res.desktop_player_more_bitstream_note
import dev.nitrate.mobile.ui.res.desktop_player_more_end_of_this
import dev.nitrate.mobile.ui.res.desktop_player_more_from_next_video
import dev.nitrate.mobile.ui.res.desktop_player_more_hardware_decoding
import dev.nitrate.mobile.ui.res.desktop_player_more_media_info
import dev.nitrate.mobile.ui.res.desktop_player_more_media_overlay
import dev.nitrate.mobile.ui.res.desktop_player_more_no_bitstream_note
import dev.nitrate.mobile.ui.res.desktop_player_more_off
import dev.nitrate.mobile.ui.res.desktop_player_more_reset
import dev.nitrate.mobile.ui.res.desktop_player_more_second_subtitles
import dev.nitrate.mobile.ui.res.desktop_player_more_send_report
import dev.nitrate.mobile.ui.res.desktop_player_more_sound
import dev.nitrate.mobile.ui.res.desktop_player_more_speed
import dev.nitrate.mobile.ui.res.desktop_player_more_this_pc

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
        title = { Text(when (page) { MorePage.MAIN -> stringResource(Res.string.desktop_player_more_title_more); MorePage.SUBTITLES -> stringResource(Res.string.desktop_player_more_find_subtitles); MorePage.PLAY_ON -> stringResource(Res.string.desktop_player_more_play_on) }) },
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
                Text(stringResource(Res.string.desktop_player_more_sound), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    dev.nitrate.core.playback.SoundMode.entries.forEach { m ->
                        FilterChip(selected = sound == m, onClick = {
                            soundScope.launch { session.container.playbackSettings.update { it.withSoundMode(m) } }
                        }, label = { Text(m.label.text()) })
                    }
                }
                if (sound != dev.nitrate.core.playback.SoundMode.NORMAL && values.bitstream.isNotEmpty()) {
                    Text(stringResource(Res.string.desktop_player_more_no_bitstream_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(stringResource(Res.string.desktop_player_more_speed), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { s ->
                        FilterChip(selected = speed == s, onClick = { session.setSpeed(s) }, label = { Text(if (s == 1f) stringResource(Res.string.desktop_player_more_normal) else "${s}×") })
                    }
                }
                Text(
                    sleepAt?.let { stringResource(Res.string.desktop_player_more_sleep_stops_at, dev.nitrate.mobile.platform.formatTime(it)) } ?: if (sleepAtEnd) stringResource(Res.string.desktop_player_more_sleep_end_of_this) else stringResource(Res.string.desktop_player_more_sleep_timer),
                    style = MaterialTheme.typography.titleSmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = sleepAt == null && !sleepAtEnd, onClick = { onSleep(null, false) }, label = { Text(stringResource(Res.string.desktop_player_more_off)) })
                    listOf(15, 30, 45, 60, 90).forEach { m ->
                        FilterChip(selected = false, onClick = { onSleep(dev.nitrate.android.nowMs() + m * 60_000L, false) }, label = { Text(stringResource(Res.string.desktop_player_more_minutes, m)) })
                    }
                    FilterChip(selected = sleepAtEnd, onClick = { onSleep(null, true) }, label = { Text(stringResource(Res.string.desktop_player_more_end_of_this)) })
                }
                // The subtitle look for this show (every episode), and Save as a track for admins.
                val look by session.subtitleLook.collectAsState()
                val subtitle = plan.source.streams.firstOrNull { it.kind == dev.nitrate.core.model.StreamKind.SUBTITLE && it.index == plan.subtitleIndex }
                if (subtitle != null) {
                    Text(stringResource(Res.string.subtitle_look_title), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            dev.nitrate.core.playback.SubtitleLook.SMART to Res.string.subtitle_look_smart,
                            dev.nitrate.core.playback.SubtitleLook.FILE to Res.string.subtitle_look_file,
                            dev.nitrate.core.playback.SubtitleLook.MINE to Res.string.subtitle_look_mine,
                            dev.nitrate.core.playback.SubtitleLook.SMART_MINE to Res.string.subtitle_look_smart_mine,
                        ).forEach { (value, label) -> FilterChip(selected = look == value, onClick = { session.chooseSubtitleLook(value) }, label = { Text(stringResource(label)) }) }
                    }
                    val fromHousehold by session.lookFromHousehold.collectAsState()
                    SubtitleLookNote(fromHousehold)
                    if (look == dev.nitrate.core.playback.SubtitleLook.SMART) {
                        val accent by session.subtitleAccent.collectAsState()
                        SubtitleAccentChoice(accent, session::chooseSubtitleAccent)
                    }
                    val account by session.container.account.collectAsState()
                    val companion by session.container.companion.collectAsState()
                    val canSave = account?.isAdmin == true && companion?.features?.contains(dev.nitrate.core.diagnostics.TrackFixes.FEATURE) == true &&
                        dev.nitrate.core.playback.isPlainTextSubtitle(subtitle.codec) &&
                        (look == dev.nitrate.core.playback.SubtitleLook.SMART || look == dev.nitrate.core.playback.SubtitleLook.SMART_MINE)
                    if (canSave) {
                        val scope = androidx.compose.runtime.rememberCoroutineScope()
                        var saved by remember { mutableStateOf<String?>(null) }
                        val savingText = stringResource(Res.string.subtitle_look_saving)
                        val savedText = stringResource(Res.string.subtitle_look_saved)
                        OutlinedButton(enabled = saved == null, onClick = {
                            saved = savingText
                            val title = session.item.value
                            scope.launch {
                                saved = if (title == null) null
                                else runCatching { session.container.saveStyledTrack(title, plan.source, plan.subtitleIndex, look) }.fold({ savedText }, { it.said() ?: "" })
                            }
                        }) { Text(stringResource(Res.string.subtitle_look_save)) }
                        Text(saved ?: stringResource(Res.string.subtitle_look_save_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                val choices = dev.nitrate.core.playback.SecondSubtitles.choices(plan.source, plan.subtitleIndex)
                if (choices.isNotEmpty()) {
                    Text(stringResource(Res.string.desktop_player_more_second_subtitles), style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = second == null, onClick = { session.setSecondSubtitle(null) }, label = { Text(stringResource(Res.string.desktop_player_more_off)) })
                        choices.forEach { c ->
                            FilterChip(selected = second?.index == c.index, onClick = { session.setSecondSubtitle(c.index) }, label = { Text(trackTitle(c) + (trackDetail(c)?.let { " · $it" } ?: "")) })
                        }
                    }
                }
                Timing(stringResource(Res.string.desktop_player_more_audio_sync), audioDelay, stringResource(Res.string.desktop_player_more_audio_sync_hint), session::setAudioDelay)
                Timing(stringResource(Res.string.desktop_player_more_subtitle_timing), subDelay, stringResource(Res.string.desktop_player_more_subtitle_timing_hint), session::setSubtitleDelay)

                Text(stringResource(Res.string.desktop_player_more_this_pc), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.desktop_player_more_from_next_video), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Res.string.desktop_player_more_bitstream), style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(Res.string.desktop_player_more_bitstream_note),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopPlayback.BITSTREAM_CODECS.forEach { codec ->
                        val on = codec in values.bitstream
                        FilterChip(selected = on, onClick = { settings.update { v -> v.copy(bitstream = if (on) v.bitstream - codec else v.bitstream + codec) } }, label = { Text(BITSTREAM_NAMES.getValue(codec)) })
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = values.hardwareDecoding, onClick = { settings.update { it.copy(hardwareDecoding = !it.hardwareDecoding) } }, label = { Text(stringResource(Res.string.desktop_player_more_hardware_decoding)) })
                    // Windows' media overlay (and the keyboard's media keys); from the next video.
                    if (DesktopMediaControls.system != null) {
                        FilterChip(selected = values.mediaOverlay, onClick = { settings.update { it.copy(mediaOverlay = !it.mediaOverlay) } }, label = { Text(stringResource(Res.string.desktop_player_more_media_overlay)) })
                    }
                }
                PlayerMenuRow(stringResource(Res.string.desktop_player_more_find_subtitles_more), stringResource(Res.string.desktop_player_more_find_subtitles_detail)) { page = MorePage.SUBTITLES }
                if (actions != null) PlayerMenuRow(stringResource(Res.string.desktop_player_more_play_on_more), stringResource(Res.string.desktop_player_more_play_on_detail)) { page = MorePage.PLAY_ON }
                androidx.compose.foundation.layout.Row {
                    TextButton(onClick = { info = true }) { Text(stringResource(Res.string.desktop_player_more_media_info)) }
                    TextButton(onClick = { reporting = true }) { Text(stringResource(Res.string.desktop_player_more_send_report)) }
                }
            }
        },
        confirmButton = {
            if (page == MorePage.MAIN) TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) }
            else TextButton(onClick = { page = MorePage.MAIN }) { Text(stringResource(Res.string.desktop_player_more_back)) }
        },
    )
}

/** A timing in 25/100 ms steps, with where it is now and back to zero. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Timing(title: String, ms: Int, hint: String, onChange: (Int) -> Unit) {
    Text("$title · " + if (ms == 0) stringResource(Res.string.desktop_player_more_in_sync) else "${if (ms > 0) "+" else "−"}${kotlin.math.abs(ms)} ms", style = MaterialTheme.typography.titleSmall)
    Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(-100, -25, 25, 100).forEach { step ->
            androidx.compose.material3.AssistChip(onClick = { onChange(ms + step) }, label = { Text("${if (step > 0) "+" else "−"}${kotlin.math.abs(step)} ms") })
        }
        if (ms != 0) androidx.compose.material3.AssistChip(onClick = { onChange(0) }, label = { Text(stringResource(Res.string.desktop_player_more_reset)) })
    }
}

private val BITSTREAM_NAMES = mapOf("ac3" to "Dolby Digital", "eac3" to "Dolby Digital Plus", "dts" to "DTS / DTS-HD", "truehd" to "Dolby TrueHD")

private enum class MorePage { MAIN, SUBTITLES, PLAY_ON }
