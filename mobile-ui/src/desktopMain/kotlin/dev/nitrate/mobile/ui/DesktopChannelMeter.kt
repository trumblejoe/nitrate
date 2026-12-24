package dev.nitrate.mobile.ui

import dev.nitrate.core.playback.ChannelLevel
import dev.nitrate.core.playback.ChannelMeters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The channel levels in the player's Info, from mpv ([MpvPlayer.soundLevels]): read off the UI
 * thread only while [listening], since asking mpv can wait for it (a jump, a file opening).
 *
 * mpv measures sound as it's handed to the output, about [LEAD_MS] before it's heard, so each
 * reading is kept and shown that much later.
 */
class DesktopChannelMeter(
    private val player: MpvPlayer,
    private val scope: CoroutineScope,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Reading(val atMs: Long, val levels: List<ChannelLevel>)

    private val readings = ArrayDeque<Reading>()
    private var job: Job? = null

    private val _layout = MutableStateFlow<String?>(null)

    /** How the measured channels are laid out ("5.1", "3.1"), as mpv names it. */
    val layout: StateFlow<String?> = _layout

    var listening: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            job?.cancel()
            synchronized(readings) { readings.clear() }
            job = if (!value) null else scope.launch(Dispatchers.IO) {
                while (isActive) {
                    read()
                    delay(READ_EVERY_MS)
                }
            }
            player.measureSound(value)
        }

    /** One look at mpv's levels, kept under the time it was taken. */
    fun read() {
        val state = player.state.value
        val sound = player.soundLevels()
        if (sound == null) {
            // Sent untouched, or nothing measured yet.
            synchronized(readings) { readings.clear() }
            return
        }
        val at = now()
        synchronized(readings) {
            // Paused or waiting, mpv keeps giving its last block: nothing is heard.
            val still = state.paused || state.buffering || state.ended
            readings.addLast(Reading(at, if (still) sound.levels.map { SILENT } else sound.levels))
            while (readings.first().atMs < at - LEAD_MS - ChannelMeters.PEAK_HOLD_MS) readings.removeFirst()
        }
        _layout.value = sound.layout
    }

    /** Each channel's level as it's heard now, its peak the highest of the last [ChannelMeters.PEAK_HOLD_MS]; null while there's nothing to measure. */
    fun levels(): List<ChannelLevel>? = synchronized(readings) {
        val heard = now() - LEAD_MS
        val latest = readings.lastOrNull { it.atMs <= heard } ?: return null
        val recent = readings.filter { it.atMs in heard - ChannelMeters.PEAK_HOLD_MS..heard && it.levels.size == latest.levels.size }
        latest.levels.mapIndexed { c, l -> l.copy(peakDb = recent.maxOfOrNull { it.levels[c].peakDb } ?: l.peakDb) }
    }

    companion object {
        /** How far mpv's filters run ahead of what's heard: its own sound buffer (0.2 s) and about a block. */
        const val LEAD_MS = 250L

        /** Twice for each of mpv's 50 ms blocks, so none is missed. */
        private const val READ_EVERY_MS = 25L
        private val SILENT = ChannelLevel(-120.0, -120.0)
    }
}
