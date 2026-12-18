package dev.nitrate.android.themes

import android.content.Context
import android.graphics.Matrix
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/**
 * A title's theme video (core `themes/ThemeVideos`), or its show's opening cut from an episode (core
 * `themes/TitleOpenings`), playing silently on a loop, cropped to fill the
 * view like the still artwork; a texture, so the page can fade and shade it like a picture. Each app
 * shows it with `AndroidView` (and [release] as it goes). [onShown] says when its first frame is drawn
 * and [onFailed] when it can't play (the artwork stays). Pauses while its screen is out of view (the
 * app hidden, another page over it). Never takes audio focus: theme music and anything else play on.
 * A title's clip ([ThemeVideo.clip]) is framed on its people and, with [drift], drifts slowly (core
 * `themes/ClipDrift`); a theme video fills from the middle and holds still.
 */
@OptIn(UnstableApi::class)
class ThemeVideoView(
    context: Context,
    video: ThemeVideo,
    private val onShown: () -> Unit,
    private val onFailed: () -> Unit,
    drift: Boolean = false,
) : TextureView(context), Player.Listener {
    private val framed = video.clip
    private val focus = video.focus
    private val moving = drift && video.clip
    private val driftStart = android.os.SystemClock.uptimeMillis()

    /** Each frame of the screen while drifting: the picture moved on. */
    private val tick = object : Runnable {
        override fun run() {
            crop()
            if (isAttachedToWindow) postOnAnimation(this)
        }
    }

    private val player = ExoPlayer.Builder(context)
        // The server's file over HTTP, or a clip inside the app (asset:///, the moving-background test).
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setDefaultRequestProperties(video.headers))))
        .build().apply {
            addAnalyticsListener(object : AnalyticsListener {
                override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                    this@ThemeVideoView.decoderName = decoderName
                }
            })
            // Silent: no audio decoded at all.
            trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            setVideoTextureView(this@ThemeVideoView)
            addListener(this@ThemeVideoView)
            setMediaItem(clipped(video))
            prepare()
            playWhenReady = true
        }
    /** The file, cut to [ThemeVideo.startMs]..[ThemeVideo.endMs] (an opening inside an episode), which then loops alone. */
    private fun clipped(video: ThemeVideo): MediaItem {
        if (video.startMs <= 0 && video.endMs == null) return MediaItem.fromUri(video.url)
        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs(video.startMs)
        video.endMs?.let { clip.setEndPositionMs(it) }
        return MediaItem.Builder().setUri(video.url).setClippingConfiguration(clip.build()).build()
    }

    private val startedAt = android.os.SystemClock.elapsedRealtime()

    /** The decoder playing it, once one has started. */
    var decoderName: String? = null
        private set

    /** How long its first picture took to show, once it has. */
    var firstFrameMs: Long? = null
        private set

    /** Why it stopped, as Media3 names it ("ERROR_CODE_DECODER_INIT_FAILED"), when it failed. */
    var failure: String? = null
        private set

    /** The picture's size and format, once known ("video/avc 1280x720"). */
    val format: String? get() = player.videoFormat?.let { "${it.sampleMimeType} ${it.width}x${it.height}" }

    /** Frames drawn and frames the decoder dropped (late) so far. */
    fun frames(): Pair<Int, Int> {
        val c = player.videoDecoderCounters ?: return 0 to 0
        c.ensureUpdated()
        return c.renderedOutputBufferCount to c.droppedBufferCount
    }

    private var videoRatio = 0f
    private var lifecycle: Lifecycle? = null
    private val follow = LifecycleEventObserver { _, event ->
        when (event) {
            Lifecycle.Event.ON_RESUME -> player.play()
            Lifecycle.Event.ON_PAUSE -> player.pause()
            else -> Unit
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lifecycle = findViewTreeLifecycleOwner()?.lifecycle?.also { it.addObserver(follow) }
        if (moving) postOnAnimation(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        lifecycle?.removeObserver(follow)
        lifecycle = null
        super.onDetachedFromWindow()
    }

    /** Lets go of the player (the page went). */
    fun release() {
        player.removeListener(this)
        player.release()
    }

    override fun onRenderedFirstFrame() {
        if (firstFrameMs == null) firstFrameMs = android.os.SystemClock.elapsedRealtime() - startedAt
        android.util.Log.i("NitrateThemeVideo", "Backdrop video showing: ${player.videoFormat?.let { "${it.sampleMimeType} ${it.width}x${it.height}" }}") // English on purpose: log only
        onShown()
    }

    override fun onPlayerError(error: PlaybackException) {
        failure = error.errorCodeName
        // Written down for problem reports (Android's log goes with them).
        android.util.Log.w("NitrateThemeVideo", "Backdrop video failed (${error.errorCodeName}), format ${player.videoFormat}", error) // English on purpose: log only
        onFailed()
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width == 0 || videoSize.height == 0) return
        videoRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        crop()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        crop()
    }

    /**
     * Scales the picture past the view's shorter side so it fills (the texture otherwise stretches):
     * a clip framed on its people and drifting ([dev.nitrate.core.themes.ClipDrift]), anything else centred.
     */
    private fun crop() {
        if (width == 0 || height == 0 || videoRatio == 0f) return
        val m = Matrix()
        if (framed) {
            val p = dev.nitrate.core.themes.ClipDrift.placement(width.toFloat(), height.toFloat(), videoRatio, focus, android.os.SystemClock.uptimeMillis() - driftStart, moving)
            m.setScale(p.width / width, p.height / height)
            m.postTranslate(p.left, p.top)
            setTransform(m)
            return
        }
        val viewRatio = width.toFloat() / height
        if (videoRatio > viewRatio) m.setScale(videoRatio / viewRatio, 1f, width / 2f, height / 2f)
        else m.setScale(1f, viewRatio / videoRatio, width / 2f, height / 2f)
        setTransform(m)
    }
}
