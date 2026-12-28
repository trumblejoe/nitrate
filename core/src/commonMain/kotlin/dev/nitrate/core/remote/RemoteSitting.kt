package dev.nitrate.core.remote

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Said to another of the user's devices running Nitrate just before [itemId] (of show [showId]) is sent to play
 * there: which of the user's playlists or rewatches it's a sitting of ([from], `core.playlists.PlaylistRuns`), or
 * which watch group it's watched for ([groupId]; [present]: its members in the room), which Jellyfin's own
 * request can't carry. [alongside]: chosen on the remote, so it counts for whatever what plays there now
 * counts for, from where that one left it. Sent like [RemotePrompt]s, between the user's own sessions.
 */
@Serializable
data class RemoteSitting(
    val itemId: String, val from: String? = null, val alongside: Boolean = false,
    val showId: String? = null, val groupId: String? = null, val present: List<String> = emptyList(),
) {
    companion object {
        const val HEADER = "Nitrate.Sitting"
        private val json = Json { ignoreUnknownKeys = true }
        fun encode(s: RemoteSitting) = json.encodeToString(serializer(), s)
        fun decode(text: String): RemoteSitting? = runCatching { json.decodeFromString(serializer(), text) }.getOrNull()
    }
}
