package dev.nitrate.core.jellyfin

import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.pages.ItemQuery
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * With the Companion plugin, Home is one request, "Because you watched" is made here from the plugin's
 * facts (no similar search asked), and format filters read its index.
 */
class CompanionShortcutsTest {
    private val server = "http://jf.example:8096"
    private val asked = mutableListOf<String>()
    private var theme = "kept"
    private var features = """["home","becausefacts","formats"]"""

    private fun item(c: Char, name: String) = """{"Id":"${c.toString().repeat(32)}","Name":"$name","Type":"Movie"}"""

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        synchronized(asked) { asked += if (path == "/UserItems/Resume") path + "?" + request.url.parameters["mediaTypes"] else path }
        val body = when (path) {
            "/Nitrate/Companion" -> """{"Version":"1","Features":$features}"""
            "/Nitrate/Home" -> """{"Resume":[${item('a', "Part way")}],"NextUp":[${item('b', "Next")}],"Latest":[]}"""
            // Dune played lately; the server's similar titles for it (one of them, D, watched since).
            "/Nitrate/Because/Facts" -> """{"Recent":[{"Id":"${"1".repeat(32)}","Kind":"Movie","Name":"Dune"}],"Similar":[{"TitleId":"${"1".repeat(32)}","ItemIds":["${"c".repeat(32)}","${"d".repeat(32)}","${"e".repeat(32)}","${"7".repeat(32)}"]}]}"""
            "/Nitrate/Formats" -> """[{"Id":"${"f".repeat(32)}","Video":[{"Codec":"hevc","BitDepth":10,"RangeType":"HDR10"}],"Audio":["eac3"]},{"Id":"${"9".repeat(32)}","Video":[{"Codec":"h264","BitDepth":8,"RangeType":"SDR"}],"Audio":["aac"]}]"""
            "/Nitrate/Themes/show" -> """{"OwnerId":"${"a".repeat(32)}","State":"$theme"}"""
            "/Items/show/ThemeSongs" -> """{"Items":[{"Id":"${"b".repeat(32)}","Name":"theme","Type":"Audio"}],"TotalRecordCount":1}"""
            "/Items" -> if (request.url.parameters["ids"] != null) request.url.parameters["ids"]!!.split(',').joinToString(",", """{"Items":[""", "]}") { id ->
                    when (id[0]) {
                        'f' -> item('f', "HDR film")
                        'd' -> """{"Id":"$id","Name":"D","Type":"Movie","UserData":{"Played":true}}"""
                        else -> item(id[0], id[0].uppercase())
                    }
                }
                else """{"Items":[${item('f', "HDR film")},${item('9', "Plain film")}],"TotalRecordCount":2}"""
            else -> """{"Items":[]}"""
        }
        respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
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

    @Test fun homeIsOneRequest() = runBlocking {
        val rows = client().homeRows()
        assertEquals("Part way", rows.first { it.key == "home/continue_watching" }.items.single().name)
        assertEquals("Next", rows.first { it.key == "home/next_up" }.items.single().name)
        val because = rows.first { it.key == "home/because_you_watched_1" }
        assertEquals("Because you watched Dune", because.title.english())
        // The app's rules over the facts: watched titles left out.
        assertEquals(listOf("C", "E", "7"), because.items.map { it.name })
        // None of the requests the bundle answers went out on their own.
        // (Continue Listening's audiobooks aren't in it.)
        listOf("/UserItems/Resume?Video", "/Shows/NextUp").forEach { assertTrue("$it asked", it !in asked) }
        assertTrue(asked.none { it.endsWith("/Similar") })
        assertEquals(1, asked.count { it == "/Nitrate/Home" })
    }

    @Test fun withoutThePluginHomeAsksAsBefore() = runBlocking {
        features = "[]"
        client().homeRows()
        assertTrue("/Shows/NextUp" in asked)
        assertTrue("/Nitrate/Home" !in asked)
    }

    @Test fun formatFiltersReadThePluginsIndex() = runBlocking {
        val (page, total) = client().queryPage(ItemQuery(types = listOf(ItemKind.MOVIE), videoRanges = listOf("hdr10")), 0, 20)
        assertEquals(1, total)
        assertEquals("HDR film", page.single().name)
        assertTrue("/Nitrate/Formats" in asked)
    }

    @Test fun themeMusicComesFromTheKeptCopySoNoDiskWakes() = runBlocking {
        features = """["themes"]"""
        val kept = client().themeSong("show")!!
        assertTrue(kept.url, kept.url.endsWith("/Nitrate/Themes/${"a".repeat(32)}/Song"))
        // Still to be copied: silence, not the file on the sleeping disk.
        theme = "pending"
        assertEquals(null, client().themeSong("show"))
        assertTrue(asked.none { it.endsWith("/ThemeSongs") })
        // One it can't keep is played as it is, as without the Companion.
        theme = "original"
        assertTrue(client().themeSong("show")!!.url.contains("/Audio/"))
        features = "[]"
        assertTrue(client().themeSong("show")!!.url.contains("/Audio/"))
    }
}
