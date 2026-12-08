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
