package dev.nitrate.core.themes

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DetailsLayout
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.pages.ShowLayout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TitleThemesTest {
    private val film = MediaItem("f", "Film", ItemKind.MOVIE)
    private val art = "https://server/Items/f/Images/Art"

    private val detailsOn = TitleThemes.set(DisplayPrefs(), PageKeys.DETAILS, true)

    @Test fun offEverywhereUntilChosen() {
        assertFalse(TitleThemes.on(DisplayPrefs(), PageKeys.DETAILS))
        assertFalse(TitleThemes.on(DisplayPrefs(), PageKeys.HOME))
        assertFalse(TitleThemes.on(DisplayPrefs(), PageKeys.PLAYLISTS))
        assertFalse(TitleThemes.on(DisplayPrefs(), PageKeys.COLLECTIONS))
        assertFalse(TitleThemes.on(DisplayPrefs(), PageKeys.library("films")))
        assertTrue(TitleThemes.on(detailsOn, PageKeys.DETAILS))
    }

    @Test fun turningAPageOffAndOnKeepsTheOtherPages() {
        val prefs = TitleThemes.set(TitleThemes.set(DisplayPrefs(), PageKeys.library("films"), true), PageKeys.DETAILS, false)
        assertFalse(TitleThemes.on(prefs, PageKeys.DETAILS))
        assertTrue(TitleThemes.on(prefs, PageKeys.library("films")))
        val back = TitleThemes.set(prefs, PageKeys.DETAILS, true)
        assertTrue(TitleThemes.on(back, PageKeys.DETAILS))
        assertTrue(TitleThemes.on(back, PageKeys.library("films")))
    }

    @Test fun aCutoutNeedsRoomAndTheSwitch() {
        assertTrue(TitleThemes.detailsWanted(detailsOn, ShowLayout.CLASSIC, film))
        assertTrue(TitleThemes.detailsWanted(detailsOn, ShowLayout.CINEMATIC, film))
        assertFalse(TitleThemes.detailsWanted(detailsOn, ShowLayout.MAGAZINE, film))
        assertFalse(TitleThemes.detailsWanted(detailsOn, ShowLayout.POSTER, film))
        assertFalse(TitleThemes.detailsWanted(detailsOn.copy(detailsLayout = DetailsLayout.CENTRED), ShowLayout.CLASSIC, film))
        assertFalse(TitleThemes.detailsWanted(DisplayPrefs(), ShowLayout.CLASSIC, film))
        assertFalse(TitleThemes.detailsWanted(detailsOn, ShowLayout.CLASSIC, MediaItem("a", "Album", ItemKind.MUSIC_ALBUM)))
    }

    @Test fun theClearArtComesFirstThenTheServersCutouts() {
        assertEquals(listOf(art, "c1", "c2"), TitleThemes.pool(art, listOf("c1", "c2")))
        assertEquals(listOf("c1"), TitleThemes.pool(null, listOf("c1")))
        assertEquals(emptyList<String>(), TitleThemes.pool(null, emptyList()))
    }
}

class TitleThemeVisitsTest {
    @Test fun aNewTreatmentEachVisit() {
        val visits = TitleThemeVisits(kotlin.random.Random(4))
        var previous = visits.next("show")
        repeat(30) { val now = visits.next("show"); kotlin.test.assertNotEquals(previous, now); previous = now }
    }

    @Test fun inTheSceneUnlessChosenOtherwise() {
        val visits = TitleThemeVisits(kotlin.random.Random(2))
        repeat(5) { assertEquals(TitleTreatment.SCENE, visits.next("show", TitleThemeChoice())) }
        assertEquals(listOf(TitleThemeChoice(), TitleThemeChoice(null)), TitleThemeChoice.offered.take(2))
        assertEquals(TitleTreatment.entries.size + 1, TitleThemeChoice.offered.size)
    }

    @Test fun eachVisitChoiceSurvivesSaving() {
        val json = kotlinx.serialization.json.Json { encodeDefaults = false }
        val raw = json.encodeToString(TitleThemeChoice.serializer(), TitleThemeChoice(null))
        assertEquals(TitleThemeChoice(null), json.decodeFromString(TitleThemeChoice.serializer(), raw))
    }

    @Test fun theShowsOwnChoiceWins() {
        val visits = TitleThemeVisits(kotlin.random.Random(1))
        repeat(5) { assertEquals(TitleTreatment.HALFTONE, visits.next("show", TitleThemeChoice(TitleTreatment.HALFTONE))) }
    }

    @Test fun particlesGiveWayToAPageTheme() {
        assertEquals(TitleTreatment.RIM_LIGHT, TitleTreatment.PARTICLES.besidePageTheme(true))
        assertEquals(TitleTreatment.PARTICLES, TitleTreatment.PARTICLES.besidePageTheme(false))
        assertEquals(TitleTreatment.DUOTONE, TitleTreatment.DUOTONE.besidePageTheme(true))
    }

    @Test fun everyPoseComesRoundBeforeAnyRepeats() {
        val visits = TitleThemeVisits(kotlin.random.Random(1))
        val pool = listOf("a", "b", "c")
        assertEquals(listOf("a", "b", "c", "a"), List(4) { visits.pose("show", pool) })
        assertEquals("a", visits.pose("other", pool))
        assertNull(visits.pose("none", emptyList()))
    }

    @Test fun episodesGoByTheirShow() {
        assertEquals("s", themeOwnerId(MediaItem("e", "Ep", ItemKind.EPISODE, seriesId = "s")))
        assertEquals("f", themeOwnerId(MediaItem("f", "Film", ItemKind.MOVIE)))
    }
}
