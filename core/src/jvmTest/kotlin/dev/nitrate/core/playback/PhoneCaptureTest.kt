package dev.nitrate.core.playback

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The phone's own capture for the TV check ([PhoneCapture], [ToneBlocks], [DisplayReading]): pictures to grids, sound to tone blocks, the display's reads to one line. */
class PhoneCaptureTest {
    @Test fun `a picture becomes a brightness grid`() {
        // 640 × 360: the left half lit (200), the right half dark (50), one bright block top left.
        val frame = PhoneCapture.grid(7L, 640, 360, 32, 18) { x, y -> if (x < 40 && y < 40) 250 else if (x < 320) 200 else 50 }
        assertEquals(7L, frame.atNs)
        assertEquals(32 to 18, frame.cols to frame.rows)
        assertEquals(32 * 18, frame.cells.size)
        assertEquals(250, frame.cells[0])
        assertEquals(200, frame.cells[5 * 32 + 10])
        assertEquals(50, frame.cells[5 * 32 + 20])
        assertEquals(50, frame.cells.last())
    }

    @Test fun `every cell gets pixels however small the picture`() {
        // 32 × 18 pixels into 32 × 18 cells: the step comes down to one pixel each.
        val frame = PhoneCapture.grid(0L, 32, 18, 32, 18, step = 4) { x, y -> x + y * 10 }
        assertEquals(List(32 * 18) { i -> i % 32 + (i / 32) * 10 }, frame.cells)
        // A 4:3 picture into a 16:9 grid: cells are each the mean of what falls in them.
        val wide = PhoneCapture.grid(0L, 320, 240, 16, 9, step = 2) { x, _ -> if (x % 2 == 0) 100 else 0 }
        assertTrue(wide.cells.all { it == 100 }, "every second pixel, all even: ${wide.cells}")
    }

    @Test fun `the camera's real rate`() {
        // 120 a second with a dropped picture and a late one.
        val times = (0 until 240).filter { it != 50 }.map { it * 8_333_333L + if (it == 100) 2_000_000L else 0L }
        assertEquals(120f, PhoneCapture.measuredFps(times)!!, 0.5f)
        assertNull(PhoneCapture.measuredFps(listOf(5L)))
        assertNull(PhoneCapture.measuredFps(emptyList()))
    }

    @Test fun `the exposure holds after settling, before the picture clips move on`() {
        assertEquals(1_800L, PhoneCapture.holdAtMs(300))
        assertEquals(PhoneCapture.HOLD_BY_MS, PhoneCapture.holdAtMs(1_000))
        // A camera slow to open still settles a little.
        assertEquals(2_600L, PhoneCapture.holdAtMs(2_000))
        // Under for HDR highlights, never over for the black steps.
        assertTrue(PhoneCapture.exposureBias(WatchKind.HDR_PEAKS) <= -1f)
        assertTrue(PhoneCapture.exposureBias(WatchKind.BLACK_STEPS) >= 0f)
        assertEquals(16 to 9, PhoneCapture.gridFor(WatchKind.CADENCE))
        assertEquals(32 to 18, PhoneCapture.gridFor(WatchKind.SOUND))
    }

    @Test fun `tone blocks from buffers of any length`() {
        val rate = 48_000
        val second = FloatArray(rate) { i -> (0.4 * sin(2 * PI * 440 * i / rate)).toFloat() }
        val blocks = ToneBlocks(rate)
        // Odd buffer sizes, as a microphone hands them over: what's left over waits for the next.
        var at = 0
        for (size in generateSequence(1_000) { if (it == 1_000) 4_096 else 1_000 }) {
            if (at >= second.size) break
            val n = minOf(size, second.size - at)
            blocks.add(second.copyOfRange(at, at + n), n, 1_000_000_000L + at * 1_000_000_000L / rate)
            at += n
        }
        val tones = blocks.tones
        assertEquals(setOf(440, 60), tones.keys)
        val a = tones.getValue(440)
        assertEquals(20, a.size)
        // Each block 50 ms after the last, the first where the sound started.
        assertEquals(1_000_000_000L, a.first().atNs)
        assertTrue(a.zipWithNext { x, y -> y.atNs - x.atNs }.all { abs(it - 50_000_000L) < 10_000L })
        // The tone at about half its amplitude, the subwoofer's pitch at next to nothing.
        assertTrue(a.all { abs(it.level - 0.2f) < 0.01f }, "${a.map { it.level }}")
        assertTrue(tones.getValue(60).all { it.level < 0.02f })
        assertEquals(0.4f / kotlin.math.sqrt(2f), blocks.loudness, 0.01f)
        // The same as listening to the whole second at once.
        val whole = PhoneWatch.listen(second, rate, 1_000_000_000L, 440)
        assertEquals(whole.map { it.level }, a.map { it.level })
    }

    @Test fun `the display is read every way up until a format shows`() {
        val r = DisplayReading(first = 90)
        assertEquals(listOf(90, 180, 270, 0, 90), List(5) { r.nextTurn() })
        r.add(90, listOf("VOLUME -30"))
        assertNull(r.line)
        r.add(180, listOf("-45.5dB", "DTS HD MSTR"))
        // Found that way up: kept to it.
        assertEquals(listOf(180, 180), List(2) { r.nextTurn() })
        assertEquals("DTS HD MSTR", r.latest)
        // The phone turned round: after a few misses, every way up again.
        repeat(4) { r.add(180, listOf("HDMI 1")) }
        assertEquals(listOf(270, 0), List(2) { r.nextTurn() })
        assertEquals(6, r.reads)
    }

    @Test fun `the line most reads agreed on`() {
        val r = DisplayReading()
        r.add(0, listOf("DOLBY DIGITAL"))
        r.add(0, listOf("DTS HD MSTR"))
        r.add(0, listOf("DTS-HD MSTR"))
        r.add(0, listOf("DOLBY DIGITAL"))
        // A misread letter is the same format: DTS-HD read three times beats Dolby Digital twice.
        r.add(0, listOf("DTS H0 MSTR"))
        assertEquals("DTS H0 MSTR", r.line)
        // Tied: the later wins.
        val t = DisplayReading()
        t.add(0, listOf("DTS"))
        t.add(0, listOf("DOLBY ATMOS"))
        assertEquals("DOLBY ATMOS", t.line)
        assertNull(DisplayReading().line)
    }
}
