package dev.nitrate.core.pages

import dev.nitrate.core.words.english
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The one facts line every screen of both apps shows, as What's shown has it. */
class TitleFactsTest {
    private val film = MediaItem(
        "m1", "Nitrate", ItemKind.MOVIE, productionYear = 2023, officialRating = "PG-13",
        runtimeMs = 116 * 60_000L, communityRating = 7.8f, criticRating = 91f,
        user = UserState(positionMs = 16 * 60_000L),
    )
    private val endsAt: (Long) -> String = { left -> "+${left / 60_000}m" }

    @Test fun everythingOnByDefaultWithTheEndTimeAfterTheRuntime() {
        assertEquals(listOf("2023", "PG-13", "1h 56m", "Ends at +100m", "★ 7.8", "91% critics"), DisplayPrefs().facts(film, endsAt = endsAt).map { it.english() })
    }

    @Test fun eachSwitchLeavesItsFactOut() {
        assertEquals(listOf("PG-13", "1h 56m", "★ 7.8", "91% critics"), DisplayPrefs(year = false, endTime = false).facts(film, endsAt = endsAt).map { it.english() })
        assertEquals(listOf("2023", "PG-13", "Ends at +100m"), DisplayPrefs(runtime = false, communityRating = false, criticRating = false).facts(film, endsAt = endsAt).map { it.english() })
    }

    @Test fun aRowCanLeaveRatingsOutAndNoClockMeansNoEndTime() {
        // A playlist the server gives no length: no "0m", and no time it would end.
        assertEquals(emptyList<String>(), DisplayPrefs().facts(MediaItem("p", "List", ItemKind.PLAYLIST, runtimeMs = 0), endsAt = endsAt).map { it.english() })
        assertEquals(listOf("2023", "PG-13", "1h 56m", "Ends at +100m"), DisplayPrefs().facts(film, ratings = false, endsAt = endsAt).map { it.english() })
        assertEquals(listOf("2023", "PG-13", "1h 56m", "★ 7.8", "91% critics"), DisplayPrefs().facts(film).map { it.english() })
    }

    @Test fun theYearIsAShowsRunAndNothingWhenYearsAreOff() {
        val show = MediaItem("s1", "The Night Reel", ItemKind.SERIES, productionYear = 2021, endYear = 2024)
        assertEquals("2021–2024", DisplayPrefs().yearOf(show))
        assertEquals("2023", DisplayPrefs().yearOf(film))
        assertNull(DisplayPrefs(year = false).yearOf(film))
        // A show has no runtime or end time of its own.
        assertEquals(listOf("2021–2024"), DisplayPrefs(communityRating = false, criticRating = false).facts(show, endsAt = endsAt).map { it.english() })
    }
}
