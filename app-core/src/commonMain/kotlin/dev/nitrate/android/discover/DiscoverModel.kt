package dev.nitrate.android.discover

import dev.nitrate.core.MediaServer
import dev.nitrate.core.discover.Discover
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.nights.Pick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Browse more on Tonight's picks, for both apps (core `discover/Discover`): the rest of what fits
 * tonight's choices ([open] with the night's `more`, best first) as a slideshow of artwork, and the
 * one showing now with which of its pictures. A film shows itself; an episode shows its show (asked
 * once as it comes up, the next one read ahead), so no episode's name or picture is given away. Each
 * picture stays [Discover.PICTURE_MS], longer while [hold] says someone is pressing or tapping; then the
 * title's next backdrop, then the next title. One per app (`AppContainer.discover`): [close]d on
 * leaving, so nothing runs while it's not on screen.
 */
class DiscoverModel(private val server: () -> MediaServer, private val scope: CoroutineScope) {
    data class State(
        val picks: List<Pick> = emptyList(),
        /** What each pick shows, by pick id: a film itself, an episode's show once known. */
        val shown: Map<String, MediaItem> = emptyMap(),
        val index: Int = 0,
        /** Which of the title's backdrops shows (0 for the first). */
        val picture: Int = 0,
    ) {
        val current: Pick? get() = picks.getOrNull(index)
        /** What the pick now shows: null while its show is still being asked for. */
        val currentShown: MediaItem? get() = current?.let { shown[it.id] }
    }

    private val state = MutableStateFlow(State())
    val now: StateFlow<State> = state.asStateFlow()
    private var ticking: Job? = null
    private var asking: Job? = null
    private var fixed = false

    /** Whether the page wants the picture now kept a while longer (a press or tap just now). */
    var hold: () -> Boolean = { false }

    /** Browse more opened on [picks], from the first. */
    fun open(picks: List<Pick>) {
        if (fixed) return
        close()
        state.value = State(picks = picks, shown = picks.filter { !it.isEpisode }.associate { it.id to it.item })
        move(0)
    }

    /** Browse more went: nothing more is asked and nothing waits. */
    fun close() {
        if (fixed) return
        ticking?.cancel()
        asking?.cancel()
        state.value = State()
    }

    fun next() = move(Discover.next(state.value.index, state.value.picks.size))
    fun previous() = move(Discover.previous(state.value.index, state.value.picks.size))

    /** Screenshot tests: the page as given, left as it is. */
    fun showForTests(s: State) { fixed = true; state.value = s }

    private val Pick.isEpisode get() = item.seriesId != null

    private fun move(index: Int) {
        if (fixed) return
        state.update { it.copy(index = index, picture = 0) }
        // This title's show and the next one's, when they're episodes.
        val s = state.value
        val wanted = listOfNotNull(s.picks.getOrNull(index), s.picks.getOrNull(Discover.next(index, s.picks.size))).filter { it.isEpisode && it.id !in s.shown }
        if (wanted.isNotEmpty()) asking = scope.launch {
            wanted.forEach { pick ->
                val show = runCatching { server().getItem(pick.item.seriesId!!) }.getOrNull() ?: return@forEach
                state.update { it.copy(shown = it.shown + (pick.id to show)) }
            }
        }
        tick()
    }

    /** Waits out the picture now, then shows the title's next one or the next title. */
    private fun tick() {
        ticking?.cancel()
        ticking = scope.launch {
            while (true) {
                do delay(Discover.PICTURE_MS) while (hold())
                val s = state.value
                val shown = s.currentShown
                val pictures = Discover.pictures(shown?.let { server().backdropUrls(it).size } ?: 1)
                if (s.picture + 1 < pictures) state.update { it.copy(picture = it.picture + 1) }
                else { move(Discover.next(s.index, s.picks.size)); return@launch }
            }
        }
    }
}
