package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem

/** Where the user is in a playlist. */
data class PlaylistStatus(val watched: Int, val total: Int, val next: MediaItem?, val resuming: Boolean) {
    val share: Float get() = if (total == 0) 0f else watched / total.toFloat()
    /** "34 of 52 watched". */
    val line: dev.nitrate.core.words.Words get() = if (total == 0) dev.nitrate.core.words.words("playlist_nothing_yet") else if (watched == total) dev.nitrate.core.words.plural("playlist_all_watched", total, total) else dev.nitrate.core.words.words("season_seen_of", watched, total)
}

/** A playlist page's entries, each with its place in the playlist: those [left] to watch, and those [watched], one line until opened. */
data class PlaylistFold(val left: List<IndexedValue<MediaItem>>, val watched: List<IndexedValue<MediaItem>>) {
    /** Opened, the page goes to the last one watched before [next], with the earlier ones above it. */
    fun openAt(next: Int?): Int? = (watched.lastOrNull { next == null || it.index < next } ?: watched.lastOrNull())?.index

    /** Whether the break after the entry at [anchor] shows under the folded line: the one just before what's next, or the one [now]. */
    fun showsBreak(anchor: Int, next: Int?, now: Boolean): Boolean = watched.any { it.index == anchor } && (now || next != null && anchor == next - 1)
}

/**
 * Video playlists played in their order: a playlist's order is the watch order the user curated
 * (often with a plugin that builds such playlists). Shows and seasons put in whole count as their
 * episodes. Where a playlist was left comes from its own record (`PlaylistRecords`), moved only by
 * its own sittings.
 */
object PlaylistPlaces {
    /** Shows put in a playlist whole: their episodes are fetched to stand in for them. */
    fun wholeShows(items: List<MediaItem>): List<String> = items.filter { it.kind == ItemKind.SERIES }.map { it.id }.distinct()

    /** Seasons put in a playlist whole: their episodes stand in for them too (keyed by season id). */
    fun wholeSeasons(items: List<MediaItem>): List<MediaItem> = items.filter { it.kind == ItemKind.SEASON }.distinctBy { it.id }

    /**
     * Everything to watch, in the playlist's order, from its [items]. A whole show or season is its
     * [episodes] (by its id): a show's in viewing order (specials where they aired, unplaced ones
     * left out: `UpNext.inOrder`), a season's as they come. Episodes not in the library are left
     * out; anything put in the playlist by hand stays.
     */
    fun entries(items: List<MediaItem>, episodes: Map<String, List<MediaItem>>): List<MediaItem> {
        return items.flatMap { t ->
            when (t.kind) {
                ItemKind.SERIES -> dev.nitrate.core.episodes.UpNext.inOrder(episodes[t.id].orEmpty())
                ItemKind.SEASON -> episodes[t.id].orEmpty().filterNot { it.isMissing }
                else -> listOf(t)
            }
        }
            .filter { it.kind == ItemKind.MOVIE || it.kind == ItemKind.EPISODE || it.kind == ItemKind.VIDEO }
            .distinctBy { it.id }
    }

    /**
     * How much is watched, and what's next: the one under way, else the first unwatched after the
     * furthest one watched, else the first unwatched at all.
     */
    fun progress(entries: List<MediaItem>): PlaylistStatus {
        val watched = entries.count { it.user.played }
        val resuming = entries.firstOrNull { !it.user.played && it.user.positionMs > 0 }
        val furthest = entries.indexOfLast { it.user.played }
        val next = resuming
            ?: entries.drop(furthest + 1).firstOrNull { !it.user.played }
            ?: entries.firstOrNull { !it.user.played }
        return PlaylistStatus(watched, entries.size, next, resuming != null)
    }

    /** The entry played most recently (Jellyfin's play dates, any app), or null when nothing in it has been. */
    fun lastPlayed(entries: List<MediaItem>): Int? =
        entries.withIndex().filter { it.value.user.lastPlayedMs != null }.maxByOrNull { it.value.user.lastPlayedMs!! }?.index

    /** When [entries] were last played from, if ever. */
    fun lastPlayedMs(entries: List<MediaItem>): Long? = lastPlayed(entries)?.let { entries[it].user.lastPlayedMs }

    /**
     * Whether [itemId] carries on from a playlist left at [place]: the place itself, the one before
     * (gone back), or up to [PLACE_AHEAD] past it, past any already watched since. Gives its index.
     */
    fun indexNearPlace(entries: List<MediaItem>, place: Int, itemId: String): Int? {
        if (place !in entries.indices) return null
        val at = entries.indexOfFirst { it.id == itemId }
        val watchedAfter = entries.drop(place + 1).indexOfFirst { !it.user.played }.let { if (it < 0) entries.size else it }
        return at.takeIf { it >= 0 && it in (place - 1)..(place + watchedAfter + PLACE_AHEAD) }
    }

    /** What to carry on with in a playlist left at [place]: that one if not finished, else the next unwatched after it. */
    fun continueFrom(entries: List<MediaItem>, place: Int): MediaItem? =
        if (place !in entries.indices) null else entries.drop(place).firstOrNull { !it.user.played }

    /**
     * Where [startedId] sits among [entries]: the entry itself, or for a whole show or season started
     * from a playlist page, its first unwatched episode (else its first). -1 when it isn't there.
     */
    fun placeIndex(entries: List<MediaItem>, startedId: String): Int {
        entries.indexOfFirst { it.id == startedId }.takeIf { it >= 0 }?.let { return it }
        fun inside(e: MediaItem) = e.seriesId == startedId || e.seasonId == startedId
        return entries.indexOfFirst { inside(it) && !it.user.played }.takeIf { it >= 0 } ?: entries.indexOfFirst(::inside)
    }

    /**
     * Where [itemId] sits on a playlist page listing [list] (the playlist's own entries; [entries] its
     * whole run, shows and seasons put in whole as their episodes): its own entry, or the show or season
     * entry holding it. -1 when it isn't there.
     */
    fun pageIndexOf(list: List<MediaItem>, entries: List<MediaItem>, itemId: String): Int {
        list.indexOfFirst { it.id == itemId }.takeIf { it >= 0 }?.let { return it }
        val e = entries.firstOrNull { it.id == itemId } ?: return -1
        return list.indexOfFirst { it.id == e.seriesId || it.id == e.seasonId }
    }

    /**
     * A playlist page's own entries ([list]) marked by the playlist's record (laid over [entries], its
     * whole run): a title as watched or part-watched in the playlist; a show or season put in whole as
     * watched once all its episodes are. Never the user's own marks.
     */
    fun asListed(list: List<MediaItem>, entries: List<MediaItem>): List<MediaItem> {
        val byId = entries.associateBy { it.id }
        return list.map { e ->
            byId[e.id]?.let { return@map e.copy(user = it.user) }
            val inside = entries.filter { it.seriesId == e.id || it.seasonId == e.id }
            if (inside.isEmpty()) e else e.copy(user = e.user.copy(played = inside.all { it.user.played }, positionMs = 0))
        }
    }

    /**
     * A playlist page's entries with what's watched folded into one line ([listed] by [asListed]), so the page
     * opens on what's next: the entry marked NEXT ([next]) always shows. Nothing is folded once all of it is watched.
     */
    fun fold(listed: List<MediaItem>, next: Int?): PlaylistFold {
        val all = listed.withIndex().toList()
        val left = all.filter { !it.value.user.played || it.index == next }
        return if (left.isEmpty() || left.size == all.size) PlaylistFold(all, emptyList()) else PlaylistFold(left, all - left.toSet())
    }

    /** Whether anything in [entries] was watched, part-watched or played from the playlist: there's something to reset. */
    fun started(entries: List<MediaItem>): Boolean =
        entries.any { it.user.played || it.user.positionMs > 0 || it.user.lastPlayedMs != null }

    /** The entry a playlist page marks NEXT: carrying on from where it was left, else the progress's next. */
    fun nextUp(entries: List<MediaItem>): MediaItem? =
        lastPlayed(entries)?.let { continueFrom(entries, it) } ?: progress(entries).next

    const val PLACE_AHEAD = 3

    /** A playlist counts as being watched through when something in it was played within this long. */
    const val ACTIVE_MS = 60L * 86_400_000L
}
