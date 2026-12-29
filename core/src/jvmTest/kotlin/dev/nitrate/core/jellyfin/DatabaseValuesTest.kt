package dev.nitrate.core.jellyfin

import dev.nitrate.core.admin.DatabaseValues
import dev.nitrate.core.admin.DbField
import dev.nitrate.core.admin.DbMark
import dev.nitrate.core.admin.FieldSource
import dev.nitrate.core.admin.ItemMetadata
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
import org.junit.Assert.assertNull
import org.junit.Test

/** The Nitrate Metadata DB plugin's values for a title, and how the Details tab marks each field against them. */
class DatabaseValuesTest {
    private val server = "http://jf.example:8096"
    private val item = "0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"
    private var answer: Pair<HttpStatusCode, String> = HttpStatusCode.NotFound to ""
    private val calls = mutableListOf<String>()

    private val engine = MockEngine { request ->
        calls += request.url.encodedPath
        respond(answer.second, answer.first, headersOf(HttpHeaders.ContentType, "application/json"))
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    private fun client() = JellyfinClient(
        engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession(server, "token", "user1", "sam"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }

    private val values = DatabaseValues(
        entryId = "mv-8f2h4j6k",
        values = mapOf(DbField.NAME to "Nitrate", DbField.YEAR to "2023", DbField.PREMIERE_DATE to "2023-10-20", DbField.OFFICIAL_RATING to "PG-13"),
        lists = mapOf(DbField.GENRES to listOf("Drama", "Mystery"), DbField.TAGS to listOf("cult", "Film archive")),
        sources = mapOf(DbField.NAME to FieldSource("wikidata")),
    )

    @Test fun theDatabasesValuesAreReadFromThePlugin() = runBlocking {
        answer = HttpStatusCode.OK to """{"entryId":"mv-8f2h4j6k","language":"en","name":"Nitrate","originalTitle":null,"overview":"A reel.","productionYear":2023,
            "premiereDate":"2023-10-20","genres":["Drama"],"studios":[],"tags":["cult"],"indexNumber":null,
            "sources":{"name":{"source":"wikidata","aiGenerated":false},"overview":{"source":"wikipedia:en","aiGenerated":true}}}"""
        val v = client().databaseValues(item)
        assertEquals(listOf("/NitrateMetadataDb/Items/${item.replace("-", "")}/Values"), calls.filter { it.startsWith("/NitrateMetadataDb") })
        assertEquals("mv-8f2h4j6k", v.entryId)
        assertEquals(mapOf(DbField.NAME to "Nitrate", DbField.OVERVIEW to "A reel.", DbField.YEAR to "2023", DbField.PREMIERE_DATE to "2023-10-20"), v.values)
        assertEquals(listOf("Drama"), v.lists[DbField.GENRES])
        assertEquals(FieldSource("wikipedia:en", aiGenerated = true), v.sources[DbField.OVERVIEW])
        assertEquals("Wikipedia (en)", v.sources[DbField.OVERVIEW]?.name)
    }

    @Test fun withoutThePluginOrAMatchNothingIsMarked() = runBlocking {
        assertNull(client().databaseValues(item).entryId) // 404: no plugin
        answer = HttpStatusCode.OK to """{"entryId":null,"name":null,"genres":[],"studios":[],"tags":[],"sources":{}}"""
        val none = client().databaseValues(item)
        assertNull(none.entryId)
        assertNull(none.mark(DbField.NAME, ItemMetadata("x", name = "Anything")))
    }

    @Test fun aShowsVersionsAreReadFromThePlugin() = runBlocking {
        answer = HttpStatusCode.OK to """[{"key":"netflix","type":"digital","isDefault":true,"name":{"en":"Netflix version (re-cut)"},"description":{},"madeBy":["Netflix"],
            "version":null,"replaces":null,"released":"2017-12-20","episodes":22,"seasons":[{"number":1,"episodes":13},{"number":2,"episodes":9}]},
            {"key":"aired","type":"aired","isDefault":true,"name":{},"description":{},"madeBy":[],"episodes":15}]"""
        val v = client().episodeVersions("tv-ek95xhxq").single() // a plugin that can't say the seasons' episodes yet: left out
        assertEquals("/NitrateMetadataDb/Series/tv-ek95xhxq/Orderings", calls.last())
        assertEquals(dev.nitrate.core.admin.EpisodeVersion("netflix", "digital", true, mapOf("en" to "Netflix version (re-cut)"), emptyMap(), listOf("Netflix"), listOf(1 to 13, 2 to 9)), v)
        answer = HttpStatusCode.Forbidden to "" // not an admin
        assertEquals(emptyList<Any>(), client().episodeVersions("tv-ek95xhxq"))
    }

    @Test fun eachFieldIsMarkedAgainstTheDatabase() {
        val meta = ItemMetadata(
            "x", name = "Nitrate", productionYear = 2023, premiereDate = "2023-10-13T00:00:00.0000000Z", officialRating = "pg-13",
            genres = listOf("mystery", "Drama"), tags = listOf("cult", "Film archive", "Projectionists"),
        )
        assertEquals(DbMark.Same(FieldSource("wikidata")), values.mark(DbField.NAME, meta))
        assertEquals(DbMark.Same(null), values.mark(DbField.YEAR, meta))
        assertEquals(DbMark.Same(null), values.mark(DbField.OFFICIAL_RATING, meta)) // ratings ignore case
        assertEquals(DbMark.Differs("2023-10-20"), values.mark(DbField.PREMIERE_DATE, meta))
        assertEquals(DbMark.Same(null), values.mark(DbField.GENRES, meta)) // the same genres in any order
        assertEquals(DbMark.Same(null), values.mark(DbField.TAGS, meta)) // tags combine: the database's are all there
        assertNull(values.mark(DbField.OVERVIEW, meta)) // the database has none
        val english = DatabaseValues("mv-8f2h4j6k", mapOf(DbField.ORIGINAL_LANGUAGE to "en"))
        assertEquals(DbMark.Same(null), english.mark(DbField.ORIGINAL_LANGUAGE, meta.copy(originalLanguage = "eng")))
        assertEquals(DbMark.Differs("en"), english.mark(DbField.ORIGINAL_LANGUAGE, meta.copy(originalLanguage = "American Sign Language")))
        assertEquals("en", english.use(DbField.ORIGINAL_LANGUAGE, meta).originalLanguage)

        assertEquals(DbMark.Differs("Drama, Mystery"), values.mark(DbField.GENRES, meta.copy(genres = listOf("Drama"))))
        assertEquals(DbMark.Differs("cult, Film archive"), values.mark(DbField.TAGS, meta.copy(tags = listOf("cult"))))
    }

    @Test fun usingTheDatabasesValueReplacesOrAdds() {
        val meta = ItemMetadata("x", name = "Old", premiereDate = "2023-10-13", genres = listOf("Drama"), tags = listOf("Projectionists"))
        assertEquals("Nitrate", values.use(DbField.NAME, meta).name)
        assertEquals(2023, values.use(DbField.YEAR, meta).productionYear)
        assertEquals("2023-10-20", values.use(DbField.PREMIERE_DATE, meta).premiereDate)
        assertEquals(listOf("Drama", "Mystery"), values.use(DbField.GENRES, meta).genres) // genres replaced
        assertEquals(listOf("Projectionists", "cult", "Film archive"), values.use(DbField.TAGS, meta).tags) // tags added
        assertEquals(meta, values.use(DbField.OVERVIEW, meta))
    }
}
