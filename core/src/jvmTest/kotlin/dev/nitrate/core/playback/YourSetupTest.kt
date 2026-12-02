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
        val v = YourSetup.hdr(fourK, s, { "Dec 2" })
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

    /** Setups elsewhere with the same TV answer when this one hasn't been tested or told. */
    @Test fun theSharedDatabaseAnswersForTheSameTv() {
        val none = YourSetup.hdr(fourK, throughReceiver, community = CommunityTv("Toshiba 55LF621U19", "none", 3, 2))
        assertEquals(YourSetup.State.GOOD, none.state)
        assertEquals("Your TV doesn't take HDR from devices · nothing to fix", none.headline)
        assertTrue("2 of 3 setups with this TV found the same" in none.evidence, none.evidence)
        val takes = YourSetup.hdr(fourK, throughReceiver, community = CommunityTv("LG C3", "DOVI,HDR10", 1, 1))
        assertEquals(YourSetup.State.FIX, takes.state)
        assertEquals("Your TV takes Dolby Vision, HDR10 from devices · something between drops it", takes.headline)
        assertTrue("1 of 1 setup with" in takes.evidence)
        // This device's own test or the person's word comes first.
        assertEquals(YourSetup.State.FIX, YourSetup.hdr(fourK, throughReceiver.copy(tvHdr = true), community = CommunityTv("x", "none", 3, 3)).state)
        val tested = throughReceiver.copy(straightIn = StraightInReading(listOf("HDR10"), 5))
        assertEquals("HDR doesn't get through to the TV", YourSetup.hdr(fourK, tested, community = CommunityTv("x", "none", 3, 3)).headline)
    }

    /** What's shared: the straight-in reading, else the screen when the box is plugged straight into the TV. */
    @Test fun theTvsHdrForSharing() {
        assertEquals("none", PictureFacts.tvHdrOf(throughReceiver.copy(straightIn = StraightInReading(emptyList(), 5)), null))
        assertEquals("DOVI,HDR10,HDR10Plus", PictureFacts.tvHdrOf(throughReceiver.copy(straightIn = StraightInReading(listOf("HDR10+", "HDR10", "Dolby Vision"), 5)), null))
        assertEquals("", PictureFacts.tvHdrOf(throughReceiver, null))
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

    @Test fun filmMotionSpeakersAndLipSync() {
        val film = YourSetup.film(fourK.copy(filmRate = true), throughReceiver)!!
        assertEquals("Films play at their own 24 frames a second", film.headline)
        assertEquals(YourSetup.State.FIX, YourSetup.film(fourK.copy(filmRate = true), throughReceiver.copy(frameRateMatch = FrameRateMatch.OFF))!!.state)
        assertEquals("Films play at 60 Hz · the screen's limit", YourSetup.film(fourK.copy(filmRate = false), throughReceiver)!!.headline)
        kotlin.test.assertNull(YourSetup.film(fourK, throughReceiver))
        // Speakers only with an HDMI report that lists them.
        kotlin.test.assertNull(YourSetup.speakers(null, denon, throughReceiver))
        val report = EdidFacts(speakers = listOf("FL/FR", "LFE1", "FC", "BL/BR"))
        assertEquals(YourSetup.Action.USE_SPEAKERS, YourSetup.speakers(report, denon, throughReceiver)!!.actions.single())
        assertEquals(YourSetup.State.GOOD, YourSetup.speakers(report, denon, throughReceiver.copy(speakerLayouts = mapOf(denon.key to SpeakerLayout.FIVE_ONE)))!!.state)
        // Lip sync: not timed yet, a starting point, or timed by the phone.
        assertEquals("Not timed yet", YourSetup.lipSync(denon, throughReceiver)!!.headline)
        val timed = throughReceiver.copy(measuredSync = mapOf(denon.key to MeasuredSync("AFTKRT (HDMI)", atMs = 5)))
        assertEquals(YourSetup.State.GOOD, YourSetup.lipSync(denon, timed)!!.state)
    }

    private fun check(vararg s: Pair<String, SeenClip>) = DeviceCheck(1, "AFTKRT", seen = mapOf(*s))

    /** The checks confirm or contradict what the screen and output claim. */
    @Test fun theChecksFoldIn() {
        val hdr = fourK.copy(hdr = setOf("HDR10"))
        val missed = YourSetup.hdr(hdr, throughReceiver.copy(deviceCheck = check("a" to SeenClip(Answer.NO, "HDR10", "HDR10", 2))))
        assertEquals(YourSetup.State.FIX, missed.state)
        val shown = YourSetup.hdr(hdr, throughReceiver.copy(deviceCheck = check("a" to SeenClip(Answer.YES, "HDR10", "HDR10", 2))))
        assertTrue("confirmed in the TV check" in shown.evidence)
        val noTrueHd = YourSetup.sound(denon, throughReceiver.copy(deviceCheck = check("t" to SeenClip(Answer.NO, "truehd", "TrueHD", 2))))
        assertEquals(YourSetup.State.FIX, noTrueHd.state)
    }

    /** A computer: the display's report answers; no film-rate line, no straight-in test, Windows' HDR switch named. */
    @Test fun onAComputer() {
        val display = DisplaySeen(3840, 2160, 60f, hdr = setOf("HDR10"), filmRate = true)
        val v = YourSetup.verdicts(display, denon, PlaybackSettings(), EdidFacts(speakers = listOf("FL/FR", "LFE1", "FC", "BL/BR")), computer = true)
        assertTrue(v.none { it.area == YourSetup.Area.FILM })
        assertTrue("Use HDR must be on" in v.single { it.area == YourSetup.Area.HDR }.evidence)
        assertTrue(v.any { it.area == YourSetup.Area.SPEAKERS })
        assertTrue(v.flatMap { it.actions }.none { it == YourSetup.Action.TEST_STRAIGHT_IN || it == YourSetup.Action.GUIDE })
        assertEquals("The display takes no HDR · nothing to fix", YourSetup.verdicts(display.copy(hdr = emptySet()), denon, PlaybackSettings(), computer = true).single { it.area == YourSetup.Area.HDR }.headline)
    }
}
