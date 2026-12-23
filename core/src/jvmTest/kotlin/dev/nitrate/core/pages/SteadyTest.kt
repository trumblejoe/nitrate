package dev.nitrate.core.pages

import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowStyle
import dev.nitrate.core.words.Words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SteadyTest {
    private val steady = DisplayPrefs(tvArrangement = PageArrangement.STEADY)

    @Test
    fun onlySteadyPagesTakeTheFrame() {
        PageArrangement.entries.filter { it != PageArrangement.STEADY }.forEach { assertNull(Steady.wordsEnd(DisplayPrefs(tvArrangement = it))) }
        // The default corner changes sides row by row; here the words stay where they are.
        assertEquals(false, Steady.wordsEnd(steady))
        assertEquals(true, Steady.wordsEnd(steady.copy(tvCaptionCorner = CaptionCorner.BOTTOM_RIGHT)))
    }

    @Test
    fun cornersAndRowPositionsStillCount() {
        assertNull(Steady.wordsEnd(steady.copy(tvCaptionCorner = CaptionCorner.TOP_LEFT)))
        assertNull(Steady.wordsEnd(steady.copy(tvRowPlace = RowPlace.LEFT)))
    }

    @Test
    fun rowsStartWideAndOthersAreLeftAlone() {
        val rows = listOf(
            MediaRow("a", Words.plain("A"), emptyList(), RowDisplay(RowStyle.POSTER, showTitles = true)),
            MediaRow("b", Words.plain("B"), emptyList(), RowDisplay(RowStyle.FILM_STRIP)),
        )
        val shown = Steady.rows(steady, rows)
        assertEquals(RowStyle.WIDE, shown[0].defaultDisplay.style)
        assertFalse(shown[0].defaultDisplay.showTitles)
        assertEquals(RowStyle.FILM_STRIP, shown[1].defaultDisplay.style)
        assertEquals(rows, Steady.rows(DisplayPrefs(), rows))
    }

    @Test
    fun theDefaultLayoutIsUntouched() {
        assertEquals(PageArrangement.FULL_ART, DisplayPrefs().tvArrangement)
        assertTrue(LayoutPreset.matching(LayoutPreset.STEADY.look) == LayoutPreset.STEADY)
    }

    @Test fun aListInTheFrameIsAGrid() {
        assertEquals(false, BrowseView.STEADY.isShow)
        assertEquals(false, BrowseView.STEADY.tvOnly)
        assertEquals(5, BrowseView.STEADY.defaultColumns(music = false))
        // The drawn views are still shown one title at a time.
        assertEquals(true, BrowseView.COMPOSITION.isShow)
        assertEquals(true, BrowseView.BOUNCE.isShow)
    }

    @Test fun aFewViewsAreOfferedFirstAndNoneIsLost() {
        assertEquals(BrowseView.RECOMMENDED, BrowseView.choices(tv = true, current = BrowseView.LIST, all = false))
        // The view in use is always among them, and More views adds every other one.
        assertEquals(BrowseView.RECOMMENDED + BrowseView.VORTEX, BrowseView.choices(tv = true, current = BrowseView.VORTEX, all = false))
        assertEquals(BrowseView.entries.toSet(), BrowseView.choices(tv = true, current = null, all = true).toSet())
        assertEquals(BrowseView.entries.filterNot { it.tvOnly }.toSet(), BrowseView.choices(tv = false, current = null, all = true).toSet())
        // Named for the TV's own views only: a phone is never offered one it can't draw.
        assertTrue(BrowseView.choices(tv = false, current = BrowseView.BOUNCE, all = false).none { it.tvOnly })
    }

    @Test fun aListsWordsFollowTheCaptionsSide() {
        assertEquals(false, Steady.listWordsEnd(DisplayPrefs()))
        assertEquals(true, Steady.listWordsEnd(DisplayPrefs(tvCaptionCorner = CaptionCorner.BOTTOM_RIGHT)))
    }

    @Test fun aLibrarysOtherTabsMatchItsView() {
        assertEquals(BrowseView.STEADY, Steady.listView(AppStyle.STEADY.settings))
        // Any other view stays with the All list.
        assertEquals(BrowseView.GRID, Steady.listView(DisplayPrefs(libraryView = BrowseView.LIST)))
    }
}
