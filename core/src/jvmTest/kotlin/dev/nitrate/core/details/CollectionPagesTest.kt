package dev.nitrate.core.details

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CollectionPagesTest {
    private fun film(id: String, year: Int, played: Boolean = false, positionMs: Long = 0) =
        MediaItem(id = id, name = id, kind = ItemKind.MOVIE, productionYear = year, user = UserState(played = played, positionMs = positionMs))

    @Test
    fun ordersByRelease() {
        val ordered = CollectionPages.inOrder(listOf(film("c", 2005), film("a", 1999), film("b", 2002)))
        assertEquals(listOf("a", "b", "c"), ordered.map { it.id })
    }

    @Test
    fun nothingWatchedPlaysFromTheStart() {
        val ordered = CollectionPages.inOrder(listOf(film("a", 1999), film("b", 2002)))
        val status = CollectionPages.status(ordered)
        assertEquals("a", status.next?.id)
        assertFalse(CollectionPages.canContinue(ordered, status))
    }

    @Test
    fun carriesOnAfterTheFurthestWatched() {
        val ordered = CollectionPages.inOrder(listOf(film("a", 1999, played = true), film("b", 2002), film("c", 2005)))
        val status = CollectionPages.status(ordered)
        assertEquals("b", status.next?.id)
        assertEquals(1, status.watched)
        assertTrue(CollectionPages.canContinue(ordered, status))
    }

    @Test
    fun theFirstUnderWayIsContinued() {
        val ordered = CollectionPages.inOrder(listOf(film("a", 1999, positionMs = 60_000), film("b", 2002)))
        val status = CollectionPages.status(ordered)
        assertEquals("a", status.next?.id)
        assertTrue(CollectionPages.canContinue(ordered, status))
    }

    @Test
    fun allWatchedHasNothingNext() {
        val ordered = CollectionPages.inOrder(listOf(film("a", 1999, played = true), film("b", 2002, played = true)))
        val status = CollectionPages.status(ordered)
        assertNull(status.next)
        assertFalse(CollectionPages.canContinue(ordered, status))
    }

    @Test
    fun showsStayOutOfShuffle() {
        val show = MediaItem(id = "s", name = "s", kind = ItemKind.SERIES, productionYear = 2010)
        assertEquals(listOf("a"), CollectionPages.shuffleable(listOf(film("a", 1999), show)).map { it.id })
    }
}
