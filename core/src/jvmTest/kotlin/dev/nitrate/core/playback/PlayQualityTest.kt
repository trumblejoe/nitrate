package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlayQualityTest {
    private val day = 24L * 60 * 60 * 1000
    private val hour = 60L * 60 * 1000

    @Test fun playsAddUpAndPeeksDont() {
        var q = PlayQuality()
        q = PlayQuality.record(q, 10 * day, startMs = 1_800, watchedMs = hour, stalls = 0, stalledMs = 0, delivery = PlaybackQuality.ORIGINAL)
        q = PlayQuality.record(q, 12 * day, startMs = 2_400, watchedMs = hour, stalls = 2, stalledMs = 7_200, delivery = PlaybackQuality.SOUND_CONVERTED)
        // A 30-second peek counts for nothing.
        q = PlayQuality.record(q, 12 * day, startMs = 9_000, watchedMs = 30_000, stalls = 1, stalledMs = 5_000, delivery = PlaybackQuality.PICTURE_CONVERTED)
        assertEquals(2, q.plays)
        assertEquals(2_100, q.averageStartMs)
        assertEquals(
            listOf("Plays: 2 in 2 days · 2 h watched", "Start: 2.1 s on average · slowest 2.4 s", "Buffering: 2 times · 0.1% of watching", "Converted: picture 0 · audio only 1 · repackaged 0 of 2"),
            PlayQuality.lines(q, 12 * day).map { "${it.label.english()}: ${it.value.english()}" },
        )
        assertTrue(PlayQuality.problems(q, 12 * day).isEmpty())
    }

    @Test fun anOldCountStartsAfreshAndAnOldOneIsntSent() {
        val old = PlayQuality.record(PlayQuality(), 0, 1_000, hour, 0, 0, PlaybackQuality.ORIGINAL)
        assertEquals(1, PlayQuality.record(old, 40 * day, 1_000, hour, 0, 0, PlaybackQuality.ORIGINAL).plays)
        assertTrue(PlayQuality.lines(old, 40 * day).isEmpty())
    }

    @Test fun slowStartsAndBufferingStandOutForTheAdmin() {
        val q = PlayQuality.record(PlayQuality(), day, startMs = 8_000, watchedMs = hour, stalls = 6, stalledMs = 90_000, delivery = PlaybackQuality.PICTURE_CONVERTED)
        assertEquals(listOf("Plays · slow to start (8.0 s on average)", "Plays · buffering 2.4% of watching"), PlayQuality.problems(q, day))
        val summary = DeviceSummary.build("TV", "Test TV", "Nitrate", day, caps(), PlaybackSettings(playQuality = q), null, emptyList())
        val device = HouseholdDevice("u", "U", "d", "TV", day, summary)
        assertTrue("Plays · buffering 2.4% of watching" in device.problems, device.problems.toString())
    }

    @Test fun picturesAreCountedByWhoDecodedThem() {
        val hour = 3_600_000L
        var q = PlayQuality()
        repeat(4) { q = PlayQuality.record(q, 1_000, 1_000, hour, 0, 0, PlaybackQuality.ORIGINAL, DecoderTier.HARDWARE) }
        repeat(2) { q = PlayQuality.record(q, 1_000, 1_000, hour, 0, 0, PlaybackQuality.ORIGINAL, DecoderTier.NITRATE_SOFTWARE, stuttered = true) }
        val lines = PlayQuality.lines(q, 2_000)
        kotlin.test.assertEquals("4 by this device's hardware · 2 by Nitrate's decoder · stuttered in 2 of 6", lines.single { it.label.english() == "Picture decoded" }.value?.english())
        kotlin.test.assertTrue(PlayQuality.problems(q, 2_000).contains("Plays · the picture stuttered in 2 of 6"))
    }
}
