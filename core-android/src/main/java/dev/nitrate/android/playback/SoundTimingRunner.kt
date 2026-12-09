package dev.nitrate.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import dev.nitrate.core.MediaServer
import dev.nitrate.core.playback.SoundFile
import dev.nitrate.core.playback.SoundTiming
import dev.nitrate.core.playback.SyncWatch
import dev.nitrate.core.playback.TimingRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * One run of the sound timing check ([SoundTiming]): a stretch of [SoundFile] played sound only
 * (no picture: nothing to spoil, nothing else to time), passed through to the receiver the way real
 * playback sends it (DTS core only when that's chosen) or, with `decode`, decoded here; [SyncWatch]
 * watches the sound's clock every [SyncWatch.CLOCK_EVERY_MS] exactly as the player's does.
 */
@OptIn(UnstableApi::class)
class SoundTimingRunner(private val context: Context, private val server: MediaServer) {

    /**
     * Plays [file] for up to [lengthMs] from [SoundTiming.startAt], stopping early once the clock
     * has shown it can't keep time ([SoundTiming.settled]). [onProgress] hears how far it got and
     * what it saw so far, on the main thread.
     */
    suspend fun run(
        file: SoundFile,
        decode: Boolean,
        coreOnly: Boolean,
        lengthMs: Long,
        onProgress: (playedMs: Long, run: TimingRun) -> Unit = { _, _ -> },
    ): TimingRun = withContext(Dispatchers.Main) {
        val url = server.videoFileUrl(file.itemId) ?: return@withContext TimingRun(error = dev.nitrate.core.playback.TimingRun.NO_FILE)
        var encoding: Int? = null
        var underruns = 0
        var error: String? = null
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
                val sink = DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).build()
                return ChoosingAudioSink(sink, decode = { decode && NightModeDecoding.decodeInstead(it) }, coreOnly = { coreOnly })
            }
        }.setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(mapOf("Authorization" to server.authorizationHeader()))
        val player = ExoPlayer.Builder(context)
            .setRenderersFactory(renderers)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http)))
            .build()
        try {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .setPreferredAudioMimeTypes(*mimesOf(file.codec))
                .build()
            player.addAnalyticsListener(object : AnalyticsListener {
                override fun onAudioTrackInitialized(e: AnalyticsListener.EventTime, config: AudioSink.AudioTrackConfig) { encoding = config.encoding }
                override fun onAudioUnderrun(e: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) { underruns++ }
            })
            player.addListener(object : Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = e.errorCodeName }
            })
            val start = SoundTiming.startAt(file)
            player.setMediaItem(
                MediaItem.Builder().setUri(url)
                    .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(start).setEndPositionMs(start + lengthMs).build())
                    .build(),
            )
            player.prepare()
            player.play()

            val watch = SyncWatch()
            var drifts = 0
            var playedMs = 0L
            var startedAt = 0L
            val openedAt = System.currentTimeMillis()
            var lastLook = openedAt
            fun now(passed: Boolean) = TimingRun(
                playedMs = playedMs,
                jumps = watch.stalls,
                wobbles = watch.wobbles,
                drifts = drifts,
                underruns = underruns,
                passedThrough = passed,
                error = error,
            )
            while (coroutineContext.isActive) {
                delay(SyncWatch.CLOCK_EVERY_MS)
                val t = System.currentTimeMillis()
                val ready = player.playbackState == Player.STATE_READY && player.isPlaying
                if (ready && startedAt == 0L) { startedAt = t; watch.settling(t) }
                if (ready) playedMs += t - lastLook
                lastLook = t
                if (watch.clock(player.currentPosition, t, ready) != null) drifts++
                val enc = encoding
                // Passed through means the output took it encoded; decoded runs never are.
                val passed = !decode && enc != null && !Util.isEncodingLinearPcm(enc)
                val run = now(if (decode) true else passed || enc == null)
                onProgress(playedMs, run)
                when {
                    error != null -> return@withContext run
                    startedAt == 0L && t - openedAt > START_LIMIT_MS -> return@withContext run.copy(error = dev.nitrate.core.playback.TimingRun.NOT_STARTED)
                    player.playbackState == Player.STATE_ENDED -> return@withContext run
                    SoundTiming.settled(run) -> return@withContext run
                    playedMs >= lengthMs -> return@withContext run
                }
            }
            now(true)
        } finally {
            player.release()
        }
    }

    companion object {
        /** How long a run may take to start (the file opened over the network, a third of the way in). */
        const val START_LIMIT_MS = 60_000L

        /** Media3's MIME types for a server codec name, the richest first. */
        fun mimesOf(codec: String): Array<String> = when (codec) {
            "dts" -> arrayOf(MimeTypes.AUDIO_DTS_X, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS)
            "truehd" -> arrayOf(MimeTypes.AUDIO_TRUEHD)
            "eac3" -> arrayOf(MimeTypes.AUDIO_E_AC3_JOC, MimeTypes.AUDIO_E_AC3)
            "ac3" -> arrayOf(MimeTypes.AUDIO_AC3)
            else -> emptyArray()
        }
    }
}
