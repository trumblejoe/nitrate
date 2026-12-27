package dev.nitrate.core.jellyfin

import dev.nitrate.core.LibrarySort
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Playlists library never has the server count what's watched in every playlist; favourites are still marked. */
class PlaylistsPageTest {
    private val asked = mutableListOf<Parameters>()

    private val engine = MockEngine { request ->
        if (request.url.encodedPath == "/Items") synchronized(asked) { asked += request.url.parameters }
        val halloween = """{"Id":"${"a".repeat(32)}","Name":"Halloween","Type":"Playlist","Etag":"v1"}"""
        val rainy = """{"Id":"${"b".repeat(32)}","Name":"Rainy day","Type":"Playlist","Etag":"v2"}"""
        val items = if (request.url.parameters["isFavorite"] == "true") rainy else "$halloween,$rainy"
        respond("""{"Items":[$items],"TotalRecordCount":2}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    @Test fun playlistsAreListedWithoutWatchData() = runBlocking {
        val client = JellyfinClient(
            engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
            MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "kim"))), { caps() }, settings,
        ).also { it.restoreSession() }
        val library = MediaItem("c".repeat(32), "Playlists", ItemKind.LIBRARY, collection = CollectionKind.PLAYLISTS)
        val (items, total) = client.libraryPage(library, LibrarySort.NAME, 0, 100, includeTags = true)
        assertEquals(2, total)
        assertEquals(listOf(Triple("Halloween", "v1", false), Triple("Rainy day", "v2", true)), items.map { Triple(it.name, it.version, it.user.isFavorite) })
        assertEquals(2, asked.size)
        assertTrue(asked.all { it["enableUserData"] == "false" })
    }

    /** A watch group's own copy is in no list of playlists, and opens by its id. */
    @Test fun aGroupsCopyIsReachedOnlyFromTheGroup() = runBlocking {
        val copy = "d".repeat(32)
        val fields = mutableListOf<String?>()
        val engine = MockEngine { request ->
            val q = request.url.parameters
            val json = when {
                request.url.encodedPath == "/Search/Hints" -> """{"SearchHints":[{"Id":"${"a".repeat(32)}","Name":"Halloween","Type":"Playlist"},{"Id":"$copy","Name":"Release order","Type":"Playlist"}],"TotalRecordCount":2}"""
                q["ids"] == null && q["isFavorite"] == null -> { if (request.url.encodedPath == "/Items") fields += q["fields"]; """{"Items":[{"Id":"${"a".repeat(32)}","Name":"Halloween","Type":"Playlist"},{"Id":"$copy","Name":"Release order","Type":"Playlist","ProviderIds":{"NitrateGroup":"g"}}],"TotalRecordCount":2}""" }
                else -> """{"Items":[{"Id":"$copy","Name":"Release order","Type":"Playlist","ProviderIds":{"NitrateGroup":"g"}}]}"""
            }
            respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = JellyfinClient(
            engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
            MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "kim"))), { caps() }, settings,
        ).also { it.restoreSession() }
        val library = MediaItem("c".repeat(32), "Playlists", ItemKind.LIBRARY, collection = CollectionKind.PLAYLISTS)
        assertEquals(listOf("Halloween"), client.libraryPage(library, LibrarySort.NAME, 0, 100, includeTags = false).first.map { it.name })
        assertEquals(listOf("Halloween"), client.playlists().map { it.name })
        assertEquals(listOf("Halloween"), client.findTitles("o", listOf(ItemKind.MOVIE, ItemKind.PLAYLIST), 10).map { it.name })
        assertEquals(listOf("Halloween"), client.searchHints("o").playlists.map { it.name })
        assertTrue("$fields", fields.all { "ProviderIds" in it.orEmpty().split(',') })
        assertEquals("Release order", client.cardsFor(listOf(dev.nitrate.core.jellyfin.normalizeId(copy))).single().name)
    }
}
