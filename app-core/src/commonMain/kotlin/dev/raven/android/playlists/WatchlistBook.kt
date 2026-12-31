package dev.raven.android.playlists

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.DisplayProfiles
import dev.raven.core.playlists.Watchlist
import dev.raven.core.playlists.WatchlistTitle
import dev.raven.core.playlists.Watchlists
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json

/** A title on a watchlist's own page: [item] for its picture and page (null: not on the server now), what's [next] in it (null: finished) and where that is. */
class WatchlistLine(val title: WatchlistTitle, val run: String, val item: MediaItem?, val next: MediaItem?, val place: dev.raven.core.words.Words?)

/**
 * The signed-in user's watchlists (core [Watchlists]): kept with their synced settings, one shared entry a
 * list, so they're theirs alone and on all their devices; each title's place on a list is a record of its own
 * ([PlaylistPlaying.startOnList]). Which list Home shows is this device's ([chosen]).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class WatchlistBook(
    private val server: MediaServer,
    private val settings: DisplaySettingsStore,
    private val playlists: PlaylistPlaying,
    private val device: DataStore<Preferences>,
    private val account: Flow<Account?>,
    private val scope: CoroutineScope,
    private val nowMs: () -> Long,
    /** The lists changed, here or on another device: Home's rows are made again. */
    private val onChanged: () -> Unit = {},
) {
    /** Whose lists: [key] says which account on which server (`MediaServer.currentAccountKey`). */
    data class Account(val key: String, val userId: String)

    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()

    private val kept: Flow<List<Watchlist>> = account.distinctUntilChanged().flatMapLatest { if (it == null) flowOf(emptyList()) else stored(it.userId) }.distinctUntilChanged()

    /** The user's lists, in their order ([Watchlists.ordered]); none while signed out. */
    val lists: StateFlow<List<Watchlist>> = kept.stateIn(scope, SharingStarted.Eagerly, emptyList())

    /** The name Home shows on this device (`WatchlistTabs`: a list's id, or their own), as last used; null: never chosen. */
    val chosen: StateFlow<String?> = account.distinctUntilChanged().flatMapLatest { a -> if (a == null) flowOf(null) else device.data.map { it[choiceKey(a.key)] } }
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        // Their order alone changes nothing in the rows: the names follow [lists] by themselves.
        scope.launch { kept.map { all -> all.map { it.copy(position = null) }.sortedBy { it.id } }.distinctUntilChanged().drop(1).collect { onChanged() } }
    }

    private fun choiceKey(account: String) = stringPreferencesKey("home_list/$account")

    private fun stored(user: String? = server.userId): Flow<List<Watchlist>> {
        if (user == null) return flowOf(emptyList())
        return settings.entriesStartingWith(user, DisplayProfiles.WATCHLIST).map { entries ->
            entries.values.mapNotNull { runCatching { json.decodeFromString(Watchlist.serializer(), it) }.getOrNull() }.let(Watchlists::ordered)
        }
    }

    /** What the lists carry on with, for Home ([PlaylistPlaying.listCards]). */
    suspend fun cards(): List<MediaItem> = playlists.listCards(stored().first())

    /** List [list]'s titles as its own page shows them, in the order they were put on it. */
    suspend fun lines(list: Watchlist): List<WatchlistLine> {
        val items = runCatching { server.cardsFor(list.titles.map { it.id }) }.getOrDefault(emptyList()).associateBy { it.id }
        val next = playlists.listCards(listOf(list)).associateBy { it.playlistId }
        return list.titles.map { t -> list.run(t).let { run -> WatchlistLine(t, run, items[t.id]?.copy(playlistId = run), next[run], playlists.placeOnList(run)) } }
    }

    /** Home opens on [id] (`WatchlistTabs`) on this device from now on. */
    fun choose(id: String) {
        if (chosen.value == id) return
        scope.launch { account.first()?.let { a -> device.edit { it[choiceKey(a.key)] = id } } }
    }

    private suspend fun save(list: Watchlist) {
        settings.saveEntry(server.userId ?: return, DisplayProfiles.WATCHLIST + list.id, json.encodeToString(Watchlist.serializer(), list))
    }

    private suspend fun list(id: String) = stored().first().firstOrNull { it.id == id }

    /** A new, empty list called [name]; null: that's no name. */
    suspend fun create(name: String): Watchlist? {
        val list = Watchlist(Watchlists.newId(), Watchlists.named(name) ?: return null, createdAtMs = nowMs())
        lock.withLock { save(list) }
        return list
    }

    suspend fun rename(id: String, name: String) = lock.withLock {
        list(id)?.let { l -> Watchlists.named(name)?.let { save(l.copy(name = it)) } }
        Unit
    }

    /** List [id] [by] places down among the lists (up: negative), on all the user's devices. */
    suspend fun reorder(id: String, by: Int) = lock.withLock {
        val all = stored().first()
        val before = all.associateBy { it.id }
        Watchlists.moved(all, id, by).forEach { if (it != before[it.id]) save(it) }
    }

    /**
     * [titles] picked for list [id]: each is put on it from the beginning, but those the user is part way through on
     * their own, which are handed back to be asked about ([AddingToWatchlist] with `onto`). Throws when one can't be saved.
     */
    suspend fun addAll(id: String, titles: List<WatchlistTitle>): List<WatchlistTitle> {
        val ask = mutableListOf<WatchlistTitle>()
        for (t in titles) {
            if (list(id)?.holds(t.id) != false) continue
            if (Watchlists.asksWhere(playlists.ownEntries(t))) ask += t else add(id, t)
        }
        return ask
    }

    /**
     * [title] on list [id], from [fromId] on ([resumeMs] into it; null: the beginning). There already: it's started
     * again from there. Its place is saved first, so it's never on a list without one. Throws when it can't be saved.
     */
    suspend fun add(id: String, title: WatchlistTitle, fromId: String? = null, resumeMs: Long = 0) = lock.withLock {
        val list = list(id) ?: return@withLock
        playlists.startOnList(list.run(title), fromId, resumeMs)
        save(Watchlists.added(list, title.copy(addedAtMs = nowMs())))
    }

    /** [titleId] off list [id], with its place there; the user's own marks were never part of it. Throws when it can't be saved, changing nothing. */
    suspend fun remove(id: String, titleId: String) = lock.withLock {
        off(id, titleId)
    }

    private suspend fun off(id: String, titleId: String) {
        val all = stored().first()
        val list = all.firstOrNull { it.id == id } ?: return
        list.titles.firstOrNull { it.id == titleId }?.let { playlists.takenOff(list.run(it)) }
        Watchlists.takenOff(all, id, titleId).forEach { save(it) }
    }

    // ---- Moving a title (MovingTitle asks what's to be asked) ----

    /**
     * [title] onto list [toId], with [place] there (null: there already, keeping its own), and off [fromId] (null: out of
     * Individual, last watched on the user's own at [ownLastMs]). It's on the new list before it leaves the old one. Throws when
     * something can't be saved.
     */
    suspend fun move(title: WatchlistTitle, fromId: String?, toId: String, place: dev.raven.core.playlists.PlaylistRecord?, ownLastMs: Long) = lock.withLock {
        val all = stored().first()
        val to = all.firstOrNull { it.id == toId } ?: return@withLock
        if (place != null) playlists.putOnList(place.copy(playlistId = to.run(title)))
        val away = if (fromId == null) ownLastMs else all.firstOrNull { it.id == fromId }?.titles?.firstOrNull { it.id == title.id }?.awayMs
        val with = if (place == null && to.holds(title.id)) to else Watchlists.added(to, title.copy(addedAtMs = nowMs(), awayMs = null))
        save(if (away == null) with else Watchlists.away(with, title.id, away))
        if (fromId != null) off(fromId, title.id)
    }

    /** [titleId] back to Individual: off list [fromId] and in the user's own Continue Watching and Next Up again. */
    suspend fun moveBack(titleId: String, fromId: String) = lock.withLock {
        back(setOf(titleId))
        off(fromId, titleId)
    }

    private suspend fun back(titleIds: Set<String>) = stored().first().forEach { l ->
        val now = titleIds.fold(l) { x, id -> Watchlists.away(x, id, null) }
        if (now != l) save(now)
    }

    /**
     * Titles moved out of Individual but watched on the user's own since (here, or in any Jellyfin app) are theirs again.
     * [own]: their Continue Watching and Next Up as the server has it, [playlistsAt]: when each playlist of theirs was last played from.
     */
    suspend fun lookForReturns(own: List<MediaItem>, playlistsAt: Map<String, Long>) {
        val away = Watchlists.away(stored().first())
        if (away.isEmpty()) return
        val cards = own.filter { it.playlistId == null && it.watchGroupId == null }
        val shows by lazy(LazyThreadSafetyMode.NONE) { cards.filter { it.seriesId in away } }
        val played = if (shows.any { !dev.raven.core.rows.ContinueAndNext.started(it) }) playlists.showsPlayed() else emptyMap()
        val lastCards = (cards.filter { it.id in away }.map { it.id to it.user.lastPlayedMs } + shows.map { c -> c.seriesId!! to listOfNotNull(c.user.lastPlayedMs, played[c.seriesId!!]).maxOrNull() })
            .filter { (id, at) -> Watchlists.returned(away.getValue(id), at) }.map { it.first }.toSet()
        // One playing now may be playing from its list, on any device: the user's own state has its date until the stop puts it
        // back. Looked at again the next time.
        val playing = if (lastCards.isEmpty()) emptySet() else {
            if (playlists.sittingsNow.value.isNotEmpty()) return
            server.controllableSessions().mapNotNull { it.nowPlaying }.flatMap { listOfNotNull(it.id, it.seriesId) }.toSet()
        }
        val returned = lastCards - playing + playlistsAt.filter { (id, at) -> id in away && Watchlists.returned(away.getValue(id), at) }.keys
        if (returned.isNotEmpty()) lock.withLock { back(returned) }
    }

    /** [items] of the user's own rows, read in the background, without the titles they moved to a list. */
    suspend fun ownOnly(items: List<dev.raven.core.rows.MediaRow>): List<dev.raven.core.rows.MediaRow> {
        val away = Watchlists.away(stored().first()).keys
        return if (away.isEmpty()) items else items.map { r -> if (r.key == "home/continue_watching" || r.key == "home/next_up") r.copy(items = Watchlists.withoutAway(r.items, away)) else r }
    }

    /** Deletes list [id] with each title's place on it. Throws when it can't be saved (what's left stays on it). */
    suspend fun delete(id: String) = lock.withLock {
        list(id)?.titles?.forEach { off(id, it.id) } ?: return@withLock
        settings.saveEntry(server.userId ?: return@withLock, DisplayProfiles.WATCHLIST + id, null)
    }
}
