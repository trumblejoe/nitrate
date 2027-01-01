package dev.raven.android.playback

import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.OutputKind
import dev.raven.core.playback.SoundOutput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class OutputReadingTest {
    private val hdmi = SoundOutput(OutputKind.HDMI, "AFTKRT", 8, claims = listOf("ac3", "eac3"))
    private val adaptive = OutputReading(setOf("HDR10", "HLG"), setOf("3840x2160@60", "3840x2160@24", "1920x1080@24"), 3840, 2160, hdmi)
    private val caps = DeviceCapabilities(emptyMap(), emptyMap(), adaptive.hdr, 3840, 2160, "Amazon AFTKRT")
    private val soundUnread: (DeviceCapabilities) -> DeviceCapabilities = { error("sound read again") }

    @Test fun `HDR turned off and on again on the Fire TV counts at once`() {
        val off = adaptive.copy(hdr = emptySet())
        val without = off.applyTo(caps, adaptive, soundUnread)
        assertEquals(emptySet<String>(), without.hdr)
        assertEquals(setOf("HDR10", "HLG"), adaptive.applyTo(without, off, soundUnread).hdr)
    }

    @Test fun `a mode Raven switched to isn't the display's size`() {
        val switched = adaptive.copy(width = 1920, height = 1080)
        assertEquals(3840, switched.applyTo(caps, adaptive, soundUnread).displayWidth)
        val otherTv = switched.copy(modes = setOf("1920x1080@60"))
        assertEquals(1920, otherTv.applyTo(caps, adaptive, soundUnread).displayWidth)
    }

    @Test fun `HDMI dropping as the refresh rate changes keeps the last reading`() {
        val dropped = adaptive.copy(hdr = emptySet(), modes = emptySet(), sound = SoundOutput(OutputKind.SPEAKER, "AFTKRT", 2))
        assertSame(adaptive, dropped.after(adaptive, box = true))
        // A phone's own speaker is where its sound goes.
        assertSame(dropped, dropped.after(adaptive, box = false))
    }

    @Test fun `another receiver's formats are read, headphones' aren't`() {
        val receiver = adaptive.copy(sound = hdmi.copy(claims = listOf("ac3", "eac3", "truehd")))
        assertEquals(setOf("read"), receiver.applyTo(caps, adaptive) { it.copy(passthroughExtras = setOf("read")) }.passthroughExtras)
        adaptive.copy(sound = SoundOutput(OutputKind.BLUETOOTH, "Buds", 2)).applyTo(caps, adaptive, soundUnread)
    }
}
