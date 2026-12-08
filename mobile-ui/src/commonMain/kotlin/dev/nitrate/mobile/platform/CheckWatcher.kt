package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable
import dev.nitrate.core.playback.LightFrame
import dev.nitrate.core.playback.ToneSample
import dev.nitrate.core.playback.WatchKind
import kotlin.math.roundToInt

/**
 * The phone's camera and microphone watching the TV & receiver check (core `PhoneWatch`, the
 * capture rules in core `PhoneCapture`): what it measures while one clip plays. Pictures and sound
 * never leave the phone and are never kept; only the numbers are.
 */
interface CheckWatcher {
    /**
     * Watches for [durationMs] what [kind] asks: SOUND, the microphone at the clip's tones (the camera
     * stays off); the pictures, the camera's brightness grids with its exposure and white balance held
     * once settled (biased per kind, `PhoneCapture.exposureBias`), at its highest rate for CADENCE. [live] hears how it's going a few times a second (the screen puts it into words).
     */
    suspend fun watch(kind: WatchKind, durationMs: Long, live: (WatchReading) -> Unit = {}): WatchCapture
}

/**
 * What the phone measured of one clip: the camera's brightness grids (once held), the tone levels by
 * frequency, the camera's real rate; [error] when the camera or microphone couldn't be used.
 */
data class WatchCapture(
    val frames: List<LightFrame> = emptyList(),
    val tones: Map<Int, List<ToneSample>> = emptyMap(),
    val cameraFps: Float? = null,
    val error: String? = null,
)

/** The watcher on this device, or null where there isn't one (Windows, the iPhone simulator, a device without a camera or microphone). */
@Composable
expect fun rememberCheckWatcher(): CheckWatcher?

/** How the watching is going, the same on every phone; the check page puts it into words. */
sealed interface WatchReading {
    /** The camera is still settling its exposure and white balance. */
    data object Settling : WatchReading
    /** The camera's exposure is held, taking [fps] pictures a second where that's known yet. */
    data class Held(val fps: Int?) : WatchReading
    data object Hearing : WatchReading
    data object Quiet : WatchReading
}

internal object WatchWords {
    /** Louder than this (RMS) is sound, not the room. */
    private const val SOUND = 0.005f

    fun camera(held: Boolean, fps: Float?): WatchReading =
        if (!held) WatchReading.Settling else WatchReading.Held(fps?.roundToInt())

    fun sound(loudness: Float): WatchReading = if (loudness > SOUND) WatchReading.Hearing else WatchReading.Quiet
}
