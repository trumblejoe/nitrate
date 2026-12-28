package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import dev.nitrate.core.playlists.ListStep
import dev.nitrate.core.playlists.MissingEpisodes
import dev.nitrate.core.playlists.OwnList
import dev.nitrate.core.words.WordsException
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

/** Watch orders over the Companion: what's asked, what's sent and what's read. */
class JellyfinWatchOrdersTest {
    private var features = "\"watchorders\",\"watchordersadmin\""
    private val asked = mutableListOf<String>()
    private var changes = 0
    private val order = """{"Id":"island-release","Name":"Island Release","Description":"As it came out.","Titles":5,"Here":4,"Recommended":true,"Following":true,"PlaylistId":"cccccccccccccccccccccccccccccccc","Watched":2,"Cover":true}"""
    private val desk = """{"On":true,"OldPlugin":false,"Names":[{"Listed":"Harbor","Here":"Harbour"}],"NotFound":["Reef"],"Orders":[{"Id":"own.1","Name":"Mine","Titles":5,"Here":4,"Recommended":false,"ShowMissing":true,"Own":true,"Cover":false}]}"""

    private val engine = MockEngine { request ->
        val body = (request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString().orEmpty()
        val at = "${request.method.value} ${request.url.encodedPath.removePrefix("/Nitrate/WatchOrders")}" + request.url.encodedQuery.let { if (it.isEmpty()) "" else "?$it" }
        asked += "$at $body".trim()
        fun json(text: String, status: HttpStatusCode = HttpStatusCode.OK) = respond(text, status, headersOf(HttpHeaders.ContentType, "application/json"))
        when {
            request.url.encodedPath == "/Nitrate/Companion" -> json("""{"Version":"1","Features":[$features]}""")
            at.startsWith("GET /Admin/Order?") -> json("""{"Shows":[{"Name":"Harbor","Here":false,"Episodes":3,"Codes":["S01E01-E02","S02E01"]}],"Films":2,"Breaks":1}""")
            at.startsWith("GET /Admin/Own?") -> json("""{"Id":"own.1","Name":"Mine","Description":null,"Lines":["@ Harbor","S01E01"]}""")
            at.startsWith("PUT /Admin/Own") -> json("""{"Code":"order_name_taken","Args":["Mine"],"Message":"There is already a watch order called Mine."}""", HttpStatusCode.BadRequest)
            at.startsWith("PUT /Admin/O") -> json("", HttpStatusCode.NoContent)
            "/Admin" in at -> json(desk)
            at.startsWith("PUT /Following") -> json(order)
            at.startsWith("GET /Playlists") -> json("""{"StartAtNext":true}""")
            else -> json("[$order]")
        }
    }
    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }
    private val c = JellyfinClient(
        engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "sam"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }.also { it.onPlaylistsChanged { changes++ } }

    @Test fun ordersAreReadAndFollowed() = runBlocking {
        val read = c.watchOrders("dddddddd-dddd-dddd-dddd-dddddddddddd")!!.single()
        assertEquals("cccccccc-cccc-cccc-cccc-cccccccccccc", read.playlistId)
        assertEquals(listOf(5, 4, 2), listOf(read.titles, read.here, read.watched))
        assertEquals("http://jf.example:8096/Nitrate/WatchOrders/Cover?id=island-release", read.cover)
        assertEquals("GET ?collectionId=dddddddd-dddd-dddd-dddd-dddddddddddd", asked.last())
        c.followOrder("island-release", true)
        assertEquals("""PUT /Following {"Id":"island-release","On":true}""", asked.last())
        // The Playlists page and Home hear of it.
        assertEquals(true, changes > 0)
        assertEquals(true, c.ordersStartAtNext())
    }

    @Test fun withoutTheFeatureThereAreNone() = runBlocking {
        features = ""
        assertNull(c.watchOrders())
        assertNull(c.watchOrderAdmin())
        assertEquals(false, c.ordersStartAtNext())
        assertEquals(emptyList(), asked.filter { "/Companion" !in it && !it.startsWith("GET /Users") && !it.startsWith("GET /System") })
    }

    @Test fun adminsReadAndChangeThem() = runBlocking {
        val read = c.watchOrderAdmin()!!
        assertEquals("Harbour", read.names.single().here)
        assertEquals(1, read.own.single().missing)
        assertEquals(listOf(MissingEpisodes("Harbor", false, 3, listOf("S01E01-E02", "S02E01"))), c.watchOrderDetail("own.1").shows)
        c.markOrder("own.1", recommended = true)
        assertEquals("""{"Id":"own.1","Recommended":true}""", asked.last().substringAfter("/Admin/Order "))
        c.nameListedShow("Harbor", null)
        assertEquals("""{"Listed":"Harbor"}""", asked.last().substringAfter("/Admin/Name "))
        assertEquals(listOf<ListStep>(ListStep.Episodes("Harbor", 1, 1, 1)), c.ownList("own.1").steps)
        assertEquals("own.1", c.ownList("own.1").id)
    }

    @Test fun aRefusalIsSaidInTheAppsWords() = runBlocking {
        val refused = assertFailsWith<WordsException> { c.saveOwnList(OwnList("Mine", id = "own.1")) }
        assertEquals("""{"Name":"Mine","Lines":[],"Skipped":0,"Id":"own.1"}""", asked.last().substringAfter("/Admin/Own "))
        assertEquals("srv_order_name_taken", refused.words.key)
    }

    /** Turned on: what the Companion offers is asked again, not remembered from before. */
    @Test fun turningThemOnIsNoticedAtOnce() = runBlocking {
        features = "\"watchordersadmin\""
        assertNull(c.watchOrders())
        features = "\"watchorders\",\"watchordersadmin\""
        c.setWatchOrdersOn(true)
        assertEquals(1, c.watchOrders()!!.size)
    }
}
