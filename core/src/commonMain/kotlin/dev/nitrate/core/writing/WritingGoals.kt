package dev.nitrate.core.writing

import kotlinx.serialization.Serializable

/** What a daily writing goal counts. */
@Serializable
enum class GoalUnit { WORDS, PAGES }

/** What one writer wrote on one day ("2026-12-21"): words added (less those removed) and page lines. */
@Serializable
data class WritingDay(val day: String, val words: Int = 0, val lines: Int = 0) {
    /** Pages written, from page lines (54 to a page). */
    val pages: Double get() = lines / ScreenplayPdf.LINES_PER_PAGE.toDouble()

    fun amount(unit: GoalUnit): Double = when (unit) {
        GoalUnit.WORDS -> words.toDouble()
        GoalUnit.PAGES -> pages
    }

    operator fun plus(w: Written) = copy(words = words + w.words, lines = lines + w.lines)
}

/** The daily writing goal: [goal] [unit]s a day, 0 for none. Synced, so it's the same on every device. */
@Serializable
data class WritingGoal(val goal: Int = 0, val unit: GoalUnit = GoalUnit.WORDS)

/** What one change wrote: words and page lines, either less than zero when text went. */
data class Written(val words: Int, val lines: Int) {
    val isEmpty get() = words == 0 && lines == 0
    operator fun plus(o: Written) = Written(words + o.words, lines + o.lines)

    companion object {
        val NONE = Written(0, 0)
    }
}

/**
 * Daily writing goals: what the writer typed (not others' changes in a shared script, nor scenes
 * moved or versions restored) is counted as it's typed, from only the lines a change touched, so
 * it costs nothing on a long script. Pages are counted in page lines, the way the PDF lays out
 * each element (dialogue wraps at 35 characters, action at 61).
 */
object WritingGoals {
    /** Lines of context read either side of a change, for what kind of line each one is. */
    private const val CONTEXT = 3

    /** What changing [before] into [after] wrote. */
    fun measure(before: String, after: String): Written {
        if (before == after) return Written.NONE
        var prefix = 0
        val max = minOf(before.length, after.length)
        while (prefix < max && before[prefix] == after[prefix]) prefix++
        var suffix = 0
        while (suffix < max - prefix && before[before.length - 1 - suffix] == after[after.length - 1 - suffix]) suffix++
        // Whole lines around the change, the same stretch in both.
        val start = before.lastIndexOf('\n', prefix - 1) + 1
        val endBefore = before.indexOf('\n', before.length - suffix).let { if (it < 0) before.length else it }
        val endAfter = after.indexOf('\n', after.length - suffix).let { if (it < 0) after.length else it }
        return measureLines(before, start, endBefore) .let { b -> measureLines(after, start, endAfter).let { a -> Written(a.words - b.words, a.lines - b.lines) } }
    }

    /** Words and page lines of the lines from [from] to [to] in [text], read with a few lines around them. */
    private fun measureLines(text: String, from: Int, to: Int): Written {
        var ctxStart = from
        repeat(CONTEXT) { if (ctxStart > 0) ctxStart = text.lastIndexOf('\n', ctxStart - 2) + 1 }
        var ctxEnd = to
        repeat(CONTEXT) { if (ctxEnd < text.length) ctxEnd = text.indexOf('\n', ctxEnd + 1).let { if (it < 0) text.length else it } }
        // A stretch from the middle of a script must not be read as a title page.
        val lead = if (ctxStart > 0) "\n" else ""
        val window = lead + text.substring(ctxStart, ctxEnd)
        val elements = Fountain.classify(window)
        val lines = window.split('\n')
        val firstLine = lead.length + text.substring(ctxStart, from).count { it == '\n' }
        val lineCount = text.substring(from, to).count { it == '\n' } + 1
        var words = 0
        var printed = 0
        for (i in firstLine until minOf(lines.size, firstLine + lineCount)) {
            val e = elements[i]
            printed += Fountain.printedLines(e, lines[i])
            if (e !in UNPRINTED) words += Fountain.wordCount(lines[i])
        }
        return Written(words, printed)
    }

    private val UNPRINTED = setOf(Element.TITLE_PAGE, Element.NOTE, Element.BONEYARD, Element.SECTION, Element.SYNOPSIS)

    /** Days in a row, up to [today], on which [goal] was met (today counts once met; until then the run up to yesterday). */
    fun streak(days: List<WritingDay>, goal: Int, unit: GoalUnit, today: String): Int {
        if (goal <= 0) return 0
        val met = days.filter { it.amount(unit) >= goal }.map { it.day }.toSet()
        var day = if (today in met) today else previousDay(today)
        var n = 0
        while (day in met) { n++; day = previousDay(day) }
        return n
    }

    /** Days counted on several devices, added together day by day, oldest first. */
    fun combine(lists: List<List<WritingDay>>): List<WritingDay> =
        lists.flatten().groupBy { it.day }.map { (day, ds) -> WritingDay(day, ds.sumOf { it.words }, ds.sumOf { it.lines }) }.sortedBy { it.day }

    /** The [count] days up to [today], oldest first, with what was written on each. */
    fun lastDays(days: List<WritingDay>, today: String, count: Int): List<WritingDay> {
        val byDay = days.associateBy { it.day }
        val out = ArrayList<WritingDay>(count)
        var day = today
        repeat(count) { out += byDay[day] ?: WritingDay(day); day = previousDay(day) }
        return out.reversed()
    }

    /** The day a moment falls on, from local time in ms since the epoch: "2026-12-21". */
    fun dayOf(localMs: Long): String = dev.nitrate.core.family.ChildDay.dayOf(localMs, 0)

    /** The day before "2026-12-21". */
    fun previousDay(day: String): String {
        val p = day.split('-').mapNotNull { it.toIntOrNull() }
        if (p.size != 3) return day
        return dayOf((daysFromCivil(p[0], p[1], p[2]) - 1) * 86_400_000L)
    }

    /** Noon UTC on "2026-12-21", in ms: a moment that reads as that day in every time zone, for writing the date the user's way. */
    fun noonOf(day: String): Long? {
        val p = day.split('-').mapNotNull { it.toIntOrNull() }
        if (p.size != 3) return null
        return daysFromCivil(p[0], p[1], p[2]) * 86_400_000L + 12 * 3_600_000L
    }

    /** The day of the week of "2026-12-21" (0 = Sunday), for labelling a week of writing. */
    fun weekday(day: String): Int {
        val p = day.split('-').mapNotNull { it.toIntOrNull() }
        if (p.size != 3) return 0
        return (daysFromCivil(p[0], p[1], p[2]) + 4).mod(7L).toInt()
    }

    // Days since 1970-01-01 (Howard Hinnant's days_from_civil).
    private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = (if (m <= 2) y0 - 1 else y0).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097 + doe - 719468
    }
}
