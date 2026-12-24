package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.words.english
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlaybackSummaryTest {
    private val hevc = "OMX.MTK.VIDEO.DECODER.HEVC"
    private val hdr10 = MediaStream(0, StreamKind.VIDEO, codec = "hevc", profile = "Main 10", width = 3840, height = 2160, bitDepth = 10, rangeType = "HDR10", frameRate = 23.976f)
    private val noHdr = caps(hdr = emptySet())
    private val h264 = VideoPath(inCodec = "h264", inWidth = 1920, inHeight = 1080, inRange = "SDR", inBits = 8, displayHdr = emptySet())
    private val arrivedHdr = VideoPath(inCodec = "hevc", inWidth = 3840, inHeight = 2160, inRange = "HDR10", displayHdr = emptySet())

    private fun plan(v: MediaStream, method: PlayMethod = PlayMethod.DIRECT_PLAY, vararg reasons: String) =
        PlaybackPlan("a", "/Videos/a/stream", method, "p", MediaSource("s", "mkv", 60_000_000, listOf(v)), isHls = false, audioIndex = null, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = reasons.toList())

    private fun lines(
        plan: PlaybackPlan, caps: DeviceCapabilities, video: VideoPath?, decoder: String? = hevc, settings: PlaybackSettings = PlaybackSettings(), forced: Boolean = false,
    ): Map<String, String> = runBlocking {
        PlaybackSummary(plan, caps, settings, video, decoder, forced) { it.english() }.lines().associate { it.substringBefore(": ") to it.substringAfter(": ") }
    }

    private fun has(text: String?, vararg parts: String) = parts.forEach { assertTrue(text != null && it in text, "\"$it\" in: $text") }

    @Test fun anSdrFileInNitratesDecoder() {
        val v = MediaStream(0, StreamKind.VIDEO, codec = "h264", profile = "High 10", width = 1920, height = 1080, bitDepth = 10, rangeType = "SDR", frameRate = 23.976f)
        val s = lines(plan(v), caps(), VideoPath(inCodec = "h264", inWidth = 1920, inHeight = 1080, inRange = "SDR", droppedFrames = 14, playedMs = 360_000), "FFmpeg (software) h264")
        assertEquals("H.264, High 10, 10-bit, 1920x1080, 23.976 fps, SDR", s["File"])
        assertEquals("sends the file as it is", s["Server"])
        assertEquals("H.264, 10-bit, 1920x1080, SDR", s["Received"])
        has(s["Decoded by"], "Nitrate's decoder")
        assertEquals("file SDR -> received SDR -> sent on as SDR", s["Range"])
        assertEquals("none: the file is SDR", s["HDR"])
        assertEquals("14 in 6 min 0 s of playing", s["Dropped pictures"])
    }

    @Test fun theServerToneMapsWhatTheDisplayDoesNotReport() {
        val report = ServerConversion(videoDirect = false, videoCodec = "h264", hardware = "qsv", parts = ConversionParts(toneMap = "hardware"))
        val s = lines(plan(hdr10, PlayMethod.TRANSCODE, "VideoRangeTypeNotSupported"), noHdr, h264.copy(serverReport = report))
        assertEquals("file HDR10 -> received SDR -> sent on as SDR", s["Range"])
        assertEquals("became SDR on the server, tone-mapped on Intel Quick Sync, because the display does not report HDR10 (Android says it shows no HDR)", s["HDR"])
        assertEquals("H.264, 8-bit, 1920x1080, SDR", s["Received"])
        // The Companion sees no tone mapping: said, as the colours come out wrong.
        has(lines(plan(hdr10, PlayMethod.TRANSCODE, "VideoRangeTypeNotSupported"), noHdr, h264.copy(serverReport = report.copy(parts = ConversionParts())))["HDR"], "without tone mapping")
    }

    @Test fun aConversionForAnotherReasonLosesTheHdr() {
        val s = lines(plan(hdr10, PlayMethod.TRANSCODE, "ContainerBitrateExceedsLimit"), caps(), h264)
        assertEquals("became SDR on the server, because the picture was converted for another reason (the bitrate is above the limit) and its H.264 carries no HDR", s["HDR"])
        has(lines(plan(hdr10, PlayMethod.TRANSCODE), caps(), h264, forced = true)["HDR"], "Nitrate asked for a conversion")
    }

    @Test fun thisDeviceTurnsItIntoSdr() {
        has(lines(plan(hdr10), noHdr, arrivedHdr.copy(toneMapped = true))["HDR"], "became SDR in this device's decoder", "the display does not report HDR10")
        val nitrate = lines(plan(hdr10.copy(codec = "vp9")), caps(), arrivedHdr.copy(software = true, displayHdr = setOf("HDR10")), "FFmpeg (software) vp9")
        has(nitrate["HDR"], "became SDR in Nitrate's decoder", "does not tone-map")
        has(nitrate["Range"], "received HDR10 -> sent on as SDR")
    }

    /** HDR only Nitrate's decoder could take goes to the server, which tone-maps it; the same file in SDR still plays here. */
    @Test fun hdrForNitratesDecoderGoesToTheServer() {
        val eightBit = video("h264", tenBit = false).copy(softwareTenBit = true)
        val onlyNitrate = VideoCodecCaps("vp9", "video/x", DeviceCapabilities.SOFTWARE_VIDEO_DECODER, hardware = false, maxWidth = 1920, maxHeight = 1080, tenBit = true)
        val leveled = video("av1").copy(maxLevel = 12, softwareFallback = true)
        val device = caps(video = listOf(eightBit, video("hevc"), onlyNitrate, leveled))
        fun verdict(v: MediaStream, s: PlaybackSettings = PlaybackSettings()) =
            dev.nitrate.core.jellyfin.ProfileCheck.predict(device, s, MediaSource("s", "mkv", 10_000_000, listOf(v)))
        val hd = hdr10.copy(width = 1920, height = 1080, level = 13)
        for (codec in listOf("h264", "vp9", "av1")) {
            val hdr = verdict(hd.copy(codec = codec, profile = null))
            assertEquals(PredictedDelivery.CONVERTED, hdr.delivery, codec)
            has(hdr.reasons.english().joinToString(), "only Nitrate's decoder takes this file here")
            assertEquals(PredictedDelivery.DIRECT, verdict(hd.copy(codec = codec, profile = null, rangeType = "SDR")).delivery, codec)
        }
        // The hardware's own HDR is untouched by it: HEVC, and AV1 within the hardware's level.
        assertEquals(PredictedDelivery.DIRECT, verdict(hd.copy(profile = null)).delivery)
        assertEquals(PredictedDelivery.DIRECT, verdict(hd.copy(codec = "av1", profile = null, level = 12)).delivery)
        val s = lines(plan(hd.copy(codec = "h264"), PlayMethod.TRANSCODE, "VideoRangeTypeNotSupported"), device, h264)
        has(s["HDR"], "became SDR on the server", "only Nitrate's decoder takes this file here")
    }

    @Test fun hdrKeptAndDolbyVisionSentAsHdr10() {
        val shown = lines(plan(hdr10), caps(), arrivedHdr.copy(displayHdr = setOf("HDR10")))
        assertEquals("stayed HDR as far as this device: shown as HDR10", shown["HDR"])
        has(lines(plan(hdr10), noHdr, arrivedHdr.copy(toneMapped = false))["HDR"], "stayed HDR", "does not tone-map")
        val dv = lines(plan(hdr10.copy(rangeType = "DOVIWithHDR10", dvProfile = 8)), caps(), arrivedHdr.copy(displayHdr = setOf("HDR10")))
        has(dv["File"], "Dolby Vision (profile 8) with HDR10")
        has(dv["HDR"], "stayed HDR", "Dolby Vision went on as HDR10, because the display does not report Dolby Vision")
    }

    @Test fun otherPlayersSayWhatTheyKnow() {
        val pc = DesktopPlayback.capabilities("PC", 3840, 2160)
        val mpv = MpvDecoding(hwdec = "d3d11va", videoCodec = "hevc", gamma = "pq", outGamma = "bt.1886", droppedFrames = 2)
        val s = lines(plan(hdr10), pc, mpv.videoPath(), "This computer's graphics card (d3d11va, hevc)")
        assertEquals("This computer's graphics card (d3d11va, hevc)", s["Decoded by"])
        has(s["HDR"], "became SDR in the player")
        has(lines(plan(hdr10), pc, mpv.copy(outGamma = null).videoPath())["HDR"], "does not say which")
        assertEquals("the file is HDR; not known what became of it", lines(plan(hdr10), pc, null)["HDR"])
    }

    @Test fun nothingIsClaimedThatIsNotKnown() {
        has(lines(plan(hdr10.copy(rangeType = null)), caps(), null)["File"], "HDR or SDR not known")
        has(lines(plan(hdr10), caps(), VideoPath(), null)["HDR"], "not known what became of it")
        assertEquals(listOf(10, 8, 8, 10, 10, null, null), listOf("avc1.6E0028", "avc1.640028", "hvc1.1.6.L120.90", "hvc1.2.4.L153.B0", "av01.0.08M.10", "avc1.7A0032", null).map { PlaybackSummary.bitsOf(it) })
    }
}
