package dev.nitrate.core.playback

import dev.nitrate.core.setup.Checkup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ToneMappingTest {
    private val sdrScreen = caps(hdr = emptySet()).copy(sdrRequest = true)
    private val hdr10 = clip("HEVC 4K HDR10").key
    private val hlg = clip("HEVC 1080p HLG").key

    private fun checked(vararg results: Pair<String, Boolean?>) = PlaybackSettings(
        deviceCheck = DeviceCheck(atMs = 1, model = "Test TV", clips = results.associate { (k, t) -> k to CheckedClip(Outcome.PASSED, "c2.vendor", toneMapped = t) }),
    )

    @Test fun untriedTheServerStillTonemaps() {
        val ranges = CapabilityRules.allowedRangeTypes(sdrScreen, PlaybackSettings())
        assertFalse("HDR10" in ranges)
        assertFalse("HLG" in ranges)
        assertEquals(false, ToneMapping.capability(sdrScreen, PlaybackSettings())?.allowed)
    }

    @Test fun provenHdr10PlaysAsItIsHere() {
        val s = checked(hdr10 to true, hlg to false)
        val ranges = CapabilityRules.allowedRangeTypes(sdrScreen, s)
        assertTrue("HDR10" in ranges && "HDR10Plus" in ranges && "DOVIWithHDR10" in ranges)
        // HLG wasn't turned into SDR: the server keeps tone-mapping it.
        assertFalse("HLG" in ranges)
        // Dolby Vision alone (profile 5) has no HDR10 layer to tone-map.
        assertFalse("DOVI" in ranges)
        assertEquals("HDR10: done here · HLG: not done here", ToneMapping.found(s.deviceCheck))
    }

    @Test fun choicesWinOverTheTest() {
        val never = checked(hdr10 to true).copy(overrides = mapOf(ToneMapping.ID to Override.NEVER))
        assertFalse("HDR10" in CapabilityRules.allowedRangeTypes(sdrScreen, never))
        val always = PlaybackSettings(overrides = mapOf(ToneMapping.ID to Override.ALWAYS))
        assertTrue("HLG" in CapabilityRules.allowedRangeTypes(sdrScreen, always))
    }

    @Test fun onlyWhereTheDecoderCanBeAsked() {
        // An HDR screen, an older Android, and Apple's player never show the line.
        assertNull(ToneMapping.capability(caps().copy(sdrRequest = true), PlaybackSettings()))
        assertNull(ToneMapping.capability(caps(hdr = emptySet()), PlaybackSettings()))
        assertNull(ToneMapping.capability(sdrScreen.copy(engine = PlayerEngine.APPLE), PlaybackSettings()))
        // HDR10 turned off by the user counts as a screen without it.
        val off = PlaybackSettings(overrides = mapOf(PlaybackSettings.hdrId("HDR10") to Override.NEVER))
        assertTrue(ToneMapping.applies(caps().copy(sdrRequest = true), off))
    }

    @Test fun checkupAsksAgainForHdrClipsPlayedBeforeTheRequest() {
        val all = PlaybackTest.CLIPS.map { it.key to null as Boolean? }.toTypedArray()
        val s = checked(*all)
        assertEquals(listOf(hlg, hdr10).sorted(), Checkup.newPlaybackClips(s, sdrScreen).sorted())
        // Once asked, nothing more; on an HDR screen, never.
        val asked = checked(*all.map { (k, t) -> k to if (k == hdr10 || k == hlg) false else t }.toTypedArray())
        assertTrue(Checkup.newPlaybackClips(asked, sdrScreen).isEmpty())
        assertTrue(Checkup.newPlaybackClips(s, caps().copy(sdrRequest = true)).isEmpty())
    }

    @Test fun infoSaysWhereTheToneMappingHappened() {
        val path = VideoPath(inRange = "HDR10", displayHdr = emptySet(), toneMapped = true)
        assertEquals("HDR10, tone-mapped to SDR here", path.hdrPath())
    }
}

class ToneMappingEvidenceTest {
    private val sdrScreen = caps(hdr = emptySet()).copy(sdrRequest = true)
    private val hdr10 = clip("HEVC 4K HDR10").key
    private val proven = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(hdr10 to CheckedClip(Outcome.PASSED, toneMapped = true))))
    private fun seen(vararg answers: Pair<String, Answer>) = answers.associate { (f, a) -> f to SeenClip(a, f, f, 1) }
    private fun withSeen(s: PlaybackSettings, vararg answers: Pair<String, Answer>) = s.copy(deviceCheck = (s.deviceCheck ?: DeviceCheck(1, "Test TV")).copy(seen = seen(*answers)))
    private fun withReport(s: PlaybackSettings, vararg hdr: String) = s.copy(hdmi = dev.nitrate.core.setup.HdmiStamp("edid|x", "LG OLED", hdr = hdr.toSet()))

    @Test fun noEvidenceAsksForSdr() {
        assertTrue(ToneMapping.wantSdr(sdrScreen, proven, ToneMapping.Transfer.PQ))
        assertTrue("HDR10" in CapabilityRules.allowedRangeTypes(sdrScreen, proven))
    }

    @Test fun theTvCheckSayingYesLeavesHdrAlone() {
        val s = withSeen(proven, "HDR10" to Answer.YES)
        assertEquals(ToneMapping.Evidence.TV_CHECK, ToneMapping.evidence(s, ToneMapping.Transfer.PQ))
        assertFalse(ToneMapping.wantSdr(sdrScreen, s, ToneMapping.Transfer.PQ))
        // Not tone-mapped here, so the server isn't told to send it for that (HDR10 on This device does).
        assertFalse("HDR10" in CapabilityRules.allowedRangeTypes(sdrScreen, s))
        assertEquals("your TV showed it in the TV check", ToneMapping.notAskedBecause(sdrScreen, s, ToneMapping.Transfer.PQ))
        assertEquals("Off for HDR10: your TV showed it in the TV check", ToneMapping.leftAsHdr(sdrScreen, s))
        // HDR10+ shown is HDR10 shown.
        assertEquals(ToneMapping.Evidence.TV_CHECK, ToneMapping.evidence(withSeen(proven, "HDR10Plus" to Answer.YES), ToneMapping.Transfer.PQ))
    }

    @Test fun theHdmiReportCountsWithoutATvCheckAnswer() {
        val s = withReport(proven, "HDR10", "HLG")
        assertEquals(ToneMapping.Evidence.HDMI_REPORT, ToneMapping.evidence(s, ToneMapping.Transfer.PQ))
        assertEquals("Off for HDR10 and HLG: the TV's HDMI report lists it", ToneMapping.leftAsHdr(sdrScreen, s))
        // Not sure in the TV check leaves the report to decide.
        assertEquals(ToneMapping.Evidence.HDMI_REPORT, ToneMapping.evidence(withSeen(s, "HDR10" to Answer.UNSURE), ToneMapping.Transfer.PQ))
    }

    @Test fun theTvCheckWinsOverTheHdmiReport() {
        val s = withSeen(withReport(proven, "HDR10"), "HDR10" to Answer.NO)
        assertNull(ToneMapping.evidence(s, ToneMapping.Transfer.PQ))
        assertTrue(ToneMapping.wantSdr(sdrScreen, s, ToneMapping.Transfer.PQ))
        assertTrue("HDR10" in CapabilityRules.allowedRangeTypes(sdrScreen, s))
    }

    @Test fun theUsersChoiceWins() {
        val reported = withReport(proven, "HDR10")
        // This device: tone-mapped here even though the report lists HDR10.
        assertTrue(ToneMapping.wantSdr(sdrScreen, reported.copy(overrides = mapOf(ToneMapping.ID to Override.ALWAYS)), ToneMapping.Transfer.PQ))
        // Server converts: never asked, whatever the evidence; Info says why.
        val off = proven.copy(overrides = mapOf(ToneMapping.ID to Override.NEVER))
        assertFalse(ToneMapping.wantSdr(sdrScreen, off, ToneMapping.Transfer.PQ))
        assertFalse("HDR10" in CapabilityRules.allowedRangeTypes(sdrScreen, off))
        assertEquals("HDR to SDR is set to Server converts", ToneMapping.notAskedBecause(sdrScreen, off, ToneMapping.Transfer.PQ))
        // HDR10 on This device: the screen shows it, nothing to ask.
        val shown = proven.copy(overrides = mapOf(PlaybackSettings.hdrId("HDR10") to Override.ALWAYS))
        assertFalse(ToneMapping.wantSdr(sdrScreen, shown, ToneMapping.Transfer.PQ))
        assertNull(ToneMapping.notAskedBecause(sdrScreen, shown, ToneMapping.Transfer.PQ))
    }

    @Test fun theHdmiReportsHdrIsKeptWithItsDevice() {
        val r = EdidFacts(maker = "GSM", name = "LG TV", hdr = listOf("HDR10", "HLG"))
        val s = dev.nitrate.core.setup.Checkup.noteHdmi(PlaybackSettings(), r, 1_000)
        assertEquals(setOf("HDR10", "HLG"), s.hdmi?.hdr)
        assertEquals(setOf("HDR10"), dev.nitrate.core.setup.Checkup.noteHdmi(s, r.copy(hdr = listOf("HDR10")), 2_000).hdmi?.hdr)
    }

    @Test fun infoSaysWhyItWasLeftAsHdr() {
        val path = VideoPath(inRange = "HDR10", displayHdr = emptySet(), sentAsHdr = "your TV showed it in the TV check")
        assertEquals("HDR10, sent as HDR (your TV showed it in the TV check)", path.hdrPath())
    }
}

class ToneMappingSharedTest {
    private val sdrScreen = caps(hdr = emptySet()).copy(sdrRequest = true)
    private fun box(tried: Int, done: Int) = BoxCommunity("AFTKRT", records = tried, toneMapTried = mapOf("HDR10" to tried), toneMapped = mapOf("HDR10" to done))

    @Test fun mostOnTheSameBoxSawItWork() {
        val offer = ReceiverFixes.toneMapOffer(PlaybackSettings(), box(3, 3), sdrScreen)!!
        assertEquals("3 of 3 people with AFTKRT: its decoder turns HDR10 into SDR", offer.headline)
        assertEquals(SettingsChange.ForceAllow(ToneMapping.ID), offer.change)
        // Taken, HDR10 plays as it is and is tone-mapped here.
        assertTrue("HDR10" in CapabilityRules.allowedRangeTypes(sdrScreen, offer.change!!.apply(PlaybackSettings())))
    }

    @Test fun notOfferedWithTooFewTheMinorityOrItsOwnAnswer() {
        assertNull(ReceiverFixes.toneMapOffer(PlaybackSettings(), box(1, 1), sdrScreen))
        assertNull(ReceiverFixes.toneMapOffer(PlaybackSettings(), box(4, 2), sdrScreen))
        val triedHere = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(clip("HEVC 4K HDR10").key to CheckedClip(Outcome.PASSED, toneMapped = false))))
        assertNull(ReceiverFixes.toneMapOffer(triedHere, box(3, 3), sdrScreen))
        assertNull(ReceiverFixes.toneMapOffer(PlaybackSettings(overrides = mapOf(ToneMapping.ID to Override.NEVER)), box(3, 3), sdrScreen))
        // An HDR screen needs none.
        assertNull(ReceiverFixes.toneMapOffer(PlaybackSettings(), box(3, 3), caps().copy(sdrRequest = true)))
    }

    @Test fun theFindingGoesInThePictureFacts() {
        val s = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV", clips = mapOf(clip("HEVC 4K HDR10").key to CheckedClip(Outcome.PASSED, toneMapped = true))))
        assertEquals(mapOf("HDR10" to true), PictureFacts.of(sdrScreen, s, null).toneMaps)
    }
}
