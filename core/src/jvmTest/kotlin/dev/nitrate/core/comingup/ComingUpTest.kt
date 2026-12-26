package dev.nitrate.core.comingup

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.Airing
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.Clock
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.PartyTime
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.partners.WatchParty
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.words.english
import dev.nitrate.core.writing.UserRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ComingUpTest {
    private val dayMs = 86_400_000L
    private val hour = 3_600_000L

    // Monday 10 March 2025.
    private val monday = 20_157L
    private val noon = monday * dayMs + 12 * hour

    private fun ep(show: String, season: Int?, n: Int?, day: Long, missing: Boolean = true) = MediaItem(
        "$show-$season-$n", "Title $n", ItemKind.EPISODE, seriesId = show, seriesName = show, seasonNumber = season, indexNumber = n,
        premiereDateMs = day * dayMs, isMissing = missing,
    )

    private fun up(vararg e: MediaItem, followed: Boolean = true) = e.map { UpcomingEpisode(it, followed) }

    @Test fun episodesOfOneShowOnOneDayAreOneLine() {
        val days = ComingUp.days(
            up(ep("Beta", 1, 5, monday + 4), ep("Alpha", 3, 2, monday + 4), ep("Alpha", 3, 1, monday + 4), ep("Alpha", 3, 3, monday + 4), ep("Beta", 1, 4, monday)),
            emptyList(), noon, monday,
        )
        assertEquals(listOf(monday, monday + 4), days.map { it.day })
        assertEquals(listOf("Alpha", "Beta"), days[1].entries.map { it.title.english() })
        assertEquals("S3:E1–E3", days[1].entries[0].detail("Never shown").english())
        assertEquals("S1:E5 · Title 5", days[1].entries[1].detail("Title 5").english())
    }

    @Test fun numbersThatAreNotARunAreCounted() {
        fun numbers(vararg e: MediaItem) = (ComingUp.days(up(*e), emptyList(), noon, monday).single().entries.single() as EpisodesAiring).numbers.english()
        assertEquals("2 episodes", numbers(ep("A", 1, 1, monday), ep("A", 1, 3, monday)))
        assertEquals("2 episodes", numbers(ep("A", 1, 10, monday), ep("A", 2, 1, monday)))
        assertEquals("2 episodes", numbers(ep("A", 0, 1, monday), ep("A", 0, 2, monday)))
        assertEquals("Special 4", numbers(ep("A", 0, 4, monday)))
        assertEquals("Special", numbers(ep("A", null, null, monday)))
    }

    @Test fun onlyFollowedShowsUnlessEveryShowIsAskedFor() {
        val all = up(ep("Mine", 1, 1, monday)) + up(ep("Other", 1, 1, monday), followed = false)
        assertEquals(listOf("Mine"), ComingUp.days(all, emptyList(), noon, monday).flatMap { it.entries }.map { it.title.english() })
        assertEquals(listOf("Mine", "Other"), ComingUp.days(all, emptyList(), noon, monday, everyShow = true).flatMap { it.entries }.map { it.title.english() })
    }

    @Test fun aShowsTimeIsSaidAndOrdersTheDay() {
        fun at(show: String, clock: Clock?) = UpcomingEpisode(ep(show, 1, 1, monday + 3), true, clock)
        val party = WatchParty("g", thursday8, thursday8, offsetMinutes = -300)
        val of = ComingUp.days(listOf(at("Any time", null), at("Late", Clock(21, 30)), at("Early", Clock(9, 0))), listOf(group(party, GroupSchedule())), noon, monday).single().entries
        assertEquals(listOf("9:00 AM · S1:E1", "Group Watch Session · 8:00 PM", "9:30 PM · S1:E1", "S1:E1"), of.map { it.detail().english() })
    }

    @Test fun airTimesAreReadHoweverTheyAreWritten() {
        fun clock(t: String?) = Airing(time = t).clock
        listOf("21:00", "9:00 PM", "9:00pm", "9 p.m.", "21:00:00", " 9PM ").forEach { assertEquals(Clock(21, 0), clock(it), it) }
        assertEquals(Clock(0, 30), clock("12:30 AM"))
        assertEquals(Clock(12, 0), clock("12 PM"))
        listOf(null, "", "TBA", "24:00", "13:00 PM", "9:75", "2100", "9").forEach { assertNull(clock(it), "$it") }
    }

    @Test fun daysOutsideTheWindowAreLeftOut() {
        val days = ComingUp.days(up(ep("A", 1, 1, monday - 1), ep("A", 1, 2, monday), ep("A", 1, 3, monday + 6), ep("A", 1, 4, monday + 7)), emptyList(), noon, monday, days = 7)
        assertEquals(listOf(monday, monday + 6), days.map { it.day })
    }

    @Test fun whatIsAlreadyHereSaysSo() {
        val e = ComingUp.days(up(ep("A", 1, 1, monday, missing = false)), emptyList(), noon, monday).single().entries.single()
        assertEquals("S1:E1 · In your library", e.detail().english())
    }

    @Test fun titlesThisDeviceMayNotShowAreLeftOutOfTheGroups() {
        val g = group(null, GroupSchedule(), listOf(GroupTitle("a", "Open"), GroupTitle("b", "Locked")))
        assertEquals(listOf("a"), ComingUp.shownGroups(listOf(g), setOf("a")).single().titles.map { it.id })
        assertTrue(ComingUp.shownGroups(listOf(g), emptySet()).isEmpty())
    }

    @Test fun todayIsTheUsersOwnDay() {
        // 8 pm on Monday in New York is Tuesday in UTC.
        val evening = (monday + 1) * dayMs
        assertEquals(monday, ComingUp.today(evening, -4 * hour))
        assertEquals(monday + 1, ComingUp.today(evening, 0))
        assertEquals("Today", ComingUp.dayLabel(monday, monday).english())
        assertEquals("Tomorrow", ComingUp.dayLabel(monday + 1, monday).english())
        assertEquals("Wed 12 Mar", ComingUp.dayLabel(monday + 2, monday).english())
    }

    private fun group(party: WatchParty?, schedule: GroupSchedule, titles: List<GroupTitle> = emptyList()) =
        WatchGroup("g", "s", "Severance", listOf(UserRef("u", "Sam")), 0, schedule = schedule, party = party, titleList = titles)

    /** Thursdays at 8 pm in a zone five hours behind UTC: Friday 01:00 UTC. */
    private val thursday8 = (monday + 4) * dayMs + hour
    private val thursdays = GroupSchedule(party = PartyTime(listOf(4), 20))

    @Test fun sessionsAreListedOnTheGroupsOwnDayWeekAfterWeek() {
        val party = WatchParty("g", thursday8, thursday8 + 30 * 60_000, partLabel = "S1:E4", offsetMinutes = -300)
        val found = ComingUp.days(emptyList(), listOf(group(party, thursdays)), noon, monday).flatMap { it.entries }
        assertEquals(listOf(3L, 10L, 17L, 24L), found.map { it.day - monday })
        // The first keeps its delay and its part; the later ones are at the usual time.
        assertEquals("Group Watch Session · 8:30 PM · S1:E4", found[0].detail().english())
        assertEquals("Group Watch Session · 8:00 PM", found[1].detail().english())
        assertTrue(found[0].title.english().contains("Sam"))
    }

    @Test fun aSkippedOrFinishedSessionIsLeftOut() {
        val skipped = WatchParty("g", thursday8, thursday8, skipped = true, offsetMinutes = -300)
        assertEquals(10L, ComingUp.days(emptyList(), listOf(group(skipped, thursdays)), noon, monday).first().day - monday)
        val over = WatchParty("g", noon - 5 * hour, noon - 5 * hour, offsetMinutes = 0)
        assertEquals(3L, ComingUp.days(emptyList(), listOf(group(over, thursdays)), noon, monday).first().day - monday)
        val away = WatchParty("g", thursday8, thursday8, iCantMake = true, offsetMinutes = -300)
        assertTrue(ComingUp.days(emptyList(), listOf(group(away, thursdays)), noon, monday).first().entries.single().detail().english().endsWith("You are not attending"))
    }

    @Test fun theNextPartOpensOnTheGroupsDay() {
        val g = group(null, GroupSchedule(hour = 20), listOf(GroupTitle("s", "Severance", "e5", thursday8, 4), GroupTitle("t", "The Bear", "e2", noon - hour, 1), GroupTitle("u", "Silo")))
        val found = ComingUp.days(emptyList(), listOf(g), noon, monday).flatMap { it.entries }
        assertEquals(listOf("s"), found.map { (it as PartOpens).titleId })
        assertEquals(3L, found.single().day - monday)
        assertEquals("Next part of Severance opens · 8:00 PM", found.single().detail().english())
    }

    @Test fun homesRowHasOneCardForEachShowAndDayAndNothingAlreadyHere() {
        val row = ComingUp.row(
            up(ep("B", 1, 2, monday + 1), ep("B", 1, 1, monday + 1), ep("B", 1, 3, monday + 2), ep("A", 1, 1, monday + 1), ep("C", 1, 1, monday, missing = false)) +
                up(ep("D", 1, 1, monday), followed = false),
            "app/coming_up", RowDisplay(), 20,
        )!!
        assertEquals(listOf("A-1-1", "B-1-1", "B-1-3"), row.items.map { it.id })
        assertNull(ComingUp.row(up(ep("D", 1, 1, monday), followed = false), "app/coming_up", RowDisplay(), 20))
    }

    /** A broadcast schedule the user is up to date with has its next title among the week's episodes, on its day; the calendar's card goes last. */
    @Test fun homesRowHasTheNextTitleOfABroadcastScheduleOnItsDay() {
        val round = MediaItem("r", "Silver Screen", ItemKind.MOVIE, playlistId = "p~broadcast", playlistCard = true)
        val row = ComingUp.row(up(ep("A", 1, 1, monday + 1), ep("B", 1, 1, monday + 3)), "app/coming_up", RowDisplay(), 20, listOf(monday + 2 to round))!!
        assertEquals(listOf("A-1-1", "r", "B-1-1"), row.items.map { it.id })
        assertEquals(listOf("r"), ComingUp.row(emptyList(), "app/coming_up", RowDisplay(), 20, listOf(monday + 2 to round))!!.items.map { it.id })
        assertTrue(ComingUp.isCalendar(ComingUp.withCalendar(ComingUp.withCalendar(row)).items.last()))
        assertEquals(4, ComingUp.withCalendar(ComingUp.withCalendar(row)).items.size)
        assertEquals(3, ComingUp.withCalendar(row.copy(comingUp = false)).items.size)
    }

    @Test fun aShowIsFollowedOnceBegunFavouriteOrInAGroup() {
        val show = MediaItem("s", "Show", ItemKind.SERIES)
        assertFalse(ComingUp.follows(show, emptySet()))
        assertTrue(ComingUp.follows(show, setOf("s")))
        assertTrue(ComingUp.follows(show.copy(user = UserState(isFavorite = true)), emptySet()))
        assertTrue(ComingUp.follows(show.copy(user = UserState(played = true)), emptySet()))
        assertTrue(ComingUp.follows(show.copy(user = UserState(playedPercentage = 4.0)), emptySet()))
    }

    /** What comes round on broadcast schedules, the user's own and a group's apart, in the four weeks and in a month years ahead. */
    @Test fun titlesOnBroadcastSchedulesComeUpOnTheirDays() {
        val will = WatchGroup("g", "p", "Reel", listOf(UserRef("u", "Will")), 0)
        val christmas = dev.nitrate.core.effects.Day(2027, 12, 23).epochDay
        val schedules = listOf(
            ScheduledPlaylist("p", "Reel in order", null, listOf(monday + 3 to ep("Reel", 1, 2, 0, missing = false), christmas to ep("Reel", 3, 9, 0, missing = false))),
            ScheduledPlaylist("p", "Reel in order", will, listOf(monday + 3 to ep("Reel", 1, 1, 0, missing = false), monday + 3 to ep("Gate", 1, 1, 0, missing = false))),
        )
        val soon = ComingUp.days(emptyList(), emptyList(), noon, monday, schedules = schedules).single()
        assertEquals(listOf("Reel S1:E2", "Reel S1:E1, Gate S1:E1"), soon.entries.map { it.title.english() })
        assertEquals(listOf("Reel in order", "Reel in order · Watch group with Will"), soon.entries.map { it.detail("Never shown").english() })
        assertEquals(2, soon.entries.map { it.key }.distinct().size)
        val month = ComingUpMonth(2027, 12)
        assertEquals(listOf(christmas), ComingUp.days(emptyList(), emptyList(), noon, month.firstDay, days = month.length, schedules = schedules).map { it.day })
    }

    @Test fun aMonthIsLaidOutInWeeks() {
        val march = ComingUpMonth.of(monday)
        assertEquals("March 2025", march.label.english())
        assertEquals(ComingUpMonth(2025, 2), march.plus(-1))
        assertEquals(ComingUpMonth(2026, 1), march.plus(10))
        // 1 March 2025 is a Saturday: the last of its week.
        assertEquals(listOf(null, null, null, null, null, null, march.firstDay), march.weeks.first())
        assertEquals(31, march.weeks.flatten().filterNotNull().size)
        assertTrue(march.weeks.all { it.size == 7 })
    }

    /** The week at a glance: from today on, no more lines than there's room for, and a session the user isn't going to left out of today's count. */
    @Test fun weekAtAGlance() {
        fun session(day: Long, going: Boolean) = SessionPlanned(day, "g", dev.nitrate.core.words.Words.plain("Will"), day * 86_400_000L, dev.nitrate.core.words.Words.plain("8:00 PM"), null, going)
        fun round(day: Long, id: String) = TitlesComeRound(day, id, id, null, null, emptyList())
        val week = ComingUpWeek(listOf(ComingUpDay(10, listOf(round(10, "past"))), ComingUpDay(11, listOf(session(11, false), round(11, "a"))), ComingUpDay(13, listOf(round(13, "b"), round(13, "c")))))
        assertEquals(1, week.countOn(11))
        assertEquals(0, week.countOn(12))
        assertNull(week.todayWords(12))
        val (days, more) = week.from(11, lines = 3)
        assertEquals(listOf(11L to 2, 13L to 1), days.map { it.day to it.entries.size })
        assertEquals(1, more)
        assertEquals(0, week.from(11).second)
    }

    /** A session going on now heads today, in place of the one planned, and the stop says so; other days are as they were. */
    @Test fun aLiveSessionHeadsToday() {
        val group = WatchGroup("g", "s", "Reel", listOf(UserRef("u", "Will")), 0)
        fun planned(day: Long, id: String) = SessionPlanned(day, id, dev.nitrate.core.words.Words.plain(id), day * 86_400_000L, dev.nitrate.core.words.Words.plain("8:00 PM"), null, going = true)
        val live = dev.nitrate.core.partners.GroupWatchSession("s1", "g", "e4", "S1:E4", "Reel", "Will", false, dev.nitrate.core.partners.GroupWatchSession.PLAYING, 0, 0, 0, false, 0, emptyList(), false, 0)
        val days = listOf(ComingUpDay(11, listOf(planned(11, "other"), planned(11, "g"))), ComingUpDay(12, listOf(planned(12, "g"))))
        val now = ComingUp.withLive(days, listOf(live), listOf(group), 11)
        assertEquals(listOf("g" to true, "other" to false), now.first().entries.map { it as SessionPlanned; it.groupId to it.live })
        assertEquals(days[1], now[1])
        assertEquals("Live now", ComingUpWeek(now).todayWords(11)?.english())
        assertTrue(now.first().entries.first().detail("Reel").english().startsWith("Live now · "))
        assertFalse("8:00" in now.first().entries.first().detail("Reel").english())
        // With nothing else on today it's a day of its own; one of a group that isn't shown is left out.
        assertEquals(listOf(10L, 11L, 12L), ComingUp.withLive(days, listOf(live), listOf(group), 10).map { it.day })
        assertEquals(days, ComingUp.withLive(days, listOf(live), emptyList(), 11))
        assertEquals(days, ComingUp.withLive(days, emptyList(), listOf(group), 11))
    }
}
