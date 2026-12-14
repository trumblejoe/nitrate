package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import dev.nitrate.core.words.assertEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTestTest {
    private fun applyAll(results: List<ClipResult>, caps: DeviceCapabilities = caps(), start: PlaybackSettings = PlaybackSettings()) =
        PlaybackTest.suggestions(results, caps, start).fold(start) { s, suggestion -> suggestion.apply(s) }

    private val dtsDecoded = PlaybackTest.CLIPS.first { it.codec == "dts" && it.decodedHere }
    private fun decoded(channels: Int) = ClipResult(dtsDecoded, Outcome.PASSED, "c2.dolby.eac3.decoder", dev.nitrate.core.words.Words.plain(""), channels = channels)
    private val withNitrate = caps().copy(nitrateDecodes = setOf("dts", "truehd"))

    @Test
    fun `5_1 decoded here and folded to stereo is offered Nitrate's decoder`() {
        val s = applyAll(listOf(decoded(2)), withNitrate)
        assertTrue("dts" in s.nitrateDecoder)
        assertTrue("dts" !in s.overrides)
    }

    @Test
    fun `5_1 decoded here with a speaker misplaced is offered Nitrate's decoder`() {
        val wrong = decoded(6).copy(placement = Placement(placed = false, misplaced = listOf(dev.nitrate.core.words.Words.plain("Center from Front left"))))
        val s = applyAll(listOf(wrong), withNitrate)
        assertTrue("dts" in s.nitrateDecoder)
        assertTrue("dts" !in s.overrides)
    }

    @Test
    fun `5_1 decoded here with every channel is left alone`() {
        assertTrue(PlaybackTest.suggestions(listOf(decoded(6).copy(placement = Placement(placed = true))), withNitrate, PlaybackSettings()).isEmpty())
    }

    @Test
    fun `a fold-down is not offered Nitrate's decoder where the build has none, or once chosen`() {
        assertTrue(PlaybackTest.suggestions(listOf(decoded(2)), caps(), PlaybackSettings()).isEmpty())
        assertTrue(PlaybackTest.suggestions(listOf(decoded(2)), withNitrate, PlaybackSettings(nitrateDecoder = setOf("dts"))).isEmpty())
    }

    @Test
    fun `decoded here clips are kept apart from the passthrough ones`() {
        val dts = PlaybackTest.CLIPS.filter { it.codec == "dts" }
        assertEquals(2, dts.map { it.key }.distinct().size)
        assertEquals("dts_51_walk.mka#decoded", dtsDecoded.key)
    }

    @Test
    fun `4K failure with 1080p passing limits resolution, not the codec`() {
        val s = applyAll(listOf(pass("H.264 1080p"), slow("H.264 4K")))
        assertEquals(1080, s.codecMaxHeight["h264"])
        assertTrue("h264" !in s.overrides)
    }

    @Test
    fun `10-bit failure at the same height limits bit depth`() {
        val s = applyAll(listOf(pass("H.264 1080p"), fail("H.264 1080p 10-bit")))
        assertTrue("h264" in s.eightBitOnly)
        assertTrue("h264" !in s.codecMaxHeight)
    }

    @Test
    fun `failing base clip disables the codec and nothing narrower`() {
        val s = applyAll(listOf(fail("HEVC 1080p"), fail("HEVC 4K 10-bit")))
        assertEquals(Override.NEVER, s.overrides["hevc"])
        assertTrue(s.codecMaxHeight.isEmpty() && s.eightBitOnly.isEmpty())
    }

    @Test
    fun `HDR failure with a passing SDR twin disables only that HDR format`() {
        val s = applyAll(listOf(pass("HEVC 1080p"), pass("HEVC 4K 10-bit"), fail("HEVC 4K HDR10")))
        assertEquals(Override.NEVER, s.overrides[PlaybackSettings.hdrId("HDR10")])
        assertTrue("hevc" !in s.overrides)
    }

    @Test
    fun `HDR failure without a passing twin is blamed on resolution instead`() {
        val s = applyAll(listOf(pass("HEVC 1080p"), pass("HEVC 1080p HLG"), fail("HEVC 4K 10-bit"), fail("HEVC 4K HDR10")))
        assertEquals(1080, s.codecMaxHeight["hevc"])
        assertTrue(PlaybackSettings.hdrId("HDR10") !in s.overrides)
    }

    @Test
    fun `codec that works but is not reported gets forced on`() {
        val s = applyAll(listOf(pass("AV1 1080p")), caps = caps(video = listOf(video("h264"))))
        assertEquals(Override.ALWAYS, s.overrides["av1"])
    }

    @Test
    fun `audio claimed but failing is disabled, unclaimed but working is enabled`() {
        val s = applyAll(listOf(fail("Dolby Digital 5.1"), pass("DTS 5.1")), caps = caps(audio = mapOf("ac3" to true, "dts" to false)))
        assertEquals(Override.NEVER, s.overrides["ac3"])
        assertEquals(Override.ALWAYS, s.overrides["dts"])
    }

    @Test
    fun `nothing is suggested once applied`() {
        val results = listOf(pass("H.264 1080p"), slow("H.264 4K"), fail("Dolby Digital 5.1"))
        val applied = applyAll(results)
        assertTrue(PlaybackTest.suggestions(results, caps(), applied).isEmpty())
    }

    @Test
    fun `claimed reflects resolution, bit depth and HDR`() {
        val c = caps(video = listOf(video("hevc", maxHeight = 1080, tenBit = false)), hdr = emptySet())
        assertTrue(clip("HEVC 1080p").claimed(c))
        assertTrue(!clip("HEVC 4K 10-bit").claimed(c))
        assertTrue(!clip("HEVC 1080p HLG").claimed(c))
    }

    @Test
    fun `the library's hardest file of a software-only format decides whether the server converts it`() {
        val file = HeaviestFile("vc1", "item-1", 1920, 1080, 23.976, 24_000_000, runTimeMs = 6_000_000)
        assertEquals("1080p, 24 Mbps, 23.976 fps", file.describe)
        val sample = PlaybackTest.librarySample(file)
        assertEquals("library:vc1", sample.key)
        assertEquals(2_000_000L, sample.startMs)
        val software = caps(video = listOf(VideoCodecCaps("h264", "video/avc", "c2.h264", true, 3840, 2160, true), VideoCodecCaps("vc1", "video/wvc1", "nitrate.ffmpeg.vc1", false, 1920, 1080, false)))
        assertEquals(listOf("vc1"), PlaybackTest.softwareOnly(software))

        val slow = ClipResult(sample, Outcome.SLOW, "nitrate.ffmpeg.vc1", dev.nitrate.core.words.Words.plain("Dropped 90 of 480 frames"), 390, 90)
        val s = applyAll(listOf(slow), software)
        assertEquals(Override.NEVER, s.overrides["vc1"])
        // Smooth: Automatic stays (no suggestion), and nothing narrower is guessed from it.
        val smooth = ClipResult(sample, Outcome.PASSED, "nitrate.ffmpeg.vc1", dev.nitrate.core.words.Words.plain("Showed 480 frames"), 480, 0)
        assertTrue(PlaybackTest.suggestions(listOf(smooth), software, PlaybackSettings()).isEmpty())

        val check = DeviceCheck(0, "Stick", clips = mapOf(sample.key to CheckedClip(Outcome.SLOW, shown = 390, dropped = 90)))
        assertEquals("Device check: your hardest VC-1 file was too demanding for this device (90 of 480 frames dropped); Server converts suits it", PlaybackTest.measured(check, "vc1"))
        assertEquals(null, PlaybackTest.measured(check, "mpeg2video"))
    }

    /** The Big O on a Fire TV: H.264 in hardware, its 4:2:2 and 10-bit files in Nitrate's decoder, each timed on its own. */
    @Test
    fun `kinds of a hardware codec decoded in software here are timed apart and converted alone`() {
        val stick = caps(video = listOf(video("h264").copy(tenBit = false, softwareTenBit = true, missingProfiles = setOf("high 4:2:2"), softwareProfiles = true)))
        assertEquals(listOf(DecodeGroups.H264_TEN_BIT, DecodeGroups.H264_422), DecodeGroups.here(stick, PlaybackSettings()))
        assertEquals(listOf("h264", DecodeGroups.H264_TEN_BIT, DecodeGroups.H264_422), PlaybackTest.sampleCodecs(stick, PlaybackSettings()))
        // Sent to the server already, or all of H.264 one way: not timed.
        assertEquals(listOf(DecodeGroups.H264_TEN_BIT), DecodeGroups.here(stick, PlaybackSettings(overrides = mapOf(CapabilityRules.H264_422 to Override.NEVER))))
        assertTrue(DecodeGroups.here(stick, PlaybackSettings(nitrateDecoder = setOf("h264"))).isEmpty())
        assertTrue(DecodeGroups.here(caps(video = listOf(video("h264"))), PlaybackSettings()).isEmpty())

        val file = HeaviestFile(DecodeGroups.H264_422, "bigo", 1440, 1080, 23.976, 11_000_000, 10, runTimeMs = 1_500_000, files = 26)
        assertTrue(PlaybackTest.worthSampling(stick, file))
        assertTrue(!PlaybackTest.worthSampling(stick, file.copy(height = 2160)))
        assertEquals(mapOf(DecodeGroups.H264_422 to 26), PlaybackTest.libraryFormats(stick, listOf(file)))
        val sample = PlaybackTest.librarySample(file)
        assertEquals("library:h264:422", sample.key)
        assertEquals("h264", sample.codec)
        assertEquals("Your hardest H.264 4:2:2 and 4:4:4 file (1080p, 10-bit, 11 Mbps, 23.976 fps)", sample.shown)

        val slow = ClipResult(sample, Outcome.SLOW, "nitrate.ffmpeg.h264", dev.nitrate.core.words.Words.plain("Dropped 120 of 480 frames"), 360, 120)
        val s = applyAll(listOf(slow), stick)
        assertEquals(mapOf(CapabilityRules.H264_422 to Override.NEVER), s.overrides)
        assertTrue(PlaybackTest.suggestions(listOf(slow), stick, s).isEmpty())
        val tenBit = PlaybackTest.librarySample(file.copy(codec = DecodeGroups.H264_TEN_BIT))
        val t = applyAll(listOf(ClipResult(tenBit, Outcome.SLOW, "nitrate.ffmpeg.h264", dev.nitrate.core.words.Words.plain(""), 360, 120)), stick)
        assertEquals(setOf("h264"), t.eightBitOnly)
        assertTrue(t.overrides.isEmpty())

        // Not timed yet: the Checkup names it, and What this device plays counts its files.
        val before = PlaybackSettings(deviceCheck = DeviceCheck(1, "AFTKRT", clips = mapOf("h264_1080p.mp4" to CheckedClip(Outcome.PASSED))), libraryFormats = mapOf(DecodeGroups.H264_422 to 26))
        assertTrue("library:h264:422" in dev.nitrate.core.setup.Checkup.newPlaybackClips(before, stick))
        assertEquals("26 H.264 4:2:2 and 4:4:4 files in your library, not yet timed here", DecodeGroups.libraryNote(before, DecodeGroups.H264_422))
        val timed = before.copy(deviceCheck = before.deviceCheck!!.copy(clips = before.deviceCheck!!.clips + ("library:h264:422" to CheckedClip(Outcome.SLOW, shown = 360, dropped = 120))))
        assertTrue("library:h264:422" !in dev.nitrate.core.setup.Checkup.newPlaybackClips(timed, stick))
        // Set to Server converts since: no longer a part to run.
        assertTrue("library:h264:422" !in dev.nitrate.core.setup.Checkup.newPlaybackClips(before.copy(overrides = mapOf(CapabilityRules.H264_422 to Override.NEVER)), stick))
        val row = DevicePlays.rows(stick, timed).first { it.id == CapabilityRules.H264_422 }
        assertEquals(SettingsChange.ConvertHere(CapabilityRules.H264_422), row.fix)
    }
}

class DolbyVisionAdviceTest {
    private val dvCaps = caps().copy(hdr = setOf("HDR10", "HLG", "DOVI"), dolbyVisionProfiles = setOf(5, 8))
    private fun result(label: String, outcome: Outcome) = ClipResult(clip(label), outcome, null, dev.nitrate.core.words.Words.plain(""))
    private fun advice(vararg results: ClipResult, c: DeviceCapabilities = dvCaps) =
        PlaybackTest.suggestions(listOf(pass("HEVC 1080p"), pass("HEVC 4K 10-bit")) + results, c, PlaybackSettings())
            .fold(PlaybackSettings()) { s, x -> x.apply(s) }

    @Test
    fun `claimed Dolby Vision that falls back to HDR10 gets disabled`() {
        val s = advice(result("Dolby Vision 8.1 4K", Outcome.FALLBACK), result("Dolby Vision 5 4K", Outcome.FAILED))
        assertEquals(Override.NEVER, s.overrides[PlaybackSettings.hdrId("DOVI")])
        assertTrue("hevc" !in s.overrides)
    }

    @Test
    fun `Dolby Vision that really plays needs no change`() {
        val s = advice(result("Dolby Vision 8.1 4K", Outcome.PASSED), result("Dolby Vision 5 4K", Outcome.PASSED))
        assertTrue(s.overrides.isEmpty())
    }

    @Test
    fun `falling back on a TV without Dolby Vision is expected, not a mismatch`() {
        val noDv = caps()
        assertFalse(clip("Dolby Vision 8.1 4K").claimed(noDv))
        val s = advice(result("Dolby Vision 8.1 4K", Outcome.FALLBACK), result("Dolby Vision 5 4K", Outcome.FAILED), c = noDv)
        assertTrue(s.overrides.isEmpty())
    }

    @Test
    fun `claim needs the decoder profile as well as the display`() {
        val displayOnly = dvCaps.copy(dolbyVisionProfiles = setOf(8))
        assertTrue(clip("Dolby Vision 8.1 4K").claimed(displayOnly))
        assertFalse(clip("Dolby Vision 5 4K").claimed(displayOnly))
    }

    /** Hardware formats are sampled only when the library's hardest file comes near the decoder's rating; too much, and only 4K is converted. */
    @Test
    fun `hardware formats near their limits are sampled, and a slow one converts only above 1080p`() {
        val box = caps(video = listOf(video("hevc").copy(fps4k = 30f, fps1080 = 60f), video("h264")))
        assertTrue(PlaybackTest.worthSampling(box, HeaviestFile("hevc", "a", 3840, 2160, 29.97, 40_000_000)))
        assertTrue(!PlaybackTest.worthSampling(box, HeaviestFile("hevc", "b", 3840, 2160, 23.976, 40_000_000)))
        assertTrue(PlaybackTest.worthSampling(box, HeaviestFile("hevc", "c", 3840, 2160, 23.976, 80_000_000)))
        assertTrue(!PlaybackTest.worthSampling(box, HeaviestFile("h264", "d", 1920, 1080, 23.976, 20_000_000)))
        val sample = PlaybackTest.librarySample(HeaviestFile("hevc", "a", 3840, 2160, 29.97, 40_000_000, runTimeMs = 6_000_000))
        val slow = ClipResult(sample, Outcome.SLOW, "c2.vendor.hevc", dev.nitrate.core.words.Words.plain("Dropped 60 of 600 frames"), 540, 60)
        val s = PlaybackTest.suggestions(listOf(slow), box, PlaybackSettings()).fold(PlaybackSettings()) { acc, x -> x.apply(acc) }
        assertEquals(1080, s.codecMaxHeight["hevc"])
        assertEquals(null, s.overrides["hevc"])
    }

    @Test
    fun `the 4-2-2 clip is claimed only where a decoder takes the profile`() {
        val clip = PlaybackTest.CLIPS.first { it.profile == "high 4:2:2" }
        val noProfile = caps(video = listOf(video("h264").copy(missingProfiles = setOf("high 4:2:2"))))
        assertTrue(!clip.claimed(noProfile))
        assertTrue(clip.claimed(caps(video = listOf(video("h264").copy(missingProfiles = setOf("high 4:2:2"), softwareProfiles = true)))))
        assertTrue(clip.claimed(caps(video = listOf(video("h264")))))
    }
}
