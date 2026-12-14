package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class TrackOrderTest {
    @Test fun `a track the device decodes listed first goes back to its place in the file`() {
        // Media3's list: Dolby Digital Plus (file track 2, the device's decoder) before DTS (file track 1, Nitrate's).
        assertEquals(listOf(1, 0), TrackOrder.inFileOrder(listOf("2", "1")))
    }

    @Test fun `places beside side-loaded subtitles carry the source first`() {
        assertEquals(listOf(1, 2, 0), TrackOrder.inFileOrder(listOf("0:10", "0:2", "0:3")))
    }

    @Test fun `ids that aren't places are left as given`() {
        assertEquals(listOf(0, 1), TrackOrder.inFileOrder(listOf("main:1", "main:0")))
    }
}
