package dev.raven.android.playback

import android.content.Context
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.ColorInfo
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.video.MediaCodecVideoRenderer
import androidx.media3.exoplayer.video.VideoRendererEventListener
import dev.raven.core.playback.ToneMapping

/**
 * Media3's video renderer, asking the decoder for SDR pictures when the screen can't show the HDR
 * it's given ([ToneMapping]): Android 12's `KEY_COLOR_TRANSFER_REQUEST`. Decoders that can (often
 * the same hardware that decodes) tone-map at no cost; others ignore it. Which happened is read from
 * the decoder's output format and told through [onToneMapped] (true: SDR came out).
 *
 * It also keeps to the Dolby Vision choice ([dolbyVision]): Media3 plays the HDR10, HLG or SDR
 * picture underneath only when the display doesn't report Dolby Vision, so where it's off in
 * Formats the same plain decoder is taken here. What the decoder was opened as is told through
 * [onCodec]: a Dolby Vision file opened as plain HEVC (or AV1, H.264) isn't shown as Dolby Vision.
 */
@OptIn(UnstableApi::class)
class ToneMappingVideoRenderer(
    builder: Builder,
    /** Whether the screen can't show this video's HDR, so SDR should be asked for. */
    private val wantSdr: (ToneMapping.Transfer) -> Boolean,
    private val onToneMapped: (Boolean) -> Unit,
    /** Whether Dolby Vision may play as Dolby Vision. */
    private val dolbyVision: () -> Boolean = { true },
    /** The kind of decoder opened (a MIME type), as each is. */
    private val onCodec: (String) -> Unit = {},
) : MediaCodecVideoRenderer(builder) {
    @Volatile private var asked = false

    override fun getDecoderInfos(mediaCodecSelector: MediaCodecSelector, format: Format, requiresSecureDecoder: Boolean): List<MediaCodecInfo> =
        baseLayerDecoders(mediaCodecSelector, format, requiresSecureDecoder, dolbyVision).ifEmpty { super.getDecoderInfos(mediaCodecSelector, format, requiresSecureDecoder) }

    override fun getMediaFormat(
        format: Format, codecMimeType: String, codecMaxValues: CodecMaxValues, codecOperatingRate: Float,
        deviceNeedsNoPostProcessWorkaround: Boolean, tunnelingAudioSessionId: Int,
    ): MediaFormat {
        val mf = super.getMediaFormat(format, codecMimeType, codecMaxValues, codecOperatingRate, deviceNeedsNoPostProcessWorkaround, tunnelingAudioSessionId)
        onCodec(codecMimeType)
        val transfer = transferOf(format.colorInfo)
        asked = Build.VERSION.SDK_INT >= 31 && transfer != null && wantSdr(transfer)
        if (asked) mf.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
        return mf
    }

    override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
        super.onOutputFormatChanged(format, mediaFormat)
        if (!asked || mediaFormat == null || Build.VERSION.SDK_INT < 31) return
        // The decoder says what its pictures are; without the key it kept the input's (HDR).
        val out = if (mediaFormat.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) mediaFormat.getInteger(MediaFormat.KEY_COLOR_TRANSFER) else null
        onToneMapped(out == MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
    }

    companion object {
        /** The plain decoders for the picture under Dolby Vision, where it's off; none otherwise, or where there's nothing underneath (profile 5). */
        fun baseLayerDecoders(selector: MediaCodecSelector, format: Format, secure: Boolean, dolbyVision: () -> Boolean): List<MediaCodecInfo> =
            if (format.sampleMimeType != MimeTypes.VIDEO_DOLBY_VISION || dolbyVision()) emptyList()
            else MediaCodecUtil.getAlternativeDecoderInfos(selector, format, secure, /* requiresTunnelingDecoder= */ false)

        /** PQ or HLG, from the stream's colour; null for SDR. */
        fun transferOf(c: ColorInfo?): ToneMapping.Transfer? = when (c?.colorTransfer) {
            androidx.media3.common.C.COLOR_TRANSFER_ST2084 -> ToneMapping.Transfer.PQ
            androidx.media3.common.C.COLOR_TRANSFER_HLG -> ToneMapping.Transfer.HLG
            else -> null
        }

        /**
         * Puts this renderer in place of the Media3 video renderer a [androidx.media3.exoplayer.DefaultRenderersFactory]
         * just built into [out], set up the way that factory sets up its own.
         */
        fun replaceIn(
            out: java.util.ArrayList<Renderer>, context: Context, adapters: MediaCodecAdapter.Factory, selector: MediaCodecSelector,
            fallback: Boolean, handler: android.os.Handler, listener: VideoRendererEventListener, joiningMs: Long,
            wantSdr: (ToneMapping.Transfer) -> Boolean, onToneMapped: (Boolean) -> Unit,
            dolbyVision: () -> Boolean = { true }, onCodec: (String) -> Unit = {},
        ) {
            val i = out.indexOfFirst { it is MediaCodecVideoRenderer && it !is ToneMappingVideoRenderer }
            if (i < 0) return
            val builder = Builder(context)
                .setCodecAdapterFactory(adapters)
                .setMediaCodecSelector(selector)
                .setAllowedJoiningTimeMs(joiningMs)
                .setEnableDecoderFallback(fallback)
                .setEventHandler(handler)
                .setEventListener(listener)
                .setMaxDroppedFramesToNotify(50)
            out[i] = ToneMappingVideoRenderer(builder, wantSdr, onToneMapped, dolbyVision, onCodec)
        }
    }
}
