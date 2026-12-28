package dev.nitrate.android.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nitrate.android.storage.DataCache
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionShelf
import dev.nitrate.core.collections.CollectionsView
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.diagnostics.QueryOrigin
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.playback.PlayTargets
import dev.nitrate.core.words.words
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The Collections page, both apps': every collection with how far the user is in it, and how they have the page. */
class CollectionsViewModel(
    private val server: MediaServer,
    private val settings: DisplaySettingsStore,
    /** What the page showed last time, shown at once while it loads. */
    private val cache: DataCache? = null,
    changes: Flow<Unit> = emptyFlow(),
) : ViewModel() {
    data class State(
        /** Null until the first answer (or what was kept). */
        val shelf: CollectionShelf? = null,
        val error: String? = null,
        /** By collection, what Continue starts where that's a show's episode; until it's known, the show stands for it. */
        val episodes: Map<String, MediaItem> = emptyMap(),
    ) {
        fun next(c: ShelfCollection): MediaItem? = episodes[c.id] ?: c.status.next
    }

    private val user = server.userId.orEmpty()
    private val account = server.currentAccountKey ?: "${server.serverUrl}|${server.userId}"
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /** Null until it's read, so nothing is drawn one way and then another. */
    val view: StateFlow<CollectionsView?> = settings.view(user, CollectionsView.KEY, CollectionsView()).stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var loading: Job? = null

    init {
        viewModelScope.launch {
            val kept = cache?.read(account, KEPT, CollectionShelf.serializer()) ?: return@launch
            if (_state.value.shelf == null) _state.update { it.copy(shelf = kept) }
        }
        load()
        viewModelScope.launch { changes.collect { load() } }
    }

    fun set(change: (CollectionsView) -> CollectionsView) {
        viewModelScope.launch { settings.updateView(user, CollectionsView.KEY, CollectionsView(), change) }
    }

    /** Asked for again whenever the page comes back: something may have been watched. */
    fun load() {
        loading?.cancel()
        loading = viewModelScope.launch(QueryOrigin("Collections")) {
            try {
                server.stopsSettled()
                var shelf = server.collectionShelf()
                // Watched in an order of their own: few, so asked one at a time.
                for ((id, name) in settings.view(user, CollectionsView.KEY, CollectionsView()).first().orders) {
                    if (shelf.collections.none { it.id == id }) continue
                    runCatching { server.collectionDetail(id) }.getOrNull()?.orders?.firstOrNull { it.name == name }?.let { shelf = shelf.ordered(id, it) }
                }
                // What Continue starts may have moved on.
                _state.update { State(shelf) }
                cache?.write(account, KEPT, shelf, CollectionShelf.serializer())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val why = e.said() ?: words("rows_failed_to_load").string()
                _state.update { it.copy(error = why) }
            }
        }
    }

    /** Finds the episode Continue starts in [c], when what's next in it is a show (asked for the one in front only). */
    suspend fun findNext(c: ShelfCollection) {
        val show = c.status.next?.takeIf { it.kind == ItemKind.SERIES } ?: return
        if (c.id in _state.value.episodes) return
        val episode = runCatching { PlayTargets.nextOf(server, show.id) }.getOrNull() ?: return
        _state.update { it.copy(episodes = it.episodes + (c.id to episode)) }
    }

    private companion object {
        const val KEPT = "collections-shelf"
    }
}
