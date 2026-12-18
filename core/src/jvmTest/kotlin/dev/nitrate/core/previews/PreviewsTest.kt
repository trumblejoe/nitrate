package dev.nitrate.core.previews

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.RemoteTrailer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PreviewsTest {
    private fun film(id: String, file: Boolean = false, web: Boolean = false, played: Boolean = false) = MediaItem(
        id, id, ItemKind.MOVIE, localTrailerCount = if (file) 1 else 0, user = dev.nitrate.core.model.UserState(played = played),
        remoteTrailers = if (web) listOf(RemoteTrailer("https://example.com/$id")) else emptyList(),
    )

    @Test
    fun trailersThatPlayHereComeFirstAndUnwatchedBeforeWatched() {
        val titles = listOf(film("web", web = true), film("seen", file = true, played = true), film("none"), film("fresh", file = true, web = true), film("fresh", file = true))
        assertEquals(listOf("fresh", "seen", "web"), Previews.order(titles) { it }.map { it.id })
    }

    @Test
    fun aWebTrailerIsTheFirstLink() {
        assertEquals("https://example.com/a", Previews.webTrailer(film("a", web = true)))
        assertNull(Previews.webTrailer(film("b", file = true)))
    }

    @Test
    fun movingGoesRound() {
        assertEquals(0, Previews.next(2, 3))
        assertEquals(2, Previews.previous(0, 3))
        assertEquals(0, Previews.next(0, 0))
    }
}
