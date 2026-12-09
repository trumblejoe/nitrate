package dev.nitrate.core.model

import dev.nitrate.core.words.english
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.EpisodePictures
import dev.nitrate.core.pages.cardPicture
import dev.nitrate.core.partners.Spoilers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Episode cards: the show's poster by default (the episode's own only when the show has none), and spoilers where blur doesn't work. */
class EpisodePicturesTest {
    private val withShowPoster = MediaItem("e1", "Pilot", ItemKind.EPISODE, seriesId = "s1", seriesName = "Show", images = ItemImages(primary = "still", thumb = "thumb", seriesPrimary = "poster"))
    private val noShowPoster = withShowPoster.copy(images = ItemImages(primary = "still", thumb = "thumb"))

    @Test fun byDefaultTheShowsPoster() {
        val pic = DisplayPrefs().cardPicture(withShowPoster)
        assertNull(pic.images.primary, "the episode's own picture is set aside")
        assertNull(pic.images.thumb)
        assertEquals("poster", pic.images.seriesPrimary, "so the show's poster is what's asked for")
    }

    @Test fun theEpisodesOwnWhenTheShowHasNoPoster() {
        assertEquals(noShowPoster, DisplayPrefs().cardPicture(noShowPoster))
    }

    @Test fun theEpisodesOwnWhenChosen() {
        assertEquals(withShowPoster, DisplayPrefs(episodePictures = EpisodePictures.OWN).cardPicture(withShowPoster))
    }

    @Test fun filmsAndShowsUnchanged() {
        val film = MediaItem("m1", "Film", ItemKind.MOVIE, images = ItemImages(primary = "p"))
        assertEquals(film, DisplayPrefs().cardPicture(film))
    }

    @Test fun aSpoilerWithoutBlurNeverShowsItsOwnPicture() {
        val on = DisplayPrefs(hideSpoilers = true)
        val unseen = withShowPoster.copy(indexNumber = 5)
        val safe = Spoilers.safe(unseen, on, emptyList(), null, blurs = false, written = { it.english() }) { false }
        assertTrue(safe.spoiler)
        assertNull(safe.images.primary)
        assertEquals("poster", safe.images.seriesPrimary)
        // Where blur works the spoiler keeps its own (blurred) picture.
        assertEquals("still", Spoilers.safe(unseen, on, emptyList(), null, written = { it.english() }) { false }.images.primary)
        val bare = Spoilers.safe(noShowPoster.copy(indexNumber = 5), on, emptyList(), null, blurs = false, written = { it.english() }) { false }
        assertTrue(bare.spoiler)
        assertTrue(bare.images.primary == null && bare.images.thumb == null, "no picture at all rather than its own")
    }
}
