package dev.nitrate.core.episodes

import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionSection
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.episodes.EpisodeOrder.Scope
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.playback.PlayTargets

/** The playlist or collection something is played from. */
data class PlayedList(
    /** The playlist's or collection's own id: what "don't ask again" is kept under. */
    val id: String,
    val isPlaylist: Boolean,
    /** Its titles in the order the user sees them, each tagged so that playing it is a play from this list. */
    val entries: List<MediaItem>,
    /** Whether the list is itself one story (a franchise, a film series), its order the one to watch it in. */
    val isStory: Boolean = false,
) {
    /** Whether [item] is in it, on its own or as part of a whole show or season. */
    fun holds(item: MediaItem) = entries.any { it.id == item.id || it.id == item.seriesId || it.id == item.seasonId }
}

/** The user's lists, for [PreviousEpisodePlugin]. */
interface PlayedLists {
    /** The list [item] is played from ([MediaItem.playlistId], [MediaItem.collectionId]); null: none. */
    suspend fun listOf(item: MediaItem): PlayedList?

    /** Whether [itemId] was watched in any playlist (which leaves the user's own mark alone). */
    fun seen(itemId: String): Boolean
}

/**
 * What in a [list] is further on in its story than the user has watched, and what's safe instead. An
 * episode goes by its show; a film by the franchise or film series it's in (the Companion knows which
 * collections are those: "Christmas films" is no story). How far back to look is the user's [scope].
 * One is made for each question; what it reads is kept only that long.
 */
class AheadInList(
    private val server: MediaServer,
    private val lists: PlayedLists,
    private val list: PlayedList,
    private val scope: Scope,
    private val includeSpecials: Boolean,
) {
    private val shows = HashMap<String, List<MediaItem>>()
    private val marks = HashMap<String, UserState>()
    private var stories: List<List<MediaItem>>? = null

    /** The parts of [item]'s story to watch first, in order; empty: it's safe (nothing before it, or it's been watched already). */
    suspend fun before(item: MediaItem): List<MediaItem> = when (item.kind) {
        ItemKind.EPISODE -> item.seriesId?.let { beforeEpisode(item, episodesOf(it)) }.orEmpty()
        ItemKind.MOVIE -> beforeFilm(item)
        else -> emptyList()
    }

    /**
     * Something safe from the list to play in place of [item]: the part of its own story to watch next, else the
     * next title after it (and round to the start) not watched yet, else one watched already. Null: nothing in it is.
     */
    suspend fun insteadOf(item: MediaItem): MediaItem? {
        val own = earlierIn(item)
        val at = list.entries.indexOfFirst { it.id == item.id }
        val around = list.entries.drop(at + 1) + list.entries.take(at.coerceAtLeast(0))
        val others = around.filter { !it.isMissing && it.id != item.id && it.kind in PLAYED && it.id != item.seriesId }
        // Its own story's first, in the story's order.
        val ordered = others.filter { it.id in own }.sortedBy { own.indexOf(it.id) } + others.filter { it.id !in own }
        readMarks(ordered.filter { it.kind == ItemKind.MOVIE })
        var watched: MediaItem? = null
        var tried = 0
        for (e in ordered.distinctBy { it.id }) {
            // A whole show: its next episode, which is always safe.
            if (PlayTargets.needsEpisode(e)) {
                val next = PlayTargets.episodeFor(server, e) ?: continue
                val tagged = next.copy(playlistId = e.playlistId, collectionId = e.collectionId)
                if (!seen(tagged)) return tagged
                watched = watched ?: tagged
            } else if (seen(e)) watched = watched ?: e
            else if (before(e).isEmpty()) return e
            else if (++tried == MOST_TRIED) break
        }
        return watched
    }

    /** Everything before [item] in its story, in order, however far back is looked for unwatched parts. */
    private suspend fun earlierIn(item: MediaItem): List<String> = when (item.kind) {
        ItemKind.EPISODE -> item.seriesId?.let { s -> EpisodeOrder.viewingOrder(episodesOf(s).map { it.toRef() }).map { it.id } }.orEmpty()
        else -> storiesOf().firstOrNull { story -> story.any { it.id == item.id } }.orEmpty().map { it.id }
    }.takeWhile { it != item.id }

    /** Of [items], those safe to play now. */
    suspend fun safe(items: List<MediaItem>): List<MediaItem> {
        readMarks(items.filter { it.kind == ItemKind.MOVIE })
        return items.filter { before(it).isEmpty() }
    }

    private suspend fun seen(item: MediaItem): Boolean {
        if (lists.seen(item.id)) return true
        if (item.kind == ItemKind.EPISODE) return item.seriesId?.let { s -> episodesOf(s).firstOrNull { it.id == item.id } }?.user?.played ?: item.user.played
        readMarks(listOf(item))
        return (marks[item.id] ?: item.user).played
    }

    private suspend fun episodesOf(seriesId: String): List<MediaItem> = shows.getOrPut(seriesId) { server.allEpisodes(seriesId) }

    private fun beforeEpisode(item: MediaItem, episodes: List<MediaItem>): List<MediaItem> {
        val known = episodes.map { it.toRef().let { ref -> ref.copy(played = ref.played || lists.seen(ref.id)) } }
        if (known.firstOrNull { it.id == item.id }?.played == true) return emptyList()
        val byId = episodes.associateBy { it.id }
        return EpisodeOrder.check(known, item.id, scope, includeSpecials, detectGaps = false).unwatched.mapNotNull { byId[it.id] }
    }

    private suspend fun beforeFilm(item: MediaItem): List<MediaItem> {
        for (story in storiesOf()) {
            val at = story.indexOfFirst { it.id == item.id }
            if (at < 0) continue
            if (seen(item)) return emptyList()
            val earlier = story.take(at).let { if (scope == Scope.PREVIOUS) it.takeLast(1) else it }
            readMarks(earlier)
            val unwatched = earlier.filterNot { seen(it) }
            if (unwatched.isNotEmpty()) return unwatched
        }
        return emptyList()
    }

    private suspend fun storiesOf(): List<List<MediaItem>> = if (list.isStory) listOf(films(list.entries)) else sagas()

    /** The library's franchises and film series, the closest first; none without the Companion, which says which collections are. */
    private suspend fun sagas(): List<List<MediaItem>> = stories ?: run {
        val shelf = server.collectionShelf()
        val found: List<ShelfCollection> = if (shelf.detailed) shelf.collections.filter { isStory(it.section) } else emptyList()
        found.sortedWith(compareBy({ it.section != CollectionSection.SERIES }, { it.titles.size })).map { films(it.titles) }
    }.also { stories = it }

    private fun films(titles: List<MediaItem>) = titles.filter { it.kind == ItemKind.MOVIE && !it.isMissing }

    /** The user's marks as they are now (a list's contents can be kept from before the last film was watched). */
    private suspend fun readMarks(films: List<MediaItem>) {
        val unknown = films.map { it.id }.filter { it !in marks }
        if (unknown.isEmpty()) return
        val now = server.userStates(unknown)
        films.forEach { f -> if (f.id !in marks) marks[f.id] = now[f.id] ?: f.user }
    }

    companion object {
        private val PLAYED = setOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.SERIES, ItemKind.SEASON)

        /** This many titles ahead, and a long list isn't gone through any further for a safe one. */
        private const val MOST_TRIED = 40

        fun isStory(section: CollectionSection?) = section == CollectionSection.FRANCHISE || section == CollectionSection.SERIES
    }
}
