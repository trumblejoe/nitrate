package dev.nitrate.core.receiver

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NetworkDevicesTest {
    private fun xml(maker: String, modelName: String, modelNumber: String = "", friendly: String = "") =
        "<root><device><deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType><friendlyName>$friendly</friendlyName>" +
            "<manufacturer>$maker</manufacturer><modelName>$modelName</modelName><modelNumber>$modelNumber</modelNumber></device></root>"

    @Test fun tvsReceiversAndSoundbarsAreToldApart() {
        val lg = NetworkDevices.described(xml("LG Electronics", "LG TV", "OLED65C3PUA", "[LG] webOS TV OLED65C3PUA"), "192.168.1.20")!!
        assertEquals(DeviceKind.TV, lg.kind)
        assertEquals("LG OLED65C3PUA", lg.label)
        val denon = NetworkDevices.described(xml("Denon", "Denon AVR-X3800H", friendly = "Living Room"), "192.168.1.40")!!
        assertEquals(DeviceKind.RECEIVER, denon.kind)
        assertEquals("AVR-X3800H", denon.model)
        assertEquals("Marantz", NetworkDevices.described(xml("D&M Holdings Inc.", "Marantz SR6015"), "h")!!.brand)
        assertEquals(DeviceKind.TV, NetworkDevices.described(xml("Samsung Electronics", "QN65Q80BAFXZA", friendly = "[TV] Samsung Q80 Series (65)"), "h")!!.kind)
        assertEquals(DeviceKind.SOUNDBAR, NetworkDevices.described(xml("Samsung Electronics", "HW-Q990C"), "h")!!.kind)
        assertEquals(DeviceKind.RECEIVER, NetworkDevices.described(xml("Sony Corporation", "STR-DN1080"), "h")!!.kind)
        assertEquals(DeviceKind.TV, NetworkDevices.described(xml("Sony Corporation", "XR-65A80J"), "h")!!.kind)
        assertEquals(DeviceKind.SOUNDBAR, NetworkDevices.described(xml("Sonos, Inc.", "Sonos Arc", "S19"), "h")!!.kind)
        // Speakers, sticks and routers aren't offered.
        assertNull(NetworkDevices.described(xml("Sonos, Inc.", "Sonos One", "S18"), "h"))
        assertNull(NetworkDevices.described(xml("Google Inc.", "Chromecast"), "h"))
        assertNull(NetworkDevices.described(xml("NETGEAR", "R7000"), "h"))
    }

    @Test fun receiversSayWhichInputPlays() {
        assertEquals(true, ReceiverSignals.denonInput(listOf("SITV", "SVOFF"))?.tv)
        assertEquals("MPLAY", ReceiverSignals.denonInput(listOf("SIMPLAY"))?.raw)
        assertEquals(true, ReceiverSignals.yamahaInput("""{"response_code":0,"power":"on","input":"tv"}""")?.tv)
        assertEquals(false, ReceiverSignals.yamahaInput("""{"input":"hdmi2"}""")?.tv)
        assertEquals("TV", ReceiverSignals.onkyoInput(listOf("SLI12"))?.raw)
        assertEquals(false, ReceiverSignals.onkyoInput(listOf("SLI10"))?.tv)
        assertNull(ReceiverSignals.onkyoInput(listOf("SLIN/A")))
    }
}
