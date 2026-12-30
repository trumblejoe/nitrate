package dev.raven.core.pages

import dev.raven.core.words.english
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class PagesTest {
    private fun row(key: String, n: Int = 1) = MediaRow(key, dev.raven.core.words.Words.plain(key.substringAfterLast('/')), List(n) { MediaItem("$key-$it", "x", ItemKind.MOVIE) }, RowDisplay())

    private val builtIn = listOf("home/continue_and_next", "home/up_next_together", "home/latest/a")

    @Test
    fun `untouched page keeps the app's order`() {
        assertEquals(builtIn, PageComposer.entries(builtIn, PageLayout()).map { it.rowKey })
    }

    @Test
    fun `a new built-in row lands after the row it follows by default`() {
        val layout = PageLayout(listOf(RowEntry.builtIn("home/latest/a"), RowEntry.builtIn("home/continue_and_next")))
        // next_up is new: it follows continue_watching.
        assertEquals(listOf("home/latest/a", "home/continue_and_next", "home/up_next_together"), PageComposer.entries(builtIn, layout).map { it.rowKey })
        // A row new at the very top goes first.
        assertEquals("home/new", PageComposer.entries(listOf("home/new") + builtIn, layout).first().rowKey)
    }

    @Test
    fun `rows apply hiding, renaming, custom rows and skip empty ones`() {
        val custom = RowEntry("c1", RowSource.Query(ItemQuery(genres = listOf("Horror"))), title = "Scary")
        val entries = listOf(
            RowEntry.builtIn("home/up_next_together").copy(hidden = true),
            custom,
            RowEntry.builtIn("home/latest/a").copy(title = "Fresh"),
            RowEntry.builtIn("home/continue_and_next"),
        )
        val rows = PageComposer.rows(entries, listOf(row("home/up_next_together"), row("home/latest/a"), row("home/continue_and_next", 0)), mapOf("c1" to row("custom/c1")))
        assertEquals(listOf("custom/c1", "home/latest/a"), rows.map { it.key })
        assertEquals("Fresh", rows[1].title.english())
    }

    @Test
    fun `moving clamps at the ends`() {
        val entries = builtIn.map(RowEntry::builtIn)
        assertEquals(listOf("home/up_next_together", "home/continue_and_next", "home/latest/a"), PageComposer.move(entries, "builtin:home/up_next_together", -1).map { it.rowKey })
        assertEquals(builtIn, PageComposer.move(entries, "builtin:home/continue_and_next", -5).map { it.rowKey })
    }

    @Test
    fun `rows dragged into order keep any new since beside the one they followed`() {
        val entries = listOf("a", "b", "c", "d").map(RowEntry::builtIn)
        fun arranged(vararg keys: String) = PageComposer.arrange(entries, keys.map { "builtin:$it" }).map { it.rowKey }
        assertEquals(listOf("d", "a", "b", "c"), arranged("d", "a", "b", "c"))
        assertEquals(listOf("d", "b", "c", "a"), arranged("d", "b", "a")) // c follows b still
        assertEquals(listOf("a", "c", "b", "d"), arranged("c", "b", "d", "gone")) // a new first row stays first
    }

    @Test
    fun `layouts survive a round trip through JSON`() {
        val layout = PageLayout(listOf(RowEntry("c1", RowSource.Collection("x", "Bond")), RowEntry.builtIn("home/up_next_together").copy(hidden = true)))
        val json = Json { ignoreUnknownKeys = true }
        assertEquals(layout, json.decodeFromString<PageLayout>(json.encodeToString(layout)))
    }

    @Test
    fun `query description`() {
        val q = ItemQuery(types = listOf(ItemKind.MOVIE), genres = listOf("Horror"), yearFrom = 1980, yearTo = 1989, watched = WatchFilter.UNWATCHED, sort = QuerySort.RANDOM)
        assertEquals("Movies · Unwatched · Horror · 1980–1989 · Random", q.describe().english())
    }

    @Test
    fun `quality badges`() {
        val atmos = QualityBadges.AudioInfo("eac3", null, "English - Dolby Digital+ 5.1 Atmos", 6)
        assertEquals(listOf("4K", "Dolby Vision", "Atmos", "5.1"), QualityBadges.of(3840, 2160, "DOVIWithHDR10", listOf(atmos)))
        assertEquals(listOf("HD", "HDR10+"), QualityBadges.of(1920, 1080, "HDR10Plus", emptyList()))
        assertEquals(listOf("TrueHD", "7.1"), QualityBadges.of(720, 480, "SDR", listOf(QualityBadges.AudioInfo("truehd", null, null, 8))))
        assertEquals(emptyList<String>(), QualityBadges.of(null, null, null, emptyList()))
    }

    @Test fun letterJumpFindsTheLettersFirstTitle() {
        // Server sort names: articles dropped, so "The Brave" files under B.
        val titles = listOf("alpha", "arc", "brave", "bright", "bus", "cue", "dawn").map { MediaItem(it, it.uppercase(), ItemKind.MOVIE, sortName = it) }
        // A count that lands on the letter's last title, past it, or short of it all end at "brave".
        for (estimate in listOf(2, 4, 5, 6, 0, 1)) assertEquals("from $estimate", 2, Browse.firstOfLetter(titles, "B", estimate, descending = false))
        // A letter with no titles: the next title after where it would be.
        assertEquals(5, Browse.firstOfLetter(titles, "C", 3, descending = false))
        assertEquals(6, Browse.firstOfLetter(titles, "D", 0, descending = false))
        assertEquals(titles.size, Browse.firstOfLetter(titles, "Z", 3, descending = false))
        // Z to A: B's first title is the alphabetically last B.
        val reversed = titles.reversed()
        for (estimate in listOf(0, 2, 4, 6)) assertEquals("desc from $estimate", 2, Browse.firstOfLetter(reversed, "B", estimate, descending = true))
        // Without sort names, the name decides (leading "The" ignored).
        assertEquals(1, Browse.firstOfLetter(listOf(MediaItem("1", "Arc", ItemKind.MOVIE), MediaItem("2", "The Brave", ItemKind.MOVIE)), "B", 2, descending = false))
    }

    /** A layout saved with rows there are no more (the two rows, Next Up or Coming up on the user's own page) shows and lists none of them. */
    @Test fun rowsThereAreNoMoreAreDropped() {
        val layout = PageLayout(listOf(
            RowEntry.builtIn("home/next_up"), RowEntry.builtIn("home/latest/a"), RowEntry.builtIn("home/continue_watching").copy(hidden = true),
            RowEntry("c1", RowSource.AppRow("coming_up")), RowEntry("c2", RowSource.AppRow("next_up", "a")), RowEntry("c3", RowSource.AppRow(dev.raven.core.rows.AppRows.CONTINUE_AND_NEXT, "a")),
        ))
        assertEquals(
            listOf("home/continue_and_next", "home/latest/a", "custom/c3"),
            PageComposer.entries(listOf("home/continue_and_next", "home/latest/a"), layout).map { it.rowKey },
        )
    }

    /** A TV library's saved layout from when it had two rows: neither is listed beside the one. A film library keeps Continue Watching. */
    @Test fun aTvLibrarysTwoRowsAreOneNow() {
        fun keys(builtIn: List<String>, vararg saved: String) = PageComposer.entries(builtIn, PageLayout(saved.map { RowEntry.builtIn(it) })).map { it.rowKey }
        val one = "library/tv/continue_and_next"
        assertEquals(listOf(one, "library/tv/favorites"), keys(listOf(one, "library/tv/favorites"), "library/tv/next_up", "library/tv/favorites", "library/tv/continue_watching"))
        // Nothing to continue just now, so the one row isn't there either.
        assertEquals(listOf("library/tv/favorites"), keys(listOf("library/tv/favorites"), "library/tv/continue_watching", "library/tv/next_up", "library/tv/favorites"))
        assertEquals(listOf("library/films/favorites", "library/films/continue_watching"), keys(listOf("library/films/continue_watching", "library/films/favorites"), "library/films/favorites", "library/films/continue_watching"))
    }
}
