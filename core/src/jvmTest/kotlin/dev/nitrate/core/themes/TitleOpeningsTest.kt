package dev.nitrate.core.themes

import dev.nitrate.core.effects.EffectsPrefs
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.DisplayPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TitleOpeningsTest {
    private val show = MediaItem("s1", "Show", ItemKind.SERIES)
    private val episode = MediaItem("e1", "Episode", ItemKind.EPISODE, seriesId = "s1")
    private val on = DisplayPrefs(titleOpenings = true)

    @Test
    fun offUnlessChosenAndNeverInEasyModeOrWithReduceMotion() {
        assertFalse(TitleOpenings.wanted(DisplayPrefs(), show))
        assertTrue(TitleOpenings.wanted(on, show))
        assertFalse(TitleOpenings.wanted(on.copy(easyMode = true), show))
        assertFalse(TitleOpenings.wanted(on.copy(effects = EffectsPrefs(reduceMotion = true)), show))
    }

    @Test
    fun showsSeasonsAndEpisodesTakeTheShowsOpeningAndFilmsHaveNone() {
        assertTrue(TitleOpenings.wanted(on, episode))
        assertEquals("s1", TitleOpenings.showOf(episode))
        assertEquals("s1", TitleOpenings.showOf(show))
        // A film plays its moment.
        assertTrue(TitleOpenings.wanted(on, MediaItem("m1", "Film", ItemKind.MOVIE)))
        assertEquals("m1", TitleOpenings.ownerOf(MediaItem("m1", "Film", ItemKind.MOVIE)))
        assertEquals(null, TitleOpenings.showOf(MediaItem("m1", "Film", ItemKind.MOVIE)))
        assertFalse(TitleOpenings.wanted(on, MediaItem("e2", "Episode without its show", ItemKind.EPISODE)))
    }

    @Test
    fun theOverviewCountsTitlesWithClipsAndSizesClipsInMegabytes() {
        val overview = TitleClipsOverview(true, true, true, 2, 6, false, listOf(
            TitleClipLine("a", "A", false, false, false, OpeningStatus.READY, OpeningStatus.WAITING, 0),
            TitleClipLine("b", "B", true, false, false, null, OpeningStatus.READY, 3),
            TitleClipLine("c", "C", false, true, false, OpeningStatus.KEPT_OUT, OpeningStatus.NONE, 0),
        ))
        assertEquals(2, overview.withClips)
        assertEquals("7.4", megabytesOf(7_759_462))
        assertEquals("1.0", TitleClipPart(OpeningStatus.READY, 1_048_576).megabytes)
        assertEquals("0.0", megabytesOf(0))
        val detail = TitleClipDetail("a", "A", false, false, false, true, TitleClipPart(OpeningStatus.READY), TitleClipPart(OpeningStatus.WAITING), TitleCutoutsPart())
        assertFalse(detail.anyRefused)
        assertTrue(detail.copy(moment = TitleClipPart(OpeningStatus.READY, refused = 1)).anyRefused)
        assertTrue(detail.copy(opening = TitleClipPart(OpeningStatus.REFUSED)).anyRefused)
    }

    @Test
    fun focusClipsAreOffUnlessChosenAndFollowTheShow() {
        assertFalse(FocusClips.wanted(DisplayPrefs(), episode))
        val chosen = DisplayPrefs(focusClips = true)
        assertTrue(FocusClips.wanted(chosen, episode))
        assertFalse(FocusClips.wanted(chosen.copy(easyMode = true), episode))
        assertFalse(FocusClips.wanted(chosen.copy(effects = EffectsPrefs(reduceMotion = true)), show))
        assertTrue(FocusClips.wanted(chosen, MediaItem("m1", "Film", ItemKind.MOVIE)))
        assertEquals("m1", FocusClips.keyOf(MediaItem("m1", "Film", ItemKind.MOVIE)))
        assertFalse(FocusClips.wanted(chosen, MediaItem("a1", "Album", ItemKind.MUSIC_ALBUM)))
        assertEquals(FocusClips.keyOf(show), FocusClips.keyOf(episode))
    }
}
