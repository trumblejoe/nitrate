package dev.raven.core.companion

import dev.raven.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickRepliesTest {
    /** What the Companion keeps for a film (how it's chosen there: its ReplyRulesTests). */
    private val arena = TitleReplies(listOf("Kestrel", "Pell", "Teddy"), listOf("🏹", "😱", "💀", "🏆", "🚀", "🗺️"), listOf("scifi", "action", "something newer"))

    @Test fun phrasesAreSentAsTheyAre() {
        assertEquals(listOf("No way!", "Called it", "Who's that?", "Wait, what?", "Love this part", "Pause?", "Ha!", "So good"), QuickReplies.PHRASES.map { it.english() })
        assertEquals(QuickPicks.PLAIN, QuickReplies.picks(null))
        val plain = QuickReplies.picks(TitleReplies())
        assertEquals(QUICK_REACTIONS, plain.emojis)
        assertEquals(QuickReplies.PHRASES, plain.lines)
    }

    @Test fun charactersComeFirstAmongTheLines() {
        val picks = QuickReplies.picks(arena)
        assertEquals(listOf("Kestrel!", "Pell!", "Teddy!") + QuickReplies.PHRASES.map { it.english() }, picks.lines.map { it.english() })
    }

    @Test fun theRepliesListSuitsTheTitle() {
        val groups = QuickReplies.picks(arena).replies.map { g -> g.name.english() to g.lines.map { it.english() } }
        assertEquals(listOf("For this", "Reactions", "Answers", "At the screen", "Questions", "Characters", "Opinions", "Teasing", "Together", "Ending"), groups.map { it.first })
        // Its leads, then what suits an action film and science fiction; nothing from kinds it isn't.
        assertEquals(listOf("Kestrel!", "Pell!", "Teddy!", "What a fight!", "How did they survive that?", "What an entrance!"), groups[0].second.take(6))
        assertTrue("My brain hurts" in groups[0].second)
        assertTrue("Don't go in there!" !in groups[0].second)
        assertEquals(listOf("I love Kestrel", "I don't trust Kestrel"), groups[5].second.take(2))
        // No line twice, whatever the title: every one is a key in the list.
        val all = (QuickReplies.GROUPS.flatMap { it.lines } + QuickReplies.SUITED.flatMap { it.lines }).map { it.english() }
        assertEquals(all.size, all.toSet().size)
        // Nothing known: the usual ones, with no empty headings.
        assertEquals(QuickReplies.GROUPS, QuickReplies.picks(TitleReplies()).replies)
    }

    @Test fun theMostUsedComeFirst() {
        val picks = QuickReplies.picks(arena)
        assertEquals(picks, QuickReplies.withMostUsed(picks, emptyMap()))
        fun line(english: String) = (picks.replies + QuickReplies.GROUPS).flatMap { it.lines }.first { it.english() == english }
        var used = emptyMap<String, ReplyUse>()
        listOf("Ha!", "Pause?", "Ha!", "Kestrel!").forEachIndexed { i, l -> used = QuickReplies.used(used, line(l), i.toLong()) }
        // By how often, then by how lately.
        val first = QuickReplies.withMostUsed(picks, used).replies.first()
        assertEquals("Most used", first.name.english())
        assertEquals(listOf("Ha!", "Kestrel!", "Pause?"), first.lines.map { it.english() })
        // Elsewhere, no one is called Kestrel.
        val other = QuickReplies.withMostUsed(QuickReplies.picks(TitleReplies()), used)
        assertEquals(listOf("Ha!", "Pause?"), other.replies.first().lines.map { it.english() })
        // Old favourites fade: counts are halved now and then.
        repeat(38) { used = QuickReplies.used(used, line("Ha!"), 10) }
        assertEquals(20, used.getValue("quick_ha").count)
        assertTrue("quick_pause" !in used)
        assertTrue(dev.raven.core.pages.DisplayProfiles.isShared(dev.raven.core.pages.DisplayProfiles.REPLIES))
    }

    @Test fun theTitlesOwnEmojisComeFirstAndNeverRepeatTheUsualOnes() {
        val emojis = QuickReplies.picks(arena).emojis
        assertEquals(listOf("🏹", "💀", "🏆", "🚀"), emojis.take(4))
        assertEquals(QUICK_REACTIONS.take(QuickReplies.MAX_EMOJIS - 4), emojis.drop(4))
    }
}
