package dev.raven.android.playback

import android.graphics.Color
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import dev.raven.core.playback.SubtitleBackground
import dev.raven.core.playback.SubtitleEdge
import dev.raven.core.playback.SubtitleStyle

/**
 * Applies the user's subtitle look to a player view (both apps): colours and edges, and where the
 * subtitles sit ([subtitlePlacement]: in the black bars or inside the picture, [liftPx] above the
 * view's bottom at least while controls or pop-ups are up, and clear of the [asidePx] at its right that
 * something covers).
 */
@OptIn(UnstableApi::class)
fun PlayerView.applySubtitleStyle(style: SubtitleStyle, styledTrack: Boolean = false, liftPx: Int = 0, asidePx: Int = 0) {
    val view = subtitleView ?: return
    val background = when (style.background) {
        SubtitleBackground.NONE -> Color.TRANSPARENT
        SubtitleBackground.SHADED -> 0x99000000.toInt()
        SubtitleBackground.SOLID -> Color.BLACK
    }
    val edge = when (style.edge) {
        SubtitleEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE
        SubtitleEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        SubtitleEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
    }
    view.setStyle(CaptionStyleCompat(style.textColor.toInt(), background, Color.TRANSPARENT, edge, Color.BLACK, null))
    // Size and margin as a share of the picture, and the bars: set where the layers are placed.
    subtitlePlacement().update(style, liftPx, asidePx)
    // An ASS/SSA track keeps its own colours, sizes and positions unless the user wants their style.
    val fileStyles = styledTrack && style.styled != dev.raven.core.playback.StyledSubtitles.MINE
    view.setApplyEmbeddedStyles(fileStyles)
    view.setApplyEmbeddedFontSizes(fileStyles)
}
