package dev.raven.core.companion

import dev.raven.core.words.english
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.Person
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickRepliesTest {
    private val arena = MediaItem(
        "f1", "The Arena", ItemKind.MOVIE,
        overview = "A girl volunteers in her sister's place and must fight to the death in a televised competition.",
        genres = listOf("Science Fiction", "Adventure", "Action"),
        tags = listOf("archery", "dystopia"),
        people = listOf(
            Person("p1", "Ada Lane", "Kestrel Everwood", type = "Actor"),
            Person("p2", "Ben Hale", "Dr. Pell Marsh (voice)", type = "Actor"),
            Person("p3", "Cal Rook", "Himself", type = "Actor"),
            Person("p4", "Dee Moss", "", type = "Actor"),
            Person("p5", "Eve Sorn", "Theodore \"Teddy\" Gale", type = "Actor"),
            Person("p6", "Fay Dorn", "Director", type = "Director"),
            Person("p7", "Gus Pike", "Rue Pell", type = "Actor"),
        ),
    )

    @Test fun phrasesAreSentAsTheyAre() {
        assertEquals(listOf("No way!", "Called it", "Who's that?", "Wait, what?", "Love this part", "Pause?", "Ha!", "So good"), QuickReplies.PHRASES.map { it.english() })
        assertEquals(QuickPicks.PLAIN, QuickReplies.forTitle(null))
        val plain = QuickReplies.forTitle(MediaItem("x", "Nothing known", ItemKind.MOVIE))
        assertEquals(QUICK_REACTIONS, plain.emojis)
        assertEquals(QuickReplies.PHRASES, plain.lines)
    }

    @Test fun charactersComeFromTheMainCastsRoles() {
        // Voice notes and titles go, "Himself" and empty roles are skipped, a quoted nickname wins; three at most.
        assertEquals(listOf("Kestrel", "Pell", "Teddy"), QuickReplies.names(arena))
        val picks = QuickReplies.forTitle(arena)
        assertEquals(listOf("Kestrel!", "Pell!", "Teddy!") + QuickReplies.PHRASES.map { it.english() }, picks.lines.map { it.english() })
    }

    @Test fun theRepliesListSuitsTheTitle() {
        val groups = QuickReplies.forTitle(arena).replies.map { g -> g.name.english() to g.lines.map { it.english() } }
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
        assertEquals(QuickReplies.GROUPS, QuickReplies.forTitle(MediaItem("x", "Nothing known", ItemKind.MOVIE)).replies)
    }

    @Test fun theMostUsedComeFirst() {
        val picks = QuickReplies.forTitle(arena)
        assertEquals(picks, QuickReplies.withMostUsed(picks, emptyMap()))
        fun line(english: String) = (picks.replies + QuickReplies.GROUPS).flatMap { it.lines }.first { it.english() == english }
        var used = emptyMap<String, ReplyUse>()
        listOf("Ha!", "Pause?", "Ha!", "Kestrel!").forEachIndexed { i, l -> used = QuickReplies.used(used, line(l), i.toLong()) }
        // By how often, then by how lately.
        val first = QuickReplies.withMostUsed(picks, used).replies.first()
        assertEquals("Most used", first.name.english())
        assertEquals(listOf("Ha!", "Kestrel!", "Pause?"), first.lines.map { it.english() })
        // Elsewhere, no one is called Kestrel.
        val other = QuickReplies.withMostUsed(QuickReplies.forTitle(MediaItem("x", "Other", ItemKind.MOVIE)), used)
        assertEquals(listOf("Ha!", "Pause?"), other.replies.first().lines.map { it.english() })
        // Old favourites fade: counts are halved now and then.
        repeat(38) { used = QuickReplies.used(used, line("Ha!"), 10) }
        assertEquals(20, used.getValue("quick_ha").count)
        assertTrue("quick_pause" !in used)
        assertTrue(dev.raven.core.pages.DisplayProfiles.isShared(dev.raven.core.pages.DisplayProfiles.REPLIES))
    }

    @Test fun rolesReadAsPeopleWouldCallThem() {
        assertEquals("Katniss", QuickReplies.characterName("Katniss Everdeen"))
        assertEquals("Gregory", QuickReplies.characterName("Dr. Gregory House"))
        assertEquals("Peeta", QuickReplies.characterName("Peeta Mellark / Young Peeta"))
        assertEquals("Ted", QuickReplies.characterName("Theodore 'Ted' Lasso"))
        assertEquals("The Doctor", QuickReplies.characterName("The Doctor"))
        assertEquals("Woody", QuickReplies.characterName("Woody (voice)"))
        assertNull(QuickReplies.characterName("Herself"))
        assertNull(QuickReplies.characterName("Narrator (voice)"))
        assertNull(QuickReplies.characterName("Guard #2"))
        assertNull(QuickReplies.characterName("Soldier (uncredited)"))
        assertNull(QuickReplies.characterName("   "))
    }

    @Test fun guestsAndCrewArentMainCastAndAnEpisodeUsesItsShowsCast() {
        val show = MediaItem("s", "Show", ItemKind.SERIES, people = listOf(Person("a", "Ann", "Mira Vale", type = "Actor")), tags = listOf("dragon"))
        val episode = MediaItem(
            "e", "Episode", ItemKind.EPISODE, seriesId = "s",
            people = listOf(Person("g", "Guest", "Odo Finch", type = "GuestStar"), Person("d", "Dir", "Director", type = "Director")),
        )
        assertEquals(listOf("Mira"), QuickReplies.names(episode, show))
        assertTrue(QuickReplies.names(episode).isEmpty())
        assertEquals(listOf("🐉"), QuickReplies.emojis(episode, show))
    }

    @Test fun theTitlesOwnEmojisComeFirstFromTagsThenOverviewThenGenres() {
        // archery (tag), death and competition (overview, in that order), then science fiction (genre).
        assertEquals(listOf("🏹", "💀", "🏆", "🚀"), QuickReplies.emojis(arena))
        val picks = QuickReplies.forTitle(arena)
        assertEquals(listOf("🏹", "💀", "🏆", "🚀"), picks.emojis.take(4))
        assertEquals(QuickReplies.MAX_EMOJIS, picks.emojis.size)
        assertEquals(QUICK_REACTIONS.take(QuickReplies.MAX_EMOJIS - 4), picks.emojis.drop(4))
    }

    @Test fun everyWordInTheTableIsFoundAnywhereAndInThePlural() {
        for (e in QuickReplies.TABLE) for ((said, phrase) in e.words.zip(e.phrases)) {
            val words = said.split(" ")
            assertEquals(said, 0, phrase.firstIn(words))
            assertEquals(said, 2, phrase.firstIn(listOf("one", "two") + words.dropLast(1) + (words.last() + "s") + "end"))
            assertNull(said, phrase.firstIn(words.dropLast(1)))
        }
    }

    @Test fun wordsMatchWholeAndInThePluralAndGenreWordsStayOutOfOverviews() {
        fun film(overview: String, genres: List<String> = emptyList()) = MediaItem("x", "x", ItemKind.MOVIE, overview = overview, genres = genres)
        assertEquals(listOf("🧟", "🦈"), QuickReplies.emojis(film("Zombies overrun a ship far out at sea.")))
        assertEquals(listOf("🍳", "💍"), QuickReplies.emojis(film("A chef caters her sister's wedding.")))
        // "scatter" holds "cat" but isn't one; "action" in an overview isn't the genre.
        assertTrue(QuickReplies.emojis(film("They scatter into action.")).isEmpty())
        assertEquals(listOf("💥"), QuickReplies.emojis(film("", listOf("Action"))))
        // Never one of the usual reactions again, and never more than four.
        assertEquals(QuickReplies.MAX_TITLE_EMOJIS, QuickReplies.emojis(film("A wizard, a dragon, a pirate, a robot and a vampire walk into a bar.")).size)
    }
}
