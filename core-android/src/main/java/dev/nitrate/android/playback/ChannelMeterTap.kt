package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import dev.nitrate.core.playback.ChannelLevel
import dev.nitrate.core.playback.ChannelMeters
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10

/**
 * Listens to decoded sound on its way out, unchanged, for the player's channel meters: last among
 * the sink's processors, so it hears what the speakers get. Measures only while [listening] (the
 * player's Info is open).
 *
 * Sound is processed well before it's heard (the output's buffer), so each block is kept under its
 * own time on the sink's clock ([arriving]) and read back by what's being heard ([heard]).
 * Processing and the clock run on the playback thread, [levels] on any.
 */
@OptIn(UnstableApi::class)
class ChannelMeterTap(private val now: () -> Long = android.os.SystemClock::elapsedRealtime) : BaseAudioProcessor() {
    private class Block(val startUs: Long, val endUs: Long, val meanSquare: DoubleArray, val peak: DoubleArray)

    @Volatile var listening: Boolean = false
        set(value) {
            field = value
            if (!value) clear()
        }

    private val lock = Any()
    private val blocks = ArrayDeque<Block>()
    private var heardUs = C.TIME_UNSET
    private var heardAtMs = 0L

    // The block being gathered (playback thread only).
    private var channels = 0
    private var rate = 0
    private var float = false
    private var arrivingUs = C.TIME_UNSET
    private var anchorUs = C.TIME_UNSET
    private var framesSinceAnchor = 0L
    private var frames = 0
    private var sums = DoubleArray(0)
    private var peaks = DoubleArray(0)

    /** The time of the sound about to be processed, as the sink is handed it. */
    fun arriving(presentationTimeUs: Long) {
        if (presentationTimeUs == arrivingUs) return
        arrivingUs = presentationTimeUs
        // Carries straight on from the last buffer (their times are rounded): counted on, so blocks stay whole.
        val expectedUs = if (anchorUs == C.TIME_UNSET) return else anchorUs + framesSinceAnchor * 1_000_000 / rate
        if (abs(presentationTimeUs - expectedUs) > JUMP_US) {
            finishBlock()
            anchorUs = C.TIME_UNSET
        }
    }

    /** What the output says is being heard now, on the same clock. */
    fun heard(positionUs: Long) {
        if (!listening) return
        synchronized(lock) {
            // The clock is asked often even while paused: only movement counts as being heard.
            if (positionUs != heardUs) {
                heardUs = positionUs
                heardAtMs = now()
            }
            while (blocks.isNotEmpty() && blocks.first().endUs < positionUs - KEEP_US) blocks.removeFirst()
        }
    }

    /**
     * Each channel's level now, in Android's channel order; null while there's nothing to measure
     * (sound sent untouched, or nothing heard yet). Silent while paused.
     */
    fun levels(): List<ChannelLevel>? = synchronized(lock) {
        if (heardUs == C.TIME_UNSET) return null
        val since = now() - heardAtMs
        val at = heardUs + since.coerceAtMost(STILL_MS) * 1000
        val block = blocks.lastOrNull { it.startUs <= at } ?: return null
        val n = block.peak.size
        if (since > STILL_MS) return List(n) { ChannelLevel(SILENT_DB, SILENT_DB) }
        if (block.endUs < at - LATE_US) return null
        val peak = DoubleArray(n)
        for (b in blocks) if (b.peak.size == n && b.startUs <= at && b.endUs >= at - ChannelMeters.PEAK_HOLD_MS * 1000) {
            for (c in 0 until n) peak[c] = maxOf(peak[c], b.peak[c])
        }
        List(n) { c -> ChannelLevel(10 * log10(block.meanSquare[c] + 1e-12), 20 * log10(peak[c] + 1e-6)) }
    }

    /** Nothing measured so far counts: a seek, or sound that now goes out untouched. */
    fun clear() = synchronized(lock) {
        blocks.clear()
        heardUs = C.TIME_UNSET
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat =
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT) AudioProcessor.AudioFormat.NOT_SET
        else inputAudioFormat

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        if (listening && channels > 0 && arrivingUs != C.TIME_UNSET) measure(inputBuffer.duplicate().order(ByteOrder.nativeOrder()))
        val out = replaceOutputBuffer(size)
        out.put(inputBuffer)
        out.flip()
    }

    private fun measure(view: ByteBuffer) {
        if (anchorUs == C.TIME_UNSET) {
            anchorUs = arrivingUs
            framesSinceAnchor = 0
        }
        val blockFrames = (rate * BLOCK_MS / 1000).coerceAtLeast(1)
        val frameBytes = channels * if (float) 4 else 2
        while (view.remaining() >= frameBytes) {
            for (c in 0 until channels) {
                val v = if (float) view.float.toDouble() else view.short / 32768.0
                sums[c] += v * v
                val a = abs(v)
                if (a > peaks[c]) peaks[c] = a
            }
            framesSinceAnchor++
            if (++frames >= blockFrames) finishBlock()
        }
    }

    private fun finishBlock() {
        if (frames == 0) return
        val end = anchorUs + framesSinceAnchor * 1_000_000 / rate
        val count = frames
        val block = Block(end - count * 1_000_000L / rate, end, DoubleArray(channels) { sums[it] / count }, peaks.copyOf())
        synchronized(lock) {
            blocks.addLast(block)
            while (blocks.size > MAX_BLOCKS) blocks.removeFirst()
        }
        frames = 0
        sums.fill(0.0)
        peaks.fill(0.0)
    }

    // The format takes effect at a flush (a new title, a seek, the sound set up again). What was
    // measured stays: the title before may still be sounding. A seek clears it ([clear], from the sink).
    override fun onFlush() {
        channels = inputAudioFormat.channelCount.coerceAtLeast(0)
        rate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        float = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        sums = DoubleArray(channels)
        peaks = DoubleArray(channels)
        frames = 0
        anchorUs = C.TIME_UNSET
    }

    override fun onReset() {
        channels = 0
        arrivingUs = C.TIME_UNSET
        clear()
    }

    private companion object {
        const val BLOCK_MS = 50
        /** A buffer this far from where the last one ended starts a new count. */
        const val JUMP_US = 50_000L
        /** Heard blocks kept for the peaks' marks. */
        const val KEEP_US = 2_000_000L
        /** A bound on what's kept (30 s), whatever the output buffers. */
        const val MAX_BLOCKS = 600
        /** The output's clock still for this long: paused or waiting. */
        const val STILL_MS = 300L
        /** What was measured is older than this against what's heard: it isn't what's playing. */
        const val LATE_US = 1_000_000L
        const val SILENT_DB = -120.0
    }
}
