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
    /** PLAYING: what goes out ([dev.nitrate.core.playback.AvSync.outputKey]). */
    val output: String? = null,
    /** SAVE: corrections by output, ms. */
    val delays: Map<String, Int> = emptyMap(),
    /** The sender's device id (so the answer finds its way back). */
    val deviceId: String? = null,
    /** ENDED: why it stopped early, if it did. */
    val error: String? = null,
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
