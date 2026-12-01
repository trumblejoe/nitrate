package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ServerConversionPartsTest {
    private val converting = ServerConversion(videoDirect = false, audioDirect = false, videoCodec = "h264", audioCodec = "ac3", audioChannels = 6, hardware = "qsv", fps = 96f)

    @Test
    fun withoutTheCompanionTheHardwareIsTheServersSetting() {
        assertEquals(
            "Picture converted to H.264 on Intel Quick Sync (the server's setting) at 96 fps (the film is 23.976 fps: keeps up); sound converted to Dolby Digital 5.1",
            converting.describe(23.976f),
        )
        assertEquals("Picture converted to H.264 on the processor; sound converted to Dolby Digital 5.1", converting.copy(hardware = "none", fps = null).describe(null))
    }

    @Test
    fun eachPartAsTheCompanionReadIt() {
        val allOnIntel = converting.copy(parts = ConversionParts(decode = "hardware", decodeWith = "vaapi", encode = "hardware", encoder = "h264_qsv", toneMap = "hardware", toneMapWith = "vpp_qsv"))
        assertEquals(
            "Picture converted to H.264, decoded and encoded on Intel Quick Sync, HDR turned into SDR on Intel Quick Sync, running at 96 fps; sound converted to Dolby Digital 5.1",
            allOnIntel.describe(null),
        )
        // An AV1 file the graphics card can't decode, with subtitles drawn in.
        val split = converting.copy(fps = 18f, parts = ConversionParts(decode = "software", encode = "hardware", encoder = "h264_qsv", subtitlesBurnedIn = true))
        assertEquals(
            "Picture converted to H.264, decoded on the processor, encoded on Intel Quick Sync, subtitles burned in, running at 18 fps (the film is 23.976 fps: can't keep up, expect pauses); sound converted to Dolby Digital 5.1",
            split.describe(23.976f),
        )
    }

    @Test
    fun infoShowsWhatTheServerIsDoing() {
        val rows = VideoPath(inFps = 23.976f, serverReport = converting.copy(parts = ConversionParts(decode = "software", encode = "software", encoder = "libx264"))).rows().toMap()
        assertTrue(rows.getValue("Server doing").startsWith("Picture converted to H.264, decoded and encoded on the processor, running at 96 fps"), rows.toString())
        // Who decodes on the device is the Picture decoder row; Decoding says only tunneled.
        assertEquals(null, VideoPath(software = true).rows().toMap()["Decoding"])
        assertEquals("tunneled", VideoPath(tunneled = true).rows().toMap()["Decoding"])
    }
}
