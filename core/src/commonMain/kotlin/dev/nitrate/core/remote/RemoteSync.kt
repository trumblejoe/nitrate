package dev.nitrate.core.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The phone's audio sync check ([dev.nitrate.core.playback.AvSync]) talking to a Nitrate TV of the
 * same user, through Jellyfin messages between their sessions (one header, never shown as a
 * message): the phone asks the TV to [Kind.PLAY] a sync clip; the TV says it's [Kind.PLAYING]
 * (and how its sound goes out) and when it [Kind.ENDED]; the phone sends what it measured to
 * [Kind.SAVE], and the TV says it [Kind.SAVED] it.
 */
@Serializable
data class RemoteSync(
    val kind: Kind,
    /** This check's id, so answers from an earlier one are ignored. */
    val run: String,
    val clipId: String? = null,
    /** PLAY: the clip's frame rate, for the TV to switch to as it does for a film. */
    val fps: Float? = null,
    /** PLAYING: how the sound goes out ([dev.nitrate.core.playback.AvSync.outputLabel] keys). */
    val output: String? = null,
    /** PLAYING: the display's rate ([dev.nitrate.core.playback.AvSync.rateKey]). */
    val rate: String? = null,
    /** PLAYING, SAVE: the sound output measured ([dev.nitrate.core.playback.AvSync.deviceKey]) and in words. */
    val device: String? = null,
    val deviceLabel: String? = null,
    /** PLAYING: the HDR kinds the screen takes ("hdr10", "hlg", "dovi", "hdr10plus"); null: not said. HDR clips it can't show aren't timed. */
    val screenHdr: List<String>? = null,
    /** PLAYING: ways out this TV sends untouched that no clip can time ([dev.nitrate.core.playback.AvSync.UNTIMED]). */
    val untimed: List<String> = emptyList(),
    /** SAVE: corrections by way out, and by picture (rate, range), ms. */
    val delays: Map<String, Int> = emptyMap(),
    val pictures: Map<String, Int> = emptyMap(),
    /**
     * PLAY a library title's sound instead of a clip (the check's library steps,
     * [dev.nitrate.core.playback.AvSync.isLibrary]): sound only, from [startMs] for [durationMs].
     * PLAYING and ENDED answer with it in place of [clipId].
     */
    val itemId: String? = null,
    val startMs: Long? = null,
    val durationMs: Long? = null,
    /** SAVE: codecs to decode on the TV from now on (ways out the phone heard nothing, or noise, from). */
    val decode: List<String> = emptyList(),
    /** The sender's device id (so the answer finds its way back). */
    val deviceId: String? = null,
    /** ENDED: why it stopped early, if it did. */
    val error: String? = null,
    /** SAVE: which phone measured ([dev.nitrate.core.playback.MeterCalibration]: "ios:iPhone15,2", "android:Google Pixel 8"). */
    val meter: String? = null,
    /** SAVE: the phone already took its own calibration off [delays]. */
    val corrected: Boolean = false,
    /** SAVED: this phone's offset against an Android phone's timing on the same setup, ms, for it to keep. */
    val calibration: Int? = null,
) {
    @Serializable
    enum class Kind { PLAY, PLAYING, ENDED, SAVE, SAVED, STOP }

    companion object {
        const val HEADER = "Nitrate.Sync"
        private val json = Json { ignoreUnknownKeys = true }
        fun encode(s: RemoteSync) = json.encodeToString(serializer(), s)
        fun decode(text: String): RemoteSync? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
