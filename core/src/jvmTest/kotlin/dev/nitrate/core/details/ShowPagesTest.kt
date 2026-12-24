package dev.nitrate.core.details

import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ShowPagesTest {
    private fun episode(position: Long = 0, played: Boolean = false) =
        MediaItem("e", "Pilot", ItemKind.EPISODE, seasonNumber = 2, indexNumber = 4, user = UserState(played = played, positionMs = position))

    private fun season(total: Int?, left: Int?, played: Boolean = false) =
        MediaItem("s", "Season 1", ItemKind.SEASON, childCount = total, user = UserState(played = played, unplayedCount = left))

    /** Specials go after the numbered seasons, the rest keeping the server's order; a show of only specials keeps them. */
    @Test fun specialsComeAfterTheNumberedSeasons() {
        fun s(n: Int) = MediaItem("s$n", "S$n", ItemKind.SEASON, indexNumber = n)
        assertEquals(listOf("s1", "s2", "s3", "s0"), ShowPages.specialsLast(listOf(s(0), s(1), s(2), s(3))).map { it.id })
        assertEquals(listOf("s1", "s2"), ShowPages.specialsLast(listOf(s(1), s(2))).map { it.id })
        assertEquals(listOf("s0"), ShowPages.specialsLast(listOf(s(0))).map { it.id })
    }

    @Test fun playSaysWhichEpisodeAndContinuesOnePartWatched() {
        assertEquals("Play S2:E4", ShowPages.playLabel(episode()))
        assertEquals("Continue S2:E4", ShowPages.playLabel(episode(position = 60_000)))
        assertEquals("Play S2:E4", ShowPages.playLabel(episode(position = 60_000, played = true)))
    }

    @Test fun aSeasonSaysHowFarThroughItIs() {
        assertEquals("6 episodes", ShowPages.seasonLine(season(6, 6)).english())
        assertEquals("3 of 6 watched", ShowPages.seasonLine(season(6, 3)).english())
        assertEquals("Watched", ShowPages.seasonLine(season(6, 0, played = true)).english())
        assertEquals(0.5f, ShowPages.seasonProgress(season(6, 3)))
        assertNull(ShowPages.seasonProgress(season(6, 6)))
        assertNull(ShowPages.seasonProgress(season(6, 0, played = true)))
        assertEquals(50.0, ShowPages.seasonCard(season(6, 3)).user.playedPercentage)
    }

    /** The server counts files: a double (S1:E1-E2) is one there, two here, so the count agrees with the episode numbers. */
    @Test fun aDoubleEpisodeCountsAsTwo() {
        fun ep(n: Int, end: Int? = null, played: Boolean = false, season: String = "s") =
            MediaItem("$season$n", "E$n", ItemKind.EPISODE, seasonId = season, seasonNumber = 1, indexNumber = n, indexNumberEnd = end, user = UserState(played = played))
        // Episodes 1 to 10 in nine files; all but the last watched.
        val episodes = listOf(ep(1, end = 2, played = true)) + (3..9).map { ep(it, played = true) } + ep(10)
        val other = MediaItem("other", "Season 2", ItemKind.SEASON, childCount = 6, user = UserState(unplayedCount = 6))
        val (counted, untouched) = ShowPages.counted(listOf(season(9, 1), other), episodes)
        assertEquals("9 of 10 watched", ShowPages.seasonLine(counted).english())
        assertEquals(other, untouched)
        assertEquals(9 to 10, DetailsFacts.counts(episodes))
        assertEquals("9 of 10 watched", DetailsFacts.progressLine(DetailsFacts.progress(episodes)!!).english())
        assertEquals("10 episodes", DetailsFacts.seasonFacts(episodes, withLeft = false)?.english())
        val done = ShowPages.counted(listOf(season(9, 1)), episodes.map { it.copy(user = UserState(played = true)) }).single()
        assertEquals("Watched", ShowPages.seasonLine(done).english())
        // Nothing read yet: the server's own counts.
        assertEquals("8 of 9 watched", ShowPages.seasonLine(ShowPages.counted(listOf(season(9, 1)), emptyList()).single()).english())
    }

    @Test fun withoutATotalItSaysWhatsLeft() {
        assertEquals("4 to watch", ShowPages.seasonLine(season(null, 4)).english())
        assertEquals("", ShowPages.seasonLine(season(null, null)).english())
    }

    /** A season just marked unwatched here keeps its old count of none left until the server answers: none watched. */
    @Test fun aSeasonJustMarkedUnwatchedIsNotWatched() {
        val marked = season(6, 0, played = true).let { it.copy(user = it.user.marked(false, 0)) }
        assertEquals("6 episodes", ShowPages.seasonLine(marked).english())
    }
}
