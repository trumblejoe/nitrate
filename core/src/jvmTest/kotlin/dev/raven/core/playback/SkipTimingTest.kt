package dev.raven.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkipTimingTest {
    private val timing = SkipTiming()

    @Test fun `says how far back the full frame is, when the file came and what the decoder did`() {
        timing.began(toMs = 154_176, frameMs = 145_900, decoded = 1_000, decodeMs = 8_000, atMs = 10_000)
        val earlier = timing.number - 1
        timing.read(earlier, 5_000_000, 10_010)
        timing.read(timing.number, 10_000_000, 10_200)
        timing.loadedToPlace(12_200)
        // What comes after the place was reached isn't what the wait was for.
        timing.read(timing.number, 10_000_000, 15_000)
        timing.loadedToPlace(16_000)
        assertEquals(
            "Playing again 9.2 s after the skip: the full frame before it is 8.3 s back; the file from there began to arrive after 0.2 s and reached it after 2.2 s (10.0 MB, 40 Mbps); " +
                "Raven's decoder worked through 200 pictures, busy 6.5 s",
            timing.ready(19_190, decoded = 1_200, decodeMs = 14_500),
        )
        assertNull(timing.ready(20_000, null, 0), "once for each skip")
    }

    @Test fun `a short skip within what's loaded, on the device's decoder`() {
        timing.began(30_000, 30_000, 0, 0, 0)
        timing.loadedToPlace(5)
        assertEquals("Playing again 0.4 s after the skip: it's on a full frame; the file was loaded that far already", timing.ready(400, null, 0))
    }

    @Test fun `skipped again before it played, only the last is told`() {
        timing.began(30_000, 28_000, 0, 0, 0)
        timing.began(60_000, null, 0, 0, 1_000)
        assertEquals("Playing again 1.0 s after the skip", timing.ready(2_000, null, 0))
    }
}
