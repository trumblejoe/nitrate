package dev.raven.core.jellyfin

import dev.raven.core.diagnostics.MarksChanges
import dev.raven.core.diagnostics.MarksJob
import dev.raven.core.diagnostics.WatchLog
import dev.raven.core.diagnostics.WatchLogEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Companion's copies of the user's own marks, as it answers them. */
class MarksCopiesClientTest {
    @Test fun copiesAndTheJobAreRead() {
        val m = JellyfinJson.decodeFromString<MarksDto>(
            """{"Copies":[{"Id":"1798690000000","At":1798690000000,"BeforeRestore":true,"Watched":12,"Resuming":3,"Favorites":4}],
                "Job":{"Id":"1798690000000","Stage":"ready","Total":5,"Done":0,"Changes":{"Watched":1,"Unwatched":2,"Resume":1,"Favorites":1,"Other":0,"Played":6,"Missing":7},"Failed":0},
                "Left":[{"Account":"0f1e2d3c4b5a69788796a5b4c3d2e1f0","Name":"Sam","Copies":3,"NewestAt":5}]}""",
        ).toModel()
        assertEquals(listOf(12, 3, 4), m.copies.single().let { listOf(it.watched, it.resuming, it.favourites) })
        assertTrue(m.copies.single().beforeRestore)
        assertEquals(MarksJob("1798690000000", MarksJob.Stage.READY, 5, 0, MarksChanges(1, 2, 1, 1, 0, 6, 7)), m.job)
        assertEquals("0f1e2d3c-4b5a-6978-8796-a5b4c3d2e1f0", m.left.single().accountId)
    }

    @Test fun theLogSaysSoInOneLine() {
        val text = WatchLog.render(listOf(WatchLogEntry(0, "restored", "00000000-0000-0000-0000-000000000000", null, reason = "2026-12-30 04:00 UTC")), 0, 1)
        assertTrue(text, text.endsWith("Every title · Marks restored from the copy of 2026-12-30 04:00 UTC"))
    }
}
