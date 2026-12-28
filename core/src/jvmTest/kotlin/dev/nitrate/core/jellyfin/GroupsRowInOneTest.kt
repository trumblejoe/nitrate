package dev.nitrate.core.jellyfin

import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.Turn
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
import kotlin.test.assertTrue

/** Home's row of what's watched with groups, and the groups' standings, from the Companion's one answer. */
class GroupsRowInOneTest {
    private fun id(c: Char) = normalizeId("$c".repeat(32))
    private val bear = id('2'); private val film = id('3'); private val list = id('4')
    private val e1 = id('a'); private val e2 = id('b'); private val f1 = id('c'); private val f2 = id('d')
    private val sam = "11111111-1111-1111-1111-111111111111"
    private val asked = mutableListOf<String>()
    private var features = """["partners","groupwatch","groupbreaks","standings"]"""
    private var guides = "[]"

    private fun title(t: String, name: String, mine: String) = """{"Id":"$t","Name":"$name","RunId":"$sam~$t","Mine":[$mine]}"""
    private fun item(i: String, name: String, type: String, more: String = "") = """{"Id":"$i","Name":"$name","Type":"$type"$more}"""

    private val engine = MockEngine { request ->
        val path = request.url.encodedPath
        synchronized(asked) { asked += path + (request.url.parameters["ids"]?.let { "?$it" } ?: "") }
        val body = when (path) {
            "/Nitrate/Companion" -> """{"Version":"1","Features":$features}"""
            "/Nitrate/Partners" -> """{"Groups":[{"Id":"$sam","SeriesId":"$bear","SeriesName":"The Bear","Others":[{"Id":"${id('9')}","Name":"Sam"}],"Record":true,
                "Titles":[${title(bear, "The Bear", "\"$e1\"")},${title(film, "Heat", "\"$film\"")},${title(list, "Films", "\"$f1\"")}]}],"Incoming":[],"Outgoing":[]}"""
            "/Nitrate/Home/Together" -> """{"Titles":[
                {"Id":"$bear","Order":["$e1","$e2"],"Mine":["$e2"],"Episodes":true,"Progress":[{"GroupId":"$sam","RunId":"$sam~$bear","UserId":"${id('9')}","UserName":"Sam","Watched":["$e1"],"Last":"S1 E1","NextId":"$e2"}]},
                {"Id":"$film","Order":["$film"],"Mine":[],"Episodes":false,"Progress":[{"GroupId":"$sam","RunId":"$sam~$film","UserId":"${id('9')}","UserName":"Sam","Watched":[]}]},
                {"Id":"$list","Order":["$f1","$f2"],"Mine":[],"Episodes":false,"Progress":[]}],
                "Cards":[${item(e2, "Hands", "Episode", ""","SeriesId":"$bear","SeriesName":"The Bear","ParentIndexNumber":1,"IndexNumber":2""")},${item(film, "Heat", "Movie")}]}"""
            "/WatchOrder/Guides" -> guides
            "/Items" -> """{"Items":[${request.url.parameters["ids"].orEmpty().split(',').joinToString(",") { item(normalizeId(it), "Asked", "Movie") }}],"TotalRecordCount":1}"""
            "/Items/$bear", "/Items/$film", "/Items/$list" -> item(path.substringAfterLast('/'), "Title", if (path.endsWith(bear)) "Series" else if (path.endsWith(list)) "Playlist" else "Movie")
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
        MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user-1", "joe"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() }; asked.clear() }

    @Test fun theRowAndTheStandingsShareOneAnswer() = runBlocking {
        val c = client()
        val cards = c.togetherCards()
        // The next episode by the group's record (never the user's own Watched, which has it seen), the film
        // while waiting on Sam, and the playlist's next, which didn't come along and was asked for.
        assertEquals(mapOf(bear to e2, film to film, list to f2), cards.cards.associate { it.titleId to it.item.id })
        assertEquals(Turn.WAITING, cards.cards.single { it.titleId == film }.turn)
        assertTrue(cards.cards.all { it.item.watchGroupId == "$sam~${it.titleId}" })
        assertTrue(TogetherRow.isStart(cards.items.last()))
        val standings = c.groupStandings()
        assertEquals(e2, standings.getValue(bear).nextIn("$sam~$bear"))
        assertEquals(listOf("episode", "title"), listOf(bear, film).map { standings.getValue(it).noun })
        assertEquals(setOf(e1), standings.getValue(bear).progress.single().watched)
        assertEquals(1, asked.count { it == "/Nitrate/Home/Together" }, "$asked")
        assertTrue(asked.none { "Episodes" in it || "Progress" in it || it.startsWith("/Playlists") }, "$asked")
        assertEquals(1, asked.count { it.startsWith("/Items") }, "$asked")
    }

    @Test fun theUsersOwnMarksAreKeptRightInIt() = runBlocking {
        val c = client()
        assertEquals(setOf(e2), c.groupStandings().getValue(bear).mine)
        c.watchStateChanged(mapOf(e2 to UserState(played = false), f1 to UserState(played = true)))
        val now = c.groupStandings()
        assertEquals(emptySet(), now.getValue(bear).mine)
        assertEquals(setOf(f1), now.getValue(list).mine)
        assertEquals(1, asked.count { it == "/Nitrate/Home/Together" })
    }

    @Test fun onlyAPlaylistWithBreaksHasItsEntriesRead() = runBlocking {
        guides = """[{"PlaylistId":"$bear","Breaks":[]},{"PlaylistId":"$list","Breaks":[{"AfterId":"$f1","Amount":3,"Unit":"Day"}]}]"""
        client().togetherCards()
        assertEquals(listOf("/Items/$list"), asked.filter { it.startsWith("/Items/") })
    }

    @Test fun aCompanionWithoutItIsAskedTitleByTitle() = runBlocking {
        features = """["partners","groupwatch"]"""
        client().togetherCards()
        assertTrue("/Nitrate/Home/Together" !in asked && "/Nitrate/Partners/Progress" in asked, "$asked")
    }
}
