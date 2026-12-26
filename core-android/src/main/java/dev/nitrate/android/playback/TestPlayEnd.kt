package dev.nitrate.android.playback

/**
 * A test play's end and its result, whichever comes first: the stretch can end (which closes the
 * player) a moment before [runTestPlay] has seen it and made its result, so the player closes only
 * once both have happened. Main thread only.
 */
class TestPlayEnd {
    private var ended = false
    private var kept = false

    /** The stretch ended: true while the result isn't kept yet, so closing waits for [kept]. */
    fun waits(): Boolean {
        ended = true
        return !kept
    }

    /** The result is kept: true when the stretch has already ended, so the player closes now. */
    fun kept(): Boolean {
        kept = true
        return ended
    }
}
