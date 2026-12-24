package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.jellyfin.ProfileCheck
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackPredictionTest {
    private val tv = caps().copy(
        audio = mapOf(
            "aac" to AudioCodecCaps("aac", "c2.aac", passthrough = false),
            "ac3" to AudioCodecCaps("ac3", "c2.ac3", passthrough = true),
            "eac3" to AudioCodecCaps("eac3", "c2.eac3", passthrough = true),
        ),
    )

    private fun film(
        video: MediaStream = MediaStream(0, StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, rangeType = "HDR10", frameRate = 23.976f),
        audio: MediaStream = MediaStream(1, StreamKind.AUDIO, codec = "eac3", channels = 6, isDefault = true),
        subtitles: List<MediaStream> = emptyList(),
        container: String = "mkv",
        bitrate: Int = 60_000_000,
    ) = MediaSource("s", container, bitrate, listOf(video, audio) + subtitles)

    private val display = DisplaySnapshot(
        DisplayMode(1, 3840, 2160, 59.94f),
        listOf(DisplayMode(1, 3840, 2160, 59.94f), DisplayMode(2, 3840, 2160, 23.976f), DisplayMode(3, 3840, 2160, 24f)),
    )

    @Test fun aUhdRemuxPlaysAsItIsWithItsSoundUntouched() {
        val p = ProfileCheck.predict(tv, PlaybackSettings(), film(bitrate = 110_000_000), display = display)
        assertEquals(PredictedDelivery.DIRECT, p.delivery)
        assertEquals(DecoderTier.HARDWARE, p.decoder)
        assertEquals(SoundRoute.PASSTHROUGH, p.sound)
        assertEquals("HDR10 as it is", p.hdr)
        assertTrue(p.picture!!.startsWith("HEVC 4K 10-bit HDR10 23.976 fps"), p.picture)
    }

    @Test fun soundTheDeviceCantPlayIsConvertedAloneAndTheReasonSaysWhy() {
        val p = ProfileCheck.predict(tv, PlaybackSettings(), film(audio = MediaStream(1, StreamKind.AUDIO, codec = "truehd", channels = 8)))
        assertEquals(PredictedDelivery.SOUND_CONVERTED, p.delivery)
        assertEquals(SoundRoute.CONVERTED, p.sound)
        assertTrue(p.reasons.english().single().startsWith("This device cannot play Dolby TrueHD audio"), p.reasons.toString())
    }

    @Test fun pictureSubtitlesWithASoundConversion() {
        val truehd = MediaStream(1, StreamKind.AUDIO, codec = "truehd", channels = 8)
        val pgs = MediaStream(2, StreamKind.SUBTITLE, codec = "PGSSUB", language = "eng")
        // Played as it is, this device draws them.
        assertEquals(PredictedDelivery.DIRECT, ProfileCheck.predict(tv, PlaybackSettings(), film(subtitles = listOf(pgs)), subtitleIndex = 2).delivery)
        // PGS goes beside the converted stream as its own file, drawn here: the sound alone is converted.
        assertEquals(PredictedDelivery.SOUND_CONVERTED, ProfileCheck.predict(tv, PlaybackSettings(), film(audio = truehd, subtitles = listOf(pgs)), subtitleIndex = 2).delivery)
        // DVD subtitles have no such file: the server draws them in, picture and all.
        val dvd = MediaStream(3, StreamKind.SUBTITLE, codec = "dvdsub", language = "eng")
        val p = ProfileCheck.predict(tv, PlaybackSettings(), film(audio = truehd, subtitles = listOf(dvd)), subtitleIndex = 3)
        assertEquals(PredictedDelivery.CONVERTED, p.delivery)
        assertTrue(p.reasons.english().any { it.startsWith("DVD subtitles cannot be carried in the converted stream") }, p.reasons.toString())
        // With the Companion handing DVD and DVB tracks out, this device draws them: the sound alone is converted.
        val dvb = MediaStream(4, StreamKind.SUBTITLE, codec = "dvbsub", language = "eng")
        val withCompanion = ProfileCheck.predict(tv, PlaybackSettings(), film(audio = truehd, subtitles = listOf(dvd)), subtitleIndex = 3, picturesFromCompanion = true)
        assertEquals(PredictedDelivery.SOUND_CONVERTED, withCompanion.delivery)
        assertEquals("Shown as they are (picture subtitles)", withCompanion.subtitles)
        assertEquals(PredictedDelivery.SOUND_CONVERTED, ProfileCheck.predict(tv, PlaybackSettings(), film(audio = truehd, subtitles = listOf(dvb)), subtitleIndex = 4, picturesFromCompanion = true).delivery)
        // An external .idx/.sub is never burned in either.
        val idx = MediaStream(5, StreamKind.SUBTITLE, codec = "dvdsub", language = "eng", isExternal = true)
        assertEquals(PredictedDelivery.DIRECT, ProfileCheck.predict(tv, PlaybackSettings(), film(subtitles = listOf(idx)), subtitleIndex = 5, picturesFromCompanion = true).delivery)
        // Only Media3 draws them: on the computer's player the Companion's copy isn't used.
        assertEquals(PredictedDelivery.CONVERTED, ProfileCheck.predict(tv.copy(engine = PlayerEngine.MPV), PlaybackSettings(), film(audio = truehd, subtitles = listOf(dvd)), subtitleIndex = 3, picturesFromCompanion = true).delivery)
        // Apple's player takes no picture subtitles at all: drawn in by the server.
        val apple = caps().copy(engine = PlayerEngine.APPLE)
        val small = MediaSource("s", "mp4", 20_000_000, listOf(MediaStream(0, StreamKind.VIDEO, codec = "hevc", width = 1920, height = 1080), MediaStream(1, StreamKind.AUDIO, codec = "aac", channels = 2), pgs))
        assertEquals(PredictedDelivery.CONVERTED, ProfileCheck.verdict(apple, PlaybackSettings(), small, null, 2).delivery)
    }

    @Test fun pgsGoesBesideAConversionAsItsOwnFileOnAndroidOnly() {
        val methods = { c: DeviceCapabilities -> dev.nitrate.core.jellyfin.JellyfinDeviceProfile.create(c, PlaybackSettings()).subtitleProfiles.filter { it.format == "pgssub" }.map { it.method } }
        assertEquals(listOf("Embed", "External", "Encode"), methods(tv))
        assertEquals(listOf("Embed", "Encode"), methods(tv.copy(engine = PlayerEngine.MPV)))
        assertEquals(listOf("Embed", "Encode"), dev.nitrate.core.jellyfin.JellyfinDeviceProfile.create(tv, PlaybackSettings()).subtitleProfiles.filter { it.format == "dvdsub" }.map { it.method })
    }

    @Test fun hdrOnAnSdrDisplayIsToneMappedByTheServer() {
        val p = ProfileCheck.predict(tv.copy(hdr = emptySet()), PlaybackSettings(), film())
        assertEquals(PredictedDelivery.CONVERTED, p.delivery)
        assertTrue(p.hdr!!.startsWith("Tone-mapped to SDR"), p.hdr)
        assertTrue(p.reasons.english().any { "the display does not report HDR10 (Android says it shows no HDR)" in it }, p.reasons.toString())
    }

    /** Where the server converts, from its settings: before playing, for everyone with the Companion. */
    @Test fun theServersEncodersSayWhereItConverts() {
        val intel = ServerEncoders("qsv", hardwareEncoding = true, hardwareDecodes = listOf("h264", "hevc"), hevc10Decode = false, hevc = true, toneMapping = "hardware")
        val p = ProfileCheck.predict(tv.copy(hdr = emptySet()), PlaybackSettings(), film(), encoders = intel)
        // 10-bit HEVC isn't read on the chip here, so the processor reads it first.
        assertEquals("Read on the processor, encoded to HEVC on the graphics chip (Intel Quick Sync)", p.conversion)
        assertTrue(p.rows().any { it.first.english() == "Conversion" })
        assertEquals("Tone-mapped to SDR by the server on the graphics chip (Intel Quick Sync) (see why above)", p.hdr)
        // HEVC encoding off on the server: the picture comes out as H.264 whatever the device takes.
        val noHevc = ProfileCheck.predict(tv.copy(hdr = emptySet()), PlaybackSettings(), film(), encoders = intel.copy(hevc = false, hevc10Decode = true, toneMapping = "off"))
        assertEquals("Read and encoded to H.264 on the graphics chip (Intel Quick Sync)", noHevc.conversion)
        assertTrue("washed out" in noHevc.hdr!!, noHevc.hdr)
        // Played as it is: nothing about converting.
        kotlin.test.assertNull(ProfileCheck.predict(tv, PlaybackSettings(), film(), encoders = intel).conversion)
    }

    /** Converted for another reason on a screen that takes HDR: Jellyfin makes it 8-bit SDR, in HEVC as in H.264. */
    @Test fun aConversionNeverKeepsHdr() {
        val small = tv.copy(video = mapOf("h264" to video("h264"), "hevc" to video("hevc", maxHeight = 1080)))
        val kept = ProfileCheck.predict(small, PlaybackSettings(), film())
        assertEquals(PredictedDelivery.CONVERTED, kept.delivery)
        assertEquals("Tone-mapped to SDR by the server: it converts to 8-bit HEVC, which carries no HDR", kept.hdr)
        assertTrue(kept.picture!!.endsWith("converted to HEVC SDR"), kept.picture)
        // The server's tone mapping off: the colours aren't adjusted, and it says so.
        val untoned = ProfileCheck.predict(small, PlaybackSettings(), film(), encoders = ServerEncoders(toneMapping = "off"))
        assertEquals("SDR: the server converts it to HEVC with its tone mapping off, so colours come out washed out", untoned.hdr)
        // Only H.264 here: H.264 carries no HDR, so the server tone-maps.
        val h264 = tv.copy(video = mapOf("h264" to video("h264", maxHeight = 1080)))
        val sdr = ProfileCheck.predict(h264, PlaybackSettings(), film())
        assertTrue(sdr.hdr!!.startsWith("Tone-mapped to SDR by the server") && "which carries no HDR" in sdr.hdr!!, sdr.hdr)
        assertTrue(sdr.picture!!.endsWith(" SDR"), sdr.picture)
    }

    @Test fun encodersFromTheServersOwnSettings() {
        val json = kotlinx.serialization.json.Json.parseToJsonElement(
            """{"HardwareAccelerationType":"none","EnableHardwareEncoding":true,"HardwareDecodingCodecs":["h264"],"EnableTonemapping":true,"TonemappingAlgorithm":"bt2390","AllowHevcEncoding":false,"EncoderPreset":"veryfast"}""",
        ) as kotlinx.serialization.json.JsonObject
        val e = ServerEncoders.of(json)
        assertEquals(ServerEncoders("none", false, emptyList(), false, hevc = false, av1 = false, toneMapping = "processor", toneMapWith = "bt2390", preset = "veryfast"), e)
        // The processor tone-maps whatever the setting says; a graphics chip only when it's on.
        fun toneMapping(accel: String) = ServerEncoders.of(kotlinx.serialization.json.Json.parseToJsonElement("""{"HardwareAccelerationType":"$accel","EnableTonemapping":false}""") as kotlinx.serialization.json.JsonObject).toneMapping
        assertEquals("processor", toneMapping("none"))
        assertEquals("off", toneMapping("qsv"))
        assertEquals("Read and encoded to H.264 on the processor", e.conversion("hevc", true, e.encodesTo(true)))
    }

    @Test fun toneMappingNamesTheSettingWhenItIsASetting() {
        // The display takes HDR10, but it's set to Never: say so rather than blame the display.
        val settings = PlaybackSettings(overrides = mapOf(PlaybackSettings.hdrId("HDR10") to Override.NEVER))
        val p = ProfileCheck.predict(tv.copy(hdr = setOf("HDR10")), settings, film())
        assertEquals(listOf("HDR10 is tone-mapped to SDR by the server: HDR10 is set to Server converts (Picture & Sound → Advanced → Formats)"), p.reasons)
        // Dolby Vision over HDR10 on a display with neither, HDR10 also set to Never: both causes.
        val dv = film(video = MediaStream(0, StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, rangeType = "DOVIWithHDR10"))
        val both = ProfileCheck.predict(tv.copy(hdr = emptySet()), settings, dv)
        assertEquals(
            "Dolby Vision is tone-mapped to SDR by the server: HDR10 is set to Server converts (Picture & Sound → Advanced → Formats); the display does not report Dolby Vision (Android says it shows no HDR)",
            both.reasons.english().single(),
        )
    }

    @Test fun profilesNoDecoderTakesAreConvertedUpFront() {
        val hevc = video("hevc").copy(missingProfiles = setOf("rext"))
        val p = ProfileCheck.predict(tv.copy(video = mapOf("hevc" to hevc, "h264" to video("h264"))), PlaybackSettings(),
            film(video = MediaStream(0, StreamKind.VIDEO, codec = "hevc", profile = "Rext", width = 1920, height = 1080, bitDepth = 10)))
        assertEquals(PredictedDelivery.CONVERTED, p.delivery)
        assertTrue(p.reasons.english().any { "4:2:2/4:4:4" in it }, p.reasons.toString())
    }

    @Test fun anAviPlaysAsItIsNow() {
        val p = ProfileCheck.predict(tv, PlaybackSettings(), film(container = "avi", video = MediaStream(0, StreamKind.VIDEO, codec = "h264", width = 1280, height = 720), audio = MediaStream(1, StreamKind.AUDIO, codec = "ac3", channels = 6)))
        assertEquals(PredictedDelivery.DIRECT, p.delivery)
    }

    @Test fun pictureSubtitlesInTheirOwnFile() {
        // A .sup next to the film: handed over as a file and drawn here, the film playing as it is.
        val sup = MediaStream(3, StreamKind.SUBTITLE, codec = "pgssub", isExternal = true)
        val here = ProfileCheck.predict(tv, PlaybackSettings(), film(subtitles = listOf(sup)), subtitleIndex = 3)
        assertEquals(PredictedDelivery.DIRECT, here.delivery)
        assertEquals("Shown as they are (picture subtitles)", here.subtitles)
        // DVD subtitles in their own file (.idx/.sub) have no way over: the server draws them in.
        val sub = MediaStream(3, StreamKind.SUBTITLE, codec = "dvdsub", isExternal = true)
        val p = ProfileCheck.predict(tv, PlaybackSettings(), film(subtitles = listOf(sub)), subtitleIndex = 3)
        assertEquals(PredictedDelivery.CONVERTED, p.delivery)
        assertEquals("Drawn into the picture by the server", p.subtitles)
    }

    @Test fun nightModeDecodesSurroundAndSaysSo() {
        val p = ProfileCheck.predict(tv, PlaybackSettings(nightMode = true), film())
        assertEquals(SoundRoute.DECODED, p.sound)
        assertTrue("Sound processing is on (night mode)" in p.soundDetail!!, p.soundDetail)
    }

    @Test fun aTitleThatFailedHereBeforeIsTriedAsItIs() {
        // Nothing is learned from failures any more: a failure converts that play only.
        val settings = PlaybackSettings(failedTitles = mapOf("film-a" to TitleFailure("hevc", "DECODING_FAILED", 0)))
        val p = ProfileCheck.predict(tv, settings, film(), itemId = "film-a")
        assertTrue(p.reasons.english().none { "failed to play here" in it })
    }

    @Test fun refreshRatePlans() {
        assertEquals("Switches to 23.976 Hz before it starts (a moment of black)", PlaybackPredictor.refreshPlan(23.976f, display, PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS)))
        assertEquals("Stays at 59.94 Hz: slight judder for 23.976 fps (refresh-rate matching is off)", PlaybackPredictor.refreshPlan(23.976f, display, PlaybackSettings(frameRateMatch = FrameRateMatch.OFF)))
        assertEquals("Stays at 59.94 Hz, which suits 29.97 fps", PlaybackPredictor.refreshPlan(29.97f, display, PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS)))
        val measured = RefreshCheck(59.94f, 23.976f, switched = true, blackMs = 2_300)
        assertEquals("Switches to 23.976 Hz before it starts (about 2.3 s of black on this TV)", PlaybackPredictor.refreshPlan(23.976f, display, PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS), measured))
    }

    @Test fun theDeviceCheckIsQuoted() {
        val check = DeviceCheck(0, "Test TV", clips = mapOf(
            "hevc_2160p_hdr10.mp4" to CheckedClip(Outcome.PASSED, "c2.vendor.hevc"),
            "eac3_51.mka" to CheckedClip(Outcome.PASSED, null, passthrough = true),
        ))
        val p = ProfileCheck.predict(tv, PlaybackSettings(deviceCheck = check), film())
        assertEquals(listOf("HEVC 4K HDR10: plays (c2.vendor.hevc)", "Dolby Digital Plus 5.1 went out untouched"), p.checked)
    }

    @Test fun theOverviewCountsAndReportsWhatIsConverted() {
        val items = listOf(
            dev.nitrate.core.model.MediaItem(id = "a", name = "Plays", kind = dev.nitrate.core.model.ItemKind.MOVIE, productionYear = 2020) to film(),
            dev.nitrate.core.model.MediaItem(id = "b", name = "Loud", kind = dev.nitrate.core.model.ItemKind.MOVIE) to
                film(audio = MediaStream(1, StreamKind.AUDIO, codec = "truehd", channels = 8)),
        )
        val entries = PlaybackOverview.build(items) { item, source -> ProfileCheck.predict(tv, PlaybackSettings(), source, itemId = item.id) }
        val o = PlaybackOverview(entries, "Nitrate", "Test TV", "today", PlaybackOverview.settingsSummary(PlaybackSettings()), "Films")
        assertEquals(1, o.count(OverviewFilter.DIRECT))
        assertEquals(1, o.count(OverviewFilter.SOUND))
        assertEquals("Plays (2020)", entries[0].name)
        val report = kotlinx.coroutines.runBlocking { o.report(say = { it.english() }) }
        assertTrue("== Audio converted (1) ==" in report, report)
        assertTrue("- Loud:" in report, report)
        assertTrue("converted to AAC converted" !in report, report)
        assertTrue("Bitrate limit: No limit" in report, report)
    }

    @Test fun anOldTenBitTestResultKeepsSoftwareTenBitAt1080p() {
        // The Fire TV case: 8-bit hardware H.264, 10-bit in Nitrate's FFmpeg, and an old "10-bit allowed by test".
        val h264 = video("h264", tenBit = false).copy(softwareTenBit = true)
        val limit = CapabilityRules.videoLimits(caps().copy(video = mapOf("h264" to h264)), PlaybackSettings(tenBitAllowed = setOf("h264"))).single()
        assertTrue(limit.tenBit)
        assertEquals(CapabilityRules.SOFTWARE_MAX_HEIGHT, limit.tenBitMaxHeight)
    }

    /** Rules only for conversions (the HLS container) don't count against a file played as it is. */
    @Test
    fun conversionRulesDontStopPlayingAFileAsItIs() {
        val h264 = video("h264", tenBit = false).copy(softwareTenBit = true)
        val source = MediaSource(
            id = "s", container = "mkv", bitrate = 8_000_000,
            streams = listOf(MediaStream(0, StreamKind.VIDEO, codec = "h264", profile = "High 10", width = 1920, height = 1080, bitDepth = 10), MediaStream(1, StreamKind.AUDIO, codec = "aac", channels = 2)),
        )
        val c = caps(video = listOf(h264))
        assertTrue(ProfileCheck.forContainer(null, listOf("mkv")) && ProfileCheck.forContainer("-ts", listOf("mkv")) && !ProfileCheck.forContainer("ts", listOf("mkv")))
        kotlin.test.assertEquals(PredictedDelivery.DIRECT, ProfileCheck.verdict(c, PlaybackSettings(), source).delivery)
    }
}
