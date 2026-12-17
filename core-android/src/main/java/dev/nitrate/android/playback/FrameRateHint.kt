package dev.nitrate.android.playback

import android.os.Build
import android.view.Surface

/**
 * The video's frame rate, told to the system on the surface it's drawn on (Android 11 and later,
 * `Surface.setFrameRate`). The system can then change the TV's refresh rate itself: what Fire OS 8's
 * Match Original Frame Rate goes by, where it shows apps only the mode it's in (so asking for a mode
 * by its number, [dev.nitrate.core.playback.DisplayModes.best], finds nothing to ask for).
 *
 * Media3 tells it for the device's own decoders only with "Only when seamless"; this tells it with
 * Always (any switch, Android 12 and later; Android 11 decides for itself) and for Nitrate's own
 * software decoder, which Media3's hint never covers.
 */
object FrameRateHint {
    /** Whether this Android takes the hint at all. */
    val available: Boolean get() = Build.VERSION.SDK_INT >= 30

    /**
     * Tells [surface] the video runs at [fps] ([always]: even where the TV goes black to change; else
     * only where it changes seamlessly). Returns what was asked, for the log; null when nothing was.
     */
    fun set(surface: Surface, fps: Float, always: Boolean): String? {
        if (Build.VERSION.SDK_INT < 30 || !surface.isValid || fps <= 0f) return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, if (always) Surface.CHANGE_FRAME_RATE_ALWAYS else Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
                "$fps fps, " + if (always) "any switch" else "only if seamless" // English on purpose: for the playback log
            } else {
                surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE)
                "$fps fps (Android 11: the system decides how)" // English on purpose: for the playback log
            }
        }.getOrNull()
    }

    /** Takes the hint back: the system chooses the rate again. */
    fun clear(surface: Surface) {
        if (Build.VERSION.SDK_INT < 30 || !surface.isValid) return
        runCatching { surface.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT) }
    }
}
