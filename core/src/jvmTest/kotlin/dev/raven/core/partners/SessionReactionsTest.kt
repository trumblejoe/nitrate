package dev.raven.core.partners

import dev.raven.core.model.MediaSegment
import dev.raven.core.model.SegmentKind
import dev.raven.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReactionsTest {
    private val will = SessionPerson("w", "Will")
    private val suzy = SessionPerson("s", "Suzy")

    @Test fun theSameReactionJoinsIntoOneLarger() {
        val one = SessionReactions.add(emptyList(), will, "😂", 1_000)
        val two = SessionReactions.add(one, suzy, "😂", 3_000)
        assertEquals(1, two.size)
        assertEquals(listOf(will, suzy), two.single().people)
        assertTrue(two.single().size > one.single().size)
        // Joining keeps it up from then on.
        assertEquals(1, SessionReactions.current(two, 7_000).size)
        assertEquals(0, SessionReactions.current(two, 3_000 + SessionReactions.SHOW_MS).size)
    }

    @Test fun differentOnesStayApartAndEachPersonHasOne() {
        val both = SessionReactions.add(SessionReactions.add(emptyList(), will, "😂", 0), suzy, "😱", 100)
        assertEquals(listOf("😂", "😱"), both.map { it.emoji })
        val changed = SessionReactions.add(both, will, "😱", 200)
        assertEquals(listOf("😱"), changed.map { it.emoji })
        assertEquals(listOf(suzy, will), changed.single().people)
    }

    @Test fun pressedAgainItIsStillOnePerson() {
        val r = SessionReactions.add(SessionReactions.add(emptyList(), will, "😂", 0), will, "😂", 500).single()
        assertEquals(listOf(will), r.people)
        assertEquals(1f, r.size)
    }

    @Test fun aFadedOneIsNotJoined() {
        val later = SessionReactions.add(SessionReactions.add(emptyList(), will, "😂", 0), suzy, "😂", 20_000)
        assertEquals(listOf(suzy), later.single().people)
    }

    @Test fun oneThatFillsTheScreenIsTheEmojiTwice() {
        SessionReactions.BIG.forEach { assertEquals(it, SessionReactions.bigOf(SessionReactions.big(it))) }
        assertEquals(null, SessionReactions.bigOf("❤️"))
        val first = SessionReactions.add(emptyList(), will, "❤️❤️", 0)
        assertEquals("❤️", first.single().emoji)
        assertTrue(first.single().big)
        // A small one joins it without setting it off again; another big one does.
        assertEquals(1, SessionReactions.add(first, suzy, "❤️", 100).single().burst)
        assertEquals(2, SessionReactions.add(first, suzy, "❤️❤️", 100).single().burst)
    }

    @Test fun whoIsThereShowsAsItStartsAndAtTheCredits() {
        val credits = listOf(MediaSegment(SegmentKind.OUTRO, 100_000, 130_000))
        val g = SessionGreeting()
        assertTrue(g.showing(0, 0, 130_000, credits, held = true))
        assertTrue(g.showing(60_000, 0, 130_000, credits, held = true))
        assertTrue(g.showing(61_000, 0, 130_000, credits, held = false))
        assertFalse(g.showing(70_000, 9_000, 130_000, credits, held = false))
        assertFalse(g.showing(160_000, 99_500, 130_000, credits, held = false))
        assertTrue(g.showing(161_000, 100_500, 130_000, credits, held = false))
        assertFalse(g.showing(168_000, 107_500, 130_000, credits, held = false))
        // Back and through them again: once is enough.
        g.showing(169_000, 99_900, 130_000, credits, held = false)
        assertFalse(g.showing(170_000, 100_900, 130_000, credits, held = false))
    }

    @Test fun jumpingPastTheCreditsSaysNothing() {
        val g = SessionGreeting()
        g.showing(0, 0, 1_000_000, emptyList(), held = false)
        assertFalse(g.showing(10_000, 990_000, 1_000_000, emptyList(), held = false))
        assertEquals(980_000L, SessionGreeting.endAtMs(1_000_000, emptyList()))
        assertEquals(null, SessionGreeting.endAtMs(0, emptyList()))
    }

    @Test fun namesUpToThreeThenCounts() {
        fun of(n: Int) = SessionReactions.names(List(n) { SessionPerson("$it", "P$it") })
        assertEquals("P0, P1 and P2", of(3).english())
        assertEquals("P0, P1 and 2 others", of(4).english())
        assertEquals("P0, P1 and 10 others", of(12).english())
    }
}
