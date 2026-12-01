package dev.nitrate.android

import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.playback.ServerConversion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * What the server says it's doing with a play while it converts or repackages it, asked every few
 * seconds ([MediaServer.serverConversion]; with the Companion, each part as it really is), for the
 * players that don't follow it themselves (iPhone, Windows) to show in Info. Android's
 * PlaybackSession has its own (it also logs it).
 */
class ServerConversionWatch(private val server: MediaServer, private val scope: CoroutineScope) {
    private val _report = MutableStateFlow<ServerConversion?>(null)
    val report: StateFlow<ServerConversion?> = _report
    private var job: Job? = null

    /** Follows [plan] (a new play, a track change, a conversion); nothing for a file played as it is or a download. */
    fun follow(plan: PlaybackPlan?, local: Boolean = false) {
        job?.cancel()
        _report.value = null
        if (plan == null || local || plan.method == PlayMethod.DIRECT_PLAY) return
        job = scope.launch {
            delay(3_000)
            while (isActive) {
                runCatching { server.serverConversion(plan.playSessionId) }.getOrNull()?.let { _report.value = it }
                delay(5_000)
            }
        }
    }

    fun stop() {
        job?.cancel()
        _report.value = null
    }
}
