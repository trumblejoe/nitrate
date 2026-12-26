package dev.nitrate.showviews.look

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.ScaleFactor

/**
 * A title's cover in a card: one near enough the card's shape fills it, any other is shown whole.
 * Posters fill a poster card; a playlist's square (or wide) picture, often with its name on it from
 * edge to edge, isn't cut. Goes by the picture itself, so it holds where a title's kind isn't known.
 */
object CoverScale : ContentScale {
    /** How far apart the shapes may be and still fill: a 3:4 or 0.7 poster in a 2:3 card, not a square. */
    private const val NEAR = 1.2f

    override fun computeScaleFactor(srcSize: Size, dstSize: Size): ScaleFactor {
        val off = (srcSize.width / srcSize.height) / (dstSize.width / dstSize.height)
        val fills = off in 1 / NEAR..NEAR
        return (if (fills) ContentScale.Crop else ContentScale.Fit).computeScaleFactor(srcSize, dstSize)
    }
}
