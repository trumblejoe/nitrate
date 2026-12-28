package dev.nitrate.android.viewmodel

import dev.nitrate.android.words.said
import dev.nitrate.android.words.string
import dev.nitrate.core.words.words
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nitrate.core.MediaServer
import dev.nitrate.core.LibrarySort
import dev.nitrate.android.storage.DataCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import dev.nitrate.core.model.MediaItem
import kotlinx.serialization.builtins.ListSerializer

data class GridState(
    val items: List<MediaItem> = emptyList(),
    val total: Int = -1,
    val sort: LibrarySort = LibrarySort.NAME,
    val error: String? = null,
) {
    val complete get() = total >= 0 && items.size >= total
}

/**
 * Pages through a library for the grid views, loading more as the user scrolls. With [kept] (a page that
 * needs its whole library, such as Playlists), everything is loaded at once and kept on the device: the page
 * opens with what it showed last time, and the server's answer replaces it whole when it arrives.
 */
class LibraryGridViewModel(
    private val repository: MediaServer,
    private val library: MediaItem,
    initialSort: LibrarySort,
    private val includeTags: Boolean = false,
    private val kept: DataCache? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(GridState(sort = initialSort))
    val state: StateFlow<GridState> = _state
    private var loading: Job? = null

    init {
        loadMore()
        // Marks changed (here or anywhere): the loaded titles show them where they are.
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library grid")) {
            repository.watchChanges().collect { change ->
                val states = GridMarks.of(repository, _state.value.items, change)
                if (states.isNotEmpty()) _state.update { it.copy(items = GridMarks.apply(it.items, states)) }
            }
        }
    }

    fun setSort(sort: LibrarySort) {
        if (sort == _state.value.sort) return
        loading?.cancel()
        loading = null
        _state.value = GridState(sort = sort)
        loadMore()
    }

    fun loadMore() {
        if (loading?.isActive == true || _state.value.complete) return
        if (kept != null) {
            loading = viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library grid")) { loadWhole(kept, _state.value.sort) }
            return
        }
        val start = _state.value.items.size
        loading = viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library grid")) {
            runCatching { repository.libraryPage(library, _state.value.sort, start, PAGE_SIZE, includeTags) }
                .onSuccess { (items, total) -> _state.update { it.copy(items = it.items + items, total = if (total >= 0) total else it.total, error = null) } }
                .onFailure { e -> val why = e.said() ?: words("rows_failed_to_load").string(); _state.update { it.copy(error = why) } }
        }
    }

    private var listedAt: Int? = null

    /** What's listed changed [times] times so far (a playlist made or deleted here): read again when that's more than it was. */
    fun changed(times: Int) {
        val before = listedAt
        listedAt = times
        if (before == null || before == times || kept == null) return
        val was = loading
        loading = viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library grid")) { was?.join(); loadWhole(kept, _state.value.sort) }
    }

    /** The library as kept (at once), then as the server has it now, put in place whole. */
    private suspend fun loadWhole(cache: DataCache, sort: LibrarySort) {
        val account = repository.currentAccountKey
        // A random order is a new one each time.
        val key = "grid-kept/${library.id}/${sort.name}".takeIf { sort != LibrarySort.RANDOM }
        if (account != null && key != null) {
            val before = runCatching { cache.read(account, key, KEPT) }.getOrNull().orEmpty()
            if (before.isNotEmpty()) _state.update { it.copy(items = before, total = before.size, error = null) }
        }
        try {
            val all = mutableListOf<MediaItem>()
            var total = -1
            var start = 0
            do {
                val (items, count) = repository.libraryPage(library, sort, start, PAGE_SIZE, includeTags)
                all += items
                if (count >= 0) total = count
                start += PAGE_SIZE
            } while (start < total)
            _state.update { it.copy(items = all.toList(), total = all.size, error = null) }
            if (account != null && key != null) runCatching { cache.write(account, key, all, KEPT) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // With last time's on show, the page stays as it is.
            val why = e.said() ?: words("rows_failed_to_load").string()
            _state.update { if (it.items.isEmpty()) it.copy(error = why) else it }
        }
    }

    /** Loads every remaining page, for views that must see the whole library (e.g. grouping). */
    fun loadAll() {
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Library grid")) {
            while (!_state.value.complete && _state.value.error == null) {
                loading?.join()
                if (_state.value.complete) break
                loadMore()
                loading?.join()
            }
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
        val KEPT = ListSerializer(MediaItem.serializer())
    }
}
