package dev.nitrate.core.stats

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlaybackStatsTest {
    private fun stats(asIs: Int, repackaged: Int, sound: Int, picture: Int, hardware: Int = 0) =
        PlaybackStats(0, asIs + repackaged + sound + picture, asIs, repackaged, sound, picture, hardware, 0, null, emptyList(), emptyList(), emptyList(), emptyList())

    @Test fun everythingIsSaidInPercentsThatMakeAHundred() {
        assertEquals("34% as they are, 33% repackaged, 0% with the audio converted, 33% with the video converted", stats(1, 1, 0, 1).said.english())
        assertEquals("Graphics hardware converted 6 of 8 videos.", stats(0, 0, 0, 8, 6).hardwareSaid?.english())
        assertNull(stats(3, 0, 0, 0).hardwareSaid)
        assertEquals(0, stats(0, 0, 0, 0).asIsPercent)
    }

    @Test fun formatsAndAppsAreNamed() {
        fun line(kind: PlayLineKind, name: String?, range: String? = null, uhd: Boolean = false) = PlayLine(kind, name, range, uhd, 4, 3, 0, 1)
        assertEquals("4K HEVC, Dolby Vision", line(PlayLineKind.VIDEO, "hevc", "DOVI", true).label.english())
        assertEquals("H.264", line(PlayLineKind.VIDEO, "h264").label.english())
        assertEquals("Dolby TrueHD", line(PlayLineKind.AUDIO, "truehd").label.english())
        assertEquals("75% as they are, 25% converted", line(PlayLineKind.AUDIO, "truehd").said.english())
        assertEquals("Unknown app", line(PlayLineKind.APP, null).label.english())
        assertEquals("75% as they are, 0% repackaged or audio converted, 25% video converted", line(PlayLineKind.APP, "Jellyfin Web").said.english())
    }

    @Test fun aReasonNotKnownIsStillReadable() {
        assertEquals("The video format is not supported", PlayReason("VideoCodecNotSupported", 1).label.english())
        assertEquals("Stream count exceeds limit", PlayReason("StreamCountExceedsLimit", 1).label.english())
    }
}
