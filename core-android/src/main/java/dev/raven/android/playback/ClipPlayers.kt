package dev.raven.android.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import dev.raven.core.MediaServer
import dev.raven.core.playback.PlaybackSettings

/**
 * A player for check clips that sends sound the way real playback does on this device: formats
 * chosen to decode here are decoded, DTS core only as chosen ([ChoosingAudioSink]); the user's own
 * audio sync is left out, so what's measured is the device's own. Clips come from the Companion,
 * signed in like playback.
 */
object ClipPlayers {
    @OptIn(UnstableApi::class)
    fun create(
        context: Context, server: MediaServer, settings: PlaybackSettings, caps: dev.raven.core.playback.DeviceCapabilities? = null,
        /** HDR on a screen without it: told whether the decoder turned it into SDR ([ToneMappingVideoRenderer]). */
        onToneMapped: (Boolean) -> Unit = {},
    ): ExoPlayer {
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

            // Opus with more than two channels to Raven's FFmpeg first, as playback has it (the phone's Opus speaker walk).
            override fun buildAudioRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean, audioSink: AudioSink, eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener, out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) {
                super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, audioSink, eventHandler, eventListener, out)
                out.add(0, dev.raven.ffmpeg.MultichannelOpusRenderer(eventHandler, eventListener, audioSink))
            }

            // Raven's software video decoder after the device's own, as playback has it.
            override fun buildVideoRenderers(
                context: Context, extensionRendererMode: Int, mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector,
                enableDecoderFallback: Boolean, eventHandler: android.os.Handler, eventListener: androidx.media3.exoplayer.video.VideoRendererEventListener,
                allowedVideoJoiningTimeMs: Long, out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>,
            ) {
                super.buildVideoRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs, out)
                // HDR on a screen without it is asked for as SDR, as playback asks.
                ToneMappingVideoRenderer.replaceIn(
                    out, context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, allowedVideoJoiningTimeMs,
                    wantSdr = { t -> caps != null && dev.raven.core.playback.ToneMapping.wantSdr(caps, settings, t) },
                    onToneMapped = onToneMapped,
                )
                out += dev.raven.ffmpeg.FfmpegVideoRenderer(context, allowedVideoJoiningTimeMs, eventHandler, eventListener, 50, dev.raven.ffmpeg.PictureCounts())
            }
        }.setEnableDecoderFallback(true).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        val http = androidx.media3.datasource.DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(mapOf("Authorization" to server.authorizationHeader()))
        // Tunneled playback as this device plays films, when it's on (the TV's hardware then keeps
        // sound and picture together, so it's timed apart).
        val selector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context).apply {
            parameters = buildUponParameters().setTunnelingEnabled(settings.tunneling).build()
        }
        return ExoPlayer.Builder(context)
            .setTrackSelector(selector)
            .setRenderersFactory(renderers)
            .setMediaSourceFactory(
                androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
                    androidx.media3.datasource.DefaultDataSource.Factory(context, http),
                    // Dual-layer Dolby Vision (profile 7) as real playback has it here: as it is, as 8.1, or its base layer.
                    DolbyVisionProfile7({
                        caps?.let { runCatching { dev.raven.core.playback.CapabilityRules.profile7(it, settings) }.getOrNull() }
                            ?: dev.raven.core.playback.Profile7Playback.BASE_LAYER
                    }),
                ),
            )
            .build()
    }

    /**
     * How an audio track's sound goes out ([dev.raven.core.playback.AvSync.outputLabel] keys): decoded
     * by its channels, or each encoding sent untouched (DTS-HD and Atmos in E-AC-3 apart from their cores).
     */
    @OptIn(UnstableApi::class)
    fun outputOf(encoding: Int, channels: Int): String = when (encoding) {
        androidx.media3.common.C.ENCODING_AC3 -> "ac3"
        androidx.media3.common.C.ENCODING_E_AC3 -> "eac3"
        androidx.media3.common.C.ENCODING_E_AC3_JOC -> "eac3joc"
        androidx.media3.common.C.ENCODING_DOLBY_TRUEHD -> "truehd"
        androidx.media3.common.C.ENCODING_DTS -> "dts"
        androidx.media3.common.C.ENCODING_DTS_HD -> "dtshd"
        androidx.media3.common.C.ENCODING_DTS_UHD_P2 -> "dtsuhd"
        else -> dev.raven.core.playback.AvSync.pcm(channels)
    }

    /** The display's refresh rate as a key ([dev.raven.core.playback.AvSync.rateKey]), or null where it can't be read. */
    fun displayRate(context: Context): String? = runCatching {
        val display = context.getSystemService(android.hardware.display.DisplayManager::class.java)?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
        display?.refreshRate?.takeIf { it > 0 }?.let { dev.raven.core.playback.AvSync.rateKey(it) }
    }.getOrNull()

    /** A video format's range as a key: "dovi" for Dolby Vision, "hdr10" for PQ, "hlg", null for SDR (or not known yet). [baseLayer]: Dolby Vision decoded as the picture underneath it. */
    @OptIn(UnstableApi::class)
    fun rangeOf(format: androidx.media3.common.Format?, baseLayer: Boolean = false): String? = when {
        format == null -> null
        !baseLayer && format.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION -> "dovi"
        format.colorInfo?.colorTransfer == androidx.media3.common.C.COLOR_TRANSFER_ST2084 -> "hdr10"
        format.colorInfo?.colorTransfer == androidx.media3.common.C.COLOR_TRANSFER_HLG -> "hlg"
        else -> null
    }
}
