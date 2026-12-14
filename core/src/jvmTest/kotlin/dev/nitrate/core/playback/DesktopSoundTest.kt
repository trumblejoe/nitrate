package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopSoundTest {
    @Test fun `nothing asked, nothing done`() {
        assertEquals("", DesktopPlayback.audioFilter(SoundMode.NORMAL, 6, null))
        // An upmix only ever spreads stereo.
        assertEquals("", DesktopPlayback.audioFilter(SoundMode.NORMAL, 6, 6))
        assertNull(DesktopPlayback.processingWords(SoundMode.NORMAL, 6, 6))
    }

    @Test fun `stereo spreads over the speakers`() {
        assertEquals("lavfi=[surround=chl_out=5.1]", DesktopPlayback.audioFilter(SoundMode.NORMAL, 2, 6))
        assertEquals("lavfi=[surround=chl_out=7.1]", DesktopPlayback.audioFilter(SoundMode.NORMAL, null, 8))
        assertEquals("Upmixed to 5.1", DesktopPlayback.processingWords(SoundMode.NORMAL, 2, 6)?.english())
    }

    @Test fun `clearer dialogue lifts the centre`() {
        val stereo = DesktopPlayback.audioFilter(SoundMode.CLEARER_DIALOGUE, 2, null)
        assertTrue(stereo, stereo.startsWith("lavfi=[dialoguenhance=") && "pan=stereo|c0=c0+0.6*c2|c1=c1+0.6*c2" in stereo)
        assertEquals("lavfi=[pan=5.1|c0=0.8*c0|c1=0.8*c1|c2=1.8*c2|c3=c3|c4=0.8*c4|c5=0.8*c5]", DesktopPlayback.audioFilter(SoundMode.CLEARER_DIALOGUE, 6, null))
        // Upmixed first, then the new centre raised.
        assertEquals("lavfi=[surround=chl_out=3.1,pan=3.1|c0=0.8*c0|c1=0.8*c1|c2=1.8*c2|c3=c3]", DesktopPlayback.audioFilter(SoundMode.CLEARER_DIALOGUE, 2, 4))
        // Mono: all voice already.
        assertEquals("", DesktopPlayback.audioFilter(SoundMode.CLEARER_DIALOGUE, 1, null))
        assertEquals("Upmixed to 7.1 · Clearer dialogue", DesktopPlayback.processingWords(SoundMode.CLEARER_DIALOGUE, 2, 8)?.english())
    }

    @Test fun `night holds loud parts down after lifting voices`() {
        val f = DesktopPlayback.audioFilter(SoundMode.NIGHT, 8, null)
        assertTrue(f, f.startsWith("lavfi=[pan=7.1|") && f.endsWith("acompressor=threshold=0.125:ratio=4:attack=20:release=300:makeup=2,alimiter=limit=0.95]"))
        assertEquals("lavfi=[acompressor=threshold=0.125:ratio=4:attack=20:release=300:makeup=2,alimiter=limit=0.95]", DesktopPlayback.audioFilter(SoundMode.NIGHT, 1, null))
    }

    @Test
    fun fullerDialogueWorksOnTheVoiceAlone() {
        val surround = DesktopPlayback.audioFilter(SoundMode.FULLER_DIALOGUE, 6, null)
        assertTrue(surround, "c=FC" in surround && "h=FC" in surround && "pan=" !in surround)
        val stereo = DesktopPlayback.audioFilter(SoundMode.FULLER_DIALOGUE, 2, null)
        assertTrue(stereo, stereo.startsWith("lavfi=[dialoguenhance") && stereo.endsWith("pan=stereo|c0=c0+0.5*c2|c1=c1+0.5*c2]"))
        assertEquals("", DesktopPlayback.audioFilter(SoundMode.FULLER_DIALOGUE, 1, null))
    }
}
