package dev.nitrate.core.playback

/**
 * Whether to ask again for a picture subtitle handed out as a file, and when. The first ask for a
 * film's PGS makes Jellyfin read the whole file through (every track in it is copied out and kept),
 * which takes minutes for a large one; the server carries on when the asker gives up, and a later
 * ask waits for the same copy. So waiting is normal and never a reason to leave the subtitles out.
 */
object SubtitleFetch {
    /** How long one ask waits for the server before asking again. */
    const val READ_TIMEOUT_MS = 5 * 60_000

    /** After this long in all, the subtitles are given up on (Jellyfin's own limit for a copy is 30 minutes by default). */
    const val GIVE_UP_MS = 35 * 60_000L

    /** Waiting longer than this is said on screen. */
    const val SAY_AFTER_MS = 8_000L

    /** Coming live, the Companion sends something at least every 15 seconds: silence for longer is a lost connection. */
    const val LIVE_TIMEOUT_MS = 45_000

    /** This many failures in a row, and the whole file is asked for instead. */
    const val LIVE_TRIES = 3

    /** Each 500 may be a copy that failed after reading the whole file: not asked for many times over. */
    private const val SERVER_ERRORS = 2

    /**
     * How long to wait before asking again (ms), or null to give up. [code] is the server's answer
     * (null: none came, a timeout or a lost connection), [serverErrors] how many times it has
     * answered 500 so far (this one included), [elapsedMs] the time since the first ask.
     */
    fun askAgainIn(code: Int?, serverErrors: Int, elapsedMs: Long): Long? = when {
        elapsedMs >= GIVE_UP_MS -> null
        // No answer, the Companion still copying, or a proxy in front that stopped waiting (Cloudflare's are 52x).
        code == null || code == 202 || code == 408 || code == 429 || code in 502..504 || code in 520..524 -> 3_000
        code == 500 -> if (serverErrors < SERVER_ERRORS) 5_000 else null
        else -> null
    }
}
