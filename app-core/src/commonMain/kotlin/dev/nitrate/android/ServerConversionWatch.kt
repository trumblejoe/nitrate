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
    private val _behind = MutableStateFlow<dev.nitrate.core.playback.ServerBehind.Reason?>(null)

    /** The server converting slower than the film plays ([dev.nitrate.core.playback.ServerBehind]), once per play; null otherwise. */
    val behind: StateFlow<dev.nitrate.core.playback.ServerBehind.Reason?> = _behind
    private var job: Job? = null

    /**
     * Follows [plan] (a new play, a track change, a conversion); nothing for a file played as it is
     * or a download. [positionMs] and [durationMs] say where the player is, to tell a server that's
     * behind from one that's merely throttling itself.
     */
    fun follow(plan: PlaybackPlan?, local: Boolean = false, positionMs: () -> Long = { 0L }, durationMs: () -> Long? = { null }) {
        job?.cancel()
        _report.value = null
        _behind.value = null
        if (plan == null || local || plan.method == PlayMethod.DIRECT_PLAY) return
        val film = plan.source.streams.firstOrNull { it.kind == dev.nitrate.core.model.StreamKind.VIDEO }?.frameRate
        job = scope.launch {
            delay(3_000)
            val readings = ArrayDeque<ServerConversion>()
            var told = false
            while (isActive) {
                runCatching { server.serverConversion(plan.playSessionId) }.getOrNull()?.let { r ->
                    _report.value = r
                    readings.addLast(r)
                    if (readings.size > dev.nitrate.core.playback.ServerBehind.NEEDED) readings.removeFirst()
                    if (!told) dev.nitrate.core.playback.ServerBehind.behind(readings.toList(), film, durationMs(), positionMs())?.let {
                        told = true
                        _behind.value = it
                    }
                }
                delay(5_000)
            }
        }
    }

    /** The offer answered or put aside. */
    fun clearBehind() {
        _behind.value = null
    }

    fun stop() {
        job?.cancel()
        _report.value = null
        _behind.value = null
    }
}
