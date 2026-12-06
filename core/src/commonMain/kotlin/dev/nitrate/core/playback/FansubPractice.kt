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
    /** The width lines are set in on a 1080-line picture (the picture less the side margins). */
    const val LINE_WIDTH = 1600

    /** A line set as one when it fits in this share of [capacity] (fansubs keep short lines whole). */
    const val ONE_LINE_SHARE = 0.85

    /**
     * How many characters fit on one line at the smart looks' size times [scale] (about half the
     * text's height a character, as in Noto Sans).
     */
    fun capacity(scale: Float): Int = (LINE_WIDTH / (SmartSubtitles.PLAY_RES_Y * SmartSubtitles.SMART_TEXT_SHARE * scale * 0.5)).toInt().coerceAtLeast(16)

    private val tag = Regex("""</?i>""", RegexOption.IGNORE_CASE)
    private fun visible(text: String) = text.replace(tag, "").length

    /**
     * [text] broken again, as fansub guides break lines, only where the file's breaks would read
     * badly at [capacity] characters a line: more than two lines, a line too long to fit (it would
     * wrap into a third), or two lines very unequal. Then it's one line when it fits, else two,
     * split where the halves are most even, preferring a break after punctuation or before a joining
     * word ("and", "but", "because"), the lower line the longer. Lines of two speakers ("- …") are
     * left as they are.
     */
    fun rebreak(text: String, capacity: Int): String {
        val lines = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty() || lines.any { it.replace(tag, "").startsWith("-") }) return text
        val lengths = lines.map(::visible)
        val bad = lines.size >= 3 || lengths.any { it > capacity } ||
            (lines.size == 2 && lengths.max() > capacity * 0.6 && lengths.max() > lengths.min() * 2.2)
        if (!bad) return text
        val words = lines.joinToString(" ").split(' ').filter { it.isNotEmpty() }
        val whole = words.joinToString(" ")
        if (visible(whole) <= capacity * ONE_LINE_SHARE || words.size < 2) return whole
        var best: Pair<Int, Double>? = null
        for (at in 1 until words.size) {
            val top = words.subList(0, at).joinToString(" ")
            val bottom = words.subList(at, words.size).joinToString(" ")
            val (t, b) = visible(top) to visible(bottom)
            var cost = abs(t - b).toDouble()
            if (t > capacity || b > capacity) cost += 1000.0
            // The lower line the longer (a pyramid), and natural places to break.
            if (t > b) cost += 3
            if (top.replace(tag, "").last() in ",.;:!?…") cost -= 8
            if (words[at].replace(tag, "").lowercase() in JOINING) cost -= 5
            if (best == null || cost < best.second) best = at to cost
        }
        val at = best!!.first
        return words.subList(0, at).joinToString(" ") + "\n" + words.subList(at, words.size).joinToString(" ")
    }

    /** Words a line reads well breaking before. */
    private val JOINING = setOf("and", "but", "or", "so", "because", "that", "which", "who", "when", "if", "while", "until", "before", "after", "to", "with", "for")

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
