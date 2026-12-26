package dev.nitrate.mobile

import dev.nitrate.core.lists.AddToLists
import dev.nitrate.testing.PlaylistsServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where a title can be added: playlists the Watch Order Playlists plugin keeps are an admin's to change. */
class AddToListsTest {
    /** The sample server's own playlists, as its lists have them. */
    private class Lists(private val base: PlaylistsServer) : dev.nitrate.core.MediaServer by base {
        override suspend fun playlists() = base.libraryPage(base.library, dev.nitrate.core.LibrarySort.NAME, 0, 50, false).first
    }

    @Test fun thePluginsPlaylistsAreLeftOutForAViewer() = runBlocking {
        val all = AddToLists.load(Lists(PlaylistsServer()), canCollect = false).playlists.map { it.id }
        assertTrue("reel-all" in all && "rainy" in all)
        val viewers = AddToLists.load(Lists(PlaylistsServer().asViewer()), canCollect = false).playlists.map { it.id }
        assertEquals(all - setOf("booth-timeline", "halloween", "reel-all", "road"), viewers)
    }
}
