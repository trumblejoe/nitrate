package dev.raven.core.pages

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.UserState
import dev.raven.core.pages.MenuPreview.Why
import dev.raven.core.rows.MediaRow
import dev.raven.core.words.Words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MenuPreviewTest {
    private fun item(id: String, positionMs: Long = 0, played: Boolean = false) = MediaItem(id, id, ItemKind.MOVIE, user = UserState(played = played, positionMs = positionMs))
    private fun row(key: String, vararg ids: String) = MediaRow(key, Words.plain(key), ids.map { item(it) }, dev.raven.core.rows.RowDisplay())

    @Test fun `in progress, then next up, then recently added, then picked`() {
        val rows = listOf(
            row("library/x/recently_added", "r1", "r2"),
            row("library/x/top_unwatched", "t1", "t2", "t3"),
            row("library/x/next_up", "n1"),
            row("library/x/continue_watching", "c1"),
        )
        val picks = MenuPreview.pool(rows).pick(6, seed = 1)
        assertEquals(listOf("c1", "n1", "r1", "r2"), picks.take(4).map { it.item.id })
        assertEquals(listOf(Why.IN_PROGRESS, Why.NEXT_UP, Why.RECENT, Why.RECENT), picks.take(4).map { it.why })
        assertTrue(picks.drop(4).all { it.why == Why.PICKED && it.item.id.startsWith("t") })
        assertEquals(6, picks.size)
    }

    @Test fun `a title part watched in any row counts as in progress, once`() {
        val rows = listOf(
            MediaRow("library/x/recently_added", Words.plain(""), listOf(item("a"), item("b", positionMs = 5_000)), dev.raven.core.rows.RowDisplay()),
            MediaRow("library/x/favorites", Words.plain(""), listOf(item("b", positionMs = 5_000), item("c", positionMs = 9_000, played = true)), dev.raven.core.rows.RowDisplay()),
        )
        val picks = MenuPreview.pool(rows).pick(6, seed = 1)
        assertEquals(listOf("b" to Why.IN_PROGRESS, "a" to Why.RECENT, "c" to Why.PICKED), picks.map { it.item.id to it.why })
    }

    @Test fun `the same seed picks the same handful, and what leads is never shuffled`() {
        val pool = MenuPreview.pool(listOf(row("library/x/next_up", "n1", "n2"), row("library/x/genre", *Array(30) { i -> "g$i" })))
        assertEquals(pool.pick(6, 7), pool.pick(6, 7))
        assertEquals(listOf("n1", "n2"), pool.pick(6, 99).take(2).map { it.item.id })
    }

    @Test fun `a list with no rows is all picked`() {
        val pool = MenuPreview.of(listOf(item("a"), item("b"), item("a")))
        assertEquals(setOf("a", "b"), pool.pick(6, 3).map { it.item.id }.toSet())
        assertTrue(MenuPreview.Pool().or(pool) == pool)
    }

    @Test fun `the one row's started titles are in progress, its others next up`() {
        val rows = listOf(MediaRow("library/x/continue_and_next", Words.plain(""), listOf(item("c1", positionMs = 5_000), item("n1")), dev.raven.core.rows.RowDisplay(), mixesNext = true))
        assertEquals(listOf("c1" to Why.IN_PROGRESS, "n1" to Why.NEXT_UP), MenuPreview.pool(rows).pick(6, seed = 1).map { it.item.id to it.why })
    }
}
