package dev.raven.core.rows

import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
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
        val off = dev.raven.core.pages.DisplayPrefs()
        val on = off.copy(inProgressLabels = true)
        assertEquals(false, ContinueAndNext.marks(row(ContinueAndNext.KEY), off))
        assertEquals(true, ContinueAndNext.marks(row(ContinueAndNext.KEY), on))
        assertEquals(true, ContinueAndNext.marks(row("custom/x", mixes = true), on))
        assertEquals(false, ContinueAndNext.marks(row("home/latest/m"), on))
        assertEquals(false, ContinueAndNext.started(item("new")))
        assertEquals(true, ContinueAndNext.started(item("part").let { it.copy(user = it.user.copy(positionMs = 5_000)) }))
        assertEquals(true, ContinueAndNext.started(item("part").let { it.copy(user = it.user.copy(playedPercentage = 60.0)) }))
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
        val all = ContinueAndNext.withPlaylists(rows, under, played)
        // Part way, then due, then next: b's time isn't known, but the server has it before c, so it's no older.
        assertEquals(listOf("x", "begun", "y", "due", "a1", "recent", "b1", "c1", "old"), ids(all, ContinueAndNext.KEY))
        assertEquals(99L, all.single().keepUntilMs)
    }

    @Test fun aRowOfPlaylistsAloneIsMadeOnceThePageIsWhole() {
        val latest = MediaRow("home/latest/m", ContinueAndNext.TITLE, listOf(item("m")), RowDisplay())
        val all = ContinueAndNext.withPlaylists(listOf(latest), under, played)
        assertEquals(listOf(ContinueAndNext.KEY, "home/latest/m"), all.map { it.key })
        assertEquals(listOf("begun", "due", "recent", "old"), ids(all, ContinueAndNext.KEY))
        // Hidden: never made. Not whole yet: the user's own titles may still come.
        assertEquals(listOf(latest), ContinueAndNext.withPlaylists(listOf(latest), under, played, hidden = setOf(ContinueAndNext.KEY)))
        assertEquals(listOf(latest), ContinueAndNext.withPlaylists(listOf(latest), under, played, whole = false))
    }

    @Test fun aTitleInTheRowTwiceIsTwoCards() {
        val own = item("e")
        val cards = listOf(own, own.copy(playlistId = "p"), own.copy(watchGroupId = "g"), own.copy(watchGroupId = "h"))
        assertEquals("e", own.cardId)
        assertEquals(4, cards.map { it.cardId }.toSet().size)
    }
}
