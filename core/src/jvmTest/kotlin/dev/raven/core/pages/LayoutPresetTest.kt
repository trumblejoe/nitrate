package dev.raven.core.pages

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LayoutPresetTest {
    @Test fun `a look for the Default Layout sets pages using it and leaves pages' own`() {
        val own = PageLooks.change(DisplayPrefs(), PageKeys.HOME) { it.copy(captionCorner = CaptionCorner.TOP_RIGHT) }
        val prefs = PageLooks.applyEverywhere(own, LayoutPreset.STEADY)
        assertEquals(own.pageLooks, prefs.pageLooks, "Home keeps its own")
        assertEquals(CaptionCorner.TOP_RIGHT, PageLooks.resolved(prefs, PageKeys.HOME).captionCorner)
        assertEquals(LayoutPreset.STEADY, LayoutPreset.matching(PageLooks.resolved(prefs, PageKeys.library("lib1"))))
    }

    @Test fun `a look on one page leaves the others`() {
        val everywhere = PageLooks.applyEverywhere(DisplayPrefs(), LayoutPreset.STACKED)
        val prefs = PageLooks.applyToPage(everywhere, PageKeys.library("lib1"), LayoutPreset.ONE_TITLE)
        assertEquals(LayoutPreset.ONE_TITLE, LayoutPreset.matching(PageLooks.resolved(prefs, PageKeys.library("lib1"))))
        assertEquals(LayoutPreset.STACKED, LayoutPreset.matching(PageLooks.resolved(prefs, PageKeys.HOME)))
    }

    @Test fun `fine-tuned is no preset`() {
        val prefs = PageLooks.applyEverywhere(DisplayPrefs(), LayoutPreset.ONE_ROW).copy(tvCaptionSize = CaptionSize.MINIMAL)
        assertNull(LayoutPreset.matching(PageLooks.resolved(prefs, PageKeys.HOME)))
        val cards = PageLooks.applyEverywhere(DisplayPrefs(), LayoutPreset.ONE_ROW).copy(tvCardSpacing = CardSpacing.ROOMY)
        assertEquals(LayoutPreset.ONE_ROW, LayoutPreset.matching(PageLooks.resolved(cards, PageKeys.HOME)), "its cards are no part of it")
    }
}
