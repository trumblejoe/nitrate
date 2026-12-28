package dev.nitrate.android.playlists

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.core.MediaServer
import dev.nitrate.core.playlists.ListStep
import dev.nitrate.core.playlists.ListSteps
import dev.nitrate.core.playlists.ListTitle
import dev.nitrate.core.playlists.OwnList
import dev.nitrate.core.playlists.WatchOrder
import dev.nitrate.core.playlists.WatchOrderAdmin
import dev.nitrate.core.playlists.WatchOrderDetail
import dev.nitrate.core.words.words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** The user's watch orders on a page, the same in every app: all of them, or those of one collection's titles. */
@Stable
class WatchOrdersState(private val server: MediaServer, private val playlists: PlaylistPlaying?, private val scope: CoroutineScope, private val collectionId: String?) {
    /** Null until read; empty where there are none, or watch orders aren't kept on this server. */
    var orders by mutableStateOf<List<WatchOrder>?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    /** The order being followed or left now: its playlist takes the server a moment. */
    var working by mutableStateOf<String?>(null)
        private set
    var startAtNext by mutableStateOf(false)
        private set

    suspend fun load() {
        try {
            orders = server.watchOrders(collectionId).orEmpty()
            if (collectionId == null) startAtNext = server.ordersStartAtNext()
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.said() ?: words("orders_read_failed").string()
        }
    }

    /** Nothing to show (Easy mode came on). */
    fun clear() { orders = null }

    /** Follows [order] or stops; [then] once its playlist is there, or gone. */
    fun follow(order: WatchOrder, on: Boolean, then: (WatchOrder) -> Unit = {}) {
        if (working != null) return
        working = order.name
        scope.launch {
            try {
                val now = server.followOrder(order.name, on)
                orders = orders?.map { if (it.name == now.name) now else it }
                error = null
                // What the pages know of the user's playlists: this one's breaks and marks, and that it exists.
                playlists?.loadGuides(fresh = true)
                playlists?.playlistsChanged()
                then(now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.said() ?: words("orders_change_failed").string()
            } finally {
                working = null
            }
        }
    }

    fun changeStart(atNext: Boolean) {
        val was = startAtNext
        startAtNext = atNext
        scope.launch {
            try {
                server.setOrdersStartAtNext(atNext)
                playlists?.playlistsChanged()
                playlists?.forget()
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                startAtNext = was
                error = e.said() ?: words("orders_change_failed").string()
            }
        }
    }
}

/** [collectionId]: only those of its titles. [on] false: nothing is asked (Easy mode, a page with no use for them). */
@Composable
fun rememberWatchOrders(server: MediaServer, playlists: PlaylistPlaying?, collectionId: String? = null, on: Boolean = true): WatchOrdersState {
    val scope = rememberCoroutineScope()
    val state = remember(server, playlists, collectionId) { WatchOrdersState(server, playlists, scope, collectionId) }
    LaunchedEffect(state, on) { if (on) state.load() else state.clear() }
    return state
}

/** The admins' settings for watch orders, the same in every app. */
@Stable
class WatchOrderAdminState(private val container: AppContainer, private val scope: CoroutineScope) {
    private val server get() = container.server

    /** Null until read, or when this server has none ([missing]). */
    var now by mutableStateOf<WatchOrderAdmin?>(null)
        private set

    /** The server has no Companion, or one too old for this. */
    var missing by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var working by mutableStateOf(false)
        private set
    private var details by mutableStateOf<Map<String, WatchOrderDetail>>(emptyMap())

    fun detail(name: String): WatchOrderDetail? = details[name]

    suspend fun load() = tried("orders_read_failed") {
        val read = server.watchOrderAdmin()
        missing = read == null
        now = read
        details = emptyMap()
    }

    suspend fun loadDetail(name: String) {
        if (details.containsKey(name)) return
        tried("orders_read_failed") { val read = server.watchOrderDetail(name); details = details + (name to read) }
    }

    fun turn(on: Boolean) = change {
        now = server.setWatchOrdersOn(on)
        container.companionChanged()
        changed()
    }

    fun mark(name: String, recommended: Boolean? = null, showMissing: Boolean? = null) {
        val was = now
        now = was?.copy(orders = was.orders.map { if (it.name == name) it.copy(recommended = recommended ?: it.recommended, showMissing = showMissing ?: it.showMissing) else it })
        scope.launch {
            val done = tried("orders_change_failed") { server.markOrder(name, recommended, showMissing); container.playlists.loadGuides(fresh = true) }
            if (!done) now = was
        }
    }

    /** The show the lists call [listed] is [here] in this library; null: no longer. */
    fun name(listed: String, here: String?) = change {
        now = server.nameListedShow(listed, here)
        details = emptyMap()
        changed()
    }

    fun delete(name: String, then: () -> Unit) = change {
        server.deleteOwnList(name)
        load()
        changed()
        then()
    }

    private suspend fun changed() {
        container.playlists.loadGuides(fresh = true)
        container.playlists.playlistsChanged()
    }

    private fun change(act: suspend () -> Unit) {
        if (working) return
        working = true
        scope.launch { try { tried("orders_change_failed", act) } finally { working = false } }
    }

    private suspend fun tried(otherwise: String, act: suspend () -> Unit): Boolean = try {
        act()
        error = null
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        error = e.said() ?: (if (otherwise == "orders_read_failed") words("orders_read_failed") else words("orders_change_failed")).string()
        false
    }
}

@Composable
fun rememberWatchOrderAdmin(container: AppContainer): WatchOrderAdminState {
    val scope = rememberCoroutineScope()
    val state = remember(container) { WatchOrderAdminState(container, scope) }
    LaunchedEffect(state) { state.load() }
    return state
}

/** A list of the admins' own being put together ([name] null: a new one). */
@Stable
class OwnListState(private val container: AppContainer, private val scope: CoroutineScope, private val existing: String?) {
    private val server get() = container.server
    val made: Boolean get() = existing == null
    var list by mutableStateOf(OwnList())
        private set
    var ready by mutableStateOf(existing == null)
        private set

    /** Something was changed and isn't saved. */
    var changed by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var saving by mutableStateOf(false)
        private set

    /** How many titles of the playlist it was begun from a list can't hold (music, home videos). */
    var skipped by mutableStateOf(0)
        private set

    val canSave: Boolean get() = changed && !saving && list.name.isNotBlank() && list.steps.any { it !is ListStep.Pause }

    suspend fun load() {
        val name = existing ?: return
        if (ready) return
        try {
            list = server.ownList(name)
            ready = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.said() ?: words("orders_read_failed").string()
        }
    }

    fun edit(change: (OwnList) -> OwnList) {
        list = change(list)
        changed = true
        error = null
    }

    fun steps(change: (List<ListStep>) -> List<ListStep>) = edit { it.copy(steps = change(it.steps)) }
    fun add(steps: List<ListStep>) = steps { it + steps }
    fun move(from: Int, to: Int) = steps { ListSteps.moved(it, from, to) }
    fun remove(at: Int) = steps { it.filterIndexed { i, _ -> i != at } }
    fun replace(at: Int, step: ListStep) = steps { it.mapIndexed { i, s -> if (i == at) step else s } }

    /** Begins it with what's in the user's playlist [id]. */
    fun beginFrom(id: String) {
        scope.launch {
            try {
                val (from, left) = server.listFromPlaylist(id)
                edit { it.copy(name = it.name.ifBlank { from.name }, description = it.description.ifBlank { from.description }, steps = it.steps + from.steps) }
                skipped = left
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.said() ?: words("orders_read_failed").string()
            }
        }
    }

    fun save(then: () -> Unit) {
        if (!canSave) return
        saving = true
        scope.launch {
            try {
                server.saveOwnList(list, made)
                changed = false
                container.playlists.loadGuides(fresh = true)
                container.playlists.playlistsChanged()
                then()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.said() ?: words("orders_change_failed").string()
            } finally {
                saving = false
            }
        }
    }
}

@Composable
fun rememberOwnList(container: AppContainer, name: String?): OwnListState {
    val scope = rememberCoroutineScope()
    val state = remember(container, name) { OwnListState(container, scope, name) }
    LaunchedEffect(state) { state.load() }
    return state
}

/** What a list's title search finds, a moment after the typing stops. */
@Composable
fun rememberListTitles(server: MediaServer, term: String): List<ListTitle> {
    var found by remember { mutableStateOf(emptyList<ListTitle>()) }
    LaunchedEffect(term) {
        if (term.isBlank()) { found = emptyList(); return@LaunchedEffect }
        kotlinx.coroutines.delay(300)
        try { found = server.listTitles(term) } catch (e: CancellationException) { throw e } catch (_: Exception) { found = emptyList() }
    }
    return found
}
