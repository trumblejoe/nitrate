package dev.nitrate.android.remote

import dev.nitrate.android.playlists.PlaylistPlaying
import dev.nitrate.core.MediaServer
import dev.nitrate.core.events.ServerEvent
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.PlayOrigin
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
 * rewatch's sitting ([MediaItem.playlistId]) is one there too, and a watch group's play ([MediaItem.watchGroupId])
 * is the group's. Nitrate on the other end is told which ([RemoteSitting]) and keeps it as its own plays, the
 * next ones included; for anything else (Jellyfin's apps, a Chromecast) this device tells the Companion, which
 * counts that one title as it stops.
 */
class PlayThere(private val server: MediaServer, private val playlists: PlaylistPlaying, private val groups: Groups, private val hub: () -> RemoteControlHub) {
    /** What the app knows of its watch groups' plays. */
    interface Groups {
        /** What the guard's question about playing [item] was answered with here, taken once; null: nothing asked or said. */
        fun answered(item: MediaItem): PlayOrigin?
        /** The group that what plays (or last played) here in [item]'s title is watched for. */
        fun playingFor(item: MediaItem): String?
        /** Where group [groupId] left [item]; null: groups keep no place of their own here. */
        fun startMs(groupId: String, item: MediaItem): Long?
        /** Whether [item] is part of one of the group's titles. */
        fun holds(groupId: String, item: MediaItem): Boolean
        /** The group's members in the room for [item], as said here. */
        fun present(groupId: String, item: MediaItem): List<String>
        /** [item] starts here for [groupId], with [present] in the room; null: for no group, whatever was said before. */
        fun startsFor(item: MediaItem, groupId: String?, present: List<String>)
    }

    /** What a play counts for: a sitting of [from], or a play for [groupId] (with [present] in the room); neither: the user's own. */
    private class Counts(val from: String? = null, val groupId: String? = null, val present: List<String> = emptyList()) {
        val own get() = from == null && groupId == null
    }

    /** What was sent last to a device that isn't Nitrate, and what it counts for: for what's chosen on its remote next. */
    private class Sent(val itemId: String, val counts: Counts)

    private val sent = MutableStateFlow<Map<String, Sent>>(emptyMap())

    /** What [item], tagged with where it's played from, counts for once the guards' [answer] is in. */
    private fun counts(item: MediaItem, answer: PlayOrigin?): Counts {
        val group = when (answer) {
            is PlayOrigin.GroupCard -> answer.groupId
            PlayOrigin.ForMyself -> null
            else -> item.watchGroupId
        }
        return when {
            group != null -> Counts(groupId = group, present = groups.present(group, item))
            // "Watch individually" from a group's page: the user's own, not a sitting of the group's playlist.
            item.watchGroupId != null -> Counts()
            else -> Counts(from = item.playlistId)
        }
    }

    /** Where [item] starts when sent: where its playlist, rewatch or group left it, else [own]. */
    fun startMs(item: MediaItem, own: Long = item.user.positionMs): Long =
        item.watchGroupId?.let { return groups.startMs(it, item) ?: own } ?: item.playlistId?.let { playlists.resumeIn(it, item.id) } ?: own

    /** Plays [item] on the device whose session is [sessionId]. [alongside]: chosen on its remote ([RemoteSitting.alongside]). Throws when it couldn't be sent. */
    suspend fun play(
        sessionId: String, item: MediaItem, startMs: Long,
        audioIndex: Int? = null, subtitleIndex: Int? = null, mediaSourceId: String? = null, alongside: Boolean = false,
    ) {
        val answer = groups.answered(item)
        val counts = counts(item, answer)
        // Answered here ("Watch individually"): that decides, not what plays there.
        val beside = alongside && answer == null
        val there = if (counts.own && !beside) null else runCatching { server.controllableSessions() }.getOrNull()?.firstOrNull { it.id == sessionId }
        val nitrate = there != null && dev.nitrate.core.remote.ClientNames.isOurs(there.client) && (there.userId == null || there.userId == server.userId)
        if (nitrate) {
            hub().tellSitting(sessionId, RemoteSitting(item.id, counts.from, beside, item.seriesId, counts.groupId, counts.present))
            server.playOn(sessionId, listOf(item.id), startMs, audioIndex, subtitleIndex, mediaSourceId)
        } else {
            send(sessionId, item, counts, startMs, there?.nowPlaying?.id.takeIf { beside }) { at ->
                server.playOn(sessionId, listOf(item.id), at, audioIndex, subtitleIndex, mediaSourceId)
                true
            }
        }
    }

    /**
     * [send]s [item] to [target], which isn't Nitrate, from [startMs] (or, when it's chosen beside [nowId] playing
     * there, from where what that counts for left it); what it counts for is said once it's gone. Whether it was sent.
     */
    suspend fun elsewhere(target: String, item: MediaItem, startMs: Long, nowId: String? = null, send: suspend (startMs: Long) -> Boolean): Boolean {
        val answer = groups.answered(item)
        val done = send(target, item, counts(item, answer), startMs, nowId.takeIf { answer == null }, send)
        // It plays here instead: for the group the guards were told of.
        if (!done && answer is PlayOrigin.GroupCard) groups.startsFor(item, answer.groupId, emptyList())
        return done
    }

    private suspend fun send(target: String, item: MediaItem, given: Counts, startMs: Long, nowId: String?, send: suspend (startMs: Long) -> Boolean): Boolean {
        val last = if (given.own && nowId != null) sent.value[target]?.takeIf { it.itemId == nowId }?.counts else null
        val beside = last?.takeIf { c -> c.from?.let { playlists.inRun(it, item) } ?: c.groupId?.let { groups.holds(it, item) } ?: false }
        val counts = beside ?: given
        // The user's own state, read before anything plays there.
        val own = if (counts.own) null else runCatching { server.userData(item.id) }.getOrNull()
        val at = when {
            beside == null -> startMs
            beside.from != null -> playlists.resumeIn(beside.from, item.id)
            else -> groups.startMs(beside.groupId!!, item) ?: startMs
        }
        if (!send(at)) return false
        val said = own != null && runCatching {
            val before = UserState(played = own.played, positionMs = own.positionMs, lastPlayedMs = own.lastPlayedMs, playCount = own.playCount)
            if (counts.groupId != null) server.groupPlayElsewhere(item.id, counts.groupId, counts.present, before)
            else server.sittingElsewhere(item.id, counts.from!!, before)
        }.getOrDefault(false)
        sent.update { if (said) it + (target to Sent(item.id, counts)) else it - target }
        return true
    }

    /** [item], playing here now, tagged with what it counts for (a playlist, a rewatch, a watch group); null: the user's own play. */
    fun asPlaying(item: MediaItem): MediaItem? =
        playlists.sittingNow(item.id)?.let { item.copy(playlistId = it, watchGroupId = null) }
            ?: groups.playingFor(item)?.let { item.copy(watchGroupId = it, playlistId = null) }

    /** [item] ([asPlaying]) plays here again after all, for what it counted for. */
    fun playsHere(item: MediaItem) {
        val group = item.watchGroupId
        if (group != null) groups.startsFor(item, group, emptyList()) else item.playlistId?.let { playlists.startedFrom(it, item.id) }
    }

    /**
     * Closes the player showing [item] ([close]) and waits for its stop to be dealt with (its record moved on, the
     * user's own state back), so the other device doesn't take it for its own.
     */
    suspend fun handOver(item: MediaItem, close: () -> Unit) = coroutineScope {
        val stopped = async(start = CoroutineStart.UNDISPATCHED) { withTimeoutOrNull(HAND_OVER_MS) { server.playStops.first { it.itemId == item.id } } }
        close()
        stopped.await()
    }

    /**
     * Another device asked for [play] here, [said] having come before it: it counts for what that says, or else it's
     * the user's own whatever was started here before. The request to act on (its place is that of what it counts
     * for when it was chosen on a remote, beside [playingHere]).
     */
    fun asked(play: ServerEvent.Play, said: RemoteSitting?, playingHere: String?): ServerEvent.Play {
        val first = play.itemIds.firstOrNull() ?: return play
        // All that's known of it before the player reads it whole: enough to find its title by.
        val item = MediaItem(first, "", if (said?.showId != null) ItemKind.EPISODE else ItemKind.MOVIE, seriesId = said?.showId)
        val beside = playingHere?.takeIf { said?.alongside == true && said.from == null && said.groupId == null }
        val from = said?.from ?: beside?.let(playlists::sittingNow)
        val group = said?.groupId ?: beside?.takeIf { from == null }?.let { groups.playingFor(item) }
        play.itemIds.forEach(playlists::playsOnItsOwn)
        groups.startsFor(item, group, said?.present.orEmpty())
        if (from != null && group == null) playlists.startedFrom(from, first)
        val at = when {
            beside == null -> null
            from != null -> playlists.resumeIn(from, first)
            else -> group?.let { groups.startMs(it, item) }
        }
        return if (at != null) play.copy(startMs = at) else play
    }

    companion object {
        /** The Chromecast being cast to, as [elsewhere]'s target. */
        const val CAST = "cast"
        private const val HAND_OVER_MS = 6_000L
    }
}
