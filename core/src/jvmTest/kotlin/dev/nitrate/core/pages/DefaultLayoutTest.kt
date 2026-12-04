package dev.nitrate.core.pages

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Default Layout: saving a page's as it, resetting a page to it, and a Look for it; pages with their own keep it. */
class DefaultLayoutTest {
    private val movies = PageKeys.library("movies")
    private val prefs = DisplayPrefs(
        tvArrangement = PageArrangement.ROWS,
        pageLooks = mapOf(PageKeys.HOME to PageLook(arrangement = PageArrangement.STACKED), movies to PageLook(arrangement = PageArrangement.FULL_ART)),
    )

    @Test fun savingAsDefaultKeepsOtherPagesOwn() {
        val saved = PageLooks.saveAsDefault(prefs, PageKeys.HOME)
        assertEquals(PageArrangement.STACKED, saved.tvArrangement, "Home's layout is the Default Layout")
        assertNull(saved.pageLooks[PageKeys.HOME], "Home uses it from now on")
        assertEquals(PageArrangement.FULL_ART, saved.pageLooks[movies]?.arrangement, "Movies keeps its own")
    }

    @Test fun resettingRemovesOnlyThisPagesOwn() {
        val reset = PageLooks.reset(prefs, PageKeys.HOME)
        assertNull(reset.pageLooks[PageKeys.HOME])
        assertEquals(PageArrangement.ROWS, reset.tvArrangement)
        assertEquals(PageArrangement.FULL_ART, reset.pageLooks[movies]?.arrangement)
    }

    @Test fun aLookForTheDefaultKeepsPagesOwn() {
        val looked = PageLooks.applyEverywhere(prefs, LayoutPreset.entries.first())
        assertEquals(prefs.pageLooks, looked.pageLooks)
    }

    @Test fun pagesUsingTheDefault() {
        assertEquals(listOf(PageKeys.library("shows"), PageKeys.MORE_FROM), PageLooks.usingDefault(prefs, listOf(PageKeys.HOME, movies, PageKeys.library("shows"), PageKeys.MORE_FROM)))
    }
}
