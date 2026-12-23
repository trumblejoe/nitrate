package dev.nitrate.core.pages

import dev.nitrate.core.effects.PageTheme
import dev.nitrate.core.rows.CressidaInk
import kotlin.test.Test
import kotlin.test.assertEquals

class ShortListTest {
    @Test fun fewFirstThenEverythingOnce() {
        assertEquals(PageTheme.RECOMMENDED, shortList(PageTheme.entries, PageTheme.RECOMMENDED, PageTheme.NONE, false))
        assertEquals(PageTheme.RECOMMENDED + PageTheme.POETRY, shortList(PageTheme.entries, PageTheme.RECOMMENDED, PageTheme.POETRY, false), "the one in use is always there")
        assertEquals(PageTheme.entries.toSet(), shortList(PageTheme.entries, PageTheme.RECOMMENDED, PageTheme.POETRY, true).also { assertEquals(it.size, it.toSet().size) }.toSet())
        assertEquals(CressidaInk.entries.size, shortList(CressidaInk.entries, CressidaInk.RECOMMENDED, CressidaInk.IVY, true).size)
    }
}
