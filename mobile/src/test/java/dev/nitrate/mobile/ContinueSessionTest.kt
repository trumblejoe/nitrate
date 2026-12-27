package dev.nitrate.mobile

import dev.nitrate.android.partners.GroupSessions
import dev.nitrate.android.partners.SessionOpen
import dev.nitrate.android.partners.SessionPlayback
import dev.nitrate.core.MediaServer
import dev.nitrate.core.partners.SessionNews
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One live session for several titles: as a part ends, someone in it chooses what the group goes on with. */
class ContinueSessionTest {
    // No server time in the answers (0): one fixed time read later as "now" would hold the choice up by however slow the machine is.
    private val fake = FakeServer().apply {
        watchSessionState = sampleSession(joined = true).copy(runId = "g1~s1", continues = true, serverTimeMs = 0)
        continueWith = sampleOptions()
    }
    private val left = mutableListOf<String>()
    private val server = object : MediaServer by fake {
        override suspend fun leaveWatchSession(sessionId: String) { left += sessionId }
    }
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val sessions = GroupSessions(server, scope) { System.currentTimeMillis() }
    private val opened = mutableListOf<SessionOpen>()

    init { scope.launch { sessions.openRequests.collect { opened += it } } }

    @After fun done() = scope.cancel()

    /** The session joined, its player open and its part over: what the prompt offers is up. */
    private suspend fun ended(): Pair<SessionPlayback, Deferred<Boolean>> {
        assertNull(sessions.join("ws1"))
        val player = SessionPlayback(sessions, scope, "s1e2", { System.currentTimeMillis() }, { 0 }, { false }, {}, {}, {}).also { it.begin() }
        assertTrue(sessions.rollsOn("s1e2"))
        val on = scope.async { sessions.next() }
        withTimeout(5_000) { while (sessions.choosing.value == null) delay(5) }
        return player to on
    }

    @Test fun theChoiceOpensForTheSessionWhichCarriesOn() = runBlocking {
        val (player, on) = ended()
        assertEquals(listOf("The Night Reel", "Nitrate"), sessions.choosing.value!!.options.map { it.title })
        assertNull(sessions.continueWith(sessions.choosing.value!!.options[1]))
        assertTrue(on.await())
        player.close()
        assertEquals(SessionOpen("m1", 0), opened.last())
        assertEquals("g1~m1", sessions.current.value?.runId)
        assertNull(sessions.choosing.value)
        assertTrue(left.isEmpty())
    }

    @Test fun someoneElsesChoiceIsFollowed() = runBlocking {
        val (player, on) = ended()
        val ahead = fake.continueWatchSession("ws1", 0, "g1~s1").session
        sessions.heard(SessionNews(SessionNews.NEXT, "g1", "The Night Reel", listOf("Will"), "Will", false, 0, ahead))
        assertTrue(on.await())
        player.close()
        assertEquals(SessionOpen("s1e3", 0), opened.last())
        assertTrue(left.isEmpty())
    }

    @Test fun withNoChoiceOrPutAwayThePlayerCloses() = runBlocking {
        fake.chooseForMs = 50
        assertNull(sessions.join("ws1"))
        // The server ends it as the time runs out.
        val on = scope.async { sessions.next() }
        fake.watchSessionState = fake.watchSessionState!!.copy(choosing = null)
        assertFalse(withTimeout(5_000) { on.await() })
        assertNull(sessions.choosing.value)

        fake.chooseForMs = 60_000
        fake.watchSessionState = fake.sampleSession(joined = true).copy(runId = "g1~s1", continues = true, serverTimeMs = 0)
        val (player, second) = ended()
        sessions.endForMe()
        assertFalse(second.await())
        player.close()
        assertEquals(listOf("ws1"), left)
    }

    @Test fun withNothingLeftToChooseItIsOver() = runBlocking {
        fake.continueWith = emptyList()
        assertNull(sessions.join("ws1"))
        assertFalse(sessions.next())
        assertNull(sessions.choosing.value)
    }
}
