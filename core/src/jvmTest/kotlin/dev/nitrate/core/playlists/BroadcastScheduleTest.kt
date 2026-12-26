package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartLock
import dev.nitrate.core.partners.PartnersInfo
import dev.nitrate.core.partners.SharedShow
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.words.DayDate
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.WordsSerializer
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.words.words
import dev.nitrate.core.writing.UserRef
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Broadcast schedules: what the page says each day, and each person and group on their own. */
class BroadcastScheduleTest {
    private fun day(date: String) = LocalDate.parse(date).toEpochDay()
    private fun episode(s: Int, n: Int, show: String = "show") = MediaItem("$show-s${s}e$n", "Episode $n", ItemKind.EPISODE, seriesId = show, seriesName = "The Night Reel", seasonNumber = s, indexNumber = n)

    // Mondays in March 2027, then season 2 from September 2028.
    private val titles = (1..3).map { episode(1, it) } + (1..2).map { episode(2, it) }
    private val days = listOf("2027-03-08", "2027-03-15", "2027-03-22", "2028-09-26", "2028-10-03")
    private val schedule = BroadcastSchedule(
        "p", 2027, titles.mapIndexed { i, t -> BroadcastPart(t.id, day(days[i])) },
    )
    private fun pace(date: String, watched: Int = 0) =
        BroadcastPace(schedule, PlaylistRecords.apply(titles, PlaylistRecord("p", titles.take(watched).map { it.id }.toSet())), day(date))

    @Test fun thePageSaysWhereYouAre() {
        assertEquals("Premieres Monday 8 March 2027", pace("2027-02-01").line)
        assertEquals("Due tonight", pace("2027-03-08").line)
        assertEquals("1 to catch up on", pace("2027-03-09").line)
        // Nothing is skipped: what was missed waits, with tonight's.
        assertEquals("2 to catch up on", pace("2027-03-15").line)
        assertEquals("Next: Monday 22 March 2027", pace("2027-03-15", watched = 2).line)
        assertEquals("Season 2 premieres Tuesday 26 September 2028", pace("2027-03-22", watched = 3).line)
        assertEquals("You have watched everything on this schedule", pace("2027-03-22", watched = 5).line)
        assertNull(pace("2027-03-22", watched = 5).next)
    }

    @Test fun watchingAheadLeavesTheNextDateAsItIs() {
        val ahead = pace("2027-03-08", watched = 2)
        assertFalse(ahead.isDue)
        assertEquals("Next: Monday 22 March 2027", ahead.line)
    }

    @Test fun someoneJoiningLateCanStartFromWhatIsOnNow() {
        assertNull(pace("2027-03-08").joinAfter)
        assertEquals("show-s1e2", pace("2027-03-22").joinAfter?.id)
        assertNull(pace("2027-03-22", watched = 1).joinAfter)
    }

    @Test fun theComingWeeksAreShownAndBetweenSeasonsTheNextOne() {
        assertEquals(listOf(day("2027-03-15"), day("2027-03-22")), pace("2027-03-10").coming.map { it.day })
        assertEquals(listOf(day("2028-09-26")), pace("2027-06-01").coming.map { it.day })
    }

    @Test fun homeShowsItWhileFollowed() {
        // Not due: it stays, saying when the next one is.
        assertTrue(pace("2027-03-07").onHome(null))
        assertEquals("Premieres Mon 8 Mar 2027", pace("2027-03-07").cardNote.line)
        assertTrue(pace("2027-03-07").cardNote.waiting)
        assertEquals("Next: Mon 22 Mar 2027", pace("2027-03-16", watched = 2).cardNote.line)
        assertEquals("Next: Tue 26 Sep 2028", pace("2027-06-01", watched = 3).cardNote.line)
        assertEquals("2 to catch up on", pace("2027-03-15").cardNote.line)
        assertFalse(pace("2027-03-15").cardNote.waiting)
        assertFalse(pace("2028-10-04", watched = 5).onHome(day("2028-10-03")))
        assertTrue(pace("2027-03-10").onHome(null))
        assertTrue(pace("2027-03-16", watched = 1).onHome(day("2027-03-08")))
        assertTrue(pace("2027-03-16", watched = 2).onHome(day("2027-03-15")))
        // Left alone for two months.
        assertFalse(pace("2027-06-01", watched = 1).onHome(day("2027-03-08")))
        // The first after a long gap comes back by itself.
        assertTrue(pace("2028-09-26", watched = 3).onHome(day("2027-03-22")))
    }

    @Test fun aDateIsKeptInStoredWords() {
        val w = words("broadcast_next", DayDate(20_000))
        assertEquals<Words>(w, WordsSerializer.fromJson(WordsSerializer.toJson(w)))
    }

    @Test fun aSeasonReleasedAtOnceIsWatchedInTheOrderItComesRound() {
        val film = MediaItem("film", "Silver Screen", ItemKind.MOVIE)
        val spread = BroadcastSchedule("p", 2027, listOf(BroadcastPart("show-s1e1", 1), BroadcastPart("film", 3), BroadcastPart("show-s1e2", 8)))
        val listed = listOf(titles[0], titles[1], film, titles[2])
        // One without a day comes last.
        assertEquals(listOf("show-s1e1", "film", "show-s1e2", "show-s1e3"), spread.arrange(listed).map { it.id })
        assertEquals("film", BroadcastPace(spread, PlaylistRecords.apply(listed, PlaylistRecord("p", setOf("show-s1e1"))), 3).next?.id)
    }

    private val sam = UserRef("u2", "Sam")
    private fun group(id: String, schedule: GroupSchedule, watched: Set<String>, title: GroupTitle) =
        WatchGroup(id, "p", "p", listOf(sam), 0, schedule, ownRecord = watched, titleList = listOf(title))
    private val following = group("g-dates", GroupSchedule().broadcasting("p", 2027), setOf("show-s1e1"), GroupTitle("p", "p", "show-s1e3", opensOn = day("2027-03-22"), broadcastYear = 2027))
    private val ownPace = group("g-own", GroupSchedule(), setOf("show-s1e1", "show-s1e2"), GroupTitle("p", "p"))
    private val groups = listOf(following, ownPace)
    private val info = PartnersInfo(groups, emptyList(), emptyList())
    private val standings = mapOf("p" to KeepUp.of("p", titles, emptyList(), groups))

    @Test fun aGroupsPartsOpenOnTheirDatesOnItsOwnCardOnly() {
        val part = titles[2].copy(playlistId = "p")
        assertEquals("Opens Monday 22 March 2027", PartLock.of(part.copy(watchGroupId = "g-dates"), info, standings)?.word)
        // For the user, and for the group watching the same playlist at its own pace, anything can be watched.
        assertNull(PartLock.of(part, info, standings))
        assertNull(PartLock.of(part.copy(watchGroupId = "g-own"), info, standings))
        assertEquals("Broadcast schedule", following.schedule!!.label)
        assertTrue(following.schedule!!.limits)
        assertFalse(following.schedule!!.broadcasting("p", null).limits)
        // The group's pace stays for its other titles.
        assertEquals("Every Thursday, 7:00 PM, broadcast schedule", GroupSchedule(GroupSchedule.WEEKLY).broadcasting("p", 2027).label)
    }

    @Test fun aGroupGoesInItsSchedulesOrder() {
        val order = listOf("show-s1e1", "show-s1e3", "show-s1e2", "show-s2e1", "show-s2e2")
        val g = following.copy(titleList = listOf(GroupTitle("p", "p", order = order)))
        val k = KeepUp.of("p", titles, emptyList(), listOf(g, ownPace))
        assertEquals("show-s1e3", k.nextIn("g-dates"))
        assertEquals("show-s1e3", TogetherRow.cardsOf(SharedShow(null, titles, k)).first { it.groupId == "g-dates" }.item.id)
        assertEquals("show-s1e3", k.nextIn("g-own"))
        assertEquals(order, k.orderIn("g-dates"))
        assertEquals(titles.map { it.id }, k.orderIn("g-own"))
    }
}
