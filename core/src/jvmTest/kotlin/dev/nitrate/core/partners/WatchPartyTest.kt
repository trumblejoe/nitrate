package dev.nitrate.core.partners

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.writing.UserRef
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.nitrate.core.words.assertEquals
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
        assertEquals("Every Thursday, 7:00 PM, Group Watch Session Fridays at 9:00 PM", s.label?.english())
        assertEquals("Group Watch Session Fridays at 9:00 PM", s.partyLabel?.english())
        assertTrue(GroupSchedule(party = PartyTime(listOf(5))).kept)
        assertFalse(GroupSchedule(party = PartyTime(listOf(5))).active)
        assertTrue(GroupSchedule(party = PartyTime(listOf(5))).terms.english().contains("Group Watch Session Fridays at 8:00 PM"))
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
        assertEquals("Tonight's Group Watch Session is off", party.copy(skipped = true).line(ms("2026-11-19T18:00:00Z"))?.english())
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
        assertEquals("Suzy cannot make it tonight. Start the Group Watch Session without them? Suzy will fall behind.", without.text?.english())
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
        assertEquals("Watch live · Tonight 8:15 PM · S1:E4 · Postpone… · Not tonight", c.label?.english())
    }

    /** Its time gone by and nobody started it: the card says when it was for, not "tonight"; started and over, nothing. */
    @Test
    fun aSessionWhoseTimeHasPassedSaysSo() {
        val p = WatchParty("g1", thursday8pm, thursday8pm + 15 * 60_000)
        assertEquals("Tonight 8:15 PM", p.liveAt(p.startsAtMs - 1)?.english())
        assertNull(p.missed(p.startsAtMs - 1))
        assertNull(p.liveAt(p.startsAtMs + 60_000))
        assertEquals("Live session was set for 8:15 PM", p.missed(p.startsAtMs + 60_000)?.english())
        assertNull(p.copy(started = true).missed(p.startsAtMs + 60_000))
        assertNull(p.missed(p.startsAtMs + 24 * 3_600_000L))
    }
}
