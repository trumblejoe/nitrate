package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitViewController
import dev.nitrate.android.themes.ThemeVideo
import kotlinx.coroutines.delay
import platform.AVFoundation.AVLayerVideoGravityResizeAspectFill
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.AVPlayerItem
import platform.AVFoundation.AVPlayerItemDidPlayToEndTimeNotification
import platform.AVFoundation.AVPlayerItemStatusFailed
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.forwardPlaybackEndTime
import platform.AVFoundation.muted
import platform.AVFoundation.pause
import platform.AVFoundation.play
import platform.AVFoundation.replaceCurrentItemWithPlayerItem
import platform.AVFoundation.seekToTime
import platform.AVKit.AVPlayerViewController
import platform.CoreMedia.CMTimeMake
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIColor

actual val playsThemeVideos: Boolean = true

/**
 * The theme video (or a show's opening, looped from [ThemeVideo.startMs] to [ThemeVideo.endMs] of its
 * episode) in Apple's player view with no controls, filling its place (aspect fill), muted and looping; paused while the app is in the background. [onShown] once a frame is ready, [onFailed] when
 * the file can't play. A clip is neither framed on its people nor drifts here yet ([drift] is
 * ignored): Apple's player view sits outside Compose's drawing (`docs/backlog.md`).
 */
@Composable
actual fun ThemeVideoSurface(video: ThemeVideo, modifier: Modifier, onShown: () -> Unit, onFailed: () -> Unit, drift: Boolean) {
    val show = rememberUpdatedState(onShown)
    val fail = rememberUpdatedState(onFailed)
    val item = remember(video.url) {
        NSURL.URLWithString(video.url)?.let { AVPlayerItem(asset = AVURLAsset(uRL = it, options = mapOf<Any?, Any?>(HEADER_FIELDS to video.headers))) }
            // An opening inside an episode: its end counts as the item's end, so the loop below goes round it alone.
            ?.apply { video.endMs?.let { forwardPlaybackEndTime = CMTimeMake(it, MS) } }
    }
    val start = CMTimeMake(video.startMs, MS)
    val playing = remember(item) { AVPlayer(playerItem = item).apply { muted = true } }
    DisposableEffect(playing) {
        val center = NSNotificationCenter.defaultCenter
        // Round and round while the page is open.
        val looping = center.addObserverForName(AVPlayerItemDidPlayToEndTimeNotification, item, NSOperationQueue.mainQueue) { _ ->
            playing.seekToTime(start)
            playing.play()
        }
        val hidden = center.addObserverForName(UIApplicationDidEnterBackgroundNotification, null, NSOperationQueue.mainQueue) { _ -> playing.pause() }
        val back = center.addObserverForName(UIApplicationWillEnterForegroundNotification, null, NSOperationQueue.mainQueue) { _ -> playing.play() }
        if (video.startMs > 0) playing.seekToTime(start)
        playing.play()
        onDispose {
            center.removeObserver(looping)
            center.removeObserver(hidden)
            center.removeObserver(back)
            playing.pause()
            playing.replaceCurrentItemWithPlayerItem(null)
        }
    }
    val controller = remember(playing) {
        AVPlayerViewController().apply {
            player = playing
            showsPlaybackControls = false
            videoGravity = AVLayerVideoGravityResizeAspectFill
            updatesNowPlayingInfoCenter = false
            allowsPictureInPicturePlayback = false
            view.backgroundColor = UIColor.clearColor
        }
    }
    // Apple gives no callback in Kotlin for these without key-value observing: asked a few times a second until one holds.
    LaunchedEffect(controller) {
        repeat(SHOWN_CHECKS) {
            if (item == null || item.status == AVPlayerItemStatusFailed) { fail.value(); return@LaunchedEffect }
            if (controller.readyForDisplay) { show.value(); return@LaunchedEffect }
            delay(CHECK_MS)
        }
    }
    UIKitViewController(factory = { controller }, modifier = modifier)
}

/** CMTime's scale for milliseconds. */
private const val MS = 1000
private const val HEADER_FIELDS = "AVURLAssetHTTPHeaderFieldsKey"
private const val CHECK_MS = 150L
/** Given up after about 30 seconds without a frame (the artwork stays). */
private const val SHOWN_CHECKS = 200
