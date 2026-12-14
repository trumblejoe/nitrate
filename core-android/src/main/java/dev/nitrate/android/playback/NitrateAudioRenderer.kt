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
 * Media3's audio renderer for the device's own sound decoders, asking them for two things Media3
 * leaves out.
 *
 * Every channel: Media3 asks decoders for all a file's channels ("max-output-channel-count") only
 * from Android 12; before it, some decoders (Fire OS's) fold surround down to stereo, and the LFE
 * and separate channels never reach the receiver. It's asked on every version here, and what the
 * decoder then gave is reported as it starts ([onDecoded]: its channel count), for the session to
 * hand a fold-down to Nitrate's decoder ([dev.nitrate.core.playback.DecoderChannels]).
 *
 * Night mode on AAC (Android 9 and later): Android's AAC decoder evens out the sound itself: modern AAC (as streaming services and broadcasters make it)
 * carries its own loudness and dynamic-range data, which the decoder applies far better than a
 * compressor guessing afterwards: a quieter target level, full compression of loud and quiet, and
 * on Android 11 and later its Night effect. AAC without that data is untouched by the decoder;
 * whether it had any is read from the decoder's output ([onLoudness]: true when it reported the
 * loudness it delivered), and night mode's own compressor steps back only then
 * ([NightModeAudioProcessor.decoderEvensOut]).
 */
@OptIn(UnstableApi::class)
class NitrateAudioRenderer(
    context: Context, adapters: MediaCodecAdapter.Factory, selector: MediaCodecSelector, fallback: Boolean,
    handler: android.os.Handler, listener: AudioRendererEventListener, sink: AudioSink,
    private val nightOn: () -> Boolean,
    private val onLoudness: (Boolean) -> Unit,
    private val onDecoded: (channels: Int, unusualMask: Int?) -> Unit,
) : MediaCodecAudioRenderer(context, adapters, selector, fallback, handler, listener, sink) {
    @Volatile private var asked = false

    override fun getMediaFormat(format: Format, codecMimeType: String, codecMaxInputSize: Int, codecOperatingRate: Float): MediaFormat {
        val mf = super.getMediaFormat(format, codecMimeType, codecMaxInputSize, codecOperatingRate)
        // Every channel the file has (Media3 asks this itself from Android 12).
        if (Build.VERSION.SDK_INT < 32 && format.channelCount > 2 && !mf.containsKey(MAX_OUTPUT_CHANNELS)) mf.setInteger(MAX_OUTPUT_CHANNELS, ALL_CHANNELS)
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
        val channels = mediaFormat?.takeIf { it.containsKey(MediaFormat.KEY_CHANNEL_COUNT) }?.getInteger(MediaFormat.KEY_CHANNEL_COUNT) ?: format.channelCount
        // Media3 places a decoder's channels in Android's usual order for their count; a decoder
        // that reports another layout (side for back surrounds, a missing LFE) is named in the log.
        val mask = mediaFormat?.takeIf { it.containsKey(MediaFormat.KEY_CHANNEL_MASK) }?.getInteger(MediaFormat.KEY_CHANNEL_MASK)?.takeIf { it != 0 }
        val usual = androidx.media3.common.util.Util.getAudioTrackChannelConfig(channels)
        if (channels > 0) onDecoded(channels, mask?.takeIf { usual != android.media.AudioFormat.CHANNEL_INVALID && it != usual })
        if (!asked) { onLoudness(false); return }
        // The decoder says the loudness it delivered only when the stream carried loudness data.
        val delivered = Build.VERSION.SDK_INT >= 30 && mediaFormat != null && mediaFormat.containsKey(MediaFormat.KEY_AAC_DRC_OUTPUT_LOUDNESS) &&
            mediaFormat.getInteger(MediaFormat.KEY_AAC_DRC_OUTPUT_LOUDNESS) >= 0
        onLoudness(delivered)
    }

    companion object {
        /** MediaFormat.KEY_MAX_OUTPUT_CHANNEL_COUNT, named in Android 12 but read by decoders before it. */
        private const val MAX_OUTPUT_CHANNELS = "max-output-channel-count"

        /** As many as there are, as Media3 asks. */
        private const val ALL_CHANNELS = 99

        /** MPEG-D DRC's "Night" effect type. */
        private const val NIGHT_EFFECT = 1

        /** Puts this renderer in place of the Media3 audio renderer a DefaultRenderersFactory just built into [out]. */
        fun replaceIn(
            out: java.util.ArrayList<Renderer>, context: Context, adapters: MediaCodecAdapter.Factory, selector: MediaCodecSelector,
            fallback: Boolean, handler: android.os.Handler, listener: AudioRendererEventListener, sink: AudioSink,
            nightOn: () -> Boolean, onLoudness: (Boolean) -> Unit, onDecoded: (channels: Int, unusualMask: Int?) -> Unit,
        ) {
            val i = out.indexOfFirst { it is MediaCodecAudioRenderer && it !is NitrateAudioRenderer }
            if (i >= 0) out[i] = NitrateAudioRenderer(context, adapters, selector, fallback, handler, listener, sink, nightOn, onLoudness, onDecoded)
        }
    }
}
