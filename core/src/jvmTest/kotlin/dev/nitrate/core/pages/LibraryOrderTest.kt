package dev.nitrate.core.pages

import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryOrderTest {
    private val server = listOf("films", "shows", "music", "books")

    @Test fun noOrderKeepsTheServers() = assertEquals(server, LibraryOrder.arranged(server, null) { it })

    @Test fun arrangedFirstThenNewOnesInTheServersOrder() =
        // "books" was added after arranging; "gone" was removed from the server.
        assertEquals(listOf("music", "films", "shows", "books"), LibraryOrder.arranged(server, listOf("music", "gone", "films", "shows")) { it })

    @Test fun hiddenLeftOff() =
        assertEquals(listOf("music", "shows", "books"), LibraryOrder.shown(server, listOf("music", "films"), setOf("films")) { it })

    @Test fun moveStaysInBounds() {
        assertEquals(listOf("shows", "films", "music"), LibraryOrder.move(listOf("films", "shows", "music"), "shows", -1))
        assertEquals(listOf("films", "shows", "music"), LibraryOrder.move(listOf("films", "shows", "music"), "films", -1))
        assertEquals(listOf("films", "music", "shows"), LibraryOrder.move(listOf("films", "shows", "music"), "shows", 1))
    }
}
