package dev.nitrate.core.look

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/** Every theme, and every light theme's dark twin, can be read: WCAG contrast between its roles. */
class AppThemeTest {
    private fun channel(c: Long, shift: Int): Double {
        val v = ((c shr shift) and 0xFF) / 255.0
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(c: Long) = 0.2126 * channel(c, 16) + 0.7152 * channel(c, 8) + 0.0722 * channel(c, 0)

    private fun contrast(a: Long, b: Long): Double {
        val (hi, lo) = listOf(luminance(a), luminance(b)).sortedDescending()
        return (hi + 0.05) / (lo + 0.05)
    }

    private fun check(name: String, a: Long, b: Long, least: Double, problems: MutableList<String>) {
        val c = contrast(a, b)
        if (c < least) problems += "$name: %.2f, needs %.1f".format(c, least)
    }

    private fun looks() = AppTheme.entries.flatMap { t ->
        listOf("$t" to t.tokens) + (if (t.tokens.light) listOf("$t dark twin" to t.darkTokens) else emptyList())
    }

    @Test fun everyThemeReads() {
        val problems = mutableListOf<String>()
        for ((name, t) in looks()) {
            for ((surface, bg) in listOf("ground" to t.ground, "raised" to t.raised)) {
                check("$name ink on $surface", t.ink, bg, 4.5, problems)
                check("$name muted ink on $surface", t.inkMuted, bg, 4.5, problems)
            }
            check("$name words on the accent", t.onAccent, t.accent, 4.5, problems)
            check("$name focus on ground", t.focus, t.ground, 3.0, problems)
            check("$name alert on ground", t.alert, t.ground, 3.0, problems)
            // Muted words on a focused row or an off switch's track.
            check("$name ink on raisedHigh", t.ink, t.raisedHigh, 4.5, problems)
            if (!t.light) check("$name light accent on a light page", t.lightAccent, 0xFFFAF8F4, 4.5, problems)
        }
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    @Test fun lightThemesHaveADarkTwin() {
        for (t in AppTheme.entries) {
            assertFalse("$t", t.darkTokens.light)
            if (!t.tokens.light) assertEquals(t.tokens, t.darkTokens)
        }
        assertTrue(AppTheme.PAPER.tokens.light)
        // The twin keeps the theme's shapes, typefaces and focus.
        val paper = AppTheme.PAPER
        assertEquals(paper.tokens.focusMark, paper.darkTokens.focusMark)
        assertEquals(paper.tokens.titleFont, paper.darkTokens.titleFont)
        assertEquals(paper.tokens.cornerMedium, paper.darkTokens.cornerMedium)
    }

    @Test fun everyFocusAndSurfaceStyleIsUsed() {
        assertEquals(FocusMark.entries.toSet(), AppTheme.entries.map { it.tokens.focusMark }.toSet())
        assertEquals(SurfaceStyle.entries.toSet(), AppTheme.entries.map { it.tokens.surfaceStyle }.toSet())
    }
}
