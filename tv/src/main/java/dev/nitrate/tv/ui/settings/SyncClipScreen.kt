package dev.nitrate.tv.ui.settings

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.ui.PlayerView
import dev.nitrate.android.AppContainer
import dev.nitrate.android.playback.ClipPlayers
import dev.nitrate.core.remote.RemoteSync
import kotlinx.coroutines.launch
import dev.nitrate.tv.R

/**
 * The phone's audio sync check on the TV: a sync clip (flashes and beeps) full screen, played the way
 * real playback sends sound here (and, with Match frame rate on Always, at the clip's [fps] as a film
 * would switch), while the phone times it. Tells the phone when it's playing, how the sound goes out
 * (decoded here by channels, or which format untouched), the display's rate, and which ways out no
 * clip can time; and when it ended; then closes itself, handing the rate back. Back stops it.
 */
/** A library title's sound for the check to listen for (sound only: its picture isn't shown). */
data class LibrarySound(val itemId: String, val startMs: Long, val durationMs: Long)

@OptIn(UnstableApi::class)
@Composable
fun SyncClipScreen(container: AppContainer, clipId: String, run: String, phone: String?, fps: Float, library: LibrarySound? = null, onDone: () -> Unit) {
    val activity = LocalContext.current.let { dev.nitrate.tv.ui.player.findActivityOf(it) }
    // This device's sound choices first (read off the main thread), then the TV at the clip's rate as
    // for a film, then the clip.
    val settings by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackSettings?>(null) {
        val s = container.playbackSettings.current()
        if (library == null && s.frameRateMatch == dev.nitrate.core.playback.FrameRateMatch.ALWAYS && activity != null) {
            runCatching { dev.nitrate.tv.ui.player.switchForClip(activity, fps) }
        }
        value = s
    }
    DisposableEffect(activity) { onDispose { activity?.let { dev.nitrate.tv.ui.player.releaseClipRate(it) } } }
    val s = settings
    if (s == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    SyncClipPlayer(container, s, clipId, run, phone, library, onDone)
}

@OptIn(UnstableApi::class)
@Composable
private fun SyncClipPlayer(container: AppContainer, settings: dev.nitrate.core.playback.PlaybackSettings, clipId: String, run: String, phone: String?, library: LibrarySound?, onDone: () -> Unit) {
    // The answers name what played: the clip, or the library title.
    val clip = clipId.ifEmpty { null }
    val item = library?.itemId
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val player = remember { ClipPlayers.create(context, container.server, settings, container.capabilities) }
    val view = LocalView.current
    DisposableEffect(player) {
        view.keepScreenOn = true
        var told = false
        fun tell(message: RemoteSync) = scope.launch { container.remote.answerSync(phone, message) }
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                if (told) return
                told = true
                // The sound output being measured (tunneled playback apart), so the phone's numbers are kept for it alone.
                val output = dev.nitrate.android.playback.SoundOutputs.current(context).value
                tell(RemoteSync(
                    RemoteSync.Kind.PLAYING, run, clipId = clip, itemId = item,
                    output = ClipPlayers.outputOf(config.encoding, Integer.bitCount(config.channelConfig)),
                    rate = ClipPlayers.displayRate(context),
                    device = dev.nitrate.core.playback.AvSync.deviceKey(output?.key, config.tunneling),
                    deviceLabel = dev.nitrate.core.playback.AvSync.deviceLabel(output?.label ?: dev.nitrate.core.words.Words.plain(context.getString(R.string.sync_clip_this_tv)), config.tunneling),
                    untimed = dev.nitrate.core.playback.AvSync.untimedOf(container.capabilities.passthroughExtras),
                    // What the screen takes: HDR clips it can't show are skipped rather than timed as ordinary picture.
                    screenHdr = dev.nitrate.android.playback.DisplayInfo.read(context)?.hdr?.let { dev.nitrate.core.playback.AvSync.rangesOf(it).toList() },
                ))
            }
        })
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) { tell(RemoteSync(RemoteSync.Kind.ENDED, run, clipId = clip, itemId = item)); onDone() }
            }
            override fun onPlayerError(e: PlaybackException) { tell(RemoteSync(RemoteSync.Kind.ENDED, run, clipId = clip, itemId = item, error = e.errorCodeName)); onDone() }
        })
        if (library != null) {
            // Sound only, from well into the title, for as long as the phone listens.
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_TEXT, true).build()
            container.server.videoFileUrl(library.itemId)?.let { url ->
                player.setMediaItem(
                    MediaItem.Builder().setUri(url).setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder().setStartPositionMs(library.startMs)
                            .setEndPositionMs(library.startMs + library.durationMs.coerceAtLeast(1_000)).build(),
                    ).build(),
                )
            }
        } else {
            container.server.checkClipUrl(clipId)?.let { player.setMediaItem(MediaItem.fromUri(it)) }
        }
        player.prepare()
        player.play()
        onDispose {
            view.keepScreenOn = false
            if (player.playbackState != Player.STATE_ENDED) scope.launch { container.remote.answerSync(phone, RemoteSync(RemoteSync.Kind.ENDED, run, clipId = clip, itemId = item, error = context.getString(R.string.sync_clip_stopped))) }
            player.release()
        }
    }
    // The phone stopping the check closes it.
    LaunchedEffect(run) {
        container.remote.syncAsks.collect { if (it.kind == RemoteSync.Kind.STOP && it.run == run) onDone() }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { ctx -> PlayerView(ctx).apply { this.player = player; useController = false } }, modifier = Modifier.fillMaxSize())
    }
}
