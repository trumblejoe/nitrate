package dev.nitrate.core.jellyfin

import dev.nitrate.core.admin.SpaceAge
import dev.nitrate.core.admin.SpaceAsk
import dev.nitrate.core.admin.SpaceRefused
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import dev.nitrate.core.words.english
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Free up space (Companion feature `space`) and what's coming up, as asked of the server and read. */
class SpaceAndComingUpTest {
    private val asked = mutableListOf<HttpRequestData>()
    private var refuse = false

    private val engine = MockEngine { request ->
        asked += request
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        val path = request.url.encodedPath
        when {
            path == "/Nitrate/Space" -> respond(
                """{"Bytes":9000000000,"Items":40,"FreeBytes":5500000000,"FreeItems":2,"Kept":3,"Titles":[
                    {"Id":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Old Show","Kind":"Series","Year":2018,"Bytes":4000000000,"Files":42,"AddedAt":1520121600000,"Watched":true,"WatchedAt":1520121600000,"Deletable":true},
                    {"Id":"aaaaaaaabbbbccccddddeeeeeeeeeeee","Name":"Dune","Kind":"Movie","Bytes":1500000000,"Files":1,"AddedAt":1520121600000,"Watched":false,"Deletable":false}]}""",
                HttpStatusCode.OK, json,
            )
            path.startsWith("/Nitrate/UnwantedTracks/Preview/") && refuse -> respond("""{"Code":"unwanted_choose_library","Args":[],"Message":"No","More":[]}""", HttpStatusCode.Conflict, json)
            path == "/Nitrate/UnwantedTracks/Tasks" -> respond("""{"Allowed":false,"Libraries":["0f1e2d3c4b5a69788796a5b4c3d2e1f0"],"Newest":null}""", HttpStatusCode.OK, json)
            path == "/Nitrate/UnwantedTracks/Rules" -> respond("""{"Audio":["eng"],"Subtitles":[],"KeepCommentary":false,"KeepSdh":true,"Always":["eng"]}""", HttpStatusCode.OK, json)
            path.startsWith("/Nitrate/UnwantedTracks/Remove") && refuse -> respond("""{"Code":"unwanted_dry_run_again","Args":[],"Message":"No","More":[]}""", HttpStatusCode.Conflict, json)
            path.startsWith("/Nitrate/UnwantedTracks/Remove") && request.method != io.ktor.http.HttpMethod.Delete -> respond(
                """{"Run":{"Running":true,"Stopped":false,"Total":4,"Done":1,"Percent":50,"Changed":0,"Test":"running",
                    "Left":[{"ItemId":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Dune","Year":2021,"Note":{"Code":"unwanted_playing","English":"x","Args":[],"More":[]}}]},
                    "Space":{"DayBytes":0,"LeaveFree":100000000000},"KeptBytes":1600000000,"Changed":[{"Id":"r1","ItemId":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Old Show","Season":2,"Episode":5,"At":0,"FreedBytes":1500000000,"KeptUntil":604800000,"State":"kept",
                      "Tracks":[{"Index":1,"Audio":true,"Language":"fra","Codec":"dts"},{"Index":4,"Audio":false,"Language":"deu","Codec":"S_HDMV/PGS"}]}]}""",
                HttpStatusCode.OK, json,
            )
            path == "/Nitrate/UnwantedTracks/DryRun" -> respond(
                """{"Running":false,"Stopped":false,"Libraries":["0f1e2d3c4b5a69788796a5b4c3d2e1f0"],"RulesChanged":true,"StartedAt":5,"Total":3,"Done":3,
                    "Counts":{"Change":1,"Nothing":1,"Linked":1,"Unsure":0,"Failed":0,"Tracks":3,"FreedBytes":1500000000,"UnknownSizes":1},
                    "Files":[{"ItemId":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Old Show","Year":null,"Season":2,"Episode":5,"State":"linked","Note":null,"Bytes":9,"FreedBytes":1500000000,"Removed":2,
                      "Tracks":[{"Track":{"Index":1,"Audio":true,"Language":"fra","Name":"VFF","Codec":"dts","Forced":false,"Sdh":false,"Commentary":false,"Described":false,"Original":false,"Bytes":1500000000},"Remove":true,"Why":"other_language"}]},
                      {"ItemId":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Dune","Year":2021,"State":"unsure","Note":{"Code":"unwanted_original_unknown","English":"x","Args":[],"More":[]},"Tracks":[]}]}""",
                HttpStatusCode.OK, json,
            )
            path == "/Nitrate/ServerStats" -> respond(
                """{"FromDay":20151,"ToDay":20157,"RecordedSince":1520121600000,"WatchedMs":7200000,"Viewings":3,"People":2,"MostAtOnce":2,"MostAtOnceDay":20157,
                    "Days":[{"Day":20157,"WatchedMs":7200000}],"Hours":[0,7200000],"Titles":[{"Id":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Old Show","Kind":"Series","WatchedMs":3600000,"People":2},{"Id":null,"Name":"Gone","Kind":"Movie","WatchedMs":60000,"People":2}],
                    "Before":{"WatchedMs":3600000,"Viewings":1,"People":1}}""",
                HttpStatusCode.OK, json,
            )
            path == "/Nitrate/ServerStats/Playback" -> respond(
                """{"RecordedSince":1520121600000,"Plays":4,"AsIs":2,"Repackaged":0,"Sound":1,"Picture":1,"Hardware":1,"MostAtOnce":1,"MostAtOnceDay":20157,
                    "Reasons":[{"Name":"AudioCodecNotSupported","Plays":2}],"Apps":[{"Name":"Nitrate","Range":null,"Uhd":false,"Plays":4,"AsIs":2,"Light":1,"Heavy":1}],
                    "Video":[{"Name":"hevc","Range":"DOVI","Uhd":true,"Plays":4,"AsIs":2,"Light":1,"Heavy":1}],"Audio":[{"Name":"dts","Plays":4,"AsIs":2,"Light":0,"Heavy":2}]}""",
                HttpStatusCode.OK, json,
            )
            path == "/Nitrate/ServerStats/Library" -> respond(
                """{"Libraries":[{"Id":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Films","Titles":4,"Recent":1,"Earlier":1,"Never":2,"Bytes":9000000000,"NeverBytes":5000000000}],
                    "Genres":[{"Id":null,"Name":"Western","Titles":5,"Recent":0,"Earlier":0,"Never":5,"Bytes":1,"NeverBytes":1}],
                    "Additions":[{"Kind":"Series","Titles":2,"Soon":1,"Later":0,"NotYet":1}],"AddedSince":1520121600000,
                    "Stopped":[{"Id":"aaaaaaaabbbbccccddddeeeeeeeeeeee","Name":"Long","Started":3,"Stopped":2,"After":4,"Episodes":62}]}""",
                HttpStatusCode.OK, json,
            )
            path.startsWith("/Nitrate/Space/") -> if (refuse) respond("""{"Code":"space_in_use","Args":[],"Message":"Kept","More":[]}""", HttpStatusCode.Conflict, json) else respond("{}", HttpStatusCode.OK, json)
            path == "/Items" && request.url.parameters["includeItemTypes"] == "Episode" -> respond(
                """{"Items":[
                    {"Id":"11111111111111111111111111111111","Name":"One","Type":"Episode","SeriesId":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","SeriesName":"Mine","PremiereDate":"2025-03-14T00:00:00Z","LocationType":"Virtual"},
                    {"Id":"22222222222222222222222222222222","Name":"Two","Type":"Episode","SeriesId":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","SeriesName":"Other","PremiereDate":"2025-03-14T00:00:00Z","LocationType":"Virtual"}]}""",
                HttpStatusCode.OK, json,
            )
            path == "/Items" -> respond(
                """{"Items":[{"Id":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa","Name":"Mine","Type":"Series","AirTime":"9:00 PM","UserData":{"PlayedPercentage":12.5}},{"Id":"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb","Name":"Other","Type":"Series","UserData":{"Played":false}}]}""",
                HttpStatusCode.OK, json,
            )
            path == "/Nitrate/Partners/Groups/g1/Stats" -> respond(
                """{"Since":"2026-01-02T20:00:00Z","Parts":3,"WatchedMs":10800000,"Together":2,"TogetherMs":7200000,"TogetherDays":2,"Weekday":null,
                    "Titles":[{"Id":"aaaaaaaabbbbccccddddeeeeeeeeeeee","Name":"Mine","Parts":5,"Everyone":2,"Some":1}],
                    "Members":[{"Id":"user1","Name":"sam","Parts":3},{"Id":"user2","Name":"Kim","Parts":2}]}""",
                HttpStatusCode.OK, json,
            )
            else -> respond("", HttpStatusCode.NoContent)
        }
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) { settings.value = transform(settings.value) }
    }

    private fun client() = JellyfinClient(
        engine, ClientIdentity("Nitrate", "1.0", "dev1", "Test"),
        MemorySessionStorage(listOf(StoredSession("http://jf.example:8096", "token", "user1", "sam"))), { caps() }, settings,
    ).also { runBlocking { it.restoreSession() } }

    @Test fun unwantedTracksAreReadInWords() = runBlocking {
        val c = client()
        assertEquals(dev.nitrate.core.admin.TrackRules(audio = listOf("eng"), keepCommentary = false, always = listOf("eng")), c.trackRules())
        val run = c.trackDryRun(dev.nitrate.core.admin.PlanState.LINKED, start = 100)!!
        val q = asked.last { it.url.encodedPath == "/Nitrate/UnwantedTracks/DryRun" }.url.parameters
        assertEquals(listOf("linked", "100", "100"), listOf(q["state"], q["start"], q["limit"]))
        assertEquals("3 tracks would be removed (files affected: 2), freeing about 1.5 GB. The size of 1 of them is not known.", run.counts.summary.english())
        assertEquals("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", run.files[0].itemId)
        assertEquals("Remove 2 tracks · About 1.5 GB · Waits until the file is no longer hard-linked", run.files[0].detail.english())
        assertEquals("French · DTS · VFF", run.files[0].tracks[0].track.label.english())
        assertEquals("Remove · Not a language you keep · 1.5 GB", run.files[0].tracks[0].said.english())
        assertEquals("The title's original language is not known.", run.files[1].detail.english())
        val tasks = c.trackTasks()
        assertEquals(dev.nitrate.core.admin.TrackTasks(false, listOf("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"), null), tasks)
        assertEquals(dev.nitrate.core.admin.DryRunReach.ALL, tasks.reach)
        // How many titles is always sent: left out, the Companion would take it for all of them.
        c.saveTrackTasks(tasks.copy(newest = 25))
        assertEquals("""{"Allowed":false,"Libraries":["0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0"],"Newest":25}""", (asked.last().body as io.ktor.http.content.TextContent).text)
        refuse = true
        try {
            c.previewUnwantedTracks("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0")
            fail("refused")
        } catch (e: dev.nitrate.core.words.WordsException) {
            assertEquals("No libraries have been chosen to check.", e.words.english())
        }
    }

    @Test fun removedTracksAreReadInWords() = runBlocking {
        val c = client()
        val r = c.trackRemovals()
        assertEquals(0.375f, r.run!!.part)
        assertEquals("Dune (2021): It is being played.", r.run!!.left.single().let { it.title.english() + ": " + it.note!!.words().english() })
        assertEquals("Running the self-test…", r.run!!.tested!!.english())
        assertEquals(null, r.run!!.copy(running = false).tested)
        val one = r.changed.single()
        assertEquals("French · DTS; German · PGS", one.removed.english())
        assertEquals("1.5 GB smaller · Undo for 7 more days", one.detail(1).english())
        assertEquals("1.5 GB smaller · Undo for 1 more day", one.detail(604_799_999).english())
        assertEquals("1.5 GB smaller · Can no longer be undone", one.copy(state = "deleted").detail(1).english())
        assertEquals("Tracks put back", one.copy(state = "undone").detail(1).english())
        c.undoTrackRemoval("r1")
        assertEquals("/Nitrate/UnwantedTracks/Remove/r1/Undo", asked.last().url.encodedPath)
        assertEquals("1.6 GB", r.kept.english())
        assertEquals("No limit", dev.nitrate.core.admin.TrackSpace.dayLabel(r.space.dayBytes).english())
        c.saveTrackSpace(r.space.copy(dayBytes = 200_000_000_000))
        assertEquals("""{"DayBytes":200000000000,"LeaveFree":100000000000}""", (asked.last().body as io.ktor.http.content.TextContent).text)
        refuse = true
        try {
            c.undoTrackRemoval("r1")
            fail("refused")
        } catch (e: dev.nitrate.core.words.WordsException) {
            assertEquals("There is no finished check with the current choices. Run \"Check for unwanted tracks\" first.", e.words.english())
        }
    }

    @Test fun theLanguagesAlwaysKeptAreTickedAndFixed() {
        val rules = dev.nitrate.core.admin.TrackRules(audio = listOf("eng", "tha"), always = listOf("eng"))
        val lines = rules.lines(audio = true)
        assertEquals(listOf("English", "Original language"), lines.filter { it.fixed }.map { it.name.english() })
        assertEquals(listOf("eng", "tha"), lines.filter { it.ticked && it.key != "original" }.map { it.key })
        assertEquals("English, Original language, Thai", rules.said(audio = true).english())
        assertEquals("English, Original language", rules.said(audio = false).english())
        // One unticked stays in the open list; all languages leaves only what can still change.
        val without = rules.toggle(true, "tha")
        assertEquals(false, without.lines(true, seen = rules.audio).single { it.key == "tha" }.ticked)
        val all = without.toggle(true, "all")
        assertEquals(listOf("eng", "original", "all"), all.lines(true).map { it.key })
        assertEquals("All languages", all.said(audio = true).english())
    }

    @Test fun theServersStatsAreReadByThisDevicesDays() = runBlocking {
        val s = client().also { it.utcOffsetMs = { -5 * 3_600_000L } }.serverStats(7)
        val q = asked.last { it.url.encodedPath == "/Nitrate/ServerStats" }.url.parameters
        assertEquals(listOf("7", "-300"), listOf(q["days"], q["offsetMinutes"]))
        assertEquals(listOf("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", null), s.titles.map { it.id })
        assertEquals(168, s.hours.size)
        assertEquals("100% more than in the 7 days before", s.change(dev.nitrate.core.stats.StatsPeriod.WEEK)?.english())
    }

    @Test fun howThingsPlayedIsRead() = runBlocking {
        val p = client().also { it.utcOffsetMs = { -5 * 3_600_000L } }.playbackStats(30)
        val q = asked.last { it.url.encodedPath == "/Nitrate/ServerStats/Playback" }.url.parameters
        assertEquals(listOf("30", "-300"), listOf(q["days"], q["offsetMinutes"]))
        assertEquals("50% as they are, 0% repackaged, 25% with the audio converted, 25% with the video converted", p.said.english())
        assertEquals(listOf("Nitrate", "4K HEVC, Dolby Vision", "DTS"), (p.apps + p.video + p.audio).map { it.label.english() })
        assertEquals("The audio format is not supported", p.reasons.single().label.english())
    }

    @Test fun aGroupsOwnNumbersAreRead() = runBlocking {
        val g = client().also { it.utcOffsetMs = { -5 * 3_600_000L } }.groupStats("g1")
        assertEquals("-300", asked.last { it.url.encodedPath.endsWith("/g1/Stats") }.url.parameters["offsetMinutes"])
        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee" to 2, g.titles.single().let { it.id to it.none })
        // The user's own line carries no id, so the apps say "You".
        assertEquals(listOf(null to 3, "Kim" to 2), g.people.map { p -> p.name.takeIf { p.userId != null } to p.parts })
        assertEquals("2 episodes and films · 2 hours · on 2 days", g.togetherSaid?.english())
    }

    @Test fun theLibrariesUseIsRead() = runBlocking {
        val u = client().libraryUse()
        assertEquals("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", u.libraries.single().id)
        assertEquals("25% watched in the past year, 25% before that, 50% never (5.0 GB)", u.libraries.single().said.english())
        assertEquals("2 shows added", u.additions.single().name.english())
        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", u.stopped.single().id)
        assertEquals(1_520_121_600_000, u.addedSinceMs)
    }

    @Test fun whatCouldGoIsRead() = runBlocking {
        val o = client().spaceOverview(SpaceAsk("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", SpaceAge.NEVER, limit = 50))
        val q = asked.last { it.url.encodedPath == "/Nitrate/Space" }.url.parameters
        assertEquals(listOf("0f1e2d3c4b5a69788796a5b4c3d2e1f0", "365", "true", "50"), listOf("libraryId", "days", "never", "limit").map { q[it] })
        assertEquals("2 titles, out of 40 films and shows taking 9.0 GB", o.summary.english())
        assertEquals("Old Show (2018)", o.titles[0].title.english())
        assertEquals("Show · 42 files · Last watched 4 Mar 2018 · Added 4 Mar 2018", o.titles[0].detail.english())
        assertEquals("Film · Never watched · Added 4 Mar 2018", o.titles[1].detail.english())
        val left = o.without(o.titles[0].id)
        assertEquals(listOf(5_000_000_000L, 1_500_000_000L), listOf(left.bytes, left.freeBytes))
        assertEquals(listOf("Dune"), left.titles.map { it.name })
    }

    @Test fun watchedAtLeastOnceIsAskedForAndNeverTogetherWithNever() = runBlocking {
        val on = SpaceAsk(age = SpaceAge.NEVER).toggleWatched()
        assertEquals(SpaceAsk(age = SpaceAge.YEAR, watched = true), on)
        assertEquals(SpaceAsk(age = SpaceAge.TWO_YEARS, watched = true), on.aged(SpaceAge.TWO_YEARS))
        assertEquals(SpaceAsk(age = SpaceAge.NEVER), on.aged(SpaceAge.NEVER))
        assertEquals(SpaceAsk(), on.toggleWatched())
        client().spaceOverview(on)
        val q = asked.last { it.url.encodedPath == "/Nitrate/Space" }.url.parameters
        assertEquals(listOf("true", "false"), listOf(q["watched"], q["never"]))
    }

    @Test fun deletingSaysHowOldAndPassesOnARefusal() = runBlocking {
        val client = client()
        client.deleteForSpace("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", SpaceAge.TWO_YEARS)
        val sent = asked.last { it.url.encodedPath.startsWith("/Nitrate/Space/") }
        assertEquals(HttpMethod.Delete, sent.method)
        assertEquals("/Nitrate/Space/0f1e2d3c4b5a69788796a5b4c3d2e1f0", sent.url.encodedPath)
        assertEquals("730", sent.url.parameters["days"])
        refuse = true
        try {
            client.deleteForSpace("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", SpaceAge.YEAR)
            fail("refused")
        } catch (e: SpaceRefused) {
            assertTrue(e.words.english().startsWith("This title was not deleted"))
        }
    }

    @Test fun comingUpAsksForWholeDaysAndOnlyTheseShows() = runBlocking {
        val client = client()
        val found = client.comingUp(7)
        assertEquals(listOf(true, false), found.map { it.followed })
        assertTrue(found.all { it.episode.isMissing })
        // The show's own time, asked for by name.
        assertEquals(listOf(dev.nitrate.core.words.Clock(21, 0), null), found.map { it.airs })
        assertTrue("AirTime" in asked.last { it.url.encodedPath == "/Items" }.url.parameters["fields"]!!.split(","))
        val episodes = asked.last { it.url.parameters["includeItemTypes"] == "Episode" }.url.parameters
        assertTrue(episodes["minPremiereDate"]!!.endsWith("T00:00:00Z"))
        assertTrue(episodes["maxPremiereDate"]!!.endsWith("T23:59:59Z"))
        val shows = asked.last { it.url.encodedPath == "/Items" }.url.parameters["ids"]!!
        assertEquals(setOf("a".repeat(32), "b".repeat(32)), shows.split(",").toSet())
    }
}
