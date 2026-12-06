package dev.nitrate.core.playback

import kotlin.math.abs

/**
 * What fansub guides ask of timing and placement, applied in memory to a plain text track's lines
 * in the smart looks (pure; the file is never changed):
 * - lines separated by a tiny gap are joined, so the text doesn't blink off and on ([LINK_GAP_MS]);
 * - no line flashes by too briefly to read ([MIN_MS]), never stretched into the next one;
 * - when two people talk at once, the line that starts second goes to the top rather than both
 *   stacking at the bottom ([OVERLAP_MS]);
 * - with the scene cuts known (the Companion reads them), lines start and end on a cut near them
 *   rather than a few frames off it ([SNAP_START_BEFORE_MS], [SNAP_END_BEFORE_MS], [SNAP_END_AFTER_MS]),
 *   are never held or joined across a cut, and never run on into a new shot.
 * Signs keep their own timing: they follow the picture.
 */
object FansubPractice {
    /** Gaps shorter than this between two lines are closed (the first runs on to the second). */
    const val LINK_GAP_MS = 500L

    /** The shortest a line stays on screen, as far as the next line allows. */
    const val MIN_MS = 800L

    /** Two lines on screen together for at least this long are two people talking at once. */
    const val OVERLAP_MS = 300L

    /** A line starting this soon after a cut starts on it (moved earlier). */
    const val SNAP_START_BEFORE_MS = 250L

    /** A line starting this soon before a cut starts on it (moved later: a few frames of the old shot). */
    const val SNAP_START_AFTER_MS = 150L

    /** A line ending this soon after a cut ends on it (no running on into the new shot). */
    const val SNAP_END_BEFORE_MS = 500L

    /** A line ending this soon before a cut is held to it (no blinking off just before the shot changes). */
    const val SNAP_END_AFTER_MS = 500L

    /**
     * [cues] retimed as fansubs time them: started and ended on nearby scene [cuts] (ms, in order),
     * brief lines held to [MIN_MS], small gaps closed, never across a cut; [kinds] say which are
     * signs (left alone: they follow the picture).
     */
    fun retime(cues: List<SmartCue>, kinds: List<LineKind>, cuts: List<Long> = emptyList()): List<SmartCue> {
        val out = cues.toMutableList()
        val flow = cues.indices.filter { kinds[it] != LineKind.SIGN }.sortedBy { cues[it].startMs }
        // A cut anywhere in a gap, its first moment included (a line ending on a cut isn't joined across it).
        fun cutBetween(from: Long, to: Long) = cuts.any { it in from until to }
        fun firstCutAfter(t: Long) = cuts.firstOrNull { it > t }

        // Starts and ends on cuts near them, keeping a line at least half a second long, never
        // moved into the line before or held into the one after.
        for ((n, i) in flow.withIndex()) {
            val cue = out[i]
            val previousEnd = flow.getOrNull(n - 1)?.let { cues[it].endMs } ?: Long.MIN_VALUE
            val nextStart = flow.getOrNull(n + 1)?.let { cues[it].startMs } ?: Long.MAX_VALUE
            var start = cue.startMs
            cuts.filter { it in (cue.startMs - SNAP_START_BEFORE_MS)..(cue.startMs + SNAP_START_AFTER_MS) && (it >= cue.startMs || it >= previousEnd) }
                .minByOrNull { abs(it - cue.startMs) }?.let { if (cue.endMs - it >= 500) start = it }
            var end = cue.endMs
            cuts.filter { it in (cue.endMs - SNAP_END_BEFORE_MS)..(cue.endMs + SNAP_END_AFTER_MS) && it - start >= 500 && (it <= cue.endMs || it <= nextStart) }
                .minByOrNull { abs(it - cue.endMs) }?.let { end = it }
            out[i] = cue.copy(startMs = start, endMs = end)
        }

        for ((n, i) in flow.withIndex()) {
            val cue = out[i]
            val next = flow.getOrNull(n + 1)?.let { out[it] }?.takeIf { it.startMs >= cue.startMs }
            var end = cue.endMs
            if (end - cue.startMs < MIN_MS) {
                end = cue.startMs + MIN_MS
                // Held only as far as the shot lasts.
                firstCutAfter(cue.endMs - 1)?.let { cut -> if (cut < end) end = cut }
            }
            if (next != null) {
                if (next.startMs > cue.endMs && next.startMs - cue.endMs < LINK_GAP_MS && !cutBetween(cue.endMs, next.startMs)) end = next.startMs
                // Held longer, a line still gives way to the next one.
                if (cue.endMs <= next.startMs) end = minOf(end, next.startMs)
            }
            // Never shorter than its time after snapping.
            out[i] = cue.copy(endMs = maxOf(end, cue.endMs))
        }
        return out
    }

    /**
     * Which of [cues] go to the top because someone else is already speaking at the bottom: a line
     * of [bottom] that starts while an earlier one is still on screen, for at least [OVERLAP_MS].
     */
    fun overlapping(cues: List<SmartCue>, bottom: (Int) -> Boolean): Set<Int> {
        val order = cues.indices.filter(bottom).sortedBy { cues[it].startMs }
        val top = mutableSetOf<Int>()
        for ((n, i) in order.withIndex()) {
            val cue = cues[i]
            val speaking = order.take(n).filter { it !in top }.any { j ->
                minOf(cues[j].endMs, cue.endMs) - maxOf(cues[j].startMs, cue.startMs) >= OVERLAP_MS
            }
            if (speaking) top += i
        }
        return top
    }
}
