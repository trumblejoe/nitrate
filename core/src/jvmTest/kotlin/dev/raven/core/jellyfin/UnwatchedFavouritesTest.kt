package dev.raven.core.jellyfin

import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.playback.caps
import dev.raven.core.rows.ContinueAndNext
import dev.raven.core.rows.UnwatchedFavourites
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Home's Unwatched Favourites: what's put aside for later, without what the rows above it already carry on. */
class UnwatchedFavouritesTest {
    private val asked = mutableListOf<String>()

    private fun item(id: Char, name: String, type: String, more: String = "") = """{"Id":"${id.toString().repeat(32)}","Name":"$name","Type":"$type"$more}"""

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        synchronized(asked) { asked += path }
        val body = when {
            path == "/UserItems/Resume" && request.url.parameters["mediaTypes"] == "Video" -> """{"Items":[${item('a', "Begun film", "Movie")}]}"""
            path == "/Shows/NextUp" -> """{"Items":[${item('e', "Next part", "Episode", ""","SeriesId":"${"b".repeat(32)}"""")}]}"""
            path == "/Items" && request.url.parameters["filters"] == "IsUnplayed,IsFavorite" -> {
                assertEquals("Movie,Series", request.url.parameters["includeItemTypes"])
                """{"Items":[${item('a', "Begun film", "Movie")},${item('b', "Begun show", "Series")},${item('c', "Saved film", "Movie")},${item('d', "Saved show", "Series")}]}"""
            }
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
        engine, ClientIdentity("Raven", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "sam"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }

    private suspend fun names(skip: Set<String>, combine: Boolean) =
        client().homeRowsProgress(skip, combine).first { it.complete }.rows.firstOrNull { it.key == UnwatchedFavourites.KEY }?.items?.map { it.name }

    @Test fun whatIsUnderWayStaysInItsOwnRow() = runBlocking {
        assertEquals(listOf("Saved film", "Saved show"), names(emptySet(), combine = true))
        assertEquals("each list asked for once", 1, synchronized(asked) { asked.count { it == "/Shows/NextUp" } })
        assertEquals(listOf("Saved film", "Saved show"), names(emptySet(), combine = false))
    }

    @Test fun nothingIsLeftOutForAHiddenRow() = runBlocking {
        assertEquals(listOf("Begun film", "Begun show", "Saved film", "Saved show"), names(setOf(ContinueAndNext.KEY), combine = true))
        assertTrue(synchronized(asked) { asked.none { it == "/Shows/NextUp" } })
        assertEquals(listOf("Begun show", "Saved film", "Saved show"), names(setOf("home/next_up"), combine = false))
    }

    @Test fun hiddenItAsksNothing() = runBlocking {
        assertEquals(null, names(setOf(UnwatchedFavourites.KEY), combine = true))
    }

    @Test fun onAnotherPageNothingIsLeftOut() = runBlocking {
        val row = client().appRow(dev.raven.core.rows.AppRows.UNWATCHED_FAVORITES, null)!!
        assertEquals(4, row.items.size)
        assertTrue(row.more != null)
    }
}
