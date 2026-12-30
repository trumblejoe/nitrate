package dev.raven.core.partners

import dev.raven.core.words.Words
import dev.raven.core.words.english
import dev.raven.core.words.english
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.writing.UserRef
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.raven.core.words.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WatchPartyTest {
    private fun ms(iso: String) = Instant.parse(iso).toEpochMilli()

    // Thursday 19 November 2026.
    private val thursday8pm = ms("2026-11-19T20:00:00Z")

    @Test
    fun partyTimeLabels() {
        assertEquals("Thursdays at 8:00 PM", PartyTime(listOf(4)).label?.english())
        assertEquals("Mondays and Thursdays at 8:30 PM", PartyTime(listOf(4, 1), 20, 30).label?.english())
        assertEquals("Every day at 7:00 PM", PartyTime((0..6).toList(), 19).label?.english())
        val s = GroupSchedule(GroupSchedule.WEEKLY, day = 4, hour = 19, party = PartyTime(listOf(5), 21))
        assertEquals("Every Thursday, 7:00 PM, Live Group Session: Fridays at 9:00 PM", s.label?.english())
        assertEquals("Live Group Session: Fridays at 9:00 PM", s.partyLabel?.english())
        assertTrue(GroupSchedule(party = PartyTime(listOf(5))).kept)
        assertFalse(GroupSchedule(party = PartyTime(listOf(5))).active)
        assertTrue(GroupSchedule(party = PartyTime(listOf(5))).terms.english().contains("Live Group Session: Fridays at 8:00 PM"))
        assertEquals("", GroupSchedule().terms?.english())
    }

    @Test
    fun nextOccurrenceAcrossWeekdaysAndOffset() {
        val p = PartyTime(listOf(1, 4), 20)
        // From Thursday noon UTC: tonight 8pm UTC; from just after it, Monday.
        assertEquals(thursday8pm, p.nextAfter(ms("2026-11-19T12:00:00Z"), 0))
        assertEquals(ms("2026-11-23T20:00:00Z"), p.nextAfter(thursday8pm, 0))
        // New York in winter (UTC−5): Thursday 8pm there is 01:00 UTC on Friday.
        assertEquals(ms("2026-11-20T01:00:00Z"), p.nextAfter(ms("2026-11-19T12:00:00Z"), -300))
        // East of UTC (+9): Thursday 8pm there was 11:00 UTC; from noon UTC it's Monday's.
        assertEquals(ms("2026-11-23T11:00:00Z"), p.nextAfter(ms("2026-11-19T12:00:00Z"), 540))
        assertNull(PartyTime(emptyList()).nextAfter(0, 0))
    }

    @Test
    fun reminderTimes() {
        val party = WatchParty("g", thursday8pm, thursday8pm + 15 * 60_000, nextAtMs = thursday8pm + 7 * PartyTime.DAY_MS)
        assertEquals(thursday8pm, party.reminderAtMs)
        assertEquals(thursday8pm, party.nextReminderAt(ms("2026-11-19T18:00:00Z")))
        // Past it, or not going: next week's.
        assertEquals(thursday8pm + 7 * PartyTime.DAY_MS - WatchParty.LEAD_MS, party.nextReminderAt(thursday8pm + 1))
        assertEquals(thursday8pm + 7 * PartyTime.DAY_MS - WatchParty.LEAD_MS, party.copy(skipped = true).nextReminderAt(0))
        assertEquals(thursday8pm + 7 * PartyTime.DAY_MS - WatchParty.LEAD_MS, party.copy(iCantMake = true).nextReminderAt(0))
        assertEquals("8:15 PM", party.clock?.english())
        assertEquals("8:15 PM", party.copy(startsAtMs = ms("2026-11-20T01:15:00Z"), offsetMinutes = -300).clock?.english())
        assertTrue(party.joinable(thursday8pm))
        assertFalse(party.joinable(ms("2026-11-19T18:00:00Z")))
        assertEquals("Watch live · Tonight 8:15 PM · S1:E4", party.copy(partLabel = "S1:E4").line(ms("2026-11-19T18:00:00Z"))?.english())
        assertEquals("Watch live · Thursday 8:15 PM", party.line(ms("2026-11-16T18:00:00Z"))?.english())
        assertEquals("Tonight's Live Group Session is off", party.copy(skipped = true).line(ms("2026-11-19T18:00:00Z"))?.english())
    }

    @Test
    fun readsTheCompanionsMessage() {
        val text = """
            {"Kind":"pushed","GroupId":"8f0c7a6e1d2b4c3a9e8f7d6c5b4a3920","SeriesName":"Bear","Others":["Tommy","Suzy"],"ByName":"Suzy","ByMe":false,"Minutes":15,
             "Party":{"GroupId":"8f0c7a6e-1d2b-4c3a-9e8f-7d6c5b4a3920","At":"2026-11-19T20:00:00+00:00","StartsAt":"2026-11-19T15:15:00-05:00",
               "PartId":"11111111-2222-3333-4444-555555555555","PartLabel":"S1:E4","Pushes":[{"Name":"Suzy","Minutes":15,"Mine":false}],
               "CanPushBack":true,"Request":null,"CantMake":[],"ICantMake":false,"Skipped":false,"Started":false,"StartedBy":null,"SessionId":null,
               "NextAt":"2026-11-26T20:00:00+00:00","OffsetMinutes":0,"Extra":1}}
        """.trimIndent()
        val news = PartyNews.decode(text)!!
        assertEquals(PartyNews.PUSHED, news.kind)
        assertEquals("8f0c7a6e-1d2b-4c3a-9e8f-7d6c5b4a3920", news.groupId)
        assertEquals(listOf("Tommy", "Suzy"), news.others)
        val p = news.party!!
        assertEquals(ms("2026-11-19T20:15:00Z"), p.startsAtMs)
        assertEquals("S1:E4", p.partLabel)
        assertEquals(listOf(PartyDelay("Suzy", 15, false)), p.delays)
        assertNull(PartyNews.decode("Hello"))
    }

    private fun news(kind: String, party: WatchParty, byMe: Boolean = false, minutes: Int = 0) =
        PartyNews(kind, "g", "Bear", listOf("Tommy", "Suzy"), "Suzy", byMe, minutes, party)

    @Test
    fun promptsSayWhatTheyShould() {
        val p = WatchParty("g", thursday8pm, thursday8pm, partLabel = "S1:E4")
        val reminder = PartyPrompt.of(news(PartyNews.REMINDER, p))!!
        assertEquals("Watch live with Tommy & Suzy · 8:00 PM · S1:E4", reminder.text?.english())
        assertEquals(listOf("Join", "+15 min", "+30 min", "+60 min", "Not tonight", "Cannot make it"), reminder.choices.map { it.label }?.english())
        assertEquals(listOf("Join", "Not tonight"), PartyPrompt.of(news(PartyNews.REMINDER, p), easy = true)!!.choices.map { it.label }?.english())
        // +15 used: not offered again.
        assertFalse(PartyPrompt.of(news(PartyNews.REMINDER, p.copy(canPushBack = false)))!!.choices.contains(PartyChoice.Later(15)))
        // Not going: no reminder.
        assertNull(PartyPrompt.of(news(PartyNews.REMINDER, p.copy(skipped = true))))

        val pushed = PartyPrompt.of(news(PartyNews.PUSHED, p.copy(startsAtMs = thursday8pm + 15 * 60_000), minutes = 15))!!
        assertEquals("Suzy postponed it by 15 min (now 8:15 PM).", pushed.text?.english())
        assertNull(PartyPrompt.of(news(PartyNews.PUSHED, p, byMe = true, minutes = 15)))

        val ask = PartyAsk("r", "Suzy", PartyAsk.LATER, 30, listOf("Suzy"), emptyList(), voted = false, mine = false)
        val asked = PartyPrompt.of(news(PartyNews.ASKED, p.copy(ask = ask)))!!
        assertEquals("Suzy asks to postpone by 30 minutes. Agree?", asked.text?.english())
        assertEquals(listOf(PartyChoice.Vote("r", true), PartyChoice.Vote("r", false)), asked.choices)
        assertNull(PartyPrompt.of(news(PartyNews.ASKED, p.copy(ask = ask.copy(voted = true)))))
        // While someone else's request waits, only they can ask: the reminder offers the vote instead.
        val withAsk = PartyPrompt.of(news(PartyNews.REMINDER, p.copy(ask = ask)))!!
        assertEquals(listOf("Join", "+15 min", "Cannot make it", "Yes", "No"), withAsk.choices.map { it.label }?.english())

        val without = PartyPrompt.of(news(PartyNews.WITHOUT, p.copy(cantMake = listOf("Suzy"))))!!
        assertEquals("Suzy cannot make it tonight. Start the Live Group Session without them? Suzy will fall behind.", without.text?.english())
        assertEquals(listOf(PartyChoice.Join, PartyChoice.NotTonight), without.choices)
        assertNull(PartyPrompt.of(news(PartyNews.WITHOUT, p.copy(cantMake = listOf("Suzy"), iCantMake = true))))
        assertNull(PartyPrompt.of(news(PartyNews.CHANGED, p)))
        assertEquals("Tommy, Suzy & Kim", PartyPrompt.names(listOf("Tommy", "Suzy", "Kim"))?.english())
    }

    @Test
    fun cardChoicesShowTheParty() {
        val party = WatchParty("g1", thursday8pm, thursday8pm + 15 * 60_000, partLabel = "S1:E4")
        val group = WatchGroup("g1", "show", "Bear", listOf(UserRef("u2", "Tommy")), 0, GroupSchedule(party = PartyTime(listOf(4))), party = party)
        val info = PartnersInfo(listOf(group), emptyList(), emptyList())
        val show = MediaItem("show", "Bear", ItemKind.SERIES)
        val choices = TogetherRow.choices(show, info, emptyMap(), emptyList(), canWatchNow = false, ownSpoilers = emptySet(), nowMs = ms("2026-11-19T18:00:00Z"))
        val c = choices.filterIsInstance<TogetherChoice.Party>().single()
        assertEquals("Watch live · Tonight 8:15 PM · S1:E4…", c.label?.english())
    }

    /** Its time has come: it's ready for someone to start for three hours, and an app opened in the first still asks; started, nothing. */
    @Test
    fun aSessionWhoseTimeHasComeIsReadyToStart() {
        val p = WatchParty("g1", thursday8pm, thursday8pm + 15 * 60_000, partId = "m1", partLabel = "Dune")
        assertEquals("Tonight 8:15 PM", p.liveAt(p.startsAtMs - 1)?.english())
        assertFalse(p.ready(p.startsAtMs - 1))
        assertNull(p.liveAt(p.startsAtMs + 60_000))
        assertTrue(p.ready(p.startsAtMs + 60_000))
        assertEquals("Watch live · Ready to start · Dune", p.line(p.startsAtMs + 60_000).english())
        assertEquals("Watch live · Choose what to watch", p.copy(partId = null, partLabel = null).line(p.startsAtMs).english())
        assertFalse(p.copy(started = true).ready(p.startsAtMs + 60_000) || p.copy(iCantMake = true).ready(p.startsAtMs) || p.ready(p.startsAtMs + 24 * 3_600_000L))
        assertEquals(listOf(false, true, true, false), listOf(-16, -15, 59, 60).map { p.asksNow(p.startsAtMs + it * 60_000L) })
    }

    /** At its start time: start it, or something else; the user has watched it and Suzy hasn't; and with nothing new, something else first. */
    @Test
    fun atItsStartTheGroupIsAskedToStartIt() {
        val p = WatchParty("g", thursday8pm, thursday8pm, partId = "m1", partLabel = "Dune", seen = true, notSeenBy = listOf("Suzy"))
        val ready = PartyPrompt.of(news(PartyNews.START, p), canChoose = true)!!
        assertEquals("Your live session is ready to start", ready.title.english())
        assertEquals("Watch live with Tommy & Suzy · 8:00 PM · Dune\nYou have already watched this. Not yet watched by Suzy.", ready.text.english())
        assertEquals(listOf(PartyChoice.Start, PartyChoice.Another, PartyChoice.CantMake), ready.choices)
        assertEquals(listOf<PartyChoice>(PartyChoice.Start), PartyPrompt.of(news(PartyNews.START, p), easy = true, canChoose = true)!!.choices)
        assertNull(PartyPrompt.of(news(PartyNews.START, p.copy(started = true))))
        assertNull(PartyPrompt.of(news(PartyNews.START, p.copy(iCantMake = true))))
        // Opened by hand once its time has come: the same.
        assertEquals(ready, PartyPrompt.of(news(PartyNews.OPEN, p), nowMs = thursday8pm, canChoose = true))
        val nothing = PartyPrompt.of(news(PartyNews.START, p.copy(partId = null, partLabel = null)), canChoose = true)!!
        assertEquals(listOf(PartyChoice.Another, PartyChoice.CantMake), nothing.choices)
        assertTrue("nothing new" in nothing.text.english())
        assertEquals(PartyChoice.Another, PartyPrompt.of(news(PartyNews.REMINDER, p.copy(partId = null)), canChoose = true)!!.choices.first())
        // An episode goes by its show, a film of a collection by itself.
        val episode = PartyOption("g~s", "s", "Bear", "e4", "S1:E4", seen = true)
        assertEquals(listOf("s", "Bear", "S1:E4 · Watched by everyone"), listOf(episode.coverId, episode.name, episode.note?.english()))
        val film = PartyOption("g~b", "b", "Films", "m1", "Dune")
        assertEquals(listOf("m1", "Dune", null), listOf(film.coverId, film.name, film.note))
    }

    private val bear = GroupTitle("bear", "Bear")
    private val dune = GroupTitle("dune", "Dune")

    /** Several titles share one session, take turns, or have one each. */
    @Test fun sessionsAreSharedOutAmongTitles() {
        val one = PartyTime(listOf(4))
        assertEquals("Thursdays at 8:00 PM, each title in turn", one.sharing(PartyTime.TURNS, listOf(bear, dune)).label.english())
        val each = one.sharing(PartyTime.EACH, listOf(bear, dune))
        // On days of their own to begin with.
        assertEquals("Bear (Thursdays at 8:00 PM) and Dune (Fridays at 8:00 PM)", each.label.english())
        assertEquals(listOf(5), each.of("dune")!!.days)
        assertNull(each.of("other"))
        val s = GroupSchedule(party = each)
        assertEquals("Live Group Sessions: Bear (Thursdays at 8:00 PM) and Dune (Fridays at 8:00 PM)", s.partyLabel!!.english())
        // A title without days has none; with none left there is no session at all.
        val without = each.with(bear, PartyTime(emptyList()))
        assertEquals("Dune (Fridays at 8:00 PM)", without.label.english())
        assertFalse(GroupSchedule(party = without.with(dune, PartyTime(emptyList()))).kept)
        assertEquals(PartyTime(listOf(5)), without.sharing(PartyTime.ONE, listOf(bear, dune)))
    }

    @Test fun whichTitleTheNextSessionPlaysCanBeChosenFromAnothersPage() {
        val schedule = GroupSchedule(party = PartyTime(listOf(4)))
        val both = listOf(bear, dune)
        val party = WatchParty("g", thursday8pm, thursday8pm, partId = "e4", partLabel = "S1:E4", runId = "g~bear", playsTitle = "Bear")
        fun info(p: WatchParty = party, s: GroupSchedule = schedule, live: List<GroupWatchSession> = emptyList()) = PartnersInfo(
            both.map { WatchGroup("g~${it.id}", it.id, it.name, listOf(UserRef("u2", "Tommy")), 0, s, party = p, titleList = listOf(it), groupTitles = both) }, emptyList(), emptyList(), live,
        )
        val now = thursday8pm - 3_600_000
        fun can(i: PartnersInfo, title: Int = 1, next: Boolean = true) = SessionTitles.canChoose(i.groups[title], next, i, now)
        assertTrue(can(info()))
        assertFalse(can(info(), title = 0), "it plays this one already")
        assertFalse(can(info(), next = false), "all watched")
        assertFalse(can(info(party.copy(started = true))))
        assertFalse(can(info(party.copy(skipped = true))))
        assertFalse(can(info(s = GroupSchedule(party = PartyTime(listOf(4), titles = PartyTime.TURNS)))), "the schedule decides")
        val live = GroupWatchSession("ws", "g", "d1", null, "Dune", "Tommy", false, GroupWatchSession.PLAYING, null, 0, 0, false, 0, emptyList(), false, 0, runId = "g~dune")
        assertFalse(can(info(live = listOf(live))), "one is going on")
        fun marked(i: PartnersInfo) = i.groups.filter { SessionTitles.plays(it, i, now) }.map { it.seriesName }
        assertEquals(listOf("Bear"), marked(info()))
        assertEquals(listOf("Dune"), marked(info(live = listOf(live))))

        val said = PartyPrompt.of(PartyNews(PartyNews.REMINDER, "g", "Bear", listOf("Tommy"), null, false, 0, party.copy(runId = "g~dune", playsTitle = "Dune", partLabel = "Part One", chosenBy = "Tommy")))!!
        assertTrue(said.text.english().contains("Part One · from Dune"), said.text.english())
        assertTrue(said.text.english().contains("Tommy chose this title."))
    }

    /** Where each title has its own, reminders and Coming up have a session for each. */
    @Test fun eachTitlesSessionIsItsOwn() {
        val schedule = GroupSchedule(party = PartyTime(listOf(4)).sharing(PartyTime.EACH, listOf(bear, dune)))
        val both = listOf(dune, bear)
        val info = PartnersInfo(both.map {
            val at = if (it == bear) thursday8pm else thursday8pm + PartyTime.DAY_MS
            WatchGroup("g~${it.id}", it.id, it.name, listOf(UserRef("u2", "Tommy")), 0, schedule, party = WatchParty("g~${it.id}", at, at), titleList = listOf(it), groupTitles = both)
        }, emptyList(), emptyList())
        assertEquals("g~bear", info.whole.single().party!!.groupId)
        assertEquals(listOf("g~bear" to "Bear", "g~dune" to "Dune"), info.sessions.map { it.id to it.seriesName })
        val planned = dev.raven.core.comingup.ComingUp.days(emptyList(), info.whole, thursday8pm - 3_600_000, (thursday8pm - 3_600_000).floorDiv(PartyTime.DAY_MS), days = 9)
            .flatMap { it.entries }.filterIsInstance<dev.raven.core.comingup.SessionPlanned>()
        assertEquals(listOf("g~bear", "g~dune", "g~bear", "g~dune"), planned.map { it.groupId })
        assertEquals("Bear", dev.raven.core.comingup.ComingUpPage(emptyList(), info.whole, both.associate { it.id to dev.raven.core.model.MediaItem(it.id, it.name, dev.raven.core.model.ItemKind.SERIES) }).pictureOf(planned[0])!!.name)
    }

    /** What the Companion says about sessions of several titles, read, and a schedule sent back the same. */
    @Test fun theCompanionsWordsAreRead() {
        val news = PartyNews.decode("""{"Kind":"reminder","GroupId":"g~dune","SeriesName":"Dune","Party":{"GroupId":"g~dune","At":"2026-11-19T20:00:00Z","StartsAt":"2026-11-19T20:00:00Z","RunId":"g~dune","PlaysTitle":"Dune","ChosenBy":"joe","ChosenByMe":true}}""")!!
        assertEquals(listOf("g~dune", "Dune", "joe", true), news.party!!.let { listOf(it.groupId, it.playsTitle, it.chosenBy, it.chosenByMe) })
        val s = SessionNews.decode("""{"Kind":"session","GroupId":"g","Event":"choosing","Session":{"Id":"ws","GroupId":"g","ItemId":"e1","RunId":"g~bear","Continues":true,"Choosing":{"Until":"1970-01-01T00:01:00Z","Options":[{"RunId":"g~dune","TitleId":"dune","Title":"Dune","PartId":"d1","PartLabel":"Part One"}]}}}""")!!.session
        assertTrue(s.continues)
        assertEquals(SessionChoosing(60_000, listOf(SessionOption("g~dune", "dune", "Dune", "d1", "Part One"))), s.choosing)
        val ask = ScheduleNews.decode("""{"Kind":"schedule-ask","GroupId":"g","ChangeId":"c","FromName":"sam","Proposed":{"Cadence":"binge","Party":{"Days":[],"Titles":"each","Each":[{"TitleId":"dune","Name":"Dune","Days":[5],"Hour":21}]}}}""")!!
        assertEquals("Live Group Sessions: Dune (Fridays at 9:00 PM)", ask.proposed.partyLabel!!.english())
    }

    /** A session with each release comes round as the pace does, not once a week. */
    @Test fun sessionsFollowTheReleases() {
        val day = PartyTime.DAY_MS
        val time = PartyTime(emptyList(), 20, withReleases = true)
        fun after(s: GroupSchedule, from: Long = thursday8pm) = (s.copy(party = time).sessionAfter(null, from, 0)!! - from) / day
        assertEquals(1L, after(GroupSchedule(GroupSchedule.DAILY)))
        assertEquals(3L, after(GroupSchedule(GroupSchedule.EVERY_FEW_DAYS, everyDays = 3)))
        assertEquals(4L, after(GroupSchedule(GroupSchedule.WEEKLY, weekdays = listOf(1, 4))))
        // Every other week: the rest of this one, then the one after next.
        assertEquals(1L, after(GroupSchedule(GroupSchedule.WEEKLY, weekdays = listOf(4, 5), everyWeeks = 2)))
        assertEquals(13L, after(GroupSchedule(GroupSchedule.WEEKLY, weekdays = listOf(4, 5), everyWeeks = 2), thursday8pm + day))
        // 19 November, then 1 December.
        assertEquals(12L, after(GroupSchedule(GroupSchedule.MONTHLY, monthDay = 1)))
        assertNull(GroupSchedule(party = time).sessionAfter(null, thursday8pm, 0))
        assertEquals("With each release at 8:00 PM", time.label.english())
        assertTrue(time.set)
        // Back to everything at once: no releases to follow.
        assertNull(GroupSchedule(GroupSchedule.DAILY, party = time).picked(GroupSchedule.BINGE).party)
        assertEquals(PartyTime(listOf(4)), GroupSchedule(GroupSchedule.DAILY, party = PartyTime(listOf(4))).picked(GroupSchedule.BINGE).party)
    }

    @Test fun theDaysLineOffersEveryDayAndEachRelease() {
        val daily = GroupSchedule(GroupSchedule.DAILY, hour = 21, minute = 15)
        fun names(p: PartyTime, s: GroupSchedule, releases: Boolean = true) = p.answers(s, releases).map { it.first.english() }
        val none = PartyTime(emptyList())
        assertEquals(listOf("None", "Every day", "With each release"), names(none, daily))
        assertEquals(listOf("None", "Every day"), names(none, GroupSchedule()))
        assertEquals(listOf("None", "Every day"), names(none, daily, releases = false))
        assertEquals((0..6).toList(), none.answers(daily, true)[1].third.days)
        // From none, at the time parts open; from another day, its time kept.
        assertEquals(PartyTime(emptyList(), 21, 15, withReleases = true), none.answers(daily, true)[2].third)
        assertEquals(PartyTime(emptyList(), 20, withReleases = true), PartyTime(listOf(4)).answers(daily, true)[2].third)
        assertEquals(listOf(false, false, true), PartyTime(emptyList(), withReleases = true).answers(daily, true).map { it.second })
        assertEquals(PartyTime(listOf(2)), PartyTime(emptyList(), withReleases = true).toggled(2))
        // One each, on the same days: an hour apart.
        val titles = listOf(GroupTitle("a", "A"), GroupTitle("b", "B"))
        assertEquals(listOf(20, 21), PartyTime(emptyList(), 20, withReleases = true).sharing(PartyTime.EACH, titles).each.map { it.time.hour })
    }
}
