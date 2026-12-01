package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable
import dev.nitrate.core.playback.LightSample
import dev.nitrate.core.playback.ToneSample

/**
 * The phone's camera and microphone timing a TV's sync clip together, on the phone's one clock
 * (core `AvSync`): each camera frame's brightness and the microphone's level at the beep's pitch.
 */
interface SyncMeter {
    /** Which phone this is, for calibration ([dev.nitrate.core.playback.MeterCalibration]): "ios:iPhone15,2", "android:Google Pixel 8". */
    val identity: String get() = ""

    /**
     * Records for [durationMs]. [live] hears the latest brightness (0–255) and beep level (0–1) a
     * few times a second, so the screen can show the flashes and beeps arriving.
     */
    suspend fun record(durationMs: Long, live: (light: Float, sound: Float) -> Unit = { _, _ -> }): SyncRecording
}

/** What a recording saw and heard; [error] when the camera or microphone couldn't be used. */
data class SyncRecording(val light: List<LightSample>, val tone: List<ToneSample>, val error: String? = null)

/** The meter on this device, or null where there isn't one (iPhone and Windows for now). */
@Composable
expect fun rememberSyncMeter(): SyncMeter?

/** Asks for the camera and microphone if needed, then [onGranted]; the answer runs `proceed` when already allowed. */
@Composable
expect fun rememberCameraAndMicPermission(onGranted: () -> Unit): (proceed: () -> Unit) -> Unit

/** Keeps the screen on while [on] (the audio sync check: a phone locking mid-run stops the camera). */
@Composable
expect fun KeepScreenOn(on: Boolean)
