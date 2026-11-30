package dev.nitrate.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import dev.nitrate.core.MediaServer
import dev.nitrate.core.playback.PlaybackSettings

/**
 * A player for check clips that sends sound the way real playback does on this device: formats
 * chosen to decode here are decoded, DTS core only as chosen ([ChoosingAudioSink]); the user's own
 * audio sync is left out, so what's measured is the device's own. Clips come from the Companion,
 * signed in like playback.
 */
object ClipPlayers {
    @OptIn(UnstableApi::class)
    fun create(context: Context, server: MediaServer, settings: PlaybackSettings): ExoPlayer {
        val renderers = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink {
                val sink = DefaultAudioSink.Builder(context).setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams).build()
                return ChoosingAudioSink(
                    sink,
                    decode = { NightModeDecoding.codecOf(it) in settings.decodeHere && NightModeDecoding.decodeInstead(it) },
                    coreOnly = { settings.dtsCoreOnly },
                )
            }
        }.setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(mapOf("Authorization" to server.authorizationHeader()))
        return ExoPlayer.Builder(context)
            .setRenderersFactory(renderers)
            .setMediaSourceFactory(androidx.media3.exoplayer.source.DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(context, http)))
            .build()
    }

    /** What goes out for an audio track's encoding ([dev.nitrate.core.playback.AvSync.outputKey]): "pcm" or the codec sent untouched. */
    @OptIn(UnstableApi::class)
    fun outputOf(encoding: Int, format: androidx.media3.common.Format?): String =
        dev.nitrate.core.playback.AvSync.outputKey(
            if (androidx.media3.common.util.Util.isEncodingLinearPcm(encoding)) null else format?.let { NightModeDecoding.codecOf(it) },
        )
}
