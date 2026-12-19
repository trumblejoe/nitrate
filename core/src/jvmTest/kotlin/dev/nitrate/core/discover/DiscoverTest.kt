package dev.nitrate.core.discover

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals

class DiscoverTest {
    private fun film(id: String, played: Boolean = false) = MediaItem(id, id, ItemKind.MOVIE, user = UserState(played = played))

    @Test
    fun unwatchedComeFirstAndEachTitleOnce() {
        val titles = listOf(film("seen", played = true), film("fresh"), film("fresh"), film("new"))
        assertEquals(listOf("fresh", "new", "seen"), Discover.order(titles) { it }.map { it.id })
    }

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
