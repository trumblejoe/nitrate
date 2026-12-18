package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import dev.nitrate.android.themes.ThemeVideo
import dev.nitrate.mobile.ui.DesktopMpv
import dev.nitrate.mobile.ui.MpvConfig
import dev.nitrate.mobile.ui.MpvMedia
import dev.nitrate.mobile.ui.VideoOutput

/** Theme videos play where mpv loaded (the player's own libmpv). */
actual val playsThemeVideos: Boolean get() = DesktopMpv.available

/**
 * The theme video through a player of its own: mpv's software picture (drawn by Nitrate, so the page
 * shades it and its words sit over it, which mpv's native window wouldn't allow), cropped to fill,
 * no audio track, looping. [onShown] once it's under way, [onFailed] when mpv can't open it. A trailer
 * (Previews) plays once with its sound, letterboxed, and [onEnded] at its end.
 */
@Composable
actual fun ThemeVideoSurface(video: ThemeVideo, modifier: Modifier, onShown: () -> Unit, onFailed: () -> Unit, onEnded: () -> Unit) {
    val factory = DesktopMpv.factory ?: return
    val show = rememberUpdatedState(onShown)
    val fail = rememberUpdatedState(onFailed)
    val end = rememberUpdatedState(onEnded)
    val player = remember(video.url) { factory(MpvConfig(output = VideoOutput.SOFTWARE, hardwareDecoding = false, spdif = "", volume = if (video.trailer) 100 else 0, userAgent = "Nitrate")) } // English on purpose: a client name sent to the server
    DisposableEffect(player) {
        player.load(MpvMedia(video.url, video.headers, startSeconds = 0.0, audioId = null, subtitleId = 0, backdrop = !video.trailer))
        onDispose { player.release() }
    }
    val state by player.state.collectAsState()
    val started = state.positionSeconds > 0.0
    LaunchedEffect(started, state.error, state.ended) {
        when {
            state.error != null -> fail.value()
            state.ended && video.trailer -> end.value()
            started -> show.value()
        }
    }
    player.Video(modifier)
}
