package dev.nitrate.core.playback

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NetworkFitTest {
    private val mb = 1024L * 1024
    private val remux = BitratePeaks(60_000_000, listOf(BitratePeaks.Peak(10, 130_000_000), BitratePeaks.Peak(30, 110_000_000), BitratePeaks.Peak(60, 100_000_000), BitratePeaks.Peak(120, 90_000_000)))

    @Test fun aRemuxThatAveragesWellUnderTheNetworkCanStillStall() {
        // A 100 Mbps port carries 94; 90 MB held ahead. A minute at 100 Mbps takes 45 MB more than it brings: held.
        // 30 s at 110 takes 60 MB: held. 10 s at 130 takes 45 MB: held. Nothing stalls.
        assertNull(NetworkFit.shortfall(remux, null, NetworkFit.usable(100, wired = true), 90 * mb))
        // A 1 GB box holds 32 MB: the minute at 100 Mbps (45 MB short) stalls it; the worst is named.
        val s = NetworkFit.shortfall(remux, null, NetworkFit.usable(100, wired = true), 32 * mb)!!
        assertEquals(130_000_000, s.rateBps)
        assertEquals(10, s.windowSeconds)
        assertEquals("Peaks at 130 Mbps · network about 94", s.headline.english())
        assertEquals("Peaks above this network", s.short.english())
        // Offered under the file's average, so the server evens it out (66 Mbps would play it as it is again).
        assertEquals(54_000_000, NetworkFit.lowerTo(s.usableBps, remux.averageBps))
    }

    @Test fun anAverageAboveTheNetworkStallsWithoutPeaks() {
        // Weak Wi-Fi: a 72 Mbps link carries about 43.
        val s = NetworkFit.shortfall(null, 60_000_000, NetworkFit.usable(72, wired = false), 256 * mb)!!
        assertEquals(null, s.windowSeconds)
        assertEquals("Averages 60 Mbps · network about 43", s.headline.english())
        assertEquals(TravelQuality.autoLimit(43_200_000), NetworkFit.lowerTo(s.usableBps, 60_000_000))
    }

    @Test fun nothingKnownSaysNothing() {
        assertNull(NetworkFit.shortfall(remux, null, null, 32 * mb))
        assertNull(NetworkFit.shortfall(null, null, 94_000_000, 32 * mb))
        // A gigabit port keeps up with anything.
        assertNull(NetworkFit.shortfall(remux, null, NetworkFit.usable(1000, wired = true), 32 * mb))
    }
}
