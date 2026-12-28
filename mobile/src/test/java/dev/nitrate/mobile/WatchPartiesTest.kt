package dev.nitrate.mobile

import dev.nitrate.android.partners.WatchParties
import dev.nitrate.core.MediaServer
import dev.nitrate.core.partners.PartyChoice
import dev.nitrate.core.partners.PartyNews
import dev.nitrate.core.partners.PartyOption
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.partners.WatchParty
import dev.nitrate.core.writing.UserRef
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A session's prompts reach an app that wasn't there as they were sent, and what it plays can be chosen. */
class WatchPartiesTest {
    private val start = 1_800_000_000_000L
    private var now = start - 20 * 60_000L
    private val party = WatchParty("g1", start, start, partId = "m1", partLabel = "Nitrate")
    private fun group(p: WatchParty = party) = WatchGroup("g1", "b1", "Films", listOf(UserRef("user-2", "Will")), 0, party = p)
    private var chosen: Pair<String, String>? = null
    private val server = object : MediaServer by FakeServer() {
        override suspend fun partyChoices(groupId: String) = listOf(PartyOption("g1~b1", "b1", "Films", "m2", "Safety Film", seen = true))
        override suspend fun partyPart(runId: String, partId: String): WatchParty {
            chosen = runId to partId
            return party.copy(partId = partId, partLabel = "Safety Film", chosenByMe = true)
        }
    }
    private val parties = WatchParties(server, { listOf(group()) }, { _, _ -> }, {}, canChoose = { true }, now = { now })
    private fun look(p: WatchParty = party, live: Boolean = false) = parties.look(listOf(group(p))) { live }

    @Test fun anAppThatMissedTheNewsAsksOnceBeforeAndOnceFromTheStart() {
        look()
        assertNull(parties.asking.value)
        now = start - 5 * 60_000L
        look()
        assertEquals(PartyNews.REMINDER, parties.asking.value?.kind)
        parties.dismiss()
        look()
        assertNull(parties.asking.value)
        now = start + 3 * 60_000L
        look(live = true)
        look(party.copy(started = true))
        assertNull(parties.asking.value)
        look()
        assertEquals(PartyNews.START, parties.asking.value?.kind)
        parties.dismiss()
        // Its own news comes after all: that's asked, and then nothing more.
        parties.heard(PartyNews(PartyNews.START, "g1", "Films", listOf("Will"), null, false, 0, party))
        assertEquals(PartyNews.START, parties.asking.value?.kind)
        // Will has started it: its own news asks to join.
        parties.heard(PartyNews(PartyNews.CHANGED, "g1", "Films", listOf("Will"), "Will", false, 0, party.copy(started = true)))
        assertNull(parties.asking.value)
    }

    @Test fun somethingElseIsChosenAndTheQuestionComesBackWithIt() = runBlocking {
        now = start
        look()
        val news = parties.asking.value!!
        parties.choose(news, PartyChoice.Another)
        assertEquals(listOf("m2"), parties.options.value?.map { it.partId })
        assertNull(parties.pick(parties.options.value!!.single()))
        assertEquals("g1~b1" to "m2", chosen)
        assertNull(parties.options.value)
        assertEquals("m2", parties.asking.value?.party?.partId)
        assertEquals(PartyChoice.Start, parties.prompt(parties.asking.value!!)?.choices?.first())
    }
}
