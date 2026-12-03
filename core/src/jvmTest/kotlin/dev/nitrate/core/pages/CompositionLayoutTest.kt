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
}
