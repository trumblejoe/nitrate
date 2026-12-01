package dev.nitrate.core.receiver

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReceiverSignalsTest {
    @Test
    fun formatsFromEachMakersWords() {
        // Denon/Marantz surround modes.
        assertEquals("dtshd", ReceiverSignals.formatOf("DTS HD MSTR"))
        assertEquals("dtsx", ReceiverSignals.formatOf("DTS:X MSTR"))
        assertEquals("dts", ReceiverSignals.formatOf("DTS SURROUND"))
        assertEquals("atmos", ReceiverSignals.formatOf("DOLBY ATMOS"))
        assertEquals("truehd", ReceiverSignals.formatOf("DOLBY HD"))
        assertEquals("eac3", ReceiverSignals.formatOf("DOLBY D+"))
        assertEquals("ac3", ReceiverSignals.formatOf("DOLBY DIGITAL"))
        assertEquals("pcm", ReceiverSignals.formatOf("MULTI CH IN 7.1"))
        // Yamaha and Onkyo words.
        assertEquals("dtshd", ReceiverSignals.formatOf("DTS-HD Master Audio"))
        assertEquals("truehd", ReceiverSignals.formatOf("Dolby TrueHD"))
        assertEquals("eac3", ReceiverSignals.formatOf("Dolby Digital Plus"))
        assertEquals("pcm", ReceiverSignals.formatOf("PCM"))
        // Listening modes name no format.
        assertNull(ReceiverSignals.formatOf("DTS NEURAL:X"))
        assertNull(ReceiverSignals.formatOf("DOLBY SURROUND"))
        assertNull(ReceiverSignals.formatOf("STEREO"))
        assertNull(ReceiverSignals.formatOf("DIRECT"))
    }

    @Test
    fun whetherTheReceiverShowsWhatAClipShould() {
        fun s(text: String) = ReceiverSignals.signal(text)!!
        assertEquals(true, ReceiverSignals.matches(s("DTS HD MSTR"), "dts"))
        assertEquals(false, ReceiverSignals.matches(s("MULTI CH IN"), "dts"))
        assertEquals(true, ReceiverSignals.matches(s("DOLBY ATMOS"), "truehd"))
        assertEquals(false, ReceiverSignals.matches(s("DOLBY D+"), "ac3"))
        assertNull(ReceiverSignals.matches(s("DIRECT"), "dts"))
    }

    @Test
    fun denonAnswerLines() {
        val signal = ReceiverSignals.denon(listOf("PWON", "MSDTS HD MSTR", ""))!!
        assertEquals("DTS HD MSTR", signal.raw)
        assertEquals("dtshd", signal.format)
        assertNull(ReceiverSignals.denon(listOf("PWON")))
    }

    @Test
    fun yamahaJson() {
        val signal = ReceiverSignals.yamaha("""{"response_code":0,"audio":{"error":0,"format":"Dolby TrueHD","fs":"48 kHz"}}""")!!
        assertEquals("truehd", signal.format)
        assertNull(ReceiverSignals.yamaha("""{"response_code":3}"""))
        assertNull(ReceiverSignals.yamaha("not json"))
    }

    @Test
    fun onkyoPacketsBothWays() {
        val ask = ReceiverSignals.eiscp("IFAQSTN")
        assertEquals("ISCP", ask.copyOfRange(0, 4).decodeToString())
        assertEquals("!1IFAQSTN\r", ask.copyOfRange(16, ask.size).decodeToString())
        // The answer comes back framed the same way.
        val answer = ReceiverSignals.eiscp("IFAHDMI 1,DTS-HD Master Audio,48 kHz,7.1 ch,DTS-HD Master Audio,7.1 ch,") + byteArrayOf(0x1a)
        val messages = ReceiverSignals.eiscpMessages(answer)
        val signal = ReceiverSignals.onkyo(messages)!!
        assertEquals("dtshd", signal.format)
        assertEquals(8, signal.channels)
        assertEquals("DTS-HD Master Audio · 7.1", signal.label)
    }

    @Test
    fun foundBySsdpAndTheirDescription() {
        val answer = "HTTP/1.1 200 OK\r\nCACHE-CONTROL: max-age=180\r\nLOCATION: http://192.168.1.40:60006/upnp/desc/aios_device/aios_device.xml\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n\r\n"
        val url = ReceiverSignals.ssdpLocation(answer)!!
        assertEquals("192.168.1.40", ReceiverSignals.hostOf(url))
        val link = ReceiverSignals.described("<root><device><manufacturer>Denon</manufacturer><friendlyName>Living Room</friendlyName><modelName>AVR-X3800H</modelName></device></root>", "192.168.1.40")!!
        assertEquals(ReceiverBrand.DENON, link.brand)
        assertEquals("Living Room (192.168.1.40)", link.label)
        // A TV or speaker that isn't a receiver Nitrate can ask isn't offered.
        assertNull(ReceiverSignals.described("<manufacturer>Samsung Electronics</manufacturer>", "192.168.1.41"))
        assertTrue(ReceiverSignals.brandOf("Pioneer Corporation") == ReceiverBrand.ONKYO)
    }

    @Test fun `firmware versions as each maker reports them`() {
        assertEquals("0013-7642-2030-0123", ReceiverSignals.denonFirmware(listOf("PWON", "SSINFFRM 0013-7642-2030-0123", "")))
        assertEquals(null, ReceiverSignals.denonFirmware(listOf("SSINFFRM ?")))
        assertEquals(null, ReceiverSignals.denonFirmware(listOf("MSDOLBY DIGITAL")))
        assertEquals("2.54", ReceiverSignals.yamahaFirmware("""{"response_code":0,"model_name":"RX-V6A","system_version":2.54,"api_version":2.11}"""))
        assertEquals(null, ReceiverSignals.yamahaFirmware("""{"response_code":3}"""))
        val onkyo = ReceiverSignals.eiscpMessages(ReceiverSignals.eiscp("FWV1234-5678-9012-1234"))
        assertEquals("1234-5678-9012-1234", ReceiverSignals.onkyoFirmware(onkyo))
        assertEquals(null, ReceiverSignals.onkyoFirmware(listOf("FWVN/A")))
    }
}
