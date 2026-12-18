package dev.nitrate.core.themes

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Where the people are in a clip, as the Companion found them: fractions of its picture from the left and the top. */
data class ClipFocus(val x: Float, val y: Float)

/** Where a clip's picture is drawn in its view: its left and top edges and its size, in the view's pixels. */
data class ClipPlacement(val left: Float, val top: Float, val width: Float, val height: Float)

/**
 * How a title's clip (an opening or a moment) sits in its place behind the page: it fills the place
 * like the artwork, framed on the people in it ([ClipFocus], from the Companion) rather than the
 * middle, and, unless the page is still (effects off or reduced motion), drifts slowly: a gentle zoom
 * in and out ([ZOOM_LEAST] to [ZOOM_MOST] over [ZOOM_MS]) and a small wander around the people
 * ([WANDER]), on cycles of their own so the clip's own loop never shows as a jump. Every app draws it
 * from [placement].
 */
object ClipDrift {
    /** The zoom while drifting: from this... */
    const val ZOOM_LEAST = 1.03f

    /** ...to this, and back. */
    const val ZOOM_MOST = 1.10f

    /** One zoom in and out. */
    const val ZOOM_MS = 36_000L

    /** How far the frame wanders around the people, as a share of the picture. */
    const val WANDER = 0.025f

    /** The wander's two cycles, across and down (apart from each other and the zoom, so the path never repeats soon). */
    const val ACROSS_MS = 47_000L
    const val DOWN_MS = 61_000L

    /** Whether clips drift on pages with [prefs]: not with effects off, in Easy mode or with Reduce motion. */
    fun moves(prefs: dev.nitrate.core.pages.DisplayPrefs): Boolean = prefs.effects.on && !TitleThemes.still(prefs)

    /** Where a clip without a found focus is framed: its middle. */
    val MIDDLE = ClipFocus(0.5f, 0.5f)

    /**
     * Where the picture goes in a [viewWidth] by [viewHeight] place, the video [videoRatio] wide to
     * high: filling it, the [focus] (else the middle) as near the place's middle as the picture
     * allows, and, while [moving], [elapsedMs] into the drift. Never leaves part of the place
     * uncovered.
     */
    fun placement(viewWidth: Float, viewHeight: Float, videoRatio: Float, focus: ClipFocus?, elapsedMs: Long, moving: Boolean): ClipPlacement {
        if (viewWidth <= 0f || viewHeight <= 0f || videoRatio <= 0f) return ClipPlacement(0f, 0f, viewWidth, viewHeight)
        val viewRatio = viewWidth / viewHeight
        // Filling: the picture's shorter side meets the place's.
        val (fillW, fillH) = if (videoRatio > viewRatio) viewHeight * videoRatio to viewHeight else viewWidth to viewWidth / videoRatio
        val f = focus ?: MIDDLE
        val zoom = if (moving) zoomAt(elapsedMs) else 1f
        val (cx, cy) = if (moving) {
            (f.x + WANDER * sin(2 * PI * elapsedMs / ACROSS_MS).toFloat()) to (f.y + WANDER * sin(2 * PI * elapsedMs / DOWN_MS).toFloat())
        } else {
            f.x to f.y
        }
        val w = fillW * zoom
        val h = fillH * zoom
        val left = (viewWidth / 2 - cx * w).coerceIn(viewWidth - w, 0f)
        val top = (viewHeight / 2 - cy * h).coerceIn(viewHeight - h, 0f)
        return ClipPlacement(left, top, w, h)
    }

    /** The zoom [elapsedMs] into the drift: starting at its least, easing in and out. */
    fun zoomAt(elapsedMs: Long): Float {
        val wave = (1 - cos(2 * PI * (elapsedMs % ZOOM_MS) / ZOOM_MS).toFloat()) / 2
        return ZOOM_LEAST + (ZOOM_MOST - ZOOM_LEAST) * wave
    }
}
