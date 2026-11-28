package dev.nitrate.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DarkGlassTest {
    @Test fun plainWithoutATitleTintedWithOne() {
        assertEquals(DarkGlass.PLAIN, DarkGlass.tinted(null))
        val red = DarkGlass.tinted(0xFFC03030)
        assertNotEquals(DarkGlass.PLAIN[0], red[0])
        // Tinted at the top (red leads), the same dark glass at the bottom.
        assertTrue(((red[0] shr 16) and 0xFF) > ((red[0] shr 8) and 0xFF))
        assertEquals(DarkGlass.PLAIN[2], red[2])
        // Still a see-through pane, still dark enough for white words.
        red.forEach { assertTrue((it ushr 24) in 0xE0..0xF8) }
        red.forEach { c -> assertTrue(listOf(16, 8, 0).all { ((c shr it) and 0xFF) < 0x70 }) }
    }
}
