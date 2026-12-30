package dev.raven.core.companion

import dev.raven.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojisTest {
    @Test fun theTitlesOwnComeFirstAndNothingRepeats() {
        val picks = QuickPicks(listOf("👻", "🔍") + QUICK_REACTIONS, emptyList())
        val groups = Emojis.groupsFor(picks)
        assertEquals("For this", groups.first().name.english())
        assertEquals(picks.emojis, groups.first().emojis)
        val all = groups.flatMap { it.emojis }
        assertEquals(all.size, all.toSet().size)
        assertTrue(groups.drop(1).none { "👻" in it.emojis || "🍿" in it.emojis })
        assertTrue(all.size > 100)
    }

    @Test fun aLiveSessionOffersTheOnesThatFillTheScreen() {
        assertTrue(Emojis.groupsFor(QuickPicks.PLAIN).none { "❤️❤️" in it.emojis })
        val group = Emojis.groupsFor(QuickPicks.PLAIN, inSession = true)[1]
        assertEquals("Fill the screen", group.name.english())
        assertTrue("❤️❤️" in group.emojis)
    }
}
