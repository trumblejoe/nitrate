package dev.raven.core.playback

import kotlin.math.abs

/**
 * Notices playback landing somewhere else in the title with nobody having skipped: a converted
 * stream once went on from 0:39 straight into 1:18, as if that came next. Fed the player's position
 * twice a second and told of every move that was asked for ([moved]); a position further than
 * [LEAP_MS] from where playing on could have brought it is a leap. It says what to do ([Then]), and
 * until that's done [good] gives the last position that was right, so the false one is never saved.
 *
 * Times are a clock that never steps (not the time of day). Not for live channels, whose positions
 * move with their window, nor for a file that can't be skipped through.
 */
class LeapWatch {
    /** What to do about a leap. */
    enum class Then {
        /** Load the same stream again from the last good position. */
        RELOAD,
        /** The same place leaped again: a new stream from the server. */
        NEW_STREAM,
        /** It's in the file, or nothing helped: play on, so it can't go round in circles. */
        PLAY_ON,
    }

    data class Leap(val fromMs: Long, val toMs: Long, val then: Then)

    private var last = NONE
    private var lastAt = 0L
    private var spot = NONE
    private var triesHere = 0
    private var tries = 0

    /** Another title: nothing of the last one counts. */
    fun reset() {
        last = NONE
        spot = NONE
        triesHere = 0
        tries = 0
    }

    /** The position was changed on purpose (a skip, a start, a reload): it's right from here. */
    fun moved(positionMs: Long, atMs: Long) {
        last = positionMs
        lastAt = atMs
    }

    /** [positionMs], or the last good position when it can't be right. */
    fun good(positionMs: Long, atMs: Long, speed: Float = 1f): Long = if (leaped(positionMs, atMs, speed)) last else positionMs

    /** The player is at [positionMs]: a leap to act on, or null. [converted]: the server makes the stream, so a new one may differ. */
    fun look(positionMs: Long, atMs: Long, speed: Float = 1f, converted: Boolean): Leap? {
        if (!leaped(positionMs, atMs, speed)) {
            moved(positionMs, atMs)
            return null
        }
        val from = last
        if (spot != NONE && abs(from - spot) <= SAME_SPOT_MS) triesHere++ else { spot = from; triesHere = 1 }
        tries++
        val then = when {
            tries > MOST_TRIES -> Then.PLAY_ON
            triesHere == 1 -> Then.RELOAD
            triesHere == 2 && converted -> Then.NEW_STREAM
            else -> Then.PLAY_ON
        }
        if (then == Then.PLAY_ON) moved(positionMs, atMs)
        return Leap(from, positionMs, then)
    }

    // Waiting for data or paused, it stays behind the clock: only ahead of it, or backwards, is a leap.
    private fun leaped(positionMs: Long, atMs: Long, speed: Float): Boolean {
        if (last == NONE) return false
        val furthest = last + ((atMs - lastAt).coerceAtLeast(0) * speed.coerceAtLeast(1f)).toLong()
        return positionMs > furthest + LEAP_MS || positionMs < last - LEAP_MS
    }

    companion object {
        /** Smaller steps are a file's own uneven timing, which reloading wouldn't change. */
        const val LEAP_MS = 10_000L

        /** Leaps from within this of each other are the same place. */
        const val SAME_SPOT_MS = 30_000L

        /** In one title: past this it's the title's own timing, and each reload only costs a wait. */
        const val MOST_TRIES = 6
        private const val NONE = Long.MIN_VALUE
    }
}
