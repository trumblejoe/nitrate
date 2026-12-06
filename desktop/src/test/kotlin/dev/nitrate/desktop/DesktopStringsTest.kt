package dev.nitrate.desktop

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every entry in the shared strings files can be read in the Windows app, so no screen opens without its text. */
class DesktopStringsTest {
    @Test fun everyStringLoads() {
        val check = runBlocking { dev.nitrate.mobile.ui.readEveryString() }
        assertTrue(check.read > 0, "no strings were found at all")
        assertEquals(emptyList(), check.unreadable, "strings that can't be read")
    }
}
