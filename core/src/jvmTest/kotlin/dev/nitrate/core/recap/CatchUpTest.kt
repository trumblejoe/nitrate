package dev.nitrate.core.recap

import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.Chapter
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.SegmentKind
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.UserState
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.playback.Cue
import dev.nitrate.core.words.english
import kotlinx.coroutines.flow.first
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchUpTest {
    private val day = 24 * 60 * 60_000L
    private val minute = 60_000L
    private val unused = java.lang.reflect.Proxy.newProxyInstance(MediaServer::class.java.classLoader, arrayOf(MediaServer::class.java)) { _, m, _ -> error(m.name) } as MediaServer
    private val now = 1_000 * day

    private fun ep(s: Int, e: Int, playedDaysAgo: Int? = null, positionMs: Long = 0, show: String = "show", played: Boolean = playedDaysAgo != null) = MediaItem(
        "$show-s$s-e$e", "Episode $e", ItemKind.EPISODE, seriesId = show, seriesName = "The Night Reel", seasonNumber = s, indexNumber = e, runtimeMs = 45 * minute,
        user = UserState(played = played, positionMs = positionMs, lastPlayedMs = playedDaysAgo?.let { now - it * day }),
    )

    private fun film(id: String, playedDaysAgo: Int? = null) =
        MediaItem(id, id, ItemKind.MOVIE, runtimeMs = 120 * minute, user = UserState(played = playedDaysAgo != null, lastPlayedMs = playedDaysAgo?.let { now - it * day }))

    // ---- Which titles ----

    @Test fun aShowGoesThroughTheLastEpisodeWatchedAndNothingAhead() {
        val episodes = listOf(ep(1, 1, 40), ep(1, 2, 20), ep(1, 3), ep(1, 4, 1))
        val c = CatchUps.forSeries("The Night Reel", episodes, episodes[2])!!
        // Episode 4, watched out of order, is ahead of where they are: never shown.
        assertEquals(listOf("show-s1-e2"), c.titles.map { it.item.id })
        assertEquals("Catch up · The Night Reel", c.heading.english())
        assertEquals("S1:E3", CatchUps.short(c.next).english())
        assertEquals(now - 20 * day, c.lastWatchedMs)
        assertNull(CatchUps.forSeries("x", listOf(ep(1, 1), ep(1, 2)), ep(1, 1)))
    }

    @Test fun anEpisodeLeftPartwayIsShownUpToThereOnly() {
        val part = ep(1, 2, 15, positionMs = 20 * minute, played = false)
        val c = CatchUps.forSeries("x", listOf(ep(1, 1, 30), part), part)!!
        assertEquals(listOf(null, 20 * minute), c.titles.map { it.untilMs })
        assertEquals(1, c.open)
        assertEquals(20 * minute, CatchUps.endOf(c.titles[1], 45 * minute, emptyList(), emptyList()))
        assertEquals(listOf("S1:E1", "S1:E2"), c.titles.map { CatchUps.tab(c.titles, it).english() })
        // A minute in is nothing to catch up on.
        assertNull(CatchUps.forSeries("x", listOf(part), part.copy(user = part.user.copy(positionMs = minute))))
    }

    @Test fun aPlaylistPicksTheTitlesSharingTheCastAndTheLastWatched() {
        val soldier = film("Winter Soldier")
        val entries = listOf(film("First Avenger", 60), film("Iron Man", 50), film("Avengers", 40), ep(1, 1, 30, show = "shield"), ep(1, 2, 20, show = "shield"), soldier, film("Later", 5))
        val cast = mapOf(
            "Winter Soldier" to listOf("evans", "johansson", "stan", "jackson"),
            "First Avenger" to listOf("evans", "atwell", "stan"),
            "Iron Man" to listOf("downey", "paltrow"),
            "Avengers" to listOf("downey", "evans", "ruffalo", "johansson", "jackson"),
            "shield" to listOf("gregg"),
        )
        val c = CatchUps.forPlaylist(entries, soldier, cast)!!
        // In the playlist's order; a show once, by its last episode; nothing after the next one.
        assertEquals(listOf("First Avenger", "Avengers", "shield-s1-e2"), c.titles.map { it.item.id })
        // Opens on the one sharing most of the cast.
        assertEquals("Avengers", c.titles[c.open].item.id)
        assertEquals("Catch up before Winter Soldier", c.heading.english())
        assertEquals(now - 20 * day, CatchUps.lastWatched(entries, soldier))
        // Without the casts, the last one watched.
        assertEquals(listOf("shield-s1-e2"), CatchUps.forPlaylist(entries, soldier, emptyMap())!!.titles.map { it.item.id })
        assertNull(CatchUps.forPlaylist(entries, entries.first(), cast))
        assertNull(CatchUps.lastWatched(entries, entries.first()))
    }

    // ---- The pictures ----

    @Test fun itEndsBeforeTheCreditsAndAnyLookAhead() {
        val t = CatchUpTitle(ep(1, 1, 30))
        fun end(segments: List<MediaSegment>, chapters: List<Chapter> = emptyList()) = CatchUps.endOf(t, 45 * minute, segments, chapters)
        assertEquals(40 * minute, end(listOf(MediaSegment(SegmentKind.OUTRO, 40 * minute, 45 * minute))))
        assertEquals(38 * minute, end(listOf(MediaSegment(SegmentKind.PREVIEW, 38 * minute, 39 * minute), MediaSegment(SegmentKind.OUTRO, 40 * minute, 45 * minute))))
        assertEquals(43 * minute, end(emptyList(), listOf(Chapter(0, "Opening credits"), Chapter(43 * minute, "End Credits"))))
        assertEquals(44 * minute, end(emptyList()))
    }

    @Test fun picturesStopAtTheBestLineAndTheLastLine() {
        val end = 40 * minute
        val m = CatchUps.moments(
            end, listOf(MediaSegment(SegmentKind.INTRO, 0, 90_000)),
            listOf(
                Cue(30_000, 32_000, "In the opening titles, never this one."),
                Cue(130_000, 131_000, "What?"), Cue(140_000, 142_000, "We have to leave before the storm gets here."), Cue(150_000, 151_000, "♪ La la ♪"),
                Cue(38 * minute + 5_000, 38 * minute + 8_000, "A perfectly good sentence of a comfortable length."),
                Cue(39 * minute + 50_000, 39 * minute + 52_000, "He knows."),
                Cue(41 * minute, 41 * minute + 1_000, "Next time, on the show."),
            ),
        )
        // The first stretch's middle is in the opening titles: left out.
        assertEquals(19, m.size)
        assertEquals(CatchUpMoment(140_000, "We have to leave before the storm gets here."), m.first())
        assertEquals(CatchUpMoment(39 * minute + 50_000, "He knows."), m.last())
        assertTrue(m.all { it.atMs < end })
        assertEquals(m.map { it.atMs }.sorted(), m.map { it.atMs })
        // With no lines at all there are still pictures.
        assertEquals(20, CatchUps.moments(end, emptyList(), emptyList()).size)
    }

    @Test fun linesThatComeLateLeaveThePicturesWhereTheyWere() {
        val before = CatchUps.moments(40 * minute, emptyList(), emptyList())
        val after = CatchUps.withLines(before, listOf(Cue(before[3].atMs + 4_000, before[3].atMs + 6_000, "There you are."), Cue(before[5].atMs + 40_000, before[5].atMs + 41_000, "Too far away.")), 40 * minute)
        assertEquals(before.map { it.atMs }, after.map { it.atMs })
        assertEquals("There you are.", after[3].line)
        assertNull(after[5].line)
    }

    @Test fun onlyThingsSaidAreLines() {
        assertEquals("We should go.", CatchUps.line("We should\ngo."))
        assertEquals("Get down!", CatchUps.line("- MR. HOLT: Get down!"))
        assertNull(CatchUps.line("- Who's there? - Me."))
        assertNull(CatchUps.line("[door creaks]"))
        assertNull(CatchUps.line("♪ Oh, baby ♪"))
        assertNull(CatchUps.line("LONDON, ENGLAND"))
        assertNull(CatchUps.line("No."))
        // Scripts without capitals.
        assertEquals("ここから出よう。", CatchUps.line("ここから出よう。"))
    }

    @Test fun theLanguageIsTheOneTheyReadElseHear() {
        val streams = listOf(
            MediaStream(1, StreamKind.AUDIO, language = "jpn"), MediaStream(2, StreamKind.SUBTITLE, codec = "ass", language = "eng", isForced = true),
            MediaStream(3, StreamKind.SUBTITLE, codec = "PGSSUB", language = "eng"), MediaStream(4, StreamKind.SUBTITLE, codec = "ass", language = "eng"),
        )
        val source = MediaSource("s", "mkv", null, streams, defaultAudioIndex = 1, defaultSubtitleIndex = 4)
        assertEquals("eng", CatchUps.language(source))
        assertEquals("jpn", CatchUps.language(source.copy(defaultSubtitleIndex = -1)))
        // Tracks inside the video are never asked for: the whole file would be read. Signs only and pictures aren't lines to read.
        assertNull(CatchUps.textTrack(source, "eng"))
        assertEquals(4, CatchUps.textTrack(source.copy(streams = streams.map { it.copy(isExternal = true) }), "eng"))
        assertNull(CatchUps.textTrack(source, "jpn"))
    }

    // ---- When ----

    @Test fun offeredAtExactlyTheBreakOrLonger() {
        val p = DisplayPrefs(recapAfterDays = 8, playlistRecapAfterDays = 30)
        assertTrue(CatchUps.due(p, now - 8 * day, now))
        assertFalse(CatchUps.due(p, now - 8 * day + 1, now))
        assertFalse(CatchUps.due(p, now - 8 * day, now, playlist = true))
        assertTrue(CatchUps.due(p.copy(recapAfterDays = 0), now - 30 * day, now, playlist = true))
        assertFalse(CatchUps.due(p.copy(recapAfterDays = 0), now - 400 * day, now))
        assertFalse(CatchUps.due(p, null, now))
        assertEquals(listOf("Never", "8 days", "2 weeks", "1 month", "6 months", "1 year"), RECAP_CHOICES.map { it.second })
        assertEquals(14, DisplayPrefs().recapAfterDays)
    }

    @Test fun sinceReadsNaturally() {
        assertEquals("yesterday", CatchUps.since(now - day, now).english())
        assertEquals("5 days ago", CatchUps.since(now - 5 * day, now).english())
        assertEquals("3 months ago", CatchUps.since(now - 95 * day, now).english())
        val e = ep(1, 2, 42)
        assertEquals("S1 E2 · Episode 2 · Watched 6 weeks ago · 57:02", CatchUps.facts(CatchUpTitle(e), CatchUpMoment(57 * minute + 2_000), now).english())
    }

    @Test fun keptPicturesAreUsedUpToWhereTheUserGot() = kotlinx.coroutines.runBlocking {
        val film = film("f1", playedDaysAgo = 40).copy(runtimeMs = 100 * 60_000L)
        val at = (1..20).map { it * 4 * 60_000L }
        var asked = 0
        val server = object : MediaServer by unused {
            override suspend fun getItem(itemId: String) = film
            override suspend fun mediaSegments(itemId: String) = emptyList<MediaSegment>()
            override suspend fun mediaSource(itemId: String) = MediaSource("f1", null, null, emptyList())
            override suspend fun titleLines(itemId: String, language: String?) = listOf(Cue(at[2] + 1_000, at[2] + 3_000, "We go at dawn."))
            override suspend fun keptStills(itemId: String) = at
            override suspend fun trickplay(itemId: String, mediaSourceId: String?) = null.also { asked++ }
        }
        val whole = CatchUps.reel(server, CatchUpTitle(film)).first()
        assertTrue(whole.kept)
        assertEquals(at, whole.moments.map { it.atMs })
        assertEquals("We go at dawn.", whole.moments[2].line)
        // Left at 40 minutes, someone else having gone on: never a picture past it.
        val part = CatchUps.reel(server, CatchUpTitle(film, untilMs = 40 * 60_000L)).first()
        assertEquals(at.take(9), part.moments.map { it.atMs })
        assertEquals(0, asked)
        // Too few by then: its own pictures instead.
        val little = CatchUps.reel(server, CatchUpTitle(film, untilMs = 10 * 60_000L)).first()
        assertTrue(!little.kept && little.moments.size == CatchUps.MOMENTS)
    }
}
