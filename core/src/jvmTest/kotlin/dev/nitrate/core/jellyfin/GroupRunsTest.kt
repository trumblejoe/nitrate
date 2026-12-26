package dev.nitrate.core.jellyfin

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupSchedule
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnerProgress
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.Viewing
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import dev.nitrate.core.words.english
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * One watch group with two playlists sharing a show, one of them on its broadcast schedule as well: the
 * apps have it once for each, with progress of its own, while everything the whole group has goes by its own id.
 */
class GroupRunsTest {
    private fun dashed(c: Char) = "$c".repeat(8) + "-" + listOf(4, 4, 4, 12).joinToString("-") { "$c".repeat(it) }
    private val g = dashed('1'); private val marvel = dashed('2'); private val heroes = dashed('3')
    private val first = dashed('a'); private val second = dashed('b')
    private val asked = mutableListOf<String>()

    private fun title(id: String, name: String, run: String, mine: String, year: Int? = null) =
        """{"Id":"$id","Name":"$name","RunId":"$run","BroadcastYear":$year,"Mine":[$mine],"Resume":[],"Finished":[],"BreaksPassed":[]}"""

    private val engine = MockEngine { request ->
        asked += "${request.method.value} ${request.url.encodedPath}?${request.url.encodedQuery} ${(request.body as? TextContent)?.text.orEmpty()}"
        val json = when {
            request.url.encodedPath.endsWith("/Users/AuthenticateByName") -> """{"User":{"Id":"${"c".repeat(32)}","Name":"joe"},"AccessToken":"tok"}"""
            request.url.encodedPath.endsWith("/Nitrate/Partners") -> """{"Groups":[{"Id":"$g","SeriesId":"$marvel","SeriesName":"Marvel","Others":[{"Id":"${dashed('d')}","Name":"Will"}],"Since":"2026-01-01T00:00:00Z","Record":true,
                "Schedule":{"Pace":"binge","Broadcasts":[{"TitleId":"$marvel","Year":2027}]},
                "Titles":[${title(marvel, "Marvel", "$g~$marvel", "\"$first\"")},${title(marvel, "Marvel", "$g~$marvel~broadcast", "", 2027)},${title(heroes, "Superheroes", "$g~$heroes", "")}]}],"Incoming":[],"Outgoing":[]}"""
            else -> "{}"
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

    private suspend fun client() = JellyfinClient(engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test TV"), storage, { caps() }, settings).also { it.login("http://jf.local:8096", "joe", "pw") }

    @Test fun eachTitleHasItsOwnPlace() = runBlocking {
        val info = client().partners()
        assertEquals(listOf("$g~$marvel", "$g~$marvel~broadcast", "$g~$heroes"), info.groups.map { it.id })
        assertEquals(listOf(setOf(first), emptySet(), emptySet()), info.groups.map { it.ownRecord })
        assertEquals(listOf("Will", "Will (broadcast schedule)", "Will"), info.groups.map { Viewing.name(it).english() })
        // One group to choose, invite to or leave.
        assertEquals(listOf(g), info.whole.map { it.id })
        assertEquals(3, info.whole.single().allTitles.size)
        assertEquals(2, info.on(marvel).size)
        assertNull(info.groups[0].broadcastYear)
        assertEquals(2027, info.groups[1].broadcastYear)

        // The show's first episode, seen in Marvel, comes up again in Superheroes: a card each, saying which.
        val eps = listOf(first, second).mapIndexed { i, id -> MediaItem(id, "Part ${i + 1}", ItemKind.EPISODE, seriesId = "show", seasonNumber = 1, indexNumber = i + 1) }
        val standings = listOf(marvel, heroes).associateWith { t -> KeepUp.of(t, eps, info.groups.filter { it.holds(t) }.map { PartnerProgress(it.id, dashed('d'), "Will", emptySet(), null, first) }, info.groups) }
        assertEquals(second, standings[marvel]!!.nextIn("$g~$marvel"))
        assertEquals(first, standings[marvel]!!.nextIn("$g~$marvel~broadcast"))
        assertEquals(first, standings[heroes]!!.nextIn("$g~$heroes"))
        fun line(run: String) = TogetherRow.line(eps[0].copy(watchGroupId = run), info, standings)!!.partners.english()
        assertTrue(line("$g~$heroes").endsWith("Superheroes"), line("$g~$heroes"))
        assertTrue(line("$g~$marvel~broadcast").endsWith("Marvel (broadcast schedule)"), line("$g~$marvel~broadcast"))
        // Its next Group Watch Session, on the card of the title it plays only.
        val now = 1_800_000_000_000L // Friday 15 January 2027, 08:00 UTC.
        val party = dev.nitrate.core.partners.WatchParty(g, now + 12 * 3_600_000L, now + 12 * 3_600_000L, runId = "$g~$marvel")
        val meeting = info.copy(groups = info.groups.map { it.copy(party = party) })
        fun said(run: String, p: dev.nitrate.core.partners.WatchParty = party) =
            TogetherRow.line((if (run.endsWith(heroes)) eps[0] else eps[1]).copy(watchGroupId = run), meeting.copy(groups = meeting.groups.map { it.copy(party = p) }), standings, now)!!.short.english()
        assertTrue(said("$g~$marvel").startsWith("Session tonight 8:00 PM · "), said("$g~$marvel"))
        assertTrue("Session" !in said("$g~$heroes"))
        fun at(hours: Int) = said("$g~$marvel", party.copy(startsAtMs = now + hours * 3_600_000L))
        assertTrue(at(2).startsWith("Session today 10:00 AM · "))
        assertTrue(at(36).startsWith("Session tomorrow 8:00 PM · "))
        assertTrue(at(60).startsWith("Session Sunday 8:00 PM · "))
        assertTrue("Session" !in at(7 * 24 + 12))
        assertTrue("Session" !in said("$g~$marvel", party.copy(skipped = true)) && "Session" !in said("$g~$marvel", party.copy(iCantMake = true)))
        // Beside each other for the episode itself, each says its title.
        assertEquals(listOf("Will (Marvel)", "Will (Superheroes)"), Viewing.names(listOf(info.groups[0], info.groups[2])).map { it.english() })
        // One pill for all of them: the user's own schedule stands beside Individual; alone, the user's two ways.
        val ways = Viewing.choices(listOf(info.groups[0], info.groups[2]), scheduled = true)
        assertEquals(listOf("Individual", "Individual (broadcast schedule)", "Will (Marvel)", "Will (Superheroes)"), ways.map { it.name.english() })
        assertEquals(ways[1], Viewing.current(ways, null, broadcast = true))
        assertEquals(ways[2], Viewing.current(ways, info.groups[0], broadcast = true))
        assertEquals(listOf("Your own pace", "Broadcast schedule"), Viewing.choices(emptyList(), scheduled = true).map { it.name.english() })
        assertEquals(emptyList(), Viewing.choices(emptyList()))
    }

    @Test fun whatIsTheWholeGroupsGoesByItsOwnId() = runBlocking {
        val c = client(); asked.clear()
        c.removeGroupTitle("$g~$marvel~broadcast", marvel)
        c.removeGroupTitle("$g~$marvel", marvel)
        c.removeGroupTitle(g, marvel)
        c.proposeSchedule("$g~$heroes", GroupSchedule().broadcasting(heroes, 2028, carried = true))
        c.leaveGroup("$g~$heroes")
        assertEquals(
            listOf("DELETE /Nitrate/Partners/Groups/$g/Titles/$marvel?broadcast=true ", "DELETE /Nitrate/Partners/Groups/$g/Titles/$marvel?broadcast=false ", "DELETE /Nitrate/Partners/Groups/$g/Titles/$marvel? "),
            asked.take(3),
        )
        assertTrue(asked[3].startsWith("POST /Nitrate/Partners/Groups/$g/Schedule?") && "\"Carry\":true" in asked[3] && "2028" in asked[3], asked[3])
        assertTrue(asked[4].startsWith("DELETE /Nitrate/Partners/Groups/$g?"), asked[4])
    }
}
