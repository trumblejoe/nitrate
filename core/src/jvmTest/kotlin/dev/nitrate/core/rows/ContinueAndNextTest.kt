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

    private fun part(id: String, at: Long) = item(id).let { it.copy(user = it.user.copy(positionMs = 5_000, lastPlayedMs = at)) }
    private fun next(id: String, show: String) = item(id).copy(seriesId = show)
    private fun place(id: String, at: Long, begun: Boolean = false, due: Boolean = false) =
        PlaylistPlace(item(id).let { it.copy(playlistId = "p-$id", playlistCard = true, user = it.user.copy(positionMs = if (begun) 5_000 else 0)) }, at, due)
    private fun ids(rows: List<MediaRow>, key: String) = rows.firstOrNull { it.key == key }?.items?.map { it.id }

    private val under = PlaylistsUnderWay(listOf(place("due", 1, due = true), place("begun", 25, begun = true), place("recent", 35), place("old", 5)), keepUntilMs = 99)
    private val played = mapOf("a" to 40L, "c" to 30L)

    @Test fun playlistsAreAmongTheTitlesByWhenEachWasWatched() {
        val rows = listOf(MediaRow(ContinueAndNext.KEY, ContinueAndNext.TITLE, listOf(part("x", 30), part("y", 20), next("a1", "a"), next("b1", "b"), next("c1", "c")), RowDisplay()))
        val all = ContinueAndNext.withPlaylists(rows, combine = true, under, played)
        // Part way, then due, then next: b's time isn't known, but the server has it before c, so it's no older.
        assertEquals(listOf("x", "begun", "y", "due", "a1", "recent", "b1", "c1", "old"), ids(all, ContinueAndNext.KEY))
        assertEquals(99L, all.single().keepUntilMs)
    }

    @Test fun withTwoRowsWhatIsPartWayGoesInContinueWatching() {
        val cw = MediaRow("home/continue_watching", ContinueAndNext.TITLE, listOf(part("x", 30)), RowDisplay())
        val latest = MediaRow("home/latest/m", ContinueAndNext.TITLE, listOf(item("m")), RowDisplay())
        val all = ContinueAndNext.withPlaylists(listOf(cw, latest), combine = false, under, played)
        assertEquals(listOf("home/continue_watching", "home/next_up", "home/latest/m"), all.map { it.key })
        assertEquals(listOf("x", "begun"), ids(all, "home/continue_watching"))
        assertEquals(listOf("due", "recent", "old"), ids(all, "home/next_up"))
        // Hidden: never made. Not whole yet: Next Up may still come.
        assertEquals(null, ids(ContinueAndNext.withPlaylists(listOf(cw), combine = false, under, played, hidden = setOf("home/next_up")), "home/next_up"))
        assertEquals(null, ids(ContinueAndNext.withPlaylists(listOf(cw), combine = false, under, played, whole = false), "home/next_up"))
    }

    @Test fun aTitleInTheRowTwiceIsTwoCards() {
        val own = item("e")
        val cards = listOf(own, own.copy(playlistId = "p"), own.copy(watchGroupId = "g"), own.copy(watchGroupId = "h"))
        assertEquals("e", own.cardId)
        assertEquals(4, cards.map { it.cardId }.toSet().size)
    }
}
