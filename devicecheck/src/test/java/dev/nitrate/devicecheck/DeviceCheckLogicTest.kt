package dev.nitrate.devicecheck

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class DeviceCheckLogicTest {
    /** The words looked for on screen are the ones the TV app shows. */
    @Test fun screenWordsAreTheAppsOwn() {
        val shown = File("../tv/src/main/res/values").listFiles { f -> f.name.startsWith("strings") }!!.flatMap { file ->
            val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            (0 until nodes.length).map { nodes.item(it) }.map { it.attributes.getNamedItem("name").nodeValue to it.textContent.replace("\\'", "'") }
        }.toMap()
        ScreenWords.entries.forEach { (name, words) -> assertEquals(name, words, shown[name]) }
    }

    private fun item(id: String, video: String, audio: String = """{"Type":"Audio","Codec":"aac","Channels":2}""", minutes: Long = 90) =
        """{"Id":"$id","Name":"Film $id","RunTimeTicks":${minutes * 600_000_000},"MediaStreams":[$video,$audio]}"""

    @Test fun oneTitlePerFormatAndNoneTwice() {
        val h264 = """{"Type":"Video","Codec":"h264","BitDepth":8,"Profile":"High","PixelFormat":"yuv420p"}"""
        val chosen = mutableMapOf<String, Pick>()
        Titles.choose(JSONArray("[" + listOf(
            item("short", h264, minutes = 0),
            item("422", """{"Type":"Video","Codec":"h264","BitDepth":10,"Profile":"High 4:2:2","PixelFormat":"yuv422p10le"}"""),
            item("hi10", """{"Type":"Video","Codec":"h264","BitDepth":10,"Profile":"High 10","PixelFormat":"yuv420p10le"}"""),
            item("dts", h264, """{"Type":"Audio","Codec":"dts","Channels":6,"IsDefault":true}"""),
            item("dts2", h264, """{"Type":"Audio","Codec":"dts","Channels":6}"""),
            item("dv", """{"Type":"Video","Codec":"hevc","BitDepth":10,"VideoRangeType":"DOVIWithHDR10"}"""),
            item("hdr", """{"Type":"Video","Codec":"hevc","BitDepth":10,"VideoRangeType":"HDR10"}"""),
        ).joinToString(",") + "]"), chosen)
        assertEquals("422", chosen["H.264 4:2:2 or 4:4:4"]?.id)
        assertEquals("hi10", chosen["H.264 10-bit"]?.id)
        assertEquals("dts", chosen["DTS sound"]?.id)
        assertEquals("dts2", chosen["H.264"]?.id)
        assertEquals("dv", chosen["Dolby Vision"]?.id)
        assertEquals("hdr", chosen["HDR10"]?.id)
        assertNull(chosen["VC-1"])
        assertFalse(Titles.complete(chosen))
    }

    @Test fun readsTheLastPlayFromTheLog() {
        val log = PlayerLog.of("""
            Load a1 (fromStart=false, startMs=null)
            Dropped 90 video frames in 200ms
            Load a1 (fromStart=false, startMs=null)
            Video decoder: hardware (OMX.MTK.VIDEO.DECODER.HEVC, 40ms to start)
            State ready at 1200ms
            Dropped 3 video frames in 700ms
            Dropped 4 video frames in 900ms
            Error ERROR_CODE_IO: http://tv/Videos/1?ApiKey=secret123&x=1
            Direct direct play failed at 20ms: retrying as a transcode
        """.trimIndent(), "a1")!!
        assertEquals(7, log.dropped)
        assertTrue(log.ready)
        assertEquals("hardware (OMX.MTK.VIDEO.DECODER.HEVC, 40ms to start)", log.videoDecoder)
        assertEquals(1, log.errors.size)
        assertFalse("secret123" in log.errors.single())
        assertTrue(log.convertedAfterFailure)
        assertNull(PlayerLog.of("Load b2 (x)", "a1"))
    }

    @Test fun idsAsNitrateHasThem() =
        assertEquals("01234567-89ab-cdef-0123-456789abcdef", Jellyfin.dashed("0123456789abcdef0123456789abcdef"))
}
