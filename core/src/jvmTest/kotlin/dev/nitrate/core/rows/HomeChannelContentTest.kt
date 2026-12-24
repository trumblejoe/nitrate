package dev.nitrate.core.rows

import dev.nitrate.core.model.ItemImages
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.partners.Spoilers
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeChannelContentTest {
    private fun movie(id: String) = MediaItem(id, id, ItemKind.MOVIE)
    private fun ep(id: String, series: String) = MediaItem(id, id, ItemKind.EPISODE, seriesId = series)

    @Test
    fun `play next carries on, the channel starts something new`() {
        val rows = listOf(
            MediaRow("home/continue_watching", dev.nitrate.core.words.Words.plain(""), listOf(movie("m1"), ep("e5", "s1")), RowDisplay()),
            MediaRow("home/next_up", dev.nitrate.core.words.Words.plain(""), listOf(ep("e6", "s1"), ep("x2", "s2")), RowDisplay()),
            MediaRow("home/latest/lib", dev.nitrate.core.words.Words.plain(""), listOf(movie("m1"), movie("m9"), MediaItem("show", "show", ItemKind.SERIES)), RowDisplay()),
        )
        val content = HomeChannelContent.from(rows)
        assertEquals(listOf("m1", "e5", "x2"), content.watchNext.map { it.item.id })
        assertEquals(listOf(HomeChannelContent.WatchNextEntry.Kind.CONTINUE, HomeChannelContent.WatchNextEntry.Kind.CONTINUE, HomeChannelContent.WatchNextEntry.Kind.NEXT), content.watchNext.map { it.kind })
        assertEquals(listOf("e6", "m9", "show"), content.channel.map { it.id })
    }

    @Test
    fun `a spoiler keeps its place without giving anything away, and a locked title is gone`() = kotlinx.coroutines.test.runTest {
        val images = ItemImages(primary = "still", seriesPrimary = "poster")
        val next = ep("e6", "s1").copy(name = "The Twist", indexNumber = 6, overview = "Everyone learns the truth.", images = images)
        val seen = ep("e5", "s2").copy(name = "Seen", overview = "Before.", images = images, user = UserState(played = true))
        val content = HomeChannelContent(
            listOf(next, movie("grown-up")).map { HomeChannelContent.WatchNextEntry(it, HomeChannelContent.WatchNextEntry.Kind.NEXT) },
            listOf(seen, movie("m9").copy(overview = "The butler did it.")),
        ).shownAs { items ->
            items.filter { it.id != "grown-up" }.map { Spoilers.safe(it, DisplayPrefs(hideSpoilers = true), emptyList(), null, blurs = false, written = { "Episode 6" }) { false } }
        }
        val shown = content.watchNext.single().item
        assertEquals(listOf("Episode 6", null, null, "poster"), listOf(shown.name, shown.overview, shown.images.primary, shown.images.seriesPrimary))
        assertEquals(listOf("Seen" to "Before.", "m9" to null), content.channel.map { it.name to it.overview })
    }
}
