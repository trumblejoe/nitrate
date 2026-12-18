package dev.nitrate.core.details

import dev.nitrate.core.model.Chapter
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.pages.DisplayPrefs
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DetailsLooksTest {
    @Test
    fun startsAsDrenchedPoster() {
        assertEquals(DetailsLook.POSTER, DetailsLook.matching(DisplayPrefs().detailsStyle))
    }

    @Test
    fun aChangedPartIsTheUsersOwn() {
        val mixed = DetailsLook.CREDITS.style.toggled(DetailsTouch.FILMSTRIP)
        assertNull(DetailsLook.matching(mixed))
        assertTrue(mixed.has(DetailsTouch.FILMSTRIP) && mixed.has(DetailsTouch.BILLING_BLOCK))
        assertEquals(DetailsLook.CREDITS, DetailsLook.matching(mixed.toggled(DetailsTouch.FILMSTRIP)))
    }

    @Test
    fun anyClassicIsClassicAndShowsNoTouches() {
        val classic = DetailsLook.MOMENTS.style.copy(top = DetailsTop.CLASSIC)
        assertEquals(DetailsLook.CLASSIC, DetailsLook.matching(classic))
        assertFalse(classic.has(DetailsTouch.FILMSTRIP))
        assertFalse(classic.appliesTo(MediaItem("m", "Film", ItemKind.MOVIE), seasonPage = false))
    }

    @Test
    fun drawsFilmsEpisodesAndShowsButNotSeasons() {
        val style = DetailsLook.MOMENTS.style
        assertTrue(style.appliesTo(MediaItem("m", "Film", ItemKind.MOVIE), seasonPage = false))
        assertTrue(style.appliesTo(MediaItem("e", "Episode", ItemKind.EPISODE), seasonPage = false))
        assertTrue(style.appliesTo(MediaItem("s", "Show", ItemKind.SERIES), seasonPage = false))
        assertFalse(style.appliesTo(MediaItem("s", "Show", ItemKind.SERIES), seasonPage = true))
        assertFalse(style.appliesTo(MediaItem("a", "Album", ItemKind.MUSIC_ALBUM), seasonPage = false))
    }

    @Test
    fun storedByNameAndReadBack() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val prefs = DisplayPrefs(detailsStyle = DetailsLook.MOMENTS.style.toggled(DetailsTouch.FACES))
        val read = json.decodeFromString(DisplayPrefs.serializer(), json.encodeToString(DisplayPrefs.serializer(), prefs))
        assertEquals(prefs.detailsStyle, read.detailsStyle)
        // Classic is written (it isn't the default) and read back as Classic.
        val classic = DisplayPrefs(detailsStyle = DetailsLook.CLASSIC.style)
        assertEquals(DetailsLook.CLASSIC, DetailsLook.matching(json.decodeFromString(DisplayPrefs.serializer(), json.encodeToString(DisplayPrefs.serializer(), classic)).detailsStyle))
    }

    @Test
    fun chaptersAroundResume() {
        val chapters = listOf(Chapter(0, "One"), Chapter(600_000, "Two"), Chapter(1_200_000, "Three"))
        assertEquals(1, DetailsLookFacts.chapterAt(chapters, 900_000))
        assertNull(DetailsLookFacts.chapterAt(emptyList(), 900_000))
        assertEquals(1f, DetailsLookFacts.chapterDone(chapters, 0, 900_000, 1_800_000))
        assertEquals(0.5f, DetailsLookFacts.chapterDone(chapters, 1, 900_000, 1_800_000))
        assertEquals(0f, DetailsLookFacts.chapterDone(chapters, 2, 900_000, 1_800_000))
    }

    @Test
    fun billingAndFaces() {
        val people = listOf(
            Person("1", "Ada Moreno", "Projectionist", type = "Actor"),
            Person("2", "Iris Vance", type = "Director"),
            Person("3", "Theo Lark", "Ellis", imageTag = "t", type = "Actor"),
            Person("4", "Paul Brandt", type = "Writer"),
        )
        val billing = DetailsLookFacts.billing(people)
        assertEquals(listOf("Ada Moreno", "Theo Lark"), billing.starring)
        assertEquals(listOf("Iris Vance"), billing.directors)
        assertEquals(listOf("Paul Brandt"), billing.writers)
        assertEquals(listOf("Theo Lark", "Ada Moreno"), DetailsLookFacts.faces(people).map { it.name })
        assertEquals("AM", DetailsLookFacts.initials("Ada Moreno"))
        assertEquals("JT", DetailsLookFacts.initials("J. R. R. Tolkien"))
    }

    @Test
    fun fadesOnlyWhereTheArtworkFillsTheScreen() {
        assertTrue(DetailsLook.FULL_FRAME.style.fades)
        assertTrue(DetailsLook.MOMENTS.style.toggled(DetailsTouch.IDLE_FADE).fades)
        assertFalse(DetailsLook.POSTER.style.toggled(DetailsTouch.IDLE_FADE).fades)
        assertFalse(DetailsLook.FULL_FRAME.style.toggled(DetailsTouch.IDLE_FADE).fades)
        assertFalse(DetailsLook.FULL_FRAME.style.copy(top = DetailsTop.CLASSIC).fades)
    }
}
