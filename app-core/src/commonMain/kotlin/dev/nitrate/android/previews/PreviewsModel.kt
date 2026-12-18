package dev.nitrate.android.previews

import dev.nitrate.android.themes.ThemeVideo
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.previews.Previews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Previews page for both apps (core `previews/Previews`): the titles with trailers, asked once
 * as the page opens (without the titles locked on this device), and the one playing now. A title's
 * trailer file is found as it comes up and played as it is; when it ends the next title follows.
 * A title whose trailer can't play here (web only, or a file that fails) shows its artwork for
 * [Previews.STILL_MS] and then moves on, unless [hold] says someone is choosing something on it.
 * One per app (`AppContainer.previews`): each visit [open]s it afresh (a new order) and [close]s it on leaving.
 */
class PreviewsModel(private val server: () -> dev.nitrate.core.MediaServer, private val shown: suspend (List<MediaItem>) -> List<MediaItem>, private val scope: CoroutineScope) {
    data class State(
        val titles: List<MediaItem> = emptyList(),
        val index: Int = 0,
        /** Still asking for the titles. */
        val loading: Boolean = true,
        /** The trailer playing now, or null (still looking, or none that plays here). */
        val video: ThemeVideo? = null,
        /** The trailer for the title now didn't play (or there is no file): its artwork stays a while. */
        val still: Boolean = false,
    ) {
        val current: MediaItem? get() = titles.getOrNull(index)
    }

    private val state = MutableStateFlow(State())
    val now: StateFlow<State> = state.asStateFlow()
    private var finding: Job? = null
    private var waiting: Job? = null
    private var fixed = false

    /** Whether the page wants the title now kept (a button focused or tapped recently): the still wait starts again. */
    var hold: () -> Boolean = { false }

    /** The page opened: asks for the titles, in a new order each visit. */
    fun open() {
        if (fixed) return
        close()
        finding = scope.launch {
            val found = runCatching { server().titlesWithTrailers(Previews.TITLES) }.getOrDefault(emptyList())
            val allowed = runCatching { shown(found) }.getOrDefault(emptyList())
            state.value = State(titles = Previews.order(allowed), loading = false)
            show(0)
        }
    }

    /** The page went: nothing more is asked and nothing waits. */
    fun close() {
        if (fixed) return
        finding?.cancel()
        waiting?.cancel()
        state.value = State()
    }

    /** Screenshot tests: the page as given, left as it is. */
    fun showForTests(s: State) { fixed = true; state.value = s }

    fun next() = show(Previews.next(state.value.index, state.value.titles.size))
    fun previous() = show(Previews.previous(state.value.index, state.value.titles.size))

    /** The trailer reached its end. */
    fun ended() = next()

    /** The trailer couldn't play: the artwork stays a while. */
    fun failed() {
        state.update { it.copy(video = null, still = true) }
        waitThenMove()
    }

    private fun show(index: Int) {
        val title = state.value.titles.getOrNull(index)
        state.update { it.copy(index = index, video = null, still = false) }
        finding?.cancel()
        waiting?.cancel()
        title ?: return
        finding = scope.launch {
            val server = server()
            val trailer = if (Previews.playsHere(title)) runCatching { server.localTrailers(title.id).firstOrNull() }.getOrNull() else null
            val url = trailer?.let { server.themeVideoUrl(it.id) }
            if (url == null) failed()
            else state.update { it.copy(video = ThemeVideo(url, mapOf("Authorization" to server.authorizationHeader()), trailer = true)) }
        }
    }

    private fun waitThenMove() {
        waiting?.cancel()
        val at = state.value.index
        waiting = scope.launch {
            do delay(Previews.STILL_MS) while (hold())
            if (state.value.index == at) next()
        }
    }
}
