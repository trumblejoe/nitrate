package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerConversionPartsTest {
    private val converting = ServerConversion(videoDirect = false, audioDirect = false, videoCodec = "h264", audioCodec = "ac3", audioChannels = 6, hardware = "qsv", fps = 96f)

    @Test
    fun withoutTheCompanionTheHardwareIsTheServersSetting() {
        assertEquals(
            "Picture converted to H.264 on Intel Quick Sync (the server's setting) at 96 fps (the film is 23.976 fps: keeps up); audio converted to Dolby Digital 5.1",
            converting.describe(23.976f).english(),
        )
        assertEquals("Picture converted to H.264 on the processor; audio converted to Dolby Digital 5.1", converting.copy(hardware = "none", fps = null).describe(null).english())
    }

    @Test
    fun eachPartAsTheCompanionReadIt() {
        val allOnIntel = converting.copy(parts = ConversionParts(decode = "hardware", decodeWith = "vaapi", encode = "hardware", encoder = "h264_qsv", toneMap = "hardware", toneMapWith = "vpp_qsv"))
        assertEquals(
            "Picture converted to H.264, decoded and encoded on Intel Quick Sync, HDR turned into SDR on Intel Quick Sync, running at 96 fps; audio converted to Dolby Digital 5.1",
            allOnIntel.describe(null).english(),
        )
        // An AV1 file the graphics card can't decode, with subtitles drawn in.
        val split = converting.copy(fps = 18f, parts = ConversionParts(decode = "software", encode = "hardware", encoder = "h264_qsv", subtitlesBurnedIn = true))
        assertEquals(
            "Picture converted to H.264, decoded on the processor, encoded on Intel Quick Sync, subtitles burned in, running at 18 fps (the film is 23.976 fps: cannot keep up; expect pauses); audio converted to Dolby Digital 5.1",
            split.describe(23.976f).english(),
        )
    }

    @Test
    fun infoShowsWhatTheServerIsDoing() {
        val rows = VideoPath(inFps = 23.976f, serverReport = converting.copy(parts = ConversionParts(decode = "software", encode = "software", encoder = "libx264"))).rows().english().toMap()
        assertTrue(rows.getValue("Working").startsWith("Picture converted to H.264, decoded and encoded on the processor, running at 96 fps"), rows.toString())
        // Who decodes on the device is the Picture decoder row; Decoding says only tunneled.
        assertEquals(null, VideoPath(software = true).rows().english().toMap()["Decoding"])
        assertEquals("tunnelled", VideoPath(tunneled = true).rows().english().toMap()["Decoding"])
    }

    @Test
    fun infoReadsInTheOrderThePictureTravels() {
        // An HEVC file the server converts to H.264, which this device then decodes: two decoders, each in its place.
        val plan = dev.nitrate.core.model.PlaybackPlan(
            itemId = "m1", url = "", method = dev.nitrate.core.model.PlayMethod.TRANSCODE, playSessionId = null,
            source = dev.nitrate.core.model.MediaSource("s1", "mkv", null, listOf(dev.nitrate.core.model.MediaStream(0, dev.nitrate.core.model.StreamKind.VIDEO, codec = "hevc", width = 1920, height = 1080, bitDepth = 10))),
            isHls = true, audioIndex = 1, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = listOf("VideoCodecNotSupported"),
        )
        val video = VideoPath(
            inCodec = "h264", inWidth = 1920, inHeight = 1080, inFps = 23.976f, inRange = "SDR", convertingTo = Words.plain("H.264 · up to 1080p"),
            serverReport = converting.copy(parts = ConversionParts(decode = "hardware", encode = "hardware")),
        )
        val sections = plan.infoSections("c2.android.avc.decoder", null, video = video)
        assertEquals(listOf("File", "Server", "This device", "Screen"), sections.map { it.title })
        val server = sections[1].rows.english().toMap()
        assertEquals("Picture and audio converted", server["Sends"])
        // The server's own report says which parts; before it's in, the reasons say only "converted".
        assertEquals("The picture converted, the audio as it is", plan.infoSections(null, null, video = video.copy(serverReport = converting.copy(audioDirect = true)))[1].rows.english().toMap()["Sends"])
        assertEquals("Converted", plan.infoSections(null, null, video = video.copy(serverReport = null))[1].rows.english().toMap()["Sends"])
        assertEquals("H.264 · up to 1080p", server["Converts to"])
        assertTrue(server.getValue("Working").contains("decoded and encoded on Intel Quick Sync"))
        val device = sections[2].rows
        assertEquals("Receives" to "H.264 · 1920×1080 · 23.976 fps · SDR", device[0]?.english())
        assertEquals("Picture decoder" to "Android's software decoder (c2.android.avc.decoder)", device[1]?.english())
        assertEquals("HEVC · 1920×1080 · 10-bit", sections[0].rows.english().toMap()["Video"])
    }
}
