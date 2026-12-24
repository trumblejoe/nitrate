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
            "/Nitrate/Themes/show" -> """{"OwnerId":"${"a".repeat(32)}","State":"$theme","PlayFromMs":4200}"""
            "/Items/show/ThemeSongs" -> """{"Items":[{"Id":"${"b".repeat(32)}","Name":"theme","Type":"Audio"}],"TotalRecordCount":1}"""
            "/Items" -> if (request.url.parameters["ids"] != null) request.url.parameters["ids"]!!.split(',').joinToString(",", """{"Items":[""", "]}") { id ->
                    when (id[0]) {
                        'f' -> item('f', "HDR film")
                        'd' -> """{"Id":"$id","Name":"D","Type":"Movie","UserData":{"Played":true}}"""
                        else -> item(id[0], id[0].uppercase())
                    }
                }
                else """{"Items":[${item('f', "HDR film")},${item('9', "Plain film")}],"TotalRecordCount":2}"""
            "/Items/${"5".repeat(32)}/PlaybackInfo" -> """{"PlaySessionId":"p","MediaSources":[{"Id":"${"6".repeat(32)}","Container":"mkv","SupportsDirectPlay":false,"SupportsDirectStream":true,"SupportsTranscoding":true,
                "TranscodingUrl":"/videos/x/master.m3u8?a=1","TranscodingSubProtocol":"hls","MediaStreams":[{"Type":"Video","Index":0,"Codec":"hevc"},{"Type":"Audio","Index":1,"Codec":"truehd"},
                {"Type":"Subtitle","Index":2,"Codec":"PGSSUB","DeliveryMethod":"External","DeliveryUrl":"/Videos/x/x/Subtitles/2/0/Stream.pgssub"},
                {"Type":"Subtitle","Index":3,"Codec":"PGSSUB","IsExternal":true,"DeliveryMethod":"External","DeliveryUrl":"/Videos/x/x/Subtitles/3/0/Stream.pgssub"}]}]}"""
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

    /** PGS beside a converted film comes from the Companion at once where it can, Jellyfin's own file kept as the way back. */
    @Test fun pictureSubtitlesComeFromTheCompanionAsTheyAreRead() = runBlocking {
        suspend fun files() = client().resolvePlayback("5".repeat(32), false, 0, subtitleIndex = 2).pictureSubtitles.associateBy { it.streamIndex }
        assertEquals(null, files().getValue(2).liveUrl)
        features = """["livepgs"]"""
        val files = files()
        val live = files.getValue(2).liveUrl
        // The version's own id: another version of a title is an item of its own.
        assertTrue("$live", live!!.replace("-", "").endsWith("/Nitrate/Subtitles/${"6".repeat(32)}/2/Pgs"))
        assertTrue(files.getValue(2).url.endsWith("/Subtitles/2/0/Stream.pgssub"))
        // A file beside the video is small: Jellyfin hands it out at once.
        assertEquals(null, files.getValue(3).liveUrl)
    }

    @Test fun themeMusicComesFromTheKeptCopySoNoDiskWakes() = runBlocking {
        features = """["themes"]"""
        val kept = client().themeSong("show")!!
        assertTrue(kept.url, kept.url.endsWith("/Nitrate/Themes/${"a".repeat(32)}/Song"))
        // After the service's logo it starts with.
        assertEquals(4200L, kept.playFromMs)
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

    @Test fun catchUpsPicturesComeFromTheCompanionWhereItTakesThem() = runBlocking {
        assertEquals(null, client().stillUrl("5".repeat(32), 61_000, 1280))
        assertEquals(null, client().titleLines("5".repeat(32), "eng"))
        features = """["stills","titlelines"]"""
        val url = client().stillUrl("5".repeat(32), 61_000, 1280)!!
        // An older Companion keeps none, and isn't asked.
        assertEquals(emptyList<Long>(), client().keptStills("5".repeat(32)))
        assertTrue(url, url.contains("/Nitrate/Stills/${"5".repeat(32)}?") && "at=61000" in url && "width=1280" in url)
    }
}
