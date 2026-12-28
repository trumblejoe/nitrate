package dev.nitrate.core.jellyfin

import dev.nitrate.core.events.ServerEvent
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Watch state after a playback or a Watched press: pages wait for the "stopped" report on its way,
 * and the server's own answer for the title is said at once (not its push a moment later).
 */
class WatchStateNowTest {
    private val server = "http://jf.example:8096"
    private val id = "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"
    private val playlist = "cccccccc-cccc-cccc-cccc-cccccccccccc"
    private val paths = mutableListOf<String>()
    private val bodies = mutableMapOf<String, String>()
    @Volatile private var played = false
    @Volatile private var companion = false
    @Volatile private var features = "\"playlistrecords\""
    @Volatile private var guides = true
    /** Holds the answer to marking watched until the test lets it go. */
    private val markGate = kotlinx.coroutines.CompletableDeferred<Unit>().also { it.complete(Unit) }.let { MutableStateFlow(it) }

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        synchronized(paths) { paths += "${request.method.value} $path" }
        if (path == "/Nitrate/Playlists/Sitting" || path == "/Nitrate/Partners/GroupPlay") synchronized(bodies) { bodies[path] = (request.body as? io.ktor.http.content.OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty() }
        when {
            path == "/Sessions/Playing/Stopped" -> { delay(400); played = true; respond("", HttpStatusCode.NoContent) }
            path.startsWith("/UserPlayedItems/") -> {
                markGate.value.await()
                played = request.method.value == "POST"
                respond("""{"Played":$played,"PlaybackPositionTicks":0,"PlayCount":1,"IsFavorite":false,"Key":"k","ItemId":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            }
            path == "/Nitrate/Watched" -> respond("""{"NotFound":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            path == "/Nitrate/Companion" -> respond(
                if (companion) """{"Version":"1","Features":[$features]}""" else """{"Version":"1","Features":[]}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            path == "/WatchOrder/Guides" && !guides -> respond("", HttpStatusCode.NotFound)
            path == "/Nitrate/WatchOrders/Guides" -> respond("""[{"PlaylistId":"cccccccccccccccccccccccccccccccc","Recommended":false,"Breaks":[],"Missing":7}]""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
            path == "/WatchOrder/Guides" -> respond(
                """[{"PlaylistId":"cccccccccccccccccccccccccccccccc","Recommended":true,"Breaks":[{"AfterId":"1bbbbbbbbbbbbbbbbbbbbbbbbbbbbbd0","Amount":2,"Unit":"Week"}],"Missing":3}]""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            path == "/Nitrate/Playlists/Records/cccccccccccccccccccccccccccccccc" && request.method.value == "GET" -> respond("", HttpStatusCode.NotFound)
            path == "/Nitrate/Playlists/Records/cccccccccccccccccccccccccccccccc" -> respond(
                """{"PlaylistId":"cccccccc-cccc-cccc-cccc-cccccccccccc","Watched":["bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"],"Resume":{},"LastId":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb","LastAtMs":5}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
            request.method.value == "POST" -> { played = true; respond("", HttpStatusCode.NoContent) }
            else -> respond(
                """{"Items":[{"Id":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","Name":"Ep","Type":"Episode","UserData":{"Played":$played,"PlaybackPositionTicks":0}}]}""",
                HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"),
            )
        }
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    private fun client() = JellyfinClient(
        engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession(server, "token", "user-1", "sam"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }

    private val plan = PlaybackPlan(
        itemId = id, url = "u", method = PlayMethod.DIRECT_PLAY, playSessionId = "p",
        source = MediaSource("s", "mkv", bitrate = null, streams = emptyList()), isHls = false,
        audioIndex = null, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = emptyList(),
    )

    @Test fun aPageWaitsForTheStopAndHearsTheStateAfterIt() = runBlocking {
        val c = client()
        val heard = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { c.watchChanges().first() } }
        c.reportStopped(plan, 60_000)
        // As the player closes, the page reloading waits for the report rather than reading the old state.
        c.stopsSettled()
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("stop reported before the page goes on: $asked", "POST /Sessions/Playing/Stopped" in asked)
        assertTrue("the title's state read after it: $asked", asked.indexOf("GET /Items") > asked.indexOf("POST /Sessions/Playing/Stopped"))
        val e: ServerEvent.UserDataChanged = heard.await()
        assertEquals(listOf(id), e.itemIds)
        assertEquals(true, e.states[id]?.played)
    }

    /** Watched shows the moment it's pressed, and the server's answer is the marks: nothing is read back. */
    @Test fun watchedShowsAtOnceAndIsNotReadBack() = runBlocking {
        val c = client()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        markGate.value = gate
        val heard = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { c.watchChanges().first() } }
        val marking = async { c.setPlayed(id, true, dev.nitrate.core.model.UserState(played = false, positionMs = 600_000, isFavorite = true)) }
        // Said while the server is still at it.
        val shown = heard.await()
        assertEquals(true, shown.states[id]?.played)
        assertEquals(0L, shown.states[id]?.positionMs)
        assertEquals(true, shown.states[id]?.isFavorite)
        assertTrue(marking.isActive)
        gate.complete(Unit)
        assertEquals(true, marking.await())
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("nothing read back: $asked", asked.none { it.startsWith("GET /Items") })
    }

    /** A show marked watched: its episodes change on every page at once, and are read back from the server once it has the mark. */
    @Test fun aShowMarkedWatchedTakesItsEpisodesWithIt() = runBlocking {
        val c = client()
        val show = "dddddddd-dddd-dddd-dddd-dddddddddddd"
        val changes = mutableListOf<ServerEvent.UserDataChanged>()
        val listening = launch(start = CoroutineStart.UNDISPATCHED) { c.watchChanges().collect { synchronized(changes) { changes += it } } }
        val saved = c.setPlayed(show, true, dev.nitrate.core.model.UserState(played = false), mapOf(id to dev.nitrate.core.model.UserState(played = false, positionMs = 60_000)))
        assertEquals(true, saved)
        withTimeout(2_000) { while (synchronized(changes) { changes.size } < 3) delay(10) }
        val seen = synchronized(changes) { changes.toList() }
        // At once: the show and its episode, marked.
        assertEquals(true, seen.first().states[show]?.played)
        assertEquals(true, seen.first().states[id]?.played)
        assertEquals(0L, seen.first().states[id]?.positionMs)
        // Then what the server has for every part inside, read back once it was saved.
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("its parts read back: $asked", asked.any { it == "GET /Items" })
        assertTrue(seen.last().states.containsKey(id))
        listening.cancel()
    }

    /** With the Companion's queue, a press is kept there and answered at once: Jellyfin's own Watched isn't asked. */
    @Test fun withTheCompanionAPressGoesToItsQueue() = runBlocking {
        companion = true
        features = "\"watchedqueue\""
        val c = client()
        val heard = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { c.watchChanges().first() } }
        assertEquals(false, c.setPlayed(id, true, dev.nitrate.core.model.UserState(played = false)))
        assertEquals(true, heard.await().states[id]?.played)
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("kept by the Companion: $asked", "POST /Nitrate/Watched" in asked)
        assertTrue("Jellyfin's own Watched not asked: $asked", asked.none { it.contains("/UserPlayedItems/") })
    }

    /** A press the Companion hasn't saved yet only shows its marks; pages load again once it's saved, found by looking when no push comes. */
    @Test fun pagesLoadAgainOnlyOnceAPressIsSaved() = runBlocking {
        companion = true
        features = "\"watchedqueue\""
        val c = client()
        val changes = mutableListOf<ServerEvent.UserDataChanged>()
        val listening = launch(start = CoroutineStart.UNDISPATCHED) { c.watchChanges().collect { synchronized(changes) { changes += it } } }
        c.setPlayed(id, true, dev.nitrate.core.model.UserState(played = false))
        delay(500)
        assertEquals(listOf(false), synchronized(changes) { changes.map { it.reload } })
        played = true
        withTimeout(6_000) { while (synchronized(changes) { changes.size } < 2) delay(20) }
        assertEquals(listOf(false, true), synchronized(changes) { changes.map { it.reload } })
        listening.cancel()
    }

    /** Leaving the page just after pressing Watched: the press still reaches the server. */
    @Test fun aPressOutlivesItsPage() = runBlocking {
        val c = client()
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        markGate.value = gate
        val page = launch { c.setPlayed(id, true, dev.nitrate.core.model.UserState(played = false)) }
        withTimeout(5_000) { while (synchronized(paths) { paths.none { it.startsWith("POST /UserPlayedItems/") } }) delay(5) }
        page.cancel()
        gate.complete(Unit)
        withTimeout(5_000) { while (!played) delay(5) }
        // Its answer is heard too: pages load again.
    }

    /**
     * Watched pressed, then a playlist sitting of it starts before the press is saved: the state kept to
     * be put back when the sitting stops is the pressed one, not the one read before the press.
     */
    @Test fun aPressJustBeforeAPlaylistSittingIsWhatIsPutBack() = runBlocking {
        companion = true
        features = "\"watchedqueue\",\"playlistrecords\""
        val c = client()
        c.setPlayed(id, true, dev.nitrate.core.model.UserState(played = false, positionMs = 600_000))
        c.keepOwnState(id, playlist, dev.nitrate.core.model.UserState(played = false, positionMs = 600_000))
        val sent = synchronized(bodies) { bodies["/Nitrate/Playlists/Sitting"] }.orEmpty()
        assertTrue(sent, sent.contains("\"Played\":true") && sent.contains("\"PositionMs\":0"))
    }

    @Test fun watchedPressedIsSaidAtOnceFromTheServersAnswer() = runBlocking {
        val c = client()
        val heard = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { c.watchChanges().first() } }
        c.setPlayed(id, true)
        assertEquals(true, heard.await().states[id]?.played)
    }

    /** A playlist sitting: once its stop is reported, the user's own state from before is put back, and the stop is told. */
    @Test fun aPlaylistSittingPutsTheUsersOwnStateBack() = runBlocking {
        val c = client()
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(5_000) { c.playStops.first() } }
        c.keepOwnState(id, playlist, dev.nitrate.core.model.UserState(played = false, positionMs = 0))
        c.reportStopped(plan, 1_500_000)
        c.stopsSettled()
        val asked = synchronized(paths) { paths.toList() }
        val stop = asked.indexOf("POST /Sessions/Playing/Stopped")
        val putBack = asked.indexOfFirst { it.startsWith("POST /UserItems/") && it.endsWith("/UserData") }
        assertTrue("own state put back after the stop: $asked", stop >= 0 && putBack > stop)
        val e = told.await()
        assertEquals(id, e.itemId)
        assertEquals(1_500_000L, e.positionMs)
        assertEquals(false, e.forGroup)
    }

    /** Recommended and breaks: read for everyone, and sent back by an admin as the Companion reads them. */
    @Test fun guidesAreReadFromTheWatchOrderPlugin() = runBlocking {
        val c = client()
        val guide = c.playlistGuides().single()
        // The break's own id is its title's backwards: the same every time, and never the title's.
        val weeks = dev.nitrate.core.playlists.PlaylistBreak("0dbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbb1", "1bbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbd0", 2, dev.nitrate.core.playlists.BreakUnit.WEEK)
        assertEquals(dev.nitrate.core.playlists.PlaylistGuide(playlist, recommended = true, breaks = listOf(weeks), missing = 3), guide)
    }

    /** A Companion that keeps the watch orders itself is asked instead of the old plugin. */
    @Test fun guidesAreReadFromTheCompanionWhenItKeepsTheOrders() = runBlocking {
        companion = true
        val had = features
        features = "\"watchorders\""
        try {
            assertEquals(dev.nitrate.core.playlists.PlaylistGuide(playlist, missing = 7), client().playlistGuides().single())
            assertEquals(0, synchronized(paths) { paths.count { it.endsWith("/WatchOrder/Guides") } })
        } finally {
            features = had
        }
    }

    /** Without the plugin there are none, and it isn't asked again at every page. */
    @Test fun withoutTheWatchOrderPluginThereAreNoGuides() = runBlocking {
        guides = false
        val c = client()
        repeat(3) { assertEquals(emptyList<dev.nitrate.core.playlists.PlaylistGuide>(), c.playlistGuides()) }
        assertEquals(1, synchronized(paths) { paths.count { "WatchOrder/Guides" in it } })
    }

    /** With the Companion, it keeps the sitting: it puts the own state back and moves the record on, not this app. */
    @Test fun withTheCompanionTheServerKeepsTheSitting() = runBlocking {
        companion = true
        val c = client()
        assertTrue(c.keepsPlaylistRecords())
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(8_000) { c.playStops.first() } }
        c.keepOwnState(id, playlist, dev.nitrate.core.model.UserState(played = false, positionMs = 0, playCount = 2))
        c.reportStopped(plan, 1_500_000)
        val e = told.await()
        assertEquals(true, e.recordedByServer)
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("the sitting said to the Companion: $asked", "POST /Nitrate/Playlists/Sitting" in asked)
        assertTrue("nothing put back by the app: $asked", asked.none { it.startsWith("POST /UserItems/") })
        // Records: none yet is null; one kept comes back as the server keeps it.
        assertEquals(null, c.playlistRecord(playlist))
        val kept = c.putPlaylistRecord(dev.nitrate.core.playlists.PlaylistRecord(playlist))
        assertEquals(setOf(id), kept.watched)
        assertEquals(playlist, kept.playlistId)
    }

    /** An episode new to the user, played in a rewatch: theirs as well, so nothing is put back, by the Companion or by this app. */
    @Test fun aNewEpisodeInARewatchCountsForBoth() = runBlocking {
        val fresh = dev.nitrate.core.model.UserState(played = false, positionMs = 0)
        val run = dev.nitrate.core.playlists.PlaylistRuns.rewatch(playlist)
        fun putBack() = synchronized(paths) { paths.count { it.startsWith("POST /UserItems/") } }
        // Without the Companion's rewatches: the app moves the rewatch on.
        val c = client()
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(8_000) { c.playStops.first() } }
        c.keepOwnState(id, run, fresh)
        c.reportStopped(plan, 1_500_000)
        c.stopsSettled()
        assertEquals(false, told.await().recordedByServer)
        assertEquals(0, putBack())
        // Watched before: put back, as after any sitting.
        c.keepOwnState(id, run, fresh.copy(played = true))
        c.reportStopped(plan, 1_500_000)
        c.stopsSettled()
        assertEquals(1, putBack())
        // With them: the server moves it on, and the stop waits for no state coming back.
        companion = true
        features = "\"playlistrecords\",\"rewatches\""
        val s = client()
        assertTrue(s.keepsRewatches())
        val byServer = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(8_000) { s.playStops.first() } }
        s.keepOwnState(id, run, fresh)
        val sent = synchronized(bodies) { bodies["/Nitrate/Playlists/Sitting"] }.orEmpty()
        assertTrue(sent, sent.contains("\"Rewatch\":true") && sent.contains(playlist.replace("-", "")))
        s.reportStopped(plan, 1_500_000)
        assertEquals(true, byServer.await().recordedByServer)
        assertEquals(1, putBack())
        s.removeRewatch(run)
        assertTrue("DELETE /Nitrate/Playlists/Records/${playlist.replace("-", "")}" in synchronized(paths) { paths.toList() })
    }

    /** Sent to Jellyfin's own app or a Chromecast: the Companion alone is told, and nothing is kept for a playback here. */
    @Test fun aSittingOnAnotherDeviceIsSaidToTheCompanionOnly() = runBlocking {
        val run = dev.nitrate.core.playlists.PlaylistRuns.rewatch(playlist)
        val own = dev.nitrate.core.model.UserState(played = true, positionMs = 0, playCount = 2)
        assertEquals(false, client().sittingElsewhere(id, run, own))
        companion = true
        features = "\"playlistrecords\",\"rewatches\""
        val c = client()
        assertTrue(c.sittingElsewhere(id, run, own))
        val sent = synchronized(bodies) { bodies["/Nitrate/Playlists/Sitting"] }.orEmpty()
        assertTrue(sent, sent.contains("\"Rewatch\":true") && sent.contains("\"Played\":true"))
        c.reportStopped(plan, 60_000)
        c.stopsSettled()
        assertEquals(0, synchronized(paths) { paths.count { it.startsWith("POST /UserItems/") } })
    }

    /** A group's play sent to such a device: the Companion is asked to move the group's record on too. */
    @Test fun aGroupPlayOnAnotherDeviceIsRecordedByTheCompanion() = runBlocking {
        val own = dev.nitrate.core.model.UserState(played = true, positionMs = 0)
        assertEquals(false, client().groupPlayElsewhere(id, playlist, emptyList(), own))
        companion = true
        features = "\"groupplay\",\"groupplayrecord\""
        assertTrue(client().groupPlayElsewhere(id, playlist, listOf(id), own))
        val sent = synchronized(bodies) { bodies["/Nitrate/Partners/GroupPlay"] }.orEmpty()
        assertTrue(sent, sent.contains("\"Record\":true") && sent.contains("\"Present\":[\"${id.replace("-", "")}\"]"))
    }

    /** A track change restarts the stream: said to the Companion before that stop, and the playback is still the group's until its end. */
    @Test fun aRestartedGroupPlayIsStillTheGroups() = runBlocking {
        companion = true
        features = "\"groupplay\""
        val c = client()
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(30_000) { c.playStops.first() } }
        c.groupPlay(id, listOf(playlist), dev.nitrate.core.model.UserState(played = false, positionMs = 0))
        c.reportStopped(plan, 60_000, goesOn = true)
        c.stopsSettled()
        val asked = synchronized(paths) { paths.toList() }
        val goesOn = asked.indexOf("POST /Nitrate/Partners/GroupPlay/GoesOn")
        assertTrue("said before the stop: $asked", goesOn >= 0 && goesOn < asked.indexOf("POST /Sessions/Playing/Stopped"))
        c.reportStopped(plan, 1_500_000)
        val e = told.await()
        assertEquals(1_500_000L, e.positionMs)
        assertEquals(true, e.forGroup)
        assertEquals(1, synchronized(paths) { paths.count { it.endsWith("/GoesOn") } })
    }

    /** Left and started again at once: said only after the first stop, and with the user's own state, not where the group had got to. */
    @Test fun aGroupPlayStartedAgainAtOnceIsStillTheGroups() = runBlocking {
        companion = true
        features = "\"groupplay\""
        val c = client()
        c.groupPlay(id, listOf(playlist), dev.nitrate.core.model.UserState(played = false, positionMs = 0))
        c.reportStopped(plan, 900_000)
        c.groupPlay(id, listOf(playlist), dev.nitrate.core.model.UserState(played = false, positionMs = 900_000))
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("$asked", asked.indexOf("POST /Sessions/Playing/Stopped") in 0 until asked.lastIndexOf("POST /Nitrate/Partners/GroupPlay"))
        assertTrue(synchronized(bodies) { bodies["/Nitrate/Partners/GroupPlay"] }.orEmpty().contains("\"PositionMs\":0"))
        // The second one's stop is the group's too.
        val told = async(start = CoroutineStart.UNDISPATCHED) { withTimeout(10_000) { c.playStops.first() } }
        c.reportStopped(plan, 1_500_000)
        assertEquals(true, told.await().forGroup)
    }

    /** Paused with the device asleep, the server ends the playback: who it's for is said again as it goes on, or as it closes. */
    @Test fun aGroupPlayUnheardForAWhileIsSaidAgain() = runBlocking {
        companion = true
        features = "\"groupplay\""
        val c = client()
        var now = 1_000_000L
        c.clock = { now }
        fun said() = synchronized(paths) { paths.count { it == "POST /Nitrate/Partners/GroupPlay" } }
        c.groupPlay(id, listOf(playlist), dev.nitrate.core.model.UserState(played = false, positionMs = 0))
        repeat(40) { now += 10_000; c.reportProgress(plan, 60_000, isPaused = true) }
        assertEquals(1, said())
        now += 20 * 60_000
        c.reportProgress(plan, 60_000, isPaused = false)
        assertEquals(2, said())
        now += 20 * 60_000
        c.reportStopped(plan, 60_000)
        c.stopsSettled()
        assertEquals(3, said())
        // Over: the next playback of it is the user's own.
        now += 20 * 60_000
        c.reportStart(plan, 0)
        assertEquals(3, said())
    }

    @Test fun aStopOnItsOwnPutsNothingBack() = runBlocking {
        val c = client()
        c.reportStopped(plan, 60_000)
        c.stopsSettled()
        val asked = synchronized(paths) { paths.toList() }
        assertTrue("nothing put back: $asked", asked.none { it.endsWith("/UserData") })
    }

    @Test fun nothingOnItsWayIsNoWait() = runBlocking {
        val c = client()
        val started = System.currentTimeMillis()
        c.stopsSettled()
        assertTrue(System.currentTimeMillis() - started < 200)
    }
}
