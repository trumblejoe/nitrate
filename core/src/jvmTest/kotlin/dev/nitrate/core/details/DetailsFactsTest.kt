package dev.nitrate.core.details

import dev.nitrate.core.diary.OwnWatches
import dev.nitrate.core.words.english
import dev.nitrate.core.model.Airing
import dev.nitrate.core.model.AirDates
import dev.nitrate.core.model.AudioFacts
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaFacts
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.Person
import dev.nitrate.core.model.UserState
import dev.nitrate.core.model.VideoFacts
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DetailsFactsTest {
    private val day = 86_400_000L
    // 2025-03-12 12:00 UTC.
    private val now = 1_741_780_800_000L

    private fun ep(season: Int, n: Int, played: Boolean = false, runtimeMin: Long = 45, position: Long = 0, before: Int? = null, after: Int? = null, aired: Long? = null, last: Long? = null, rating: Float? = null) =
        MediaItem(
            "s${season}e$n", "Title $n", ItemKind.EPISODE, seriesId = "show", seasonNumber = season, indexNumber = n,
            runtimeMs = runtimeMin * 60_000, airsBeforeSeason = before, airsAfterSeason = after, premiereDateMs = aired, communityRating = rating,
            user = UserState(played = played, positionMs = position, lastPlayedMs = last),
        )

    private val show = MediaItem("show", "The Night Reel", ItemKind.SERIES)
    private val seasons = (1..3).map { MediaItem("season-$it", "Season $it", ItemKind.SEASON, seasonNumber = it, indexNumber = it) } +
        MediaItem("season-0", "Specials", ItemKind.SEASON, seasonNumber = 0, indexNumber = 0)

    @Test fun airingSaysWhetherItsRunningAndWhen() {
        assertEquals("Continuing · Sundays 21:00", DetailsFacts.airingLine(show.copy(airing = Airing("Continuing", listOf("Sunday"), "21:00")), seasons)?.english())
        assertEquals("Ended · 3 seasons", DetailsFacts.airingLine(show.copy(airing = Airing("Ended", listOf("Sunday"), "21:00")), seasons)?.english())
        assertEquals("Continuing · Mon, Wed and Fri", DetailsFacts.airingLine(show.copy(airing = Airing("Continuing", listOf("Monday", "Wednesday", "Friday"))), seasons)?.english())
        assertNull(DetailsFacts.airingLine(show, seasons)?.english())
        // The next one by number and day only, never its title.
        assertEquals("Next: S3:E5 · Fri 14 Mar", DetailsFacts.nextAiringLine(ep(3, 5, aired = now + 2 * day))?.english())
    }

    @Test fun progressCountsWatchedAndWhatsLeft() {
        val all = listOf(ep(1, 1, played = true, last = now - 3 * day), ep(1, 2, played = true, last = now - day), ep(2, 1, position = 15 * 60_000), ep(2, 2))
        val p = DetailsFacts.progress(all)!!
        assertEquals(2, p.watched)
        assertEquals(4, p.total)
        assertEquals("2 of 4 watched", DetailsFacts.progressLine(p).english())
        // 30 minutes left of the one under way, 45 of the next.
        assertEquals("1h 15m left", DetailsFacts.leftLine(p.leftMs)?.english())
        assertEquals("Last watched yesterday", DetailsFacts.lastWatchedLine(p.lastWatchedMs, now)?.english())
        assertEquals("4 episodes", DetailsFacts.progressLine(DetailsFacts.progress(all.map { it.copy(user = UserState()) })!!).english())
        assertEquals("All 4 watched", DetailsFacts.progressLine(DetailsFacts.progress(all.map { it.copy(user = UserState(played = true)) })!!).english())
    }

    @Test fun networkAndCreators() {
        val s = show.copy(studios = listOf("HBO"), people = listOf(Person("a", "Ana Bell", null, null, "Creator"), Person("b", "Sam Reel", null, null, "Creator"), Person("c", "Maya", "Iris", null, "Actor")))
        assertEquals("HBO · Created by Ana Bell and Sam Reel", DetailsFacts.networkLine(s)?.english())
        assertNull(DetailsFacts.networkLine(show)?.english())
    }

    @Test fun castSoFarIsOnlyWhoYouveMet() {
        val maya = Person("maya", "Maya Ortiz", "Iris Vale", null, "Actor")
        val sam = Person("sam", "Sam Reel", "The Killer", null, "Actor")
        val s = show.copy(people = listOf(maya, sam))
        val all = listOf(ep(1, 1, played = true), ep(1, 2))
        val people = mapOf("s1e1" to listOf(maya.copy(role = "Iris")), "s1e2" to listOf(sam, Person("guest", "Guest", "Mailman", null, "GuestStar")))
        // Only Maya (as she was first credited); Sam turns up in an episode not seen yet.
        assertEquals(listOf(maya.copy(role = "Iris")), DetailsFacts.castSoFar(s, all, people) { it.user.played })
        // Nothing listed on episodes: nothing to go by.
        assertNull(DetailsFacts.castSoFar(s, all, emptyMap()) { it.user.played })
    }

    @Test fun seasonFactsAndItsSpecials() {
        val season2 = listOf(ep(2, 1, played = true, aired = 1_525_000_000_000L), ep(2, 2, aired = 1_560_000_000_000L))
        assertEquals("2018–2019 · 2 episodes · 1h 30m · 45m left", DetailsFacts.seasonFacts(season2, withLeft = true)?.english())
        assertEquals("2018–2019 · 2 episodes · 1h 30m", DetailsFacts.seasonFacts(season2, withLeft = false)?.english())
        val special = ep(0, 1, before = 2)
        val after = ep(0, 2, after = 2)
        val elsewhere = ep(0, 3, before = 3)
        val all = listOf(ep(1, 1), special) + season2 + listOf(after, elsewhere)
        assertEquals(listOf("s0e1", "s2e1", "s2e2", "s0e2"), DetailsFacts.seasonWithSpecials(seasons[1], season2, all).map { it.id })
        assertEquals(season2, DetailsFacts.seasonWithSpecials(seasons[3], season2, all))
        assertEquals("Special 1", DetailsFacts.label(special).english())
        assertEquals("S2:E1", DetailsFacts.label(season2[0]).english())
    }

    @Test fun episodeLines() {
        assertEquals("Aired 12 Mar 2025", DetailsFacts.airDate(ep(1, 1, aired = now), now + day)?.english())
        assertEquals("Airs 14 Mar 2025", DetailsFacts.airDate(ep(1, 1, aired = now + 2 * day), now)?.english())
        assertEquals("★ 8.4", DetailsFacts.rating(ep(1, 1, rating = 8.43f)))
        // A spoiler (shown spoiler-safe) has no rating.
        assertNull(DetailsFacts.rating(ep(1, 1, rating = 9.7f).copy(spoiler = true)))
        val all = listOf(ep(1, 1), ep(0, 1, after = 1), ep(2, 1))
        assertEquals("s1e1" to "s2e1", DetailsFacts.neighbours(all[1], all).let { it.first?.id to it.second?.id })
        val credits = DetailsFacts.credits(ep(1, 1).copy(people = listOf(Person("d", "Dee", null, null, "Director"), Person("w", "Wes", null, null, "Writer"), Person("x", "Xan", null, null, "Writer"), Person("g", "Gil", "Mailman", null, "GuestStar"))))
        assertEquals("Directed by Dee · Written by Wes and Xan", DetailsFacts.creditLine(credits)?.english())
        assertEquals(listOf("g"), credits.guests.map { it.id })
    }

    @Test fun technicalLines() {
        val f = MediaFacts(
            container = "mkv", sizeBytes = 12_400_000_000, bitrate = 18_200_000,
            video = VideoFacts("hevc", 3840, 2160, "DOVIWithHDR10", 8, 10, 23.976f),
            audio = listOf(AudioFacts("truehd", "Dolby TrueHD + Dolby Atmos", null, 8, "eng", isDefault = true), AudioFacts("ac3", null, null, 6, "spa")),
            subtitles = listOf("eng", "spa", "fre", "ger", "jpn", "kor"),
        )
        assertEquals(
            listOf(
                "4K · Dolby Vision 8 · HDR10 · HEVC 10-bit · 23.976 fps",
                "English · TrueHD Atmos · 7.1",
                "Spanish · Dolby Digital · 5.1",
                "Subtitles: English, Spanish, French, German +2",
                "MKV · 12.4 GB · 18 Mbps",
            ),
            DetailsFacts.technical(f).map { it.english() },
        )
    }

    @Test fun historyAndFinishTime() {
        assertEquals("Watched twice · last 3 days ago", DetailsFacts.historyLine(UserState(played = true, playCount = 5, lastPlayedMs = now - 3 * day), OwnWatches(2, now - 3 * day), now)?.english())
        assertEquals("Watched · last today", DetailsFacts.historyLine(UserState(played = true, playCount = 1, lastPlayedMs = now - 1000), OwnWatches(1, now - 1000), now)?.english())
        assertEquals("Watched 4 times · last 1 Mar 2025", DetailsFacts.historyLine(UserState(played = false, playCount = 9, lastPlayedMs = now), OwnWatches(4, now - 11 * day), now)?.english())
        // Jellyfin's play count (each start) never gives the number, nor makes an unfinished title watched.
        assertEquals("Watched · last 3 days ago", DetailsFacts.historyLine(UserState(played = true, playCount = 3, lastPlayedMs = now - 3 * day), null, now)?.english())
        assertNull(DetailsFacts.historyLine(UserState(played = false, positionMs = 60_000, playCount = 3, lastPlayedMs = now), OwnWatches(0, null), now))
        // Partway through again: the last date is the last finished watch's, or left out.
        assertEquals("Watched · last 3 days ago", DetailsFacts.historyLine(UserState(played = true, positionMs = 60_000, lastPlayedMs = now), OwnWatches(1, now - 3 * day), now)?.english())
        assertEquals("Watched", DetailsFacts.historyLine(UserState(played = true, positionMs = 60_000, lastPlayedMs = now), null, now)?.english())
        assertNull(DetailsFacts.historyLine(UserState(), null, now)?.english())
        assertEquals(now + 30 * 60_000, DetailsFacts.endsAtMs(ep(1, 1, position = 15 * 60_000), now))
        assertNull(DetailsFacts.endsAtMs(show, now))
    }

    @Test fun presetsAndTheSwitches() {
        assertEquals(DetailsPreset.EVERYTHING, DetailsPreset.matching(emptySet()))
        assertEquals(DetailsPreset.MINIMAL, DetailsPreset.matching(DetailsPart.entries.toSet()))
        assertNull(DetailsPreset.matching(setOf(DetailsPart.TIME_LEFT)))
        val prefs = dev.nitrate.core.pages.DisplayPrefs(detailsOff = setOf(DetailsPart.TIME_LEFT))
        assertEquals(false, prefs.shows(DetailsPart.TIME_LEFT))
        assertEquals(true, prefs.shows(DetailsPart.PROGRESS))
    }

    @Test fun easyModeStartsOnMinimalUnlessChosen() {
        val p = dev.nitrate.core.pages.DisplayPrefs()
        assertEquals(DetailsPreset.MINIMAL.off, p.withEasyMode(true).detailsOff)
        // The user's own choice stays, on and off.
        val own = p.copy(detailsOff = setOf(DetailsPart.TIME_LEFT))
        assertEquals(setOf(DetailsPart.TIME_LEFT), own.withEasyMode(true).detailsOff)
        assertEquals(DetailsPreset.MINIMAL.off, p.withEasyMode(true).withEasyMode(false).detailsOff)
        assertEquals(false, p.withEasyMode(true).withEasyMode(false).easyMode)
    }
}
