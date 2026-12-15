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

    @Test fun onForDetailsPagesUntilChosen() {
        assertTrue(TitleThemes.on(DisplayPrefs(), PageKeys.DETAILS))
        assertFalse(TitleThemes.on(DisplayPrefs(), PageKeys.HOME))
    }

    @Test fun turningAPageOffAndOnKeepsTheOtherPages() {
        val prefs = TitleThemes.set(TitleThemes.set(DisplayPrefs(), PageKeys.HOME, true), PageKeys.DETAILS, false)
        assertFalse(TitleThemes.on(prefs, PageKeys.DETAILS))
        assertTrue(TitleThemes.on(prefs, PageKeys.HOME))
        val back = TitleThemes.set(prefs, PageKeys.DETAILS, true)
        assertTrue(TitleThemes.on(back, PageKeys.DETAILS))
        assertTrue(TitleThemes.on(back, PageKeys.HOME))
    }

    @Test fun aCutoutNeedsClearArtRoomAndTheSwitch() {
        assertEquals(art, TitleThemes.detailsCutout(DisplayPrefs(), ShowLayout.CLASSIC, film, art))
        assertEquals(art, TitleThemes.detailsCutout(DisplayPrefs(), ShowLayout.CINEMATIC, film, art))
        assertNull(TitleThemes.detailsCutout(DisplayPrefs(), ShowLayout.CLASSIC, film, null))
        assertNull(TitleThemes.detailsCutout(DisplayPrefs(), ShowLayout.MAGAZINE, film, art))
        assertNull(TitleThemes.detailsCutout(DisplayPrefs(), ShowLayout.POSTER, film, art))
        assertNull(TitleThemes.detailsCutout(DisplayPrefs(detailsLayout = DetailsLayout.CENTRED), ShowLayout.CLASSIC, film, art))
        assertNull(TitleThemes.detailsCutout(TitleThemes.set(DisplayPrefs(), PageKeys.DETAILS, false), ShowLayout.CLASSIC, film, art))
        assertNull(TitleThemes.detailsCutout(DisplayPrefs(), ShowLayout.CLASSIC, MediaItem("a", "Album", ItemKind.MUSIC_ALBUM), art))
    }
}
