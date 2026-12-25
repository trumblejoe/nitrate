package dev.nitrate.core.rows

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import kotlin.test.Test
import kotlin.test.assertEquals

class ContinueAndNextTest {
    private fun item(id: String, series: String? = null) = MediaItem(id = id, name = id, kind = if (series == null) ItemKind.MOVIE else ItemKind.EPISODE, seriesId = series)

    @Test fun partWayFirstThenNextEpisodesOfOtherShows() {
        val merged = ContinueAndNext.merge(
            resume = listOf(item("film"), item("a-s1e3", "a")),
            nextUp = listOf(item("a-s1e3", "a"), item("b-s2e1", "b"), item("a-s1e4", "a")),
        )
        // Show "a" appears once (the part-way episode); "b"'s next episode follows.
        assertEquals(listOf("film", "a-s1e3", "b-s2e1"), merged.map { it.id })
    }

    @Test fun startedTitlesAreLabelledOnlyInThisRowAndOnlyWhenAskedFor() {
        fun row(key: String, mixes: Boolean = false) = MediaRow(key, ContinueAndNext.TITLE, emptyList(), RowDisplay(), mixesNext = mixes)
        val off = dev.nitrate.core.pages.DisplayPrefs()
        val on = off.copy(inProgressLabels = true)
        assertEquals(true, off.combineContinueNextUp)
        assertEquals(false, ContinueAndNext.marks(row(ContinueAndNext.KEY), off))
        assertEquals(true, ContinueAndNext.marks(row(ContinueAndNext.KEY), on))
        assertEquals(true, ContinueAndNext.marks(row("custom/x", mixes = true), on))
        assertEquals(false, ContinueAndNext.marks(row("home/latest/m"), on))
        assertEquals(false, ContinueAndNext.started(item("new")))
        assertEquals(true, ContinueAndNext.started(item("part").let { it.copy(user = it.user.copy(positionMs = 5_000)) }))
        assertEquals(true, ContinueAndNext.started(item("part").let { it.copy(user = it.user.copy(playedPercentage = 60.0)) }))
    }

    @Test fun rowsLoadedUnderTheOtherChoiceDontFit() {
        fun rows(vararg keys: String) = keys.map { MediaRow(it, ContinueAndNext.TITLE, emptyList(), RowDisplay()) }
        val two = rows("home/continue_watching", "home/next_up", "home/latest/m")
        val one = rows(ContinueAndNext.KEY, "home/latest/m")
        assertEquals(listOf(true, false), listOf(ContinueAndNext.fits(one, combine = true), ContinueAndNext.fits(two, combine = true)))
        assertEquals(listOf(false, true), listOf(ContinueAndNext.fits(one, combine = false), ContinueAndNext.fits(two, combine = false)))
    }
}
