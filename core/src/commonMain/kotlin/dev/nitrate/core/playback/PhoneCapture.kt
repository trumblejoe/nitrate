package dev.nitrate.core.playback

import dev.nitrate.core.receiver.ReceiverSignals

/**
 * The phone's own capture while it watches the TV check ([PhoneWatch]), the parts every platform
 * shares (mobile-ui `platform/CheckWatcher`: Android's Camera2, AudioRecord and ML Kit, the
 * iPhone's AVFoundation and Vision): how the camera is set for each [WatchKind], a camera picture's
 * brightness grid, the camera's real rate, and the microphone's tone blocks. Pictures and sound stay
 * on the phone; only these numbers and the receiver display's words go on.
 */
object PhoneCapture {
    /** The fast camera's many pictures in a 16 × 9 grid; 32 × 18 otherwise. */
    fun gridFor(kind: WatchKind): Pair<Int, Int> = if (kind.fastCamera) 16 to 9 else 32 to 18

    /**
     * The exposure bias (EV) the camera settles with: under for the HDR highlights so the brighter
     * grey isn't out of range, a little under for reading the receiver's lit display, as metered
     * for the black steps (their dark settle grey already brings it up) and film motion.
     */
    fun exposureBias(kind: WatchKind): Float = when (kind) {
        WatchKind.HDR_PEAKS -> -1.5f
        WatchKind.SOUND -> -1.0f
        WatchKind.BLACK_STEPS, WatchKind.CADENCE -> 0f
    }

    /** The camera settles this long on its first pictures before its exposure and white balance are held. */
    const val SETTLE_MS = 1_500L

    /** ...and is held by this long after LOOK whatever (the picture clips hold their settle grey for 3 s). */
    const val HOLD_BY_MS = 2_200L

    /** Never held sooner than this after its first picture (a camera slow to open). */
    const val MIN_SETTLE_MS = 600L

    /** Pictures taken this soon after the hold are left out: the hold takes a few pictures to apply. */
    const val HOLD_APPLIES_MS = 200L

    /** The receiver's display is read at most this often (each read takes a moment on the phone). */
    const val READ_EVERY_MS = 300L

    /** A camera picture's typical width for reading the display (enough pixels a letter from across a room). */
    const val READ_WIDTH = 1920
    const val READ_HEIGHT = 1080

    /**
     * When to hold the camera's exposure, ms after LOOK: [SETTLE_MS] after its first picture
     * ([firstFrameMs], ms after LOOK), but by [HOLD_BY_MS], and never sooner than [MIN_SETTLE_MS]
     * after the first picture.
     */
    fun holdAtMs(firstFrameMs: Long): Long = maxOf(firstFrameMs + MIN_SETTLE_MS, minOf(firstFrameMs + SETTLE_MS, HOLD_BY_MS))

    /**
     * One camera picture as a brightness grid ([LightFrame]): the picture ([width] × [height]) cut
     * into [cols] × [rows] cells, each the mean of every [step]th pixel (across and down) of [luma]
     * (x, y → 0–255) inside it. The step shrinks where a cell would otherwise get no pixel.
     */
    inline fun grid(atNs: Long, width: Int, height: Int, cols: Int, rows: Int, step: Int = 4, luma: (x: Int, y: Int) -> Int): LightFrame {
        val s = step.coerceAtMost(minOf(width / cols, height / rows)).coerceAtLeast(1)
        val sums = LongArray(cols * rows)
        val counts = IntArray(cols * rows)
        var y = 0
        while (y < height) {
            val r = y * rows / height
            var x = 0
            while (x < width) {
                val i = r * cols + x * cols / width
                sums[i] += luma(x, y).toLong()
                counts[i]++
                x += s
            }
            y += s
        }
        return LightFrame(atNs, cols, rows, List(cols * rows) { i -> if (counts[i] == 0) 0 else ((sums[i] + counts[i] / 2) / counts[i]).toInt() })
    }

    /** The camera's pictures a second, from when they were taken (the middle gap between one and the next); null with fewer than two. */
    fun measuredFps(timesNs: List<Long>): Float? {
        val gaps = timesNs.sorted().zipWithNext { a, b -> b - a }.filter { it > 0 }.sorted()
        if (gaps.isEmpty()) return null
        return 1e9f / gaps[gaps.size / 2]
    }
}

/**
 * The microphone's sound in [PhoneWatch.TONE_BLOCK_MS] blocks at each of [hz] (Goertzel,
 * [PhoneWatch.listen]), from buffers of any length: what doesn't fill a block waits for the next
 * buffer. One thread adds; read [tones] once it's done.
 */
class ToneBlocks(private val rate: Int, private val hz: List<Int> = PhoneWatch.SOUND_TONES_HZ, blockMs: Int = PhoneWatch.TONE_BLOCK_MS) {
    private val block = (rate.toLong() * blockMs / 1000).toInt().coerceAtLeast(1)
    private val pending = FloatArray(block)
    private var filled = 0
    private var pendingNs = 0L
    private val out = hz.associateWith { mutableListOf<ToneSample>() }

    /** The latest block's loudness (RMS, 0–1), for "Hearing sound". */
    var loudness: Float = 0f
        private set

    /** Adds [count] samples of [samples] (−1..1, mono), the first heard at [firstNs]. */
    fun add(samples: FloatArray, count: Int = samples.size, firstNs: Long) {
        var i = 0
        while (i < count) {
            if (filled == 0) pendingNs = firstNs + i * 1_000_000_000L / rate
            val n = minOf(block - filled, count - i)
            samples.copyInto(pending, filled, i, i + n)
            filled += n
            i += n
            if (filled == block) {
                for (h in hz) {
                    val t = AvSync.toneSample(pendingNs, block, rate.toDouble(), h.toDouble()) { k -> pending[k].toDouble() }
                    out.getValue(h) += t
                    loudness = t.loudness
                }
                filled = 0
            }
        }
    }

    /** The tone levels so far, by frequency. */
    val tones: Map<Int, List<ToneSample>> get() = out.mapValues { it.value.toList() }
}

/**
 * The receiver display's reading over one sound clip, a few reads a second: which way up to read
 * next ([nextTurn], clockwise degrees: the turn that last found a format, else each quarter turn in
 * turn from [first], the phone being held any way round), and the line most reads agreed on ([line]).
 * One thread at a time.
 */
class DisplayReading(first: Int = 0) {
    private val turns = listOf(0, 90, 180, 270).map { ((first + it) % 360 + 360) % 360 }
    private var next = 0
    private var found: Int? = null
    private var misses = 0
    private val lines = mutableListOf<String>()

    /** How many times the display was read. */
    var reads: Int = 0
        private set

    /** The latest line naming a format, for the page while it watches. */
    var latest: String? = null
        private set

    fun nextTurn(): Int = found ?: turns[next++ % turns.size]

    /** What one read at [turn] recognised, line by line. */
    fun add(turn: Int, recognised: List<String>) {
        reads++
        val line = PhoneWatch.receiverLine(recognised)
        if (line != null) {
            lines += line
            latest = line
            found = turn
            misses = 0
        } else if (found == turn && ++misses >= MISSES) {
            // Turned round, or looking elsewhere: every way up again, from the next one round.
            found = null
            misses = 0
            next = turns.indexOf(turn) + 1
        }
    }

    /**
     * The line most reads agreed on: by the format each names (one misread letter is the same
     * format), the most read format, ties to the later; its latest line. Null when none named one.
     */
    val line: String?
        get() {
            if (lines.isEmpty()) return null
            val byFormat = lines.withIndex().groupBy { ReceiverSignals.formatOf(it.value) }
            val best = byFormat.entries.maxWith(compareBy({ it.value.size }, { it.value.last().index }))
            return best.value.last().value
        }

    private companion object {
        const val MISSES = 4
    }
}
