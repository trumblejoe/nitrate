package dev.nitrate.core.themes

import dev.nitrate.core.effects.EffectsPrefs
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.PlayerEngine
import dev.nitrate.core.playback.VideoCodecCaps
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

    private fun tv(vararg decoders: VideoCodecCaps, dv: Set<Int> = emptySet()) =
        DeviceCapabilities(decoders.associateBy { it.codec }, emptyMap(), emptySet(), 3840, 2160, "TV", dolbyVisionProfiles = dv)
    private fun hw(codec: String, tenBit: Boolean = true, fps4k: Float? = null) =
        VideoCodecCaps(codec, "video/$codec", "c2.hw.$codec", hardware = true, maxWidth = 3840, maxHeight = 2160, tenBit = tenBit, fps4k = fps4k)
    private fun file(codec: String, width: Int = 1920, height: Int = 1080, bitDepth: Int = 8, dvProfile: Int? = null, container: String = "mkv") =
        MediaSource("m", container, 39_000_000, listOf(MediaStream(0, StreamKind.VIDEO, codec = codec, width = width, height = height, bitDepth = bitDepth, frameRate = 23.976f, dvProfile = dvProfile)))

    @Test
    fun onlyFilesThisDeviceDecodesInHardwarePlayBehindThePage() {
        assertTrue(TitleOpenings.playsHere(file("h264"), tv(hw("h264"))))
        // No hardware decoder for it, or only a software one: not behind a page.
        assertFalse(TitleOpenings.playsHere(file("hevc"), tv(hw("h264"))))
        assertFalse(TitleOpenings.playsHere(file("h264"), tv(hw("h264").copy(hardware = false))))
        // 10-bit needs a 10-bit decoder.
        assertFalse(TitleOpenings.playsHere(file("hevc", bitDepth = 10), tv(hw("hevc", tenBit = false))))
        // 4K only where the decoder says it keeps up at 4K.
        assertFalse(TitleOpenings.playsHere(file("hevc", 3840, 2160, 10), tv(hw("hevc"))))
        assertTrue(TitleOpenings.playsHere(file("hevc", 3840, 2160, 10), tv(hw("hevc", fps4k = 60f))))
        // Dolby Vision profile 5 decoded as plain HEVC comes out green and purple.
        assertFalse(TitleOpenings.playsHere(file("hevc", bitDepth = 10, dvProfile = 5), tv(hw("hevc"))))
        assertTrue(TitleOpenings.playsHere(file("hevc", bitDepth = 10, dvProfile = 5), tv(hw("hevc"), dv = setOf(5))))
    }

    @Test
    fun applesPlayerTakesOnlyMp4AndMpvTakesEverything() {
        val apple = tv(hw("h264")).copy(engine = PlayerEngine.APPLE)
        assertFalse(TitleOpenings.playsHere(file("h264"), apple))
        assertTrue(TitleOpenings.playsHere(file("h264", container = "mov,mp4,m4a"), apple))
        assertTrue(TitleOpenings.playsHere(file("vc1"), tv().copy(engine = PlayerEngine.MPV)))
    }
}
