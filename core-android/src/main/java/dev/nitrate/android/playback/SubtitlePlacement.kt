package dev.nitrate.android.playback

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.PixelCopy
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dev.nitrate.core.playback.Letterbox
import dev.nitrate.core.playback.LetterboxFinder
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.playback.barsAround
import kotlin.math.roundToInt

/**
 * Where a player view's subtitle layers sit: Media3's own (plain text, and pictures from the file),
 * the picture subtitles handed out beside a conversion ([PictureSubtitleView]) and libass's (ASS, and
 * the smart looks). Media3 keeps its subtitles inside the picture's frame; here the layers sit beside
 * that frame, over the picture and, with [SubtitleStyle.inBars], reaching into the black bars above
 * and below it ([barsAround]). Lines without a place of their own sit in the bar (a line on its own in
 * the bar's middle, two or more as low as they need to fit), a picture subtitle at the bottom of the
 * picture moves down into the bar at its own size, and anything placed elsewhere (signs) stays where
 * the file put it. Sizes and margins stay a share of the picture's height either way.
 *
 * The bars can be part of the video itself (a scope film encoded 16:9), which its size doesn't show:
 * small copies of frames taken now and then find them ([LetterboxFinder]), and the picture is then the
 * part between them.
 */
@OptIn(UnstableApi::class)
internal class SubtitlePlacement(private val playerView: PlayerView) : View.OnLayoutChangeListener, Player.Listener {
    private val content: View? = playerView.findViewById(androidx.media3.ui.R.id.exo_content_frame)
    private val text: SubtitleView? = playerView.subtitleView
    val ass = AssSubtitleView(playerView.context).also { it.placement = this }

    private var pictureView: PictureSubtitleView? = null

    /** Picture subtitles handed out as a file, laid out like Media3's own (made on first use). */
    val picture: PictureSubtitleView
        get() = pictureView ?: PictureSubtitleView(playerView.context).also {
            pictureView = it
            it.adjust = ::adjust
            playerView.addView(it, playerView.indexOfChild(text ?: ass), area())
            refresh()
        }

    private var style = SubtitleStyle()
    private var liftPx = 0
    private var placed = ""
    private var geometry: Geometry? = null

    private var player: Player? = null
    /** Media3's cues as they came, placed again whenever the layers move. */
    private var rawCues: List<Cue> = emptyList()

    // Bars inside the video: small copies of frames, every few seconds at first, then now and then.

    private val handler = Handler(Looper.getMainLooper())
    private var finder = LetterboxFinder(ROWS)
    private var samples = 0
    private var letterbox: Letterbox? = null
    private val sample = Runnable { takeSample() }
    private var copy: Bitmap? = null

    init {
        val at = content?.let { playerView.indexOfChild(it) + 1 } ?: playerView.childCount
        text?.let { (it.parent as? ViewGroup)?.removeView(it); playerView.addView(it, at, area()) }
        playerView.addView(ass, if (text != null) at + 1 else at, area())
        content?.addOnLayoutChangeListener(this)
        playerView.addOnLayoutChangeListener(this)
        playerView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = schedule(SOON_MS)
            override fun onViewDetachedFromWindow(v: View) = handler.removeCallbacks(sample)
        })
        attach(playerView.player)
    }

    /** The style's size, margin and bars, and how far up controls or pop-ups reach ([liftPx] from the bottom). */
    fun update(style: SubtitleStyle, liftPx: Int) {
        this.style = style
        this.liftPx = liftPx
        attach(playerView.player)
        refresh()
    }

    /** Lays the layers out again (the libass track changed, and with it its own margin; bars were found). */
    fun refresh() {
        placed = ""
        place()
    }

    /**
     * Follows [next]'s cues (after the player view's own listener, which it was given first, so these
     * are what's shown) and its frames for bars inside the picture.
     */
    fun attach(next: Player?) {
        if (next === player) return
        player?.removeListener(this)
        player = next
        rawCues = next?.currentCues?.cues ?: emptyList()
        next?.addListener(this)
        resetLetterbox()
    }

    override fun onCues(cueGroup: CueGroup) {
        val cues = cueGroup.cues
        rawCues = cues
        showCues()
        // Should the player view hear of them after this (its player set again), they're placed again.
        text?.post { if (rawCues === cues) showCues() }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = resetLetterbox()

    override fun onVideoSizeChanged(videoSize: VideoSize) = resetLetterbox()

    override fun onLayoutChange(v: View, left: Int, top: Int, right: Int, bottom: Int, oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int) {
        // Laid out again after this pass, never inside it.
        playerView.post { place() }
    }

    private fun showCues() {
        text?.setCues(adjust(rawCues))
    }

    private fun place() {
        val w = playerView.width
        val h = playerView.height
        if (w == 0 || h == 0) return
        val c = content?.takeIf { it.width > 0 && it.height > 0 }
        val frameLeft = c?.left ?: 0
        val frameTop = c?.top ?: 0
        val frameW = c?.width ?: w
        val frameH = c?.height ?: h
        // The picture: the video's frame, less any bars that are part of the video.
        val box = letterbox?.takeIf { style.inBars }
        val inTop = box?.let { (it.top * frameH).roundToInt() } ?: 0
        val inBottom = box?.let { (it.bottom * frameH).roundToInt() } ?: 0
        val picTop = frameTop + inTop
        val picH = frameH - inTop - inBottom
        val bars = style.barsAround(h, picTop, picH)
        val above = bars.above
        val below = bars.below
        val top = picTop - above
        val height = picH + above + below
        // libass places a script in the video's frame (signs where the file put them, bars and all);
        // its layer reaches as far beyond that frame as the others do.
        val assAbove = (above - inTop).coerceAtLeast(0)
        val assBelow = (below - inBottom).coerceAtLeast(0)
        val assTop = frameTop - assAbove
        val assHeight = frameH + assAbove + assBelow
        // A smart script carries its own margin (a share of the frame); where the bar needs a smaller
        // one, libass's layer reaches that much past the screen's bottom, so its lines land where Media3's do.
        val assMargin = ass.marginShare?.let { (it * frameH).roundToInt() }
        val belowText = (assTop + assHeight) - (top + height)
        val overhang = if (below > 0 && assMargin != null) (assMargin - bars.margin - belowText).coerceAtLeast(0) else 0
        val fromBottom = h - (top + height)
        val lift = liftPx - fromBottom
        val key = listOf(frameLeft, frameTop, frameW, frameH, inTop, inBottom, bars, overhang, style, liftPx, pictureView != null).toString()
        if (key == placed) return
        placed = key
        fun lay(layer: View, layerTop: Int, layerHeight: Int) {
            val lp = (layer.layoutParams as? FrameLayout.LayoutParams) ?: area()
            if (lp.width != frameW || lp.height != layerHeight || lp.leftMargin != frameLeft || lp.topMargin != layerTop) {
                lp.width = frameW
                lp.height = layerHeight
                lp.leftMargin = frameLeft
                lp.topMargin = layerTop
                lp.gravity = Gravity.TOP or Gravity.START
                layer.layoutParams = lp
            }
        }
        geometry = Geometry(
            layerTop = top, layerHeight = height, width = frameW, frameTop = frameTop, frameHeight = frameH,
            pictureTop = picTop, pictureHeight = picH, below = below, margin = bars.margin, lifted = lift > bars.oneLine,
        )
        text?.let { lay(it, top, height) }
        pictureView?.let { lay(it, top, height) }
        lay(ass, assTop, assHeight + overhang)
        text?.let { view ->
            // A share of the picture's height, whatever part of the bars the layer takes in.
            val toPicture = picH.toFloat() / height
            view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.scale * toPicture)
            // A line on its own sits at this height; above the controls or pop-ups while they're up.
            val padPx = maxOf(bars.oneLine, lift).toFloat()
            view.setBottomPaddingFraction(padPx / height)
        }
        ass.setBars(assAbove, assBelow + overhang)
        showCues()
        pictureView?.reapply()
    }

    /** Where everything is, in the player view's pixels, for placing cues. */
    private data class Geometry(
        val layerTop: Int, val layerHeight: Int, val width: Int,
        /** The video's own frame, where files place their subtitles. */
        val frameTop: Int, val frameHeight: Int,
        /** The picture, less any bars inside the frame. */
        val pictureTop: Int, val pictureHeight: Int,
        val below: Int, val margin: Int,
        /** Controls or a pop-up are up: lines go above them, nothing into the bar. */
        val lifted: Boolean,
    )

    /** Cues as the file placed them in the video's frame, placed in the layer over the picture and its bars. */
    fun adjust(cues: List<Cue>): List<Cue> {
        val g = geometry ?: return cues
        if (cues.isEmpty()) return cues
        return cues.map { adjust(it, g) }
    }

    private fun adjust(cue: Cue, g: Geometry): Cue {
        val bitmap = cue.bitmap
        if (bitmap != null) return adjustPicture(cue, bitmap, g)
        if (cue.line == Cue.DIMEN_UNSET) {
            // Two or more lines as low as they fit in the bar; one alone goes by the padding (the bar's middle).
            if (g.below <= 0 || g.lifted) return cue
            val lines = (cue.text?.toString()?.trim()?.count { it == '\n' } ?: 0) + 1
            if (lines < 2) return cue
            return cue.buildUpon()
                .setLine((g.layerHeight - g.margin).toFloat() / g.layerHeight, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_END)
                .build()
        }
        if (cue.lineType != Cue.LINE_TYPE_FRACTION) return cue
        // Placed by the file in the video's frame: kept there.
        val y = g.frameTop + cue.line * g.frameHeight
        return cue.buildUpon().setLine((y - g.layerTop) / g.layerHeight, Cue.LINE_TYPE_FRACTION).build()
    }

    private fun adjustPicture(cue: Cue, bitmap: Bitmap, g: Geometry): Cue {
        if (cue.line == Cue.DIMEN_UNSET || cue.lineType != Cue.LINE_TYPE_FRACTION || bitmap.width == 0) return cue
        val heightPx = when {
            cue.bitmapHeight != Cue.DIMEN_UNSET -> cue.bitmapHeight * g.frameHeight
            cue.size != Cue.DIMEN_UNSET -> cue.size * g.width * bitmap.height / bitmap.width
            else -> return cue
        }
        val at = g.frameTop + cue.line * g.frameHeight
        var top = when (cue.lineAnchor) {
            Cue.ANCHOR_TYPE_MIDDLE -> at - heightPx / 2
            Cue.ANCHOR_TYPE_END -> at - heightPx
            else -> at
        }
        // A subtitle at the bottom of the picture moves down into the bar (never up), in its middle when it fits.
        val bottom = top + heightPx
        if (!g.lifted && g.below > 0 && top >= g.pictureTop + g.pictureHeight * 0.5f && bottom >= g.pictureTop + g.pictureHeight * 0.75f) {
            val gap = maxOf((g.below - heightPx) / 2, g.margin.toFloat())
            val lowest = g.layerTop + g.layerHeight - gap
            if (lowest > bottom) top += lowest - bottom
        }
        return cue.buildUpon()
            .setLine((top - g.layerTop) / g.layerHeight, Cue.LINE_TYPE_FRACTION)
            .setLineAnchor(Cue.ANCHOR_TYPE_START)
            .setBitmapHeight(heightPx / g.layerHeight)
            .build()
    }

    private fun resetLetterbox() {
        finder = LetterboxFinder(ROWS)
        samples = 0
        if (letterbox != null) {
            letterbox = null
            refresh()
        }
        schedule(SOON_MS)
    }

    private fun schedule(delayMs: Long) {
        handler.removeCallbacks(sample)
        if (player != null) handler.postDelayed(sample, delayMs)
    }

    private fun takeSample() {
        val p = player ?: return
        if (!playerView.isAttachedToWindow) return
        if (!style.inBars || !p.isPlaying || p.videoSize.width == 0) { schedule(SOON_MS); return }
        val bitmap = copy ?: Bitmap.createBitmap(COLS, ROWS, Bitmap.Config.ARGB_8888).also { copy = it }
        when (val surface = playerView.videoSurfaceView) {
            is SurfaceView -> {
                if (!surface.holder.surface.isValid) { schedule(SOON_MS); return }
                // A protected or tunneled picture can't be copied: no bars found, nothing changes.
                runCatching {
                    PixelCopy.request(surface, bitmap, { result ->
                        if (result == PixelCopy.SUCCESS) read(bitmap)
                        next()
                    }, handler)
                }.onFailure { next() }
            }
            is TextureView -> {
                runCatching { surface.getBitmap(bitmap) }.onSuccess { read(bitmap) }
                next()
            }
            else -> Unit
        }
    }

    private fun next() {
        samples++
        schedule(if (samples < EARLY_SAMPLES) SOON_MS else LATER_MS)
    }

    private fun read(bitmap: Bitmap) {
        val pixels = IntArray(COLS * ROWS)
        bitmap.getPixels(pixels, 0, COLS, 0, 0, COLS, ROWS)
        val brightest = IntArray(ROWS) { row ->
            var most = 0
            for (x in 0 until COLS) {
                val p = pixels[row * COLS + x]
                val luma = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                if (luma > most) most = luma
            }
            most
        }
        finder.add(brightest)
        val found = finder.letterbox
        if (found != letterbox) {
            letterbox = found
            refresh()
        }
    }

    private fun area() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START)

    private companion object {
        /** The small copy: enough rows to place a bar's edge within about half a percent. */
        const val COLS = 64
        const val ROWS = 180
        const val SOON_MS = 2_500L
        const val LATER_MS = 20_000L
        /** Copies taken every few seconds before slowing down. */
        const val EARLY_SAMPLES = 12
    }
}

/** This player view's subtitle placement, made on first use (moves Media3's subtitles out of the picture's frame). */
internal fun PlayerView.subtitlePlacement(): SubtitlePlacement =
    (0 until childCount).map { getChildAt(it) }.filterIsInstance<AssSubtitleView>().firstNotNullOfOrNull { it.placement }
        ?: SubtitlePlacement(this)
