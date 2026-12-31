package dev.raven.core.playback

import dev.raven.core.companion.SkipWatch
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.SegmentKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SkipLandingTest {
    @Test fun `back to the full frame before when it's near, even with one nearer after`() {
        assertEquals(110_600, SkipLanding.of(112_000, 110_600, 112_100))
        assertEquals(110_000, SkipLanding.of(112_000, 110_000, null))
        assertEquals(112_000, SkipLanding.of(112_000, 112_000, 114_000))
    }

    @Test fun `on to the next when the one before is far`() {
        assertEquals(154_900, SkipLanding.of(154_176, 140_500, 154_900))
        assertEquals(900, SkipLanding.of(400, null, 900))
    }

    @Test fun `exactly there with neither near`() {
        assertEquals(154_176, SkipLanding.of(154_176, 140_500, 156_000))
        assertEquals(154_176, SkipLanding.of(154_176, null, null))
    }

    @Test fun `landing early neither offers the skip again nor calls it wrong`() {
        val intro = MediaSegment(SegmentKind.INTRO, 4_000, 112_000)
        val landed = intro.endMs - SkipLanding.MOST_BACK_MS
        assertNull(PlaybackMoments.skippable(listOf(intro), landed))
        val wrong = mutableListOf<String>()
        SkipWatch { item, _ -> wrong += item }.apply { skipped("e8", intro, 0); position("e8", landed, 500) }
        assertEquals(emptyList(), wrong)
    }
}
