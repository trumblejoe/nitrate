package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable
import dev.nitrate.core.playback.LightFrame
import dev.nitrate.core.playback.ToneSample
import dev.nitrate.core.playback.WatchKind
import kotlin.math.roundToInt

/**
 * The phone's camera and microphone watching the TV & receiver check (core `PhoneWatch`, the
 * capture rules in core `PhoneCapture`): what it measures while one clip plays. Pictures and sound
 * never leave the phone and are never kept; only the numbers and the receiver display's words are.
 */
interface CheckWatcher {
    /**
     * Watches for [durationMs] what [kind] asks: SOUND, the microphone at the clip's tones and the
     * receiver's display read a few times a second; the pictures, the camera's brightness grids with
     * its exposure and white balance held once settled (biased per kind, `PhoneCapture.exposureBias`),
     * at its highest rate for CADENCE. [live] hears how it's going, in words, a few times a second.
     */
    suspend fun watch(kind: WatchKind, durationMs: Long, live: (String) -> Unit = {}): WatchCapture
}

/**
 * What the phone measured of one clip: the camera's brightness grids (once held), the tone levels by
 * frequency, the receiver display's line most reads agreed on, the camera's real rate; [error] when
 * the camera or microphone couldn't be used.
 */
data class WatchCapture(
    val frames: List<LightFrame> = emptyList(),
    val tones: Map<Int, List<ToneSample>> = emptyMap(),
    val receiverText: String? = null,
    /** How many times the display was read. */
    val reads: Int = 0,
    val cameraFps: Float? = null,
    val error: String? = null,
)

/** The watcher on this device, or null where there isn't one (Windows, the iPhone simulator, a device without a camera or microphone). */
@Composable
expect fun rememberCheckWatcher(): CheckWatcher?

/** The watcher's words while it watches, the same on every phone. */
internal object WatchWords {
    /** Louder than this (RMS) is sound, not the room. */
    private const val SOUND = 0.005f

    fun camera(held: Boolean, fps: Float?): String =
        if (!held) "Camera settling" else "Camera held" + (fps?.let { " · ${it.roundToInt()} pictures a second" } ?: "")

    fun sound(loudness: Float, display: String?, reads: Int): String =
        (if (loudness > SOUND) "Hearing sound" else "Quiet so far") + " · " + when {
            display != null -> "Display: $display"
            reads == 0 -> "Reading the display"
            else -> "No format on the display yet"
        }
}
