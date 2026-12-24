package dev.nitrate.mobile.ui

import dev.nitrate.core.playback.DisplayMode
import dev.nitrate.core.playback.DisplayModes
import dev.nitrate.core.playback.FrameRateMatch

/** The computer's display modes, read and set (Windows through `ChangeDisplaySettingsEx`; nothing elsewhere). */
interface DisplayModeSwitcher {
    /** The modes the main display offers at its current size, as Windows lists them (whole hertz: 23 for 23.976, 59 for 59.94). */
    fun modes(): List<DisplayMode>

    fun current(): DisplayMode?

    /** Sets [mode] on the main display (not saved: Windows puts its own back at sign-in); whether it took. */
    fun set(mode: DisplayMode): Boolean

    object None : DisplayModeSwitcher {
        override fun modes(): List<DisplayMode> = emptyList()
        override fun current(): DisplayMode? = null
        override fun set(mode: DisplayMode): Boolean = false
    }
}

/**
 * Refresh-rate matching on the computer: before a film starts, the main display is switched to a
 * mode whose rate fits the film's ([DisplayModes.best]: 23.976 at 23.976 Hz, 25 at 50), when Match
 * frame rate is Always (Windows can't switch without a moment of black, so "Only when seamless"
 * leaves it); when the player closes, the mode it had is put back. Windows lists 23.976 Hz as 23 and
 * 59.94 as 59, which [rateOf] reads as the fractional rates they are.
 */
class DesktopRefresh(private val switcher: () -> DisplayModeSwitcher = { DesktopRefresh.switcher }) {
    private var original: DisplayMode? = null

    /** Matches the display to [fps] when [match] says so; the rate switched to, as the notice writes it ("23.976"), or null. */
    fun match(fps: Float?, match: FrameRateMatch): String? {
        if (match != FrameRateMatch.ALWAYS || fps == null || fps <= 0f) return null
        val s = switcher()
        val current = s.current() ?: return null
        val modes = s.modes()
        val target = DisplayModes.best(modes.map { it.copy(refreshRate = rateOf(it.refreshRate)) }, current.copy(refreshRate = rateOf(current.refreshRate)), fps)
            ?: return null
        val raw = modes.firstOrNull { it.id == target.id } ?: return null
        if (!s.set(raw)) return null
        if (original == null) original = current
        return label(target.refreshRate)
    }

    /** The rate the display had before it was switched for this film, or null when it wasn't. */
    val before: Float? get() = original?.refreshRate?.let(::rateOf)

    /** Puts the display back as it was before the first switch; nothing if it was never switched. */
    fun restore() {
        val back = original ?: return
        original = null
        runCatching { switcher().set(back) }
    }

    companion object {
        /** Set by `:desktop` on Windows (its JNA switcher); [DisplayModeSwitcher.None] elsewhere. */
        @Volatile var switcher: DisplayModeSwitcher = DisplayModeSwitcher.None

        /** Windows' whole hertz as the rate it really is: 23 → 23.976, 29 → 29.97, 47 → 47.952, 59 → 59.94, 119 → 119.88. */
        fun rateOf(hz: Float): Float = when (hz.toInt()) {
            23 -> 23.976f
            29 -> 29.97f
            47 -> 47.952f
            59 -> 59.94f
            119 -> 119.88f
            else -> hz
        }

        private fun label(hz: Float): String = dev.nitrate.core.playback.PictureFacts.rateLabel(hz)
    }
}
