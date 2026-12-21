package dev.nitrate.android.viewmodel

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.core.words.words
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nitrate.android.storage.DisplaySettingsStore
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.Browse
import dev.nitrate.core.pages.BrowseOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowseState(
    val options: BrowseOptions = BrowseOptions(),
    val items: List<MediaItem> = emptyList(),
    val total: Int = -1,
    val error: String? = null,
) {
    val complete get() = total >= 0 && items.size >= total
    val loading get() = total < 0 && error == null
}

/**
 * A library's full list with the user's sort, filters and view (saved per library), paged as
 * they scroll, with A–Z jumps when sorted by name.
 */
class BrowseViewModel(
    private val server: MediaServer,
    private val store: DisplaySettingsStore,
    private val library: MediaItem,
    /** What the options are saved under (a library's Unwatched tab keeps its own). */
    private val key: String = "browse/${library.id}",
    /** The options until any are saved (Unwatched starts with unwatched only). */
    private val startWith: BrowseOptions = BrowseOptions(),
) : ViewModel() {
    private val userId = server.userId
    private val _state = MutableStateFlow(BrowseState())
    val state: StateFlow<BrowseState> = _state
    private val _genres = MutableStateFlow<List<String>>(emptyList())

    /** Genres in this library, for the filter. */
    val genres: StateFlow<List<String>> = _genres
    private val _filters = MutableStateFlow(dev.nitrate.core.model.LibraryFilters())
    /** Everything the library can be filtered by, from the server. */
    val filters: StateFlow<dev.nitrate.core.model.LibraryFilters> = _filters
    private var loading: Job? = null

    init {
        // Marks changed (here or anywhere): the loaded titles show them, nothing reloaded or moved.
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library all")) {
            server.watchChanges().collect { change ->
                val states = GridMarks.of(server, _state.value.items, change)
                if (states.isNotEmpty()) _state.update { it.copy(items = GridMarks.apply(it.items, states)) }
            }
        }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library all")) {
            // Until anything is saved here, the library opens in the style's view (`DisplayPrefs.libraryView`).
            (userId?.let { user ->
                kotlinx.coroutines.flow.combine(
                    store.prefs(user).map { it.libraryView }.distinctUntilChanged(),
                    store.view<BrowseOptions?>(user, key, null),
                ) { first, saved -> saved ?: startWith.copy(view = first) }
            } ?: flowOf(startWith)).distinctUntilChanged().collect { options ->
                if (options != _state.value.options || _state.value.total < 0) restart(options)
            }
        }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library all")) {
            // The choices the library really has: genres, years, age ratings and tags.
            val f = runCatching { server.libraryFilters(library.id, Browse.typesFor(library.collection)) }.getOrNull()
            if (f != null) _filters.value = f
            _genres.value = f?.genres?.takeIf { it.isNotEmpty() } ?: runCatching { server.genres(library.id) }.getOrDefault(emptyList())
        }
    }

    /** Changes the options (saved, so they're there next time and on other devices). */
    fun update(change: (BrowseOptions) -> BrowseOptions) {
        val next = change(_state.value.options)
        val now = _state.value.options
        if (next == now) return
        // Only the look changed (view, columns): the same titles, kept, no reload.
        if (next.query(library.id, library.collection) == now.query(library.id, library.collection)) _state.update { it.copy(options = next) }
        else restart(next)
        val user = userId ?: return
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library all")) { store.saveView(user, key, next) }
    }

    private fun restart(options: BrowseOptions) {
        loading?.cancel()
        loading = null
        _state.value = BrowseState(options = options)
        loadMore()
    }

    fun loadMore() {
        if (loading?.isActive == true || _state.value.complete || _state.value.error != null && _state.value.items.isNotEmpty()) return
        val current = _state.value
        loading = viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library all")) {
            runCatching { server.queryPage(current.options.query(library.id, library.collection), current.items.size, PAGE_SIZE) }
                .onSuccess { (items, total) -> _state.update { if (it.options == current.options) it.copy(items = it.items + items, total = if (total >= 0) total else it.total, error = null) else it } }
                .onFailure { e -> val why = e.said() ?: words("rows_failed_to_load").string(); _state.update { it.copy(error = why) } }
        }
    }

    /** Reads the list again (after its items were changed, e.g. by a bulk edit). */
    fun reload() = restart(_state.value.options)

    fun retry() {
        _state.update { it.copy(error = null) }
        loadMore()
    }

    /**
     * Where [letter] starts in the list (loading up to there), or null if nothing does.
     * Only meaningful when sorted by name.
     */
    suspend fun positionOf(letter: String): Int? {
        val options = _state.value.options
        val query = options.query(library.id, library.collection)
        val before = Browse.before(query, letter)?.let { runCatching { server.queryPage(it, 0, 0).second }.getOrNull() ?: return null } ?: 0
        // Descending name order puts the letter's items after everything greater.
        val estimate = if (options.descending) {
            val total = _state.value.total.takeIf { it >= 0 } ?: return null
            val upTo = Browse.LETTERS.getOrNull(Browse.LETTERS.indexOf(letter) + 1)?.let { next ->
                runCatching { server.queryPage(Browse.before(query, next)!!, 0, 0).second }.getOrNull()
            } ?: total
            total - upTo
        } else before
        loadThrough(estimate)
        // The server's count is a starting point: check the titles themselves, so the jump lands
        // on the letter's first title even where the server counts differently than it sorts.
        var index = Browse.firstOfLetter(_state.value.items, letter, estimate, options.descending)
        while (index >= _state.value.items.size && !_state.value.complete && _state.value.error == null) {
            loadThrough(index)
            index = Browse.firstOfLetter(_state.value.items, letter, index, options.descending)
        }
        return index.takeIf { it < _state.value.items.size }
    }

    /**
     * Where the jump bar's [stop] starts in the list (loading up to there), or null if nothing
     * does: by name as [positionOf]; otherwise from the server's count where it can count it
     * (decades, rating bands), else by reading the list (how recently added).
     */
    suspend fun positionOfStop(stop: String): Int? {
        val options = _state.value.options
        if (options.alphabetical) return positionOf(stop)
        val now = dev.nitrate.android.nowMs()
        val query = options.query(library.id, library.collection)
        val estimate = dev.nitrate.core.pages.JumpBar.before(query, options, stop)?.let { runCatching { server.queryPage(it, 0, 0).second }.getOrNull() } ?: 0
        loadThrough(estimate)
        var index = dev.nitrate.core.pages.JumpBar.firstOf(_state.value.items, options, stop, estimate, now)
        while (index >= _state.value.items.size && !_state.value.complete && _state.value.error == null) {
            loadThrough(index)
            index = dev.nitrate.core.pages.JumpBar.firstOf(_state.value.items, options, stop, index, now)
        }
        return index.takeIf { it < _state.value.items.size }
    }

    /** Loads pages until the list holds [index] (or there's no more). */
    private suspend fun loadThrough(index: Int) {
        while (_state.value.items.size <= index && !_state.value.complete && _state.value.error == null) {
            loading?.join()
            if (_state.value.items.size > index || _state.value.complete) break
            loadMore()
            loading?.join()
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
    }
}
