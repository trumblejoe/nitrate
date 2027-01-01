package dev.raven.tv

import dev.raven.android.storage.DataCache
import dev.raven.android.storage.libraryCount
import dev.raven.core.MediaServer
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.pages.ItemQuery
import dev.raven.testing.FakeServer
import dev.raven.tv.ui.home.fetchForMenu
import dev.raven.tv.ui.home.menuPreviewKey
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A library's number of titles in the menu: what its list holds, never its top folders (`childCount`), and asked for sparingly. */
class MenuLibraryCountTest {
    @get:Rule val folder = TemporaryFolder()

    /** Every library here holds [total] titles of the kinds asked for. */
    private class Counting(var total: Int = 11, var down: Boolean = false) : MediaServer by FakeServer() {
        val asked = mutableListOf<Pair<ItemQuery, Int>>()
        override suspend fun queryPage(query: ItemQuery, startIndex: Int, limit: Int): Pair<List<MediaItem>, Int> {
            asked += query to limit
            if (down) error("down")
            return (1..total).map { MediaItem("t$it", "Title $it", ItemKind.MOVIE) }.take(limit) to total
        }
    }

    private fun library(kind: CollectionKind) = MediaItem("lib", "Library", ItemKind.LIBRARY, collection = kind, childCount = 2)
    private val hour = 3_600_000L

    @Test fun theNewestTitlesAnswerAlsoSaysHowMany() = runBlocking {
        val cache = DataCache(folder.root.absolutePath)
        val server = Counting()
        fetchForMenu(server, cache, "sam", library(CollectionKind.MOVIES), noTitles = true, nowMs = 0)
        assertEquals(11, cache.libraryCount("sam", "lib")?.titles)
        assertNotNull(cache.read("sam", menuPreviewKey("lib")))
        assertEquals(listOf(listOf(ItemKind.MOVIE)), server.asked.map { it.first.types })
        assertNull("another account's count is its own", cache.libraryCount("kim", "lib"))
    }

    @Test fun onlyTheCountIsAskedWhereThereAreTitlesAndOnlyOnceItIsOld() = runBlocking {
        val cache = DataCache(folder.root.absolutePath)
        val server = Counting()
        val lib = library(CollectionKind.TV_SHOWS)
        fetchForMenu(server, cache, "sam", lib, noTitles = false, nowMs = 0)
        fetchForMenu(server, cache, "sam", lib, noTitles = false, nowMs = hour)
        assertEquals("one request, with no titles in it", listOf(0), server.asked.map { it.second })
        assertNull(cache.read("sam", menuPreviewKey("lib")))
        server.total = 12
        fetchForMenu(server, cache, "sam", lib, noTitles = false, nowMs = 7 * hour)
        assertEquals(12, cache.libraryCount("sam", "lib")?.titles)
    }

    @Test fun aServerThatDoesNotAnswerLeavesTheCountUnknown() = runBlocking {
        val cache = DataCache(folder.root.absolutePath)
        assertFalse(fetchForMenu(Counting(down = true), cache, "sam", library(CollectionKind.MOVIES), noTitles = false, nowMs = 0))
        assertNull(cache.libraryCount("sam", "lib"))
    }

    @Test fun booksAndPlaylistsAreNotCounted() = runBlocking {
        val cache = DataCache(folder.root.absolutePath)
        val server = Counting()
        for (kind in listOf(CollectionKind.BOOKS, CollectionKind.PLAYLISTS)) fetchForMenu(server, cache, "sam", library(kind), noTitles = false, nowMs = 0)
        assertEquals(0, server.asked.size)
        assertNull(cache.libraryCount("sam", "lib"))
    }
}
