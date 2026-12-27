package dev.nitrate.android.admin

import dev.nitrate.core.MediaServer
import dev.nitrate.core.admin.PlanState
import dev.nitrate.core.admin.TrackDryRun
import dev.nitrate.core.admin.TrackRemovals
import dev.nitrate.core.admin.TrackRules
import dev.nitrate.core.admin.TrackSpace
import dev.nitrate.core.admin.TrackTasks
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
 * The pages of the server's two tasks for unwanted tracks, for both apps: the rules and what the
 * tasks may do (saved as they are changed), what the last check found, one state's files at a time,
 * and what was removed. Made by the page and living as long as it does ([scope]). The tasks
 * themselves are started and stopped as any other scheduled task.
 */
class UnwantedTracksModel(private val server: MediaServer, private val scope: CoroutineScope) {
    data class State(
        /** Null until read. */
        val rules: TrackRules? = null,
        val tasks: TrackTasks = TrackTasks(),
        val run: TrackDryRun? = null,
        /** Which files are listed. */
        val showing: PlanState = PlanState.CHANGE,
        /** Null until read. */
        val removals: TrackRemovals? = null,
        val busy: Boolean = false,
        val error: Throwable? = null,
    ) {
        val running: Boolean get() = run?.running == true

        val removing: Boolean get() = removals?.run?.running == true

        /** What the last check listed can be removed: allowed, finished, and the choices are still the ones it used. */
        val removable: Boolean get() = tasks.allowed && removals != null && !removing && run != null && !running && !run.rulesChanged && run.counts.change > 0

        /** Files of [showing] not listed yet. */
        val more: Boolean get() = run != null && !running && run.files.size < run.counts.of(showing)
    }

    private val state = MutableStateFlow(State())
    val now: StateFlow<State> = state.asStateFlow()
    private var saving: Job? = null

    /** Reads the choices, the last check and what was removed, and follows an undo or removal still going. Called again whenever the task starts or ends. */
    fun open() = ask {
        val tasks = server.trackTasks()
        val rules = server.trackRules()
        state.update { it.copy(rules = rules, tasks = tasks) }
        val run = server.trackDryRun(limit = 0)
        val removals = server.trackRemovals()
        state.update { it.copy(run = run, removals = removals) }
        if (removals.run?.running == true) follow()
        if (run != null && !run.running) show(run.counts.listed.firstOrNull() ?: PlanState.CHANGE)
    }

    /** Changes the rules: shown at once, saved in order. */
    fun change(to: TrackRules) = save({ it.copy(rules = to) }, { it.rules == to }) { server.saveTrackRules(to) }

    /** Changes what the tasks may do, in the same way. */
    fun change(to: TrackTasks) = save({ it.copy(tasks = to) }, { it.tasks == to }) { server.saveTrackTasks(to) }

    private fun save(shown: (State) -> State, latest: (State) -> Boolean, send: suspend () -> Unit) {
        state.update { shown(it).copy(error = null) }
        val before = saving
        saving = scope.launch {
            before?.join()
            // Only the latest choice is sent when several were made while one was saving.
            if (!latest(state.value)) return@launch
            attempt {
                send()
                server.trackDryRun(limit = 0)?.let { r -> state.update { s -> s.copy(run = s.run?.copy(rulesChanged = r.rulesChanged)) } }
            }
        }
    }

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
        const val MISSES = 10
    }
}
