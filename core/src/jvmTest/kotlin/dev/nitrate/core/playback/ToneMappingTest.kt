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
