package dev.nitrate.android.remote

import dev.nitrate.android.playlists.PlaylistPlaying
import dev.nitrate.core.MediaServer
import dev.nitrate.core.events.ServerEvent
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.remote.RemoteSitting
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Plays sent to another of the user's devices, still counting where they were played from: a playlist's or a
 * rewatch's sitting ([MediaItem.playlistId]) is one there too. Nitrate on the other end is told which
 * ([RemoteSitting]) and keeps it as its own plays, the next ones included; for anything else (Jellyfin's apps, a
 * Chromecast) this device tells the Companion, which counts that one title as it stops.
 */
class PlayThere(private val server: MediaServer, private val playlists: PlaylistPlaying, private val hub: () -> RemoteControlHub) {
    /** What was sent last to a device that isn't Nitrate, and what it was a sitting of: for what's chosen on its remote next. */
    private class Sent(val itemId: String, val from: String)

    private val sent = MutableStateFlow<Map<String, Sent>>(emptyMap())

    /** Where [item] starts when sent: where its playlist or rewatch left it, else the user's own place. */
    fun startMs(item: MediaItem): Long = sittingOf(item)?.let { playlists.resumeIn(it, item.id) } ?: item.user.positionMs

    /** Plays [item] on the device whose session is [sessionId]. [alongside]: chosen on its remote ([RemoteSitting.alongside]). Throws when it couldn't be sent. */
    suspend fun play(
        sessionId: String, item: MediaItem, startMs: Long,
        audioIndex: Int? = null, subtitleIndex: Int? = null, mediaSourceId: String? = null, alongside: Boolean = false,
    ) {
        val from = sittingOf(item)
        val there = if (from == null && !alongside) null else runCatching { server.controllableSessions() }.getOrNull()?.firstOrNull { it.id == sessionId }
        val nitrate = there?.client?.startsWith("Nitrate") == true && (there.userId == null || there.userId == server.userId)
        if (nitrate) {
            hub().tellSitting(sessionId, RemoteSitting(item.id, from, alongside))
            server.playOn(sessionId, listOf(item.id), startMs, audioIndex, subtitleIndex, mediaSourceId)
        } else {
            elsewhere(sessionId, item, startMs, there?.nowPlaying?.id.takeIf { alongside }) { at ->
                server.playOn(sessionId, listOf(item.id), at, audioIndex, subtitleIndex, mediaSourceId)
                true
            }
        }
    }

    /**
     * [send]s [item] to [target], which isn't Nitrate, from [startMs] (or from where its sitting left it, when it's
     * chosen beside [nowId], playing there as one); what it's a sitting of is said once it's gone. Whether it was sent.
     */
    suspend fun elsewhere(target: String, item: MediaItem, startMs: Long, nowId: String? = null, send: suspend (startMs: Long) -> Boolean): Boolean {
        val given = sittingOf(item)
        val from = given ?: sent.value[target]?.takeIf { nowId != null && it.itemId == nowId }?.from?.takeIf { playlists.inRun(it, item) }
        // The user's own state, read before anything plays there.
        val own = from?.let { runCatching { server.userData(item.id) }.getOrNull() }
        if (!send(if (from != null && given == null) playlists.resumeIn(from, item.id) else startMs)) return false
        val said = from != null && own != null && runCatching {
            server.sittingElsewhere(item.id, from, dev.nitrate.core.model.UserState(played = own.played, positionMs = own.positionMs, lastPlayedMs = own.lastPlayedMs, playCount = own.playCount))
        }.getOrDefault(false)
        sent.update { if (said) it + (target to Sent(item.id, from!!)) else it - target }
        return true
    }

    /**
     * What [item], playing here now, is a sitting of, once [close] has closed the player: this one's stop is
     * dealt with first (its record moved on, the user's own state back), so the other device doesn't take it for
     * its own.
     */
    suspend fun handOver(item: MediaItem, close: () -> Unit) = coroutineScope {
        val stopped = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(HAND_OVER_MS) { server.playStops.first { it.itemId == item.id } } }
        close()
        stopped.await()
    }

    /**
     * Another device asked for [play] here, [said] having come before it: a sitting of what that says, or else the
     * user's own whatever was started here before. The request to act on (its place is the sitting's when it was chosen on a remote).
     */
    fun asked(play: ServerEvent.Play, said: RemoteSitting?, playingHere: String?): ServerEvent.Play {
        val first = play.itemIds.firstOrNull() ?: return play
        val from = said?.from ?: if (said?.alongside == true) playingHere?.let(playlists::sittingNow) else null
        play.itemIds.forEach(playlists::playsOnItsOwn)
        if (from == null) return play
        playlists.startedFrom(from, first)
        return if (said?.from == null) play.copy(startMs = playlists.resumeIn(from, first)) else play
    }

    /** A group's play is never a sitting. */
    private fun sittingOf(item: MediaItem): String? = item.playlistId?.takeIf { item.watchGroupId == null }

    companion object {
        /** The Chromecast being cast to, as [elsewhere]'s target. */
        const val CAST = "cast"
        private const val HAND_OVER_MS = 6_000L
    }
}
