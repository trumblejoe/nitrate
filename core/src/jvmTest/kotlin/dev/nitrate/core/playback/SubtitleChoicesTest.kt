package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SubtitleChoicesTest {
    /** The playback test's burn-in and the choice in Settings are one: either reads as the server's, and leaving it clears both. */
    @Test fun styledFilesAreOneChoice() {
        val found = PlaybackSettings(burnInSubtitles = setOf("ass", "vobsub"))
        assertEquals(StyledSubtitles.EXACT, found.styledFiles)
        val back = found.withStyledFiles(StyledSubtitles.FILE)
        assertEquals(StyledSubtitles.FILE, back.styledFiles)
        assertEquals(setOf("vobsub"), back.burnInSubtitles, "the other kinds are left alone")
        val server = PlaybackSettings().withStyledFiles(StyledSubtitles.EXACT)
        assertTrue("ass" in server.burnInSubtitles)
        assertEquals(StyledSubtitles.EXACT, server.styledFiles)
        StyledSubtitles.entries.forEach { assertEquals(it, server.withStyledFiles(it).styledFiles) }
    }

    @Test fun sampleFollowsTheStyle() {
        val smart = SubtitleStyle().sample()
        assertNotNull(smart.top)
        assertEquals(1, smart.bottom.size, "sound descriptions are left out by default")
        val shown = SubtitleStyle(sounds = SoundDescriptions.DIM, speakers = SpeakerNames.HIDE).sample()
        assertEquals(2, shown.bottom.size)
        assertFalse(shown.bottom.last().text == smart.bottom.last().text, "the speaker's name goes")
        val mine = SubtitleStyle(look = SubtitleLook.MINE, textColor = 0xFFFFE680).sample()
        assertNull(mine.top)
        assertNull(mine.font, "the typeface belongs to the smart looks")
        assertTrue(mine.bottom.all { it.colour == 0xFFFFE680 })
    }
}
