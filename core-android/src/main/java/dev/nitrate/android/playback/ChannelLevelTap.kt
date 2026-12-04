package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.nitrate.core.playback.ChannelPlacement
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10

/**
 * Listens to decoded sound on its way to the output, unchanged: each channel's level in each
 * [ChannelPlacement.SLOT_MS] of the clip, counted from its first sample, so the playback test can
 * tell whether a 5.1 walk's speakers came out of their own channels ([ChannelPlacement.judge]).
 * Passed-through (encoded) sound never reaches it. Cleared on [clear] and on every flush (a new clip).
 */
@OptIn(UnstableApi::class)
class ChannelLevelTap : BaseAudioProcessor() {
    @Volatile private var sums: Array<DoubleArray> = emptyArray()
    @Volatile private var counts: IntArray = IntArray(0)
    private var frames = 0L

    /** The channels of the sound it last heard (the decoder's output); 0: none yet. */
    @Volatile var channels: Int = 0
        private set
    private var rate = 0
    private var encoding = C.ENCODING_INVALID

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) return AudioProcessor.AudioFormat.NOT_SET
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        encoding = inputAudioFormat.encoding
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        val out = replaceOutputBuffer(size)
        val view = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val n = channels
        if (n > 0 && rate > 0) {
            val slotFrames = (rate * ChannelPlacement.SLOT_MS / 1000).coerceAtLeast(1)
            val bytes = if (encoding == C.ENCODING_PCM_FLOAT) 4 else 2
            while (view.remaining() >= n * bytes) {
                val slot = (frames / slotFrames).toInt()
                if (slot >= sums.size) grow(slot + 1, n)
                val row = sums[slot]
                for (c in 0 until n) {
                    val v = if (bytes == 4) view.float.toDouble() else view.short / 32768.0
                    row[c] += v * v
                }
                counts[slot]++
                frames++
            }
        }
        out.put(inputBuffer)
        out.flip()
    }

    private fun grow(size: Int, n: Int) {
        sums = Array(size) { i -> sums.getOrNull(i) ?: DoubleArray(n) }
        counts = IntArray(size) { i -> counts.getOrNull(i) ?: 0 }
    }

    /** Each slot's level per channel (dB, full scale), slots in order. */
    fun levels(): List<List<Double>> = sums.indices.map { s ->
        val count = counts[s].coerceAtLeast(1)
        sums[s].map { 10 * log10(it / count + 1e-12) }
    }

    /** Ready for the next clip. */
    fun clear() {
        sums = emptyArray()
        counts = IntArray(0)
        frames = 0
    }

    override fun onFlush() = clear()

    override fun onReset() {
        clear()
        channels = 0
    }
}
