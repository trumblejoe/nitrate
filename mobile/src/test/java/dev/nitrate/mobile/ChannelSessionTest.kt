package dev.nitrate.mobile

import dev.nitrate.android.partners.GroupSessions
import dev.nitrate.android.partners.SessionOpen
import dev.nitrate.android.partners.SessionPlayback
import dev.nitrate.core.MediaServer
import dev.nitrate.core.partners.GroupWatchSession
import dev.nitrate.core.partners.SessionChoice
import dev.nitrate.core.partners.SessionNews
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A group watching an ordinary channel live, as this device's player goes from program to program. */
class ChannelSessionTest {
    private val fake = FakeServer()
    private val left = mutableListOf<String>()
    private val server = object : MediaServer by fake {
        override suspend fun leaveWatchSession(sessionId: String) { left += sessionId }
    }
    private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
    private val sessions = GroupSessions(server, scope) { System.currentTimeMillis() }
    private val opened = mutableListOf<SessionOpen>()

    init { scope.launch { sessions.openRequests.collect { opened += it } } }

    @After fun done() = scope.cancel()

    private fun player(item: String) = SessionPlayback(sessions, scope, item, { System.currentTimeMillis() }, { 0 }, { false }, {}, {}, {}).also { it.begin() }

    private fun news(s: GroupWatchSession, event: String) =
        sessions.heard(SessionNews(event, s.groupId, s.title, listOf("Will"), "Will", false, 0, s))

    @Test fun tuningInOpensWhatIsOnWhereItHasGotTo() = runBlocking {
        assertNull(sessions.tuneIn("g1", "c1"))
        assertEquals(listOf(SessionOpen("s1e2", 600_000)), opened)
        assertTrue(sessions.rollsOn("s1e2"))
        assertFalse(sessions.rollsOn("m1"))
    }

    @Test fun theGroupsSessionOnSomethingElseIsNotJoined() = runBlocking {
        fake.watchSessionState = fake.sampleSession()
        assertTrue(sessions.tuneIn("g1", "c1") != null)
        assertNull(sessions.current.value)
        assertEquals(listOf("ws1"), left)
        assertTrue(opened.isEmpty())
    }

    /** The player that ends hands over to the next without leaving the group. */
    @Test fun atTheEndTheNextProgramOpensAndTheSessionStays() = runBlocking {
        fake.nextPrograms = listOf("m1")
        sessions.tuneIn("g1", "c1")
        val first = player("s1e2")
        assertTrue(sessions.next())
        first.close()
        assertEquals(SessionOpen("m1", 0), opened.last())
        assertEquals(1, sessions.current.value?.program)
        assertTrue(left.isEmpty())
        // The same program could come round twice in a row: still the next one, not this one left.
        player("m1").close()
        assertEquals(listOf("ws1"), left)
    }

    /** Will finished first: this device stays on its own program until it ends, then lands where the group is. */
    @Test fun theOthersGoingOnAheadLeavesThisPlayerToFinish() = runBlocking {
        fake.nextPrograms = listOf("m1")
        sessions.tuneIn("g1", "c1")
        val first = player("s1e2")
        val ahead = fake.nextInWatchSession("ws1", 0).session
        news(ahead, SessionNews.NEXT)
        assertEquals("s1e2", sessions.current.value?.itemId)
        assertTrue(sessions.current.value!!.finishing)
        assertTrue(first.active)
        news(ahead, SessionNews.PAUSE)
        assertNull("a pause in the program after this one", first.notice.value)
        assertTrue(sessions.next())
        assertEquals(SessionOpen("m1", 0), opened.last())
        assertFalse(sessions.current.value!!.finishing)
        first.close()
        assertTrue(left.isEmpty())
    }

    @Test fun closingThePlayerWhileTheOthersAreAheadStillLeaves() = runBlocking {
        fake.nextPrograms = listOf("m1")
        sessions.tuneIn("g1", "c1")
        val first = player("s1e2")
        news(fake.nextInWatchSession("ws1", 0).session, SessionNews.NEXT)
        first.close()
        assertEquals(listOf("ws1"), left)
        assertNull(sessions.current.value)
    }

    @Test fun nothingFollowingClosesThePlayer() = runBlocking {
        sessions.tuneIn("g1", "c1")
        val first = player("s1e2")
        assertFalse(sessions.next())
        assertEquals(1, opened.size)
        first.close()
        assertNull(sessions.current.value)
    }

    /** What the groups' cards say is live: from a start to its end, and what was already going when the app opened. */
    @Test fun whatIsLiveFollowsStartsAndEnds() = runBlocking {
        val s = fake.sampleSession()
        news(s, SessionNews.STARTED)
        assertEquals(listOf("ws1"), sessions.liveNow.value.map { it.id })
        news(s.copy(state = GroupWatchSession.ENDED), SessionNews.ENDED)
        assertTrue(sessions.liveNow.value.isEmpty())
        assertNull(sessions.asking.value)
        fake.watchSessionState = s
        sessions.refreshLive()
        assertEquals(listOf("ws1"), sessions.liveNow.value.map { it.id })
        assertNull("only a start asks", sessions.asking.value)
        sessions.clear()
        assertTrue(sessions.liveNow.value.isEmpty())
    }

    /** Pressing a live group's card: asked first, and only "Watch on my own" goes on without them. */
    @Test fun aLiveCardAsksBeforePlaying() = runBlocking {
        val s = fake.sampleSession()
        fake.watchSessionState = s
        suspend fun press(choice: SessionChoice?): Boolean? {
            val answer = scope.async { sessions.joinFirst(s.summary) }
            kotlinx.coroutines.withTimeout(5_000) { while (sessions.asking.value == null) kotlinx.coroutines.delay(5) }
            assertTrue(sessions.offersOwnWay)
            if (choice == null) sessions.dismiss() else sessions.choose(sessions.asking.value!!, choice)
            assertFalse(sessions.offersOwnWay)
            return answer.await()
        }
        assertEquals(true, press(SessionChoice.OnMyOwn))
        assertEquals(false, press(SessionChoice.NotNow))
        assertEquals(false, press(null))
        assertTrue(opened.isEmpty())
        assertEquals(false, press(SessionChoice.Join()))
        assertEquals("s1e2", opened.single().itemId)
        sessions.clear()
        fake.watchSessionState = null
        assertNull("it ended meanwhile", sessions.joinFirst(s.summary))
    }
}
