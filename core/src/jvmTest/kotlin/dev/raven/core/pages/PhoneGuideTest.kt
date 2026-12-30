package dev.raven.core.pages

import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowPick
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** "Help me choose" on a phone: the answers together, and what they leave alone. */
class PhoneGuideTest {
    private val glass = Styles.pick(DisplayPrefs(), AppStyle.GLASS)

    @Test fun `no answers change nothing`() {
        val own = glass.copy(trueBlack = true, rowLook = RowPick.LARGE_POSTERS.apply(RowDisplay()))
        assertEquals(own, PhoneGuide().on(own))
        assertEquals(own, PhoneGuide(style = AppStyle.GLASS).on(own), "nor does the style already in use")
    }

    @Test fun `every answer counts, over what the style brings`() {
        val after = PhoneGuide(AppStyle.SIGNAL, MobileHome.LARGE_TITLE, RowsAnswer(RowPick.ARTWORK_LOGOS), InformationLevel.MINIMAL, trueBlack = true).on(glass)
        assertEquals(AppStyle.SIGNAL, after.style)
        assertEquals(MobileHome.LARGE_TITLE, after.mobileHome, "Signal opens on artwork rows by itself")
        assertEquals(RowPick.ARTWORK_LOGOS, RowPick.matching(after.rowLook!!))
        assertEquals(InformationLevel.MINIMAL, InformationLevel.matching(after))
        assertTrue(after.trueBlack)
        assertNull(PhoneGuide(rows = RowsAnswer(null)).on(after).rowLook)
        PhoneQuestion.entries.forEach { q -> assertFalse(PhoneGuide(AppStyle.SIGNAL, MobileHome.LARGE_TITLE, RowsAnswer(null), InformationLevel.MINIMAL, true).without(q) == PhoneGuide(AppStyle.SIGNAL, MobileHome.LARGE_TITLE, RowsAnswer(null), InformationLevel.MINIMAL, true)) }
    }

    @Test fun `a dark background is asked about on dark pages alone`() {
        assertTrue(PhoneQuestion.BACKGROUND in PhoneQuestion.asked(glass, lightMode = false))
        assertFalse(PhoneQuestion.BACKGROUND in PhoneQuestion.asked(glass, lightMode = true))
        assertFalse(PhoneQuestion.BACKGROUND in PhoneQuestion.asked(PhoneGuide(style = AppStyle.PAPER).on(glass), lightMode = false))
    }

    @Test fun `the TV's own pages are never asked about`() {
        val own = glass.copy(pageLooks = mapOf("library/a" to PageLook(arrangement = PageArrangement.STACKED)))
        assertEquals(listOf<StyleChange>(StyleChange.Row("home/next_up")), PhoneGuide.keptApart(own, PhoneGuide(style = AppStyle.PAPER).on(own), emptyMap(), listOf("home/next_up")))
    }
}
