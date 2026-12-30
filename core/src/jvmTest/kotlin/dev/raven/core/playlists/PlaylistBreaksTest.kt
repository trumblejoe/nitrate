package dev.raven.core.playlists

import dev.raven.core.model.ItemImages
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.GroupFinish
import dev.raven.core.partners.GroupMarks
import dev.raven.core.partners.KeepUp
import dev.raven.core.partners.PartnerProgress
import dev.raven.core.partners.PartnersInfo
import dev.raven.core.partners.SharedShow
import dev.raven.core.partners.TogetherRow
import dev.raven.core.partners.WatchGroup
import dev.raven.core.words.english
import dev.raven.core.writing.UserRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistBreaksTest {
    private val day = 86_400_000L
    private val films = (1..4).map { MediaItem("f$it", "Film $it", ItemKind.MOVIE) }
    private val week = PlaylistBreak("b", "f2", 1, BreakUnit.WEEK)
    private val guide = PlaylistGuide("p", breaks = listOf(week))

    @kotlin.test.Test fun thePluginsPlaylistsAreAnAdminsToChange() {
        fun may(plugin: Boolean, admin: Boolean, server: Boolean = true) = PlaylistEditing.allowed(plugin, admin, server)
        assertEquals(listOf(true, false, true, true), listOf(may(false, false), may(true, false), may(true, true), may(false, true)))
        // Someone else's: not even an admin, as the server refuses it.
        assertEquals(listOf(false, false), listOf(may(false, true, server = false), may(false, false, server = false)))
    }
    private fun sat(last: String, at: Long, vararg watched: String) = PlaylistRecord("p", watched.toSet(), lastId = last, lastAtMs = at).let { PlaylistRecords.apply(films, it) to it.watched }

    @Test fun aBreakCountsFromFinishingWhatIsBeforeIt() {
        val (before, w0) = sat("f1", 0, "f1")
        assertEquals(BreakPlace.Ahead, PlaylistBreaks.place(week, before, w0, 1))
        val (there, w1) = sat("f2", 10 * day, "f1", "f2")
        assertEquals(BreakPlace.Waiting(17 * day), PlaylistBreaks.place(week, there, w1, 11 * day))
        val now = PlaylistBreaks.now(guide, there, w1, 11 * day)
        assertEquals("f3", now?.next?.id)
        assertEquals("6 days left", PlaylistBreaks.left(now!!.endsAtMs!!, 11 * day).english())
        // Run out: what follows is next, with nothing to press.
        assertNull(PlaylistBreaks.now(guide, there, w1, 17 * day))
        assertEquals(BreakPlace.Past, PlaylistBreaks.place(week, there, w1, 17 * day))
        // Marked watched, or something after it played: past it.
        assertNull(PlaylistBreaks.now(guide, there, w1 + "b", 11 * day))
        val (after, w2) = sat("f3", 11 * day, "f1", "f2")
        assertEquals(BreakPlace.Past, PlaylistBreaks.place(week, after, w2, 11 * day))
        // Left partway: not finished, so not there yet.
        val (partway, w3) = sat("f2", 10 * day, "f1")
        assertEquals(BreakPlace.Ahead, PlaylistBreaks.place(week, partway, w3, 11 * day))
    }

    @Test fun aBreakWithoutACountdownHoldsNothingUpButStopsPlayback() {
        val stop = PlaylistBreak("s", "f2")
        val g = PlaylistGuide("p", breaks = listOf(stop))
        val (there, w) = sat("f2", 5, "f1", "f2")
        assertEquals(BreakPlace.Waiting(null), PlaylistBreaks.place(stop, there, w, 6))
        assertNull(PlaylistBreaks.now(g, there, w, 6))
        assertTrue(PlaylistBreaks.stopsAfter(g, there, 1, w))
        assertFalse(PlaylistBreaks.stopsAfter(g, there, 0, w))
        assertFalse(PlaylistBreaks.stopsAfter(g, there, 1, w + "s"))
    }

    @Test fun afterAShowPutInWholeIsAfterItsLastEpisode() {
        val run = (1..3).map { MediaItem("e$it", "E$it", ItemKind.EPISODE, seriesId = "show") } + films
        assertEquals(2, PlaylistBreaks.anchor(run, PlaylistBreak("x", "show", 1)))
        assertEquals(-1, PlaylistBreaks.anchor(run, PlaylistBreak("x", "gone", 1)))
        assertEquals(setOf("b"), PlaylistBreaks.from(guide, films, "f2"))
        assertEquals(emptySet<String>(), PlaylistBreaks.from(guide, films, "f3"))
    }

    @Test fun nothingFollowsABreakAtTheEnd() {
        val end = PlaylistGuide("p", breaks = listOf(PlaylistBreak("z", "f4", 3)))
        val (done, w) = sat("f4", 5, "f1", "f2", "f3", "f4")
        assertNull(PlaylistBreaks.now(end, done, w, 6))
    }

    @Test fun itsWords() {
        assertEquals("1-week break", week.name.english())
        assertEquals("3-day break", PlaylistBreak("d", "f1", 3).name.english())
        assertEquals("Break", PlaylistBreak("d", "f1").name.english())
        assertEquals("30 hours left", PlaylistBreaks.left(30 * 3_600_000L, 0).english())
        assertEquals("1 minute left", PlaylistBreaks.left(5, 0).english())
    }

    private fun group(vararg mine: String, finished: Map<String, GroupFinish> = emptyMap(), passed: Set<String> = emptySet()) =
        WatchGroup("g", "p", "Films", listOf(UserRef("sam", "Sam")), 0, ownRecord = mine.toSet(), finished = finished, breaksPassed = passed)
    private fun pauses(g: WatchGroup, atMs: Long) = PlaylistPauses(guide, GroupMarks.playlistAsGroupSees(g, films), emptySet(), atMs, g)

    /** In a watch group the countdown starts when the last of them finishes what's before it, and anyone's pass is everyone's. */
    @Test fun aGroupsBreakCountsFromTheLastOfThemAndAnyonePassesItForAll() {
        assertEquals("Starts when everyone in the group finishes the title before it", pauses(group("f1"), 0).line(week).english())
        // The user is there, Sam isn't: it stands in Continue's place, and hasn't started.
        val waiting = pauses(group("f1", "f2", finished = mapOf("f2" to GroupFinish(null, listOf("Sam")))), 11 * day)
        assertEquals("Break: waiting for Sam", waiting.nowLine!!.english())
        assertEquals("Starts when Sam finishes the title before it", waiting.line(week).english())
        assertEquals("f3", waiting.now?.next?.id)
        val counting = group("f1", "f2", finished = mapOf("f2" to GroupFinish(12 * day)))
        assertEquals("Break: 6 days left", pauses(counting, 13 * day).nowLine!!.english())
        assertEquals("Marks it for everyone in the group: you and Sam", pauses(counting, 13 * day).markNote!!.english())
        assertNull(pauses(counting, 19 * day).now)
        // Passed by anyone, gone on past it, or finished so long ago the server no longer says: over.
        val passed = pauses(counting.copy(breaksPassed = setOf("f2")), 13 * day)
        assertNull(passed.now)
        assertTrue(passed.markedWatched(week))
        assertEquals(BreakPlace.Past, pauses(counting.copy(ownRecord = setOf("f1", "f2", "f3")), 13 * day).place(week))
        assertEquals(BreakPlace.Past, pauses(group("f1", "f2"), 13 * day).place(week))
        // The user's own record has no say in it.
        assertTrue(PlaylistBreaks.stopsAfter(guide, films, 1, setOf("b"), counting))
        assertFalse(PlaylistBreaks.stopsAfter(guide, films, 1, emptySet(), counting.copy(breaksPassed = setOf("f2"))))
    }

    /** On Home the group's card is the playlist itself while its break runs, not what follows it. */
    @Test fun onABreakTheGroupsCardIsThePlaylist() {
        val list = MediaItem("p", "Films", ItemKind.PLAYLIST)
        val k = KeepUp.of("p", films, listOf(PartnerProgress("g", "sam", "Sam", setOf("f1", "f2"), "Film 2", "f3")), listOf(group("f1", "f2")))
        val after = films[2].copy(images = ItemImages(backdrops = listOf("tag")))
        val card = TogetherRow.card(SharedShow(list, films, k, listOf("g"), mapOf("g" to BreakNow(week, 17 * day, after))))!!
        assertEquals("p", card.id)
        // Behind it, the artwork of what follows; its own where it has some.
        assertEquals("f3" to listOf("tag"), card.images.parentBackdropItemId to card.images.parentBackdrops)
        val pictured = list.copy(images = ItemImages(backdrops = listOf("own")))
        assertEquals(pictured, BreakNow(week, 17 * day, after).pictured(pictured))
        // It says the break, how long is left and what follows, then where everyone stands; once it's over, only that.
        val info = PartnersInfo(listOf(group("f1", "f2")), emptyList(), emptyList())
        val said = TogetherRow.line(card, info, mapOf("p" to k), 11 * day)!!
        assertEquals(listOf("Break", "Break: 6 days left", "Next: Film 3", "Level · Sam level", "6 days left · Next: Film 3 · Level · Sam level"), listOf(said.tag!!, said.word, said.partners, said.stands, said.short).map { it.english() })
        assertEquals("Break: 6 days left · Next: Film 3", TogetherRow.panelLines(card, info, mapOf("p" to k), 11 * day).first().english())
        assertNull(TogetherRow.line(card, info, mapOf("p" to k), 17 * day)!!.tag)
        // Not started: who it waits for. An episode that follows goes by its number and show, with its show's artwork.
        val episode = MediaItem("e", "The Reveal", ItemKind.EPISODE, seriesName = "The Bear", seasonNumber = 1, indexNumber = 4, images = ItemImages(backdrops = listOf("still"), parentBackdropItemId = "bear", parentBackdrops = listOf("show")))
        val early = BreakNow(week, null, episode, listOf("Sam"))
        val waits = TogetherRow.line(card.copy(onBreak = early.note), info, mapOf("p" to k), 11 * day)!!
        assertEquals("Break: waiting for Sam" to "Next: S1:E4 of The Bear", waits.word.english() to waits.partners.english())
        assertEquals("bear", early.pictured(list).images.parentBackdropItemId)
        assertEquals("f3", TogetherRow.card(SharedShow(list, films, k, listOf("g")))?.id)
    }
}
