package dev.nitrate.core.themes

import dev.nitrate.core.effects.EffectsPrefs
import dev.nitrate.core.pages.DisplayPrefs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClipDriftTest {
    private fun covers(p: ClipPlacement, w: Float, h: Float) =
        p.left <= 0.001f && p.top <= 0.001f && p.left + p.width >= w - 0.001f && p.top + p.height >= h - 0.001f

    @Test
    fun aStillClipFillsItsPlaceFramedOnItsPeople() {
        // A wide clip on a phone held upright: only a slice shows, and it's the one with the person.
        val right = ClipDrift.placement(400f, 800f, 16f / 9f, ClipFocus(0.8f, 0.4f), 0, moving = false)
        assertTrue(covers(right, 400f, 800f))
        assertEquals(800f, right.height, 0.01f)
        val personAt = right.left + 0.8f * right.width
        assertEquals(200f, personAt, 1f)

        // Without a focus: the middle, as before.
        val middle = ClipDrift.placement(400f, 800f, 16f / 9f, null, 0, moving = false)
        assertEquals((400f - middle.width) / 2, middle.left, 0.01f)

        // A person at the very edge: the picture stops at its edge rather than showing past it.
        val edge = ClipDrift.placement(400f, 800f, 16f / 9f, ClipFocus(0.98f, 0.5f), 0, moving = false)
        assertTrue(covers(edge, 400f, 800f))
        assertEquals(400f - edge.width, edge.left, 0.01f)
    }

    @Test
    fun aDriftingClipZoomsGentlyAndAlwaysCoversItsPlace() {
        val focus = ClipFocus(0.3f, 0.35f)
        var least = Float.MAX_VALUE
        var most = 0f
        for (t in 0L..120_000L step 500L) {
            val p = ClipDrift.placement(1920f, 1080f, 16f / 9f, focus, t, moving = true)
            assertTrue(covers(p, 1920f, 1080f), "uncovered at $t ms: $p")
            least = minOf(least, p.width / 1920f)
            most = maxOf(most, p.width / 1920f)
        }
        assertEquals(ClipDrift.ZOOM_LEAST, least, 0.005f)
        assertEquals(ClipDrift.ZOOM_MOST, most, 0.005f)
        // Smooth: a frame apart, it barely moves.
        val a = ClipDrift.placement(1920f, 1080f, 16f / 9f, focus, 10_000, moving = true)
        val b = ClipDrift.placement(1920f, 1080f, 16f / 9f, focus, 10_016, moving = true)
        assertTrue(kotlin.math.abs(a.left - b.left) < 1f && kotlin.math.abs(a.width - b.width) < 1f)
    }

    @Test
    fun clipsHoldStillWithEffectsOffInEasyModeOrWithReduceMotion() {
        assertTrue(ClipDrift.moves(DisplayPrefs()))
        assertFalse(ClipDrift.moves(DisplayPrefs(effects = EffectsPrefs(on = false))))
        assertFalse(ClipDrift.moves(DisplayPrefs(effects = EffectsPrefs(reduceMotion = true))))
        assertFalse(ClipDrift.moves(DisplayPrefs(easyMode = true)))
    }
}
