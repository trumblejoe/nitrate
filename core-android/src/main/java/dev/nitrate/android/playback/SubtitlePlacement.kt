package dev.nitrate.android.playback

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.playback.barsAround
import kotlin.math.roundToInt

/**
 * Where a player view's subtitle layers sit: Media3's own (plain text) and libass's (ASS, and the
 * smart looks). Media3 keeps its subtitles inside the picture's frame; here both layers sit beside
 * that frame, over the picture and, with [SubtitleStyle.inBars], reaching into the black bars above
 * and below it ([barsAround]), so lines without a place of their own sit in the bar while placed
 * lines (signs) stay on the picture. Sizes and margins stay a share of the picture's height either way.
 */
@OptIn(UnstableApi::class)
internal class SubtitlePlacement(private val playerView: PlayerView) : View.OnLayoutChangeListener {
    private val content: View? = playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame)
    private val text: SubtitleView? = playerView.subtitleView
    val ass = AssSubtitleView(playerView.context).also { it.placement = this }

    private var style = SubtitleStyle()
    private var liftPx = 0
    private var placed = ""

    init {
        val at = content?.let { playerView.indexOfChild(it) + 1 } ?: playerView.childCount
        text?.let { (it.parent as? ViewGroup)?.removeView(it); playerView.addView(it, at, area()) }
        playerView.addView(ass, if (text != null) at + 1 else at, area())
        content?.addOnLayoutChangeListener(this)
        playerView.addOnLayoutChangeListener(this)
    }

    /** The style's size, margin and bars, and how far up controls or pop-ups reach ([liftPx] from the bottom). */
    fun update(style: SubtitleStyle, liftPx: Int) {
        this.style = style
        this.liftPx = liftPx
        placed = ""
        place()
    }

    /** Lays the layers out again (the libass track changed, and with it its own margin). */
    fun refresh() {
        placed = ""
        place()
    }

    override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
        // Laid out again after this pass, never inside it.
        playerView.post { place() }
    }

    private fun place() {
        val w = playerView.width
        val h = playerView.height
        if (w == 0 || h == 0) return
        val c = content?.takeIf { it.width > 0 && it.height > 0 }
        val picLeft = c?.left ?: 0
        val picTop = c?.top ?: 0
        val picW = c?.width ?: w
        val picH = c?.height ?: h
        val bars = style.barsAround(h, picTop, picH)
        val above = bars.above
        val below = bars.below
        val top = picTop - above
        val height = picH + above + below
        // A smart script carries its own margin (a share of the picture); where the bar needs a smaller
        // one, libass's layer reaches that much past the screen's bottom, so its lines land where Media3's do.
        val assMargin = ass.marginShare?.let { (it * picH).roundToInt() }
        val overhang = if (below > 0 && assMargin != null) (assMargin - bars.margin).coerceAtLeast(0) else 0
        val key = listOf(picLeft, top, picW, height, above, below, bars.margin, overhang, style, liftPx).toString()
        if (key == placed) return
        placed = key
        fun lay(layer: View, layerHeight: Int) {
            val lp = (layer.layoutParams as? FrameLayout.LayoutParams) ?: area()
            if (lp.width != picW || lp.height != layerHeight || lp.leftMargin != picLeft || lp.topMargin != top) {
                lp.width = picW
                lp.height = layerHeight
                lp.leftMargin = picLeft
                lp.topMargin = top
                lp.gravity = Gravity.TOP or Gravity.START
                layer.layoutParams = lp
            }
        }
        text?.let { lay(it, height) }
        lay(ass, height + overhang)
        text?.let { view ->
            // A share of the picture's height, whatever part of the bars the layer takes in.
            val toPicture = picH.toFloat() / height
            view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.scale * toPicture)
            // Above the controls or pop-ups while they're up, never lower than the user's own margin.
            val fromBottom = h - (top + height)
            val padPx = maxOf(bars.margin.toFloat(), (liftPx - fromBottom).toFloat())
            view.setBottomPaddingFraction(padPx / height)
        }
        ass.setBars(above, below + overhang)
    }

    private fun area() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START)
}

/** This player view's subtitle placement, made on first use (moves Media3's subtitles out of the picture's frame). */
internal fun PlayerView.subtitlePlacement(): SubtitlePlacement =
    (0 until childCount).map { getChildAt(it) }.filterIsInstance<AssSubtitleView>().firstNotNullOfOrNull { it.placement }
        ?: SubtitlePlacement(this)
