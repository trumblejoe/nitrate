package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SubtitleFetchTest {
    @Test fun aSlowServerIsAskedAgain() {
        // A timeout, the Companion still copying, and proxies that stopped waiting.
        for (code in listOf(null, 202, 502, 503, 504, 524)) assertNotNull(SubtitleFetch.askAgainIn(code, 0, 10 * 60_000), "$code")
    }

    @Test fun aRefusalIsFinal() {
        for (code in listOf(401, 403, 404, 422)) assertNull(SubtitleFetch.askAgainIn(code, 0, 0), "$code")
    }

    @Test fun aFailedCopyIsTriedOnceMoreOnly() {
        assertNotNull(SubtitleFetch.askAgainIn(500, 1, 0))
        assertNull(SubtitleFetch.askAgainIn(500, 2, 0))
    }

    @Test fun waitingEnds() = assertNull(SubtitleFetch.askAgainIn(null, 0, SubtitleFetch.GIVE_UP_MS))
}
