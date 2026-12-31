package dev.raven.core.pages

import dev.raven.core.effects.PageBackdrop
import dev.raven.core.effects.PageTheme
import dev.raven.core.rows.RowPick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Help me choose": the answers together, and what they leave alone. */
class GuidedLookTest {
    private val glass = Styles.pick(DisplayPrefs(), AppStyle.GLASS)

    @Test fun `no answers change nothing`() {
        val own = glass.copy(tvCaptionBox = true, rowLook = RowPick.LARGE_POSTERS.apply(dev.raven.core.rows.RowDisplay()))
        assertEquals(own, GuidedLook().on(own, PageKeys.HOME))
        // Nor does the style already in use: changes made since stay.
        assertEquals(own, GuidedLook(style = AppStyle.GLASS).on(own, PageKeys.HOME))
    }

    @Test fun `every answer reaches every page and the page it was asked on`() {
        val before = glass.copy(pageLooks = mapOf(PageKeys.HOME to PageLook(arrangement = PageArrangement.ROWS)), pageBackdrops = mapOf(PageKeys.HOME to PageBackdrop.BLACK))
        val after = GuidedLook(AppStyle.PAPER, LayoutPreset.STACKED.look, RowsAnswer(RowPick.ARTWORK_LOGOS), InformationLevel.MINIMAL, Ambience(null, PageTheme.DEEP_SPACE)).on(before, PageKeys.HOME)
        assertEquals(AppStyle.PAPER, after.style)
        assertEquals(LayoutPreset.STACKED.look, PageLooks.defaults(after, PageKeys.HOME).shape)
        assertTrue(after.pageLooks.isEmpty())
        assertEquals(RowPick.ARTWORK_LOGOS, RowPick.matching(after.rowLook!!))
        assertEquals(InformationLevel.MINIMAL, InformationLevel.matching(after))
        assertEquals(Ambience(null, PageTheme.DEEP_SPACE), GuidedLook.ambience(after, PageKeys.HOME))
        assertTrue(after.effects.on)
    }

    @Test fun `rows are not asked about, nor changed, where one title fills the screen`() {
        assertFalse(GuidedLook.asksRows(glass))
        val after = GuidedLook(layout = LayoutPreset.ONE_TITLE.look, rows = RowsAnswer(RowPick.POSTERS)).on(glass, PageKeys.HOME)
        assertNull(after.rowLook)
        assertEquals(PageArrangement.FULL_ART, after.tvArrangement)
        assertTrue(GuidedLook.asksRows(GuidedLook(layout = LayoutPreset.STACKED.look).on(glass, PageKeys.HOME)))
    }

    @Test fun `each row as it comes undoes one look for them all`() {
        val same = glass.copy(tvArrangement = PageArrangement.STACKED, rowLook = RowPick.POSTERS.apply(dev.raven.core.rows.RowDisplay()))
        assertNull(GuidedLook(rows = RowsAnswer(null)).on(same, PageKeys.HOME).rowLook)
    }

    @Test fun `only what an answer would have changed is asked about`() {
        val own = glass.copy(pageLooks = mapOf("library/a" to PageLook(arrangement = PageArrangement.STACKED)))
        val views = mapOf("a" to setOf(BrowseView.LIST))
        fun kept(g: GuidedLook) = GuidedLook.keptApart(own, g.on(own, PageKeys.HOME), views, listOf("home/next_up"))
        assertEquals(emptyList(), kept(GuidedLook(information = InformationLevel.MINIMAL)))
        assertEquals(listOf<StyleChange>(StyleChange.Page("library/a")), kept(GuidedLook(layout = LayoutPreset.STACKED.look)))
        assertEquals(listOf<StyleChange>(StyleChange.Page("library/a"), StyleChange.Library("a"), StyleChange.Row("home/next_up")), kept(GuidedLook(style = AppStyle.STEADY)))
    }

    @Test fun `the few come first and none twice`() {
        assertEquals(GuidedLook.AMBIENCES.size, GuidedLook.AMBIENCES.toSet().size)
        assertTrue(GuidedLook.STYLES.size == GuidedLook.FEW && GuidedLook.LAYOUTS.size == GuidedLook.FEW)
    }
}
