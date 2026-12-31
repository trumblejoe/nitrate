package dev.raven.core.playback

/**
 * Where the Skip button lands: on a full frame near the end of the skipped part, so that it plays at
 * once. A decoder can only begin at a full frame, and between two everything from the one before is
 * loaded and decoded unseen: 9 seconds, for 10-bit H.264 in Raven's decoder on a Fire TV Stick.
 */
object SkipLanding {
    /**
     * The full frame before is gone back to from at most this far: the skipped part's last moments show,
     * nothing after it is missed. Less than what the Skip button is still offered for ([PlaybackMoments.skippable])
     * and than what counts as going back into it ([dev.raven.core.companion.SkipWatch]).
     */
    const val MOST_BACK_MS = 2_000L

    /** Else the next one is gone on to from at most this far: that much of the title is missed. */
    const val MOST_ON_MS = 1_000L

    /** From [askedMs], with the full frames around it at [beforeMs] and [afterMs] (null: none, or not known); [askedMs] itself with neither near. */
    fun of(askedMs: Long, beforeMs: Long?, afterMs: Long?): Long =
        beforeMs?.takeIf { it <= askedMs && askedMs - it <= MOST_BACK_MS }
            ?: afterMs?.takeIf { it >= askedMs && it - askedMs <= MOST_ON_MS }
            ?: askedMs
}
