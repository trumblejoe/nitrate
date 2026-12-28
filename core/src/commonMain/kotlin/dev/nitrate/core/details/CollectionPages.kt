package dev.nitrate.core.details

import dev.nitrate.core.collections.CollectionDetail
import dev.nitrate.core.collections.CollectionFacts
import dev.nitrate.core.collections.CollectionsView
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playlists.PlaylistPlaces
import dev.nitrate.core.playlists.PlaylistStatus
import dev.nitrate.core.words.Words

/**
 * A collection's own page (both apps), shaped like a playlist's: its titles in release order, how
 * many are watched, and what Continue carries on with. A show in a collection counts as watched
 * once all of it is; playing it plays its next episode (`PlayTargets`).
 */
object CollectionPages {
    /** The collection's titles in release order (premiere date, then year, then name), as the player's Next in collection goes. */
    fun inOrder(contents: List<MediaItem>): List<MediaItem> =
        contents.sortedWith(compareBy<MediaItem>({ it.premiereDateMs ?: Long.MAX_VALUE }, { it.productionYear ?: Int.MAX_VALUE }, { it.sortName ?: it.name }))

    /**
     * How many are watched and what's next: the one under way (a film part way, a show some of which is
     * watched; of several, the last played), else the first unwatched after the furthest watched.
     */
    fun status(ordered: List<MediaItem>): PlaylistStatus {
        val here = ordered.filterNot { it.isMissing }
        val status = PlaylistPlaces.progress(here)
        val current = here.filter(::underWay).maxByOrNull { it.user.lastPlayedMs ?: 0 } ?: return status
        return status.copy(next = current, resuming = true)
    }

    private fun underWay(t: MediaItem): Boolean = !t.user.played && (
        t.user.positionMs > 0 || t.kind == ItemKind.SERIES && ((t.user.playedPercentage ?: 0.0) > 0.0 || t.user.lastPlayedMs != null))

    /** Whether Continue is worth offering: something is next, and it isn't simply the first title not yet started. */
    fun canContinue(ordered: List<MediaItem>, status: PlaylistStatus): Boolean {
        val next = status.next ?: return false
        return status.resuming || next.id != ordered.firstOrNull { !it.isMissing }?.id
    }

    /** What Shuffle plays: the titles that play on their own (a show stays out of a shuffled queue). */
    fun shuffleable(ordered: List<MediaItem>): List<MediaItem> = ordered.filter { it.isPlayable }

    /**
     * The page as the user has it: [contents] (what Jellyfin says is in it) with what the Companion adds,
     * in the order chosen for it, only one of its film series ([part]) or one kind of title when that's
     * asked for, and the missing ones while they're shown. How far through, Continue and Shuffle go by
     * what's shown.
     */
    fun view(collectionId: String, contents: List<MediaItem>, detail: CollectionDetail?, settings: CollectionsView, part: String? = null, kind: ItemKind? = null): CollectionPageView {
        val all = inOrder(contents + if (settings.showMissing) detail?.missing.orEmpty() else emptyList())
        val order = detail?.orders?.firstOrNull { it.name == settings.orders[collectionId] }
        // What the order leaves out comes after it, as released.
        val places = order?.titles?.withIndex()?.associate { it.value to it.index }
        val ordered = if (places == null) all else all.sortedBy { places[it.id] ?: Int.MAX_VALUE }
        val series = detail?.parts?.firstOrNull { it.name == part }?.titles?.toSet()
        val shown = ordered.filter { (series == null || it.id in series) && (kind == null || it.kind == kind) }.ifEmpty { ordered }
        val status = status(shown)
        val ids = contents.map { it.id }.toSet()
        return CollectionPageView(
            shown, status, canContinue(shown, status), order?.name,
            orders = detail?.orders.orEmpty().map { it.name },
            // One that is the whole collection isn't a choice.
            parts = detail?.parts.orEmpty().map { p -> p.name to p.titles.count { it in ids } }.filter { it.second in 1 until contents.size },
            kinds = contents.map { it.kind }.filter { it == ItemKind.MOVIE || it == ItemKind.SERIES }.distinct().size > 1,
            missing = detail?.missing.orEmpty().size,
        )
    }
}

/** A collection's page as it's shown (`CollectionPages.view`). */
data class CollectionPageView(
    val titles: List<MediaItem>,
    val status: PlaylistStatus,
    val canContinue: Boolean,
    /** The order chosen; null: as released. */
    val order: String?,
    val orders: List<String>,
    /** The film series inside, each with how many of its titles the library has. */
    val parts: List<Pair<String, Int>>,
    /** Whether it holds both films and shows. */
    val kinds: Boolean,
    /** How many of its titles the library doesn't have. */
    val missing: Int,
) {
    /** "10 films · 4 shows · 1977–2023". */
    val facts: Words? get() = CollectionFacts.line(titles)
    /**
     * How many titles at the start are behind the user (watched, or not in the library), for a list to
     * fold away so it opens near what's next; the last of them stays in sight. 0: too few to fold.
     */
    val behind: Int get() = if (!canContinue) 0 else (titles.takeWhile { it.user.played || it.isMissing }.size - 1).takeIf { it >= FOLD } ?: 0
    val first: MediaItem? get() = titles.firstOrNull { !it.isMissing }

    /** Whether there's anything to choose: an order, a film series, films or shows, the missing. */
    val hasChoices: Boolean get() = orders.isNotEmpty() || parts.isNotEmpty() || kinds || missing > 0

    companion object {
        private const val FOLD = 3
    }
}
