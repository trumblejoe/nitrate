package dev.raven.core.playback

import dev.raven.core.playback.LeapWatch.Then
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class LeapWatchTest {
    private val watch = LeapWatch()
    private var at = 0L
    private fun look(position: Long, after: Long = 500, speed: Float = 1f, converted: Boolean = true): LeapWatch.Leap? {
        at += after
        return watch.look(position, at, speed, converted)
    }

    /** As reported: 0:39:18 straight into 1:18:18. */
    @Test fun `a leap forward goes back, and the false place is never given`() {
        watch.moved(2_357_500, at)
        assertNull(look(2_358_000))
        assertEquals(2_358_000, watch.good(4_697_704, at + 500))
        assertEquals(LeapWatch.Leap(2_358_000, 4_697_704, Then.RELOAD), look(4_697_704))
        assertEquals(2_358_000, watch.good(4_698_000, at + 500))
    }

    @Test fun `the same place again asks for a new stream, then plays on`() {
        for (then in listOf(Then.RELOAD, Then.NEW_STREAM, Then.PLAY_ON)) {
            watch.moved(100_000, at)
            assertEquals(then, look(900_000)?.then)
        }
        assertEquals(900_300, watch.good(900_300, at + 500))
        assertNull(look(900_500))
    }

    @Test fun `a file played as it is has no new stream to ask for`() {
        watch.moved(100_000, at)
        assertEquals(Then.RELOAD, look(900_000, converted = false)?.then)
        watch.moved(100_000, at)
        assertEquals(Then.PLAY_ON, look(900_000, converted = false)?.then)
    }

    @Test fun `a title that leaps everywhere is left alone in the end`() {
        val said = (1..8).map { n -> watch.moved(n * 100_000L, at); look(n * 100_000L + 50_000)?.then }
        assertEquals(List(LeapWatch.MOST_TRIES) { Then.RELOAD } + List(2) { Then.PLAY_ON }, said)
        watch.reset()
        assertNull(look(5_000))
    }

    @Test fun `back is a leap too`() {
        watch.moved(500_000, at)
        assertNotNull(look(480_000))
    }

    @Test fun `skips, waiting, fast playback, late looks and small steps are not leaps`() {
        watch.moved(100_000, at)
        assertNull(look(100_000, after = 60_000))
        assertNull(look(160_000, after = 60_000))
        assertNull(look(280_000, after = 60_000, speed = 2f))
        assertNull(look(289_000))
        assertNull(look(281_000))
        watch.moved(3_000_000, at)
        assertNull(look(3_000_500))
    }
}

class SkipLogTest {
    private val log = SkipLog()

    @Test fun `a skip says from where, to where and by whom`() =
        assertEquals("Skip 0:39:18 -> 1:18:18 by a phone or another app", log.skipped(2_358_000, 4_698_000, SkipBy.ANOTHER_DEVICE, 0)?.text)

    @Test fun `presses one after another are one line`() {
        val first = log.skipped(0, 30_000, SkipBy.CONTROLS, 0)!!
        val second = log.skipped(30_000, 60_000, SkipBy.CONTROLS, 500)!!
        assertEquals("Skip 0:00:00 -> 0:01:00 by the player's controls (2 in a row)", second.text)
        assertEquals(first.text, second.replaces)
        assertNull(log.skipped(60_000, 50_000, SkipBy.CONTROLS, 900)!!.replaces)
        assertNull(log.skipped(50_000, 40_000, SkipBy.GROUP, 1_000)!!.replaces)
        assertNull(log.skipped(40_000, 30_000, SkipBy.GROUP, 9_000)!!.replaces)
    }

    @Test fun `the sound set up again where it is has no line`() = assertNull(log.skipped(5_000, 5_000, SkipBy.RAVEN, 0))
}

class StreamPiecesTest {
    private val pieces = StreamPieces()
    private fun url(n: Int) = "http://s/videos/x/hls1/main/$n.ts?PlaySessionId=p&runtimeTicks=${n * 60_000_000L}&actualSegmentLengthTicks=60000000"
    private fun piece(n: Int, holds: Int = n) = pieces.ended(pieces.asked(url(n))!!, holds * 6_000L + 10_000, 2_048, true)

    @Test fun `only pieces of a stream are noted`() {
        assertNull(pieces.asked("http://s/videos/x/stream?static=true"))
        assertNull(pieces.asked("http://s/videos/x/main.m3u8?a=b"))
        assertNull(pieces.asked("http://s/videos/x/hls1/main/-1.mp4?a=b"))
    }

    @Test fun `pieces in order holding what they should are quiet`() {
        assertNull(piece(391)); assertNull(piece(392)); assertNull(piece(392)); assertNull(piece(393))
        pieces.skipped()
        assertNull(piece(20))
        assertEquals("Piece 20 for 0:02:00, stamped 0:02:10, 2 KB", pieces.lines().last())
    }

    @Test fun `the right piece holding another part of the film is the server's`() {
        piece(392)
        assertEquals("Piece 393 for 0:39:18, stamped 1:18:28, 2 KB (holds 1:18:18 of the film)", piece(393, holds = 783))
        assertNull(piece(394))
    }

    @Test fun `a piece out of turn is the player's`() {
        piece(392)
        assertEquals("Piece 783 for 1:18:18, stamped 1:18:28, 2 KB (out of turn, after 392)", piece(783))
    }

    @Test fun `only the latest are kept`() {
        repeat(40) { piece(it) }
        assertEquals(StreamPieces.KEPT, pieces.lines().size)
    }

    /** ffmpeg's own packets: a program table first, then sound stamped 1.4 s in. */
    @Test fun `the time is read from a transport stream`() {
        fun file(n: Int) = java.io.File("../mobile/src/test/resources/pieces/$n.ts").readBytes()
        assertEquals(1_400, StreamPieces.stamp(file(0)))
        assertEquals(25_464, StreamPieces.stamp(file(12)))
        assertNull(StreamPieces.stamp(ByteArray(1_000)))
        assertNull(StreamPieces.stamp(file(0), 100))
    }
}
