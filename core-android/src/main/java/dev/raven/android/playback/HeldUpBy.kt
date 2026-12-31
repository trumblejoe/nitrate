package dev.raven.android.playback

import android.os.Looper
import android.os.SystemClock

/**
 * What the app's main thread was doing while it couldn't answer: looks at it from a thread of its own,
 * only while it is overdue, so a hold-up in the playback log says what caused it. The names are as R8
 * left them in a release; `retrace` with that release's mapping (kept by release.yml) gives them back.
 */
internal class HeldUpBy(
    private val overdueMs: Long = 150,
    private val everyMs: Long = 60,
    private val main: Thread = Looper.getMainLooper().thread,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) {
    @Volatile private var answeredAt = now()
    @Volatile private var stopped = false
    private val seen = mutableListOf<List<String>>()

    private val thread = Thread({
        while (!stopped) {
            try { Thread.sleep(everyMs) } catch (_: InterruptedException) { break }
            if (now() - answeredAt < overdueMs) continue
            val stack = main.stackTrace.map { it.toString() }
            synchronized(seen) { if (!stopped && seen.size < MOST_LOOKS) seen += stack }
        }
    }, "held-up-by").apply { isDaemon = true; priority = Thread.MIN_PRIORITY + 1; start() }

    /** The main thread is here now. */
    fun answered() { answeredAt = now() }

    /** What it was seen doing since last asked, the most often seen first. */
    fun taken(): List<String> = synchronized(seen) { seen.toList().also { seen.clear() } }.let(::summary)

    fun stop() { stopped = true; thread.interrupt() }

    companion object {
        private const val MOST_LOOKS = 40
        private const val MOST_SAID = 3
        private const val FRAMES = 14
        private val PLUMBING = listOf("java.lang.reflect.", "com.android.internal.os.", "android.app.ActivityThread.main", "android.os.Looper.", "dalvik.")

        /** The looks as lines: each different place once, with how often it was seen; the innermost calls first. */
        fun summary(looks: List<List<String>>): List<String> =
            looks.map { look -> look.filterNot { f -> PLUMBING.any(f::startsWith) }.take(FRAMES) }.filter { it.isNotEmpty() }
                // The same work a moment later differs in its innermost calls only.
                .groupBy { it.takeLast(FRAMES / 2) }.values.sortedByDescending { it.size }.take(MOST_SAID)
                .map { same -> "${same.size} of ${looks.size} looks: ${same.first().joinToString(" < ")}" }
    }
}
