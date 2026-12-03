package dev.nitrate.core.pages

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * The Composition view's patterns: how a page of titles is laid out on a composition (one setting for
 * every library's Composition view, chosen in Customize). Saved by name in display settings: never
 * rename one; new ones go at the end.
 */
@Serializable
enum class Composition(val label: String, val note: String) {
    HIERARCHICAL("Hierarchical", "One large title, two medium, a row of small: sizes follow the sort"),
    THIRDS("Rule of thirds", "Nine titles three by three, each a third of the screen, the gaps on the thirds lines"),
}

/** How big a place on a composed page is, which decides what it shows. */
enum class SlotKind {
    /** The page's largest place: the title's artwork with its name, facts and story on it. */
    FEATURE,
    /** A poster with its name and year under it. */
    MEDIUM,
    /** A poster, named under it while chosen. */
    SMALL,
    /** A title's artwork filling the place, its name on it while chosen. */
    ARTWORK,
}

/** One place on a composed page, in fractions of the page (0..1 across and down). */
data class Slot(val x: Float, val y: Float, val w: Float, val h: Float, val kind: SlotKind) {
    val cx: Float get() = x + w / 2
    val cy: Float get() = y + h / 2
}

/** Which way an arrow points, for [CompositionLayout.move]. */
enum class Heading { LEFT, RIGHT, UP, DOWN }

/**
 * The places of each [Composition] on a page, and moving between them. A page holds one title per
 * place, in the list's order (the first place the first title of the page); the next page holds the
 * next titles the same way.
 */
object CompositionLayout {
    /** The gap between places, as a fraction of the page's width (and the same distance down). */
    private const val GAP = 0.014f

    /** The places of [composition] on a page [aspect] (width over height) wide: wide pages (TVs, landscape) and tall ones (phones) differ. */
    fun slots(composition: Composition, aspect: Float): List<Slot> = when (composition) {
        Composition.HIERARCHICAL -> hierarchical(aspect)
        Composition.THIRDS -> thirds(aspect)
    }

    /** How many titles a page of [composition] holds. */
    fun pageSize(composition: Composition, aspect: Float): Int = slots(composition, aspect).size

    private fun hierarchical(aspect: Float): List<Slot> {
        val gx = GAP
        val gy = GAP * aspect.coerceAtLeast(0.1f)
        return if (aspect >= 1f) {
            // Wide: the feature top left, two medium posters beside it, eight small along the bottom.
            val top = 0.62f
            val featureW = 0.6f
            val mediumW = (1f - featureW - 2 * gx) / 2
            val smallW = (1f - 7 * gx) / 8
            buildList {
                add(Slot(0f, 0f, featureW, top, SlotKind.FEATURE))
                add(Slot(featureW + gx, 0f, mediumW, top, SlotKind.MEDIUM))
                add(Slot(featureW + 2 * gx + mediumW, 0f, mediumW, top, SlotKind.MEDIUM))
                for (i in 0 until 8) add(Slot(i * (smallW + gx), top + gy, smallW, 1f - top - gy, SlotKind.SMALL))
            }
        } else {
            // Tall: the feature across the top, two medium posters under it, eight small in two rows of four.
            val featureH = 0.28f
            val mediumH = 0.34f
            val mediumW = (1f - gx) / 2
            val smallW = (1f - 3 * gx) / 4
            val smallTop = featureH + mediumH + 2 * gy
            val smallH = (1f - smallTop - gy) / 2
            buildList {
                add(Slot(0f, 0f, 1f, featureH, SlotKind.FEATURE))
                add(Slot(0f, featureH + gy, mediumW, mediumH, SlotKind.MEDIUM))
                add(Slot(mediumW + gx, featureH + gy, mediumW, mediumH, SlotKind.MEDIUM))
                for (r in 0 until 2) for (c in 0 until 4) add(Slot(c * (smallW + gx), smallTop + r * (smallH + gy), smallW, smallH, SlotKind.SMALL))
            }
        }
    }

    /**
     * Nine places, three by three, each a third of the page with the gaps on the thirds lines: artwork
     * on a wide page; on a tall one the thirds are tall, so posters.
     */
    private fun thirds(aspect: Float): List<Slot> {
        val gx = GAP
        val gy = GAP * aspect.coerceAtLeast(0.1f)
        val kind = if (aspect >= 1f) SlotKind.ARTWORK else SlotKind.SMALL
        // Each gap centred on a thirds line: the middle column and row a gap's width narrower than a third.
        fun span(i: Int, g: Float): Pair<Float, Float> = when (i) {
            0 -> 0f to 1f / 3 - g / 2
            1 -> 1f / 3 + g / 2 to 1f / 3 - g
            else -> 2f / 3 + g / 2 to 1f / 3 - g / 2
        }
        return buildList {
            for (r in 0 until 3) for (c in 0 until 3) {
                val (x, w) = span(c, gx)
                val (y, h) = span(r, gy)
                add(Slot(x, y, w, h, kind))
            }
        }
    }

    /**
     * The place an arrow goes to from [from] among [slots]: the nearest whose centre lies that way
     * (straight on counts for more than sideways), null when there's none (the edge of the page).
     */
    fun move(slots: List<Slot>, from: Int, heading: Heading): Int? {
        val a = slots.getOrNull(from) ?: return null
        return slots.indices.filter { it != from }.mapNotNull { i ->
            val b = slots[i]
            val dx = b.cx - a.cx
            val dy = b.cy - a.cy
            // How far on in that direction, and how far off to the side.
            val (on, off) = when (heading) {
                Heading.RIGHT -> dx to dy
                Heading.LEFT -> -dx to dy
                Heading.DOWN -> dy to dx
                Heading.UP -> -dy to dx
            }
            // Only places that are that way: past the edge of this one, not merely a little over.
            val past = when (heading) {
                Heading.RIGHT -> b.x >= a.x + a.w - 1e-4f
                Heading.LEFT -> b.x + b.w <= a.x + 1e-4f
                Heading.DOWN -> b.y >= a.y + a.h - 1e-4f
                Heading.UP -> b.y + b.h <= a.y + 1e-4f
            }
            if (on <= 0f || !past) null else i to (on + 2.5f * abs(off))
        }.minByOrNull { it.second }?.first
    }
}
