package dev.nitrate.core.writing

import org.junit.Assert.assertEquals
import org.junit.Test

class WritingGoalsTest {
    @Test
    fun `typing counts the words and page lines it adds`() {
        val before = "INT. HOUSE - DAY\n\nAnn sits."
        assertEquals(Written(2, 0), WritingGoals.measure(before, "$before She waits."))
        // A new paragraph: a blank line and a line of action.
        assertEquals(Written(3, 2), WritingGoals.measure(before, "$before\n\nThe door opens."))
        // Removing words counts against.
        assertEquals(Written(-1, 0), WritingGoals.measure(before, "INT. HOUSE - DAY\n\nAnn."))
        // A word typed letter by letter adds up to one.
        var text = before + "\n\n"
        var total = Written.NONE
        for (c in "Rain") { val next = text + c; total += WritingGoals.measure(text, next); text = next }
        assertEquals(1, total.words)
        // Notes don't count.
        assertEquals(0, WritingGoals.measure(before, "$before\n\n[[a note here]]").words)
    }

    @Test
    fun `dialogue counts its narrower lines`() {
        val before = "INT. HOUSE - DAY\n\nANN\nHi."
        val long = "Hi. " + "word ".repeat(20)
        // 84 characters of dialogue take three lines at 35 a line.
        assertEquals(2, WritingGoals.measure(before, "INT. HOUSE - DAY\n\nANN\n$long".trimEnd()).lines)
    }

    @Test
    fun `streaks count days in a row with the goal met`() {
        val days = listOf(
            WritingDay("2026-12-18", words = 600),
            WritingDay("2026-12-19", words = 500),
            WritingDay("2026-12-20", words = 1200),
            WritingDay("2026-12-21", words = 100),
        )
        assertEquals(3, WritingGoals.streak(days, 500, GoalUnit.WORDS, "2026-12-21"))
        assertEquals(4, WritingGoals.streak(days.dropLast(1) + WritingDay("2026-12-21", words = 500), 500, GoalUnit.WORDS, "2026-12-21"))
        assertEquals(0, WritingGoals.streak(days, 500, GoalUnit.WORDS, "2026-12-23"))
        assertEquals("2026-02-28", WritingGoals.previousDay("2026-03-01"))
        assertEquals("2025-12-31", WritingGoals.previousDay("2026-01-01"))
        val week = WritingGoals.lastDays(days, "2026-12-21", 7)
        assertEquals("2026-12-15", week.first().day)
        assertEquals(100, week.last().words)
        assertEquals(0, week.first().words)
    }
}
