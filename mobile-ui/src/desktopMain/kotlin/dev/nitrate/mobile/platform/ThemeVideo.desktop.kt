package dev.nitrate.mobile.platform

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import dev.nitrate.core.themes.ClipDrift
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
 * no audio track, looping. [onShown] once it's under way, [onFailed] when mpv can't open it. A
 * title's clip, already filling its place, is moved and zoomed towards its people as it drifts
 * ([drift], core `themes/ClipDrift`).
 */
@Composable
actual fun ThemeVideoSurface(video: ThemeVideo, modifier: Modifier, onShown: () -> Unit, onFailed: () -> Unit, drift: Boolean) {
    val factory = DesktopMpv.factory ?: return
    val show = rememberUpdatedState(onShown)
    val fail = rememberUpdatedState(onFailed)
    val player = remember(video.url) { factory(MpvConfig(output = VideoOutput.SOFTWARE, hardwareDecoding = false, spdif = "", volume = 0, userAgent = "Nitrate")) } // English on purpose: a client name sent to the server
    DisposableEffect(player) {
        player.load(MpvMedia(video.url, video.headers, startSeconds = video.startMs / 1000.0, audioId = null, subtitleId = 0, backdrop = true, loopEndSeconds = video.endMs?.let { it / 1000.0 }))
        onDispose { player.release() }
    }
    val state by player.state.collectAsState()
    val started = state.positionSeconds > video.startMs / 1000.0
    LaunchedEffect(started, state.error) {
        when {
            state.error != null -> fail.value()
            started -> show.value()
        }
    }
    if (!video.clip) {
        player.Video(modifier)
        return
    }
    val clock by produceState(0L, drift) {
        if (!drift) return@produceState
        val start = withFrameMillis { it }
        while (true) withFrameMillis { value = it - start }
    }
    Box(modifier.clipToBounds()) {
        player.Video(
            Modifier.matchParentSize().graphicsLayer {
                // The picture already fills its place: it's placed as a picture of the place's own shape.
                val p = ClipDrift.placement(size.width, size.height, size.width / size.height, video.focus, clock, drift)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = p.width / size.width
                scaleY = p.height / size.height
                translationX = p.left
                translationY = p.top
            },
        )
    }
}
