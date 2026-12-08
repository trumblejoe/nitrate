package dev.nitrate.core.family

import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ratings from every country on one scale, and the one lock rule every screen and play path uses. */
class TitleLockTest {
    private val scale = RatingScale.BUILT_IN
    private val above12 = TitleLockSettings(aboveAge = 12)

    private fun film(rating: String?, id: String = "f") = MediaItem(id, "Night Harbour", ItemKind.MOVIE, officialRating = rating)
    private fun episode(rating: String? = null) =
        MediaItem("e1", "Pilot", ItemKind.EPISODE, seriesId = "show", seriesName = "The Cut", officialRating = rating)

    @Test fun ratingsFromEveryCountryShareOneScale() {
        assertEquals(13, scale.ageOf("PG-13"))
        assertEquals(14, scale.ageOf("TV-14"))
        assertEquals(17, scale.ageOf("tv-ma"))
        assertEquals(15, scale.ageOf("15"))
        assertEquals(12, scale.ageOf("12A"))
        assertEquals(16, scale.ageOf("FSK 16"))
        assertEquals(16, scale.ageOf("FSK-16"))
        assertEquals(16, scale.ageOf("DE-16"))
        assertEquals(15, scale.ageOf("GB-15"))
        assertEquals(13, scale.ageOf("US/PG-13"))
        assertEquals(12, scale.ageOf("-12"))
        assertEquals(16, scale.ageOf("16+"))
        assertEquals(15, scale.ageOf("MA15+"))
        assertEquals(0, scale.ageOf("G"))
    }

    @Test fun unratedAndUnknownAreNeverAllAges() {
        assertNull(scale.ageOf(null))
        assertNull(scale.ageOf(" "))
        assertNull(scale.ageOf("NR"))
        assertNull(scale.ageOf("Not Rated"))
        assertNull(scale.ageOf("Banned in Narnia"))
    }

    @Test fun theServersOwnListComesFirst() {
        val server = RatingScale.of(listOf(ParentalRatingInfo("PG", 8), ParentalRatingInfo("KT", 0), ParentalRatingInfo("TV-MA", 18)))
        assertEquals(8, server.ageOf("PG"))
        assertEquals(0, server.ageOf("KT"))
        assertEquals(18, server.ageOf("TV-MA"))
        assertEquals(13, server.ageOf("PG-13"))
    }

    @Test fun locksTitlesAboveTheAge() {
        assertTrue(TitleLock.isLocked(film("15"), above12, scale))
        assertTrue(TitleLock.isLocked(film("PG-13"), above12, scale))
        assertFalse(TitleLock.isLocked(film("12A"), above12, scale))
        assertFalse(TitleLock.isLocked(film("PG"), above12, scale))
        assertFalse(TitleLock.isLocked(film("R"), TitleLockSettings(), scale))
    }

    @Test fun unratedFollowsTheChoice() {
        assertFalse(TitleLock.isLocked(film(null), above12, scale))
        assertTrue(TitleLock.isLocked(film(null), above12.copy(lockUnrated = true), scale))
        assertTrue(TitleLock.isLocked(film("Banned in Narnia"), above12.copy(lockUnrated = true), scale))
        // Home videos and collections carry no rating: never locked for having none.
        assertFalse(TitleLock.isLocked(MediaItem("v", "Beach day", ItemKind.VIDEO), above12.copy(lockUnrated = true), scale))
        assertFalse(TitleLock.isLocked(MediaItem("b", "Films", ItemKind.BOX_SET), above12.copy(lockUnrated = true), scale))
    }

    @Test fun episodesTakeTheirShowsRating() {
        assertTrue(TitleLock.needsSeriesRating(episode()))
        assertTrue(TitleLock.isLocked(episode(), above12, scale, seriesRating = "TV-MA"))
        assertFalse(TitleLock.isLocked(episode(), above12, scale, seriesRating = "TV-Y7"))
        // An episode's own rating wins over its show's.
        assertFalse(TitleLock.needsSeriesRating(episode("TV-PG")))
        assertFalse(TitleLock.isLocked(episode("TV-PG"), above12, scale, seriesRating = "TV-MA"))
        assertEquals("Rated TV-MA", TitleLock.ratedLabel(episode(), "TV-MA").english())
    }

    @Test fun extrasTakeTheirTitlesRating() {
        val trailer = MediaItem("t", "Trailer", ItemKind.VIDEO)
        assertTrue(TitleLock.isLocked(trailer, above12, scale, ownerRating = "R"))
        assertFalse(TitleLock.isLocked(trailer, above12, scale, ownerRating = "PG"))
    }

    @Test fun musicFoldersAndChannelsAreNeverLocked() {
        for (kind in listOf(ItemKind.AUDIO, ItemKind.MUSIC_ALBUM, ItemKind.FOLDER, ItemKind.LIBRARY, ItemKind.TV_CHANNEL, ItemKind.BOOK)) {
            assertFalse(kind.name, TitleLock.isLocked(MediaItem("x", "x", kind, officialRating = "18"), above12.copy(lockUnrated = true), scale))
        }
    }

    @Test fun unlocksCoverOneTitleOrEverythingForAWhile() {
        val now = 1_000_000L
        val just = Unlocks.NONE.withTitle(episode())
        assertFalse(TitleLock.isLocked(episode(), above12, scale, just, now, seriesRating = "TV-MA"))
        assertTrue(TitleLock.isLocked(film("18"), above12, scale, just, now))
        val all = Unlocks.NONE.withEverything(now)
        assertFalse(TitleLock.isLocked(film("18"), above12, scale, all, now + TitleLock.EVERYTHING_MS - 1))
        assertTrue(TitleLock.isLocked(film("18"), above12, scale, all, now + TitleLock.EVERYTHING_MS))
    }

    @Test fun anAdminsCustomRatingComesFirst() {
        // Jellyfin's own parental controls go by an admin's Custom rating over the official one: so does the lock.
        assertTrue(TitleLock.isLocked(film("PG").copy(customRating = "18"), above12, scale))
        assertFalse(TitleLock.isLocked(film("R").copy(customRating = "PG"), above12, scale))
        assertEquals("Rated 18", TitleLock.ratedLabel(film("PG").copy(customRating = "18")).english())
        val show = episode().copy(customRating = " ")
        assertTrue(TitleLock.needsSeriesRating(show))
    }
}
