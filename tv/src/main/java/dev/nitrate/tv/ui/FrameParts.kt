package dev.nitrate.tv.ui

import android.os.Build
import android.view.FrameMetrics
import dev.nitrate.core.playback.FramePhases
import dev.nitrate.core.playback.FrameStats
import dev.nitrate.tv.ui.ambient.TvIdle

/** Where this frame's time went ([FramePhases]), from Android's frame metrics. */
internal fun FrameMetrics.phases(): FramePhases {
    fun ms(id: Int) = getMetric(id) / 1_000_000.0
    return FramePhases(
        waiting = ms(FrameMetrics.UNKNOWN_DELAY_DURATION),
        input = ms(FrameMetrics.INPUT_HANDLING_DURATION),
        composing = ms(FrameMetrics.ANIMATION_DURATION),
        layout = ms(FrameMetrics.LAYOUT_MEASURE_DURATION),
        drawing = ms(FrameMetrics.DRAW_DURATION),
        renderThread = ms(FrameMetrics.SYNC_DURATION) + ms(FrameMetrics.COMMAND_ISSUE_DURATION) + ms(FrameMetrics.SWAP_BUFFERS_DURATION),
        gpu = if (Build.VERSION.SDK_INT >= 31) ms(FrameMetrics.GPU_DURATION) else null,
    )
}

/** Whether this is the window's first frame (not counted: it draws everything from nothing). */
internal fun FrameMetrics.isFirst(): Boolean =
    Build.VERSION.SDK_INT >= 26 && getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L

/** Records this frame in [stats] under [what]: its time, its parts, and whether a key prompted it. */
internal fun FrameStats.record(what: String, metrics: FrameMetrics, refreshHz: Float) =
    record(
        what,
        metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1_000_000.0,
        1000.0 / refreshHz,
        phases = metrics.phases(),
        unprompted = TvIdle.idleMs() > FrameStats.UNPROMPTED_MS,
        vsyncMs = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) / 1_000_000.0,
    )
