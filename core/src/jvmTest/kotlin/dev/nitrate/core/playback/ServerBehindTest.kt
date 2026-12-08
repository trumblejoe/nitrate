package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ServerBehindTest {
    private fun reading(fps: Float?, completion: Double? = null, direct: Boolean = false) = ServerConversion(videoDirect = direct, fps = fps, completion = completion)

    @Test fun slowerThanTheFilmThreeTimesInARowIsBehind() {
        val slow = List(3) { reading(18f) }
        val r = assertNotNull(ServerBehind.behind(slow, 23.976f, null, 0))
        assertEquals("The server converts at 18 fps · the film is 23.976", r.headline.english())
        assertEquals("The server cannot keep up", r.short.english())
        // Two readings aren't enough; one quick one in between keeps it up.
        assertNull(ServerBehind.behind(slow.take(2), 23.976f, null, 0))
        assertNull(ServerBehind.behind(listOf(reading(18f), reading(30f), reading(18f)), 23.976f, null, 0))
    }

    /** A server that throttles itself converts at about the film's rate once far enough ahead: not behind. */
    @Test fun farAheadOfThePlayerIsNotBehind() {
        val throttled = List(3) { reading(22f, completion = 50.0) }
        // Half of a two-hour film converted, the player at ten minutes: well ahead.
        assertNull(ServerBehind.behind(throttled, 23.976f, 7_200_000, 600_000))
        // Only seconds ahead of the player: behind.
        assertNotNull(ServerBehind.behind(List(3) { reading(22f, completion = 8.4) }, 23.976f, 7_200_000, 600_000))
    }

    @Test fun nothingToJudge() {
        assertNull(ServerBehind.behind(List(3) { reading(null) }, 24f, null, 0))
        assertNull(ServerBehind.behind(List(3) { reading(10f, direct = true) }, 24f, null, 0))
        assertNull(ServerBehind.behind(List(3) { reading(10f) }, null, null, 0))
    }
}
