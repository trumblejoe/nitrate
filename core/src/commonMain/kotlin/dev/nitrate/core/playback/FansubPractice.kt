package dev.nitrate.core.playback

/**
 * What fansub guides ask of timing and placement, applied in memory to a plain text track's lines
 * in the smart looks (pure; the file is never changed):
 * - lines separated by a tiny gap are joined, so the text doesn't blink off and on ([LINK_GAP_MS]);
 * - no line flashes by too briefly to read ([MIN_MS]), never stretched into the next one;
 * - when two people talk at once, the line that starts second goes to the top rather than both
 *   stacking at the bottom ([OVERLAP_MS]).
 * Signs keep their own timing: they follow the picture.
 */
object FansubPractice {
    /** Gaps shorter than this between two lines are closed (the first runs on to the second). */
    const val LINK_GAP_MS = 500L

    /** The shortest a line stays on screen, as far as the next line allows. */
    const val MIN_MS = 800L

    /** Two lines on screen together for at least this long are two people talking at once. */
    const val OVERLAP_MS = 300L

    /** [cues] retimed: brief lines held to [MIN_MS] and small gaps closed; [kinds] say which are signs (left alone). */
    fun retime(cues: List<SmartCue>, kinds: List<LineKind>): List<SmartCue> {
        val out = cues.toMutableList()
        val flow = cues.indices.filter { kinds[it] != LineKind.SIGN }.sortedBy { cues[it].startMs }
        for ((n, i) in flow.withIndex()) {
            val cue = out[i]
            val next = flow.getOrNull(n + 1)?.let { out[it] }?.takeIf { it.startMs >= cue.startMs }
            var end = cue.endMs
            if (end - cue.startMs < MIN_MS) end = cue.startMs + MIN_MS
            if (next != null) {
                if (next.startMs > cue.endMs && next.startMs - cue.endMs < LINK_GAP_MS) end = next.startMs
                // Held longer, a brief line still gives way to the next one.
                if (cue.endMs <= next.startMs) end = minOf(end, next.startMs)
            }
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
