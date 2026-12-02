package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class YourSetupTest {
    private val fourK = DisplaySeen(3840, 2160, 59.94f, 3840, 2160, 60f)
    private val throughReceiver = PlaybackSettings(wiring = Wiring.RECEIVER_THEN_TV)
    private val denon = SoundOutput(OutputKind.HDMI, "AFTKRT", 8, claims = listOf("ac3", "dts", "dtshd", "eac3", "mat", "truehd"))

    /** Tonight's setup before any test: no HDR offered, the TV unknown: asked, never guessed. */
    @Test fun noHdrAndNothingKnownIsNotSure() {
        val v = YourSetup.hdr(fourK, throughReceiver)
        assertEquals(YourSetup.State.NOT_SURE, v.state)
        assertEquals("HDR isn't reaching the TV · not sure why yet", v.headline)
        assertTrue(YourSetup.Action.TEST_STRAIGHT_IN in v.actions && YourSetup.Action.TV_NO_HDR in v.actions)
    }

    /** After the straight-in test offered none too: the TV's inputs, nothing to fix, with the evidence. */
    @Test fun straightInWithoutHdrMeansTheTvTakesNone() {
        val s = throughReceiver.copy(straightIn = StraightInReading(emptyList(), 5, listOf("ac3", "eac3")))
        val v = YourSetup.hdr(fourK, s) { "Dec 2" }
        assertEquals(YourSetup.State.GOOD, v.state)
        assertEquals("Your TV doesn't take HDR from devices · nothing to fix", v.headline)
        assertTrue("Straight into the TV it offered no HDR (Dec 2)" in v.evidence, v.evidence)
    }

    @Test fun straightInWithHdrMeansTheReceiverDropsIt() {
        val s = throughReceiver.copy(straightIn = StraightInReading(listOf("HDR10", "HLG"), 5))
        val v = YourSetup.hdr(fourK, s)
        assertEquals(YourSetup.State.FIX, v.state)
        assertTrue("the receiver or its cable drops it" in v.evidence)
        assertEquals(listOf(YourSetup.Action.GUIDE), v.actions)
    }

    @Test fun hdrOfferedIsGood() {
        val v = YourSetup.hdr(fourK.copy(hdr = setOf("HDR10", "HLG")), throughReceiver)
        assertEquals(YourSetup.State.GOOD, v.state)
        assertEquals("The screen takes HDR10, HLG", v.evidence)
    }

    @Test fun theTvDoesHdrButGetsNoneIsAFix() {
        val v = YourSetup.hdr(fourK, throughReceiver.copy(tvHdr = true))
        assertEquals(YourSetup.State.FIX, v.state)
        assertEquals("Your TV does HDR but isn't getting it", v.headline)
        assertEquals("Your TV doesn't do HDR · nothing to fix", YourSetup.hdr(fourK, throughReceiver.copy(tvHdr = false)).headline)
    }

    @Test fun pictureAndSound() {
        assertEquals("4K at 60 Hz", YourSetup.picture(fourK, throughReceiver).headline)
        assertEquals(YourSetup.State.FIX, YourSetup.picture(fourK.copy(maxHz = 30f), throughReceiver).state)
        assertEquals(YourSetup.State.NOT_SURE, YourSetup.picture(DisplaySeen(1920, 1080, 60f), throughReceiver).state)
        val sound = YourSetup.sound(denon, throughReceiver)
        assertEquals("Lossless sound reaches the receiver", sound.headline)
        assertTrue(sound.evidence.startsWith("Dolby TrueHD and Atmos and DTS-HD MA / DTS:X sent untouched"), sound.evidence)
        val arc = YourSetup.sound(SoundOutput(OutputKind.HDMI, "LG TV", 6, claims = listOf("ac3", "eac3")), PlaybackSettings(wiring = Wiring.TV_THEN_RECEIVER))
        assertEquals("Surround reaches the receiver over ARC", arc.headline)
        val stereo = YourSetup.sound(SoundOutput(OutputKind.HDMI, "DENON-AVR", 2), throughReceiver)
        assertEquals(YourSetup.State.FIX, stereo.state)
    }
}
