package dev.nitrate.core.pages

import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PageSectionsTest {
    @Test fun `a library's sections are its shown tabs, in the saved order`() {
        val saved = listOf(
            LibraryTab("all", LibraryTabKind.ALL),
            LibraryTab("genres", LibraryTabKind.GENRES),
            LibraryTab("own1", LibraryTabKind.OWN, "Kids picks"),
            LibraryTab("decades", LibraryTabKind.DECADES, hidden = true),
        )
        val sections = PageSections.forLibrary(saved, hasRecommended = true)
        assertEquals(listOf("All", "Genres", "Kids picks", "Recommended"), sections.map { it.label.english() })
        // Ids and tabs are the stored ones, so each section's rows and view stay saved where they were.
        assertEquals(listOf("all", "genres", "own1", "recommended"), sections.map { it.id })
        assertEquals("library/l1/tab/own1", LibraryTabs.pageKey("l1", sections[2].tab!!))
    }

    @Test fun `a music library's All is Albums and Artists`() {
        val sections = PageSections.forLibrary(emptyList(), hasRecommended = false, music = true)
        assertEquals(listOf("Albums", "Artists", "Playlists"), sections.map { it.label.english() })
        assertTrue(sections[1].artists)
        assertEquals(LibraryTabKind.ALL, sections[1].tab?.kind)
    }

    @Test fun `Home's sections are Home, pinned pages, then pinned playlists`() {
        val pages = listOf(CustomPage("p1", "Friday night"), CustomPage("p2", "Not pinned", pinned = false))
        val sections = PageSections.forHome(pages, mapOf("pl9" to "Road trip"))
        assertEquals(listOf("home", "p1", "playlist:pl9"), sections.map { it.id })
        assertEquals(listOf("Home", "Friday night", "Road trip"), sections.map { it.label.english() })
        assertTrue(sections[0].isHome)
        assertEquals("pl9", sections[2].playlistId)
    }

    @Test fun `stepping stops at the ends`() {
        val sections = PageSections.forHome(listOf(CustomPage("p1", "One")), emptyMap())
        assertEquals("p1", PageSections.step(sections, "home", 1)?.id)
        assertNull(PageSections.step(sections, "p1", 1))
        assertNull(PageSections.step(sections, "home", -1))
        assertNull(PageSections.step(sections, "gone", 1))
    }

    @Test fun `a section that went falls back to the first`() {
        val sections = PageSections.forHome(listOf(CustomPage("p1", "One")), emptyMap())
        assertEquals("p1", PageSections.showing(sections, "p1")?.id)
        assertEquals("home", PageSections.showing(sections, "unpinned")?.id)
    }

    @Test fun `the menu shows the open page's sections, every page's only when asked and not in easy mode`() {
        val prefs = DisplayPrefs()
        assertTrue(PageSections.shownInMenu(prefs, isCurrentPage = true, count = 3))
        assertFalse(PageSections.shownInMenu(prefs, isCurrentPage = false, count = 3))
        assertFalse(PageSections.shownInMenu(prefs, isCurrentPage = true, count = 1))
        val all = prefs.copy(tvMenuShowAllSections = true)
        assertTrue(PageSections.shownInMenu(all, isCurrentPage = false, count = 3))
        assertFalse(PageSections.shownInMenu(all.copy(easyMode = true), isCurrentPage = false, count = 3))
    }
}
