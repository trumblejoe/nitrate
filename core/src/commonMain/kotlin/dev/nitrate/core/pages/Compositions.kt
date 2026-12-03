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
    DYNAMIC_SYMMETRY("Dynamic symmetry", "Posters where the diagonals cross: the largest in the middle, four at the crossings, smaller ones between"),
    DIAGONAL_PHI("Diagonal phi", "The list along a diagonal, the chosen title largest where the diagonals cross; its picture above, its details below"),
    GOLDEN_TRIANGLE("Golden triangle", "A diagonal cuts the screen: the chosen title's picture above it, the list climbing it, the details in the corner below"),
    PHI_GRID("Phi grid", "The chosen title in the narrow centre column the phi lines leave, the two before and after it in the corners"),
    SPIRAL("Fibonacci spiral", "Squares in the golden ratio: the chosen title fills the largest, the next ones wind inward, smaller each time"),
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
    /** A poster alone (the chosen title's words are elsewhere on the page). */
    BARE,
    /** A title's artwork filling the place, always named on it (a neighbour of the chosen title). */
    PANEL,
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
        Composition.DYNAMIC_SYMMETRY -> dynamicSymmetry(aspect)
        else -> carousel(composition, aspect)?.slots.orEmpty()
    }

    /**
     * For the patterns where the chosen title stays in one place and the list slides through the
     * others (rather than pages of places): the places by their distance from the chosen title, and
     * the stage around them. Null for the paged patterns.
     */
    fun carousel(composition: Composition, aspect: Float): Carousel? = when (composition) {
        Composition.DIAGONAL_PHI -> diagonalPhi(aspect)
        Composition.GOLDEN_TRIANGLE -> goldenTriangle(aspect)
        Composition.PHI_GRID -> phiGrid(aspect)
        Composition.SPIRAL -> spiral(aspect)
        else -> null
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
     * Posters where a rectangle's diagonals meet the lines square to them from the other corners (the
     * "eyes", a fraction t = a² / (a² + 1) in from each side for a page a wide to 1 high): the largest
     * in the middle, one at each eye, and smaller ones between (wide: halfway from the middle to each
     * eye; tall: above and below the middle, where the eyes leave room).
     */
    private fun dynamicSymmetry(aspect: Float): List<Slot> {
        val a = aspect.coerceAtLeast(0.1f)
        val t = a * a / (a * a + 1f)
        // A poster [h] high centred on (cx, cy), its place taller by room for its name under it, so the
        // picture keeps a poster's shape.
        fun poster(cx: Float, cy: Float, h: Float, kind: SlotKind): Slot {
            val w = h * (2f / 3f) / a
            val words = (if (kind == SlotKind.MEDIUM) 0.085f else 0.045f) * (if (a >= 1f) 1f else 0.55f)
            val top = cy - h / 2
            return Slot((cx - w / 2).coerceIn(0f, 1f - w), top.coerceIn(0f, 1f - h - words), w, h + words, kind)
        }
        val eyes = listOf(t to t, 1 - t to t, t to 1 - t, 1 - t to 1 - t)
        return buildList {
            add(poster(0.5f, 0.5f, if (a >= 1f) 0.46f else 0.3f, SlotKind.MEDIUM))
            eyes.forEach { (x, y) -> add(poster(x, y, if (a >= 1f) 0.3f else 0.2f, SlotKind.SMALL)) }
            if (a >= 1f) eyes.forEach { (x, y) -> add(poster((x + 0.5f) / 2, (y + 0.5f) / 2, 0.19f, SlotKind.SMALL)) }
            else listOf(0.12f, 0.88f).forEach { y -> add(poster(0.5f, y, 0.16f, SlotKind.SMALL)) }
        }
    }

    /**
     * Diagonal phi: the list down the diagonal from top left to bottom right, the chosen title largest
     * where the diagonals cross, two either side smaller with distance; the chosen title's picture
     * fills the triangle above that diagonal, faded, and its details sit in the lower left corner.
     */
    private fun diagonalPhi(aspect: Float): Carousel {
        val a = aspect.coerceAtLeast(0.1f)
        val wide = a >= 1f
        val step = if (wide) 0.17f else 0.21f
        val heights = if (wide) listOf(0.22f, 0.34f, 0.5f, 0.34f, 0.22f) else listOf(0.1f, 0.16f, 0.26f, 0.16f, 0.1f)
        val slots = heights.mapIndexed { k, h ->
            val f = 0.5f + (k - 2) * step
            val w = h * (2f / 3f) / a
            Slot((f - w / 2).coerceIn(0f, 1f - w), (f - h / 2).coerceIn(0f, 1f - h), w, h, SlotKind.BARE)
        }
        return Carousel(
            slots = slots, chosen = 2,
            picture = listOf(0f to 0f, 1f to 0f, 1f to 1f), pictureAlpha = 0.6f,
            details = DetailsBox(x = 0.02f, bottom = 0.98f, w = if (wide) 0.4f else 0.55f),
        )
    }

    /**
     * Golden triangle: a diagonal from bottom left to top right; the chosen title sits where the line
     * square to it from a corner meets it (a fraction min(1, a²) / (a² + 1) along it on a page a wide
     * to 1 high), the one before below it (wide pages), the next ones climbing the diagonal, smaller
     * as they go. The chosen title's picture fills the triangle above the diagonal; its details sit
     * in the open corner below it, on the right.
     */
    private fun goldenTriangle(aspect: Float): Carousel {
        val a = aspect.coerceAtLeast(0.1f)
        val wide = a >= 1f
        val foot = minOf(1f, a * a) / (a * a + 1f)
        // (distance along the diagonal from bottom left, poster height) for each place, in list order.
        val places = if (wide) listOf(0.06f to 0.24f, foot to 0.44f, 0.4f to 0.34f, 0.57f to 0.28f, 0.73f to 0.22f, 0.88f to 0.17f)
            else listOf(foot to 0.24f, 0.4f to 0.17f, 0.62f to 0.13f, 0.84f to 0.1f)
        val slots = places.map { (t, h) ->
            val w = h * (2f / 3f) / a
            Slot((t - w / 2).coerceIn(0f, 1f - w), ((1f - t) - h / 2).coerceIn(0f, 1f - h), w, h, SlotKind.BARE)
        }
        return Carousel(
            slots = slots, chosen = if (wide) 1 else 0,
            picture = listOf(0f to 0f, 1f to 0f, 0f to 1f), pictureAlpha = 0.6f,
            details = DetailsBox(x = if (wide) 0.6f else 0.42f, bottom = 0.98f, w = if (wide) 0.38f else 0.56f),
        )
    }

    /**
     * Phi grid: lines at 0.382 and 0.618 of the page each way. Wide: the chosen title's poster stands
     * in the narrow centre column they leave, its words under it; the two titles before it are
     * artwork panels in the left corners, the two after it in the right. Tall (the centre column too
     * thin there): the chosen poster in the middle, its words under it, the panels in the corners
     * above and below.
     */
    private fun phiGrid(aspect: Float): Carousel {
        val a = aspect.coerceAtLeast(0.1f)
        val gx = GAP
        val gy = GAP * a
        val lo = 0.382f
        val hi = 0.618f
        return if (a >= 1f) {
            val cornerW = lo - gx / 2
            val cornerH = lo - gy / 2
            val posterW = hi - lo - 2 * gx
            val posterH = minOf(0.72f, posterW * 1.5f * a)
            val posterX = lo + gx
            Carousel(
                slots = listOf(
                    Slot(0f, 0f, cornerW, cornerH, SlotKind.PANEL),
                    Slot(0f, hi + gy / 2, cornerW, cornerH, SlotKind.PANEL),
                    Slot(posterX + (posterW - posterH / (1.5f * a)) / 2, 0.02f, posterH / (1.5f * a), posterH, SlotKind.BARE),
                    Slot(hi + gx / 2, 0f, cornerW, cornerH, SlotKind.PANEL),
                    Slot(hi + gx / 2, hi + gy / 2, cornerW, cornerH, SlotKind.PANEL),
                ),
                chosen = 2, picture = emptyList(), pictureAlpha = 0f,
                details = DetailsBox(x = lo, bottom = 0.98f, w = hi - lo, centred = true),
            )
        } else {
            val cornerW = (1f - gx) / 2
            val cornerH = 0.2f
            val posterW = 0.5f
            val posterH = minOf(0.36f, posterW * 1.5f * a)
            Carousel(
                slots = listOf(
                    Slot(0f, 0f, cornerW, cornerH, SlotKind.PANEL),
                    Slot(0f, 1f - cornerH, cornerW, cornerH, SlotKind.PANEL),
                    Slot((1f - posterW) / 2, cornerH + gy * 2, posterW, posterH, SlotKind.BARE),
                    Slot(cornerW + gx, 0f, cornerW, cornerH, SlotKind.PANEL),
                    Slot(cornerW + gx, 1f - cornerH, cornerW, cornerH, SlotKind.PANEL),
                ),
                chosen = 2, picture = emptyList(), pictureAlpha = 0f,
                details = DetailsBox(x = 0.05f, bottom = 1f - cornerH - gy, w = 0.9f, centred = true),
            )
        }
    }

    /**
     * Fibonacci spiral: a golden rectangle as big as the page allows, centred, cut into squares the
     * way the spiral winds (each square leaves a smaller golden rectangle, the next square cut from
     * its next side round): the chosen title fills the largest square with its words on its artwork,
     * the next titles the smaller ones in turn (the next two named). Wide pages start with the square
     * on the left; tall ones with the square across the top.
     */
    private fun spiral(aspect: Float): Carousel {
        val a = aspect.coerceAtLeast(0.1f)
        val phi = 1.618034f
        // In page units (a wide, 1 high): the golden rectangle, lying or standing as the page does.
        var w: Float
        var h: Float
        if (a >= 1f) { h = minOf(1f, a / phi); w = h * phi } else { w = minOf(a, 1f / phi); h = w * phi }
        var x = (a - w) / 2
        var y = (1f - h) / 2
        val gap = GAP * a
        val kinds = listOf(SlotKind.FEATURE, SlotKind.PANEL, SlotKind.PANEL, SlotKind.ARTWORK, SlotKind.ARTWORK, SlotKind.ARTWORK)
        var side = if (w >= h) 0 else 1
        val slots = kinds.map { kind ->
            val (sx, sy, size) = when (side) {
                0 -> Triple(x, y, h).also { x += h; w -= h }
                1 -> Triple(x, y, w).also { y += w; h -= w }
                2 -> Triple(x + w - h, y, h).also { w -= h }
                else -> Triple(x, y + h - w, w).also { h -= w }
            }
            side = (side + 1) % 4
            val inset = minOf(gap / 2, size / 8)
            Slot((sx + inset) / a, sy + inset, (size - 2 * inset) / a, size - 2 * inset, kind)
        }
        return Carousel(slots = slots, chosen = 0, picture = emptyList(), pictureAlpha = 0f, details = null)
    }

    /**
     * The place an arrow goes to from [from] among [slots]: the nearest whose centre lies well beyond
     * this one's that way (straight on counts for more than sideways), null when there's none (the
     * edge of the page).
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
            // Only places really that way: their middle at least a quarter of this place's size beyond its
            // middle, not merely a little over (a place wholly past this one's edge is too strict for loose
            // patterns, where a tall poster in the middle has others beside it reaching above and below it).
            val reach = if (heading == Heading.LEFT || heading == Heading.RIGHT) a.w / 4 else a.h / 4
            // ...and reaching further that way than this one's edge (a poster below a wide one isn't "left" of it).
            val further = when (heading) {
                Heading.RIGHT -> b.x + b.w > a.x + a.w + 1e-4f
                Heading.LEFT -> b.x < a.x - 1e-4f
                Heading.DOWN -> b.y + b.h > a.y + a.h + 1e-4f
                Heading.UP -> b.y < a.y - 1e-4f
            }
            if (on < reach || !further) null else i to (on + 2.5f * abs(off))
        }.minByOrNull { it.second }?.first
    }
}

/**
 * A pattern where the chosen title stays put and the list slides through the places either side:
 * [slots] in list order (each the next title), [chosen] the chosen title's place; [picture] the
 * outline (fractions of the page, corners in order) the chosen title's picture fills, at
 * [pictureAlpha]; [details] where its name, facts and story go.
 */
data class Carousel(
    val slots: List<Slot>,
    val chosen: Int,
    val picture: List<Pair<Float, Float>>,
    val pictureAlpha: Float,
    /** Null when the chosen title's place carries its words itself. */
    val details: DetailsBox?,
)

/** Where the chosen title's words go on a carousel's page: [x] from the left, [w] wide, its foot at [bottom] (fractions of the page), [centred] or from the left. */
data class DetailsBox(val x: Float, val bottom: Float, val w: Float, val centred: Boolean = false)
