package dev.nitrate.desktop

import dev.nitrate.core.playback.Edid
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DisplayEdidTest {
    /** A real receiver's EDID (core's test files: linuxhw/EDID, CC BY 4.0). */
    private val avrHex = File("../core/src/jvmTest/resources/edid/denon-avr.hex").readText().filter { !it.isWhitespace() }.uppercase()
    private val monitorHex = File("../core/src/jvmTest/resources/edid/lg-tv-2024.hex").readText().filter { !it.isWhitespace() }.uppercase()

    @Test
    fun windowsRegistryOnlyConnectedDisplays() {
        val root = "HKEY_LOCAL_MACHINE\\SYSTEM\\CurrentControlSet\\Enum\\DISPLAY"
        val reg = """
            $root\DON004C\5&1a2b&0&UID4352
                DeviceDesc    REG_SZ    @monitor.inf
            $root\DON004C\5&1a2b&0&UID4352\Control
            $root\DON004C\5&1a2b&0&UID4352\Device Parameters
                EDID    REG_BINARY    $avrHex

            $root\GSM0001\4&99&0&UID1
            $root\GSM0001\4&99&0&UID1\Device Parameters
                EDID    REG_BINARY    $monitorHex
        """.trimIndent()
        // The LG was connected once but isn't now (no Control key): only the receiver counts.
        val found = DisplayEdid.fromRegistry(reg).mapNotNull(Edid::parse)
        assertEquals(listOf("DENON-AVR"), found.map { it.name })
    }

    @Test
    fun macIoregAndTheDisplayThatSaysMostAboutHdmi() {
        val ioreg = """
            | |   "IODisplayEDID" = <${monitorHex.lowercase()}>
            | |   "EDID" = <${avrHex.lowercase()}>
        """.trimIndent()
        val found = DisplayEdid.fromIoreg(ioreg).mapNotNull(Edid::parse)
        assertEquals(2, found.size)
        // The receiver lists surround formats; the TV here only stereo PCM.
        assertEquals("DENON-AVR", DisplayEdid.best(found)!!.name)
        assertNull(DisplayEdid.best(emptyList()))
    }

    @Test
    fun linuxDrmConnectedConnectors() {
        val drm = kotlin.io.path.createTempDirectory("drm").toFile()
        try {
            File(drm, "card0-HDMI-A-1").apply { mkdirs(); File(this, "status").writeText("connected\n"); File(this, "edid").writeBytes(Edid.fromHex(avrHex)!!) }
            File(drm, "card0-DP-1").apply { mkdirs(); File(this, "status").writeText("disconnected\n"); File(this, "edid").writeBytes(Edid.fromHex(monitorHex)!!) }
            assertEquals(listOf("DENON-AVR"), DisplayEdid.fromDrm(drm).mapNotNull(Edid::parse).map { it.name })
        } finally {
            drm.deleteRecursively()
        }
    }
}
