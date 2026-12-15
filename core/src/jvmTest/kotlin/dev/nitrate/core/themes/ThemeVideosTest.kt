package dev.nitrate.core.themes

import dev.nitrate.core.effects.EffectsPrefs
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ThemeVideosTest {
    private val film = MediaItem("m1", "Film", ItemKind.MOVIE)

    @Test
    fun offUnlessChosen() {
        assertFalse(ThemeVideos.wanted(DisplayPrefs(), film))
        assertTrue(ThemeVideos.wanted(DisplayPrefs(themeVideos = true), film))
    }

    @Test
    fun neverInEasyModeOrWithReduceMotion() {
        assertFalse(ThemeVideos.wanted(DisplayPrefs(themeVideos = true, easyMode = true), film))
        assertFalse(ThemeVideos.wanted(DisplayPrefs(themeVideos = true, effects = EffectsPrefs(reduceMotion = true)), film))
    }

    @Test
    fun onlyFilmsAndShows() {
        assertFalse(ThemeVideos.wanted(DisplayPrefs(themeVideos = true), MediaItem("a", "Album", ItemKind.MUSIC_ALBUM)))
        assertTrue(ThemeVideos.wanted(DisplayPrefs(themeVideos = true), MediaItem("e", "Episode", ItemKind.EPISODE)))
    }

    @Test
    fun picksTheFirst() {
        assertEquals("v1", ThemeVideos.pick(listOf(MediaItem("v1", "One", ItemKind.VIDEO), MediaItem("v2", "Two", ItemKind.VIDEO)))?.id)
    }
}
