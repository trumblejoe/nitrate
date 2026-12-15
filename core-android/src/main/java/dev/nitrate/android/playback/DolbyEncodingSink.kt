package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.google.common.collect.ImmutableList
import dev.nitrate.ffmpeg.Ac3Encoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Processed sound sent on as Dolby Digital ([dev.nitrate.core.playback.PlaybackSettings.processedAsDolby]):
 * while [wanted] says so, decoded sound is run through [processors] here (the same dialogue, night
 * mode and upmix the sink would run), encoded to AC-3 ([Ac3Encoder], 640 kbps for 5.1) and handed to
 * [sink] as a Dolby Digital stream to pass through. A soundbar or receiver then sees Dolby Digital
 * rather than PCM and applies its own surround and sound modes, which many leave off for PCM.
 *
 * Anything it can't encode (another sample rate, a channel count with no AC-3 layout, an output
 * that doesn't take Dolby Digital, a build without the encoder) goes on as PCM, as before.
 * 7.1 is folded into 5.1 (each side and back pair into the surround pair). [onEncoding] reports
 * each configuration: the channels encoded, or null when the sound goes on as it came.
 */
@OptIn(UnstableApi::class)
class DolbyEncodingSink(
    private val sink: AudioSink,
    private val processors: List<AudioProcessor>,
    private val wanted: () -> Boolean,
    private val onEncoding: (channels: Int?, bitrate: Int) -> Unit,
    /** Opens an encoder for (sample rate, channels, bits per second); FFmpeg's AC-3 encoder, or a fake in tests. */
    private val open: (Int, Int, Int) -> FrameEncoder? = { rate, channels, bits -> Ac3Encoder.open(rate, channels, bits)?.let(::Ac3Frames) },
) : ForwardingAudioSink(sink) {
    /** One AC-3 frame at a time: [frameSize] interleaved float samples per channel in, the frame's bytes out. */
    interface FrameEncoder {
        val channels: Int
        val frameSize: Int
        /** The frame's size in [out] (from 0), 0 for nothing yet, negative on failure. */
        fun encode(pcm: ByteBuffer, out: ByteBuffer): Int
        fun release()
    }

    private class Ac3Frames(private val e: Ac3Encoder) : FrameEncoder {
        override val channels get() = e.channels()
        override val frameSize get() = e.frameSize()
        override fun encode(pcm: ByteBuffer, out: ByteBuffer) = e.encode(pcm, out)
        override fun release() = e.release()
    }

    private var encoding = false
    private var pipeline: AudioProcessingPipeline? = null
    private var encoder: FrameEncoder? = null
    private var sampleRate = 48_000
    private var bitrate = 0
    /** Channels coming out of the processors (8 is folded to 6 on the way into the encoder). */
    private var inChannels = 2
    private var floatIn = true
    /** One frame's samples, interleaved, in [inChannels]. */
    private var block = FloatArray(0)
    private var filled = 0
    private var frameSize = 1536
    private var pcm: ByteBuffer = ByteBuffer.allocateDirect(0)
    private val packet: ByteBuffer = ByteBuffer.allocateDirect(Ac3Encoder.MAX_FRAME_BYTES).order(ByteOrder.nativeOrder())
    /** An encoded frame [sink] hasn't taken yet (the same buffer until it has, as AudioSink asks). */
    private var pending: ByteBuffer? = null
    private var pendingUs = 0L
    private var startUs = C.TIME_UNSET
    private var framesSent = 0L
    private var tailDone = false

    override fun configure(config: AudioSink.AudioSinkConfig) {
        stopEncoding()
        val format = config.format
        val channels = if (format.sampleMimeType == MimeTypes.AUDIO_RAW && config.outputChannelMapping == null &&
            format.sampleRate in RATES && (format.pcmEncoding == C.ENCODING_PCM_16BIT || format.pcmEncoding == C.ENCODING_PCM_FLOAT) && wanted()
        ) startEncoding(format) else null
        if (channels == null) {
            if (format.sampleMimeType == MimeTypes.AUDIO_RAW) onEncoding(null, 0)
            super.configure(config)
            return
        }
        val ac3 = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setChannelCount(channels).setSampleRate(sampleRate).build()
        val b = AudioSink.AudioSinkConfig.Builder(ac3).setTimeline(config.timeline)
        config.mediaPeriodId?.let { b.setMediaPeriodId(it) }
        super.configure(b.build())
        onEncoding(channels, bitrate)
    }

    /** Sets up the processors and the encoder for [format]: the channels encoded, or null (then nothing is kept). */
    private fun startEncoding(format: Format): Int? {
        val chain = AudioProcessingPipeline(ImmutableList.copyOf(processors))
        val out = runCatching { chain.configure(AudioProcessor.AudioFormat(format.sampleRate, format.channelCount, format.pcmEncoding)) }.getOrNull() ?: return null
        val channels = when (out.channelCount) { 1 -> 1; 2 -> 2; 6, 8 -> 6; else -> return null }
        val ac3 = Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AC3).setChannelCount(channels).setSampleRate(out.sampleRate).build()
        if (sink.getFormatSupport(ac3) != AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY) return null
        val rate = if (channels >= 6) 640_000 else 448_000
        val enc = open(out.sampleRate, channels, rate) ?: return null
        chain.flush()
        pipeline = chain
        encoder = enc
        sampleRate = out.sampleRate
        bitrate = rate
        inChannels = out.channelCount
        floatIn = out.encoding == C.ENCODING_PCM_FLOAT
        frameSize = enc.frameSize
        block = FloatArray(frameSize * inChannels)
        pcm = ByteBuffer.allocateDirect(frameSize * channels * 4).order(ByteOrder.nativeOrder())
        restart()
        encoding = true
        return channels
    }

    private fun restart() {
        filled = 0
        pending = null
        startUs = C.TIME_UNSET
        framesSent = 0
        tailDone = false
    }

    private fun stopEncoding() {
        encoding = false
        encoder?.release()
        encoder = null
        pipeline = null
        pending = null
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (!encoding) return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
        val chain = pipeline ?: return true
        if (startUs == C.TIME_UNSET) startUs = presentationTimeUs
        while (true) {
            if (!sendPending()) return false
            if (!chain.isOperational) {
                if (!buffer.hasRemaining()) return true
                fill(buffer)
                continue
            }
            val out = chain.output
            if (out.hasRemaining()) {
                fill(out)
                continue
            }
            if (!buffer.hasRemaining()) return true
            val before = buffer.remaining()
            chain.queueInput(buffer)
            if (buffer.remaining() == before && !chain.output.hasRemaining()) return false
        }
    }

    /** Takes samples from [from] into the frame being gathered, encoding it once full. */
    private fun fill(from: ByteBuffer) {
        val src = from.order(ByteOrder.nativeOrder())
        val bytes = if (floatIn) 4 else 2
        while (filled < block.size && src.remaining() >= bytes) {
            block[filled++] = if (floatIn) src.float else src.short / 32768f
        }
        // Less than a whole sample left over: it can't be used, so it's skipped.
        if (src.remaining() in 1 until bytes) src.position(src.limit())
        if (filled == block.size) encodeBlock()
    }

    private fun encodeBlock() {
        val frames = filled / inChannels
        filled = 0
        // No encoder (it couldn't be opened again after a seek): the frame is dropped, so silence rather than a stall.
        val enc = encoder ?: return
        pcm.clear()
        for (i in 0 until frameSize) {
            val at = i * inChannels
            if (i >= frames) {
                repeat(enc.channels) { pcm.putFloat(0f) }
                continue
            }
            if (inChannels == 8) {
                // 7.1 (FL FR FC LFE BL BR SL SR) folded into 5.1: each surround side takes its side and back speakers.
                for (c in 0 until 4) pcm.putFloat(block[at + c])
                pcm.putFloat((block[at + 4] + block[at + 6]) * FOLD)
                pcm.putFloat((block[at + 5] + block[at + 7]) * FOLD)
            } else {
                for (c in 0 until inChannels) pcm.putFloat(block[at + c])
            }
        }
        pcm.flip()
        val size = enc.encode(pcm, packet)
        val time = startUs + framesSent * 1_000_000L / sampleRate
        framesSent += frameSize
        if (size <= 0) return
        packet.position(0)
        packet.limit(size)
        pending = packet
        pendingUs = time
    }

    private fun sendPending(): Boolean {
        val p = pending ?: return true
        if (!super.handleBuffer(p, pendingUs, 1)) return false
        pending = null
        return true
    }

    override fun playToEndOfStream() {
        if (encoding && !tailDone) {
            val chain = pipeline
            if (chain != null && chain.isOperational) chain.queueEndOfStream()
            while (true) {
                if (!sendPending()) return
                val out = chain?.takeIf { it.isOperational }?.output
                if (out == null || !out.hasRemaining()) break
                fill(out)
            }
            if (filled > 0) encodeBlock()
            if (!sendPending()) return
            tailDone = true
        }
        super.playToEndOfStream()
    }

    override fun isEnded(): Boolean = super.isEnded() && (!encoding || pending == null)

    override fun hasPendingData(): Boolean = super.hasPendingData() || (encoding && (pending != null || filled > 0))

    override fun flush() {
        super.flush()
        if (!encoding) return
        pipeline?.flush()
        // The encoder keeps the last samples for the next frame: started afresh after a seek.
        val enc = encoder
        val reopened = enc?.let { open(sampleRate, it.channels, bitrate) }
        enc?.release()
        encoder = reopened
        restart()
    }

    override fun reset() {
        super.reset()
        stopEncoding()
    }

    override fun release() {
        super.release()
        stopEncoding()
    }

    private companion object {
        val RATES = setOf(32_000, 44_100, 48_000)
        /** Two speakers folded into one: -3 dB each, so the pair keeps its loudness. */
        const val FOLD = 0.70710677f
    }
}
