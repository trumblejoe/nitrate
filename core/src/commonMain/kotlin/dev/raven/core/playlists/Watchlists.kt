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
data class Watchlist(
    val id: String,
    val name: String,
    val titles: List<WatchlistTitle> = emptyList(),
    val createdAtMs: Long = 0,
    /** Where it stands among the user's lists once they've put them in an order ([Watchlists.ordered]); null: after those, the oldest first. */
    val position: Int? = null,
) {
    fun holds(titleId: String?): Boolean = titleId != null && titles.any { it.id == titleId }

    /** What the user's place in [title] on this list is kept under. */
    fun run(title: WatchlistTitle): String = PlaylistRuns.listed(title.id, title.kind, id)
}

/** A show, film, playlist or collection on a [Watchlist]. */
@Serializable
data class WatchlistTitle(
    val id: String,
    val kind: ItemKind,
    val name: String,
    val addedAtMs: Long = 0,
    /**
     * Moved here from Individual: out of the user's own Continue Watching and Next Up while it's on a list, and when
     * they had last watched it on their own (0: never). Watched on their own after that, it's back ([Watchlists.returned]). Null: only added.
     */
    val awayMs: Long? = null,
)

/** What taking one place in a title over another changes: how many of its episodes or titles become [watched] and [unwatched], and whether where one resumes does. */
data class PlaceChanges(val watched: Int, val unwatched: Int, val resume: Boolean) {
    val none: Boolean get() = watched == 0 && unwatched == 0 && !resume
}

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

/** What a list's name above Continue Watching and Next Up offers, held, in this order ([Watchlists.nameActions]). */
enum class WatchlistNameAction(val label: Words) {
    OPEN(words("watchlist_open_list")),
    ADD_TITLES(words("watchlist_add_titles")),
    REORDER(words("watchlist_reorder")),
    RENAME(words("watchlist_rename")),
    NEW(words("watchlist_new")),
    CUSTOMIZE(words("watchlist_customize")),
    DELETE(words("watchlist_delete")),
}

/** What a title's page or card can do with the watchlists, in this order. */
enum class WatchlistAction { ADD, MOVE, REMOVE }

/** A title as a page or a card shows it: on list [listId], else ([own]) as the user's own; neither: in a group or a rewatch. */
data class ShownTitle(val title: WatchlistTitle, val listId: String?, val own: Boolean = listId == null) {
    /** What's offered for it: a collection has no place of the user's own, so it only moves between lists. */
    val actions: List<WatchlistAction> get() = listOfNotNull(
        WatchlistAction.ADD,
        WatchlistAction.MOVE.takeIf { listId != null || own && title.kind != ItemKind.BOX_SET },
        WatchlistAction.REMOVE.takeIf { listId != null },
    )

    fun label(action: WatchlistAction): Words = when (action) {
        WatchlistAction.ADD -> WatchlistWords.add
        WatchlistAction.MOVE -> WatchlistWords.move(listId != null)
        WatchlistAction.REMOVE -> WatchlistWords.remove
    }
}

/** A held card of Continue Watching and Next Up: its [title], what the watchlists offer for it ([shown]; null: nothing, a group's or a rewatch's) and its [page]. */
data class HeldCard(val title: WatchlistTitle, val shown: ShownTitle?, val page: MediaItem) {
    /** Whose Manage is offered, to those who may; null: a playlist, which has none. */
    val managed: String? get() = title.id.takeIf { title.kind != ItemKind.PLAYLIST }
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
    val addTitles = words("watchlist_add_titles")
    fun addTitlesTo(list: String): Words = words("watchlist_add_titles_to", list)
    val addPicked = words("watchlist_add_picked")
    val reorder = words("watchlist_reorder")
    val reorderAbout = words("watchlist_reorder_about")
    fun moveUp(list: String): Words = words("watchlist_move_up", list)
    fun moveDown(list: String): Words = words("watchlist_move_down", list)

    fun whereOn(list: String): Words = words("watchlist_where", list)
    fun added(title: String, list: String): Words = words("watchlist_added", title, list)
    fun removed(title: String, list: String): Words = words("watchlist_removed", title, list)
    fun on(list: String): Words = words("watchlist_on", list)
    fun askDelete(list: String): Words = words("watchlist_ask_delete", list)
    val deleteAbout = words("watchlist_delete_about")
    fun askRemove(title: String, list: String): Words = words("watchlist_ask_remove", title, list)
    val removeAbout = words("watchlist_remove_about")
    /** More's and a held card's entry for moving a title: off Individual, or off the list it's shown in. */
    fun move(fromList: Boolean): Words = if (fromList) words("watchlist_move_on") else words("watchlist_move")
    val customize = words("watchlist_customize")
    val goToTitle = words("watchlist_go_to_title")
    val manage = words("watchlist_manage")
    val individual = dev.raven.core.partners.Viewing.INDIVIDUAL
    val individualAbout = words("watchlist_individual_about")
    fun movedTo(title: String, to: Any): Words = words("watchlist_moved", title, to)
    fun which(to: Any): Words = words("watchlist_which", to)
    fun previous(place: Words): Words = words("watchlist_previous", place)
    fun newPlace(place: Words): Words = words("watchlist_new_place", place)
    val marksStay = words("watchlist_marks_stay")

    /** What taking the list's place over does to the user's own marks. */
    fun changes(c: PlaceChanges, kind: ItemKind): Words {
        val episodes = kind == ItemKind.SERIES
        val on = if (c.watched == 0) null else if (episodes) dev.raven.core.words.plural("watchlist_marks_episodes", c.watched, c.watched) else dev.raven.core.words.plural("watchlist_marks_titles", c.watched, c.watched)
        val off = if (c.unwatched == 0) null else if (episodes) dev.raven.core.words.plural("watchlist_unmarks_episodes", c.unwatched, c.unwatched) else dev.raven.core.words.plural("watchlist_unmarks_titles", c.unwatched, c.unwatched)
        return if (on != null && off != null) words("watchlist_marks_both", on, off) else on ?: off ?: words("watchlist_changes_resume")
    }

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

    /** [item]'s title as its page shows it: viewed as [apart] (a list's run, or a rewatch's), in a group ([inGroup]), or as the user's own. */
    fun shownOn(item: MediaItem, apart: String?, inGroup: Boolean): ShownTitle? =
        titleOf(item)?.let { ShownTitle(it, PlaylistRuns.listOf(apart), own = apart == null && !inGroup) }

    /** What the [card] of a Continue Watching and Next Up row stands for; null: a group's, a rewatch's or a schedule's, which don't move. */
    fun shownOn(card: MediaItem, lists: List<Watchlist>): ShownTitle? {
        val run = card.playlistId.takeIf { card.playlistCard }
        if (card.watchGroupId != null) return null
        if (run == null) return titleOf(card)?.let { ShownTitle(it, null) }
        val id = PlaylistRuns.listOf(run)
        if (id != null) return lists.firstOrNull { it.id == id }?.titles?.firstOrNull { it.id == PlaylistRuns.playlist(run) }?.let { ShownTitle(it, id) }
        return if (PlaylistRuns.playlist(run) != run) null else ShownTitle(WatchlistTitle(run, ItemKind.PLAYLIST, card.playlistName.orEmpty()), null)
    }

    /** What holding [card] offers: its title's own page (a show's for an episode), viewed as the card is, with [shownOn]'s choices; null: it has no title. */
    fun heldOn(card: MediaItem, lists: List<Watchlist>): HeldCard? {
        val shown = shownOn(card, lists)
        val run = card.playlistId
        val title = shown?.title
            ?: (if (card.opensPlaylist && run != null) WatchlistTitle(PlaylistRuns.playlist(run), ItemKind.PLAYLIST, card.playlistName.orEmpty()) else titleOf(card))
            ?: return null
        val page = if (card.opensPlaylist || title.id == card.id) card
            else MediaItem(title.id, title.name, title.kind, playlistId = run?.takeIf(PlaylistRuns::isApart), watchGroupId = card.watchGroupId)
        return HeldCard(title, shown, page)
    }

    /** [title] on [list], at its end; there already, only its time is new (started again: not watched from the list since). */
    fun added(list: Watchlist, title: WatchlistTitle): Watchlist =
        if (!list.holds(title.id)) list.copy(titles = list.titles + title)
        else list.copy(titles = list.titles.map { if (it.id == title.id) it.copy(addedAtMs = title.addedAtMs) else it })

    /**
     * [cards] of one list as Home has them, each with its title and its place there: as Individual's are, those part way
     * ([started]) first, then what's next, each the last watched first; then those not watched from the list yet, in the
     * order they were added. One moved here part way is among the first, by when it was watched before; adding, moving or
     * starting one again isn't watching it, though its place has a time from then.
     */
    fun <T> inOrder(cards: List<T>, started: (T) -> Boolean, title: (T) -> WatchlistTitle, place: (T) -> PlaylistRecord): List<T> {
        val (partWay, rest) = cards.partition(started)
        val (watched, waiting) = rest.partition { place(it).lastAtMs > title(it).addedAtMs }
        return partWay.sortedByDescending { place(it).lastAtMs } + watched.sortedByDescending { place(it).lastAtMs } + waiting.sortedBy { title(it).addedAtMs }
    }

    // ---- The lists themselves: their order, and what a name offers ----

    /** [lists] as every screen has them: in the user's own order, then those not put in it yet, the oldest first. */
    fun ordered(lists: List<Watchlist>): List<Watchlist> = lists.sortedWith(compareBy({ it.position ?: Int.MAX_VALUE }, { it.createdAtMs }, { it.id }))

    /** List [id] [by] places down (up: negative) among [lists]: all of them, each with its place. */
    fun moved(lists: List<Watchlist>, id: String, by: Int): List<Watchlist> {
        val now = ordered(lists).toMutableList()
        val at = now.indexOfFirst { it.id == id }
        if (at < 0) return now
        val list = now.removeAt(at)
        now.add((at + by).coerceIn(0, now.size), list)
        return now.mapIndexed { i, l -> l.copy(position = i) }
    }

    /** What holding a name offers: a list's ([ofList]) or Individual's, with [lists] lists in all; [customize]: the row can be customized from there. */
    fun nameActions(ofList: Boolean, lists: Int, customize: Boolean): List<WatchlistNameAction> = WatchlistNameAction.entries.filter {
        when (it) {
            WatchlistNameAction.NEW -> true
            WatchlistNameAction.CUSTOMIZE -> customize
            WatchlistNameAction.REORDER -> ofList && lists > 1
            else -> ofList
        }
    }

    fun removed(list: Watchlist, titleId: String): Watchlist = list.copy(titles = list.titles.filterNot { it.id == titleId })

    // ---- Moving a title: from Individual to a list, between lists, and back ----

    /** The titles out of the user's own Continue Watching and Next Up, by id: when each was last watched on their own as it was moved. */
    fun away(lists: List<Watchlist>): Map<String, Long> =
        lists.flatMap { it.titles }.filter { it.awayMs != null }.groupBy({ it.id }, { it.awayMs!! }).mapValues { it.value.max() }

    /** [items] of the user's own row without the titles that are [away]; what stands for a list, a rewatch, a schedule or a group stays. */
    fun withoutAway(items: List<MediaItem>, away: Set<String>): List<MediaItem> = if (away.isEmpty()) items else items.filterNot { i ->
        when {
            i.watchGroupId != null -> false
            i.playlistCard -> i.playlistId in away
            else -> i.id in away || i.seriesId in away
        }
    }

    /** Whether a title moved with [awayMs] is the user's own again: they've watched it on their own since ([lastMs]). */
    fun returned(awayMs: Long, lastMs: Long?): Boolean = lastMs != null && lastMs > awayMs + 1_000

    /** [titleId] taken off [from] among [lists]: what's to be saved. Still on another, it stays out of Individual; off the last, it's back there. */
    fun takenOff(lists: List<Watchlist>, from: String, titleId: String): List<Watchlist> {
        val list = lists.firstOrNull { it.id == from && it.holds(titleId) } ?: return emptyList()
        val away = list.titles.first { it.id == titleId }.awayMs
        val heir = if (away == null) null else lists.firstOrNull { it.id != from && it.holds(titleId) }?.takeIf { titleId !in away(lists.filterNot { l -> l.id == from }) }
        return listOfNotNull(heir?.let { away(it, titleId, away) }, removed(list, titleId))
    }

    /** [list] with [titleId] out of Individual since [awayMs]; null: no longer. */
    fun away(list: Watchlist, titleId: String, awayMs: Long?): Watchlist = list.copy(titles = list.titles.map { if (it.id == titleId) it.copy(awayMs = awayMs) else it })

    /** The user's own progress in a title ([entries], in order, with their own marks) as a place in [run], just as it is. */
    fun ownPlace(run: String, entries: List<MediaItem>, atMs: Long): PlaylistRecord = PlaylistRecord(
        run, watched = entries.filter { it.user.played }.map { it.id }.toSet(),
        resume = entries.filter { !it.user.played && it.user.positionMs > 0 }.associate { it.id to it.user.positionMs },
        lastId = PlaylistPlaces.nextUp(entries)?.id ?: entries.lastOrNull { it.user.played }?.id, lastAtMs = atMs,
    )

    /** What [to] in place of [from] changes in [entries]. */
    fun changes(entries: List<MediaItem>, from: PlaylistRecord, to: PlaylistRecord): PlaceChanges = PlaceChanges(
        watched = entries.count { it.id in to.watched && it.id !in from.watched },
        unwatched = entries.count { it.id in from.watched && it.id !in to.watched },
        resume = entries.any { changed(it, from, to) && (it.id in from.watched) == (it.id in to.watched) },
    )

    private fun PlaylistRecord.resumeAt(id: String) = if (id in watched) 0L else resume[id] ?: 0L

    /** Whether [entry] is marked or resumed differently in [to] than in [from] (a second or so apart is the same). */
    fun changed(entry: MediaItem, from: PlaylistRecord, to: PlaylistRecord): Boolean =
        (entry.id in from.watched) != (entry.id in to.watched) || kotlin.math.abs(from.resumeAt(entry.id) - to.resumeAt(entry.id)) > 2_000

    /** [place], with how far into it where that says more. */
    fun placeIn(record: PlaylistRecord, entries: List<MediaItem>): Words {
        val into = next(record, entries)?.let { record.resumeAt(it.id) } ?: 0L
        return place(record, entries).let { if (into >= 60_000) words("watchlist_place_into", it, dev.raven.core.model.formatRuntime(into)) else it }
    }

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
