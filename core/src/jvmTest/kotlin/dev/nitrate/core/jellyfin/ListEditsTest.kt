package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Editing a playlist or collection shows at once: the next look at it asks the server rather than
 * showing the answer kept from before the edit (the live check caught a playlist still showing two
 * entries after a third was added).
 */
class ListEditsTest {
    private val server = "http://jf.example:8096"
    private val playlist = "a".repeat(32)
    private val collection = "c".repeat(32)
    private val entries = mutableListOf("Test Film", "Test Film II")
    private val members = mutableListOf("Test Film")

    private fun item(name: String, i: Int) = """{"Id":"${i.toString().repeat(32)}","Name":"$name","Type":"Movie","PlaylistItemId":"e$i"}"""

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        when {
            path == "/Playlists/${normalizeId(playlist)}/Items" && request.method == HttpMethod.Post -> { entries += "Third Film"; respond("", HttpStatusCode.NoContent) }
            path == "/Playlists/${normalizeId(playlist)}/Items" ->
                respond("""{"Items":[${entries.mapIndexed { i, n -> item(n, i + 1) }.joinToString(",")}]}""", HttpStatusCode.OK, json)
            path == "/Collections/${normalizeId(collection)}/Items" && request.method == HttpMethod.Post -> { members += "Test Film II"; respond("", HttpStatusCode.NoContent) }
            path == "/Items" && request.url.parameters["parentId"] != null ->
                respond("""{"Items":[${members.mapIndexed { i, n -> item(n, i + 1) }.joinToString(",")}]}""", HttpStatusCode.OK, json)
            else -> respond("{}", HttpStatusCode.OK, json)
        }
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    private fun client() = JellyfinClient(
        engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession(server, "token", "user-1", "kim"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }

    @Test fun aPlaylistShowsWhatWasJustAdded() = runBlocking {
        val c = client()
        assertEquals(listOf("Test Film", "Test Film II"), c.playlistItems(normalizeId(playlist)).map { it.name })
        c.addToPlaylist(normalizeId(playlist), listOf(normalizeId("3".repeat(32))))
        assertEquals(listOf("Test Film", "Test Film II", "Third Film"), c.playlistItems(normalizeId(playlist)).map { it.name })
    }

    @Test fun aCollectionShowsWhatWasJustAdded() = runBlocking {
        val c = client()
        assertEquals(listOf("Test Film"), c.collectionItems(normalizeId(collection)).map { it.name })
        c.addToCollection(normalizeId(collection), listOf(normalizeId("2".repeat(32))))
        assertEquals(listOf("Test Film", "Test Film II"), c.collectionItems(normalizeId(collection)).map { it.name })
    }
}
