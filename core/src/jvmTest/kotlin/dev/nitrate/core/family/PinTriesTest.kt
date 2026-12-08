package dev.nitrate.core.family

import dev.nitrate.core.words.english
import org.junit.Assert.assertEquals
import org.junit.Test

class PinTriesTest {
    @Test fun theFirstTriesAreFreeThenTheWaitDoublesUpToAQuarterHour() {
        assertEquals(0L, PinTries.waitAfter(4))
        assertEquals(30_000L, PinTries.waitAfter(5))
        assertEquals(60_000L, PinTries.waitAfter(6))
        assertEquals(15 * 60_000L, PinTries.waitAfter(12))
        assertEquals(15 * 60_000L, PinTries.waitAfter(500))
    }

    @Test fun saysHowLongToWait() {
        assertEquals("Too many tries. Try again in 30 seconds.", PinTries.message(29_500).english())
        assertEquals("Too many tries. Try again in 4 minutes.", PinTries.message(4 * 60_000L).english())
    }
}
