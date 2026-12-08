package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/** Why "Lower the quality" is offered, in the player's words: the network ([NetworkShortfall]) or the server ([ServerBehind.Reason]). */
interface LowerReason {
    /** "Peaks at 120 Mbps · network about 94", for the TV's banner. */
    val headline: dev.nitrate.core.words.Words

    /** A few words, where there's little room (the phone's prompt). */
    val short: dev.nitrate.core.words.Words
}

/**
 * The server converting slower than the film plays, so the player runs dry whatever the network
 * does: every reading in a row ([NEEDED]) converts below the film's frame rate, and, where the
 * server says how far it got, it's under [AHEAD_MS] ahead of where the player is (a server that
 * throttles itself once far enough ahead converts at about the film's rate on purpose, and isn't
 * behind). Offers a lower quality (the server then converts smaller, which is faster); never
 * lowers by itself, and never counts the network.
 */
object ServerBehind {
    /** Readings in a row (five seconds apart) before it's offered. */
    const val NEEDED = 3

    /** Converted this far ahead of the player, it's keeping up for now. */
    const val AHEAD_MS = 20_000L

    data class Reason(val fps: Float, val filmFps: Float) : LowerReason {
        override val headline: Words get() = words("behind_headline", fps.toInt(), formatFps(filmFps))
        override val short: Words get() = words("behind_short")
    }

    /** Why it's behind, from the latest readings (oldest first); null while it keeps up or can't be told. */
    fun behind(readings: List<ServerConversion>, filmFps: Float?, durationMs: Long?, positionMs: Long): Reason? {
        val film = filmFps?.takeIf { it > 0 } ?: return null
        val last = readings.takeLast(NEEDED)
        if (last.size < NEEDED || last.any { it.videoDirect != false }) return null
        if (last.any { (it.fps ?: return null) <= 0f || it.fps >= film }) return null
        val latest = last.last()
        val ahead = latest.completion?.takeIf { durationMs != null && durationMs > 0 }?.let { (it / 100.0 * durationMs!!).toLong() - positionMs }
        if (ahead != null && ahead >= AHEAD_MS) return null
        return Reason(latest.fps!!, film)
    }

    private fun formatFps(fps: Float): String {
        val r = kotlin.math.round(fps * 1000) / 1000
        return if (r == r.toInt().toFloat()) r.toInt().toString() else r.toString()
    }
}
