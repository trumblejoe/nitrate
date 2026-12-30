package dev.raven.android.playlists

import dev.raven.android.words.said
import dev.raven.android.words.string
import dev.raven.core.model.ItemKind
import dev.raven.core.playlists.PlaylistRecord
import dev.raven.core.playlists.PlaylistRuns
import dev.raven.core.playlists.Watchlist
import dev.raven.core.playlists.WatchlistTitle
import dev.raven.core.playlists.WatchlistWords
import dev.raven.core.playlists.Watchlists
import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** What "Move to watchlist" shows now ([MovingTitle]). */
sealed interface MoveStep {
    /** Where it can go: Individual (from a list), the other lists, and a new one. */
    data object Places : MoveStep
    /** Naming a new list. */
    data object Naming : MoveStep
    /** Two places in it, one kept: the one it has where it's going, or the one it's moved with. [name]: where it's going. */
    data class Which(val name: Words, val previous: Progress, val new: Progress) : MoveStep
    data class Done(val said: Words) : MoveStep
}

/** One of the two places in a title to choose between: what it's called, and what choosing it does. */
class Progress(val label: Words, val about: Words, internal val choose: () -> Unit)

/**
 * Moving [title] from Individual ([from] null) or one of the user's watchlists to another, or back, with its place:
 * the same on every app, which only draws the [step]. Where it has a place of its own already
 * and that differs, the user chooses which to keep; only then can moving back change their own marks.
 */
class MovingTitle(
    private val title: WatchlistTitle,
    val from: Watchlist?,
    private val book: WatchlistBook,
    private val playlists: PlaylistPlaying,
    private val scope: CoroutineScope,
) {
    /** Nothing watched, kept as a place on a list is (what it holds decides how a place in it is said). */
    private val blank = PlaylistRecord(PlaylistRuns.listed(title.id, title.kind, "own"))

    private val steps = MutableStateFlow<MoveStep>(MoveStep.Places)
    val step: StateFlow<MoveStep> = steps
    private val working = MutableStateFlow(false)
    /** Something is being read or saved. */
    val busy: StateFlow<Boolean> = working
    private val problem = MutableStateFlow<String?>(null)
    /** Why the last thing asked for wasn't done. */
    val failed: StateFlow<String?> = problem

    /** Whether Individual is offered: from a list, for what the user has a place of their own in. */
    val offersIndividual: Boolean = from != null && title.kind != ItemKind.BOX_SET

    private fun doing(work: suspend () -> Unit) {
        if (working.value) return
        working.value = true
        problem.value = null
        scope.launch {
            try { work() } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { problem.value = e.said() ?: words("server_no_response").string() } finally { working.value = false }
        }
    }

    fun naming() { problem.value = null; steps.value = MoveStep.Naming }

    fun create(name: String) = doing { book.create(name)?.let { move(it) } }

    fun to(list: Watchlist) = doing { move(list) }

    private suspend fun move(list: Watchlist) {
        val entries = playlists.ownEntries(title, fresh = true)
        val own = Watchlists.ownPlace(blank.playlistId, entries, 0)
        val last = if (from == null) playlists.ownLastMs(title, entries) else 0L
        val with = if (from == null) own.copy(lastAtMs = last) else playlists.placeNow(from.run(title)) ?: blank
        val there = if (list.holds(title.id)) playlists.placeNow(list.run(title)) else null
        suspend fun put(place: PlaylistRecord?) {
            book.move(title, from?.id, list.id, place, last)
            steps.value = MoveStep.Done(WatchlistWords.movedTo(title.name, list.name))
        }
        when {
            there == null -> put(with)
            Watchlists.changes(entries, there, with).none -> put(null)
            else -> steps.value = MoveStep.Which(
                Words.plain(list.name),
                Progress(WatchlistWords.previous(Watchlists.placeIn(there, entries)), WatchlistWords.on(list.name)) { doing { put(null) } },
                Progress(WatchlistWords.newPlace(Watchlists.placeIn(with, entries)), from?.let { WatchlistWords.on(it.name) } ?: WatchlistWords.individual) { doing { put(with) } },
            )
        }
    }

    /** Back to Individual: where the user's own progress and the list's differ, they choose; only the list's changes their marks. */
    fun toIndividual() = doing {
        val list = from ?: return@doing
        val entries = playlists.ownEntries(title, fresh = true)
        val own = Watchlists.ownPlace(blank.playlistId, entries, 0)
        val with = playlists.placeNow(list.run(title)) ?: blank
        suspend fun back() {
            book.moveBack(title.id, list.id)
            steps.value = MoveStep.Done(WatchlistWords.movedTo(title.name, WatchlistWords.individual))
        }
        val changes = Watchlists.changes(entries, own, with)
        if (changes.none) back() else steps.value = MoveStep.Which(
            WatchlistWords.individual,
            Progress(WatchlistWords.previous(Watchlists.placeIn(own, entries)), WatchlistWords.marksStay) { doing { back() } },
            Progress(WatchlistWords.newPlace(Watchlists.placeIn(with, entries)), WatchlistWords.changes(changes, title.kind)) { doing { playlists.takeOver(title, entries, with); back() } },
        )
    }

    fun choose(progress: Progress) = progress.choose()

    /** Back from this step to the first; false: there is none, it closes. */
    fun back(): Boolean {
        if (working.value) return true
        if (steps.value !is MoveStep.Which && steps.value != MoveStep.Naming) return false
        problem.value = null
        steps.value = MoveStep.Places
        return true
    }
}
