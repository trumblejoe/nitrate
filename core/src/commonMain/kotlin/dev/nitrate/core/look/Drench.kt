package dev.nitrate.core.look

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Drench's moving colour: the page's surfaces (ground, raised, raised high and line) take the hue of
 * the title in front (the focused card, the details page's title), deep enough that the theme's words
 * always read. Words, accent, focus and alert stay the theme's own. A picture with no real colour
 * (black and white, grey) keeps Drench's own wine. Each app eases from one colour to the next.
 */
object Drench {
    /** Whether [theme] moves with the title in front. */
    fun moves(theme: AppTheme): Boolean = theme == AppTheme.DRENCH

    /** [base]'s surfaces in the hue of [argb] (a title's main colour), each still reading under the theme's words. */
    fun drenched(base: ThemeTokens, argb: Long): ThemeTokens {
        val (h, s, _) = hsl(argb)
        // Too grey to have a hue: the theme as it is.
        if (s < 0.12) return base
        val sat = s.coerceIn(0.35, 0.62)
        var lift = 1.0
        while (true) {
            val t = base.copy(
                ground = rgb(h, sat, 0.11 * lift),
                raised = rgb(h, sat, 0.16 * lift),
                raisedHigh = rgb(h, sat, 0.21 * lift),
                line = rgb(h, sat * 0.8, 0.32 * lift),
            )
            if (reads(t) || lift < 0.4) return t
            lift -= 0.05
        }
    }

    /** The same rules as the fixed themes: words at 4.5:1 on every surface, focus and alert at 3:1 on the ground. */
    fun reads(t: ThemeTokens): Boolean =
        contrast(t.ink, t.ground) >= 4.5 && contrast(t.ink, t.raised) >= 4.5 && contrast(t.ink, t.raisedHigh) >= 4.5 &&
            contrast(t.inkMuted, t.ground) >= 4.5 && contrast(t.inkMuted, t.raised) >= 4.5 &&
            contrast(t.focus, t.ground) >= 3.0 && contrast(t.alert, t.ground) >= 3.0

    fun contrast(a: Long, b: Long): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun luminance(c: Long): Double {
        fun ch(shift: Int): Double {
            val v = ((c shr shift) and 0xFF) / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    private fun hsl(argb: Long): Triple<Double, Double, Double> {
        val r = ((argb shr 16) and 0xFF) / 255.0
        val g = ((argb shr 8) and 0xFF) / 255.0
        val b = (argb and 0xFF) / 255.0
        val hi = max(r, max(g, b))
        val lo = min(r, min(g, b))
        val l = (hi + lo) / 2
        val d = hi - lo
        if (d == 0.0) return Triple(0.0, 0.0, l)
        val s = d / (1 - abs(2 * l - 1))
        val h = when (hi) {
            r -> 60 * (((g - b) / d) % 6)
            g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }.let { if (it < 0) it + 360 else it }
        return Triple(h, s, l)
    }

    private fun rgb(h: Double, s: Double, l: Double): Long {
        val c = (1 - abs(2 * l - 1)) * s
        val x = c * (1 - abs((h / 60) % 2 - 1))
        val m = l - c / 2
        val (r, g, b) = when {
            h < 60 -> Triple(c, x, 0.0)
            h < 120 -> Triple(x, c, 0.0)
            h < 180 -> Triple(0.0, c, x)
            h < 240 -> Triple(0.0, x, c)
            h < 300 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        fun ch(v: Double) = ((v + m) * 255 + 0.5).toLong().coerceIn(0, 255)
        return (0xFFL shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }
}
