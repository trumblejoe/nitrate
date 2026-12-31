package dev.raven.android.marks

import dev.raven.core.MediaServer
import dev.raven.core.diagnostics.MarksCopies
import dev.raven.core.diagnostics.MarksJob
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
 * "Restore my marks" as every app shows it: the copies, and the one being compared or restored. It
 * belongs to the app, not the page: a restore is followed to its end with the page closed, so the
 * pages load again ([onRestored]) when the marks have changed.
 */
class MarksRestoring(private val server: MediaServer, private val scope: CoroutineScope, private val onRestored: suspend () -> Unit) {
    data class State(
        /** Null while loading. */
        val copies: Result<MarksCopies>? = null,
        val job: MarksJob? = null,
        /** The server no longer knows of the job (it restarted), or couldn't be asked. */
        val interrupted: Boolean = false,
    )

    private val now = MutableStateFlow(State())
    val state: StateFlow<State> = now.asStateFlow()
    private var following: Job? = null
    private var asking: Job? = null

    /** The page opens: the copies are read again; a restore under way shows as it is. */
    fun open() {
        if (now.value.job?.stage != MarksJob.Stage.RESTORING) now.value = State()
        ask {
            val copies = server.marksCopies()
            now.update { it.copy(copies = Result.success(copies)) }
            if (now.value.job == null) copies.job?.takeIf { it.stage == MarksJob.Stage.RESTORING }?.let(::follow)
        }
    }

    /** Has the server compare [copyId] with the marks now. */
    fun look(copyId: String) = ask { follow(server.lookAtMarks(copyId)) }

    /** Restores the copy that was compared. */
    fun restore() {
        val ready = now.value.job?.takeIf { it.stage == MarksJob.Stage.READY } ?: return
        ask { follow(server.restoreMarks(ready.copyId)) }
    }

    /** Back to the copies, except from a restore under way. */
    fun back() {
        if (now.value.job?.stage == MarksJob.Stage.RESTORING) return
        asking?.cancel()
        following?.cancel()
        now.update { it.copy(job = null, interrupted = false) }
    }

    /** Gives the copies of [accountId], no longer on the server, to the account of the same name (admins). */
    fun handOver(accountId: String) = ask { val copies = server.handOverMarks(accountId); now.update { it.copy(copies = Result.success(copies)) } }

    /** Another account: nothing of this one's stays. */
    fun clear() {
        asking?.cancel()
        following?.cancel()
        now.value = State()
    }

    private fun ask(what: suspend () -> Unit) {
        asking?.cancel()
        asking = scope.launch {
            try { what() } catch (e: CancellationException) { throw e } catch (e: Exception) { now.update { it.copy(copies = Result.failure(e), job = null) } }
        }
    }

    private fun follow(begun: MarksJob) {
        following?.cancel()
        now.update { it.copy(job = begun, interrupted = false) }
        following = scope.launch {
            var job = begun
            var misses = 0
            while (job.working) {
                delay(POLL_MS)
                val answer = try { Result.success(server.marksJob()) } catch (e: CancellationException) { throw e } catch (e: Exception) { Result.failure(e) }
                if (answer.isFailure && ++misses < MISSES) continue
                val next = answer.getOrNull()
                if (next == null) { now.update { it.copy(job = null, interrupted = true) }; break }
                misses = 0
                job = next
                now.update { it.copy(job = next) }
            }
            // However it ended, some marks may have changed.
            if (begun.stage != MarksJob.Stage.RESTORING && begun.stage != MarksJob.Stage.DONE) return@launch
            onRestored()
            // With the copy made just before it.
            try { server.marksCopies().let { c -> now.update { it.copy(copies = Result.success(c)) } } } catch (e: CancellationException) { throw e } catch (_: Exception) { }
        }
    }

    private companion object {
        const val POLL_MS = 1_000L
        const val MISSES = 5
    }
}
