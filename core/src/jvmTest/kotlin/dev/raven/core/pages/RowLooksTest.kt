package dev.raven.core.pages

import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowStyle
import dev.raven.core.words.Words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RowLooksTest {
    private val wide = RowDisplay(RowStyle.WIDE)
    private val fullArt = Styles.pick(DisplayPrefs(), AppStyle.GLASS)

    @Test fun `a card style on full art lays out that page alone with rows, and the style stays`() {
        assertTrue(RowLooks.changesLayout(fullArt, PageKeys.HOME, wide))
        val after = RowLooks.showOnPage(fullArt, PageKeys.HOME, wide)
        assertEquals(LayoutPreset.CLASSIC.look, PageLooks.resolved(after, PageKeys.HOME))
        assertEquals(PageArrangement.FULL_ART, after.tvArrangement)
        assertEquals(listOf<StyleChange>(StyleChange.Page(PageKeys.HOME)), Styles.state(after, tv = true).changes)
        assertEquals(fullArt, Styles.undo(after, StyleChange.Page(PageKeys.HOME)))
    }

    @Test fun `a page with cards, or a look without them, keeps its layout`() {
        val rows = fullArt.copy(tvArrangement = PageArrangement.ROWS)
        assertEquals(rows, RowLooks.showOnPage(rows, PageKeys.HOME, wide))
        assertEquals(fullArt, RowLooks.showOnPage(fullArt, PageKeys.HOME, wide.copy(cards = false)))
    }

    @Test fun `every row from full art changes the default layout, and pages with their own keep it`() {
        val movies = PageKeys.library("films")
        val steady = PageLooks.applyToPage(fullArt, movies, LayoutPreset.STEADY)
        val before = RowLooks.showOnPage(steady, PageKeys.HOME, wide)
        val after = RowLooks.useOnEveryRow(before, wide)
        assertEquals(wide, after.rowLook)
        assertEquals(LayoutPreset.CLASSIC.look, PageLooks.defaults(after, PageKeys.HOME))
        // Home's is the default now, so no longer its own.
        assertEquals(setOf(movies), after.pageLooks.keys)
        assertEquals(LayoutPreset.STEADY.look, PageLooks.resolved(after, movies))
    }

    @Test fun `every row's look is a change against the style, undone alone or with the rest`() {
        val rows = Styles.pick(DisplayPrefs(), AppStyle.PAPER)
        val after = RowLooks.useOnEveryRow(rows, wide)
        assertEquals(listOf<StyleChange>(StyleChange.Setting(StyleSetting.ROW_LOOK)), Styles.state(after, tv = true).changes)
        assertEquals(rows, Styles.undo(after, StyleChange.Setting(StyleSetting.ROW_LOOK)))
        assertNull(Styles.reset(after).rowLook)
    }

    @Test fun `rows with a look of their own are listed as changes`() {
        assertEquals(listOf<StyleChange>(StyleChange.Row("home/next_up")), Styles.state(fullArt, tv = true, rows = listOf("home/next_up")).changes)
    }

    @Test fun `a custom row counts as its own only once it differs from what it started with`() {
        val source = RowSource.Collection("c1", "Favorites")
        assertFalse(RowLooks.isOwn(RowEntry("a", source)))
        assertFalse(RowLooks.isOwn(RowEntry("a", source, display = PageComposer.defaultDisplay(source))))
        assertTrue(RowLooks.isOwn(RowEntry("a", source, display = wide)))
    }

    @Test fun `changes are grouped by page, the shared settings first and a custom row on the page that holds it`() {
        val looks = listOf(OwnRowLook("home/next_up", null, wide), OwnRowLook("custom/r1", null, wide, page = "custom/p1"), OwnRowLook("library/a/recently_added", null, wide), OwnRowLook("custom/r2", null, wide, page = "home"), OwnRowLook("more-from/titles", null, wide))
        val setting = StyleChange.Setting(StyleSetting.ROW_LOOK)
        val rows = looks.map { StyleChange.Row(it.key) }
        val groups = RowLooks.byPage(rows + StyleChange.Library("a") + StyleChange.Page("home") + setting, looks)
        assertEquals(
            listOf(
                PageChanges(null, listOf(setting)),
                PageChanges("home", listOf(StyleChange.Page("home"), rows[0], rows[3])),
                PageChanges("library/a", listOf(StyleChange.Library("a"), rows[2])),
                PageChanges("custom/p1", listOf(rows[1])),
                PageChanges("more-from", listOf(rows[4])),
            ),
            groups,
        )
    }

    @Test fun `Steady keeps the look chosen for every row`() {
        val row = MediaRow("home/latest/a", Words.plain("Latest"), emptyList(), RowDisplay())
        val steady = DisplayPrefs(tvArrangement = PageArrangement.STEADY)
        assertEquals(RowStyle.WIDE, Steady.rows(steady, listOf(row)).single().defaultDisplay.style)
        assertEquals(RowStyle.POSTER, Steady.rows(steady.copy(rowLook = RowDisplay()), listOf(row)).single().defaultDisplay.style)
    }
}
