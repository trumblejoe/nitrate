package dev.raven.core.playlists

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/**
 * A set of titles one person watches at one time or with someone at home ("Saturday morning cartoons",
 * "With Daughter"): private to their account, on all their devices. Each title keeps its own place on each
 * list ([PlaylistRuns.listed]'s record), so one show can be at different episodes on two of them, and
 * nothing watched from a list touches the user's own Watched marks or resume points.
 */
@Serializable
data class Watchlist(val id: String, val name: String, val titles: List<WatchlistTitle> = emptyList(), val createdAtMs: Long = 0) {
    fun holds(titleId: String?): Boolean = titleId != null && titles.any { it.id == titleId }

    /** What the user's place in [title] on this list is kept under. */
    fun run(title: WatchlistTitle): String = PlaylistRuns.listed(title.id, title.kind, id)
}

/** A show, film, playlist or collection on a [Watchlist]. */
@Serializable
data class WatchlistTitle(val id: String, val kind: ItemKind, val name: String, val addedAtMs: Long = 0)

/** Where a title begins on a watchlist, when the user has already started it on their own. */
enum class WatchlistStart {
    BEGINNING,
    /** Where the user's own watching has got to, resume point included. */
    MY_PLACE,
    CHOOSE;

    /** What the choice is called for a [kind]. */
    fun label(kind: ItemKind): Words = when (this) {
        BEGINNING -> words("watchlist_start_beginning")
        MY_PLACE -> words("watchlist_start_my_place")
        CHOOSE -> if (kind == ItemKind.SERIES) words("watchlist_start_choose") else words("watchlist_start_choose_title")
    }
}

/** The words of the watchlists' screens, the same in every app. */
object WatchlistWords {
    val watchlists = words("watchlist_heading")
    val about = words("watchlist_about")
    val short = words("watchlist_short")
    val none = words("watchlist_none")
    val empty = words("watchlist_empty")
    val add = words("watchlist_add")
    val new = words("watchlist_new")
    val name = words("watchlist_name")
    val create = words("watchlist_create")
    val rename = words("watchlist_rename")
    val save = words("watchlist_save")
    val delete = words("watchlist_delete")
    val remove = words("watchlist_remove")
    val again = words("watchlist_again")
    val play = words("watchlist_play")
    val open = words("watchlist_open")
    val cancel = words("watchlist_cancel")
    val close = words("watchlist_close")
    val loading = words("watchlist_loading")
    val back = words("watchlist_back")

    fun whereOn(list: String): Words = words("watchlist_where", list)
    fun added(title: String, list: String): Words = words("watchlist_added", title, list)
    fun removed(title: String, list: String): Words = words("watchlist_removed", title, list)
    fun on(list: String): Words = words("watchlist_on", list)
    fun askDelete(list: String): Words = words("watchlist_ask_delete", list)
    val deleteAbout = words("watchlist_delete_about")
    val removeAbout = words("watchlist_remove_about")
    fun count(titles: Int): Words = if (titles == 0) words("watchlist_no_titles") else dev.raven.core.words.plural("watchlist_titles", titles, titles)
}

object Watchlists {
    /** The Companion keeps watchlist titles' records (they're then moved on by the server). */
    const val FEATURE = "watchlists"

    const val MAX_NAME = 40

    private const val ID_LETTERS = "abcdefghijklmnopqrstuvwxyz0123456789"

    /** A new list's id: letters and digits alone, as the Companion takes. */
    fun newId(random: kotlin.random.Random = kotlin.random.Random): String = (1..12).map { ID_LETTERS[random.nextInt(ID_LETTERS.length)] }.joinToString("")

    /** [name] as it's kept; null: nothing to call a list by. */
    fun named(name: String): String? = name.trim().take(MAX_NAME).trim().ifEmpty { null }

    /** What goes on a list from [item]'s page: the show for a season or an episode, else the title itself; null where it can't. */
    fun titleOf(item: MediaItem, atMs: Long = 0): WatchlistTitle? = when (item.kind) {
        ItemKind.SERIES, ItemKind.MOVIE, ItemKind.PLAYLIST, ItemKind.BOX_SET -> WatchlistTitle(PlaylistRuns.playlist(item.id), item.kind, item.name, atMs)
        ItemKind.SEASON, ItemKind.EPISODE -> item.seriesId?.let { WatchlistTitle(it, ItemKind.SERIES, item.seriesName.orEmpty(), atMs) }
        else -> null
    }

    /** [title] on [list], at its end; as it is when it's there already. */
    fun added(list: Watchlist, title: WatchlistTitle): Watchlist = if (list.holds(title.id)) list else list.copy(titles = list.titles + title)

    fun removed(list: Watchlist, titleId: String): Watchlist = list.copy(titles = list.titles.filterNot { it.id == titleId })

    /** The [lists] that hold [item]'s title, each with what its place there is kept under. */
    fun holding(lists: List<Watchlist>, item: MediaItem): List<Pair<Watchlist, String>> {
        val title = titleOf(item)?.id ?: return emptyList()
        return lists.mapNotNull { l -> l.titles.firstOrNull { it.id == title }?.let { l to l.run(it) } }
    }

    /** What "Choose an episode" offers: the seasons first where there are several (their name, and what's in each), else everything as one. */
    fun parts(entries: List<MediaItem>): List<Pair<Words?, List<MediaItem>>> {
        val seasons = entries.groupBy { it.seasonNumber }
        if (entries.any { it.kind != ItemKind.EPISODE } || entries.distinctBy { it.seriesId }.size > 1 || seasons.size < 2) return listOf(null to entries)
        return seasons.entries.sortedBy { it.key ?: Int.MAX_VALUE }.map { (n, list) -> (if (n == null) words("watchlist_other_episodes") else words("watchlist_season", n)) to list }
    }

    /**
     * Whether adding a title asks where it starts: the user is part way through it on their own ([entries], in
     * order, with their own marks). Nothing seen, or all of it: it starts at the beginning.
     */
    fun asksWhere(entries: List<MediaItem>): Boolean = PlaylistPlaces.progress(entries).let { it.next != null && (it.watched > 0 || it.resuming) }

    /**
     * What a title's place on a list ([run]) begins as: at [fromId] of its [entries] (null: the first), what's before
     * it counting as watched there; [resumeMs]: that one's own resume point, when it carries on from the user's.
     */
    fun start(run: String, entries: List<MediaItem>, fromId: String?, atMs: Long, resumeMs: Long = 0): PlaylistRecord {
        val at = if (fromId == null) 0 else entries.indexOfFirst { it.id == fromId || it.seasonId == fromId }.coerceAtLeast(0)
        val first = entries.getOrNull(at)
        return PlaylistRecord(
            run, watched = entries.take(at).map { it.id }.toSet(), lastId = first?.id, lastAtMs = atMs,
            resume = if (first != null && resumeMs > 0) mapOf(first.id to resumeMs) else emptyMap(),
        )
    }

    /**
     * What comes next in a list's title ([entries] in its order, by its record): where it was left if that isn't watched,
     * else the first after it that isn't, else one passed over earlier; null: all of it is watched.
     */
    fun next(record: PlaylistRecord, entries: List<MediaItem>): MediaItem? =
        Rewatches.next(record, entries) ?: entries.firstOrNull { it.id !in record.watched }

    /** Where the user is in a list's title, in a few words; [entries] by its record. */
    fun place(record: PlaylistRecord, entries: List<MediaItem>): Words {
        val next = next(record, entries) ?: return if (entries.isEmpty()) words("playlist_nothing_yet") else words("watchlist_finished")
        return when {
            !PlaylistRuns.isTitle(record.playlistId) -> words("watchlist_place_of", entries.indexOfFirst { it.id == next.id } + 1, entries.size)
            next.kind == ItemKind.EPISODE && next.seasonNumber != null && next.indexNumber != null -> words("watchlist_place_episode", next.seasonNumber, next.indexNumber)
            next.kind == ItemKind.EPISODE -> Words.plain(next.name)
            next.user.positionMs > 0 -> words("watchlist_place_part_way")
            else -> words("watchlist_place_start")
        }
    }
}
