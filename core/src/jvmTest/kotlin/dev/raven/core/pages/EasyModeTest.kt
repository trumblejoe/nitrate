package dev.raven.core.pages

import org.junit.Assert.assertEquals
import org.junit.Test

class EasyModeTest {
    @Test fun `easy mode keeps Home, Search, Watch groups, Coming up, the libraries, Settings and switching user`() {
        val all = listOf(MenuStops.SEARCH, MenuStops.HOME, MenuStops.WATCH_GROUPS, MenuStops.COMING_UP, MenuStops.library("films"), MenuStops.page("mine"), MenuStops.CHANNELS, MenuStops.PAGES, MenuStops.TOGETHER, MenuStops.SETTINGS, MenuStops.PROFILES)
        assertEquals(listOf(MenuStops.SEARCH, MenuStops.HOME, MenuStops.WATCH_GROUPS, MenuStops.COMING_UP, MenuStops.library("films"), MenuStops.SETTINGS, MenuStops.PROFILES), all.filter(MenuStops::essential))
    }

    @Test fun `text is Standard, Large in Easy mode, and always the size chosen once one is`() {
        assertEquals(TextSize.STANDARD, DisplayPrefs().textShown)
        assertEquals(TextSize.LARGE, DisplayPrefs().withEasyMode(true).textShown)
        assertEquals(TextSize.STANDARD, DisplayPrefs().withEasyMode(true).withEasyMode(false).textShown)
        TextSize.entries.forEach { size ->
            assertEquals(size, DisplayPrefs(textSize = size).textShown)
            assertEquals(size, DisplayPrefs(textSize = size).withEasyMode(true).textShown)
        }
        assertEquals(listOf(TextSize.LARGE, TextSize.LARGER, TextSize.STANDARD), TextSize.entries.map { it.next() })
    }
}
