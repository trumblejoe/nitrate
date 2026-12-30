package dev.raven.core.playback

/** Who moved the playback, for the playback log. */
enum class SkipBy(val said: String) {
    CONTROLS("the player's controls"), // English on purpose: the playback log
    ANOTHER_DEVICE("a phone or another app"), // English on purpose: the playback log
    SKIP_BUTTON("the Skip button"), // English on purpose: the playback log
    CREDIT_SCENES("scenes in the credits"), // English on purpose: the playback log
    GROUP("the group"), // English on purpose: the playback log
    RAVEN("Raven itself"), // English on purpose: the playback log
}

/**
 * The log's lines for skips: from where, to where and by whom. Presses following each other within
 * [TOGETHER_MS] are one line (holding fast-forward would otherwise push everything else out).
 */
class SkipLog {
    /** [text]: the line; [replaces]: it takes the place of the line before, if that is still the log's last. */
    data class Line(val text: String, val replaces: String?)

    private var by: SkipBy? = null
    private var from = 0L
    private var to = 0L
    private var at = 0L
    private var count = 0
    private var line: String? = null

    /** Null for a move not worth a line: Raven setting the sound up again where it is. */
    fun skipped(fromMs: Long, toMs: Long, by: SkipBy, atMs: Long): Line? {
        if (by == SkipBy.RAVEN && kotlin.math.abs(toMs - fromMs) < SMALL_MS) return null
        val goesOn = line != null && this.by == by && atMs - at <= TOGETHER_MS && (toMs >= fromMs) == (to >= from)
        val before = line.takeIf { goesOn }
        if (goesOn) count++ else { from = fromMs; count = 1 }
        this.by = by
        to = toMs
        at = atMs
        val text = "Skip ${filmTime(from)} -> ${filmTime(to)} by ${by.said}" + if (count > 1) " ($count in a row)" else "" // English on purpose: the playback log
        line = text
        return Line(text, before)
    }

    companion object {
        const val TOGETHER_MS = 2_000L
        const val SMALL_MS = 1_000L

        /** "0:39:18", as the logs write a place in a title. */
        fun filmTime(ms: Long): String {
            val s = ms.coerceAtLeast(0) / 1000
            fun two(n: Long) = n.toString().padStart(2, '0')
            return "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}"
        }
    }
}
