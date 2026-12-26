package dev.nitrate.android.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestPlayEndTest {
    @Test
    fun endingFirstWaitsForTheResult() {
        val end = TestPlayEnd()
        assertTrue(end.waits())
        assertTrue("closes once the result is kept", end.kept())
    }

    @Test
    fun resultFirstLeavesClosingToTheEnd() {
        val end = TestPlayEnd()
        assertFalse(end.kept())
        assertFalse("nothing left to wait for", end.waits())
    }
}
