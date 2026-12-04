package dev.nitrate.core.jellyfin

import dev.nitrate.core.nights.Deal
import dev.nitrate.core.nights.Mood
import dev.nitrate.core.nights.NightCandidates
import dev.nitrate.core.nights.NightTime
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
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * "What should we watch?" through the real client against a server that answers as Jellyfin 12.4 does: three picks
 * from a plain library. A random order once sent two sort orders for one field, which 12.4 refuses, and every deal came back empty.
 */
class NightDealOverClientTest {
    private val asked = mutableListOf<String>()

    private fun film(n: Int) = """{"Id":"${"%032x".format(n)}","Name":"Film $n","Type":"Movie","MediaType":"Video","RunTimeTicks":${(90 + n) * 600_000_000L},"Genres":["Drama"],"CommunityRating":7.${n},"UserData":{"Played":false},"LocationType":"FileSystem"}"""

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        asked += "${request.method.value} $path?${request.url.encodedQuery}"
        // As Jellyfin 12.4 does: more sort orders than sort fields is a 400 (an index out of range on the server).
        val by = request.url.parameters["sortBy"]?.split(",")?.size ?: 0
        val order = request.url.parameters["sortOrder"]?.split(",")?.size ?: 0
        if (order > by) return@MockEngine respond("Error processing request.", HttpStatusCode.BadRequest)
        val json = when {
            path.endsWith("/Users/AuthenticateByName") -> """{"User":{"Id":"${"a".repeat(32)}","Name":"joe"},"AccessToken":"tok"}"""
            path.endsWith("/Users/Me") -> """{"Id":"${"a".repeat(32)}","Name":"joe"}"""
            path.endsWith("/Items") && request.url.parameters["includeItemTypes"] == "Movie" -> """{"Items":[${(1..8).joinToString(",") { film(it) }}],"TotalRecordCount":8}"""
            else -> """{"Items":[],"TotalRecordCount":0}"""
        }
        respond(json, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private val storage = object : SessionStorage {
        var session: StoredSession? = null
        override suspend fun load() = session
        override suspend fun save(session: StoredSession) { this.session = session }
        override suspend fun clear() { session = null }
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    @Test fun aPlainLibraryDealsThree() = runBlocking {
        val c = JellyfinClient(engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test TV"), storage, { caps() }, settings)
        c.login("http://jf.local:8096", "joe", "pw")
        val candidates = NightCandidates.gather(c, null, emptyMap(), setOf(c.userId!!))
        val picks = Deal.deal(candidates, NightTime.TWO_HOURS, Mood.ANYTHING)
        assertEquals(3, picks.size, "asked: $asked\ncandidates: ${candidates.map { it.first.name + " " + it.first.runtimeMs + " " + it.first.kind + " missing=" + it.first.isMissing }}")
    }

    /** Every sort sends one order per field: Jellyfin 12.4 refuses more orders than fields. */
    @Test fun everySortSendsOneOrderPerField() {
        for (sort in dev.nitrate.core.pages.QuerySort.entries) for (descending in listOf(true, false)) {
            val p = itemQueryParams(dev.nitrate.core.pages.ItemQuery(sort = sort, descending = descending))
            assertEquals((p["sortBy"] as String).split(",").size, (p["sortOrder"] as String).split(",").size, "$sort, descending $descending: $p")
        }
    }
}
