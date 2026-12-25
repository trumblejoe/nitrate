package dev.nitrate.android.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SinglePeriodTimeline
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(UnstableApi::class)
class EasedLoadControlTest {
    private val player = PlayerId("test")
    private val title = SinglePeriodTimeline(3_600_000_000L, true, false, false, null, MediaItem.Builder().build())
    private var since = -1L
    private val control = EasedLoadControl(64 * 1024 * 1024) { since }.apply { onPrepared(player) }

    private fun loads(aheadMs: Long, rebuffering: Boolean = false, lastRebufferMs: Long = C.TIME_UNSET) = control.shouldContinueLoading(
        LoadControl.Parameters(player, title, MediaSource.MediaPeriodId(title.getUidOfPeriod(0)), 0, aheadMs * 1000, 1f, true, rebuffering, C.TIME_UNSET, lastRebufferMs),
    )

    @Test fun theDevicesDecodersGetItAllAtOnce() {
        assertEquals(listOf(true, true, false), listOf(5_000L, 49_000L, 50_000L).map { loads(it) })
    }

    @Test fun nitratesDecoderGetsAFewSecondsThenMore() {
        since = 0
        assertEquals(listOf(true, false), listOf(7_000L, 9_000L).map { loads(it) })
        since = 30_000
        assertEquals(listOf(true, false), listOf(27_000L, 29_000L).map { loads(it) })
        since = 3_600_000
        assertEquals(listOf(true, false), listOf(49_000L, 50_000L).map { loads(it) })
    }

    @Test fun nothingIsHeldBackWhileItHasRunDry() {
        since = 0
        assertEquals(true, loads(9_000, rebuffering = true))
        assertEquals(true, loads(9_000, lastRebufferMs = 1_000))
    }
}
