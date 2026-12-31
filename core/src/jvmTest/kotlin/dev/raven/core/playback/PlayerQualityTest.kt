package dev.raven.core.playback

import dev.raven.core.downloads.DownloadQuality
import dev.raven.core.model.MediaSource
import dev.raven.core.model.MediaStream
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind
import dev.raven.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayerQualityTest {
    private fun plan(
        height: Int = 2160, bitrate: Int? = 60_000_000, method: PlayMethod = PlayMethod.DIRECT_PLAY, reasons: List<String> = emptyList(),
        url: String = "http://s/videos/1/stream", kind: StreamKind = StreamKind.VIDEO,
    ) = PlaybackPlan(
        itemId = "m1", url = url, method = method, playSessionId = "s",
        source = MediaSource("s1", "mkv", bitrate, listOf(MediaStream(0, kind, codec = "hevc", width = height * 16 / 9, height = height))),
        isHls = method == PlayMethod.TRANSCODE, audioIndex = null, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = reasons,
    )

    @Test fun theDownloadsSizesThatAreSmallerThanTheFile() {
        assertEquals(DownloadQuality.entries.toList(), PlayerQuality.offered(plan(), 7_200_000, null))
        // A 3 Mbps 1080p file: 1080p · 8 and 720p · 4 would make nothing smaller.
        val small = plan(height = 1080, bitrate = 3_000_000)
        assertEquals(listOf(DownloadQuality.ORIGINAL, DownloadQuality.LOW, DownloadQuality.DATA_SAVER), PlayerQuality.offered(small, 7_200_000, null))
        // What was chosen for the episode before stays there to see and change.
        assertEquals(true, DownloadQuality.HIGH in PlayerQuality.offered(small, 7_200_000, DownloadQuality.HIGH))
    }

    @Test fun nothingToChooseForMusicOrADownload() {
        assertEquals(emptyList(), PlayerQuality.offered(plan(kind = StreamKind.AUDIO), null, null))
        assertEquals(emptyList(), PlayerQuality.offered(plan(url = "/data/downloads/m1.mkv"), 7_200_000, null))
    }

    @Test fun theChoiceIsTheLimitWhereverTheDeviceIs() {
        val hd = TravelQuality.chosen(DownloadQuality.MEDIUM, NetworkPlace.HOME)
        assertEquals(4_160_000, hd.askBps)
        assertEquals(720, hd.askHeight)
        // Original away from home: the file as it is, whatever the limit there.
        val original = TravelQuality.chosen(DownloadQuality.ORIGINAL, NetworkPlace.AWAY)
        assertEquals(PlaybackSettings.NO_LIMIT, original.askBps)
        assertNull(original.askHeight)
        // Lowered after it kept buffering: that title's limit, still no taller than chosen.
        val lowered = hd.copy(limitBps = 2_000_000, lowered = true)
        assertEquals(2_000_000, lowered.askBps)
        assertEquals(720, lowered.askHeight)
    }

    @Test fun whatPlaysNow() {
        assertEquals("Original", PlayerQuality.now(plan()).english())
        // Only the sound is converted: the picture is still the file's own.
        assertEquals("Original", PlayerQuality.now(plan(method = PlayMethod.TRANSCODE, reasons = listOf("AudioCodecNotSupported"))).english())
        val hls = "http://s/videos/1/master.m3u8?VideoBitrate="
        assertEquals("4 Mbps", PlayerQuality.now(plan(method = PlayMethod.TRANSCODE, reasons = listOf("ContainerBitrateExceedsLimit"), url = hls + "4000000")).english())
        assertEquals("Converted", PlayerQuality.now(plan(method = PlayMethod.TRANSCODE, reasons = listOf("VideoCodecNotSupported"), url = hls + "900000000")).english())
    }
}
