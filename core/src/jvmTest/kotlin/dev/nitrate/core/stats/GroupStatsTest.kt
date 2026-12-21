package dev.nitrate.core.stats

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GroupStatsTest {
    private val stats = GroupStats(0, 38, 29 * 3_600_000L, 24, 18 * 3_600_000L, 1, 5, emptyList(), emptyList())

    @Test fun theTotalsAreSaid() {
        assertEquals("38 episodes and films · 29 hours", stats.watchedSaid.english())
        assertEquals("24 episodes and films · 18 hours · on 1 day", stats.togetherSaid?.english())
        assertEquals("Most often on a Friday", stats.weekdaySaid?.english())
        assertNull(stats.copy(together = 0, weekday = null).run { togetherSaid ?: weekdaySaid })
    }

    @Test fun aTitleSaysHowFarEveryoneIs() {
        val t = GroupTitleStats("a", "Show", 19, 8, 3)
        assertEquals(listOf(8, 3, 8), listOf(t.most, t.some, t.none))
        assertEquals("Everyone has watched 8 of 19 · 3 more watched by some of you", t.said.english())
        assertEquals("Everyone has watched 8 of 19", t.copy(some = 0).said.english())
        assertEquals("Finished by everyone", t.copy(everyone = 19, some = 0).said.english())
    }
}
