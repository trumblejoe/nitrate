package dev.raven.android.playback

import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.OutputKind
import dev.raven.core.playback.SoundOutput

/**
 * What's at the other end of the cable, as Android says it now. Unlike the decoders, it changes
 * while the app runs: Fire TV's Dynamic Range setting, a receiver put in between, another TV.
 */
internal data class OutputReading(
    /** The HDR kinds the display takes (Jellyfin's names). */
    val hdr: Set<String>,
    /** Every mode the display offers, to tell another display (or its setting) from a mere change of mode. */
    val modes: Set<String>,
    val width: Int,
    val height: Int,
    /** Where sound goes, with what it takes untouched. */
    val sound: SoundOutput?,
) {
    private val onHdmi get() = sound?.kind in HDMI

    /**
     * The reading to go by after [last]. HDMI drops for a second or two as the TV changes refresh
     * rate, and sound falls back to a speaker that isn't there: what's said then ([box]: a TV box)
     * isn't the TV's, so the last reading stands.
     */
    fun after(last: OutputReading, box: Boolean): OutputReading =
        if (box && last.onHdmi && sound?.kind == OutputKind.SPEAKER) last else this

    /**
     * [caps], made at [last], brought up to this reading. [readSound] (slower) is asked only when an
     * HDMI output says something new. The size follows another display, never a mode Raven switched to
     * itself, which would hold 4K films back to it.
     */
    fun applyTo(caps: DeviceCapabilities, last: OutputReading, readSound: (DeviceCapabilities) -> DeviceCapabilities): DeviceCapabilities {
        var now = caps
        if (hdr != last.hdr) now = now.copy(hdr = hdr)
        if (modes != last.modes) now = now.copy(displayWidth = width, displayHeight = height)
        if (onHdmi && sound != last.sound) now = readSound(now)
        return now
    }

    private companion object {
        val HDMI = setOf(OutputKind.HDMI, OutputKind.HDMI_ARC, OutputKind.HDMI_EARC)
    }
}
