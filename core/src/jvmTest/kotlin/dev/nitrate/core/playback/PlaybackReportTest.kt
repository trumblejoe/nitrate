package dev.nitrate.core.playback

import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.words.english
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReportTest {
    private val plan = PlaybackPlan(
        itemId = "m1",
        url = "http://jf:8096/videos/m1/master.m3u8?MediaSourceId=s1&api_key=SECRET123&VideoCodec=h264",
        method = PlayMethod.TRANSCODE,
        playSessionId = "ps",
        source = MediaSource(
            id = "s1", container = "mkv", bitrate = 1_500_000,
            streams = listOf(
                MediaStream(0, StreamKind.VIDEO, codec = "hevc", profile = "Main 10", width = 720, height = 480, bitDepth = 10, rangeType = "SDR"),
                MediaStream(1, StreamKind.AUDIO, codec = "aac", channels = 2, language = "eng", isDefault = true),
            ),
        ),
        isHls = true,
        audioIndex = 1,
        subtitleIndex = -1,
        externalSubtitles = emptyList(),
        transcodeReasons = listOf("VideoBitDepthNotSupported"),
    )

    @Test fun reportsTheDecisionAndHidesTokens() = runBlocking {
        val eightBitHevc = caps(video = listOf(video("h264"), video("hevc", tenBit = false)))
        val text = PlaybackReport(
            app = "Nitrate", version = "dev.20", createdAt = "2026-11-12 10:00", caps = eightBitHevc, settings = PlaybackSettings(),
            plan = plan, videoDecoder = "OMX.MTK.VIDEO.DECODER.AVC", audioDecoder = "c2.android.aac.decoder",
            events = listOf("10:00:00.000  Server: TRANSCODE because VideoBitDepthNotSupported"),
        ).render { it.english() }
        assertTrue(text, "Method: TRANSCODE" in text)
        assertTrue("Reasons: VideoBitDepthNotSupported" in text)
        assertTrue("#0 VIDEO: hevc, Main 10, 720x480, 10-bit, SDR" in text)
        assertTrue("Video hevc: up to" in text && "8-bit" in text)
        // Who decodes, in plain words with the decoder's own name in brackets.
        assertTrue(text, "Video: hardware (OMX.MTK.VIDEO.DECODER.AVC)" in text)
        assertTrue(text, "Audio: device_software (c2.android.aac.decoder)" in text)
        assertTrue("Player events" in text)
        assertFalse("The access token never leaves in a report", "SECRET123" in text)
        assertTrue("api_key=<removed>" in text)
    }

    /** The report says the display's rate and that Nitrate is keeping a film's rate, so 24 Hz menus read as the choice they are. */
    @Test fun saysTheDisplayRateAndTheHold() = runBlocking {
        val settings = PlaybackSettings(frameRateMatch = FrameRateMatch.ALWAYS, refreshHold = RefreshHold.ALWAYS)
        val text = PlaybackReport("Nitrate", "dev", "now", caps(), settings, display = DisplayNow(23.976f, keptForFilm = true)).render { it.english() }
        assertTrue(text, "Match frame rate: ALWAYS, stay at film's rate ALWAYS." in text)
        assertTrue(text, "Display now: 23.976 Hz, kept at a film's rate by Nitrate" in text)
        assertTrue(DisplayNow(60f, keptForFilm = false).describe() == "60 Hz, the TV's own rate")
    }

    /** The report says what size pages are drawn at, and whether the device scales them up to the display's mode. */
    @Test fun saysWhatSizePagesAreDrawnAt() = runBlocking {
        val scaled = DisplayNow(60f, keptForFilm = false, drawnWidth = 1920, drawnHeight = 1080, modeWidth = 3840, modeHeight = 2160)
        val text = PlaybackReport("Nitrate", "dev", "now", caps(), PlaybackSettings(), display = scaled).render { it.english() }
        assertTrue(text, "Pages drawn at: 1920x1080, scaled up by the device to the display's 3840x2160" in text)
        assertTrue(DisplayNow(60f, false, 3840, 2160, 3840, 2160).pages() == "3840x2160, the display's own size")
        assertTrue(DisplayNow(60f, false).pages() == null)
    }

    /** Shared text (a stream's level, who decodes the sound, how it's wired) is read in English, never printed as code. */
    @Test fun sharedTextIsReadInEnglish() = runBlocking {
        val h264 = MediaStream(0, StreamKind.VIDEO, codec = "h264", profile = "High 4:2:2", width = 1440, height = 1080, bitDepth = 10, level = 50, refFrames = 1)
        val p = plan.copy(source = plan.source.copy(streams = listOf(h264, plan.source.streams[1])))
        val settings = PlaybackSettings(wiringFound = WiringFound(Wiring.TV_THEN_RECEIVER, WiringSource.HDMI, why = dev.nitrate.core.words.words("wiring_why_in_front", "AFTKRT")))
        val text = PlaybackReport("Nitrate", "dev", "now", caps(), settings, plan = p).render { it.english() }
        assertFalse(text, "Words(" in text)
        assertFalse(text, "lvl_" in text || "decoders_" in text || "wiring_why" in text)
        assertTrue(text, "Audio aac: decoded by " in text)
        assertTrue(PlaybackReport.streamSummary(p) { it.english() }.let { "Words(" !in it && "video h264 10-bit" in it })
    }

    @Test fun redactsOtherTokenNames() {
        val url = PlaybackReport.redact("http://x/a?ApiKey=one&b=2&X-Emby-Token=two")
        assertFalse("one" in url.substringAfter("?").split("&").map { it.substringAfter("=") })
        assertFalse("two" in url)
        assertTrue("b=2" in url)
    }
}
