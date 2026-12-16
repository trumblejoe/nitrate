package dev.nitrate.core.themes

import dev.nitrate.core.effects.EffectsPrefs
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.SegmentKind
import dev.nitrate.core.pages.DisplayPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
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
        assertFalse(TitleOpenings.wanted(on, MediaItem("m1", "Film", ItemKind.MOVIE)))
        assertFalse(TitleOpenings.wanted(on, MediaItem("e2", "Episode without its show", ItemKind.EPISODE)))
    }

    @Test
    fun theFirstSeasonComesBeforeSpecialsAndMissingOnes() {
        val seasons = listOf(
            MediaItem("sp", "Specials", ItemKind.SEASON, indexNumber = 0),
            MediaItem("s2", "Season 2", ItemKind.SEASON, indexNumber = 2),
            MediaItem("s1m", "Season 1", ItemKind.SEASON, indexNumber = 1, isMissing = true),
            MediaItem("s3", "Season 3", ItemKind.SEASON, indexNumber = 3),
        )
        assertEquals("s2", TitleOpenings.firstSeason(seasons)?.id)
        assertEquals("sp", TitleOpenings.firstSeason(seasons.take(1))?.id)
        assertNull(TitleOpenings.firstSeason(emptyList()))
    }

    @Test
    fun theFirstFewEpisodesInOrderAreTried() {
        val episodes = listOf(5, 1, 3, 2, 4).map { MediaItem("e$it", "Episode $it", ItemKind.EPISODE, indexNumber = it, isMissing = it == 2) }
        assertEquals(listOf("e1", "e3", "e4"), TitleOpenings.episodesToTry(episodes).map { it.id })
    }

    @Test
    fun anOpeningIsAnIntroOfAnOpeningsLength() {
        val credits = MediaSegment(SegmentKind.OUTRO, 1_300_000, 1_390_000)
        val titleCard = MediaSegment(SegmentKind.INTRO, 0, 8_000)
        val opening = MediaSegment(SegmentKind.INTRO, 95_000, 185_000)
        val firstScene = MediaSegment(SegmentKind.INTRO, 0, 600_000)
        assertEquals(opening, TitleOpenings.opening(listOf(credits, titleCard, opening)))
        assertNull(TitleOpenings.opening(listOf(credits, titleCard, firstScene)))
    }
}
