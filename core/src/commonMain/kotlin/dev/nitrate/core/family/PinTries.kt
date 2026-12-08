package dev.nitrate.core.family

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
/**
 * How long a PIN pad waits after wrong tries, so a PIN can't be guessed by trying them all: the
 * first [FREE] tries are free, then 30 seconds, doubling with each wrong try to at most 15 minutes.
 * A right PIN clears it. Counted on the device (kept with the PINs), so restarting the app doesn't.
 */
object PinTries {
    const val FREE = 5
    private const val FIRST_WAIT_MS = 30_000L
    private const val LONGEST_WAIT_MS = 15 * 60_000L

    /** The wait after [fails] wrong tries in a row. */
    fun waitAfter(fails: Int): Long {
        if (fails < FREE) return 0
        val doublings = (fails - FREE).coerceAtMost(10)
        return (FIRST_WAIT_MS shl doublings).coerceAtMost(LONGEST_WAIT_MS)
    }

    /** "Try again in 30 seconds", "Try again in 4 minutes". */
    fun message(waitMs: Long): Words {
        val seconds = ((waitMs + 999) / 1000).coerceAtLeast(1).toInt()
        return if (seconds < 90) plural("pin_wait_seconds", seconds, seconds)
        else ((seconds + 59) / 60).let { plural("pin_wait_minutes", it, it) }
    }
}
