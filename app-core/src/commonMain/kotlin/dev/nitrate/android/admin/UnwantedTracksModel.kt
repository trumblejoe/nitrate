package dev.nitrate.android.admin

import dev.nitrate.core.MediaServer
import dev.nitrate.core.admin.DryRunReach
import dev.nitrate.core.admin.FilePlan
import dev.nitrate.core.admin.PlanState
import dev.nitrate.core.admin.TrackDryRun
import dev.nitrate.core.admin.TrackRemovals
import dev.nitrate.core.admin.TrackRules
import dev.nitrate.core.admin.TrackSpace
import dev.nitrate.core.model.MediaItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The Unwanted tracks page, for both apps: the rules (saved as they are changed), and the dry run
 * with one state's files at a time. Made by the page and living as long as it does ([scope]); the
 * dry run itself goes on at the server when the page is left.
 */
class UnwantedTracksModel(private val server: MediaServer, private val scope: CoroutineScope) {
    data class State(
        /** Null until read. */
        val rules: TrackRules? = null,
        val run: TrackDryRun? = null,
        /** Which files are listed. */
        val showing: PlanState = PlanState.CHANGE,
        /** Null until read, or when this Companion can't remove tracks. */
        val removals: TrackRemovals? = null,
        val busy: Boolean = false,
        /** Titles found for the words typed, films and shows. */
        val found: List<MediaItem> = emptyList(),
        val error: Throwable? = null,
    ) {
        val running: Boolean get() = run?.running == true

        val removing: Boolean get() = removals?.run?.running == true

        /** What the dry run listed can be removed: it is finished, and the rules are still the ones it used. */
        val removable: Boolean get() = removals != null && !removing && run != null && !running && !run.rulesChanged && run.counts.change > 0

        /** Files of [showing] not listed yet. */
        val more: Boolean get() = run != null && !running && run.files.size < run.counts.of(showing)
    }

    private val state = MutableStateFlow(State())
    val now: StateFlow<State> = state.asStateFlow()
    private var watching: Job? = null
    private var saving: Job? = null

    /** Reads the rules and the last dry run, and follows one still going. */
    fun open() = ask {
        val rules = server.trackRules()
        state.update { it.copy(rules = rules) }
        val run = server.trackDryRun(limit = 0)
        val removals = runCatching { server.trackRemovals() }.getOrElse { if (it is CancellationException) throw it; null }
        state.update { it.copy(run = run, removals = removals) }
        if (removals?.run?.running == true) follow()
        if (run?.running == true) watch() else if (run != null) show(run.counts.listed.firstOrNull() ?: PlanState.CHANGE)
    }

    /** Changes the rules: shown at once, saved in order. */
    fun change(to: TrackRules) {
        state.update { it.copy(rules = to, error = null) }
        val before = saving
        saving = scope.launch {
            before?.join()
            // Only the latest choice is sent when several were made while one was saving.
            if (state.value.rules != to) return@launch
            attempt {
                server.saveTrackRules(to)
                server.trackDryRun(limit = 0)?.let { r -> state.update { s -> s.copy(run = s.run?.copy(rulesChanged = r.rulesChanged)) } }
            }
        }
    }

    private var finding: Job? = null

    /** Looks for the films and shows called [words]; nothing for fewer than two letters. */
    fun find(words: String) {
        finding?.cancel()
        val term = words.trim()
        if (term.length < 2) return state.update { it.copy(found = emptyList()) }
        finding = scope.launch {
            delay(TYPING_MS)
            attempt {
                val r = server.search(term)
                state.update { it.copy(found = (r.movies + r.shows).sortedByDescending { t -> t.name.startsWith(term, ignoreCase = true) }.take(FOUND)) }
            }
        }
    }

    /** Starts a dry run of one film or show. */
    fun start(title: MediaItem) = begin(title.id, null)

    /** Starts a dry run over [reach] of library [libraryId] with the rules as they are now. */
    fun start(libraryId: String, reach: DryRunReach) = begin(libraryId, reach.newest)

    private fun begin(id: String, newest: Int?) = ask {
        saving?.join()
        val run = server.startTrackDryRun(id, newest)
        state.update { it.copy(run = run) }
        watch()
    }

    fun stop() = ask { server.stopTrackDryRun() }

    /**
     * Removes what the dry run listed, from [plan]'s file or (null) from every file it said would
     * change. The rules shown when it was confirmed are saved first: the server removes nothing by
     * rules nobody saved, or by any but the ones the dry run used.
     */
    fun remove(plan: FilePlan?) = ask {
        saving?.join()
        val s = state.value
        val run = s.run ?: return@ask
        s.rules?.let { server.saveTrackRules(it) }
        val removals = server.removeTracks(run.startedAt, plan?.itemId)
        state.update { it.copy(removals = removals) }
        follow()
    }

    fun stopRemoving() = ask { server.stopRemovingTracks() }

    /** Puts a changed file's tracks back. */
    fun undo(id: String) = ask {
        val removals = server.undoTrackRemoval(id)
        state.update { it.copy(removals = removals) }
        follow()
    }

    /** Changes how much room removing may take. */
    fun change(space: TrackSpace) = ask {
        val removals = server.saveTrackSpace(space)
        state.update { it.copy(removals = removals) }
    }

    /** Deletes the removed tracks kept for undoing. */
    fun deleteKept() = ask {
        val removals = server.deleteRemovedTracks()
        state.update { it.copy(removals = removals) }
    }

    private var following: Job? = null

    private fun follow() {
        following?.cancel()
        following = scope.launch {
            attempt {
                var missed = 0
                while (true) {
                    delay(POLL_MS)
                    // It can take hours, and goes on at the server: one answer missed doesn't end the watch.
                    val removals = try {
                        server.trackRemovals().also { missed = 0 }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (++missed > MISSES) throw e
                        continue
                    }
                    state.update { it.copy(removals = removals) }
                    if (removals.run?.running != true) {
                        // What was removed is no longer listed.
                        val counts = server.trackDryRun(limit = 0)?.counts ?: break
                        val showing = state.value.showing
                        show(if (counts.of(showing) > 0) showing else counts.listed.firstOrNull() ?: PlanState.CHANGE)
                        break
                    }
                }
            }
        }
    }

    /** Lists the files in [which]. */
    fun show(which: PlanState) = ask {
        state.update { it.copy(showing = which) }
        val run = server.trackDryRun(which)
        if (state.value.showing == which) state.update { it.copy(run = run) }
    }

    /** The next page of the files listed. */
    fun more() {
        if (state.value.busy) return
        ask {
            val s = state.value
            val next = server.trackDryRun(s.showing, start = s.run?.files.orEmpty().size)
            state.update { now -> if (now.showing != s.showing || next?.startedAt != s.run?.startedAt) now else now.copy(run = next?.copy(files = s.run?.files.orEmpty() + next.files)) }
        }
    }

    private fun watch() {
        watching?.cancel()
        watching = scope.launch {
            attempt {
                while (true) {
                    delay(POLL_MS)
                    val run = server.trackDryRun(limit = 0) ?: break
                    state.update { it.copy(run = run) }
                    if (!run.running) {
                        show(run.counts.listed.firstOrNull() ?: PlanState.CHANGE)
                        break
                    }
                }
            }
        }
    }

    private fun ask(what: suspend () -> Unit) {
        scope.launch {
            state.update { it.copy(busy = true, error = null) }
            attempt(what)
            state.update { it.copy(busy = false) }
        }
    }

    private suspend fun attempt(what: suspend () -> Unit) {
        try {
            what()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state.update { it.copy(error = e) }
        }
    }

    private companion object {
        const val POLL_MS = 2_000L
        const val TYPING_MS = 300L
        const val FOUND = 6
        const val MISSES = 10
    }
}
