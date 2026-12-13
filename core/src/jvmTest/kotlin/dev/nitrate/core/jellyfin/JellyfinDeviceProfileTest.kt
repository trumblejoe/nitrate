package dev.nitrate.core.jellyfin

import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.caps
import dev.nitrate.core.playback.LearnedFailure
import dev.nitrate.core.playback.Override
import dev.nitrate.core.playback.PlaybackSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JellyfinDeviceProfileTest {
    private fun videoCodecs(settings: PlaybackSettings, c: DeviceCapabilities = caps()) =
        JellyfinDeviceProfile.create(c, settings).directPlayProfiles
            .first { it.type == "Video" }.videoCodec!!.split(",")

    private fun condition(settings: PlaybackSettings, codec: String, property: String) =
        JellyfinDeviceProfile.create(caps(), settings).codecProfiles
            .first { it.codec == codec }.conditions.first { it.property == property }.value

    /** A device that passes Dolby Digital (Plus) through to the TV or receiver. */
    private fun passing(): DeviceCapabilities {
        val c = caps(audio = mapOf("aac" to true, "ac3" to true, "eac3" to true, "opus" to true))
        return c.copy(audio = c.audio.mapValues { (codec, a) -> if (codec == "ac3" || codec == "eac3") a.copy(passthrough = true) else a })
    }

    private fun conversionSound(c: DeviceCapabilities, s: PlaybackSettings) =
        JellyfinDeviceProfile.create(c, s).transcodingProfiles.first { it.type == "Video" }.audioCodec.split(",")

    @Test
    fun `a sound to convert is left out so the server converts only the sound`() {
        val c = passing()
        fun audio(convert: Set<String>) = JellyfinDeviceProfile.create(c, PlaybackSettings(), convert).directPlayProfiles.first { it.type == "Video" }.audioCodec!!.split(",")
        assertTrue("opus" in audio(emptySet()))
        val left = audio(setOf("opus"))
        assertFalse("opus" in left)
        // Everything else (and the picture) stays as it was.
        assertTrue(listOf("aac", "ac3", "eac3").all { it in left })
        assertEquals(videoCodecs(PlaybackSettings(), c), JellyfinDeviceProfile.create(c, PlaybackSettings(), setOf("opus")).directPlayProfiles.first { it.type == "Video" }.videoCodec!!.split(","))
    }

    @Test
    fun `converted sound is E-AC-3 when it passes through and nothing needs it decoded`() {
        assertEquals(listOf("eac3", "ac3", "aac"), conversionSound(passing(), PlaybackSettings()))
        // Night mode, dialogue boost or decoding it here need decoded sound: AAC first, as before.
        assertEquals("aac", conversionSound(passing(), PlaybackSettings(dialogueBoost = true)).first())
        assertEquals("aac", conversionSound(passing(), PlaybackSettings(nightMode = true)).first())
        assertEquals("aac", conversionSound(passing(), PlaybackSettings(decodeHere = setOf("eac3"))).first())
        // No passthrough: AAC first.
        assertEquals("aac", conversionSound(caps(audio = mapOf("aac" to true, "ac3" to true, "eac3" to true)), PlaybackSettings()).first())
    }

    @Test
    fun `reported codecs are direct played`() {
        assertEquals(setOf("h264", "hevc"), videoCodecs(PlaybackSettings()).toSet())
    }

    @Test
    fun `Never removes a reported codec and Always adds an unreported one`() {
        val s = PlaybackSettings(overrides = mapOf("hevc" to Override.NEVER, "av1" to Override.ALWAYS))
        assertEquals(setOf("h264", "av1"), videoCodecs(s).toSet())
    }

    @Test
    fun `failures older versions learned no longer turn a format off`() {
        val failure = LearnedFailure(3, "DECODING_FAILED", 0, setOf("a", "b", "c"))
        assertTrue("hevc" in videoCodecs(PlaybackSettings(learnedFailures = mapOf("hevc" to failure))))
    }

    @Test
    fun `a picture converted this time is left out and the original DTS is copied`() {
        val c = caps(audio = mapOf("aac" to true, "ac3" to true, "eac3" to true, "dts" to true))
        val profile = JellyfinDeviceProfile.create(c, PlaybackSettings(), convert = setOf("hevc"))
        assertTrue(profile.directPlayProfiles.none { "hevc" in (it.videoCodec ?: "").split(',') })
        val video = profile.transcodingProfiles.first { it.type == "Video" }
        // Copied when the source has it, never what sound is converted to.
        assertEquals("dts", video.audioCodec.split(',').last())
        assertTrue(video.audioCodec.split(',').first() != "dts")
        // Apple's MP4 conversions don't take it.
        val apple = JellyfinDeviceProfile.create(c.copy(engine = dev.nitrate.core.playback.PlayerEngine.APPLE), PlaybackSettings())
        assertTrue("dts" !in apple.transcodingProfiles.first { it.type == "Video" }.audioCodec.split(','))
    }

    @Test
    fun `per-codec limits cap height and bit depth`() {
        val s = PlaybackSettings(codecMaxHeight = mapOf("h264" to 1080), eightBitOnly = setOf("h264"))
        assertEquals("1080", condition(s, "h264", "Height"))
        assertEquals("8", condition(s, "h264", "VideoBitDepth"))
        assertEquals("2160", condition(s, "hevc", "Height"))
    }

    @Test
    fun `disabling HDR10 leaves SDR and HLG but drops HDR10 and its Dolby Vision fallback`() {
        val ranges = condition(PlaybackSettings(overrides = mapOf("range:HDR10" to Override.NEVER)), "hevc", "VideoRangeType").split("|")
        assertTrue("SDR" in ranges && "HLG" in ranges)
        assertFalse("HDR10" in ranges || "DOVIWithHDR10" in ranges)
    }

    @Test
    fun `Dolby Vision with an HDR10 base layer plays as HDR10 when DV is not supported`() {
        val ranges = condition(PlaybackSettings(), "hevc", "VideoRangeType").split("|")
        assertTrue("DOVIWithHDR10" in ranges)
        assertFalse("DOVI" in ranges)
    }

    @Test
    fun `styled subtitles shown exactly are drawn by the server`() {
        fun methods(styled: dev.nitrate.core.playback.StyledSubtitles, format: String) =
            JellyfinDeviceProfile.create(caps(), PlaybackSettings(subtitleStyle = dev.nitrate.core.playback.SubtitleStyle(styled = styled)))
                .subtitleProfiles.filter { it.format == format }.map { it.method }.toSet()
        assertEquals(setOf("External", "Embed"), methods(dev.nitrate.core.playback.StyledSubtitles.FILE, "ass"))
        assertEquals(setOf("Encode"), methods(dev.nitrate.core.playback.StyledSubtitles.EXACT, "ass"))
        assertEquals(setOf("Encode"), methods(dev.nitrate.core.playback.StyledSubtitles.EXACT, "ssa"))
        // Plain subtitles are untouched.
        assertEquals(setOf("External", "Embed"), methods(dev.nitrate.core.playback.StyledSubtitles.EXACT, "srt"))
    }

    @Test
    fun `Apple's player gets MP4 and MOV, fragmented MP4 HLS and subtitles in HLS or burned in`() {
        val p = JellyfinDeviceProfile.create(caps().copy(engine = dev.nitrate.core.playback.PlayerEngine.APPLE), PlaybackSettings())
        val video = p.directPlayProfiles.first { it.type == "Video" }
        assertEquals("mp4,m4v,mov", video.container)
        assertFalse(p.directPlayProfiles.any { "mkv" in it.container })
        assertEquals("mp4", p.transcodingProfiles.first { it.type == "Video" }.container)
        assertEquals("hls", p.transcodingProfiles.first { it.type == "Video" }.protocol)
        assertEquals(setOf("Hls", "Encode"), p.subtitleProfiles.filter { it.format == "srt" }.map { it.method }.toSet())
        assertEquals(listOf("Encode"), p.subtitleProfiles.filter { it.format == "ass" }.map { it.method })
        assertEquals(listOf("Encode"), p.subtitleProfiles.filter { it.format == "pgssub" }.map { it.method })
        // Media3 keeps MKV and MPEG-TS.
        assertTrue(JellyfinDeviceProfile.create(caps(), PlaybackSettings()).directPlayProfiles.any { "mkv" in it.container })
    }

    @Test
    fun `mpv takes the file as it is, styled and image subtitles included`() {
        val p = JellyfinDeviceProfile.create(caps().copy(engine = dev.nitrate.core.playback.PlayerEngine.MPV), PlaybackSettings())
        assertTrue("avi" in p.directPlayProfiles.first { it.type == "Video" }.container)
        assertEquals(setOf("External", "Embed"), p.subtitleProfiles.filter { it.format == "ass" }.map { it.method }.toSet())
        assertTrue(p.subtitleProfiles.any { it.format == "pgssub" && it.method == "Embed" })
    }

    @Test
    fun `profiles no decoder takes are converted up front, or played in software where it can`() {
        val hevc = dev.nitrate.core.playback.video("hevc").copy(missingProfiles = setOf("rext", "scc"))
        val h264Hw = dev.nitrate.core.playback.video("h264").copy(missingProfiles = setOf("high 4:2:2", "high 4:4:4 predictive"))
        fun profiles(h264: dev.nitrate.core.playback.VideoCodecCaps, settings: PlaybackSettings = PlaybackSettings()) =
            JellyfinDeviceProfile.create(caps(video = listOf(h264, hevc)), settings).codecProfiles

        // HEVC 4:2:2/4:4:4: no decoder here, straight to the server.
        val hevcMain = profiles(h264Hw).first { it.codec == "hevc" && it.applyConditions.isEmpty() }
        assertEquals(listOf("rext", "scc"), hevcMain.conditions.filter { it.property == "VideoProfile" }.map { it.value })

        // H.264 4:2:2 with no software decoder: to the server too.
        val noSoftware = profiles(h264Hw).first { it.codec == "h264" && it.applyConditions.isEmpty() }
        assertEquals(listOf("high 4:2:2", "high 4:4:4 predictive"), noSoftware.conditions.filter { it.property == "VideoProfile" }.map { it.value })

        // With Nitrate's software decoder: played here up to 1080p progressive instead.
        val withSoftware = profiles(h264Hw.copy(softwareProfiles = true)).filter { it.codec == "h264" }
        assertTrue(withSoftware.first { it.applyConditions.isEmpty() }.conditions.none { it.property == "VideoProfile" })
        val soft = withSoftware.first { it.applyConditions.any { c -> c.property == "VideoProfile" } }
        assertEquals("high 4:2:2|high 4:4:4 predictive", soft.applyConditions.single().value)
        assertEquals("1080", soft.conditions.first { it.property == "Height" }.value)
        assertEquals("-ts", soft.container)

        // Server converts for H.264 4:2:2 and 4:4:4 (a box too slow to decode them in software): to the server again.
        val converts = PlaybackSettings(overrides = mapOf(dev.nitrate.core.playback.CapabilityRules.H264_422 to Override.NEVER))
        val toServer = profiles(h264Hw.copy(softwareProfiles = true), converts).filter { it.codec == "h264" }
        assertEquals(listOf("high 4:2:2", "high 4:4:4 predictive"), toServer.first { it.applyConditions.isEmpty() }.conditions.filter { it.property == "VideoProfile" }.map { it.value })
        assertTrue(toServer.none { it.applyConditions.any { c -> c.property == "VideoProfile" } })
        // Offered only where Nitrate's decoder takes them, and flipped Automatic ↔ Server converts.
        val c = caps(video = listOf(h264Hw.copy(softwareProfiles = true)))
        assertEquals(true, dev.nitrate.core.playback.CapabilityRules.h264Profiles(c, PlaybackSettings())?.allowed)
        assertEquals(false, dev.nitrate.core.playback.CapabilityRules.h264Profiles(c, converts)?.allowed)
        assertEquals(null, dev.nitrate.core.playback.CapabilityRules.h264Profiles(caps(video = listOf(h264Hw)), PlaybackSettings()))
        val id = dev.nitrate.core.playback.CapabilityRules.H264_422
        assertEquals(converts.overrides, dev.nitrate.core.playback.NitrateDecoder.next(PlaybackSettings(), id, available = true).overrides)
        assertEquals(emptyMap<String, Override>(), dev.nitrate.core.playback.NitrateDecoder.next(converts, id, available = true).overrides)

        // "Always" for the codec: the user says it plays everything.
        val always = profiles(h264Hw, PlaybackSettings(overrides = mapOf("hevc" to Override.ALWAYS))).first { it.codec == "hevc" && it.applyConditions.isEmpty() }
        assertTrue(always.conditions.none { it.property == "VideoProfile" })
    }

    /**
     * The Big O on a Fire TV (H.264 High 4:2:2 10-bit, Server converts): Jellyfin copied the source's
     * bit depth and profile into the encode, and the hardware decoder failed on what came back.
     * Conversions are 8-bit and in the profiles the hardware decodes.
     */
    @Test
    fun `a conversion is made for the hardware decoder, not the software one`() {
        val h264 = dev.nitrate.core.playback.video("h264", tenBit = false).copy(softwareTenBit = true, softwareProfiles = true, missingProfiles = setOf("high 4:2:2", "high 4:4:4 predictive"))
        val converts = PlaybackSettings(overrides = mapOf(dev.nitrate.core.playback.CapabilityRules.H264_422 to Override.NEVER))
        for (settings in listOf(PlaybackSettings(), converts)) {
            val profiles = JellyfinDeviceProfile.create(caps(video = listOf(h264, dev.nitrate.core.playback.video("hevc"))), settings).codecProfiles
            val forConversions = profiles.single { it.codec == "h264" && it.container == "ts" }
            assertEquals("8", forConversions.conditions.single { it.property == "VideoBitDepth" }.value)
            assertEquals("high|main|constrained baseline|baseline", forConversions.conditions.single { it.property == "VideoProfile" }.value)
            // 10-bit HEVC decoded in hardware: nothing added for its conversions.
            assertTrue(profiles.none { it.codec == "hevc" && it.container == "ts" })
        }
        // Hardware that decodes 10-bit but lacks a profile: the 10-bit profile leads, as Jellyfin's
        // encoder makes the first one (main,main10 made a 10-bit film 8-bit HEVC on the Fire TV).
        val fireTv = JellyfinDeviceProfile.create(caps(video = listOf(h264, dev.nitrate.core.playback.video("hevc").copy(missingProfiles = setOf("rext")))), PlaybackSettings()).codecProfiles
        assertEquals("main 10|main", fireTv.single { it.codec == "hevc" && it.container == "ts" }.conditions.single { it.property == "VideoProfile" }.value)
        val tenBitH264 = dev.nitrate.core.playback.video("h264").copy(missingProfiles = setOf("high 4:2:2"))
        assertEquals("high 10|high|main|constrained baseline|baseline", JellyfinDeviceProfile.create(caps(video = listOf(tenBitH264)), PlaybackSettings()).codecProfiles
            .single { it.codec == "h264" && it.container == "ts" }.conditions.single { it.property == "VideoProfile" }.value)

        // A device whose hardware takes everything: nothing added, 10-bit conversions kept.
        assertTrue(JellyfinDeviceProfile.create(caps(), PlaybackSettings()).codecProfiles.none { it.container == "ts" })

        // H.264 sent to Nitrate's decoder: its conversions are 8-bit too (lighter in software).
        val toNitrate = JellyfinDeviceProfile.create(caps(), PlaybackSettings(nitrateDecoder = setOf("h264"))).codecProfiles
        assertEquals("8", toNitrate.single { it.codec == "h264" && it.container == "ts" }.conditions.single { it.property == "VideoBitDepth" }.value)

        // A conversion that failed to decode: the plainest one this play, H.264 only, 8-bit, common profiles.
        val plain = JellyfinDeviceProfile.create(caps(), PlaybackSettings(), setOf(JellyfinDeviceProfile.PLAIN_CONVERSION))
        assertEquals("h264", plain.transcodingProfiles.first { it.type == "Video" }.videoCodec)
        val plainRule = plain.codecProfiles.single { it.codec == "h264" && it.container == "ts" }
        assertEquals("8", plainRule.conditions.single { it.property == "VideoBitDepth" }.value)
        assertEquals("high|main|constrained baseline|baseline", plainRule.conditions.single { it.property == "VideoProfile" }.value)
        // The plain marker is no codec: nothing else is left out of the profile.
        assertEquals(JellyfinDeviceProfile.create(caps(), PlaybackSettings()).directPlayProfiles, plain.directPlayProfiles)

        // The report says what conversions are asked for.
        assertEquals("hevc, h264 (h264: 8-bit, high/main/constrained baseline/baseline)",
            JellyfinDeviceProfile.conversionSummary(caps(video = listOf(h264, dev.nitrate.core.playback.video("hevc"))), PlaybackSettings()))
        assertEquals("hevc, h264 (bit depth and profile as the device's rules allow)", JellyfinDeviceProfile.conversionSummary(caps(), PlaybackSettings()))
    }

    @Test
    fun `a profile is missing only when none of the decoders takes it`() {
        val a = dev.nitrate.core.playback.video("h264").copy(missingProfiles = setOf("high 4:2:2", "high 4:4:4 predictive"))
        val b = dev.nitrate.core.playback.video("h264").copy(decoderName = "c2.other", missingProfiles = setOf("high 4:4:4 predictive"))
        assertEquals(setOf("high 4:4:4 predictive"), dev.nitrate.core.playback.VideoCodecCaps.combine(listOf(a, b))!!.missingProfiles)
    }

    @Test
    fun `no bitrate cap by default`() {
        assertEquals(dev.nitrate.core.playback.PlaybackSettings.NO_LIMIT, JellyfinDeviceProfile.create(caps(), PlaybackSettings()).maxStreamingBitrate)
    }

    @Test
    fun `AVI, MPEG program streams and FLV play as they are in Media3`() {
        val containers = JellyfinDeviceProfile.create(caps(), PlaybackSettings()).directPlayProfiles.first { it.type == "Video" }.container.split(",")
        assertTrue(listOf("avi", "mpg", "mpeg", "vob", "flv").all { it in containers })
    }
}
