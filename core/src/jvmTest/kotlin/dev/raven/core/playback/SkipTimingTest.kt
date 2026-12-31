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

    @Test fun `says where the Skip button's place lies between full frames and where it went`() {
        timing.landed(154_176, 140_476, 154_876, 154_876)
        timing.began(154_876, 154_876, 0, 0, 0)
        assertEquals("Playing again 0.9 s after the skip: the skipped part ends 13.7 s after a full frame and 0.7 s before the next, so it went on to that one; it's on a full frame", timing.ready(900, null, 0))
        timing.landed(112_000, 110_600, null, 110_600)
        timing.began(110_600, 110_600, 0, 0, 0)
        assertEquals("Playing again 0.9 s after the skip: the skipped part ends 1.4 s after a full frame, so it went back to that one; it's on a full frame", timing.ready(900, null, 0))
        // Another skip isn't told as that one.
        timing.landed(112_000, 90_000, 119_000, 112_000)
        timing.began(300_000, null, 0, 0, 0)
        assertEquals("Playing again 0.9 s after the skip", timing.ready(900, null, 0))
    }

    @Test fun `skipped again before it played, only the last is told`() {
        timing.began(30_000, 28_000, 0, 0, 0)
        timing.began(60_000, null, 0, 0, 1_000)
        assertEquals("Playing again 1.0 s after the skip", timing.ready(2_000, null, 0))
    }
}
