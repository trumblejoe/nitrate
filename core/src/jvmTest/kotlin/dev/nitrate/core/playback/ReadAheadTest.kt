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
}
