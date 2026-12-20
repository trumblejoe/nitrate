package dev.nitrate.core.nights

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlin.test.Test
import kotlin.test.assertEquals

class PickPlotsTest {
    private fun pick(id: String, name: String) = Pick(listOf(MediaItem(id, name, ItemKind.MOVIE)), Words.plain("why"))

    @Test fun entriesCarryEachPlotOrSayThereIsNone() {
        val picks = listOf(pick("a", "Arrival"), pick("b", "Paddington 2"), pick("c", "Alien"))
        val e = PickPlots.entries(picks, listOf("Ships land.", null, "  "))
        assertEquals(listOf("Arrival", "Paddington 2", "Alien"), e.map { it.title })
        assertEquals(Words.plain("Ships land."), e[0].plot)
        assertEquals(listOf(true, false, false), e.map { it.hasPlot })
        assertEquals(words("nights_no_plot"), e[1].plot)
    }

    @Test fun opensOnTheFocusedPickElseTheFirst() {
        val picks = listOf(pick("a", "A"), pick("b", "B"))
        assertEquals(1, PickPlots.startIndex(picks, "b"))
        assertEquals(0, PickPlots.startIndex(picks, null))
        assertEquals(0, PickPlots.startIndex(picks, "gone"))
    }
}
