package dev.nitrate.core.diagnostics

import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals

class WatchLogTest {
    @Test fun anEveningReadsAsWhatHappened() {
        val at = 1_798_405_200_000L // 2026-12-27 21:00 UTC
        val none = UserState(played = false, positionMs = 0)
        val text = WatchLog.render(
            listOf(
                WatchLogEntry(at, "said", "i", "The Bear S1:E4", groups = listOf("Movie Night"), before = none),
                WatchLogEntry(at + 60_000, "stopped", "i", "The Bear S1:E4", "Living Room", "Nitrate", listOf("Movie Night"), positionMs = 58_000, completed = false),
                WatchLogEntry(at + 61_000, "changed", "i", "The Bear S1:E4", reason = "PlaybackFinished", before = none, after = UserState(played = true, positionMs = 0, playCount = 1)),
                WatchLogEntry(at + 4 * 3_600_000L, "stopped", "i", null, completed = true, positionMs = 3_661_000, flag = "aftergroup"),
            ),
            offsetMs = -5 * 3_600_000L, days = 3,
        )
        assertEquals(
            """
            Watched marks log, the last 3 days (4 lines, times UTC-05:00)
            1 to look at, marked CHECK

            2026-12-27
            16:00:00  The Bear S1:E4 · The app said this is for Movie Night; own state before: unwatched, plays 0
            16:01:00  The Bear S1:E4 · Stopped at 0:00:58 on Living Room (Nitrate), not to the end, for Movie Night
            16:01:01  The Bear S1:E4 · Own state unwatched, plays 0 -> watched, plays 1 (Jellyfin, as a playback stopped)
            20:00:00  (no longer in the library) i · Stopped at 1:01:01, played to the end, their own
                      CHECK: counted as their own, though they had played it for a group in the twelve hours before
            """.trimIndent(),
            text,
        )
    }
}
