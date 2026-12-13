package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import dev.nitrate.core.rows.RowTitles
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** Titles per row: every row request asks for the user's count, kept within the choices. */
class RowTitlesTest {
    private val server = "http://jf.example:8096"
    private val limits = mutableListOf<String?>()

    private val engine = MockEngine { request ->
        synchronized(limits) { limits += request.url.parameters["limit"] }
        respond("""{"Items":[]}""", HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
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

    @Test fun rowRequestsAskForTheChosenCount() = runBlocking {
        val c = client()
        c.resumeItems(null, null)
        c.rowLimit = 36
        c.resumeItems("lib", null)
        c.items("Shows", "NextUp", query = c.nextUpQuery())
        assertEquals(listOf("24", "36", "36"), limits.filterNotNull())
    }

    @Test fun theCountStaysWithinTheChoices() {
        val c = client()
        c.rowLimit = 500
        assertEquals(48, c.rowLimit)
        c.rowLimit = 0
        assertEquals(12, c.rowLimit)
        assertEquals(listOf(36, 48, 12), listOf(RowTitles.next(24), RowTitles.next(36), RowTitles.next(48)))
    }
}
