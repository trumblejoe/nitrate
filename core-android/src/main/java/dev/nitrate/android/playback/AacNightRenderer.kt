package dev.nitrate.android.playback

import android.content.Context
import android.media.MediaFormat
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

/**
 * Media3's audio renderer, asking Android's AAC decoder (Android 9 and later) to even out the
 * sound itself while night mode is on: modern AAC (as streaming services and broadcasters make it)
 * carries its own loudness and dynamic-range data, which the decoder applies far better than a
 * compressor guessing afterwards: a quieter target level, full compression of loud and quiet, and
 * on Android 11 and later its Night effect. AAC without that data is untouched by the decoder;
 * whether it had any is read from the decoder's output ([onLoudness]: true when it reported the
 * loudness it delivered), and night mode's own compressor steps back only then
 * ([NightModeAudioProcessor.decoderEvensOut]).
 */
@OptIn(UnstableApi::class)
class AacNightRenderer(
    context: Context, adapters: MediaCodecAdapter.Factory, selector: MediaCodecSelector, fallback: Boolean,
    handler: android.os.Handler, listener: AudioRendererEventListener, sink: AudioSink,
    private val nightOn: () -> Boolean,
    private val onLoudness: (Boolean) -> Unit,
) : MediaCodecAudioRenderer(context, adapters, selector, fallback, handler, listener, sink) {
    @Volatile private var asked = false

    override fun getMediaFormat(format: Format, codecMimeType: String, codecMaxInputSize: Int, codecOperatingRate: Float): MediaFormat {
        val mf = super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
        asked = Build.VERSION.SDK_INT >= 28 && codecMimeType == MimeTypes.AUDIO_AAC && nightOn()
        if (asked) {
            // -16 dB (64 quarter-dBs below full scale), as quiet listening wants; full boost of
            // quiet parts and cut of loud ones; heavy compression.
            mf.setInteger(MediaFormat.KEY_AAC_DRC_TARGET_REFERENCE_LEVEL, 64)
            mf.setInteger(MediaFormat.KEY_AAC_DRC_BOOST_FACTOR, 127)
            mf.setInteger(MediaFormat.KEY_AAC_DRC_ATTENUATION_FACTOR, 127)
            mf.setInteger(MediaFormat.KEY_AAC_DRC_HEAVY_COMPRESSION, 1)
            if (Build.VERSION.SDK_INT >= 30) mf.setInteger(MediaFormat.KEY_AAC_DRC_EFFECT_TYPE, NIGHT_EFFECT)
        }
        return mf
    }

    override fun onOutputFormatChanged(format: Format, mediaFormat: MediaFormat?) {
        super.onOutputFormatChanged(format, mediaFormat)
        if (!asked) { onLoudness(false); return }
        // The decoder says the loudness it delivered only when the stream carried loudness data.
        val delivered = Build.VERSION.SDK_INT >= 30 && mediaFormat != null && mediaFormat.containsKey(MediaFormat.KEY_AAC_DRC_OUTPUT_LOUDNESS) &&
            mediaFormat.getInteger(MediaFormat.KEY_AAC_DRC_OUTPUT_LOUDNESS) >= 0
        onLoudness(delivered)
    }

    companion object {
        /** MPEG-D DRC's "Night" effect type. */
        private const val NIGHT_EFFECT = 1

        /** Puts this renderer in place of the Media3 audio renderer a DefaultRenderersFactory just built into [out]. */
        fun replaceIn(
            out: java.util.ArrayList<Renderer>, context: Context, adapters: MediaCodecAdapter.Factory, selector: MediaCodecSelector,
            fallback: Boolean, handler: android.os.Handler, listener: AudioRendererEventListener, sink: AudioSink,
            nightOn: () -> Boolean, onLoudness: (Boolean) -> Unit,
        ) {
            val i = out.indexOfFirst { it is MediaCodecAudioRenderer && it !is AacNightRenderer }
            if (i >= 0) out[i] = AacNightRenderer(context, adapters, selector, fallback, handler, listener, sink, nightOn, onLoudness)
        }
    }
}
