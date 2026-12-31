package dev.raven.tv.ui.effects

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * What stands in the Dudeist holiday effects: a rug, a campfire, a sloth, mugs, pumpkins, a bowling
 * lane. All drawn here from scratch, and nobody's likeness.
 */

private val SCREEN = BlendMode.Screen
private val ADD = BlendMode.Plus

internal fun Pen.smoke(x: Float, y: Float, h: Float, w: Float, t: Float, hex: Int, a: Float, seed: Float = 0f) {
    for (i in 0 until 22) {
        val p = fr(i / 22f + t * 0.045f)
        val px = x + sin(p * 5 + t * 0.5f + seed) * w * p + sin(p * 11 - t * 0.3f + seed) * w * 0.35f * p
        light(px, y - p * h, 10 + p * w * 0.9f, hex, a * 1.15f * sm(0f, 0.12f, p) * (1 - p).pow(1.3f), 1.25f, SCREEN)
    }
}

internal fun Pen.bokeh(t: Float, n: Int, y0: Float, y1: Float, cols: IntArray, a: Float, seed: Int, size: Float) {
    for (i in 0 until n) {
        val s = i + seed * 100
        val r = size * (0.4f + rnd(s) * 0.9f)
        val k = a * (0.55f + 0.45f * sin(t * (0.3f + rnd(s) * 0.5f) + s))
        oval(rnd(s, 3) * wide, mix(y0, y1, rnd(s, 6)), r, r, cols[i % cols.size], k * 0.6f, blend = ADD)
    }
}

/** The near half of the flakes falls in front of the page, the rest behind. */
internal fun Pen.slowSnow(t: Float, n: Int, speed: Float, a: Float) {
    fun flake(i: Int) {
        val d = rnd(i, 1)
        val r = 0.8f + d * d * 4
        val y = fr(rnd(i, 2) + t * speed * (0.3f + d)) * (TALL + 20) - 10
        val x = fr(rnd(i, 4) + sin(t * 0.2f + i) * 0.012f + t * speed * 0.15f) * wide
        light(x, y, r * 2, 0xEBF2FF, a * (0.35f + d * 0.6f), blend = BlendMode.SrcOver)
    }
    mid { for (i in 0 until n) if (rnd(i, 1) <= 0.6f) flake(i) }
    front { for (i in 0 until n) if (rnd(i, 1) > 0.6f) flake(i) }
}

/** [shift] keeps the same hills at the right whatever the page's width. */
internal fun Pen.hills(base: Float, h: Float, k: Float, seed: Float, shift: Float, brush: Brush) = fill(brush) {
    m(0f, TALL)
    var x = 0f
    while (x <= wide + 8) { val at = (x - shift) * k; l(x, base - h * (0.5f + 0.28f * sin(at + seed) + 0.15f * sin(at * 2.3f + seed * 2) + 0.07f * sin(at * 6.1f + seed * 3))); x += 8 }
    l(wide + 8, TALL); close()
}

/** The ground under a scene, rising out of nothing at [y]. */
internal fun Pen.ground(y: Float, hex: Int, a: Float) =
    box(0f, y, wide, TALL - y, lin(0f, y, 0f, TALL, 0f to rgb(hex, 0f), 0.5f to rgb(hex, a * 0.75f), 1f to rgb(hex, a)))

// ---- The rug ----

private val rugCloth = drawnOnce(480, 280) {
    at(0f, 0f, sx = 480f / 720f) {
        val w = 720f
        val h = 420f
        fun border(m: Float, hex: Int) = box(m, m, w - 2 * m, h - 2 * m, hex)
        border(0f, 0x2A1420); border(8f, 0xC8A873); border(13f, 0x5C1A24); border(58f, 0xC8A873); border(63f, 0x1E2C44); border(82f, 0xC8A873); border(86f, 0x7D2029)
        fun dia(x: Float, y: Float, r: Float, hex: Int, q: Float = 1f) = fill(hex) { shape(x, y - r * q, x + r, y, x, y + r * q, x - r, y) }
        fun flower(x: Float, y: Float, r: Float, a: Int, b: Int) {
            for (i in 0 until 8) oval(x + cos(i * PI_F / 4) * r * 0.6f, y + sin(i * PI_F / 4) * r * 0.6f, r * 0.42f, r * 0.2f, a, turn = i * PI_F / 4)
            oval(x, y, r * 0.3f, r * 0.3f, b)
        }
        for (x in 36 until 700 step 36) for (y in floatArrayOf(36f, h - 36)) { dia(x.toFloat(), y, 15f, 0x1E2C44); flower(x.toFloat(), y, 11f, 0xD8BD8A, 0xA33A34) }
        for (y in 71 until 370 step 35) for (x in floatArrayOf(36f, w - 36)) { dia(x, y.toFloat(), 15f, 0x1E2C44); flower(x, y.toFloat(), 11f, 0xD8BD8A, 0xA33A34) }
        for (x in 72 until 654 step 14) for (y in floatArrayOf(73f, h - 73)) dia(x.toFloat(), y, 5f, 0xB98F56)
        for (y in 86 until 340 step 14) for (x in floatArrayOf(73f, w - 73)) dia(x, y.toFloat(), 5f, 0xB98F56)
        for (i in 0 until 9) for (j in 0 until 5) flower(118 + i * 60.5f, 118 + j * 46f, 10f + (i + j) % 2 * 4, if ((i + j) % 2 == 1) 0xC69A5C else 0x48617C, 0xE3CF9F)
        for ((r, hex) in listOf(150f to 0xC8A873, 144f to 0x1E2C44, 118f to 0xC8A873, 113f to 0x8F2A30, 78f to 0xD8BD8A, 72f to 0x26374F)) fill(hex) {
            for (i in 0..64) {
                val a = i / 64f * TURN
                val q = r * (1 + 0.1f * abs(cos(a * 6)))
                val x = w / 2 + cos(a) * q * 1.25f
                val y = h / 2 + sin(a) * q * 0.82f
                if (i == 0) m(x, y) else l(x, y)
            }
        }
        for (i in 0 until 12) flower(w / 2 + cos(i * TURN / 12) * 118, h / 2 + sin(i * TURN / 12) * 78, 12f, 0xD8BD8A, 0xA33A34)
        flower(w / 2, h / 2, 50f, 0xC8A873, 0x8F2A30); flower(w / 2, h / 2, 24f, 0xE3CF9F, 0x1E2C44)
        for (x in floatArrayOf(104f, w - 104)) for (y in floatArrayOf(104f, h - 104)) { dia(x, y, 34f, 0x1E2C44, 0.8f); flower(x, y, 18f, 0xD8BD8A, 0xA33A34) }
        for (y in 0 until 420 step 2) box(0f, y.toFloat(), w, 1f, 0x000000, 0.05f + rnd(y) * 0.1f)
    }
}

/** The rug laid along ([xs], [ys]), its short side going off by ([vx], [vy]); lit or shaded where it slopes. */
internal fun Pen.rug(xs: FloatArray, ys: FloatArray, vx: Float, vy: Float) {
    val tex = rugCloth.value
    val n = xs.size - 1
    line(0xE2D0A8, 1.6f, 0.85f) {
        for (end in 0..1) {
            val e = if (end == 0) 0 else n
            val d = if (end == 0) 1 else n - 1
            val len = 15 / hypot(xs[e] - xs[d], ys[e] - ys[d]).coerceAtLeast(0.01f)
            for (k in 0..26) {
                val x = xs[e] + vx * k / 26f
                val y = ys[e] + vy * k / 26f
                m(x, y); l(x + (xs[e] - xs[d]) * len, y + (ys[e] - ys[d]) * len + 4)
            }
        }
    }
    for (i in 0 until n) {
        val from = i * tex.width / n
        val w = (i + 1) * tex.width / n - from
        val slope = (ys[i + 1] - ys[i]) / (abs(xs[i + 1] - xs[i]) + 0.01f)
        strip(tex, from, w, xs[i], ys[i], xs[i + 1] - xs[i], ys[i + 1] - ys[i], vx, vy, slope * 0.9f)
    }
}

internal fun Pen.flyingRug(x: Float, y: Float, len: Float, t: Float, tilt: Float) {
    val n = 40
    val xs = FloatArray(n + 1)
    val ys = FloatArray(n + 1)
    for (i in 0..n) {
        val s = i / n.toFloat() - 0.5f
        xs[i] = x + s * len * cos(tilt)
        ys[i] = y + s * len * sin(tilt) + sin(t * 1.5f - i * 0.2f) * len * 0.035f * (0.5f + abs(s)) - (if (i > 34) (i - 34f).pow(2) * len * 0.0016f else 0f)
    }
    rug(xs, ys, -len * 0.2f, len * 0.27f)
}

// ---- The city ----

private val cityLights = drawnOnce(960, 143) {
    at(0f, 0f, sx = 0.75f) {
        val tones = intArrayOf(0x18202F, 0x111826, 0x0A0F1A)
        for (l in 0 until 3) for (i in 0 until 46) {
            val s = i + l * 60
            val x = rnd(s, 1) * LAID_OUT
            val h = (150f - l * 34) * (0.3f + rnd(s, 4) * 0.6f) * (0.6f + 0.4f * abs(cos(x / LAID_OUT * PI_F)))
            val w = 22 + rnd(s, 7) * 38
            box(x, 190 - h, w, h, tones[l])
            for (k in 0 until (h * w / 70).toInt()) {
                val id = s * 97 + k
                if (rnd(id, 9) <= 0.55f) continue
                val wx = x + 3 + (rnd(id, 3) * (w - 6) / 5).toInt() * 5
                val wy = 194 - h + (rnd(id, 8) * h / 7).toInt() * 7
                box(wx, wy, 2f, 3f, if (rnd(id, 2) > 0.3f) 0xFFCE82 else 0xBED7FF, 0.3f + rnd(id, 5) * 0.6f)
            }
        }
    }
}

internal fun Pen.city(t: Float) {
    back { picture(cityLights.value, 0f, TALL - 190, wide, 190f); light(wide / 2, TALL, 700f, 0xFFAA5A, 0.16f, 0.22f) }
    mid { bokeh(t, 16, TALL - 60, TALL, intArrayOf(0xFFBE6E, 0xFF785A, 0x8CB4FF), 0.3f, 3, 20f) }
}

// ---- A campfire and two friends (from the ground under the fire) ----

private enum class Hair { LONG, BUN }

/** One of them, sitting on a log and toasting a marshmallow; [side] is which way they face. */
private fun Pen.friend(t: Float, side: Int, x: Float, k: Float, hair: Hair, hairHex: Int, coat: Int, coatLit: Int) = at(x, 0f, 0f, side * k, k) {
    rounded(-62f, -32f, 92f, 36f, 17f, down(-34f, 4f, 0f to 0x6A4326, 1f to 0x21130B))
    joints(0x1C2230, 25f, -14f, -42f, 36f, -50f, 44f, -6f)
    joints(0x262E40, 25f, -12f, -40f, 30f, -44f, 30f, -6f)
    joints(0x120D10, 14f, 28f, 0f, 48f, 0f)
    joints(0x120D10, 14f, 42f, -2f, 62f, -2f)
    at(0f, 0f, sin(t * 0.5f + x) * 0.03f) {
        fill(across(-44f, 26f, 0f to coat, 0.75f to coatLit, 1f to 0xFFB768)) { m(-38f, -34f); c(-48f, -92f, -34f, -132f, -4f, -136f); c(26f, -132f, 26f, -80f, 18f, -34f); close() }
        joints(0x8A6A48, 1.6f, 48f, -88f, 118f, -62f)
        at(120f, -61f, 0.36f) { rounded(-8f, -7f, 17f, 14f, 5f, 0xFFF4E0) }
        joints(coatLit, 17f, 2f, -112f, 22f, -84f, 48f, -88f)
        oval(52f, -88f, 7f, 7f, 0xE0A273)
        box(-8f, -146f, 15f, 18f, 0xD3956A)
        val face = across(-18f, 22f, 0f to 0x8C5638, 0.7f to 0xE0A273, 1f to 0xFFD09A)
        oval(2f, -162f, 20f, 23f, face); oval(22f, -159f, 4f, 3.4f, face)
        when (hair) {
            Hair.LONG -> fill(hairHex) { m(14f, -184f); c(-22f, -196f, -32f, -160f, -26f, -118f); l(-6f, -122f); c(-10f, -150f, -4f, -170f, 14f, -184f); close() }
            Hair.BUN -> {
                fill(hairHex) { addArc(androidx.compose.ui.geometry.Rect(-21f, -189f, 21f, -147f), 153f, 200f); close() }
                oval(-8f, -188f, 11f, 10f, hairHex)
            }
        }
        oval(13f, -164f, 1.8f, 2.6f, 0x23140E)
        ring(12f, -155f, 5f, 5f, 0x6B3320, 1.8f, from = 0.3f, to = 1.7f)
    }
}

internal fun Pen.campfire(t: Float) {
    light(0f, -40f, 420f, 0xFF8C32, 0.34f + 0.03f * sin(t * 5)); light(0f, 4f, 330f, 0xFF963C, 0.5f, 0.14f)
    for (i in 0 until 34) {
        val p = fr(rnd(i) + t * 0.09f * (0.6f + rnd(i, 3)))
        light(sin(p * 7 + i) * 26 + (rnd(i, 6) - 0.5f) * 60, -50 - p * 330, 5f, 0xFFAA50, 0.9f * (1 - p))
    }
    friend(t, 1, -178f, 1f, Hair.LONG, 0x5B3A1F, 0x5A4630, 0xA8895C)
    friend(t + 2, -1, 178f, 0.96f, Hair.BUN, 0x241712, 0x5A2230, 0xA8434A)
    fun tongue(x: Float, w: Float, h: Float, tip: Int, root: Int, k: Int) {
        val f = 1 + 0.12f * sin(t * 6 + k) + 0.07f * sin(t * 11 + k * 2)
        val l = sin(t * 3 + k) * w * 0.3f
        fill(lin(0f, -h * 1.07f, 0f, 0f, 0f to rgb(tip, 0f), 0.3f to rgb(tip, 0.85f), 1f to rgb(root, 0.95f)), blend = ADD) {
            m(x - w, -8f); c(x - w * 1.3f, -h * 0.5f, x - w * 0.1f + l, -h * 0.55f * f, x + l, -h * f); c(x + w * 0.25f + l, -h * 0.6f * f, x + w * 1.3f, -h * 0.45f, x + w, -8f); close()
        }
    }
    tongue(-20f, 22f, 88f, 0xE64614, 0xFF781E, 1); tongue(22f, 21f, 78f, 0xE64614, 0xFF781E, 3)
    tongue(0f, 31f, 128f, 0xEB5014, 0xFF8C28, 5); tongue(0f, 17f, 78f, 0xFFBE46, 0xFFF0B4, 7)
    val bark = down(-9f, 9f, 0f to 0xA4582A, 0.4f to 0x4A2412, 1f to 0x160A06)
    for ((a, x) in listOf(0.3f to -6f, -0.3f to 6f, 0.05f to 0f)) at(x, -7f, a) { rounded(-52f, -9f, 104f, 18f, 9f, bark) }
    for (i in 0 until 11) {
        val a = i / 11f * PI_F
        val sx = cos(a) * 72
        val sy = 6 + sin(a) * 13
        oval(sx, sy, 15f, 10f, orb(sx, sy, 16f, 0f, -6f, 0f to 0xB98D6C, 1f to 0x2A2222))
    }
}

// ---- A sloth hanging from a branch (from the branch above its middle); the branch runs on to [reach] ----

private fun Pen.leaf(x: Float, y: Float, turn: Float, size: Float, hex: Int) = at(x, y, turn, size) {
    fill(down(-10f, 12f, 0f to hex, 1f to 0x2D5526)) { m(0f, 0f); q(16f, -17f, 48f, 0f); q(16f, 17f, 0f, 0f); close() }
    line(0xDCF0AA, 1.2f, 0.4f) { m(3f, 0f); l(42f, 0f) }
}

private val branchLeaves = listOf(
    floatArrayOf(-236f, 18f, 2.8f, 0.9f), floatArrayOf(-214f, 16f, 2.1f, 0.8f), floatArrayOf(-190f, 12f, 0.9f, 0.8f), floatArrayOf(-150f, 6f, -2f, 0.85f), floatArrayOf(-6f, -8f, -1f, 0.9f),
    floatArrayOf(150f, 0f, -0.7f, 1f), floatArrayOf(170f, 8f, 1.1f, 0.9f), floatArrayOf(210f, -8f, -1.4f, 1f), floatArrayOf(236f, 8f, 0.8f, 1.1f),
)
private val leafGreens = intArrayOf(0x7FAE4A, 0x94BD58, 0x5F9340)

internal fun Pen.sloth(t: Float, reach: Float) {
    fun limb(w: Float, hex: Int, x0: Float, y0: Float, x1: Float, y1: Float, x2: Float, y2: Float, a: Float = 1f) = line(hex, w, a) { m(x0, y0); q(x1, y1, x2, y2) }
    val fur = 0x8D7354
    val dark = 0x665039
    val sway = sin(t * 0.55f)
    at(0f, 0f, sway * 0.012f) {
        val bx = sway * 9
        limb(33f, dark, -68 + bx, 100f, -112f, 60f, -84f, 4f); limb(33f, dark, 82 + bx, 104f, 122f, 60f, 104f, 2f)
        fill(down(-20f, 20f, 0f to 0x94714A, 0.5f to 0x5A3D24, 1f to 0x2A1A10)) { m(reach, -34f); c(150f, -4f, 0f, -14f, -240f, 16f); l(-238f, 21f); c(0f, 6f, 150f, 20f, reach, 6f); close() }
        oval(bx + 6, 118f, 122f, 62f, orb(bx + 6, 118f, 128f, -24f, 40f, 0f to 0xCBB48E, 0.5f to fur, 1f to 0x4D3A28))
        for (tone in 0..1) line(if (tone == 1) 0xDEC8A0 else 0x3A2818, 2f, 0.36f) {
            for (i in tone until 150 step 2) {
                val a = rnd(i) * TURN
                val q = sqrt(rnd(i, 5))
                val x = bx + 6 + cos(a) * q * 118
                val y = 118 + sin(a) * q * 58
                m(x, y); q(x + 3, y + 8, x + cos(a) * 9, y + 17)
            }
        }
        limb(34f, fur, -48 + bx, 94f, -74f, 50f, -44f, -2f); limb(34f, fur, 58 + bx, 96f, 84f, 50f, 66f, -2f)
        for (x in floatArrayOf(-44f, 66f, -84f, 104f)) for (k in -1..1) limb(5.5f, 0xEFE3C6, x + k * 10, -12f, x + k * 10 + 1, 4f, x + k * 10 - 3, 20f)
        // The face, the right way up and quite content.
        at(bx - 124, 112f, -0.16f + sin(t * 0.4f) * 0.07f) {
            oval(0f, 0f, 50f, 46f, orb(0f, 0f, 54f, -10f, -16f, 0f to 0xB2966C, 0.7f to fur, 1f to 0x58432E)); oval(0f, 7f, 40f, 33f, 0xEAD9B6)
            val asleep = fr(t / 9) > 0.82f
            for (d in intArrayOf(-1, 1)) {
                oval(d * 21f, 2f, 17f, 9.5f, 0x5A4330, turn = d * 0.5f)
                if (asleep) ring(d * 17f, -2f, 6f, 6f, 0x1F150F, 2.4f, from = 0.2f, to = PI_F - 0.2f)
                else { oval(d * 17f, 0f, 6f, 6f, 0x17100C); oval(d * 17f + 2, -1f, 1.8f, 1.8f, 0xFFFFFF); box(d * 17f - 7, -8f, 14f, 6.5f, 0x5A4330) }
            }
            oval(0f, 11f, 9f, 6.5f, 0x3A271C)
            ring(0f, 10f, 19f, 19f, 0x5A3C28, 3f, from = 0.5f, to = PI_F - 0.5f)
            for (i in -3..3) limb(3f, 0x5A442C, i * 6f, -44f, i * 7f, -38f, i * 6.5f, -28f, 0.7f)
        }
    }
    branchLeaves.forEachIndexed { i, q -> leaf(q[0], q[1], q[2] + sin(t * 0.6f + i) * 0.07f, q[3], leafGreens[i % 3]) }
}

// ---- Things to eat and drink from ----

/** A mug of cocoa (from the middle of its base; [s] is half its width). */
internal fun Pen.mug(s: Float, t: Float) {
    shadow(0f, 4f, s * 1.8f, 0.55f); smoke(0f, -s * 1.9f, s * 1.9f, s * 0.55f, t, 0xF0E6DC, 0.15f, 2f)
    for ((w, hex) in listOf(0.27f to 0x7D1A1C, 0.17f to 0xC5342F, 0.05f to 0xF08A78)) ring(s * 0.92f, -s * 0.92f, s * 0.42f, s * 0.5f, hex, s * w, from = -PI_F * 0.55f, to = PI_F * 0.55f)
    val body: Path.() -> Unit = { m(-s * 0.95f, -s * 1.8f); l(-s * 0.86f, -s * 0.14f); c(-s * 0.84f, s * 0.13f, s * 0.84f, s * 0.13f, s * 0.86f, -s * 0.14f); l(s * 0.95f, -s * 1.8f); close() }
    fill(across(-s, s, 0f to 0x7D1518, 0.22f to 0xD8423A, 0.55f to 0xB92A28, 1f to 0x5E0F14), shape = body)
    clipped(body) {
        for (i in -4..4) at(i * s * 0.24f, -s * (0.9f - 0.06f * (i / 4f).pow(2)), 0f, s * 0.1f * (1 - abs(i) * 0.09f)) {
            line(0xFBEEE0, 0.24f) { for (k in 0 until 3) { m(-cos(k * PI_F / 3), -sin(k * PI_F / 3)); l(cos(k * PI_F / 3), sin(k * PI_F / 3)) } }
        }
        for (y in floatArrayOf(-1.08f, -0.56f)) ring(0f, s * (y - 0.06f), s * 0.98f, s * 0.13f, 0xFBEEE0, s * 0.035f, to = PI_F)
        fill(0xFFFFFF, 0.2f) { shape(-s * 0.8f, -s * 1.7f, -s * 0.66f, -s * 1.7f, -s * 0.6f, 0f, -s * 0.72f, 0f) }
    }
    oval(0f, -s * 1.8f, s * 0.95f, s * 0.22f, 0xF4E6D4)
    oval(0f, -s * 1.78f, s * 0.86f, s * 0.175f, orb(0f, -s * 1.78f, s * 0.86f, -s * 0.2f, 0f, 0f to 0x8A4E2C, 1f to 0x3D1D0E))
    at(s * 0.42f, -s * 1.76f, 0.24f, s) {
        val cane: Path.() -> Unit = { m(0f, 0f); l(0f, -0.78f); arcTo(androidx.compose.ui.geometry.Rect(0f, -0.98f, 0.4f, -0.58f), 180f, 208f, false) }
        line(0xFFFAF0, 0.13f, cap = StrokeCap.Butt, shape = cane)
        // The stripes, one short band after another along it.
        for (k in 0 until 8) line(0xD42F30, 0.13f, cap = StrokeCap.Butt) {
            val from = k * 0.18f
            if (from < 0.72f) { m(0f, -from); l(0f, -from - 0.075f) }
            else addArc(androidx.compose.ui.geometry.Rect(0f, -0.98f, 0.4f, -0.58f), 180f + (from - 0.72f) * 286f, 22f)
        }
    }
    floatArrayOf(-0.5f, -1.83f, 0.1f, -0.16f, -1.75f, -0.2f, -0.3f, -1.9f, 0.3f, 0.12f, -1.88f, 0.1f, 0.16f, -1.71f, 0.4f).toList().chunked(3).forEachIndexed { i, (x, y, a) ->
        at(x * s, y * s + sin(t * 0.8f + i) * s * 0.012f, a, s) { rounded(-0.15f, -0.11f, 0.3f, 0.21f, 0.07f, down(-0.11f, 0.1f, 0f to 0xFFFFFF, 1f to 0xE0CDBB)) }
    }
}

/** A pumpkin pie (from the middle of its base; [s] is half its width). */
internal fun Pen.pie(s: Float) {
    shadow(0f, 2f, s * 1.3f, 0.55f)
    fill(across(-s, s, 0f to 0x4F7F8C, 0.3f to 0xA9D2D6, 1f to 0x315863)) { m(-s, -s * 0.38f); l(-s * 0.74f, -s * 0.04f); q(0f, s * 0.12f, s * 0.74f, -s * 0.04f); l(s, -s * 0.38f); close() }
    oval(0f, -s * 0.4f, s * 1.04f, s * 0.28f, 0xA8662C)
    val crust = down(-s * 0.7f, -s * 0.1f, 0f to 0xF0C078, 1f to 0xC07C36)
    for (i in 0 until 40) { val a = i / 40f * TURN; oval(cos(a) * s, -s * 0.42f + sin(a) * s * 0.25f, s * 0.085f, s * 0.062f, crust) }
    oval(0f, -s * 0.43f, s * 0.9f, s * 0.215f, orb(0f, -s * 0.43f, s * 0.95f, -s * 0.3f, -s * 0.06f, 0f to 0xEE9440, 1f to 0xA94E14))
    line(0x6E2C08, s * 0.012f, 0.4f) { for (i in 0 until 4) { val a = i * PI_F / 4 + 0.2f; m(-cos(a) * s * 0.86f, -s * 0.43f - sin(a) * s * 0.2f); l(cos(a) * s * 0.86f, -s * 0.43f + sin(a) * s * 0.2f) } }
    intArrayOf(0xE5D8C4, 0xF3E9D8, 0xFDF6EA, 0xFFFFFF).forEachIndexed { i, hex -> oval(0f, -s * (0.46f + i * 0.075f), s * (0.27f - i * 0.062f), s * (0.085f - i * 0.012f), hex) }
}

internal fun Pen.candyBowl(s: Float) {
    val bands = floatArrayOf(-0.6f, -0.2f, 0.25f, 0.6f)
    val hues = intArrayOf(0xFFF8EA, 0xFF8A24, 0xFFD445)
    for (i in 0 until 24) at((rnd(i) - 0.5f) * s * 1.5f, -s * (0.62f + rnd(i, 4) * 0.34f * (1 - abs(rnd(i) - 0.5f) * 1.3f)), rnd(i, 8) * 6, s * 0.25f) {
        for (k in 0 until 3) { val a = bands[k]; val b = bands[k + 1]; val p = 0.16f + (a + 0.6f) * 0.27f; val r = 0.16f + (b + 0.6f) * 0.27f; fill(hues[k]) { shape(-p, a, p, a, r, b, -r, b) } }
    }
    fill(across(-s, s, 0f to 0x26202E, 0.35f to 0x77698A, 1f to 0x1B1622)) { m(-s, -s * 0.72f); c(-s * 0.9f, s * 0.1f, s * 0.9f, s * 0.1f, s, -s * 0.72f); q(0f, -s * 0.46f, -s, -s * 0.72f); close() }
}

/** A takeout box (from the middle of its base), noodles showing when [open]. */
internal fun Pen.takeout(s: Float, seed: Int, open: Boolean) = at(0f, 0f, 0f, s) {
    fill(across(-0.6f, 0.4f, 0f to 0xCFC3AE, 0.3f to 0xF6EFE2, 1f to 0xE4D8C4)) { shape(-0.5f, 0f, 0.32f, 0f, 0.46f, -1f, -0.68f, -1f) }
    fill(0xA99B86) { shape(0.32f, 0f, 0.58f, -0.12f, 0.74f, -1.08f, 0.46f, -1f) }
    if (open) {
        fill(0x5B3720) { shape(-0.68f, -1f, 0.46f, -1f, 0.74f, -1.08f, -0.34f, -1.1f) }
        val noodles = intArrayOf(0xE8B45C, 0xD9953A, 0xF4CD83)
        for (i in 0 until 26) { val a = rnd(i, seed) * 6; ring(-0.55f + rnd(i + seed) * 1.1f, -1.02f - rnd(i + seed, 5) * 0.1f, 0.09f, 0.09f, noodles[i % 3], 0.035f, from = a, to = a + 3) }
        fill(0xE9DDC8) { shape(-0.68f, -1f, -0.34f, -1.1f, -0.5f, -1.42f, -0.84f, -1.3f) }
        fill(0xD2C5AE) { shape(0.46f, -1f, 0.74f, -1.08f, 1f, -1.3f, 0.7f, -1.26f) }
    } else {
        fill(0xFFFAF0) { shape(-0.68f, -1f, 0.46f, -1f, 0.3f, -1.24f, -0.46f, -1.24f) }
        fill(0xBDB09A) { shape(0.46f, -1f, 0.74f, -1.08f, 0.42f, -1.26f, 0.3f, -1.24f) }
        ring(-0.1f, -1.02f, 0.52f, 0.52f, 0xBEBEC3, 0.018f, 0.8f, PI_F * 1.03f, PI_F * 1.97f)
    }
    for (i in 0 until 7) at(-0.08f, -0.5f, i / 7f * TURN) { oval(0f, -0.15f, 0.055f, 0.11f, 0xB3302A) }
}

internal fun Pen.roundPumpkin(r: Float, face: Boolean) {
    for ((i, k) in listOf(-3 to 0.55f, 3 to 0.55f, -2 to 0.72f, 2 to 0.72f, -1 to 0.88f, 1 to 0.88f, 0 to 1f)) {
        val x = i * r * 0.26f
        oval(x, 0f, r * 0.42f, r * 0.8f * mix(0.86f, 1f, k), orb(x, 0f, r * 0.85f, -r * 0.15f, -r * 0.35f, 0f to 0xFFB04A, 0.45f to 0xE8711A, 1f to 0x7A2C08))
    }
    fill(0x4C5A2A) { m(-r * 0.09f, -r * 0.7f); q(-r * 0.04f, -r * 0.95f, r * 0.14f, -r * 1.1f); l(r * 0.24f, -r * 1.02f); q(r * 0.1f, -r * 0.9f, r * 0.12f, -r * 0.7f); close() }
    if (!face) return
    fill(0xFFD667) { m(-r * 0.4f, r * 0.26f); q(0f, r * 0.62f, r * 0.46f, r * 0.18f); q(0.02f * r, r * 0.44f, -r * 0.4f, r * 0.26f); close() }
    at(0f, -r * 0.1f) { shades(r * 1.12f) }
}

/** Sunglasses, from between the lenses. */
internal fun Pen.shades(w: Float) {
    val glass = down(-w * 0.2f, w * 0.25f, 0f to 0x3A3D48, 0.4f to 0x0C0D12, 1f to 0x1D1A24)
    for (d in intArrayOf(-1, 1)) {
        val lens: Path.() -> Unit = { m(d * w * 0.07f, -w * 0.15f); l(d * w * 0.53f, -w * 0.18f); q(d * w * 0.56f, w * 0.24f, d * w * 0.3f, w * 0.24f); q(d * w * 0.09f, w * 0.22f, d * w * 0.07f, -w * 0.15f); close() }
        fill(glass, shape = lens); line(0x5A4632, w * 0.03f, shape = lens)
        val x = d * w * 0.3f
        fill(0xFFFFFF, 0.28f) { shape(x - w * 0.13f, -w * 0.1f, x - w * 0.03f, -w * 0.1f, x - w * 0.14f, w * 0.13f, x - w * 0.2f, w * 0.1f) }
    }
    line(0x5A4632, w * 0.05f) { m(-w * 0.1f, -w * 0.11f); q(0f, -w * 0.16f, w * 0.1f, -w * 0.11f) }
}

// ---- Bowling ----

internal fun Pen.neonStar(x: Float, y: Float, r: Float, hex: Int, a: Float, points: Int) {
    light(x, y, r * 2.4f, hex, 0.35f * a)
    val rays: Path.() -> Unit = { for (i in 0 until points) { val g = i / points.toFloat() * TURN + PI_F / 2; val l = r * (if (i % 2 == 1) 0.55f else 1f); m(x + cos(g) * r * 0.16f, y + sin(g) * r * 0.16f); l(x + cos(g) * l, y + sin(g) * l) } }
    line(hex, r * 0.16f, 0.25f * a, ADD, shape = rays); line(0xFFF0E6, r * 0.06f, a, ADD, shape = rays)
}

/** A bowling pin one unit tall, from the middle of its base. */
internal fun Pen.pin() {
    val body: Path.() -> Unit = {
        m(-0.13f, 0f); c(-0.24f, -0.24f, -0.26f, -0.42f, -0.14f, -0.62f); c(-0.08f, -0.74f, -0.13f, -0.8f, -0.12f, -0.88f); c(-0.1f, -1.03f, 0.1f, -1.03f, 0.12f, -0.88f)
        c(0.13f, -0.8f, 0.08f, -0.74f, 0.14f, -0.62f); c(0.26f, -0.42f, 0.24f, -0.24f, 0.13f, 0f); close()
    }
    fill(across(-0.25f, 0.25f, 0f to 0xB9B2A8, 0.35f to 0xFFFDF6, 0.7f to 0xE6DDCF, 1f to 0x8F8579), shape = body)
    box(-0.105f, -0.74f, 0.21f, 0.035f, 0xC0292C); box(-0.12f, -0.68f, 0.24f, 0.035f, 0xC0292C)
}

/** Where the lane's lines would meet, and its far end. */
private const val VANISH = 455f
internal const val LANE_END = 505f

internal fun Pen.laneX(u: Float, y: Float) = wide / 2 + u * 620 * (y - VANISH) / (TALL - VANISH)

internal fun Pen.lane(lit: Float) {
    fun x(u: Float, y: Float) = laneX(u, y)
    box(0f, LANE_END - 34, wide, TALL - LANE_END + 34, lin(0f, LANE_END - 34, 0f, TALL, 0f to rgb(0x0C0810, 0f), 0.2f to rgb(0x0C0810, 0.85f), 1f to rgb(0x09060C, 0.97f)))
    fun board(a: Float, b: Float): Path.() -> Unit = { shape(x(a, LANE_END), LANE_END, x(b, LANE_END), LANE_END, x(b, TALL), TALL, x(a, TALL), TALL) }
    fun tone(r: Int, g: Int, b: Int, k: Float) = ((r * k).toInt() shl 16) or ((g * k).toInt() shl 8) or (b * k).toInt()
    fun wood(u: Float, k: Float) {
        fill(down(LANE_END, TALL, 0f to tone(166, 104, 54, k), 0.5f to tone(206, 140, 76, k), 1f to tone(142, 84, 42, k)), shape = board(u - 0.72f, u + 0.72f))
        fill(0x321608, 0.4f * k) { for (i in 0 until 26) board(u - 0.72f + i * 0.0554f, u - 0.72f + i * 0.0554f + 0.003f).invoke(this) }
        fill(0x5A2C10, 0.16f * k) { for (i in 0 until 26 step 2) if (rnd(i, (u * 10).toInt()) > 0.4f) board(u - 0.72f + i * 0.0554f, u - 0.665f + i * 0.0554f).invoke(this) }
    }
    wood(-1.9f, 0.32f * lit); wood(1.9f, 0.32f * lit); wood(0f, lit)
    val gutter = down(LANE_END, TALL, 0f to 0x0A0709, 1f to 0x1C1518)
    for (u in floatArrayOf(-0.79f, 0.79f)) fill(gutter, shape = board(u - 0.07f, u + 0.07f))
    for (i in -3..3) { val y = 560f + abs(i) * 7; val s = (y - VANISH) / 60; fill(0x3C160A, 0.8f * lit) { shape(x(i * 0.17f, y), y - 4 * s, x(i * 0.17f + 0.025f, y + 6), y + 5 * s, x(i * 0.17f - 0.025f, y + 6), y + 5 * s) } }
}

internal fun Pen.ball(x: Float, y: Float, r: Float, roll: Float, hex: Int) {
    shadow(x, y + r * 0.94f, r * 1.5f, 0.7f, 0.2f)
    oval(x, y, r, r, orb(x, y, r * 1.05f, -r * 0.35f, -r * 0.4f, 0f to 0xDCECFF, 0.09f to 0x8DB8EE, 0.35f to hex, 0.8f to 0x0A1A3E, 1f to 0x040A1C))
    clipped({ oval(x, y, r, r) }) {
        line(0xA9CDF8, r * 0.07f, 0.3f) {
            for (i in 0 until 5) for (k in 0 until 21) {
                val px = x + (k / 10f - 1) * r
                val py = y + r * (((i * 0.5f + roll * 0.7f) % 2.4f) - 1.2f) + sin(k * 0.8f + i * 2) * r * 0.16f
                if (k == 0) m(px, py) else l(px, py)
            }
        }
    }
    val a = fr(roll * 0.16f) * TURN
    if (r > 12 && cos(a) > 0.1f) for (h in 0 until 3) {
        val dx = floatArrayOf(-0.12f, 0.12f, 0f)[h]
        val dy = if (h == 2) 0.08f else -0.16f
        oval(x + dx * r, y + r * (sin(a) * 0.9f + dy * cos(a)), r * 0.07f, r * 0.07f * cos(a), 0x03060F)
    }
}

// ---- Outdoors ----

internal fun Pen.sun(x: Float, y: Float, r: Float, hex: Int, face: Brush, rays: Boolean, t: Float) {
    light(x, y, r * 5.5f, hex, 0.42f); light(x, y, r * 2.4f, hex, 0.5f)
    if (rays) {
        val beam = Brush.radialGradient(0f to rgb(hex, 0.22f), 1f to rgb(hex, 0f), center = Offset(x, y), radius = r * 7)
        for (i in 0 until 12) {
            val a = i / 12f * TURN + t * 0.012f
            val w = 0.05f + 0.03f * sin(t * 0.2f + i)
            fill(beam, blend = ADD) { shape(x, y, x + cos(a - w) * r * 7, y + sin(a - w) * r * 7, x + cos(a + w) * r * 7, y + sin(a + w) * r * 7) }
        }
    }
    oval(x, y, r, r, face)
}

internal fun Pen.bigMoon(x: Float, y: Float, r: Float) {
    light(x, y, r * 4.5f, 0xC8D6FF, 0.3f); light(x, y, r * 2, 0xE6ECFF, 0.3f)
    oval(x, y, r, r, orb(x, y, r, -r * 0.3f, -r * 0.3f, 0f to 0xFFFDF2, 0.8f to 0xECE6D2, 1f to 0xC9C4B8))
    clipped({ oval(x, y, r, r) }) { for (i in 0 until 16) oval(x + (rnd(i) - 0.5f) * r * 1.7f, y + (rnd(i, 5) - 0.5f) * r * 1.7f, r * (0.06f + rnd(i, 2) * 0.24f), r * (0.05f + rnd(i, 3) * 0.2f), 0x969496, 0.16f) }
}

/** Blades of grass along [base] from [x0] to [x1], bending in the wind: one path for each color, so a meadow is a few fills. */
internal fun Pen.blades(t: Float, n: Int, h: Float, cols: IntArray, wind: Float, x0: Float, x1: Float, base: (Float) -> Float) {
    cols.forEachIndexed { c, hex ->
        fill(hex) {
            for (i in c until n step cols.size) {
                val x = mix(x0, x1, rnd(i, 1))
                val l = h * (0.4f + rnd(i, 5) * 0.7f)
                val y = base(x) + rnd(i, 8) * 8
                val b = (sin(t * 1.1f + x * 0.012f + rnd(i)) * 0.16f + 0.14f * wind + (rnd(i, 9) - 0.5f) * 0.5f) * l * wind
                m(x - 2.4f, y); q(x, y - l * 0.6f, x + b, y - l); q(x + 2, y - l * 0.5f, x + 2.4f, y); close()
            }
        }
    }
}

internal fun Pen.flame(x: Float, y: Float, s: Float, t: Float, seed: Float) {
    val f = 1 + 0.1f * sin(t * 9 + seed) + 0.07f * sin(t * 14.3f + seed * 2)
    val l = sin(t * 3 + seed) * s * 0.08f
    light(x, y - s * 0.5f, s * 5, 0xFFAA46, 0.3f * f)
    fill(down(y - s * 1.1f, y, 0f to 0xFFCF6A, 0.6f to 0xFFF3C8, 1f to 0x6F8CFF)) {
        m(x, y); c(x - s * 0.34f, y - s * 0.3f, x - s * 0.12f + l, y - s * 0.7f * f, x + l, y - s * 1.15f * f); c(x + s * 0.12f + l, y - s * 0.7f * f, x + s * 0.34f, y - s * 0.3f, x, y); close()
    }
}

internal fun Pen.waxCandle(x: Float, y: Float, w: Float, h: Float, t: Float, seed: Float) {
    rounded(x - w, y - h, w * 2, h, w * 0.3f, across(x - w, x + w, 0f to 0xA98F6D, 0.4f to 0xFBECCB, 1f to 0x8A6C4C))
    light(x, y - h, w * 2.6f, 0xFFBE64, 0.55f)
    oval(x, y - h + 2, w * 0.92f, w * 0.26f, 0xFFE2A6)
    joints(0x2B1A10, 1.5f, x, y - h + 2, x, y - h - 5)
    flame(x, y - h - 3, w * 1.5f, t, seed)
}

/** A firework drifting open and hanging there ([p] 0 to 1), in no hurry at all. */
internal fun Pen.slowFirework(x: Float, y: Float, r: Float, hex: Int, p: Float) {
    val e = 1 - (1 - p).pow(3)
    val a = 1 - sm(0.55f, 1f, p)
    if (a <= 0f) return
    light(x, y, r * 1.6f, hex, 0.2f * a)
    for (i in 0 until 46) {
        val g = i / 46f * TURN + rnd(i) * 0.1f
        val l = r * (0.55f + rnd(i, x.toInt()) * 0.45f)
        fun px(k: Float) = x + cos(g) * l * k
        fun py(k: Float) = y + sin(g) * l * k + 62 * p * p * k
        line(hex, 1.4f, 0.4f * a, ADD) { m(px(e * 0.72f), py(e * 0.72f)); l(px(e), py(e)) }
        line(hex, 2f, 0.5f * a, ADD) { m(px(e * 0.86f), py(e * 0.86f)); l(px(e), py(e)) }
        light(px(e), py(e), 6f, 0xFFF5E1, a)
    }
}

/** Water from [y0] down, the light of something over ([sx], [y0]) breaking on it. */
internal fun Pen.sea(y0: Float, top: Brush, t: Float, sx: Float, hex: Int, a: Float, spread: Float) {
    box(0f, y0, wide, TALL - y0, top)
    for (i in 0 until 150) {
        val k = rnd(i, 4).pow(1.4f)
        val sp = (30 + k * 190) * spread
        val x = sx + (rnd(i) - 0.5f) * 2 * sp
        val w = (12 + k * 70) * (0.5f + rnd(i, 7))
        val f = sin(t * 0.6f * (0.6f + rnd(i)) + i).coerceAtLeast(0f)
        box(x - w / 2, mix(y0, TALL, k), w, 1 + k * 3, hex, a * f * (1 - abs(x - sx) / sp * 0.8f), ADD)
    }
}

private val fronds = floatArrayOf(-0.12f, -0.5f, -0.95f, -1.35f, -1.8f, -2.2f, -2.65f, -3.02f, 0.3f, -3.45f)

/** A palm [h] tall from ([x], [y]), leaning; each frond arches out and droops, leaflets both sides. */
internal fun Pen.palm(x: Float, y: Float, h: Float, t: Float, lean: Float, hex: Int, seed: Int) {
    val tx = x + lean * h * 0.3f
    val ty = y - h
    for (i in 0 until 18) { val a = i / 18f; val b = (i + 1) / 18f; line(hex, mix(h * 0.05f, h * 0.024f, a)) { m(x + (tx - x) * a * a, y - h * a); l(x + (tx - x) * b * b, y - h * b) } }
    oval(tx, ty, h * 0.03f, h * 0.024f, hex)
    fronds.forEachIndexed { i, g0 ->
        val g = g0 + sin(t * 0.5f + i + seed) * 0.04f
        val l = h * (0.36f + rnd(i + seed) * 0.1f)
        val ex = tx + cos(g) * l
        val ey = ty + sin(g) * l * 0.75f + l * 0.42f
        val mx = tx + cos(g) * l * 0.5f
        val my = ty + sin(g) * l * 0.85f - l * 0.12f
        fun bx(u: Float) = (1 - u) * (1 - u) * tx + 2 * u * (1 - u) * mx + u * u * ex
        fun by(u: Float) = (1 - u) * (1 - u) * ty + 2 * u * (1 - u) * my + u * u * ey
        fill(hex) {
            for (k in 2 until 34) {
                val u = k / 34f
                val x0 = bx(u)
                val y0 = by(u)
                val a = atan2(by(u + 0.02f) - y0, bx(u + 0.02f) - x0)
                val z = l * 0.26f * sin(PI_F * (u * 0.82f + 0.14f))
                for (side in intArrayOf(-1, 1)) {
                    val f = a + side * (0.85f - u * 0.35f)
                    val qx = x0 + cos(f) * z
                    val qy = y0 + sin(f) * z + z * 0.35f
                    m(x0 - 1.6f, y0); q((x0 + qx) / 2, (y0 + qy) / 2 - z * 0.1f, qx, qy); q((x0 + qx) / 2 + 1, (y0 + qy) / 2 + 2, x0 + 2.4f, y0 + 1); close()
                }
            }
        }
        line(hex, h * 0.009f) { m(tx, ty); q(mx, my, ex, ey) }
    }
}

/** The top of the cliff the ocean scenes stand on. */
internal fun bluffY(x: Float) = 600 + 90 * sm(1240f, 420f, x) + 10 * sin(x * 0.012f) - 60 * sm(900f, 1240f, x)
internal fun Pen.bluff(top: Int, foot: Int) = fill(down(540f, TALL, 0f to top, 1f to foot)) { m(330f, TALL); var x = 400f; while (x <= LAID_OUT) { l(x, bluffY(x)); x += 10 }; l(LAID_OUT, TALL); close() }

private val bulbHues = intArrayOf(0xFF463C, 0x50DC6E, 0xFFBE46, 0x5A96FF)
private val warmBulbs = intArrayOf(0xFFBE5A, 0xFF7846)

/** A string of bulbs from edge to edge, [n] swags sagging by [sag]. */
internal fun Pen.bulbs(t: Float, y0: Float, sag: Float, n: Int, warm: Boolean) {
    val cols = if (warm) warmBulbs else bulbHues
    var i = 0
    for (s in 0 until n) {
        val a = s * wide / n
        val b = a + wide / n
        fun y(k: Float) = y0 + sag * 4 * k * (1 - k) + sin(t * 0.5f + s) * 2
        line(0x142018, 2.5f) { for (k in 0..20) if (k == 0) m(a, y(0f)) else l(mix(a, b, k / 20f), y(k / 20f)) }
        var k = 0.06f
        while (k < 1f) {
            val x = mix(a, b, k)
            val hex = cols[i % cols.size]
            val z = 0.65f + 0.35f * sin(t * 0.9f + i * 1.9f)
            light(x, y(k) + 11, 52f, hex, 0.5f * z)
            box(x - 3, y(k), 6f, 6f, 0x26352A)
            oval(x, y(k) + 13, 5.5f, 9f, hex); oval(x - 1.5f, y(k) + 11, 2f, 4f, 0xFFFFFF, 0.8f * z)
            k += 0.11f; i++
        }
    }
}

/** A bare tree, branching [depth] times from ([x], [y]). */
internal fun Pen.bareTree(x: Float, y: Float, len: Float, angle: Float, depth: Int, seed: Int, hex: Int) {
    // One path for each thickness: hundreds of twigs in a handful of strokes.
    val byDepth = Array(depth + 1) { Path() }
    fun grow(x: Float, y: Float, l: Float, a: Float, d: Int, s: Int) {
        val ex = x + cos(a) * l
        val ey = y + sin(a) * l
        byDepth[d].moveTo(x, y); byDepth[d].lineTo(ex, ey)
        if (d == 0) return
        grow(ex, ey, l * (0.7f + rnd(s, 1) * 0.12f), a - 0.28f - rnd(s, 3) * 0.25f, d - 1, s * 2 + 1)
        grow(ex, ey, l * (0.68f + rnd(s, 7) * 0.12f), a + 0.26f + rnd(s, 5) * 0.26f, d - 1, s * 2 + 2)
    }
    grow(x, y, len, angle, depth, seed)
    for (d in depth downTo 0) line(hex, d * d * 0.55f + 0.5f) { addPath(byDepth[d]) }
}
