package dev.nitrate.core.discover

import kotlin.test.Test
import kotlin.test.assertEquals

class DiscoverTest {
    @Test
    fun aTitleShowsOneOrTwoPictures() {
        assertEquals(1, Discover.pictures(0))
        assertEquals(1, Discover.pictures(1))
        assertEquals(2, Discover.pictures(5))
    }

    @Test
    fun movingGoesRound() {
        assertEquals(0, Discover.next(2, 3))
        assertEquals(2, Discover.previous(0, 3))
        assertEquals(0, Discover.next(0, 0))
    }
}
