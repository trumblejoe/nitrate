package dev.nitrate.core.pages

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The Composition view's Hierarchical page: its places, and the arrows between them. */
class CompositionLayoutTest {
    private val wide = CompositionLayout.slots(Composition.HIERARCHICAL, 16f / 9f)
    private val tall = CompositionLayout.slots(Composition.HIERARCHICAL, 9f / 19f)

    @Test fun oneLargeTwoMediumEightSmall() {
        for (slots in listOf(wide, tall)) {
            assertEquals(listOf(SlotKind.FEATURE, SlotKind.MEDIUM, SlotKind.MEDIUM) + List(8) { SlotKind.SMALL }, slots.map { it.kind })
        }
    }

    @Test fun placesStayOnThePageWithoutOverlapping() {
        for (slots in listOf(wide, tall)) {
            slots.forEach { s -> assertTrue(s.x >= 0f && s.y >= 0f && s.x + s.w <= 1.0001f && s.y + s.h <= 1.0001f, "off the page: $s") }
            for (i in slots.indices) for (j in i + 1 until slots.size) {
                val a = slots[i]; val b = slots[j]
                val apart = a.x + a.w <= b.x + 1e-4f || b.x + b.w <= a.x + 1e-4f || a.y + a.h <= b.y + 1e-4f || b.y + b.h <= a.y + 1e-4f
                assertTrue(apart, "$a overlaps $b")
            }
        }
    }

    @Test fun arrowsGoToTheNearestPlaceThatWay() {
        // Wide: right from the feature to the first medium, on to the second; down from the feature to a small one under it.
        assertEquals(1, CompositionLayout.move(wide, 0, Heading.RIGHT))
        assertEquals(2, CompositionLayout.move(wide, 1, Heading.RIGHT))
        val under = CompositionLayout.move(wide, 0, Heading.DOWN)!!
        assertEquals(SlotKind.SMALL, wide[under].kind)
        assertTrue(wide[under].cx < wide[0].x + wide[0].w, "down from the feature lands under it")
        // Along the small row, and up from it back into the top.
        assertEquals(4, CompositionLayout.move(wide, 3, Heading.RIGHT))
        assertEquals(0, CompositionLayout.move(wide, 3, Heading.UP))
        assertEquals(2, CompositionLayout.move(wide, 10, Heading.UP))
    }

    @Test fun nothingPastThePageEdge() {
        assertNull(CompositionLayout.move(wide, 0, Heading.LEFT))
        assertNull(CompositionLayout.move(wide, 0, Heading.UP))
        assertNull(CompositionLayout.move(wide, 2, Heading.RIGHT))
        assertNull(CompositionLayout.move(wide, 10, Heading.DOWN))
        assertNull(CompositionLayout.move(wide, 10, Heading.RIGHT))
    }

    @Test fun thirdsIsNineEqualPlacesWithTheGapsOnTheThirdsLines() {
        val slots = CompositionLayout.slots(Composition.THIRDS, 16f / 9f)
        assertEquals(9, slots.size)
        assertTrue(slots.all { it.kind == SlotKind.ARTWORK })
        // The gaps between columns straddle 1/3 and 2/3.
        listOf(1 to 2, 2 to 3).forEachIndexed { k, (a, b) ->
            val gap = (slots[a - 1].x + slots[a - 1].w + slots[b - 1].x) / 2
            assertEquals((k + 1) / 3f, gap, 0.002f)
        }
        assertEquals(1, CompositionLayout.move(slots, 0, Heading.RIGHT))
        assertEquals(3, CompositionLayout.move(slots, 0, Heading.DOWN))
        assertEquals(4, CompositionLayout.move(slots, 1, Heading.DOWN))
        assertNull(CompositionLayout.move(slots, 8, Heading.RIGHT))
        // A tall page: posters.
        assertTrue(CompositionLayout.slots(Composition.THIRDS, 9f / 19f).all { it.kind == SlotKind.SMALL })
    }

    @Test fun dynamicSymmetryPutsPostersOnTheCrossingsWithoutOverlapping() {
        for ((aspect, count) in listOf(16f / 9f to 9, 9f / 19f to 7)) {
            val slots = CompositionLayout.slots(Composition.DYNAMIC_SYMMETRY, aspect)
            assertEquals(count, slots.size)
            assertEquals(SlotKind.MEDIUM, slots[0].kind)
            assertEquals(0.5f, slots[0].cx, 0.001f)
            for (i in slots.indices) for (j in i + 1 until slots.size) {
                val p = slots[i]; val q = slots[j]
                val apart = p.x + p.w <= q.x + 1e-4f || q.x + q.w <= p.x + 1e-4f || p.y + p.h <= q.y + 1e-4f || q.y + q.h <= p.y + 1e-4f
                assertTrue(apart, "$aspect: $p overlaps $q")
            }
            slots.forEach { s -> assertTrue(s.x >= 0f && s.y >= 0f && s.x + s.w <= 1.0001f && s.y + s.h <= 1.0001f, "off the page: $s") }
        }
        // Wide: the first eye a fraction a²/(a²+1) of the way across and down.
        val wide = CompositionLayout.slots(Composition.DYNAMIC_SYMMETRY, 16f / 9f)
        val t = (16f / 9f) * (16f / 9f) / ((16f / 9f) * (16f / 9f) + 1f)
        assertEquals(t, wide[1].cx, 0.001f)
        // From the middle, every way leads somewhere.
        Heading.entries.forEach { h -> assertTrue(CompositionLayout.move(wide, 0, h) != null, "nothing $h of the middle") }
    }

    @Test fun diagonalPhiRunsTheListDownTheDiagonalTheChosenLargestInTheMiddle() {
        for (aspect in listOf(16f / 9f, 1.93f, 9f / 19f)) {
            val c = CompositionLayout.carousel(Composition.DIAGONAL_PHI, aspect)!!
            assertEquals(5, c.slots.size)
            val chosen = c.slots[c.chosen]
            assertEquals(0.5f, chosen.cx, 0.001f)
            assertEquals(0.5f, chosen.cy, 0.001f)
            assertTrue(c.slots.all { it.h <= chosen.h }, "the chosen title is the largest")
            // Down the diagonal: each next one further right and further down.
            c.slots.zipWithNext().forEach { (p, q) -> assertTrue(q.cx > p.cx && q.cy > p.cy, "$q should follow $p down the diagonal") }
            for (i in c.slots.indices) for (j in i + 1 until c.slots.size) {
                val p = c.slots[i]; val q = c.slots[j]
                val apart = p.x + p.w <= q.x + 1e-4f || q.x + q.w <= p.x + 1e-4f || p.y + p.h <= q.y + 1e-4f || q.y + q.h <= p.y + 1e-4f
                assertTrue(apart, "$aspect: $p overlaps $q")
            }
        }
        // A paged pattern has no carousel.
        assertNull(CompositionLayout.carousel(Composition.THIRDS, 16f / 9f))
    }

    @Test fun goldenTriangleClimbsTheDiagonalFromTheChosenTitle() {
        for (aspect in listOf(16f / 9f, 1.93f, 9f / 19f)) {
            val c = CompositionLayout.carousel(Composition.GOLDEN_TRIANGLE, aspect)!!
            val chosen = c.slots[c.chosen]
            assertTrue(c.slots.all { it.h <= chosen.h }, "the chosen title is the largest")
            // Up the diagonal: each next one further right and higher.
            c.slots.zipWithNext().forEach { (p, q) -> assertTrue(q.cx > p.cx && q.cy < p.cy, "$q should climb from $p") }
            for (i in c.slots.indices) for (j in i + 1 until c.slots.size) {
                val p = c.slots[i]; val q = c.slots[j]
                val apart = p.x + p.w <= q.x + 1e-4f || q.x + q.w <= p.x + 1e-4f || p.y + p.h <= q.y + 1e-4f || q.y + q.h <= p.y + 1e-4f
                assertTrue(apart, "$aspect: $p overlaps $q")
            }
            // The details' corner is clear of the posters.
            val box = c.details!!
            c.slots.forEach { s -> assertTrue(s.x + s.w <= box.x + 1e-4f || s.y + s.h <= 0.7f, "$aspect: $s sits in the details' corner") }
        }
    }

    @Test fun phiGridPutsTheChosenPosterInTheCentreColumnAndItsNeighboursInTheCorners() {
        for (aspect in listOf(16f / 9f, 1.93f, 9f / 19f)) {
            val c = CompositionLayout.carousel(Composition.PHI_GRID, aspect)!!
            assertEquals(5, c.slots.size)
            val chosen = c.slots[c.chosen]
            assertEquals(0.5f, chosen.cx, 0.002f)
            assertEquals(SlotKind.BARE, chosen.kind)
            // Before on the left, after on the right.
            assertTrue(c.slots.take(2).all { it.cx < 0.5f } && c.slots.drop(3).all { it.cx > 0.5f })
            for (i in c.slots.indices) for (j in i + 1 until c.slots.size) {
                val p = c.slots[i]; val q = c.slots[j]
                val apart = p.x + p.w <= q.x + 1e-4f || q.x + q.w <= p.x + 1e-4f || p.y + p.h <= q.y + 1e-4f || q.y + q.h <= p.y + 1e-4f
                assertTrue(apart, "$aspect: $p overlaps $q")
            }
        }
        // Wide: the poster inside the phi lines' centre column.
        val wide = CompositionLayout.carousel(Composition.PHI_GRID, 1.93f)!!.let { it.slots[it.chosen] }
        assertTrue(wide.x >= 0.382f && wide.x + wide.w <= 0.618f, "the poster sits between the phi lines: $wide")
    }

    @Test fun spiralWindsSquaresInwardEachSmallerByTheGoldenRatio() {
        for (aspect in listOf(16f / 9f, 1.93f, 9f / 19f)) {
            val c = CompositionLayout.carousel(Composition.SPIRAL, aspect)!!
            assertEquals(0, c.chosen)
            assertEquals(SlotKind.FEATURE, c.slots[0].kind)
            // Squares on the screen, each smaller than the one before, by about the golden ratio.
            c.slots.forEach { s -> assertEquals(s.w * aspect, s.h, 0.002f, "$aspect: $s is not square") }
            c.slots.zipWithNext().take(3).forEach { (p, q) -> assertEquals(1.618f, (p.h + 0.01f) / (q.h + 0.01f), 0.12f, "$aspect: $p to $q") }
            for (i in c.slots.indices) for (j in i + 1 until c.slots.size) {
                val p = c.slots[i]; val q = c.slots[j]
                val apart = p.x + p.w <= q.x + 1e-4f || q.x + q.w <= p.x + 1e-4f || p.y + p.h <= q.y + 1e-4f || q.y + q.h <= p.y + 1e-4f
                assertTrue(apart, "$aspect: $p overlaps $q")
            }
            c.slots.forEach { s -> assertTrue(s.x >= 0f && s.y >= 0f && s.x + s.w <= 1.0001f && s.y + s.h <= 1.0001f, "off the page: $s") }
        }
    }
}
