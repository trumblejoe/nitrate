package dev.nitrate.core.downloads

import dev.nitrate.core.episodes.UpNext
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem

/** What a source of kept downloads is. */
enum class KeepKind {
    /** A show the user keeps going on their own: by their own Watched marks. */
    SHOW,

    /** A playlist the user is part-way through: by the playlist's own record. */
    PLAYLIST,

    /** One of a watch group's titles: by that group's record, downloaded as the group's. */
    GROUP,
}

/**
 * One reason to keep downloads on this device, with what it wants next, in order. [key] is stored
 * on each download it brings ([DownloadRecord.keptFor]): "show:<series id>", "playlist:<playlist
 * id>", "group:<group id>:<title id>". [chosen]: a show the user set themselves (first in line for
 * room); else followed by "Shows you're watching".
 */
data class KeepSource(
    val key: String,
    val kind: KeepKind,
    val name: String,
    val wanted: List<MediaItem>,
    val quality: DownloadQuality,
    val hevc: Boolean,
    val chosen: Boolean = false,
    /** For [KeepKind.GROUP]: plays of these downloads count for this group. */
    val groupId: String? = null,
    /** For [KeepKind.PLAYLIST]: the playlist, so a play from its place is a sitting of it. */
    val playlistId: String? = null,
    /** False: what this source brought stays once watched (a show's own setting). */
    val deleteWatched: Boolean = true,
)

/** What [Keeping.plan] decided: what to fetch (in order), what to let go, and what didn't fit. */
data class KeepPlan(
    val queue: List<Pair<MediaItem, KeepSource>>,
    val remove: List<DownloadRecord>,
    /** Per source key: how many parts it wanted that didn't fit in the room left. */
    val heldBack: Map<String, Int>,
) {
    val heldBackTotal get() = heldBack.values.sum()
}

/**
 * Keeping downloads on the device as the user watches: one set of rules for a show the user set
 * (smart downloads), "Shows you're watching" (their own shows, the playlists they're part-way
 * through and their watch groups' titles), and the shows packed for a trip, which pick their
 * episodes the same way ([nextEpisodes]).
 */
object Keeping {
    /** A show or playlist not played for this long drops out of "Shows you're watching". */
    const val LAPSE_MS = 30L * 24 * 3_600_000

    /** Room for automatic downloads unless the user chose another. */
    const val DEFAULT_LIMIT_BYTES = 10_000_000_000L
    val LIMITS = listOf(2_000_000_000L, 5_000_000_000L, 10_000_000_000L, 20_000_000_000L, 50_000_000_000L)

    /** How many next parts each followed source keeps, unless the user chose another. */
    const val DEFAULT_EPISODES = 3
    val EPISODE_CHOICES = listOf(1, 2, 3, 5, 10)

    /** At most this many shows and playlists followed, the most recently played first. */
    const val MAX_FOLLOWED = 12

    /** An original's size when the file's own isn't known yet: a Blu-ray-ish rate. */
    private const val ORIGINAL_BPS = 20_000_000

    /** An episode's length when the server doesn't say. */
    private const val EPISODE_MS = 45L * 60_000

    fun showKey(seriesId: String) = "show:$seriesId"
    fun playlistKey(playlistId: String) = "playlist:$playlistId"
    fun groupKey(groupId: String, titleId: String) = "group:$groupId:$titleId"

    /**
     * A show's next [count] episodes in viewing order, counting episodes played on this device
     * ([playedHere], not yet sent) as watched: what smart downloads, "Shows you're watching" and a
     * trip's show all keep.
     */
    fun nextEpisodes(episodes: List<MediaItem>, playedHere: Set<String>, count: Int): List<MediaItem> =
        UpNext.upcoming(episodes.map { if (it.id in playedHere) it.copy(user = it.user.copy(played = true)) else it }, count)

    /**
     * The shows "Shows you're watching" follows, from what the user played lately ([recent],
     * newest first is not assumed): each show with an episode played within [LAPSE_MS], the most
     * recently played first, at most [MAX_FOLLOWED], leaving out [excluded] ones. Series id to name.
     */
    fun followedShows(recent: List<MediaItem>, nowMs: Long, excluded: Set<String>): List<Pair<String, String>> =
        recent.asSequence()
            .filter { it.kind == ItemKind.EPISODE && it.seriesId != null && it.seriesId !in excluded }
            .filter { (it.user.lastPlayedMs ?: 0) >= nowMs - LAPSE_MS }
            .sortedByDescending { it.user.lastPlayedMs ?: 0 }
            .distinctBy { it.seriesId }
            .take(MAX_FOLLOWED)
            .map { it.seriesId!! to (it.seriesName ?: it.name) }
            .toList()

    /**
     * A watch group's next [count] parts of one of its titles ([k]), by that group's record: the
     * user's place in the group, never their own Watched marks.
     */
    fun groupNext(k: dev.nitrate.core.partners.KeepUp, groupId: String, count: Int): List<String> =
        k.orderIn(groupId).drop(k.nextIndexIn(groupId)).take(count)

    /** A part's size at [quality]: its download's when there is one, else an estimate. */
    fun estimate(item: MediaItem, quality: DownloadQuality, hevc: Boolean): Long {
        val runtime = item.runtimeMs?.takeIf { it > 0 } ?: EPISODE_MS
        val bitrate = quality.totalBitrate(hevc) ?: ORIGINAL_BPS
        return bitrate.toLong() * runtime / 8_000
    }

    private fun DownloadRecord.size(): Long = totalBytes ?: bytesDownloaded.takeIf { it > 0 } ?: estimate(item, quality, hevc)

    /** Watch state on this device not sent yet, or a part started and not finished: never let go of. */
    fun holding(r: DownloadRecord): Boolean =
        r.unsent ||
            (r.item.user.positionMs > 0 && !r.item.user.played) || (r.groupPositionMs > 0 && !r.groupPlayed) || r.listPositionMs > 0

    /** The source a kept download came from (older ones without a key: their show's). */
    fun keyOf(r: DownloadRecord): String? = r.keptFor ?: if (r.auto) r.item.seriesId?.let(::showKey) else null

    /**
     * Brings the kept downloads ([records], this user's) in line with [sources]:
     * - a kept download no source wants any more (watched, the show finished or dropped out, the
     *   source turned off) goes, unless it's [holding] something or its source keeps watched ones;
     * - each source's next parts not on the device yet are fetched, in turns (every source's first
     *   part, then every second…), chosen shows before followed ones, while they fit in
     *   [limitBytes] together with the kept downloads staying; a source stops at its first part that
     *   doesn't fit, so it never skips ahead.
     * Downloads the user made themselves and trip downloads are never touched, nor counted in the room.
     */
    fun plan(sources: List<KeepSource>, records: List<DownloadRecord>, limitBytes: Long): KeepPlan {
        val wantedIds = sources.flatMap { s -> s.wanted.map { it.id } }.toSet()
        val keepsWatched = sources.filter { !it.deleteWatched }.map { it.key }.toSet()
        val kept = records.filter { it.auto && it.tripId == null }
        val remove = kept.filter { r ->
            r.itemId !in wantedIds && !holding(r) && keyOf(r) !in keepsWatched
        }
        val staying = kept - remove.toSet()
        var used = staying.sumOf { it.size() }
        val have = records.map { it.itemId }.toMutableSet()

        val ordered = sources.sortedBy { if (it.chosen) 0 else 1 }
        val stopped = mutableSetOf<String>()
        val heldBack = mutableMapOf<String, Int>()
        val queue = mutableListOf<Pair<MediaItem, KeepSource>>()
        val longest = ordered.maxOfOrNull { it.wanted.size } ?: 0
        for (tier in listOf(true, false)) {
            for (i in 0 until longest) {
                for (s in ordered.filter { it.chosen == tier }) {
                    val item = s.wanted.getOrNull(i) ?: continue
                    if (item.id in have) continue
                    if (s.key in stopped) {
                        heldBack[s.key] = (heldBack[s.key] ?: 0) + 1
                        continue
                    }
                    val size = estimate(item, s.quality, s.hevc)
                    if (used + size > limitBytes) {
                        stopped += s.key
                        heldBack[s.key] = (heldBack[s.key] ?: 0) + 1
                        continue
                    }
                    used += size
                    have += item.id
                    queue += item to s
                }
            }
        }
        return KeepPlan(queue, remove, heldBack)
    }

    /** Bytes the kept downloads take now (what counts against the room). */
    fun used(records: List<DownloadRecord>): Long = records.filter { it.auto && it.tripId == null }.sumOf { it.size() }
}

/** Who a play of a download counts for, said where it starts (as online plays are). */
sealed interface PlayCounts {
    /** The user's own Watched and resume point. */
    data object Own : PlayCounts

    /** A watch group's record and resume point. */
    data class Group(val groupId: String) : PlayCounts

    /** A sitting of a playlist: the playlist's own record. */
    data class Playlist(val playlistId: String) : PlayCounts
}

/** One source the last refresh kept for: how many parts it wanted and how many didn't fit. */
data class KeptSource(val key: String, val kind: KeepKind, val name: String, val chosen: Boolean, val wanted: Int, val heldBack: Int)

/** What the last refresh of kept downloads found, and when. */
data class KeepStatus(val sources: List<KeptSource>, val atMs: Long) {
    val heldBack get() = sources.sumOf { it.heldBack }
}
