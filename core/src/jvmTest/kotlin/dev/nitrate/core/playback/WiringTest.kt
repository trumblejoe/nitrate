package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import dev.nitrate.core.words.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WiringTest {
    private fun hdmi(name: String, claims: List<String> = emptyList()) = SoundOutput(OutputKind.HDMI, name, 8, claims)

    @Test fun theReceiverSaysWhichInputItPlays() {
        val tv = WiringDetect.detect(null, hdmi("LG TV"), ReceiverInput("TV", tv = true))!!
        assertEquals(Wiring.TV_THEN_RECEIVER, tv.wiring)
        assertEquals(WiringSource.RECEIVER, tv.source)
        val through = WiringDetect.detect(null, hdmi("DENON-AVR"), ReceiverInput("MPLAY", tv = false))!!
        assertEquals(Wiring.RECEIVER_THEN_TV, through.wiring)
        assertEquals("receiver on MPLAY", through.why.english())
    }

    @Test fun theHdmiReportsChainAddressAndName() {
        // Behind another device.
        assertEquals(Wiring.RECEIVER_THEN_TV, WiringDetect.detect(EdidFacts(name = "LG TV SSCR2", address = "1.1.0.0"), null)!!.wiring)
        // A receiver's own name in front, wherever it sits.
        assertEquals(Wiring.RECEIVER_THEN_TV, WiringDetect.detect(EdidFacts(name = "DENON-AVR", maker = "DON", address = "1.0.0.0"), null)!!.wiring)
        // Straight into the TV: TV alone, unless a receiver is known or eARC-only formats come back.
        assertEquals(Wiring.TV, WiringDetect.detect(EdidFacts(name = "LG TV SSCR2", address = "1.0.0.0", formats = listOf("ac3", "eac3")), null)!!.wiring)
        val earc = WiringDetect.detect(EdidFacts(name = "LG TV SSCR2", address = "2.0.0.0", formats = listOf("ac3", "truehd")), null)!!
        assertEquals(Wiring.TV_THEN_RECEIVER, earc.wiring)
        assertEquals("Box → TV → receiver (eARC)", earc.label.english())
        val arc = WiringDetect.detect(EdidFacts(name = "LG TV SSCR2", address = "1.0.0.0"), null, receiverKnown = true)!!
        assertEquals("Box → TV → receiver (ARC)", arc.label.english())
    }

    @Test fun androidsNameForTheHdmiDeviceWhenThereIsNoReport() {
        assertEquals(Wiring.RECEIVER_THEN_TV, WiringDetect.detect(null, hdmi("YAMAHA AV RECEIVER"))!!.wiring)
        assertEquals(Wiring.TV, WiringDetect.detect(null, hdmi("SONY TV"))!!.wiring)
        assertEquals(Wiring.TV_THEN_RECEIVER, WiringDetect.detect(null, hdmi("SONY TV", listOf("ac3", "dtshd")))!!.wiring)
        // Nothing to go by: asked.
        assertNull(WiringDetect.detect(null, null))
        assertNull(WiringDetect.detect(null, SoundOutput(OutputKind.SPEAKER, "", 2)))
        assertNull(WiringDetect.depth("0.0.0.0"))
        assertEquals(3, WiringDetect.depth("1.2.1.0"))
    }

    @Test fun theChoiceWinsAndTheWiringExplainsWhatDidntShow() {
        val found = WiringFound(Wiring.TV_THEN_RECEIVER, WiringSource.HDMI, earc = false)
        val s = PlaybackSettings(wiringFound = found)
        assertEquals(found, s.wiringNow)
        assertEquals(WiringSource.CHOSEN, s.copy(wiring = Wiring.RECEIVER_THEN_TV).wiringNow!!.source)
        assertTrue(WiringDetect.hint("truehd", found)!!.english().startsWith("Audio goes back through the TV"))
        assertNull(WiringDetect.hint("truehd", found.copy(earc = true)))
        assertTrue(WiringDetect.hint("range:DOVI", WiringFound(Wiring.RECEIVER_THEN_TV, WiringSource.CHOSEN))!!.english().startsWith("The picture passes through the receiver"))
        assertNull(WiringDetect.hint("ac3", found))
    }

    /** Fire OS names the HDMI output after the box: lossless formats then can't tell a receiver in front from eARC, so it's asked. */
    @Test fun theBoxsOwnNameSaysNothingOfWhatsInFront() {
        val out = SoundOutput(OutputKind.HDMI, "AFTKRT", 8, claims = listOf("ac3", "eac3", "truehd", "dtshd", "mat"))
        kotlin.test.assertNull(WiringDetect.detect(null, out, boxModel = "AFTKRT"))
        // A real name in front still counts.
        kotlin.test.assertEquals(Wiring.RECEIVER_THEN_TV, WiringDetect.detect(null, out.copy(name = "DENON-AVR"), boxModel = "AFTKRT")?.wiring)
    }
}
