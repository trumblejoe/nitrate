package dev.nitrate.android.discover

import dev.nitrate.core.MediaServer
import dev.nitrate.core.discover.Discover
import dev.nitrate.core.model.MediaItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Discover page for both apps (core `discover/Discover`): the titles, asked once as the page opens
 * (without the titles locked on this device), and the one showing now with which of its pictures. Each
 * picture stays [Discover.PICTURE_MS], longer while [hold] says someone is pressing or tapping; then the
 * title's next backdrop, then the next title. One per app (`AppContainer.discover`): each visit [open]s
 * it afresh (a new order) and [close]s it on leaving, so nothing runs while the page is closed.
 */
class DiscoverModel(private val server: () -> MediaServer, private val shown: suspend (List<MediaItem>) -> List<MediaItem>, private val scope: CoroutineScope) {
    data class State(
        val titles: List<MediaItem> = emptyList(),
        val index: Int = 0,
        /** Which of the title's backdrops shows (0 for the first). */
        val picture: Int = 0,
        /** Still asking for the titles. */
        val loading: Boolean = true,
    ) {
        val current: MediaItem? get() = titles.getOrNull(index)
    }

    private val state = MutableStateFlow(State())
    val now: StateFlow<State> = state.asStateFlow()
    private var loading: Job? = null
    private var ticking: Job? = null
    private var fixed = false

    /** Whether the page wants the picture now kept a while longer (a press or tap just now). */
    var hold: () -> Boolean = { false }

    /** The page opened: asks for the titles, in a new order each visit. */
    fun open() {
        if (fixed) return
        close()
        loading = scope.launch {
            val found = runCatching { server().discoverTitles(Discover.TITLES) }.getOrDefault(emptyList())
            val allowed = runCatching { shown(found) }.getOrDefault(emptyList())
            state.value = State(titles = Discover.order(allowed), loading = false)
            tick()
        }
    }

    /** The page went: nothing more is asked and nothing waits. */
    fun close() {
        if (fixed) return
        loading?.cancel()
        ticking?.cancel()
        state.value = State()
    }

    fun next() = move(Discover.next(state.value.index, state.value.titles.size))
    fun previous() = move(Discover.previous(state.value.index, state.value.titles.size))

    /** Screenshot tests: the page as given, left as it is. */
    fun showForTests(s: State) { fixed = true; state.value = s }

    private fun move(index: Int) {
        if (fixed) return
        state.update { it.copy(index = index, picture = 0) }
        tick()
    }

    /** Waits out the picture now, then shows the title's next one or the next title. */
    private fun tick() {
        ticking?.cancel()
        ticking = scope.launch {
            while (true) {
                do delay(Discover.PICTURE_MS) while (hold())
                val s = state.value
                val title = s.current ?: return@launch
                val pictures = Discover.pictures(server().backdropUrls(title).size)
                if (s.picture + 1 < pictures) state.update { it.copy(picture = it.picture + 1) }
                else state.update { it.copy(index = Discover.next(it.index, it.titles.size), picture = 0) }
            }
        }
    }
}
