package dev.nitrate.core.look

/**
 * Whether a title's logo, as it arrived, can stand in for its name. Some metadata sources hand the
 * server a logo a few dozen pixels across (one film's came as 43 × 6), drawn as an unreadable smudge
 * where the title belongs; such a logo, like one that fails to load, gives way to the title in words.
 * Every place that shows a logo in place of the name asks this once the picture has loaded.
 */
object Logos {
    /** Narrower than this (in pixels, as decoded), a logo can't be read. */
    const val MIN_WIDTH_PX = 100

    /** Shorter than this, the same. */
    const val MIN_HEIGHT_PX = 16

    fun readable(widthPx: Int, heightPx: Int): Boolean = widthPx >= MIN_WIDTH_PX && heightPx >= MIN_HEIGHT_PX
}
