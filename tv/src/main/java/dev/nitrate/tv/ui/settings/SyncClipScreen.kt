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

/**
 * The phone's audio sync check on the TV: a sync clip (flashes and beeps) full screen, played the way
 * real playback sends sound here, while the phone times it. Tells the phone when it's playing and how
 * the sound goes out (decoded here, or which format untouched), and when it ended; then closes
 * itself. Back stops it.
 */
@OptIn(UnstableApi::class)
@Composable
fun SyncClipScreen(container: AppContainer, clipId: String, run: String, phone: String?, onDone: () -> Unit) {
    // This device's sound choices first (read off the main thread), then the clip.
    val settings by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackSettings?>(null) { value = container.playbackSettings.current() }
    val s = settings
    if (s == null) {
        Box(Modifier.fillMaxSize().background(Color.Black))
        return
    }
    SyncClipPlayer(container, s, clipId, run, phone, onDone)
}

@OptIn(UnstableApi::class)
@Composable
private fun SyncClipPlayer(container: AppContainer, settings: dev.nitrate.core.playback.PlaybackSettings, clipId: String, run: String, phone: String?, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val player = remember { ClipPlayers.create(context, container.server, settings) }
    val view = LocalView.current
    DisposableEffect(player) {
        view.keepScreenOn = true
        var told = false
        fun tell(kind: RemoteSync.Kind, output: String? = null, error: String? = null) = scope.launch {
            container.remote.answerSync(phone, RemoteSync(kind, run, clipId = clipId, output = output, error = error))
        }
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
                if (!told) { told = true; tell(RemoteSync.Kind.PLAYING, output = ClipPlayers.outputOf(config.encoding, player.audioFormat)) }
            }
        })
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) { tell(RemoteSync.Kind.ENDED); onDone() }
            }
            override fun onPlayerError(e: PlaybackException) { tell(RemoteSync.Kind.ENDED, error = e.errorCodeName); onDone() }
        })
        container.server.checkClipUrl(clipId)?.let { player.setMediaItem(MediaItem.fromUri(it)) }
        player.prepare()
        player.play()
        onDispose {
            view.keepScreenOn = false
            if (player.playbackState != Player.STATE_ENDED) scope.launch { container.remote.answerSync(phone, RemoteSync(RemoteSync.Kind.ENDED, run, clipId = clipId, error = "Stopped")) }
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
