package dev.nitrate.core.details

import dev.nitrate.core.model.ItemImages
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LookPagesTest {
    private val poster = DetailsLook.POSTER.style
    private val classic = DetailsLook.CLASSIC.style

    private fun ep(id: String, played: Boolean = false, positionMs: Long = 0, missing: Boolean = false) =
        MediaItem(id, id, ItemKind.EPISODE, user = UserState(played = played, positionMs = positionMs, playedPercentage = if (positionMs > 0) 25.0 else null),
            isMissing = missing)

    @Test
    fun aLookDrawsEveryPageKindClassicNone() {
        LookPage.entries.forEach { page ->
            assertFalse(LookPages.draws(classic, page, MediaItem("m", "Film", ItemKind.MOVIE)))
        }
        assertTrue(LookPages.draws(poster, LookPage.SEASON))
        assertTrue(LookPages.draws(poster, LookPage.COLLECTION))
        assertTrue(LookPages.draws(poster, LookPage.PLAYLIST))
        assertTrue(LookPages.draws(poster, LookPage.TITLE, MediaItem("m", "Film", ItemKind.MOVIE)))
        assertFalse(LookPages.draws(poster, LookPage.TITLE, MediaItem("a", "Album", ItemKind.MUSIC_ALBUM)))
        assertFalse(LookPages.draws(poster, LookPage.TITLE, null))
    }

    @Test
    fun playStartsTheRightThing() {
        val show = MediaItem("s", "Show", ItemKind.SERIES)
        val episodes = listOf(ep("e1", played = true), ep("e2"), ep("e3"))
        assertEquals("e3", LookPages.playTarget(show, nextUp = ep("e3"), episodes = episodes)?.id)
        assertEquals("e1", LookPages.playTarget(show, nextUp = null, episodes = episodes)?.id)
        // A season's page: its first unwatched, whatever the show's next up is.
        assertEquals("e2", LookPages.playTarget(show, nextUp = ep("e3"), episodes = episodes, seasonPage = true)?.id)
        // A season watched through: its first again.
        assertEquals("e1", LookPages.playTarget(show, null, listOf(ep("e1", played = true), ep("e2", played = true)), seasonPage = true)?.id)
        // A missing episode is never Play's.
        assertEquals("e2", LookPages.playTarget(show, null, listOf(ep("e1", missing = true), ep("e2")))?.id)
        val film = MediaItem("m", "Film", ItemKind.MOVIE)
        assertEquals(film, LookPages.playTarget(film, null, emptyList()))
    }

    @Test
    fun progressOnlyPartWay() {
        assertNull(LookPages.progress(ep("a")))
        assertEquals(0.25f, LookPages.progress(ep("b", positionMs = 60_000)))
        assertNull(LookPages.progress(ep("c", played = true, positionMs = 60_000)))
    }

    @Test
    fun ringsAreOffOnFullScreenAndOnlyForKnownRatings() {
        assertTrue(LookPages.rings(poster))
        assertFalse(LookPages.rings(DetailsLook.FULL_FRAME.style.toggled(DetailsTouch.RINGS)))
        val film = MediaItem("m", "Film", ItemKind.MOVIE, communityRating = 7.5f, criticRating = 90f)
        val both = LookPages.ringsOf(film, community = true, critics = true)
        assertEquals(listOf(LookPages.RingKind.COMMUNITY, LookPages.RingKind.CRITICS), both.map { it.kind })
        assertEquals(0.75f, both[0].share)
        assertEquals(0.9f, both[1].share)
        assertEquals(listOf(LookPages.RingKind.CRITICS), LookPages.ringsOf(film, community = false, critics = true).map { it.kind })
        assertTrue(LookPages.ringsOf(MediaItem("x", "X", ItemKind.MOVIE), true, true).isEmpty())
    }

    @Test
    fun aListWithoutAPosterBorrowsItsEntriesNeverAnEpisodeStill() {
        val list = MediaItem("p", "Rainy day", ItemKind.PLAYLIST)
        val still = MediaItem("e", "Ep", ItemKind.EPISODE, seriesId = "s", images = ItemImages(primary = "still", seriesPrimary = "show"))
        val film = MediaItem("f", "Film", ItemKind.MOVIE, images = ItemImages(primary = "film"))
        // The next entry, an episode: its show's poster (its own picture left out so the show's is used).
        val fromEpisode = LookPages.listPoster(list, listOf(film, still), next = still)
        assertEquals("e", fromEpisode.id); assertNull(fromEpisode.images.primary); assertEquals("show", fromEpisode.images.seriesPrimary)
        assertEquals("f", LookPages.listPoster(list, listOf(film), next = null).id)
        // Its own poster wins; none anywhere leaves the page itself.
        val own = list.copy(images = ItemImages(primary = "own"))
        assertEquals(own, LookPages.listPoster(own, listOf(film), next = film))
        assertEquals(list, LookPages.listPoster(list, emptyList(), next = null))
        // The art: the next entry with a backdrop, else the first that has one.
        assertEquals("f", LookPages.listArt(list, listOf(still, film), next = still) { it.id == "f" }.id)
    }

    @Test fun aSeasonInALookIsItsShowsArtworkWithItsEpisodesFirst() {
        assertEquals(DetailsTop.ARTWORK, LookPages.forSeason(DetailsLook.POSTER.style).top)
        assertEquals(DetailsTop.ARTWORK, LookPages.forSeason(DetailsLook.CREDITS.style).top)
        assertEquals(DetailsTop.FULL_FRAME, LookPages.forSeason(DetailsLook.FULL_FRAME.style).top)
        assertEquals(DetailsTop.SIDE_PANEL, LookPages.forSeason(DetailsLook.SIDE_PANEL.style).top)
        assertEquals(DetailsTop.ARTWORK, LookPages.forList(DetailsLook.SIDE_PANEL.style).top)
        assertEquals(DetailsTop.POSTER, LookPages.forList(DetailsLook.POSTER.style).top)
        val episode = dev.nitrate.core.model.MediaItem("e1", "Episode", dev.nitrate.core.model.ItemKind.EPISODE)
        val film = dev.nitrate.core.model.MediaItem("m1", "Film", dev.nitrate.core.model.ItemKind.MOVIE)
        assertEquals(DetailsTop.ARTWORK, LookPages.forPage(DetailsLook.POSTER.style, episode, seasonPage = false).top)
        assertEquals(DetailsTop.POSTER, LookPages.forPage(DetailsLook.POSTER.style, film, seasonPage = false).top)
        val classic = dev.nitrate.core.pages.SeasonLayout.CLASSIC
        assertEquals(dev.nitrate.core.pages.SeasonLayout.TIMELINE, LookPages.seasonLayout(DetailsLook.POSTER.style, classic))
        assertEquals(dev.nitrate.core.pages.SeasonLayout.GRID, LookPages.seasonLayout(DetailsLook.POSTER.style, dev.nitrate.core.pages.SeasonLayout.GRID))
        assertEquals(classic, LookPages.seasonLayout(null, classic))
        assertEquals(classic, LookPages.seasonLayout(DetailsLook.CLASSIC.style, classic))
    }
}
