package dev.raven.tv.ui.effects

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.raven.core.effects.Occasion
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/*
 * The twenty Dudeist holidays (mockups: https://claude.ai/artifact/9hWVassk8ys4K2bg6HJFgv). Each has
 * its subject along the bottom at the right, where a title's picture leaves room. On a page with rows
 * of cards the rows would cover it, so there it stands smaller at the top right, its feet on the first
 * row's top edge ([DudeistDay.stand]), and nothing is drawn behind the title at the top left.
 */

/** Draws [o] if it's a Dudeist holiday; false for the others. [shelf] is how far down the page its rows begin (a share of the height), null without rows. */
internal fun DrawScope.drawDudeist(o: Occasion, t: Float, k: Float, shelf: Float?, closed: String): Boolean {
    val draw: DudeistDay.() -> Unit = when (o) {
        Occasion.DUDE_YEAR -> { { dudeYear() } }
        Occasion.PAL_O_MINE -> { { palOMine() } }
        Occasion.MAJOR_DUDER -> { { majorDuder() } }
        Occasion.HANGOVER -> { { hangover() } }
        Occasion.DAY_OF_THE_DUDE -> { { dayOfTheDude() } }
        Occasion.EASYSTER -> { { easyster() } }
        Occasion.APRIL_DUDE -> { { aprilDude() } }
        Occasion.LIMBER_DAY -> { { limberDay() } }
        Occasion.SUMMER_SHABBOS -> { { summerShabbos(closed) } }
        Occasion.SUMMER_SLOWSTICE -> { { summerSlowstice() } }
        Occasion.INDUDEPENDENCE_DAY -> { { indudependence() } }
        Occasion.CUSH_HOSANNA -> { { cushHosanna() } }
        Occasion.MELLOWEEN -> { { melloween() } }
        Occasion.THANKIESGIVING -> { { thankiesgiving() } }
        Occasion.MAUDERS_DAY -> { { maudersDay() } }
        Occasion.SLACKERNALIA -> { { slackernalia() } }
        Occasion.KERABOTSMAS -> { { kerabotsmas() } }
        Occasion.WINTER_SLOWSTICE -> { { winterSlowstice() } }
        Occasion.DUDEISTMAS -> { { dudeistmas() } }
        Occasion.ST_MARTYS -> { { stMartys() } }
        else -> return false
    }
    pen { DudeistDay(this, t, k, shelf?.let { it * TALL }).draw() }
    return true
}

private class DudeistDay(private val p: Pen, private val t: Float, private val k: Float, private val shelf: Float?) {
    private val rows = shelf != null
    private val w = p.wide
    /** Added to places laid out on a page 1280 wide, so what stands at the right stays there on a narrower one. */
    private val shift = w - LAID_OUT
    /** Left of this, over rows, are the title and its words. */
    private val clear = w * 0.44f
    /** How much bigger than laid out things on the first row can be (laid out for one starting 208 down). */
    private val grow = (((shelf ?: 208f) - 62) / 146f).coerceIn(0.45f, 1.45f)

    private fun some(n: Int) = (n * k).toInt().coerceAtLeast(1)

    /**
     * The scene's subject, drawn in its own place: standing there, or over rows brought with ([cx], [base])
     * onto the first row's top edge, [scale] its size, its middle at [tx].
     */
    private fun stand(cx: Float, base: Float, scale: Float, tx: Float = 1010f, draw: Pen.() -> Unit) {
        if (shelf == null) p.at(shift, 0f) { p.draw() }
        else p.clipped(clear, 0f, w, shelf) { p.at(tx + shift, shelf, 0f, scale * grow) { p.at(-cx, -base) { p.draw() } } }
    }

    /** Things adrift over the page ([y] of the way down for each): a third pass in front, and few cross the title's picture. */
    private fun adrift(n: Int, speed: Float, sway: Float, draw: Pen.(Int) -> Unit) {
        fun one(i: Int) {
            val y = fr(rnd(i, 5) + t * speed * (0.5f + rnd(i, 2))) * (TALL + 40) - 20
            val x = rnd(i, 3) * w + sin(t * 0.6f + i) * sway
            if (x > w * 0.2f && x < w * 0.78f && y > 90 && y < 430 && i % 3 != 0) return
            if (rows && x < clear && y < 200) return
            p.at(x, y, t * 0.45f + i) { p.draw(i) }
        }
        mid { for (i in 0 until n) if (i % 3 != 0) one(i) }
        front { for (i in 0 until n) if (i % 3 == 0) one(i) }
    }

    fun dudeYear() {
        p.city(t)
        val paper = intArrayOf(0xE8BD62, 0xC94A44, 0x5C86B8, 0xEFE2C4)
        adrift(some(54), 0.018f, 26f) { i -> at(0f, 0f, 0f, 1f, abs(sin(t * 1.2f + i)) + 0.15f) { box(-5f, -3f, 10f, 6f, paper[i % 4]) } }
        mid {
            if (shelf != null) p.flyingRug(960 + shift + sin(t * 0.11f) * 70, shelf * 0.46f + sin(t * 0.23f) * 8, 250 * grow, t, -0.06f)
            else {
                val x = 960 + shift + sin(t * 0.11f) * 130
                val y = 506 + sin(t * 0.23f) * 24
                p.light(x - 30, y + 60, 330f, 0xFFBE78, 0.2f, 0.5f)
                p.flyingRug(x, y, 400f, t, -0.1f + sin(t * 0.2f) * 0.05f)
            }
        }
    }

    fun palOMine() {
        if (!rows) back {
            p.ground(560f, 0x100B0C, 0.95f)
            for (i in 0 until 60) p.light(rnd(i, 3) * w, rnd(i, 5) * 110, 1.5f + rnd(i, 2) * 3, 0xE6ECFF, (0.35f + 0.3f * sin(t * 0.7f + i)) * (1 - rnd(i, 5) * 0.6f))
        }
        mid { stand(0f, 8f, 0.74f) { if (rows) campfire(t) else at(976f, 686f, 0f, 1.08f) { campfire(t) } } }
    }

    private fun Pen.roof(x: Float, y: Float, w: Float, h: Float) = fill(down(y - h, y + h * 0.2f, 0f to 0x5B3222, 0.6f to 0x2C1720, 1f to 0xC88A3A)) {
        m(x - w * 0.62f, y - h * 0.1f); q(x - w * 0.26f, y, x - w * 0.12f, y - h); l(x + w * 0.12f, y - h); q(x + w * 0.26f, y, x + w * 0.62f, y - h * 0.1f)
        q(x + w * 0.4f, y + h * 0.22f, x, y + h * 0.22f); q(x - w * 0.4f, y + h * 0.22f, x - w * 0.62f, y - h * 0.1f); close()
    }

    private fun Pen.temple() {
        val tx = 1060f
        light(tx, 700f, 260f, 0xFFAA50, 0.25f, 0.12f)
        for (i in 0 until 4) {
            val w = 330f - i * 68
            val y = 636f - i * 62
            box(tx - w * 0.36f, y, w * 0.72f, 62f, 0x2A141A)
            for (n in 0 until 7 - i) {
                val x = tx - w * 0.3f + (n + 0.5f) * w * 0.6f / (7 - i)
                fill(0xFFBF66, 0.55f + 0.25f * sin(t * 0.8f + n + i)) { m(x - 7, y + 56); l(x - 7, y + 29); q(x - 7, y + 22, x, y + 22); q(x + 7, y + 22, x + 7, y + 29); l(x + 7, y + 56); close() }
                light(x, y + 38, 40f, 0xFFAA50, 0.22f)
            }
            roof(tx, y + 8, w, 42f)
        }
        fill(0xD9A24C) { m(tx - 13, 420f); q(tx - 4, 392f, tx, 322f); q(tx + 4, 392f, tx + 13, 420f); close() }
    }

    fun majorDuder() {
        back {
            p.bigMoon(1130 + shift, if (rows) 100f else 118f, 60f)
            if (!rows) {
                p.ground(520f, 0x0A0A1A, 0.9f)
                p.fill(down(676f, TALL, 0f to 0x23141C, 1f to 0x0B0810)) { m(560 + shift, TALL); c(760 + shift, 690f, 860 + shift, 682f, w, 684f); l(w, TALL); close() }
            }
        }
        mid { stand(1060f, 698f, 0.46f, tx = 900f) { temple() } }
        // Paper lanterns let go into the night.
        fun lantern(i: Int) {
            val d = rnd(i, 2)
            val x = if (i < 5) 40 + rnd(i, 3) * 190 else rnd(i, 3) * w
            val y = TALL + 60 - fr(rnd(i, 6) + t * 0.011f * (0.5f + d)) * (TALL + 140)
            val s = 9 + d * 21
            if (x > 270 && x < 1000 && y < 460 && i % 2 == 1) return
            if (rows && x < clear && y < 230) return
            p.at(x + sin(t * 0.3f + i) * 14, y, sin(t * 0.5f + i) * 0.07f) {
                p.light(0f, 0f, s * 3.4f, 0xFF963C, 0.4f)
                p.fill(down(-s, s, 0f to 0xD8562A, 0.6f to 0xFF9D3E, 1f to 0xFFF0B8)) { m(-s * 0.55f, s); c(-s * 1.05f, 0f, -s * 0.9f, -s * 1.1f, 0f, -s * 1.15f); c(s * 0.9f, -s * 1.1f, s * 1.05f, 0f, s * 0.55f, s); close() }
            }
        }
        mid { for (i in 0 until some(17)) if (i % 4 != 0) lantern(i) }
        front { for (i in 0 until some(17)) if (i % 4 == 0) lantern(i) }
        if (!rows) mid {
            p.at(shift, 0f) {
                p.smoke(770f, 706f, 300f, 60f, t, 0xBEBEDC, 0.13f, 1f); p.smoke(800f, 706f, 260f, 50f, t + 9, 0xBEBEDC, 0.11f, 4f)
                for (x in floatArrayOf(770f, 785f, 800f)) { p.box(x - 1, 668f, 2.5f, 52f, 0x6D3A20); p.light(x, 668f, 12f, 0xFF6E32, 0.9f) }
            }
        }
    }

    fun hangover() {
        val greens = intArrayOf(0x7FAE4A, 0xB5B04A, 0x5F9340)
        fun leaf(i: Int) {
            val y = fr(rnd(i) + t * 0.012f * (0.5f + rnd(i, 2))) * 760 - 20
            p.at(740 + shift + rnd(i, 6) * 540 + sin(t * 0.5f + i) * 30, y, t * 0.3f + i, 0.3f + rnd(i) * 0.25f) {
                p.at(0f, 0f, 0f, 1f, 0.3f + 0.7f * abs(sin(t * 0.6f + i))) { p.fill(greens[i % 3]) { m(-24f, 0f); q(0f, -18f, 24f, 0f); q(0f, 18f, -24f, 0f); close() } }
            }
        }
        // It hangs from the top of the screen over rows, else from a branch coming in at the right.
        mid {
            if (rows) p.at(1010 + shift, 24f, 0f, 0.74f * grow) { p.sloth(t, 420f) }
            else { p.light(1150 + shift, 330f, 330f, 0xBEDC8C, 0.07f); p.at(1096 + shift, 236f, 0f, 1.04f) { p.sloth(t, 260f) } }
            for (i in 0 until some(14)) if (i % 3 != 0) leaf(i)
        }
        front { for (i in 0 until some(14)) if (i % 3 == 0) leaf(i) }
    }

    fun dayOfTheDude() {
        val p01 = fr(t / 12)
        val roll = (p01 / 0.5f).coerceIn(0f, 1f)
        val y = mix(TALL + 50, LANE_END + 8, roll.pow(0.42f))
        val hit = (p01 - 0.5f) * 12
        back {
            p.lane(1f)
            for ((u, hex) in listOf(-1.02f to 0xFF3C82, 1.02f to 0x3CC8FF)) for ((width, a) in listOf(16f to 0.12f, 7f to 0.3f, 2f to 0.95f))
                p.line(hex, width, a, BlendMode.Plus) { m(p.laneX(u, LANE_END), LANE_END); l(p.laneX(u, TALL), TALL) }
            p.clipped({ shape(p.laneX(-0.72f, LANE_END), LANE_END, p.laneX(0.72f, LANE_END), LANE_END, p.laneX(0.72f, TALL), TALL, p.laneX(-0.72f, TALL), TALL) }) {
                p.light(w / 2, LANE_END + 6, 300f, 0xFFF0D6, 0.5f, 0.7f); p.light(w / 2 - 200, 720f, 260f, 0xFF3C82, 0.24f, 0.5f); p.light(w / 2 + 210, 720f, 260f, 0x3CC8FF, 0.22f, 0.5f)
            }
            val left = p.laneX(-1.2f, LANE_END) - 90
            p.box(left, LANE_END - 66, (w / 2 - left) * 2, 68f, 0x0B0710)
            p.light(w / 2, LANE_END - 30, 200f, 0xFFECCE, 0.5f, 0.35f)
        }
        mid {
            p.clipped(0f, LANE_END - 64, w, LANE_END + 26) {
                for (i in 9 downTo 0) {
                    // Four rows of pins, the farthest drawn first.
                    val row = if (i == 0) 0 else if (i < 3) 1 else if (i < 6) 2 else 3
                    val a = -row + 2 * (i - row * (row + 1) / 2)
                    var dx = 0f
                    var dy = 0f
                    var turn = 0f
                    if (hit > 0 && p01 < 0.86f) {
                        val d = (hit - row * 0.1f).coerceAtLeast(0f)
                        val v = a * 16 + (rnd(i) - 0.5f) * 60
                        dx = v * d.coerceAtMost(1.4f); dy = -70 * d * rnd(i, 4) + 75 * d * d; turn = v * d * 0.05f
                        if (dy > 30) continue
                    }
                    val lowered = if (p01 >= 0.86f) (1 - sm(0.86f, 0.95f, p01)) * -60 else 0f
                    p.at(w / 2 + a * 14 + dx, LANE_END + 5 - row * 4 + dy + lowered, turn, 52f - row * 2) { p.pin() }
                }
            }
            if (roll < 1) {
                val r = mix(64f, 10f, (TALL + 50 - y) / (TALL + 50 - LANE_END - 8))
                p.ball(w / 2 + sin(roll * 2.6f) * 70 * (1 - roll), y - r, r, t * 2.2f, 0x2456A8)
            }
            neon.forEachIndexed { i, s ->
                val x = if (s.x > 640) s.x + shift else s.x
                if (rows && x < clear) return@forEachIndexed
                val flicker = i == 4 && sin(t * 17) > 0.7f && fr(t * 0.13f) < 0.1f
                p.neonStar(x, s.y, s.r, s.hex, if (flicker) 0.3f else 0.75f + 0.25f * sin(t * 0.8f + i * 1.7f), if (i % 2 == 1) 8 else 12)
            }
        }
    }

    private fun Pen.egg(x: Float, y: Float, s: Float, turn: Float, light: Int, dark: Int, trim: Int, i: Int) = at(x, y, turn + sin(t * 0.5f + i) * 0.035f) {
        shadow(0f, s * 0.9f, s * 1.4f, 0.5f, 0.2f)
        val shell: Path.() -> Unit = { m(0f, -s * 1.15f); c(s * 0.75f, -s * 1.1f, s * 1.05f, s, 0f, s); c(-s * 1.05f, s, -s * 0.75f, -s * 1.1f, 0f, -s * 1.15f); close() }
        fill(orb(0f, 0f, s * 1.35f, -s * 0.3f, -s * 0.5f, 0f to 0xFFFFFF, 0.3f to light, 1f to dark), shape = shell)
        clipped(shell) {
            for (at in floatArrayOf(0.42f, 0.66f)) line(trim, s * 0.12f) { for (n in -10..10) { val zig = s * at + if (n % 2 != 0) s * 0.06f else -s * 0.06f; if (n == -10) m(-s, zig) else l(n * s * 0.1f, zig) } }
        }
        at(0f, -s * 0.22f) { shades(s * 1.2f) }
    }

    fun easyster() {
        val y = 626 - sm(0f, 1f, fr(t / 60)) * 50
        val dawn = orb(930f, y, 62f, 0f, 0f, 0f to 0xFFFDF0, 1f to 0xFFE9B4)
        fun Pen.eggs() {
            egg(820f, 652f, 40f, -0.32f, 0x8FC6D8, 0x3A6D92, 0xF8E8B4, 1); egg(1070f, 646f, 56f, 0.28f, 0xF3B27A, 0xB4552F, 0xFFF1CF, 2); egg(1176f, 672f, 34f, 0.5f, 0xD4A3D0, 0x7A4583, 0xFBE3A0, 3)
        }
        val greens = intArrayOf(0x2E4D22, 0x3F6A2B, 0x5B8A37, 0x7DA447, 0x263F1D)
        if (rows) {
            back { stand(1000f, 706f, 0.62f) { sun(930f, y, 62f, 0xFFBE6E, dawn, true, t) } }
            mid { stand(1000f, 706f, 0.62f) { eggs(); blades(t, 90, 40f, greens, 0.7f, 740f, 1240f) { 710f } } }
            return
        }
        back { p.clipped(0f, 0f, w, 700f) { p.at(shift, 0f) { p.sun(930f, y, 62f, 0xFFBE6E, dawn, true, t) } } }
        mid {
            p.hills(672f, 74f, 0.0035f, 2f, shift, down(610f, TALL, 0f to 0x7F9448, 0.35f to 0x4C6B34, 1f to 0x2A4420))
            p.light(930 + shift, 640f, 420f, 0xFFD678, 0.3f, 0.16f)
            p.at(shift, 0f) { p.eggs() }
            p.blades(t, 620, 62f, greens, 0.7f, 0f, w) { 722f }
            val petals = intArrayOf(0xFFF3CF, 0xF6C8D8, 0xFFE07A)
            for (i in 0 until 26) {
                val x = rnd(i, 7) * w
                val by = 684 + rnd(i, 1) * 24
                for (n in 0 until 6) p.oval(x + cos(n * 1.047f) * 5, by + sin(n * 1.047f) * 5, 4f, 3f, petals[i % 3], turn = n.toFloat())
                p.oval(x, by, 2.6f, 2.6f, 0xD98A1E)
            }
        }
    }

    /** The rug rolls out, settles, gets restless and is pulled away, a tumbleweed after it: 13 seconds round. */
    fun aprilDude() {
        val q = fr(t / 13)
        if (!rows) back { p.ground(560f, 0x22140C, 0.9f); for (i in 0 until 9) p.box(0f, 612 + i * i * 1.8f, w, 1.5f, 0x000000, 0.3f) }
        mid {
            stand(850f, 706f, 0.5f, tx = 960f) {
                val x = when {
                    q < 0.3f -> mix(1700f, 850f, 1 - (1 - q / 0.3f).pow(3))
                    q < 0.5f -> 850 - sin((q - 0.3f) * 60) * 5
                    q < 0.62f -> 850 + sm(0.5f, 0.62f, q) * 90
                    else -> 940 - ((q - 0.62f) / 0.2f).pow(2.4f) * 1700
                }
                if (x > -600) {
                    val xs = FloatArray(45)
                    val ys = FloatArray(45)
                    for (i in 0..44) {
                        val s = i / 44f
                        val bump = if (q > 0.3f && q < 0.62f) exp(-(s - fr((q - 0.3f) * 5.2f)).pow(2) * 90) * 46 else 0f
                        val edge = if (q > 0.42f && q < 0.7f) (0.14f - s).coerceAtLeast(0f) * 330 * sm(0.42f, 0.5f, q) else 0f
                        xs[i] = x + (s - 0.5f) * 640
                        ys[i] = 616 - bump - edge - if (q < 0.3f || q > 0.62f) abs(sin(s * 9 - t * 7)) * 16 else 0f
                    }
                    shadow(x - 40, 690f, 400f, 0.5f)
                    rug(xs, ys, -90f, 88f)
                }
                if (q > 0.62f && q < 0.95f) {
                    val gone = (q - 0.62f) / 0.33f
                    for (i in 0 until 26) light(1240 - rnd(i) * 900 * (gone * 2).coerceAtMost(1f), 706 - rnd(i, 4) * 70 * gone, 20 + 40 * gone, 0xD2B48C, 0.16f * (1 - gone), 0.7f, BlendMode.Screen)
                }
                val bx = if (q > 0.5f) mix(-60f, 560f, sm(0.55f, 1f, q)) else mix(560f, 1400f, q * 2)
                at(bx, 668 - abs(sin(bx * 0.02f)) * 34, bx * 0.03f) {
                    for (i in 0 until 30) { val from = rnd(i, 3) * 3; ring((rnd(i) - 0.5f) * 12, (rnd(i, 5) - 0.5f) * 12, 16 + rnd(i, 2) * 14, 10 + rnd(i, 8) * 16, weed[i % 3], 1.5f, from = from, to = from + 2 + rnd(i, 6) * 2, turn = rnd(i, 9) * 6) }
                }
            }
        }
    }

    private fun Pen.tub() {
        val x = 1020f
        val y = 560f
        shadow(x, y + 128, 330f, 0.6f, 0.12f)
        smoke(x - 90, y + 6, 420f, 130f, t, 0xCDDCE8, 0.15f); smoke(x + 80, y + 6, 380f, 110f, t + 7, 0xCDDCE8, 0.13f, 3f); smoke(752f, 610f, 540f, 74f, t * 1.2f, 0xB4D6AA, 0.14f, 5f)
        for (d in intArrayOf(-1, 1)) line(0xC89A4A, 12f) { m(x + d * 150, y + 96); q(x + d * 176, y + 118, x + d * 160, y + 138); q(x + d * 178, y + 146, x + d * 190, y + 136) }
        oval(x, y, 232f, 24f, 0x6F7D86); oval(x, y + 3, 216f, 17f, down(y - 14, y + 20, 0f to 0x1F4450, 1f to 0x5FA3AD))
        for (i in 0 until 40) { val s = rnd(i); oval(x + 20 + (s - 0.5f) * 380, y + 2 - rnd(i, 4) * 15 * sin(s * PI_F), 9 + rnd(i, 2) * 13, 8 + rnd(i, 2) * 10, 0xF5FAFF, 0.3f + rnd(i, 9) * 0.5f) }
        val side: Path.() -> Unit = {
            m(x - 238, y - 2); c(x - 226, y + 92, x - 170, y + 122, x - 90, y + 122); l(x + 90, y + 122); c(x + 170, y + 122, x + 226, y + 92, x + 238, y - 2)
            arcTo(androidx.compose.ui.geometry.Rect(x - 238, y - 28, x + 238, y + 28), 0f, 180f, false); close()
        }
        fill(across(x - 238, x + 238, 0f to 0x8D8A86, 0.25f to 0xF7F2E8, 0.6f to 0xD6CEC2, 1f to 0x77716F), shape = side)
        clipped(side) {
            light(x - 170, y + 120, 220f, 0xFFAA50, 0.35f)
            box(x - 240, y + 20, 480f, 110f, lin(0f, y + 20, 0f, y + 124, 0f to rgb(0x1E141E, 0f), 1f to rgb(0x1E141E, 0.5f)))
        }
        ring(x, y, 238f, 28f, 0xFFFAF0, 7f, to = PI_F)
        wax.forEachIndexed { i, c -> light(c[0], c[1], 60f, 0xFFA046, 0.3f, 0.25f); waxCandle(c[0], c[1], c[2], c[3], t, i * 2.3f) }
    }

    fun limberDay() {
        if (!rows) back { p.ground(540f, 0x0A1016, 0.92f) }
        mid { stand(930f, 712f, 0.6f) { tub() } }
    }

    /** The alley shut and dark, nobody rolling: a sign, two candles and a ball at rest. */
    fun summerShabbos(closed: String) {
        back {
            p.lane(0.26f)
            p.fill(lin(w, 380f, 520 + shift, TALL, 0f to rgb(0x8CAAE6, 0.13f), 1f to rgb(0x8CAAE6, 0f)), blend = BlendMode.Plus) { shape(w, 400f, w, 520f, 720 + shift, TALL, 430 + shift, TALL) }
            p.box(w / 2 - 230, LANE_END - 66, 460f, 68f, 0x07050B)
            for (i in -4..4) p.box(w / 2 + i * 24 - 1, LANE_END - 60, 1.5f, 58f, 0x5A6482, 0.16f)
        }
        mid {
            p.ball(w / 2 - 80, 640f, 46f, 3.3f, 0x1B3566)
            for (i in 0 until 6) {
                val s = neon[i]
                val x = if (s.x > 640) s.x + shift else s.x
                if (rows && x < clear) continue
                p.line(0x8C93A8, s.r * 0.06f, 0.32f) { for (n in 0 until 12) { val g = n / 12f * TURN; val l = s.r * (if (n % 2 == 1) 0.55f else 1f); m(x + cos(g) * s.r * 0.16f, s.y + sin(g) * s.r * 0.16f); l(x + cos(g) * l, s.y + sin(g) * l) } }
            }
            p.at(900 + shift, 0f, sin(t * 0.6f) * 0.03f) {
                for (x in floatArrayOf(-66f, 66f)) p.line(0xC8BEAA, 1.5f, 0.7f) { m(x, 60f); l(x, -20f) }
                p.rounded(-98f, 58f, 196f, 74f, 9f, 0xC8A873); p.rounded(-95f, 61f, 190f, 68f, 7f, 0x2B1710)
                if (closed.isNotEmpty()) p.words(closed, 0f, 107f, 34f, 168f, 0xF0DDB4)
            }
            stand(1062f, 714f, 0.8f, tx = 1090f) {
                light(1062f, 710f, 230f, 0xFFAA50, 0.35f, 0.3f)
                for (x in floatArrayOf(1020f, 1104f)) {
                    fill(across(x - 24, x + 24, 0f to 0x6C6A72, 0.4f to 0xF0ECDF, 1f to 0x55525C)) { m(x - 26, 712f); q(x - 6, 704f, x - 5, 676f); q(x - 15, 664f, x - 14, 654f); l(x + 14, 654f); q(x + 15, 664f, x + 5, 676f); q(x + 6, 704f, x + 26, 712f); close() }
                    waxCandle(x, 656f, 8f, 74f, t, x)
                }
            }
        }
    }

    fun summerSlowstice() {
        val y0 = 592f
        val y = 478 + fr(t / 90 + 0.2f) * 150
        fun Pen.setting() = sun(960f, y, 98f, 0xFF8C3C, down(y - 104, y + 104, 0f to 0xFFF0B0, 0.55f to 0xFFAE4A, 1f to 0xF2553A), false, t)
        if (rows) {
            back { stand(960f, y0, 0.7f, tx = 960f) { setting() } }
            mid { stand(0f, 0f, 0.4f, tx = 1180f) { palm(0f, 20f, 480f, t * 0.5f, 0.35f, 0x150D18, 1); palm(-130f, 20f, 330f, t * 0.5f, -0.4f, 0x1D121C, 6) } }
            return
        }
        back {
            p.clipped(0f, 0f, w, y0) {
                p.box(0f, 400f, w, y0 - 400, lin(0f, 400f, 0f, y0, 0f to rgb(0xFF783C, 0f), 0.35f to rgb(0xFF783C, 0.06f), 1f to rgb(0xFF783C, 0.5f)))
                p.at(shift, 0f) { p.setting(); for (i in 0 until 5) p.oval(960 + sin(t * 0.02f + i) * 140 - 60, 500f + i * 19, 250 + rnd(i) * 160, 4 + rnd(i, 3) * 4, 0x78283C, 0.24f - i * 0.02f) }
            }
            p.sea(y0, down(y0, TALL, 0f to 0xB2523A, 1f to 0x1A1830), t * 0.5f, 960 + shift, 0xFFCE82, 0.85f, 1.2f)
        }
        mid {
            p.palm(1190 + shift, 740f, 520f, t * 0.5f, 0.35f, 0x150D18, 1); p.palm(1270 + shift, 740f, 380f, t * 0.5f, -0.5f, 0x1D121C, 6); p.palm(46f, 740f, 440f, t * 0.5f, 0.16f, 0x150D18, 3)
            p.fill(0x120B15) { m(0f, TALL); l(0f, 688f); q(300f, 700f, 460f, TALL); close() }
            p.fill(0x120B15) { m(w, TALL); l(w, 684f); q(w - 190, 692f, w - 320, TALL); close() }
        }
    }

    fun indudependence() {
        p.city(t)
        val bursts = listOf(Neon(1090f, 130f, 118f, 0xFF5A50), Neon(170f, 128f, 96f, 0x96BEFF), Neon(900f, 84f, 74f, 0xFFF0D7), Neon(1190f, 320f, 82f, 0x78AAFF), Neon(330f, 60f, 60f, 0xFF5A50))
        val turns = floatArrayOf(0f, 0.36f, 0.62f, 0.8f, 0.5f)
        back { bursts.forEachIndexed { i, b -> val x = if (b.x > 640) b.x + shift else b.x; if (!rows || x > clear) p.slowFirework(x, b.y, b.r, b.hex, fr(t / 14 + turns[i])) } }
        mid {
            if (shelf != null) p.flyingRug(860 + shift - sin(t * 0.1f) * 60, shelf * 0.5f + sin(t * 0.25f) * 8, 230 * grow, t * 0.9f, 0.06f)
            else {
                val x = 900 + shift - sin(t * 0.1f) * 150
                val y = 512 + sin(t * 0.25f) * 22
                p.light(x - 30, y + 60, 330f, 0xFFAA78, 0.18f, 0.5f)
                p.flyingRug(x, y, 390f, t * 0.9f, 0.08f)
            }
        }
    }

    private fun Pen.cushion(x: Float, y: Float, w: Float, h: Float, turn: Float, light: Int, dark: Int, n: Int) = at(x, y - sin(t * 0.5f + n) * 2, turn) {
        shadow(0f, h * 0.5f, w * 0.7f, 0.5f, 0.2f)
        val shape: Path.() -> Unit = { m(-w / 2, -h / 2); q(0f, -h * 0.7f, w / 2, -h / 2); q(w * 0.56f, 0f, w / 2, h / 2); q(0f, h * 0.66f, -w / 2, h / 2); q(-w * 0.56f, 0f, -w / 2, -h / 2); close() }
        fill(orb(0f, 0f, w * 0.72f, w * 0.2f, -h * 0.3f, 0f to light, 1f to dark), shape = shape)
        clipped(shape) {
            line(0xFFECC8, 3f, 0.3f) {
                if (n % 2 == 1) for (i in -5..5) { m(i * w * 0.11f - 20, -h); l(i * w * 0.11f + 20, h) }
                else for (i in 1..4) shape(0f, -h * 0.12f * i, w * 0.1f * i, 0f, 0f, h * 0.12f * i, -w * 0.1f * i, 0f)
            }
        }
        line(0xFFE2B4, 2.5f, 0.4f, shape = shape)
    }

    private fun Pen.livingRoom() {
        val lx = 1180f
        light(lx, 340f, if (rows) 520f else 400f, 0xFFB45A, 0.34f)
        box(lx - 4, 330f, 8f, 380f, 0x3A2416); oval(lx, 706f, 52f, 10f, 0x3A2416)
        fill(down(226f, 336f, 0f to 0xF0BD72, 0.6f to 0xFFE3A8, 1f to 0xD9924A)) { shape(lx - 46, 226f, lx + 46, 226f, lx + 84, 336f, lx - 84, 336f) }
        line(0xA05A28, 1.5f, 0.25f) { for (i in -5..5) { m(lx + i * 8.6f, 226f); l(lx + i * 15.4f, 336f) } }
        cushion(1010f, 590f, 200f, 108f, -0.12f, 0xD98450, 0x7A2F1E, 2); cushion(860f, 624f, 210f, 104f, 0.1f, 0x5A8FA0, 0x1D3E52, 1)
        cushion(1090f, 658f, 230f, 98f, 0.05f, 0xD9AD5C, 0x7D4F1E, 3); cushion(930f, 690f, 250f, 86f, -0.03f, 0xA34A52, 0x4D1626, 4)
        at(0f, sin(t * 0.4f) * 2) {
            val throwOver: Path.() -> Unit = { m(1010f, 640f); c(1080f, 616f, 1160f, 640f, 1230f, 690f); l(1240f, TALL); l(1040f, TALL); c(1060f, 700f, 1020f, 680f, 1010f, 640f); close() }
            fill(0xE9DCC2, shape = throwOver)
            clipped(throwOver) {
                for (tone in 0..1) line(if (tone == 0) 0x967850 else 0xA8503A, 2.4f, if (tone == 0) 0.55f else 1f) {
                    for (i in 0 until 22) for (j in 0 until 14) if ((j % 5 == 2) == (tone == 1)) { val x = 1000f + i * 12; val y = 622 + j * 9 + i * 2.2f; m(x, y); l(x + 6, y + 6); l(x + 12, y) }
                }
            }
        }
        // Apples and honey, for a sweet new year.
        val ax = 700f
        oval(ax, 700f, 92f, 15f, 0xD8CBB4); oval(ax, 697f, 78f, 10f, 0xF7EEDC)
        for ((d, r) in listOf(-38f to 27f, 8f to 30f)) {
            oval(ax + d, 676f, r, r * 0.94f, orb(ax + d, 676f, r, -r * 0.3f, -r * 0.4f, 0f to 0xFFC2A0, 0.3f to 0xD63A2C, 1f to 0x6D0F14))
            line(0x4A2C16, 3f) { m(ax + d, 654f); q(ax + d + 2, 644f, ax + d + 8, 640f) }
            oval(ax + d + 14, 644f, 10f, 4f, 0x6D9440, turn = -0.4f)
        }
        rounded(ax + 40, 652f, 34f, 44f, 7f, across(ax + 40, ax + 74, 0f to 0xB8680E, 0.4f to 0xFFC548, 1f to 0xA4560D)); box(ax + 45, 658f, 4f, 30f, 0xFFFFFF, 0.4f); oval(ax + 57, 652f, 17f, 4f, 0xFFE19A)
    }

    fun cushHosanna() {
        if (!rows) back { p.ground(540f, 0x28140C, 0.88f) }
        mid { stand(940f, 712f, 0.4f, tx = 990f) { livingRoom() } }
        front { for (i in 0 until some(22)) p.light(w - 580 + rnd(i) * 560 + sin(t * 0.2f + i) * 20, 650 - fr(rnd(i, 5) + t * 0.008f) * 480, 5f, 0xFFD696, 0.5f) }
    }

    /** A pumpkin in a bathrobe and sunglasses, from its waist. */
    private fun Pen.robed(x: Float, y: Float, s: Float, n: Int) = at(x, y, sin(t * 0.55f + n) * 0.025f, s) {
        val robe: Path.() -> Unit = { m(-60f, -80f); q(-120f, -50f, -138f, 60f); l(138f, 60f); q(120f, -50f, 60f, -80f); close() }
        fill(across(-138f, 138f, 0f to 0x6F6250, 0.35f to 0xCBB893, 0.7f to 0xB09B77, 1f to 0x574B3C), shape = robe)
        clipped(robe) { line(0x6E3C28, 3f, 0.35f) { for (i in -7..7) { m(i * 13f, -90f); l(i * 21f, 70f) } } }
        fill(0xECE6D8) { shape(-30f, -84f, 30f, -84f, 10f, 60f, -10f, 60f) }
        line(0x8C7A5C, 17f) { m(-40f, -82f); q(-24f, -10f, -14f, 60f); m(40f, -82f); q(24f, -10f, 14f, 60f) }
        at(0f, -126f, sin(t * 0.8f + n) * 0.05f) { light(0f, 20f, 130f, 0xFF8C28, 0.25f); roundPumpkin(74f, true) }
    }

    fun melloween() {
        back {
            p.bigMoon((if (rows) 1160 else 1130) + shift, 112f, 58f)
            if (!rows) p.ground(560f, 0x100A14, 0.92f)
            for (i in 0 until 18) p.light(fr(rnd(i) + t * 0.006f * (0.4f + rnd(i, 2))) * (w + 220) - 100, 690 + rnd(i, 5) * 40, 170f, 0xAAA0C8, 0.11f, 0.3f, BlendMode.Screen)
        }
        mid {
            stand(1010f, 706f, 0.72f, tx = 930f) {
                robed(1030f, 664f, 1.12f, 0); robed(800f, 688f, 0.74f, 2)
                at(1200f, 668f) { roundPumpkin(44f, false) }; at(1138f, 694f, 0.1f) { roundPumpkin(26f, false) }; at(908f, 708f) { candyBowl(40f) }
            }
        }
        front {
            for (i in 0 until 5) {
                val x = fr(rnd(i, 1) + t * 0.012f) * (w + 120) - 60
                if (rows && x < clear) continue
                val y = 50 + rnd(i, 4) * 90 + sin(t * 0.7f + i) * 14
                val f = sin(t * 4 + i) * 7
                p.fill(0x0D0912) { m(x, y + 4); q(x - 9, y - 8 + f, x - 24, y - 2 + f); q(x - 13, y + 3, x, y + 9); q(x + 13, y + 3, x + 24, y - 2 + f); q(x + 9, y - 8 + f, x, y + 4); close() }
            }
        }
    }

    private fun Pen.supper() {
        light(980f, 640f, if (rows) 300f else 460f, 0xFFB45A, 0.26f, 0.6f)
        smoke(900f, 566f, 260f, 50f, t, 0xF0E2CE, 0.16f, 1f); smoke(1090f, 540f, 260f, 50f, t + 5, 0xF0E2CE, 0.14f, 3f)
        for ((x, r) in listOf(900f to 120f, 1080f to 150f, 1200f to 90f, 736f to 80f)) shadow(x, 692f, r, 0.6f, 0.14f)
        at(985f, 676f) { takeout(84f, 3, false) }; at(1096f, 692f) { takeout(118f, 1, true) }; at(888f, 694f) { takeout(98f, 9, true) }
        joints(0xA5342A, 6f, 1080f, 566f, 1176f, 432f); joints(0xA5342A, 6f, 1094f, 571f, 1190f, 437f)
        at(732f, 702f) { pie(98f) }; at(1222f, 668f) { roundPumpkin(40f, false) }
    }

    fun thankiesgiving() {
        if (!rows) back {
            p.ground(560f, 0x221008, 0.92f)
            p.box(0f, 664f, w, 60f, down(664f, TALL, 0f to 0x6B3C1E, 1f to 0x2C150A)); p.box(0f, 664f, w, 2f, 0xFFC882, 0.35f)
            for (i in 0 until 12) p.box(rnd(i) * w, 672 + rnd(i, 5) * 40, 180f, 1.5f, 0x1E0C04, 0.35f)
        }
        mid { stand(960f, 702f, 0.6f) { supper() } }
        val reds = intArrayOf(0xC9541E, 0xE09A2C, 0x8F2F1A, 0xD9742A)
        adrift(some(26), 0.022f, 44f) { i ->
            val s = 8 + rnd(i, 8) * 9
            at(0f, 0f, 0f, s, s * (0.4f + 0.6f * abs(sin(t * 0.7f + i)))) {
                fill(reds[i % 4]) { for (n in 0..40) { val a = n / 40f * TURN; val r = 0.55f + 0.45f * abs(cos(a * 2.5f)).pow(0.8f); if (n == 0) m(sin(a) * r, -cos(a) * r) else l(sin(a) * r, -cos(a) * r) } }
                line(0x461808, 0.1f, 0.6f) { m(0f, -0.8f); l(0f, 1.3f) }
            }
        }
    }

    /** One sweep of paint: its color, how wide the brush is, and the curve it follows. */

    /** Brushes sweep paint round the edges, it drips and dries, and the page is clean again: 24 seconds round. */
    fun maudersDay() = mid {
        val q = fr(t / 24)
        val fade = 1 - sm(0.88f, 0.98f, q)
        sweeps.forEachIndexed { n, s ->
            if (rows && n == 3) return@forEachIndexed // behind the title
            val g = sm(n * 0.105f, n * 0.105f + 0.19f, q)
            if (g <= 0f) return@forEachIndexed
            p.at(if (n == 3) 0f else if (n == 0) 0f else shift, 0f, 0f, if (n == 0) w / LAID_OUT else 1f, 1f) {
                for (b in 0 until 22) {
                    val o = (b / 21f - 0.5f) * s.width * 1.7f
                    val end = g * (1 - rnd(b + n) * 0.06f)
                    val z = rnd(b + n * 40)
                    val stroke = Path().apply {
                        for (j in 0..36) {
                            val u = j / 36f * end
                            val x = s.x(u)
                            val y = s.y(u)
                            val dx = s.x(u + 0.01f) - x
                            val dy = s.y(u + 0.01f) - y
                            val l = hypot(dx, dy).coerceAtLeast(0.01f)
                            val r = o * (0.75f + 0.3f * sin(u * 4 + n))
                            if (j == 0) m(x - dy / l * r, y + dx / l * r) else l(x - dy / l * r, y + dx / l * r)
                        }
                    }
                    p.line(s.hex, s.width * 0.11f, fade * (0.7f + z * 0.3f)) { addPath(stroke) }
                    p.line(if (z > 0.5f) 0xFFFFFF else 0x000000, s.width * 0.03f, fade * 0.24f) { addPath(stroke) }
                }
                for (j in 0 until 7) {
                    val u = 0.15f + j * 0.13f
                    if (u > g) continue
                    val d = sm(u, u + 0.8f, q * 3 - n * 0.3f) * (30 + rnd(j + n) * 60)
                    p.rounded(s.x(u) - 3, s.y(u) + s.width * 0.5f, 6f, d, 3f, s.hex, fade); p.oval(s.x(u), s.y(u) + s.width * 0.5f + d, 4.6f, 6f, s.hex, fade)
                }
                for (j in 0 until 16) {
                    val u = rnd(j + n * 9)
                    if (u > g) continue
                    val a = rnd(j + n, 2) * TURN
                    val r = s.width * (1 + rnd(j + n * 3))
                    p.oval(s.x(u) + cos(a) * r, s.y(u) + sin(a) * r, 2 + rnd(j) * 6, 2 + rnd(j, 4) * 5, s.hex, fade)
                }
                if (g < 1) p.at(s.x(g), s.y(g), atan2(s.y(g + 0.01f) - s.y(g), s.x(g + 0.01f) - s.x(g)) + PI_F) {
                    val b = s.width
                    p.rounded(-6f, -b * 0.85f, 34f, b * 1.7f, 8f, 0x2A1A10)
                    p.box(26f, -b * 0.7f, 34f, b * 1.4f, down(-b * 0.7f, b * 0.7f, 0f to 0x8E9299, 0.4f to 0xF4F4F2, 1f to 0x6A6D74))
                    p.fill(down(-20f, 20f, 0f to 0xD99A55, 1f to 0x7A431C)) { m(60f, -b * 0.4f); q(110f, -8f, 230f, -7f); l(230f, 7f); q(110f, 8f, 60f, b * 0.4f); close() }
                }
            }
        }
    }

    private fun Pen.hammock() {
        palm(760f, 690f, 330f, t, -0.22f, 0x4A3520, 2); palm(1192f, 640f, 420f, t, 0.2f, 0x3F2D1B, 5)
        val sway = sin(t * 0.8f) * 7
        fun x(u: Float) = (1 - u) * (1 - u) * 752 + 2 * u * (1 - u) * (980 + sway) + u * u * 1206
        fun y(u: Float, d: Float) = (1 - u) * (1 - u) * 520 + 2 * u * (1 - u) * (672 + d) + u * u * 478
        fill(across(750f, 1200f, 0f to 0xE9D8AE, 0.5f to 0xFBF0D0, 1f to 0xC9AE78)) { m(x(0f), y(0f, -40f)); for (i in 1..40) l(x(i / 40f), y(i / 40f, -40f)); for (i in 40 downTo 0) l(x(i / 40f), y(i / 40f, 26f)); close() }
        for ((d, hex) in listOf(-14f to 0xB5452F, 8f to 0x2F6F86)) line(hex, 7f) { for (i in 3..37) if (i == 3) m(x(i / 40f), y(i / 40f, d)) else l(x(i / 40f), y(i / 40f, d)) }
        at(978 + sway, 574f, sway * 0.008f) {
            oval(-6f, -2f, 92f, 23f, down(-26f, 22f, 0f to 0xD8C39A, 1f to 0x8F7850)); oval(100f, -20f, 21f, 23f, 0xD39A6D)
            ring(108f, -14f, 28f, 27f, 0x8A6236, 11f, from = -1.7f, to = 2.2f, turn = 0.3f)
            at(92f, -24f, -0.5f) { shades(28f) }
            joints(0xD39A6D, 13f, -88f, -4f, -128f, -20f)
            line(0xC4AD82, 12f) { m(40f, -10f); q(30f, 44f, 16f, 62f) }
        }
    }

    fun slackernalia() {
        back {
            p.light(1200 + shift, 40f, 350f, 0xFFE8AA, 0.36f); p.light(1190 + shift, 50f, 110f, 0xFFFAE6, 0.9f)
            if (!rows) {
                p.sea(560f, lin(0f, 560f, 0f, TALL, 0f to rgb(0x4C9EB2, 0.96f), 1f to rgb(0x145470)), t, 1000 + shift, 0xFFFFF0, 0.6f, 3f)
                for (i in 0 until 3) p.line(0xFFFFFF, 3f + i, 0.35f - i * 0.06f) { for (n in 0..63) { val x = n * 12f; val y = 640 + i * 28 + sin(x * 0.02f + t * 0.4f + i) * 5 + sin(t * 0.3f + i * 2) * 8; if (n == 0) m(x, y) else l(x, y) } }
                p.at(shift, 0f) { p.bluff(0xB79A56, 0x5A4A26) }
            }
        }
        mid {
            stand(980f, 690f, 0.44f, tx = 990f) { hammock(); if (rows) blades(t, 90, 34f, straw, 1f, 700f, 1260f) { 694f } else blades(t, 300, 30f, straw, 1f, 520f, LAID_OUT) { bluffY(it) } }
            for (i in 0 until 46) {
                val x = i / 45f * w
                if (rows && x < clear) continue
                val y = 6 + 26 * abs(sin(i / 45f * PI_F * 4))
                for (d in intArrayOf(-1, 1)) p.at(x, y, d * 0.7f + sin(t * 0.4f + i) * 0.04f) { p.oval(12f * d, 6f, 15f, 5.5f, if (i % 2 == 1) 0x7F9A4C else 0x5D7A35, turn = 0.3f * d) }
                if (i % 6 == 3) p.oval(x, y + 12, 6f, 6f, 0xC8452F)
            }
        }
        front {
            for (i in 0 until 4) {
                val x = fr(rnd(i) + t * 0.008f) * (w + 120) - 50
                if (rows && x < clear) continue
                val y = 96 + rnd(i, 5) * 70
                val f = sin(t * 2.4f + i * 2) * 6
                p.line(0xFFFFFF, 2.6f) { m(x - 17, y - 3 + f); q(x - 7, y - 6, x, y); q(x + 7, y - 6, x + 17, y - 3 + f) }
            }
        }
    }

    fun kerabotsmas() {
        back {
            if (!rows) {
                p.sea(566f, lin(0f, 566f, 0f, TALL, 0f to rgb(0x2A3A4E, 0.96f), 1f to rgb(0x090F1A)), t * 0.8f, 640 + shift, 0xAABEDC, 0.3f, 3f)
                p.at(shift, 0f) { p.bluff(0x2B2F35, 0x0C0F14) }
            }
            for (i in 0 until 9) { val x = fr(rnd(i) + t * 0.009f) * (w + 420) - 200; if (!rows || x > clear + 200) p.light(x, 10 + rnd(i, 5) * 40, 260f, 0x182030, 0.5f, 0.25f, BlendMode.SrcOver) }
        }
        val lx = 1046f
        val ly = bluffY(1046f) + 6
        mid {
            stand(1010f, ly + 16, 0.95f) {
                light(lx, ly - 34, 330f, 0xFFB05A, 0.34f + 0.03f * sin(t * 6)); light(lx, ly, 220f, 0xFFAA50, 0.35f, 0.22f)
                val reeds = intArrayOf(0x3A3F3E, 0x24292C, 0x55524A, 0x1A1E22)
                if (rows) blades(t * 1.5f, 70, 40f, reeds, 2.1f, 880f, 1190f) { ly + 14 } else blades(t * 1.5f, 420, 46f, reeds, 2.1f, 480f, LAID_OUT) { bluffY(it) }
                ball(lx - 92, ly - 14, 34f, 3.4f, 0x5A2030)
                at(lx, ly + 12, 0f, 1.5f) {
                    ring(0f, -62f, 17f, 17f, 0x1A1412, 4f, from = PI_F, to = TURN)
                    rounded(-19f, -8f, 38f, 10f, 3f, 0x2A211C); fill(0x2A211C) { shape(-18f, -56f, 18f, -56f, 9f, -70f, -9f, -70f) }
                    box(-15f, -56f, 30f, 48f, 0xFFC878, 0.35f); flame(0f, -14f, 24f, t, 1f)
                    for (d in floatArrayOf(-16f, 0f, 14f)) box(d - 1, -56f, 2f, 48f, 0x2A211C)
                }
                blades(t * 1.5f + 4, 26, 24f, intArrayOf(0x5C5344, 0x3A352E), 1.6f, 960f, 1110f) { if (rows) ly + 20 else bluffY(it) + 10 }
            }
        }
        // Ash on the wind, blowing back the way it came.
        val from = if (rows) shelf!! - 40 else 560f
        fun ash(i: Int) {
            val a = fr(rnd(i) + t * 0.05f * (0.6f + rnd(i, 3)))
            val x = 1010 + shift + a * 420 * (if (rnd(i, 2) > 0.25f) (if (rows) -1f else -2.4f) else 0.5f)
            p.light(x, from - a * 120 * rnd(i, 7) + sin(a * 9 + i + t) * 16, 3 + rnd(i) * 7, 0xCECCCE, 0.5f * sin(a * PI_F), 0.7f, BlendMode.Screen)
        }
        mid { for (i in 0 until some(70)) if (i % 3 != 0) ash(i) }
        front { for (i in 0 until some(70)) if (i % 3 == 0) ash(i) }
    }

    fun winterSlowstice() {
        val low = orb(960f, 580f, 44f, 0f, 0f, 0f to 0xFFFFFF, 1f to 0xFFF1D8)
        if (rows) {
            back { stand(960f, 604f, 1.2f, tx = 900f) { sun(960f, 580f, 44f, 0xFFD6B0, low, false, t) } }
            mid { stand(1160f, 700f, 0.46f, tx = 1090f) { bareTree(1160f, 706f, 128f, -1.62f + sin(t * 0.2f) * 0.005f, 7, 3, 0x1B2330) }; stand(0f, 0f, 1f, tx = 780f) { bareTree(0f, 2f, 28f, -1.5f, 4, 5, 0x34414F) } }
        } else {
            back {
                p.clipped(0f, 0f, w, 636f) { p.at(shift, 0f) { p.sun(960f, 580f, 44f, 0xFFD6B0, low, false, t); p.light(960f, 590f, 620f, 0xFFBE96, 0.3f, 0.35f) } }
                p.hills(690f, 110f, 0.004f, 5f, shift, androidx.compose.ui.graphics.SolidColor(rgb(0x8FA3B8))); p.hills(712f, 90f, 0.0055f, 1f, shift, androidx.compose.ui.graphics.SolidColor(rgb(0xB9C8D8)))
                p.box(0f, 650f, w, 70f, lin(0f, 660f, 0f, TALL, 0f to rgb(0xE6EEF8, 0f), 1f to rgb(0xECF3FC, 0.95f))); p.light(960 + shift, 690f, 330f, 0xFFD6B4, 0.4f, 0.14f)
            }
            mid {
                p.bareTree(1160 + shift, 700f, 128f, -1.62f + sin(t * 0.2f) * 0.005f, 7, 3, 0x1B2330); p.bareTree(110f, 706f, 96f, -1.5f, 6, 8, 0x1B2330); p.bareTree(800 + shift, 690f, 34f, -1.55f, 4, 5, 0x34414F)
            }
        }
        p.slowSnow(t, some(170), 0.006f, 0.85f)
    }

    /** A bowling pin in a Santa hat, one unit tall. */
    private fun Pen.santaPin() {
        pin()
        fill(across(-0.15f, 0.2f, 0f to 0x7C1016, 0.5f to 0xD92F2C, 1f to 0x8E151A)) { m(-0.15f, -0.87f); q(-0.06f, -1.22f, 0.14f, -1.2f); q(0.27f, -1.14f, 0.24f, -0.98f); q(0.16f, -1.08f, 0.13f, -0.88f); close() }
        rounded(-0.165f, -0.92f, 0.33f, 0.075f, 0.036f, 0xF6F1E6); oval(0.245f, -0.96f, 0.045f, 0.045f, 0xF6F1E6)
    }

    fun dudeistmas() {
        if (!rows) back { p.ground(580f, 0x120A0E, 0.9f) }
        mid {
            p.bulbs(t, 2f, 34f, 4, false)
            p.bulbs(t + 2, 712f, -22f, 5, true)
            stand(980f, 700f, 0.56f) {
                at(1064f, 694f) { mug(106f, t) }
                shadow(872f, 700f, 80f, 0.6f); at(872f, 700f, sin(t * 0.5f) * 0.015f, 190f) { santaPin() }
            }
        }
        p.slowSnow(t, some(90), 0.012f, 0.7f)
    }

    /** Marty dances in his leaves, and his friends have come to watch from the front row. */
    fun stMartys() {
        val y = 590f
        val x = 1062f
        val scale = 0.41f
        // Over rows the stage runs to the page's right edge, its curtain and light down from the top of the screen.
        val top = if (shelf == null) -10f else 706 - shelf / (scale * grow) - 10
        // Clear of the letters down the side of a poster wall.
        val right = if (shelf != null && shelf < 0.25f * TALL) LAID_OUT - 96 else LAID_OUT
        if (!rows) back { p.ground(560f, 0x0C080C, 0.9f) }
        mid {
            stand(LAID_OUT, 706f, scale, tx = right) {
                for (i in 0..1) {
                    val r = if (i == 0) 134f else 120f
                    val a = if (i == 0) 0.17f else 0.3f
                    fill(lin(0f, top, 0f, y, 0f to rgb(0xFFEECC, a), 1f to rgb(0xFFEECC, a * 0.35f)), blend = BlendMode.Plus) { shape(1148f, top, 1172f, top, x + r, y, x - r, y) }
                }
                light(x, y - 120, 210f, 0xFFE2B0, 0.28f, 1.1f)
                for (i in 0 until 9) {
                    val q = 1190 + i * 11.3f
                    val s = sin(t * 0.45f + i * 0.8f) * 3
                    fill(across(q, q + 11.3f, 0f to 0x4A0C13, 0.45f to 0xB32D31, 0.7f to 0x8C1F26, 1f to 0x36070C)) { shape(q, top, q + 12, top, q + 12 + s, y - 14, q + s, y - 14) }
                }
                fill(down(y - 16, y + 20, 0f to 0x9A6238, 1f to 0x6B3D20)) { shape(800f, y - 16, LAID_OUT + 60, y - 16, LAID_OUT + 60, y + 20, 770f, y + 20) }
                box(770f, y + 20, LAID_OUT - 710, 120f, down(y + 20, 700f, 0f to 0x3A1E10, 1f to 0x160A06))
                oval(x, y, 122f, 13f, 0xFFEEC8, 0.55f)
                at(x, y, 0f, 0.98f) { dancer() }
                for (i in 0 until 26) light(x + 50 + (rnd(i) - 0.5f) * 190 * rnd(i, 1), top + fr(rnd(i, 5) + t * 0.006f) * (y - top), 3.5f, 0xFFF0D2, 0.45f)
                // Now and then they applaud.
                val q = fr(t / 18)
                val clap = sm(0.8f, 0.84f, q) * (1 - sm(0.95f, 0.99f, q))
                watcher(838f, 1f, 0, clap)
                watcher(956f, 1.08f, 1, clap)
                watcher(1192f, 1f, 2, clap)
            }
        }
    }

    /** One of the friends in the front row, from behind: no more than a shape with the stage's light round it. */
    private fun Pen.watcher(x: Float, scale: Float, i: Int, clap: Float) = at(x + sin(t * 0.4f + i * 2) * 2, 722f, sin(t * 0.35f + i) * 0.015f, scale) {
        if (clap > 0.01f) for (d in intArrayOf(-1, 1)) {
            val hx = d * (13 + 9 * abs(sin(t * 9 + i)))
            val hy = -168f - i * 3
            val arm = floatArrayOf(d * 50f, -60f, d * 52f, mix(-70f, -120f, clap), mix(d * 50f, hx, clap), mix(-50f, hy, clap))
            limb(arm, 0, 2, 4, 20f, 11f, 0x1D1419)
            oval(arm[4], arm[5] - 6, 7f, 12f, 0x3A2A2E, clap, turn = -d * 0.2f)
        }
        fill(down(-150f, 0f, 0f to 0x2B1F26, 1f to 0x0D090C)) { m(-68f, 0f); q(-68f, -66f, -26f, -76f); l(26f, -76f); q(68f, -66f, 68f, 0f); close() }
        line(0xFFD6A0, 2.4f, 0.4f) { m(-60f, -40f); q(-52f, -70f, -24f, -76f); m(24f, -76f); q(52f, -70f, 60f, -40f) }
        box(-12f, -92f, 24f, 24f, 0x1A1116)
        if (i == 1) {
            fill(across(-34f, 34f, 0f to 0x4A3527, 0.5f to 0x2A1D17, 1f to 0x4A3527)) { m(-31f, -62f); q(-38f, -146f, 0f, -148f); q(38f, -146f, 31f, -62f); q(0f, -52f, -31f, -62f); close() }
            line(0xFFD6A0, 1.6f, 0.16f) { for (n in -4..4) { m(n * 3f, -144f); q(n * 9f, -110f, n * 6.6f, -60f) } }
        } else {
            oval(0f, -112f, 26f, 31f, 0x241920)
            if (i == 0) fill(0x33251F) { m(-28f, -112f); q(-30f, -143f, 0f, -143f); q(30f, -143f, 28f, -112f); close() }
            else fill(0x4C3524) { m(-29f, -104f); q(-33f, -147f, 0f, -148f); q(33f, -147f, 29f, -104f); q(0f, -92f, -29f, -104f); close() }
        }
        val r = if (i == 1) 34f else 31f
        ring(0f, -115f, r, r, 0xFFDAA8, 2f, 0.5f, -PI_F * 0.82f, -PI_F * 0.18f)
    }

    /** From joint [a] through [m] to [b] of [j], narrowing from [from] to [to], rounded at both ends. */
    private fun Pen.limb(j: FloatArray, a: Int, m: Int, b: Int, from: Float, to: Float, hex: Int) {
        val ax = j[a]; val ay = j[a + 1]; val bx = j[b]; val by = j[b + 1]
        // The curve passes through the middle joint.
        val mx = 2 * j[m] - (ax + bx) / 2
        val my = 2 * j[m + 1] - (ay + by) / 2
        val n = 12
        val side = FloatArray((n + 1) * 4)
        for (i in 0..n) {
            val u = i / n.toFloat()
            val dx = (1 - u) * (mx - ax) + u * (bx - mx)
            val dy = (1 - u) * (my - ay) + u * (by - my)
            val half = mix(from, to, u) / 2 / kotlin.math.hypot(dx, dy).coerceAtLeast(0.01f)
            val px = (1 - u) * (1 - u) * ax + 2 * u * (1 - u) * mx + u * u * bx
            val py = (1 - u) * (1 - u) * ay + 2 * u * (1 - u) * my + u * u * by
            side[i * 2] = px - dy * half; side[i * 2 + 1] = py + dx * half
            val back = (2 * n + 1 - i) * 2
            side[back] = px + dy * half; side[back + 1] = py - dx * half
        }
        fill(hex) { shape(*side) }
        oval(ax, ay, from / 2, from / 2, hex)
        oval(bx, by, to / 2, to / 2, hex)
    }

    /** One dancer, no more than a shape in the light, going slowly from pose to pose in a few well-placed leaves. */
    private fun Pen.dancer() {
        val dark = 0x23141A
        val at = t / 4.5f
        val turn = at.toInt()
        val go = sm(0.35f, 1f, at - turn)
        val one = POSES[turn % POSES.size]
        val two = POSES[(turn + 1) % POSES.size]
        val sway = sin(t * 1.1f) * 2
        val j = FloatArray(one.size)
        for (i in j.indices step 2) {
            val y = mix(one[i + 1], two[i + 1], go)
            j[i] = mix(one[i], two[i], go) - sway * y / 180
            j[i + 1] = y - if (y < -20) sin(go * PI_F) * 5 else 0f
        }
        shadow(0f, 2f, 56f, 0.7f)
        for (d in intArrayOf(-1, 1)) {
            val knee = if (d < 0) 14 else 18
            val foot = knee + 2
            val hip = floatArrayOf(j[0] + d * 6, j[1], j[knee], j[knee + 1], j[foot], j[foot + 1])
            limb(hip, 0, 2, 4, 21f, 9f, dark)
            val a = kotlin.math.atan2(j[foot + 1] - j[knee + 1], j[foot] - j[knee]) - if (j[foot] < 0) -0.7f else 0.7f
            joints(dark, 8f, j[foot], j[foot + 1], j[foot] + cos(a) * 12, minOf(2f, j[foot + 1] + sin(a) * 12))
            val elbow = if (d < 0) 6 else 10
            limb(floatArrayOf(j[2] + d * 13, j[3] - 6, j[elbow], j[elbow + 1], j[elbow + 2], j[elbow + 3]), 0, 2, 4, 14f, 6f, dark)
        }
        limb(floatArrayOf(j[0], j[1], (j[0] + j[2]) / 2, (j[1] + j[3]) / 2, j[2], j[3]), 0, 2, 4, 28f, 40f, dark)
        joints(dark, 12f, j[2], j[3], j[4], j[5])
        oval(j[4], j[5] - 6, 13.5f, 17f, dark, turn = (j[4] - j[2]) * 0.012f)
        for (i in 0 until 24) {
            val u = i / 23f
            val a = u * 15
            at(mix(j[0], j[2], u) + sin(a) * mix(13f, 19f, u), mix(j[1] + 8, j[3] - 6, u), a, 9f) {
                fill(IVY[i % IVY.size]) { m(-1f, 0f); q(-0.3f, -0.75f, 0.3f, -0.5f); q(0.75f, -0.3f, 1.1f, 0f); q(0.75f, 0.3f, 0.3f, 0.5f); q(-0.3f, 0.75f, -1f, 0f); close() }
            }
        }
    }
}

// What some scenes are laid out from: kept, not made again for every frame.
private class Neon(val x: Float, val y: Float, val r: Float, val hex: Int)
private val neon = listOf(
    Neon(1168f, 96f, 54f, 0xFF5A50), Neon(1052f, 52f, 26f, 0x50DCE6), Neon(1236f, 206f, 30f, 0xFFC85A), Neon(936f, 40f, 17f, 0xFFC85A),
    Neon(92f, 72f, 30f, 0x50DCE6), Neon(186f, 40f, 16f, 0xFF5A50), Neon(44f, 168f, 18f, 0xFFC85A), Neon(1100f, 176f, 15f, 0xFF8CC8),
)
private val weed = intArrayOf(0xB08A54, 0x7D5B32, 0xD2B078)
private val wax = listOf(
    floatArrayOf(620f, 702f, 13f, 46f), floatArrayOf(664f, 710f, 16f, 74f), floatArrayOf(716f, 704f, 11f, 32f), floatArrayOf(792f, 708f, 14f, 52f),
    floatArrayOf(1210f, 706f, 15f, 82f), floatArrayOf(1250f, 712f, 12f, 40f), floatArrayOf(566f, 712f, 10f, 28f),
)
private class Sweep(val hex: Int, val width: Float, vararg val at: Float) {
    fun x(u: Float) = along(u, 0)
    fun y(u: Float) = along(u, 1)
    private fun along(u: Float, d: Int): Float { val v = 1 - u; return v * v * v * at[d] + 3 * v * v * u * at[2 + d] + 3 * v * u * u * at[4 + d] + u * u * u * at[6 + d] }
}
private val sweeps = listOf(
    Sweep(0x1F8A5B, 60f, -40f, 640f, 300f, 740f, 760f, 600f, 1320f, 690f), Sweep(0xE8E2D2, 34f, 620f, 740f, 820f, 640f, 1080f, 730f, 1320f, 590f),
    Sweep(0xC7352B, 48f, 1320f, 60f, 1160f, 10f, 1090f, 150f, 1330f, 250f), Sweep(0xE2A92C, 26f, -30f, 120f, 90f, 20f, 150f, 120f, -30f, 230f),
    Sweep(0x17284A, 54f, 900f, 760f, 1060f, 560f, 1230f, 640f, 1320f, 430f), Sweep(0x1F8A5B, 30f, 820f, -20f, 960f, 50f, 1080f, 0f, 1320f, 130f),
)
private val straw = intArrayOf(0xC9AC62, 0x9C8446, 0x7D7A3A, 0xDCC37E)

/**
 * St. Marty's dancer, pose by pose: x and y, from the feet up, of the hip, chest and head, then the left
 * elbow and hand, the right ones, the left knee and foot, and the right ones.
 */
private val POSES = arrayOf(
    floatArrayOf(0f, -96f, 4f, -152f, 10f, -190f, -40f, -178f, -62f, -226f, 44f, -172f, 78f, -210f, -20f, -50f, -34f, 0f, 22f, -52f, 26f, 0f),
    floatArrayOf(6f, -90f, 28f, -140f, 52f, -170f, -10f, -160f, -54f, -186f, 70f, -150f, 116f, -164f, -42f, -78f, -96f, -92f, 2f, -46f, 4f, 0f),
    floatArrayOf(-2f, -74f, -10f, -128f, -22f, -164f, -58f, -146f, -74f, -194f, 36f, -132f, 74f, -158f, -44f, -48f, -34f, 0f, 40f, -46f, 42f, 0f),
    floatArrayOf(0f, -98f, -4f, -156f, -8f, -196f, -50f, -190f, -34f, -246f, 42f, -190f, 28f, -248f, -4f, -50f, -4f, 0f, 34f, -66f, 4f, -44f),
)
private val IVY = intArrayOf(0x2C5A2E, 0x4C8240, 0x6FA352, 0x3B6E38, 0x8AB865)
