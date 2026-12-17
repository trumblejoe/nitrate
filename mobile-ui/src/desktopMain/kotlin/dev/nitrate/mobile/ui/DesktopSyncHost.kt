package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.nitrate.android.AppContainer
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.MeterCalibration
import dev.nitrate.core.remote.RemoteSync
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.desktop_sync_host_this_computer
import org.jetbrains.compose.resources.getString

/**
 * The computer answering a phone's audio sync check, as a TV does: the phone's PLAY shows its sync
 * clip (or a library title's sound) over the whole window in mpv, set up as the player plays films
 * here (same bitstream choice), and tells the phone how the sound went out (mpv's output: a format
 * untouched or decoded by channels), the display's rate and the sound output measured (the HDMI
 * device, or the display); ENDED when it's done, STOP closes it; SAVE keeps what the phone measured
 * for that output ([MeterCalibration]: an iPhone's offset against an Android phone's), which the
 * desktop player then adds as it does for the TV ([AvSync.delayFor]). Nothing shows otherwise.
 */
@Composable
fun DesktopSyncHost(container: AppContainer) {
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf<RemoteSync?>(null) }
    LaunchedEffect(container) {
        container.remote.syncAsks.collect { ask ->
            when (ask.kind) {
                RemoteSync.Kind.PLAY -> if (ask.clipId != null || ask.itemId != null) playing = ask
                RemoteSync.Kind.STOP -> if (playing?.run == ask.run) playing = null
                RemoteSync.Kind.SAVE -> {
                    var calibration: Int? = null
                    if (ask.delays.isNotEmpty() || ask.pictures.isNotEmpty()) {
                        container.beforeCheck(dev.nitrate.core.setup.CheckupPart.AUDIO_SYNC.id)
                        // A check's change (the phone's audio sync): Checkup's Undo puts it back.
                        container.playbackSettings.updateBy(dev.nitrate.core.playback.SetBySource.SOUND_SYNC) { s ->
                            MeterCalibration.onSave(s, ask.device ?: "unknown", ask.deviceLabel ?: dev.nitrate.core.words.Words.NONE, ask.delays, ask.pictures, ask.meter, ask.corrected, dev.nitrate.android.nowMs())
                                .also { calibration = it.calibration }.settings
                        }
                    }
                    container.remote.answerSync(ask.deviceId, RemoteSync(RemoteSync.Kind.SAVED, ask.run, calibration = calibration))
                }
                else -> Unit
            }
        }
    }
    val ask = playing ?: return
    val factory = DesktopMpv.factory
    if (factory == null) {
        // No mpv here: the phone hears it ended at once, with why.
        LaunchedEffect(ask.run, ask.clipId, ask.itemId) {
            container.remote.answerSync(ask.deviceId, RemoteSync(RemoteSync.Kind.ENDED, ask.run, clipId = ask.clipId, itemId = ask.itemId, error = mpvMissingText(DesktopMpv.missing)))
            playing = null
        }
        return
    }
    val settings = remember(container) { DesktopPlayerSettings.shared(container.platform.filesDir) }
    val player = remember(ask) {
        val s = settings.values.value
        factory(
            MpvConfig(
                output = DesktopPlayerSettings.output,
                hardwareDecoding = s.hardwareDecoding,
                spdif = dev.nitrate.core.playback.DesktopPlayback.spdifOption(s.bitstream),
                volume = 100,
                userAgent = "Nitrate/${container.platform.identity.version}",
            ),
        )
    }
    DisposableEffect(player) {
        val headers = mapOf("Authorization" to container.server.authorizationHeader())
        val library = ask.itemId
        val url = if (library != null) container.server.videoFileUrl(library) else ask.clipId?.let { container.server.checkClipUrl(it) }
        if (url != null) player.load(MpvMedia(url, headers, startSeconds = (ask.startMs ?: 0L) / 1000.0, audioId = null, subtitleId = 0))
        player.play()
        onDispose { player.release() }
    }
    LaunchedEffect(player) {
        fun tell(m: RemoteSync) = scope.launch { container.remote.answerSync(ask.deviceId, m) }
        // Playing: how the sound goes out, read once mpv has opened it.
        player.state.first { it.loaded && it.positionSeconds > 0.2 }
        val decoding = player.decoding()
        val report = runCatching { container.platform.hdmiReport() }.getOrNull()
        val key = container.soundOutputOrHdmi(report)?.let { AvSync.deviceKey(it.key, tunneled = false) }
            ?: report?.name?.takeIf { it.isNotBlank() }?.let(AvSync::displayKey)
        val label = container.soundOutputOrHdmi(report)?.label ?: dev.nitrate.core.words.Words.plain(report?.name?.ifBlank { null } ?: getString(Res.string.desktop_sync_host_this_computer))
        tell(RemoteSync(
            RemoteSync.Kind.PLAYING, ask.run, clipId = ask.clipId, itemId = ask.itemId,
            output = decoding.syncOutput, rate = displayRate(), device = key, deviceLabel = label,
        ))
        // A library title plays only as long as the phone listens; a clip to its end.
        val until = ask.durationMs?.takeIf { ask.itemId != null }?.let { (ask.startMs ?: 0L) / 1000.0 + it / 1000.0 }
        val end = player.state.first { it.ended || it.error != null || (until != null && it.positionSeconds >= until) }
        tell(RemoteSync(RemoteSync.Kind.ENDED, ask.run, clipId = ask.clipId, itemId = ask.itemId, error = end.error))
        playing = null
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) { player.Video(Modifier.fillMaxSize()) }
}

/** The main display's refresh rate as the check names it ([AvSync.rateKey]), or null where Java can't say. */
private fun displayRate(): String? = runCatching {
    val hz = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode.refreshRate
    hz.takeIf { it > 0 }?.let { AvSync.rateKey(it.toFloat()) }
}.getOrNull()
