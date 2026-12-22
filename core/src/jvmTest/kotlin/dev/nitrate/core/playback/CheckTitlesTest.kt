package dev.nitrate.core.playback

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CheckTitlesTest {
    private fun title(id: String, codec: String, profile: String? = null, bits: Int = 8, range: String = "SDR", audio: String = "aac", minutes: Long = 90) =
        MediaItem(id = id, name = id, kind = ItemKind.MOVIE, runtimeMs = minutes * 60_000) to MediaSource(
            id, "mkv", null,
            listOf(
                MediaStream(0, StreamKind.VIDEO, codec, profile = profile, bitDepth = bits, rangeType = range),
                MediaStream(1, StreamKind.AUDIO, audio, isDefault = true),
            ),
        )

    @Test fun oneTitlePerKindAndNoneTwice() {
        val chosen = mutableMapOf<String, Pair<MediaItem, MediaSource>>()
        CheckTitles.choose(
            listOf(
                title("short", "h264", minutes = 0),
                title("422", "h264", "High 4:2:2", 10), title("hi10", "h264", "High 10", 10),
                title("dts", "h264", "High", audio = "dts"), title("dts2", "h264", "High", audio = "dts"),
                title("dv", "hevc", "Main 10", 10, "DOVIWithHDR10"), title("hdr", "hevc", "Main 10", 10, "HDR10"),
            ),
            chosen,
        )
        assertEquals(
            mapOf("H.264 4:2:2 or 4:4:4" to "422", "H.264 10-bit" to "hi10", "DTS audio" to "dts", "H.264" to "dts2", "Dolby Vision" to "dv", "HDR10" to "hdr"),
            chosen.mapValues { it.value.first.id },
        )
        assertNull(chosen["VC-1"])
    }
}
