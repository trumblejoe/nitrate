package dev.nitrate.core.nights

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.english
import dev.nitrate.core.diary.DiaryEntry
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnerProgress
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.writing.UserRef
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.nitrate.core.words.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MovieNightTest {
    private val min = 60_000L

    private fun film(id: String, minutes: Int, genres: List<String> = listOf("Drama"), rating: Float = 7f, tags: List<String> = emptyList()) =
        MediaItem(id, "Film $id", ItemKind.MOVIE, runtimeMs = minutes * min, genres = genres, communityRating = rating, tags = tags)

    private fun ep(id: String, show: String, s: Int, e: Int, minutes: Int = 30) =
        MediaItem(id, "Episode $id", ItemKind.EPISODE, runtimeMs = minutes * min, seriesId = show, seriesName = "Show $show", seasonNumber = s, indexNumber = e)

    private fun c(item: MediaItem, vararg more: MediaItem) = Candidate(listOf(item) + more)

    @Test fun timeAllowsAboutItsLength() {
        assertTrue(NightTime.TWO_HOURS.fits(130 * min))
        assertFalse(NightTime.TWO_HOURS.fits(150 * min))
        assertTrue(NightTime.ALL_NIGHT.fits(400 * min))
    }

    @Test fun moodGoesByGenresAndTags() {
        assertTrue(Mood.SCARY.fits(film("a", 90, listOf("Horror"))))
        assertFalse(Mood.LIGHT.fits(film("b", 90, listOf("Comedy", "Horror"))))
        assertTrue(Mood.GRIPPING.fits(film("c", 90, emptyList(), tags = listOf("Heist"))))
        assertTrue(Mood.LIGHT.fits(ep("e", "s", 1, 1), showGenres = listOf("Comedy")))
        assertTrue(Mood.ANYTHING.fits(film("d", 90, emptyList())))
    }

    @Test fun dealsThreeThatFitTheTimeAndMood() {
        val picks = Deal.deal(
            listOf(c(film("long", 170)), c(film("a", 100)), c(film("b", 95)), c(film("horror", 90, listOf("Horror"))), c(film("c", 110))),
            NightTime.TWO_HOURS, Mood.THOUGHTFUL,
        )
        assertEquals(setOf("a", "b", "c"), picks.map { it.id }.toSet())
    }

    @Test fun onePickPerTitleAndPerCollection() {
        val picks = Deal.deal(
            listOf(
                c(ep("e1", "show", 1, 1)), c(ep("e5", "show", 1, 5)),
                Candidate(listOf(film("alien2", 100)), collection = "Alien"), Candidate(listOf(film("alien3", 100)), collection = "Alien"),
                c(film("x", 90)),
            ),
            NightTime.TWO_HOURS, Mood.ANYTHING,
        )
        assertEquals(3, picks.size)
        assertEquals(1, picks.count { it.item.seriesId == "show" })
        assertEquals(1, picks.count { it.id.startsWith("alien") })
    }

    @Test fun browseMoreIsTheRestThatFitsInTheDealsOrder() {
        val candidates = listOf(
            c(film("long", 170)), c(film("best", 100, rating = 9f)), c(film("good", 95, rating = 8f)), c(film("ok", 100, rating = 7f)),
            c(film("fine", 100, rating = 6f)), c(film("meh", 100, rating = 5f)), c(ep("e1", "show", 1, 1)), c(ep("e2", "show", 1, 2)),
        )
        val picks = Deal.deal(candidates, NightTime.TWO_HOURS, Mood.ANYTHING)
        val more = Deal.more(candidates, picks, NightTime.TWO_HOURS, Mood.ANYTHING)
        // Nothing dealt again, nothing too long, one per show, and the whole fitting list between them.
        assertTrue(more.none { m -> picks.any { it.id == m.id } })
        assertTrue(more.none { it.id == "long" })
        assertEquals(1, (picks + more).count { it.item.seriesId == "show" })
        assertEquals(6, picks.size + more.size)
        // Best first, as the deal ranks them.
        val ranked = more.filter { it.item.seriesId == null }.map { it.id }
        assertEquals(ranked.sortedByDescending { id -> Deal.score(candidates.first { it.first.id == id }, Taste(), 0) }, ranked)
    }

    @Test fun aShowPlaysAsManyPartsAsFit() {
        val parts = (1..6).map { ep("e$it", "show", 1, it, 25) }
        assertEquals(2, Deal.fitted(Candidate(parts), NightTime.HOUR)!!.parts.size)
        assertEquals(NightTime.MOST_PARTS, Deal.fitted(Candidate(parts), NightTime.ALL_NIGHT)!!.parts.size)
        assertNull(Deal.fitted(c(film("f", 100)), NightTime.HALF_HOUR))
        val pick = Pick(Deal.fitted(Candidate(parts), NightTime.HOUR)!!.parts, Words.plain("why"))
        assertEquals("then S1:E2", pick.then)
    }

    @Test fun theMostVotedQueuedTitleThatFitsComesFirst() {
        val queue = listOf(
            QueuedTitle("jaws", "Jaws", "Marco", ups = 5),
            QueuedTitle("pad", "Paddington 2", "Priya", ups = 4, addedAtMs = 2),
            QueuedTitle("gbh", "Grand Budapest", "Kim", ups = 4, addedAtMs = 1),
        )
        val library = mapOf("jaws" to film("jaws", 200), "pad" to film("pad", 103), "gbh" to film("gbh", 100))
        val picks = Deal.deal(listOf(c(film("a", 100)), c(film("b", 100)), c(film("c", 100))), NightTime.TWO_HOURS, Mood.SCARY,
            queue = queue, queued = { q -> library[q.id]?.let { Candidate(listOf(it)) } })
        assertEquals("gbh", picks.first().id)
        assertTrue(picks.first().fromQueue)
        assertEquals("From tonight's queue, added by Kim", picks.first().why?.english())
        assertEquals(1, picks.size, "the queue's title is not held to the mood; the others are")
    }

    @Test fun dealAgainPutsWhatWasDealtLast() {
        val all = (1..5).map { c(film("f$it", 90, rating = 9f - it)) }
        val first = Deal.deal(all, NightTime.TWO_HOURS, Mood.ANYTHING, seed = 1)
        val again = Deal.deal(all, NightTime.TWO_HOURS, Mood.ANYTHING, dealtBefore = first.map { it.id }.toSet(), seed = 2)
        assertEquals(3, again.size)
        assertTrue(again.take(2).none { it in first }, "the two not dealt before come first")
        assertTrue(again[2] in first, "then one from before, so it still deals three")
    }

    @Test fun dealAgainRunsOutWhenFewerThanThreeFittingAreLeft() {
        val all = (1..5).map { c(film("f$it", 90, rating = 9f - it)) } + c(film("long", 300))
        assertFalse(Deal.exhausted(all, NightTime.TWO_HOURS, Mood.ANYTHING, emptySet()))
        assertFalse(Deal.exhausted(all, NightTime.TWO_HOURS, Mood.ANYTHING, setOf("f1", "f2")), "three that fit are left")
        assertTrue(Deal.exhausted(all, NightTime.TWO_HOURS, Mood.ANYTHING, setOf("f1", "f2", "f3")), "a film too long for tonight doesn't count")
    }

    @Test fun reasonsAndTasteLeadTheOrder() {
        val taste = Taste.of(listOf(diary("Comedy", 10), diary("Comedy", 9), diary("Horror", 2), diary("Horror", 1)))
        assertTrue(taste.genres.getValue("comedy") > 0.7)
        assertTrue(taste.genres.getValue("horror") < -0.7)
        val picks = Deal.deal(
            listOf(c(film("h", 90, listOf("Horror"))), c(film("com", 90, listOf("Comedy"))),
                Candidate(listOf(film("b", 90)), because = "Arrival"), c(film("plain", 90)), c(film("plain2", 90))),
            NightTime.TWO_HOURS, Mood.ANYTHING, taste,
        )
        assertEquals(listOf("com", "b"), picks.take(2).map { it.id })
        assertEquals("Because you watched Arrival", picks[1].why?.english())
        assertFalse("h" in picks.map { it.id })
    }

    @Test fun oneVoteEachTheLatestCounting() {
        val picks = listOf(Pick(listOf(film("a", 90)), Words.NONE), Pick(listOf(film("b", 90)), Words.NONE), Pick(listOf(film("c", 90)), Words.NONE))
        val votes = mapOf("kim" to "b", "joe" to "a", "guest:priya" to "b", "tommy" to "gone")
        assertEquals(mapOf("a" to 1, "b" to 2, "c" to 0), Votes.tally(picks, votes))
        assertEquals("b", Votes.winner(picks, votes)!!.id)
        val tied = mapOf("kim" to "b", "joe" to "c")
        assertEquals("c", Votes.winner(picks, tied, focusedId = "c")!!.id)
        assertEquals("b", Votes.winner(picks, tied, focusedId = "a")!!.id)
        assertEquals("a", Votes.winner(picks, emptyMap())!!.id)
        assertEquals("1 vote", Votes.words(1).english())
    }

    @Test fun aGroupsTitleIsDealtAtTheGroupsNextPartNeverPastItsLock() {
        val order = listOf("e1", "e2", "e3", "e4")
        val group = WatchGroup("g", "show", "The Bear", listOf(UserRef("tommy", "Tommy")), 0, ownRecord = setOf("e1", "e2", "e3"))
        val keepUp = KeepUp("show", order, mine = setOf("e1"), progress = listOf(PartnerProgress("g", "tommy", "Tommy", setOf("e1", "e2"), "e2", "e3")),
            own = mapOf("g" to setOf("e1", "e2", "e3")))
        val title = GroupTitle("show", "The Bear")
        assertEquals("e3", GroupPlace.next(group, title, keepUp), "Tommy has not watched e3 with the group")
        assertNull(GroupPlace.next(group, title.copy(lockedFromId = "e3"), keepUp))
        assertEquals("e3", GroupPlace.next(group, title.copy(lockedFromId = "e4"), keepUp))
        val done = keepUp.copy(own = mapOf("g" to order.toSet()), progress = listOf(PartnerProgress("g", "tommy", "Tommy", order.toSet(), "e4", null)))
        assertNull(GroupPlace.next(group, title, done))
        assertTrue(GroupPlace.memberHere(group, setOf("tommy", "kim")))
        assertFalse(GroupPlace.memberHere(group, setOf("kim")))
        assertEquals(setOf("tommy", "joe"), GroupPlace.present(group, setOf("tommy", "kim"), "joe"))
    }

    @Test fun aGroupPickSaysWhoItsWith() {
        val pick = Deal.deal(listOf(Candidate(listOf(ep("e3", "show", 1, 3)), groupId = "g", groupName = Words.plain("Tommy"))), NightTime.HOUR, Mood.ANYTHING).single()
        assertEquals("g", pick.groupId)
        assertEquals("Next with Tommy, who is here", pick.why?.english())
    }

    @Test fun guestsVoteButHaveNoHistory() {
        assertFalse(NightPerson("x", "Priya", NightPerson.Kind.GUEST).hasHistory)
        assertTrue(NightPerson("x", "Priya", NightPerson.Kind.GUEST).votes)
        assertFalse(NightPerson("t", "Tommy", NightPerson.Kind.WAITING).votes)
    }

    private fun diary(genre: String, rating: Int) =
        DiaryEntry("d$genre$rating", "i$genre$rating", ItemKind.MOVIE, "x", null, null, null, null, 2020, 6_000_000, listOf(genre), 0, rating, null, false)

    @Test fun theAgeLimitHoldsForEveryPickGuestsOrNot() {
        fun rated(id: String, rating: String?) = film(id, 90).copy(officialRating = rating)
        val scale = dev.nitrate.core.family.RatingScale.BUILT_IN
        val library = listOf(c(rated("g", "G")), c(rated("pg", "PG")), c(rated("pg13", "PG-13")), c(rated("r", "R")), c(rated("tvma", "TV-MA")), c(rated("uk15", "15")), c(rated("none", null)))
        val ten = Deal.deal(library, NightTime.TWO_HOURS, Mood.ANYTHING, age = AgeLimit.TEN, scale = scale).map { it.id }.toSet()
        assertEquals(setOf("g", "pg"), ten, "unrated titles are left out under a limit")
        val sixteen = Deal.deal(library, NightTime.TWO_HOURS, Mood.ANYTHING, age = AgeLimit.SIXTEEN, scale = scale).map { it.id }
        assertTrue(sixteen.none { it in setOf("r", "tvma", "none") }, "R and TV-MA are 17: $sixteen")
        assertEquals(3, Deal.deal(library, NightTime.TWO_HOURS, Mood.ANYTHING, age = AgeLimit.ANY, scale = scale).size)

        // An episode without a rating of its own goes by its show's.
        val ep = Candidate(listOf(ep("e1", "show", 1, 1)), showRating = "TV-Y7")
        assertEquals(listOf("e1"), Deal.deal(listOf(ep), NightTime.HOUR, Mood.ANYTHING, age = AgeLimit.SEVEN, scale = scale).map { it.id })
        assertTrue(Deal.deal(listOf(ep.copy(showRating = "TV-14")), NightTime.HOUR, Mood.ANYTHING, age = AgeLimit.TEN, scale = scale).isEmpty())

        // A guest's queued title over the limit doesn't take a place.
        val queued = Deal.deal(emptyList(), NightTime.TWO_HOURS, Mood.ANYTHING, queue = listOf(QueuedTitle("r", "Saw", "Marco", ups = 9)),
            queued = { Candidate(listOf(rated("r", "R"))) }, age = AgeLimit.THIRTEEN, scale = scale)
        assertTrue(queued.isEmpty())
    }

    @Test fun whatNobodyHereHasWatchedIsDealtBeforeAWellRegardedRewatch() {
        val classic = Candidate(listOf(film("classic", 100, rating = 9.5f)), fresh = false)
        val newer = Candidate(listOf(film("newer", 100, rating = 6f)))
        val picks = Deal.deal(listOf(classic, newer), NightTime.TWO_HOURS, Mood.ANYTHING)
        assertEquals(listOf("newer", "classic"), picks.map { it.id })
        assertEquals(Words("nights_why_rewatch"), picks[1].why)
    }

    @Test fun aPlaylistsNextIsDealtAsTheNextInIt() {
        val next = film("next", 100).copy(playlistId = "pl1")
        val picks = Deal.deal(listOf(Candidate(listOf(next), playlist = "Marvel order")), NightTime.TWO_HOURS, Mood.ANYTHING)
        assertEquals(Words("nights_why_playlist", listOf("Marvel order")), picks.single().why)
        // Playing it is a sitting of the playlist.
        assertEquals("pl1", picks.single().item.playlistId)
    }

    @Test fun watchedBeforeAloneGoesByTheHostsOwnWatched() {
        assertTrue(WatchedBefore.UNWATCHED_ONLY.keepsAlone(played = false))
        assertFalse(WatchedBefore.UNWATCHED_ONLY.keepsAlone(played = true))
        assertFalse(WatchedBefore.MOSTLY_UNWATCHED.keepsAlone(played = true))
        assertTrue(WatchedBefore.REWATCHES.keepsAlone(played = true))
        assertEquals(WatchedBefore.MOSTLY_UNWATCHED, WatchedBefore.DEFAULT)
    }
}
