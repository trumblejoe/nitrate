package dev.nitrate.tv

import dev.nitrate.android.storage.CachedPage
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.PageLayout
import dev.nitrate.core.pages.RowEntry
import dev.nitrate.core.pages.RowSource
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.tv.ui.home.shownRows
import org.junit.Assert.assertEquals
import org.junit.Test

/** The pop-up's preview row comes from a section's rows as its page shows them. */
class MenuSectionsTest {
    private fun row(key: String) = MediaRow(key, dev.nitrate.core.words.Words.plain(key), (1..4).map { MediaItem("$key-$it", "$key $it", ItemKind.MOVIE) }, RowDisplay())

    @Test fun rowsFollowTheUsersOrderAndLeaveOutHiddenOnes() {
        val page = CachedPage(
            builtIn = listOf(row("latest"), row("next_up"), row("genres")),
            custom = mapOf("mine" to row("custom/mine")),
        )
        val layout = PageLayout(listOf(
            RowEntry("mine", RowSource.Collection("c1", "Mine")),
            RowEntry.builtIn("genres"),
            RowEntry.builtIn("latest").copy(hidden = true),
            RowEntry.builtIn("next_up"),
        ))
        assertEquals(listOf("custom/mine", "genres", "next_up"), shownRows(page, layout).map { it.key })
    }

    @Test fun withNoLayoutTheBuiltInOrderStands() {
        val page = CachedPage(builtIn = listOf(row("latest"), row("next_up")))
        assertEquals(listOf("latest", "next_up"), shownRows(page, PageLayout()).map { it.key })
    }
}
