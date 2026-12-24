package dev.nitrate.desktop

import dev.nitrate.android.playback.ThemeMusic
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ThemeSong
import dev.nitrate.desktop.mpv.LibMpvPlayer
import dev.nitrate.desktop.mpv.MpvApi
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * A title's theme music behind its details page, as on Android and iOS: quiet, faded in and out,
 * the same song kept from a series to its seasons and episodes, stopped when leaving the details
 * pages, when playback starts and while the window is minimised. Played by an mpv of its own with
 * sound only, made for a song and let go after it, so nothing holds the sound output for the player.
 */
class DesktopThemeMusic(
    private val server: MediaServer,
    /** A new mpv, not started; null where there is no libmpv (then nothing plays). */
    private val mpv: () -> MpvApi?,
    private val windows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true),
    // Everything below happens on one thread at a time and in order; mpv's calls wait, so never the window's.
    dispatcher: CoroutineDispatcher = Dispatchers.IO.limitedParallelism(1),
) : ThemeMusic {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private var player: MpvApi? = null
    private var playingSong: String? = null
    private var level = 0.0
    private var owner: String? = null
    private var stopJob: Job? = null
    private var startJob: Job? = null
    private var backgrounded: String? = null

    /** The songs found, for this run; a title without one is asked about again, as its copy may have been made since. */
    private val songs = mutableMapOf<String, ThemeSong>()

    override fun show(itemId: String) {
        scope.launch { showNow(itemId) }
    }

    private fun showNow(itemId: String) {
        owner = itemId
        stopJob?.cancel()
        startJob?.cancel()
        startJob = scope.launch {
            val song = songs[itemId] ?: runCatching { server.themeSong(itemId) }.getOrNull()?.also { songs[itemId] = it }
            when {
                song == null -> fadeOut()
                // The same song still going, perhaps caught as it faded: back to its level.
                song.key == playingSong && player != null -> fadeTo(LEVEL, FADE_IN_MS)
                else -> start(song)
            }
        }
    }

    override fun hide(itemId: String) {
        scope.launch {
            if (owner != itemId) return@launch
            owner = null
            stopJob?.cancel()
            stopJob = scope.launch {
                delay(HANDOVER_MS)
                if (owner == null) fadeOut()
            }
        }
    }

    override fun stop() {
        scope.launch { stopNow() }
    }

    private fun stopNow() {
        owner = null
        startJob?.cancel()
        stopJob?.cancel()
        stopJob = scope.launch { fadeOut() }
    }

    override fun onAppHidden() {
        scope.launch {
            backgrounded = owner
            stopNow()
        }
    }

    override fun onAppShown() {
        scope.launch {
            backgrounded?.let(::showNow)
            backgrounded = null
        }
    }

    override fun release() = stop()

    private suspend fun start(song: ThemeSong) {
        fadeOut()
        val p = runCatching { mpv() }.getOrNull() ?: return
        options().forEach { (name, value) -> p.setOption(name, value) }
        if (p.initialize() < 0) {
            p.destroy()
            return
        }
        player = p
        playingSong = song.key
        level = 0.0
        p.command("change-list", "http-header-fields", "append", "Authorization: ${server.authorizationHeader()}")
        // From after a service's logo it starts with, each time round: loop-file alone goes back to
        // the file's very start, so an A-B loop, its end past any song's, takes the end instead.
        if (song.playFromMs > 0) {
            val from = LibMpvPlayer.formatSeconds(song.playFromMs / 1000.0)
            p.setProperty("start", from)
            p.setProperty("ab-loop-a", from)
            p.setProperty("ab-loop-b", PAST_THE_END)
        }
        p.command("loadfile", song.url, "replace")
        fadeTo(LEVEL, FADE_IN_MS)
    }

    private fun options(): List<Pair<String, String>> = buildList {
        listOf("config", "terminal", "load-scripts", "ytdl", "osc", "input-default-bindings", "vid", "sid", "audio-display").forEach { add(it to "no") }
        add("vo" to "null")
        add("idle" to "yes")
        add("loop-file" to "inf")
        add("volume" to "0")
        // The name in Windows' volume mixer.
        add("audio-client-name" to "Nitrate")
        if (windows) add("ao" to "wasapi")
    }

    private suspend fun fadeOut() {
        val p = player ?: return
        fadeTo(0.0, FADE_OUT_MS)
        player = null
        playingSong = null
        p.destroy()
    }

    private suspend fun fadeTo(target: Double, ms: Long) {
        val from = level
        if (from == target) return
        for (step in 1..FADE_STEPS) {
            level = from + (target - from) * step / FADE_STEPS
            player?.setProperty("volume", mpvVolume(level))
            delay(ms / FADE_STEPS)
        }
    }

    internal companion object {
        /** How loud, of the song's own level (as on Android). */
        const val LEVEL = 0.3
        const val FADE_STEPS = 12
        const val FADE_IN_MS = 1_500L
        const val FADE_OUT_MS = 700L
        /** In seconds: a day. */
        const val PAST_THE_END = "86400"
        /** Long enough to open the next details page without the music stopping. */
        const val HANDOVER_MS = 700L

        /** mpv's volume is cubic (50 is an eighth of the level): the number that gives [level]. */
        fun mpvVolume(level: Double): String = LibMpvPlayer.formatSeconds(100 * Math.cbrt(level))
    }
}
