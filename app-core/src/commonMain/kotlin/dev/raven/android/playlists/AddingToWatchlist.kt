package dev.raven.android.playlists

import dev.raven.android.words.string
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.playlists.PlaylistPlaces
import dev.raven.core.playlists.Watchlist
import dev.raven.core.playlists.WatchlistStart
import dev.raven.core.playlists.WatchlistTitle
import dev.raven.core.playlists.WatchlistWords
import dev.raven.core.playlists.Watchlists
import dev.raven.core.words.Words
import dev.raven.android.words.said
import dev.raven.core.words.words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What "Add to watchlist" shows now ([AddingToWatchlist]). */
sealed interface WatchlistStep {
    /** What there is to start at is being read ([AddingToWatchlist.again] asked for at once). */
    data object Reading : WatchlistStep
    /** The lists, each saying whether the title is on it, and New watchlist. */
    data object Lists : WatchlistStep
    /** Naming a new list. */
    data object Naming : WatchlistStep
    /** It's on [list] already: Start again, Remove. */
    data class There(val list: Watchlist) : WatchlistStep
    /** "Where should … start?", with the [ways] there are. */
    data class Where(val list: Watchlist, val ways: List<WatchlistStart>) : WatchlistStep
    /** The episode (or a set's title) it starts at: by season where there are several (`Watchlists.parts`). */
    data class Choose(val list: Watchlist, val parts: List<Pair<Words?, List<MediaItem>>>) : WatchlistStep
    /** Done, and what was done. */
    data class Done(val said: Words) : WatchlistStep
}

/**
 * Putting [title] on one of the user's watchlists, starting it again there or taking it off, a question at a
 * time: the same on every app, which only draws the [step]. It asks where to start only where there's
 * something to ask: part way through it on their own, or started again.
 */
class AddingToWatchlist(
    private val title: WatchlistTitle,
    private val book: WatchlistBook,
    private val playlists: PlaylistPlaying,
    private val scope: CoroutineScope,
    /** Started again on this list, straight away; null: which list is asked. */
    again: Watchlist? = null,
    /** Put on this list, chosen before the title was; null: which list is asked. */
    onto: Watchlist? = null,
) {
    /** Where it opens: Back from here closes it. */
    private val opensAt = if (again != null || onto != null) WatchlistStep.Reading else WatchlistStep.Lists
    private val steps = MutableStateFlow<WatchlistStep>(opensAt)
    val step: StateFlow<WatchlistStep> = steps
    private val working = MutableStateFlow(false)
    /** Something is being read or saved. */
    val busy: StateFlow<Boolean> = working
    private val problem = MutableStateFlow<String?>(null)
    /** Why the last thing asked for wasn't done. */
    val failed: StateFlow<String?> = problem

    private var entries: List<MediaItem> = emptyList()

    private fun doing(work: suspend () -> Unit) {
        if (working.value) return
        working.value = true
        problem.value = null
        scope.launch {
            try { work() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { problem.value = e.said() ?: words("server_no_response").string() } finally { working.value = false }
        }
    }

    init { if (again != null) again(again) else if (onto != null) doing { offer(onto, always = false) } }

    fun show(step: WatchlistStep) { problem.value = null; steps.value = step }

    /** [list] picked: what can be done there when it's on it, else added (asking where first, if there's something to ask). */
    fun pick(list: Watchlist) {
        if (list.holds(title.id)) show(WatchlistStep.There(list)) else doing { offer(list, always = false) }
    }

    /** A new list called [name], and the title on it. */
    fun create(name: String) = doing { book.create(name)?.let { offer(it, always = false) } }

    fun again(list: Watchlist) = doing { offer(list, always = true) }

    private suspend fun offer(list: Watchlist, always: Boolean) {
        entries = playlists.ownEntries(title)
        val under = Watchlists.asksWhere(entries)
        val ways = listOfNotNull(
            WatchlistStart.BEGINNING, WatchlistStart.MY_PLACE.takeIf { under }, WatchlistStart.CHOOSE.takeIf { entries.size > 1 },
        )
        if ((under || always) && ways.size > 1) steps.value = WatchlistStep.Where(list, ways) else put(list, null, 0)
    }

    fun start(list: Watchlist, way: WatchlistStart) = when (way) {
        WatchlistStart.BEGINNING -> doing { put(list, null, 0) }
        WatchlistStart.MY_PLACE -> PlaylistPlaces.nextUp(entries).let { doing { put(list, it?.id, it?.user?.positionMs ?: 0) } }
        WatchlistStart.CHOOSE -> show(WatchlistStep.Choose(list, Watchlists.parts(entries)))
    }

    fun startAt(list: Watchlist, item: MediaItem) = doing { put(list, item.id, 0) }

    private suspend fun put(list: Watchlist, fromId: String?, resumeMs: Long) {
        book.add(list.id, title, fromId, resumeMs)
        steps.value = WatchlistStep.Done(WatchlistWords.added(title.name, list.name))
    }

    fun remove(list: Watchlist) = doing {
        book.remove(list.id, title.id)
        steps.value = WatchlistStep.Done(WatchlistWords.removed(title.name, list.name))
    }

    /** Back from this step to the one before it; false: there is none, it closes. */
    fun back(): Boolean {
        if (opensAt == WatchlistStep.Reading && steps.value !is WatchlistStep.Choose) return false
        val to = when (val s = steps.value) {
            is WatchlistStep.Naming, is WatchlistStep.There -> WatchlistStep.Lists
            is WatchlistStep.Where -> if (s.list.holds(title.id)) WatchlistStep.There(s.list) else WatchlistStep.Lists
            is WatchlistStep.Choose -> WatchlistStep.Where(s.list, listOfNotNull(WatchlistStart.BEGINNING, WatchlistStart.MY_PLACE.takeIf { Watchlists.asksWhere(entries) }, WatchlistStart.CHOOSE))
            else -> return false
        }
        show(to)
        return true
    }

    companion object {
        /** Whether [item]'s page offers it. */
        fun offered(item: MediaItem): Boolean = Watchlists.titleOf(item) != null && item.kind != ItemKind.LIBRARY
    }
}
