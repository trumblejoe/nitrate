package dev.nitrate.core.playback

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlayTargetsTest {
    private fun ep(id: String, played: Boolean = false) = MediaItem(id = id, name = id, kind = ItemKind.EPISODE, user = UserState(played = played))

    @Test fun aSeasonPlaysItsFirstEpisodeNotYetWatched() {
        assertEquals("e3", PlayTargets.pick(listOf(ep("e1", true), ep("e2", true), ep("e3"), ep("e4")))?.id)
    }

    @Test fun aSeasonAllWatchedPlaysFromItsFirst() {
        assertEquals("e1", PlayTargets.pick(listOf(ep("e1", true), ep("e2", true)))?.id)
        assertNull(PlayTargets.pick(emptyList()))
    }

    @Test fun onlyShowsAndSeasonsNeedAnEpisode() {
        kotlin.test.assertTrue(PlayTargets.needsEpisode(MediaItem(id = "s", name = "s", kind = ItemKind.SERIES)))
        kotlin.test.assertFalse(PlayTargets.needsEpisode(MediaItem(id = "m", name = "m", kind = ItemKind.MOVIE)))
    }

    private fun inShow(id: String, season: Int, n: Int, played: Boolean = false) =
        MediaItem(id = id, name = id, kind = ItemKind.EPISODE, seriesId = "show", seasonNumber = season, indexNumber = n, user = UserState(played = played))
    private val prologue = inShow("prologue", 0, 1).copy(airsBeforeSeason = 1, airsBeforeEpisode = 1)

    private fun showServer(episodes: List<MediaItem>, nextUp: MediaItem? = null): dev.nitrate.core.MediaServer {
        val unused = java.lang.reflect.Proxy.newProxyInstance(dev.nitrate.core.MediaServer::class.java.classLoader, arrayOf(dev.nitrate.core.MediaServer::class.java)) { _, m, _ -> error("not used: ${m.name}") } as dev.nitrate.core.MediaServer
        return object : dev.nitrate.core.MediaServer by unused {
            override suspend fun episodesForPlay(seriesId: String) = allEpisodes(seriesId)
            override suspend fun allEpisodes(seriesId: String): List<MediaItem> = episodes
            override suspend fun nextUpFor(seriesId: String) = nextUp
        }
    }
    private val show = MediaItem(id = "show", name = "show", kind = ItemKind.SERIES)

    @Test fun aShowNotStartedPlaysWhatItsWatchOrderOpensWith() = kotlinx.coroutines.runBlocking {
        val server = showServer(listOf(inShow("e1", 1, 1), inShow("e2", 1, 2), prologue), nextUp = inShow("e1", 1, 1))
        assertEquals("prologue", PlayTargets.episodeFor(server, show)?.id, "the special placed before season 1, which Jellyfin's Next Up skips")
        assertEquals("prologue", PlayTargets.nextOf(server, "show")?.id)
    }

    @Test fun aShowPartwayPlaysAfterTheLastWatchedAndAShowWatchedStartsAgain() = kotlinx.coroutines.runBlocking {
        val partway = showServer(listOf(prologue.copy(user = UserState(played = true)), inShow("e1", 1, 1, true), inShow("e2", 1, 2)))
        assertEquals("e2", PlayTargets.episodeFor(partway, show)?.id)
        val done = showServer(listOf(prologue.copy(user = UserState(played = true)), inShow("e1", 1, 1, true)))
        assertNull(PlayTargets.nextOf(done, "show"), "nothing next once it's all watched")
        assertEquals("prologue", PlayTargets.episodeFor(done, show)?.id, "Play starts it again from the top of its watch order")
    }

    @Test fun withoutTheEpisodesTheServersNextUpStandsIn() = kotlinx.coroutines.runBlocking {
        assertEquals("e5", PlayTargets.nextOf(showServer(emptyList(), nextUp = inShow("e5", 1, 5)), "show")?.id)
    }

    @Test fun aShowPageOpensOnTheSeasonANextSpecialAirsIn() {
        val seasons = listOf(MediaItem(id = "s1", name = "Season 1", kind = ItemKind.SEASON, indexNumber = 1), MediaItem(id = "s2", name = "Season 2", kind = ItemKind.SEASON, indexNumber = 2),
            MediaItem(id = "s0", name = "Specials", kind = ItemKind.SEASON, indexNumber = 0))
        assertEquals(1, dev.nitrate.core.details.ShowPages.seasonIndexOf(seasons, inShow("x", 0, 3).copy(seasonId = "s0", airsBeforeSeason = 2)))
        assertEquals(2, dev.nitrate.core.details.ShowPages.seasonIndexOf(seasons, inShow("y", 0, 4).copy(seasonId = "s0")), "a special placed nowhere: Specials")
        assertEquals(0, dev.nitrate.core.details.ShowPages.seasonIndexOf(seasons, inShow("z", 1, 2).copy(seasonId = "s1")))
    }
}
