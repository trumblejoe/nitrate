package dev.raven.core.playlists

import dev.raven.core.model.MediaItem
import kotlinx.serialization.Serializable

/**
 * A playlist's own record, apart from the user's: which of its entries were watched in it, where each
 * one left off, and the last one played from it. Watching an episode on its own never touches it, and
 * watching from the playlist never touches the user's own Watched marks or resume points (a playlist
 * of 300 entries watched in its own order doesn't lose its place because the show was watched on its
 * own). Kept with the user's synced settings, one entry per playlist.
 */
@Serializable
data class PlaylistRecord(
    /** The playlist, its broadcast schedule, or a show watched again ([PlaylistRuns]): one person can watch each way at once. */
    val playlistId: String,
    val watched: Set<String> = emptySet(),
    /** Where each started entry left off (ms); an entry watched to the end has none. */
    val resume: Map<String, Long> = emptyMap(),
    /** The entry last played from the playlist (a rewatch: also moved by marking, [Rewatches.mark]), and when: where it carries on from. */
    val lastId: String? = null,
    val lastAtMs: Long = 0,
    /** The year its broadcast schedule starts in for the user ([BroadcastSchedule]); null: not followed any more, and always at their own pace. */
    val startYear: Int? = null,
) {
    fun watched(itemId: String) = itemId in watched
}

/**
 * The rules for a playlist's own record: laying it over the playlist's entries (so the playlist's
 * ordering rules, [PlaylistPlaces], read the playlist's progress, not the user's own), starting it
 * from the user's own progress once, and what a sitting in it changes.
 */
object PlaylistRecords {
    /** Watched to here (of its length) counts as watched, as Jellyfin's own default. */
    const val WATCHED_SHARE = 0.9

    /** Less than this in: not worth a resume point (as Jellyfin's own minimum). */
    const val MIN_RESUME_MS = 60_000L

    /**
     * [entries] as the playlist knows them: each one's watched mark, resume point and last-played
     * time from [record] in place of the user's own.
     */
    fun apply(entries: List<MediaItem>, record: PlaylistRecord): List<MediaItem> = entries.map { e ->
        e.copy(
            user = e.user.copy(
                played = e.id in record.watched,
                seen = e.user.seen || e.user.played,
                positionMs = record.resume[e.id] ?: 0,
                playedPercentage = null,
                lastPlayedMs = if (e.id == record.lastId) record.lastAtMs else null,
            ),
        )
    }

    /**
     * A sitting of [itemId] from the playlist stopped at [positionMs] of [runtimeMs] (null: not known)
     * at [atMs]: watched when it got to [WATCHED_SHARE] (or [ended]), else its resume point.
     */
    fun stopped(record: PlaylistRecord, itemId: String, positionMs: Long, runtimeMs: Long?, ended: Boolean, atMs: Long): PlaylistRecord {
        val done = ended || (runtimeMs != null && runtimeMs > 0 && positionMs >= runtimeMs * WATCHED_SHARE)
        return record.copy(
            watched = if (done) record.watched + itemId else record.watched,
            resume = if (done || positionMs < MIN_RESUME_MS) record.resume - itemId else record.resume + (itemId to positionMs),
            lastId = itemId,
            lastAtMs = atMs,
        )
    }

    /**
     * One record two devices each changed since [base] (null: it was new to both): what either watched or
     * unmarked, and each entry's resume point as the device that changed it has it; where both did, and for
     * where the playlist carries on from, the later sitting's.
     */
    fun merge(base: PlaylistRecord?, mine: PlaylistRecord, theirs: PlaylistRecord): PlaylistRecord {
        val was = base ?: PlaylistRecord(mine.playlistId)
        val later = if (mine.lastAtMs >= theirs.lastAtMs) mine else theirs
        val resume = (was.resume.keys + mine.resume.keys + theirs.resume.keys).mapNotNull { id ->
            val from = when (was.resume[id]) {
                theirs.resume[id] -> mine
                mine.resume[id] -> theirs
                else -> later
            }
            from.resume[id]?.let { id to it }
        }.toMap()
        return later.copy(
            watched = theirs.watched + (mine.watched - was.watched) - (was.watched - mine.watched),
            resume = resume,
            startYear = if (mine.startYear != was.startYear) mine.startYear else theirs.startYear,
        )
    }

    /**
     * Everything in [entries] up to and including [itemId] watched in the playlist (or, [watched]
     * false, from it on not); [itemId] may be a whole show or season put in the playlist.
     */
    fun markUpTo(record: PlaylistRecord, entries: List<MediaItem>, itemId: String, watched: Boolean): PlaylistRecord {
        fun inside(e: MediaItem) = e.id == itemId || e.seriesId == itemId || e.seasonId == itemId
        val first = entries.indexOfFirst(::inside)
        val last = entries.indexOfLast(::inside)
        if (first < 0) return record
        val chosen = (if (watched) entries.take(last + 1) else entries.drop(first)).map { it.id }.toSet()
        return record.copy(
            watched = if (watched) record.watched + chosen else record.watched - chosen,
            resume = record.resume - chosen,
        )
    }
}

/**
 * What Up Next says it follows: "NEXT IN KIDS BEDTIME · 9s" (a playlist sitting), "NEXT EPISODE · 9s"
 * (the show's order), "NEXT IN THE COLLECTION" (a film's collection, with no countdown).
 */
fun upNextHeading(secondsLeft: Int?, playlist: String?, next: MediaItem): dev.raven.core.words.Words {
    val what = when {
        playlist != null -> dev.raven.core.words.words("upnext_in_playlist", playlist)
        next.kind == dev.raven.core.model.ItemKind.EPISODE -> dev.raven.core.words.words("upnext_episode")
        else -> dev.raven.core.words.words("upnext_in_collection")
    }
    return if (secondsLeft == null) what else dev.raven.core.words.words("upnext_seconds", what, secondsLeft)
}
