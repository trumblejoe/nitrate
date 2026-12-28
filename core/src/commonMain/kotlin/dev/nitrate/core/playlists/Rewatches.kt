package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * Watching a show again without losing the user's own Watched marks: a rewatch is a [PlaylistRecord] of
 * its own ([PlaylistRuns.rewatch]) laid over the show's episodes, moved on by what's played from it and by
 * what's marked on the page while it shows the rewatch. One a show; there is one while its record is kept.
 *
 * It carries on from its place ([PlaylistRecord.lastId]): that episode if it isn't watched, else the next
 * unwatched one after it. So playing one out of turn, or marking a season watched, carries on from there,
 * and marking an episode unwatched brings the rewatch back to it.
 */
object Rewatches {
    /** The Companion keeps rewatches (its records are then moved on by the server). */
    const val FEATURE = "rewatches"

    /**
     * A rewatch of [showId] ([episodes]: in watch order) beginning with [fromId] (an episode, or a season's id;
     * null: the first): what comes before it counts as watched. Null when there is nothing to watch.
     */
    fun start(showId: String, episodes: List<MediaItem>, fromId: String?, atMs: Long): PlaylistRecord? {
        val at = if (fromId == null) 0 else episodes.indexOfFirst { it.inside(fromId) }
        val first = episodes.getOrNull(at) ?: return null
        return PlaylistRecord(PlaylistRuns.rewatch(showId), watched = episodes.take(at).map { it.id }.toSet(), lastId = first.id, lastAtMs = atMs)
    }

    /** What comes next in the rewatch ([episodes] in watch order, by its record or not); null: it's over. */
    fun next(record: PlaylistRecord, episodes: List<MediaItem>): MediaItem? {
        val from = episodes.indexOfFirst { it.id == record.lastId }.coerceAtLeast(0)
        return episodes.drop(from).firstOrNull { it.id !in record.watched }
    }

    /** Whether the rewatch has come to its end (never said of a show whose [episodes] couldn't be read). */
    fun over(record: PlaylistRecord, episodes: List<MediaItem>): Boolean = episodes.isNotEmpty() && next(record, episodes) == null

    /**
     * [ids] (episodes of the show, [episodes] in watch order) marked [watched] in the rewatch, or not. Watched
     * further on than its place, it carries on after them; unwatched, it comes back to the first of them.
     */
    fun mark(record: PlaylistRecord, episodes: List<MediaItem>, ids: Set<String>, watched: Boolean, atMs: Long): PlaylistRecord {
        val order = episodes.map { it.id }
        val place = order.indexOf(record.lastId)
        val marked = order.indices.filter { order[it] in ids }
        val now = when {
            marked.isEmpty() -> place
            watched -> maxOf(place, marked.last())
            else -> marked.first()
        }
        return record.copy(
            watched = if (watched) record.watched + ids else record.watched - ids,
            resume = record.resume - ids,
            lastId = order.getOrNull(now) ?: record.lastId,
            lastAtMs = atMs,
        )
    }

    /** Whether [item] is, or belongs to, the show rewatch [run] is of. */
    fun holds(run: String, item: MediaItem): Boolean = PlaylistRuns.playlist(run).let { it == item.id || it == item.seriesId }

    /** Whether the user has watched all of show [show] ([episodes]: in watch order), so its page offers a rewatch in plain sight. */
    fun finished(show: MediaItem, episodes: List<MediaItem>): Boolean =
        show.kind == ItemKind.SERIES && (show.user.played || episodes.isNotEmpty() && episodes.all { it.user.played })

    /**
     * What More offers about watching again on the page of [item] (on a season's page its show, with that [season]
     * and its [episodes]; on a show's its [episodes]): [underWay] once there is a rewatch. Easy mode ([easy]) only starts one.
     */
    fun choices(item: MediaItem, season: MediaItem?, episodes: List<MediaItem>, underWay: Boolean, easy: Boolean): List<RewatchChoice> {
        fun seen(e: MediaItem) = e.user.played || e.user.seen
        return when {
            season == null && item.kind == ItemKind.SERIES ->
                if (underWay) listOf(RewatchChoice.AGAIN).filterNot { easy } else listOf(RewatchChoice.START).filter { seen(item) || episodes.any(::seen) }
            easy -> emptyList()
            season != null -> listOf(RewatchChoice.FROM_HERE).filter { underWay || episodes.any(::seen) }
            item.kind == ItemKind.EPISODE && item.seriesId != null -> listOf(RewatchChoice.FROM_HERE).filter { underWay || seen(item) }
            else -> emptyList()
        }
    }

    private fun MediaItem.inside(id: String) = this.id == id || seasonId == id
}

/** What can be done about a rewatch, from a page's More or beside its viewing pill. */
enum class RewatchChoice(val label: Words) {
    START(words("rewatch_start")),
    AGAIN(words("rewatch_again")),
    FROM_HERE(words("rewatch_from_here")),
    STOP(words("rewatch_stop"));

    /** What is asked first (its heading, and what it does); null: nothing is lost by it. */
    fun asks(underWay: Boolean): Pair<Words, Words>? = when (this) {
        START -> null
        AGAIN -> words("rewatch_again_title") to words("rewatch_again_text")
        FROM_HERE -> if (underWay) words("rewatch_from_here_title") to words("rewatch_from_here_text") else null
        STOP -> words("rewatch_stop_title") to words("rewatch_stop_text")
    }
}
