package dev.nitrate.core.look

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DrenchTest {
    private val base = AppTheme.DRENCH.darkTokens

    /** Every hue, from pale to vivid and light to dark, still reads under Drench's words. */
    @Test fun everyColourReads() {
        for (r in 0..255 step 17) for (g in 0..255 step 17) for (b in 0..255 step 17) {
            val argb = (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
            val t = Drench.drenched(base, argb)
            assertTrue(Drench.reads(t), "colour %06X".format(argb and 0xFFFFFF))
        }
    }

    @Test fun takesTheTitlesHue() {
        val blue = Drench.drenched(base, 0xFF2050D0)
        assertNotEquals(base.ground, blue.ground)
        // Blue leads in the drenched ground.
        val r = (blue.ground shr 16) and 0xFF
        val b = blue.ground and 0xFF
        assertTrue(b > r, "blue ground %06X".format(blue.ground and 0xFFFFFF))
        // Words, accent and focus stay the theme's.
        assertEquals(base.ink, blue.ink)
        assertEquals(base.accent, blue.accent)
        assertEquals(base.focus, blue.focus)
    }

    @Test fun greyKeepsTheThemesOwn() {
        assertEquals(base, Drench.drenched(base, 0xFF808080))
        assertEquals(base, Drench.drenched(base, 0xFF000000))
    }

    @Test fun onlyDrenchMoves() {
        assertEquals(listOf(AppTheme.DRENCH), AppTheme.entries.filter(Drench::moves))
    }
}
