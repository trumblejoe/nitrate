package dev.nitrate.core.pages

import dev.nitrate.core.model.LibraryFilters
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FilterPanelTest {
    private val available = LibraryFilters(genres = listOf("Drama", "Comedy"), years = listOf(1999, 2010), officialRatings = listOf("PG"), tags = listOf("noir", "heist"))

    private fun parts(o: BrowseOptions, codecs: Boolean = true) = FilterPanel.sections(o, available.genres, available, codecs)

    @Test fun theSortComesFirstAndTheCodecsSitJustAboveTheTags() {
        val order = parts(BrowseOptions()).map { it.part }
        assertEquals(FilterPart.SORT, order.first())
        assertEquals(FilterPart.TAGS, order.last())
        assertEquals(FilterPart.AUDIO_CODEC, order[order.size - 2])
        assertFalse(FilterPart.VIDEO_CODEC in parts(BrowseOptions(), codecs = false).map { it.part }, "no codecs unless Nitrate reads them")
    }

    @Test fun qualityAndRatingGoHighestFirst() {
        val s = parts(BrowseOptions()).associateBy { it.part }
        assertEquals(listOf(words("pg_any"), Words.plain("4K"), words("pg_hd_up")), s.getValue(FilterPart.QUALITY).choices.map { it.label })
        assertEquals(listOf(null, 8, 7, 6), s.getValue(FilterPart.RATING).choices.map { it.label.args.firstOrNull() })
    }

    @Test fun eachPartSaysWhatItIsSetToAndWhetherItNarrows() {
        val s = parts(BrowseOptions(watched = WatchFilter.UNWATCHED, genres = listOf("Drama", "Comedy"))).associateBy { it.part }
        assertEquals("pg_unwatched", s.getValue(FilterPart.WATCHED).value.key)
        assertTrue(s.getValue(FilterPart.WATCHED).narrows)
        assertEquals("filter_chosen", s.getValue(FilterPart.GENRES).value.key)
        assertEquals("pg_any", s.getValue(FilterPart.DECADE).value.key)
        assertFalse(s.getValue(FilterPart.DECADE).narrows)
        assertFalse(s.getValue(FilterPart.SORT).narrows, "a sort never counts as a filter")
    }

    @Test fun choosingTurnsAnyOfOverAndOneOfAcross() {
        val o = BrowseOptions()
        val genre = parts(o).first { it.part == FilterPart.GENRES }.choices.first { it.label == Words.plain("Drama") }
        val on = genre.pick(o)
        assertEquals(listOf("Drama"), on.genres)
        assertEquals(emptyList(), parts(on).first { it.part == FilterPart.GENRES }.choices.first { it.chosen }.pick(on).genres)
        val byDate = parts(o).first { it.part == FilterPart.SORT }.choices.first { it.label.key == "pg_date_added" }.pick(o)
        assertEquals(QuerySort.DATE_ADDED, byDate.sort)
        assertTrue(byDate.descending, "a new sort takes its own direction")
    }

    @Test fun theFiltersThatAreOnComeOffOneAtATime() {
        val o = BrowseOptions(watched = WatchFilter.UNWATCHED, tags = listOf("noir"), decade = 1990, videoCodecs = listOf("hevc"))
        val active = FilterPanel.active(o)
        assertEquals(4, active.size)
        assertEquals(o.filterCount, active.size)
        val noHevc = active.first { it.label == Words.plain("HEVC") }.remove(o)
        assertEquals(emptyList(), noHevc.videoCodecs)
        assertEquals(listOf("noir"), noHevc.tags)
        assertEquals(0, active.fold(o) { acc, a -> a.remove(acc) }.filterCount)
    }
}
