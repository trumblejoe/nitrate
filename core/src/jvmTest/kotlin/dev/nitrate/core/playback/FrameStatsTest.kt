package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class FrameStatsTest {
    @Test fun framesAreCountedByWhatWasOpen() {
        val f = FrameStats()
        // At 23.976 Hz one refresh is 41.7 ms.
        val refresh = 1000.0 / 23.976
        repeat(8) { f.record("nothing open", 12.0, refresh) }
        f.record("More open", 30.0, refresh)
        f.record("More open", 55.0, refresh)
        f.record("More open", 260.0, refresh)
        assertEquals(
            listOf(
                "With nothing open: 8 frames, 0 late (over one refresh, 41.7 ms), 0 over 100 ms, typical 12 ms, worst 12 ms",
                "With More open: 3 frames, 2 late (over one refresh, 41.7 ms), 1 over 100 ms, typical 55 ms, worst 260 ms",
            ),
            f.lines(),
        )
    }

    @Test fun lateFramesSayWhereTheirTimeWentAndWhichDrewByThemselves() {
        val f = FrameStats(prefix = "On")
        val refresh = 1000.0 / 60
        f.record("Home", 10.0, refresh, FramePhases(input = 1.0, composing = 3.0, layout = 2.0, drawing = 2.0, renderThread = 2.0))
        f.record("Home", 40.0, refresh, FramePhases(composing = 25.0, layout = 5.0, drawing = 4.0, renderThread = 6.0), unprompted = true)
        f.record("Home", 48.0, refresh, FramePhases(composing = 30.0, layout = 6.0, drawing = 4.0, renderThread = 8.0), unprompted = true)
        f.record("Home", 300.0, refresh, FramePhases(waiting = 2.0, layout = 280.0, drawing = 10.0, renderThread = 8.0, gpu = 12.0))
        assertEquals(
            listOf(
                "On Home: 4 frames, 3 late (over one refresh, 16.6 ms), 1 over 100 ms, typical 48 ms, worst 300 ms; " +
                    "late frames typically: waiting 0 ms, input 0 ms, composing and animations 25 ms, layout 6 ms, drawing 4 ms, render thread 8 ms, graphics chip 12 ms; " +
                    "worst frame: waiting 2 ms, input 0 ms, composing and animations 0 ms, layout 280 ms, drawing 10 ms, render thread 8 ms, graphics chip 12 ms; " +
                    "2 drawn with no key pressed for a second (2 late)",
            ),
            f.lines(),
        )
    }

    @Test fun anEffectsFramesAreJudgedAgainstItsOwnPace() {
        val f = FrameStats(prefix = "On")
        val refresh = 1000.0 / 60
        // An effect changing every 33 ms: a 20 ms frame is in time for its next picture, a 40 ms one isn't.
        f.record("Home", 10.0, refresh, unprompted = true, vsyncMs = 0.0)
        f.record("Home", 20.0, refresh, unprompted = true, vsyncMs = 33.3)
        f.record("Home", 40.0, refresh, unprompted = true, vsyncMs = 66.6)
        // A key press is still judged against one refresh.
        f.record("Home", 20.0, refresh, vsyncMs = 99.9)
        assertEquals(
            listOf(
                "On Home: 4 frames, 2 late (over one refresh, 16.6 ms, or an effect's frame over its own pace), 0 over 100 ms, typical 20 ms, worst 40 ms; " +
                    "3 drawn with no key pressed for a second (1 late)",
            ),
            f.lines(),
        )
    }
}
