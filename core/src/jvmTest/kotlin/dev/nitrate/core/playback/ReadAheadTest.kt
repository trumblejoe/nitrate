package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class ReadAheadTest {
    private val mb = ReadAhead.MB.toLong()

    @Test fun aSmallBoxHoldsLessThanMedia3WouldAsk() {
        // An older Fire TV Stick: 128 MB for the whole app, a low-memory device.
        assertEquals(ReadAhead.FLOOR, ReadAhead.targetBytes(128 * mb, lowRam = true))
        assertEquals((256 * mb * 0.35).toInt(), ReadAhead.targetBytes(256 * mb, lowRam = false))
    }

    @Test fun aRoomyDeviceHoldsMoreUpToTheCeiling() {
        assertEquals(ReadAhead.CEILING, ReadAhead.targetBytes(1024 * mb, lowRam = false))
        assertEquals("Read-ahead: up to 89 MB (of 256 MB the app may use)", ReadAhead.describe(ReadAhead.targetBytes(256 * mb, false), 256 * mb))
    }

    @Test fun nitratesDecoderIsLoadedForALittleAtATime() {
        // A few seconds while it starts, then more each second until Media3's own 50 is the limit.
        assertEquals(8_000, ReadAhead.easedMs(0, 1f))
        assertEquals(8_000, ReadAhead.easedMs(10_000, 1f))
        assertEquals(28_000, ReadAhead.easedMs(30_000, 1f))
        // Twice as fast uses it up twice as soon; slower never holds less.
        assertEquals(16_000, ReadAhead.easedMs(0, 2f))
        assertEquals(8_000, ReadAhead.easedMs(0, 0.5f))
    }
}
