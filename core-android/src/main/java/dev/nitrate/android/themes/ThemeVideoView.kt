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
 * A title's theme video (core `themes/ThemeVideos`) playing silently on a loop, cropped from the
 * middle to fill the view like the still artwork; a texture, so the page can fade and shade it like a
 * picture. Each app shows it with `AndroidView` (and [release] as it goes). [onShown] says when its
 * first frame is drawn and [onFailed] when it can't play (the artwork stays). Pauses while its screen
 * is out of view (the app hidden, another page over it). Never takes audio focus: theme music and
 * anything else play on. A [ThemeVideo.trailer] (Previews) is the exception: it plays once with its
 * sound (taking audio focus as a film does), the whole picture shown, and [onEnded] at its end.
 */
@OptIn(UnstableApi::class)
class ThemeVideoView(
    context: Context,
    video: ThemeVideo,
    private val onShown: () -> Unit,
    private val onFailed: () -> Unit,
    private val onEnded: () -> Unit = {},
) : TextureView(context), Player.Listener {
    private val player = ExoPlayer.Builder(context)
        // The server's file over HTTP, or a clip inside the app (asset:///, the moving-background test).
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(DefaultDataSource.Factory(context, DefaultHttpDataSource.Factory().setDefaultRequestProperties(video.headers))))
        .build().apply {
            addAnalyticsListener(object : AnalyticsListener {
                override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
                    this@ThemeVideoView.decoderName = decoderName
                }
            })
            if (video.trailer) {
                setAudioAttributes(androidx.media3.common.AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            } else {
                // Silent: no audio decoded at all.
                trackSelectionParameters = trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).build()
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
            }
            setVideoTextureView(this@ThemeVideoView)
            addListener(this@ThemeVideoView)
            setMediaItem(MediaItem.fromUri(video.url))
            prepare()
            playWhenReady = true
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
    private val fit = video.trailer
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
    }

    override fun onDetachedFromWindow() {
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

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) onEnded()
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
     * Scales the picture past the view's shorter side, from the middle, so it fills (the texture
     * otherwise stretches); a trailer is shown whole instead, with bars where its shape differs.
     */
    private fun crop() {
        if (width == 0 || height == 0 || videoRatio == 0f) return
        val m = Matrix()
        val viewRatio = width.toFloat() / height
        if (fit) {
            if (videoRatio > viewRatio) m.setScale(1f, viewRatio / videoRatio, width / 2f, height / 2f)
            else m.setScale(videoRatio / viewRatio, 1f, width / 2f, height / 2f)
        } else if (videoRatio > viewRatio) m.setScale(videoRatio / viewRatio, 1f, width / 2f, height / 2f)
        else m.setScale(1f, viewRatio / videoRatio, width / 2f, height / 2f)
        setTransform(m)
    }
}
