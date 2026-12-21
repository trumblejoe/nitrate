package dev.nitrate.core.stats

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.words.english
import kotlin.test.Test
import kotlin.test.assertEquals

class LibraryUseTest {
    private fun line(name: String, titles: Int, recent: Int, earlier: Int, neverBytes: Long = 0) =
        UseLine(null, name, titles, recent, earlier, titles - recent - earlier, 2_000_000_000_000, neverBytes)

    @Test fun percentsAlwaysMakeAHundred() {
        assertEquals(listOf(34, 33, 33), line("a", 3, 1, 1).percents())
        for (t in 1..40) for (a in 0..t) for (b in 0..(t - a)) assertEquals(100, line("a", t, a, b).percents().sum(), "$a, $b of $t")
        assertEquals(listOf(0, 0, 0), line("a", 0, 0, 0).percents())
    }

    @Test fun aLibraryIsSaidWithTheSpaceNobodyUses() {
        val l = line("Films", 200, 76, 44, 512_000_000_000)
        assertEquals("200 titles · 2.0 TB", l.size.english())
        assertEquals("38% watched in the past year, 22% before that, 40% never (512.0 GB)", l.said.english())
        assertEquals("75% watched in the past year, 25% before that", line("Films", 4, 3, 1).said.english())
    }

    @Test fun additionsAndStoppedShows() {
        assertEquals("1 film added", AdditionsLine(ItemKind.MOVIE, 1, 1, 0, 0).name.english())
        assertEquals("8 shows added", AdditionsLine(ItemKind.SERIES, 8, 4, 1, 3).name.english())
        assertEquals("50% watched within a month, 13% later, 37% not yet", AdditionsLine(ItemKind.SERIES, 8, 4, 1, 3).said.english())
        assertEquals("2 of 3 people stopped, after about 4 of 62 episodes", StoppedShow("a", "A", 3, 2, 4, 62).detail.english())
    }

    @Test fun genresLeastWatchedFirstAndTheLargestOfThose() {
        val u = LibraryUse(emptyList(), listOf(line("Drama", 90, 80, 0), line("War", 8, 0, 8), line("Western", 30, 0, 0)), emptyList(), null, emptyList())
        assertEquals(listOf("Western", "War", "Drama"), u.genres(GenreOrder.LEAST_WATCHED).map { it.name })
        assertEquals(listOf("Drama", "Western", "War"), u.genres(GenreOrder.MOST_TITLES).map { it.name })
    }
}
