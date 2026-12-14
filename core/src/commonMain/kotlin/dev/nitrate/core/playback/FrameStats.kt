package dev.nitrate.core.playback

/**
 * Where one frame's time went, in milliseconds, as Android's frame metrics split it: [waiting] for
 * the main thread to start it, [input] handling, [composing] (Compose's recomposition and
 * animations run in this part), [layout] and measuring, [drawing] (recording what to draw), the
 * [renderThread] handing it to the graphics chip (sync, commands and swapping buffers: this grows
 * when the chip falls behind), and the chip's own time ([gpu], Android 12 and later only).
 */
data class FramePhases(
    val waiting: Double = 0.0,
    val input: Double = 0.0,
    val composing: Double = 0.0,
    val layout: Double = 0.0,
    val drawing: Double = 0.0,
    val renderThread: Double = 0.0,
    val gpu: Double? = null,
) {
    /** "waiting 2 ms, input 0 ms, composing and animations 20 ms, …" (reports are English). */
    fun describe(): String = listOfNotNull(
        "waiting ${waiting.toInt()} ms",
        "input ${input.toInt()} ms",
        "composing and animations ${composing.toInt()} ms",
        "layout ${layout.toInt()} ms",
        "drawing ${drawing.toInt()} ms",
        "render thread ${renderThread.toInt()} ms",
        gpu?.let { "graphics chip ${it.toInt()} ms" },
    ).joinToString(", ")

    companion object {
        /** Each part's median across [all]: a typical frame of them. */
        fun typical(all: Collection<FramePhases>): FramePhases? {
            if (all.isEmpty()) return null
            fun med(f: (FramePhases) -> Double) = all.map(f).sorted().let { it[it.size / 2] }
            val gpus = all.mapNotNull { it.gpu }
            return FramePhases(
                med { it.waiting }, med { it.input }, med { it.composing }, med { it.layout }, med { it.drawing }, med { it.renderThread },
                gpus.takeIf { it.isNotEmpty() }?.sorted()?.let { it[it.size / 2] },
            )
        }
    }
}

/**
 * How smoothly a screen drew, by what was showing (a page, or in the player what was open): each
 * frame's time against the screen's refresh, for the reports. A frame slower than one refresh is
 * late (a hitch), except a frame drawn by itself (an effect's), which is late only when slower than
 * its own pace: the effects change about 30 times a second, so a frame they draw has until the next
 * one is due, not one refresh. Over [SLOW_MS] is a lag someone notices on a key press. Where the frame's parts
 * are known ([FramePhases]), the report says where late frames' time typically went and where the
 * worst one's did, so a slow page shows whether the app's own work or the graphics chip is behind.
 * Frames drawn with no key pressed for a second are counted apart: something drawing by itself
 * (an effect, a backdrop, a clock) rather than in answer to the remote. Feed it from one thread.
 */
class FrameStats(private val prefix: String = "With") {
    private class Tally {
        var frames = 0
        var late = 0
        var slow = 0
        var worstMs = 0.0
        var worstPhases: FramePhases? = null
        var refreshMs = 0.0
        var unprompted = 0
        var unpromptedLate = 0
        var paced = 0
        // The most recent frames' times (for a typical one), at most [KEPT].
        val recent = ArrayDeque<Double>()
        // The most recent late frames' parts, at most [KEPT].
        val latePhases = ArrayDeque<FramePhases>()
    }

    private val tallies = linkedMapOf<String, Tally>()
    private var lastVsyncMs: Double? = null

    /**
     * One frame drawn in [durationMs] while [what] was showing, the screen refreshing every
     * [refreshMs]; [phases] where its time went, when known; [unprompted] when no key had been
     * pressed for a second; [vsyncMs] when it was meant to start (any steady clock), so a frame drawn
     * by itself is judged against the time since the frame before it (at least one refresh, at most [SLOW_MS]).
     */
    fun record(what: String, durationMs: Double, refreshMs: Double, phases: FramePhases? = null, unprompted: Boolean = false, vsyncMs: Double? = null) {
        val t = tallies.getOrPut(what) { Tally() }
        t.frames++
        val gap = vsyncMs?.let { now -> lastVsyncMs?.let { now - it } }
        if (vsyncMs != null) lastVsyncMs = vsyncMs
        val pace = if (unprompted && gap != null && gap > refreshMs * 1.5) gap.coerceAtMost(SLOW_MS).also { t.paced++ } else refreshMs
        val late = durationMs > pace
        if (late) t.late++
        if (durationMs > SLOW_MS) t.slow++
        if (durationMs > t.worstMs) { t.worstMs = durationMs; t.worstPhases = phases }
        if (unprompted) { t.unprompted++; if (late) t.unpromptedLate++ }
        t.refreshMs = refreshMs
        t.recent.addLast(durationMs)
        if (t.recent.size > KEPT) t.recent.removeFirst()
        if (late && phases != null) {
            t.latePhases.addLast(phases)
            if (t.latePhases.size > KEPT) t.latePhases.removeFirst()
        }
    }

    /**
     * "With More open: 412 frames, 37 late (over one refresh, 41.7 ms), 5 over 100 ms, typical 23 ms,
     * worst 260 ms", then, where known, the late frames' typical parts, the worst frame's parts and
     * the frames drawn with no key pressed.
     */
    fun lines(): List<String> = tallies.map { (what, t) ->
        val typical = t.recent.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }
        buildString {
            append("$prefix $what: ${t.frames} frames, ${t.late} late (over one refresh, ${one(t.refreshMs)} ms${if (t.paced > 0) ", or an effect's frame over its own pace" else ""}), ${t.slow} over ${SLOW_MS.toInt()} ms, ")
            append("typical ${typical.toInt()} ms, worst ${t.worstMs.toInt()} ms")
            FramePhases.typical(t.latePhases)?.let { append("; late frames typically: ${it.describe()}") }
            t.worstPhases?.let { append("; worst frame: ${it.describe()}") }
            if (t.unprompted > 0) append("; ${t.unprompted} drawn with no key pressed for a second (${t.unpromptedLate} late)")
        }
    }

    private fun one(ms: Double) = ((ms * 10).toLong() / 10.0).toString()

    companion object {
        const val SLOW_MS = 100.0
        const val KEPT = 600
        /** No key for this long: a frame drawn now was drawn by itself. */
        const val UNPROMPTED_MS = 1_000L
    }
}
