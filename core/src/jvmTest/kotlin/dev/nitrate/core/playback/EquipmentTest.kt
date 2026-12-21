package dev.nitrate.core.playback

import dev.nitrate.core.receiver.DeviceKind
import dev.nitrate.core.receiver.NetworkDevice
import dev.nitrate.core.receiver.ReceiverBrand
import dev.nitrate.core.receiver.ReceiverLink
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EquipmentTest {
    private val avr = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)

    @Test fun brandsFromNamesAndModelNumbers() {
        fun receiver(s: String) = Equipment.brandOf(s, tv = false)
        fun tv(s: String) = Equipment.brandOf(s, tv = true)
        assertEquals("Denon", receiver(" denon-avr "))
        assertEquals("Denon", receiver("AVR-S540BT"))
        assertEquals("Marantz", receiver("SR6015"))
        assertEquals("Yamaha", receiver("RX-V6A"))
        assertEquals("Onkyo", receiver("TX-NR696"))
        assertEquals("Sony", receiver("STR-DH590"))
        assertEquals("Samsung", receiver("[AV] Samsung Soundbar"))
        assertNull(receiver("Living room soundbar"))
        assertEquals("LG", tv("LG TV SSCR2"))
        assertEquals("LG", tv("OLED65C3PUA"))
        assertEquals("LG", tv("OLED C3"))
        assertEquals("Philips", tv("55OLED806/12"))
        assertEquals("Samsung", tv("QN65Q80BAFXZA"))
        assertEquals("Sony", tv("XR-65A80J"))
        assertEquals("Toshiba", tv("55LF621U19"))
        assertEquals("Insignia", tv("NS-55DF710NA19"))
        assertNull(tv("DENON-AVR"), "a receiver's name is no TV's")
        assertNull(tv(""))
    }

    @Test fun anHdmiNameIsTheReceiversOrTheTvsNeverBoth() {
        assertEquals("Denon", Equipment.foundReceiver(PlaybackSettings(), avr))
        assertNull(Equipment.foundTv(PlaybackSettings(), "DENON-AVR"))
        val lg = SoundOutput(OutputKind.HDMI, "LG TV SSCR2", 8)
        assertNull(Equipment.foundReceiver(PlaybackSettings(), lg))
        assertEquals("LG", Equipment.foundTv(PlaybackSettings(), lg.name))
        // A Sony receiver in front isn't a Sony TV.
        assertNull(Equipment.foundTv(PlaybackSettings(wiring = Wiring.RECEIVER_THEN_TV), "SONY"))
        assertEquals("Yamaha", Equipment.foundReceiver(PlaybackSettings(receiver = ReceiverLink(ReceiverBrand.YAMAHA, "h")), lg))
    }

    @Test fun aChoiceOutranksWhatsFound() {
        val s = Equipment.withReceiverBrand(PlaybackSettings(), avr.key, "Marantz")
        assertEquals("Marantz", Equipment.receiverBrand(s, "DENON-AVR"))
        assertEquals("Denon", Equipment.receiverBrand(Equipment.withReceiverBrand(s, avr.key, null), "DENON-AVR"))
        assertEquals(Equipment.OTHER, Equipment.tvBrand(Equipment.withTvBrand(PlaybackSettings(), Equipment.OTHER), "LG TV SSCR2"))
    }

    @Test fun brandAndModelNeverContradict() {
        val typed = Equipment.withReceiverModel(PlaybackSettings(), avr.key, "  AVR-S540BT   (hall) ")
        assertEquals("AVR-S540BT (hall)", typed.receiverModels[avr.key])
        assertTrue(Equipment.withReceiverBrand(typed, avr.key, "Sony").receiverModels.isEmpty())
        assertEquals(typed.receiverModels, Equipment.withReceiverBrand(typed, avr.key, "Denon").receiverModels)
        val sony = Equipment.withTvBrand(PlaybackSettings(), "Sony")
        assertEquals("", Equipment.withTvModel(sony, "OLED65C3PUA").tvBrand)
        assertEquals("Sony", Equipment.withTvModel(sony, "Bedroom set").tvBrand)
        assertTrue(Equipment.withReceiverModel(typed, avr.key, " ").receiverModels.isEmpty())
    }

    @Test fun aNetworkDeviceFillsInBoth() {
        val s = Equipment.withTv(PlaybackSettings(), NetworkDevice(DeviceKind.TV, "LG", "OLED65C3PUA", "Lounge", "h"))
        assertEquals("LG OLED65C3PUA", Equipment.tvLabel(s))
        val r = Equipment.withReceiver(s, avr.key, NetworkDevice(DeviceKind.RECEIVER, "Denon", "AVR-X3800H", "Lounge", "h"))
        assertEquals("Denon AVR-X3800H", Equipment.receiverLabel(r, avr.key))
        assertEquals("", Equipment.receiverLabel(r, "HDMI:OTHER"))
        assertEquals("X1", Equipment.label(Equipment.OTHER, "X1"))
    }
}
