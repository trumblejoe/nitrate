package dev.raven.android.playback

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LineHeightSpan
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
import androidx.media3.common.text.LanguageFeatureSpan
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dev.raven.core.playback.Letterbox
import dev.raven.core.playback.LetterboxFinder
import dev.raven.core.playback.SubtitleStyle
import dev.raven.core.playback.barsAround
import kotlin.math.roundToInt

/**
 * Where a player view's subtitle layers sit: Media3's own (plain text, and pictures from the file),
 * the picture subtitles handed out beside a conversion ([PictureSubtitleView]) and libass's (ASS, and
 * the smart looks). Media3 keeps its subtitles inside the picture's frame; here the layers sit beside
 * that frame, over the picture and, with [SubtitleStyle.inBars], reaching into the black bars above
 * and below it ([barsAround]). Lines without a place of their own sit in the bar (a line on its own
 * just above the bar's middle, two or more closer together and as low as they need to fit; top lines
 * in the bar above), a picture subtitle at the bottom of the
 * picture moves down into the bar at its own size, and anything placed elsewhere (signs) stays where
 * the file put it. Sizes and margins stay a share of the picture's height either way.
 *
 * The bars can be part of the video itself (a scope film encoded 16:9), which its size doesn't show:
 * what's known of them is used from the first frame ([Letterboxes]: the server's measurement, what
 * this device found before, the show's last episode), and small copies of frames find them
 * ([LetterboxFinder]: every half second at first, then now and then), which only ever narrow what
 * was known; the picture is then the part between them.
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
    private var asidePx = 0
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
    /** What was known before the frames said anything, while the frames haven't overruled it. */
    private var hint: Letterboxes.Hint? = null
    private val heard: () -> Unit = { handler.post { applyHint() } }
    private val sample = Runnable { takeSample() }
    private var copy: Bitmap? = null

    init {
        val at = content?.let { playerView.indexOfChild(it) + 1 } ?: playerView.childCount
        text?.let { (it.parent as? ViewGroup)?.removeView(it); playerView.addView(it, at, area()) }
        playerView.addView(ass, if (text != null) at + 1 else at, area())
        content?.addOnLayoutChangeListener(this)
        playerView.addOnLayoutChangeListener(this)
        playerView.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                Letterboxes.listen(heard)
                applyHint()
                schedule(FIRST_MS)
            }
            override fun onViewDetachedFromWindow(v: View) {
                Letterboxes.stopListening(heard)
                handler.removeCallbacks(sample)
            }
        })
        if (playerView.isAttachedToWindow) Letterboxes.listen(heard)
        attach(playerView.player)
    }

    /** The style's size, margin and bars, and how far up controls or pop-ups reach ([liftPx] from the bottom), and how far in from the right something covers ([asidePx]: the TV's whole chat). */
    fun update(style: SubtitleStyle, liftPx: Int, asidePx: Int = 0) {
        this.style = style
        this.liftPx = liftPx
        this.asidePx = asidePx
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
        keepClear()
    }

    /**
     * Subtitles clear of what covers the right ([asidePx]): text is set in the narrower space at its own
     * size; pictures and libass's scripts, whose places are the file's, are drawn smaller towards the left.
     */
    private fun keepClear() {
        val g = geometry ?: return
        val covered = (asidePx - (playerView.width - g.left - g.width)).coerceIn(0, g.width / 2)
        val part = (g.width - covered).toFloat() / g.width
        fun shrink(layer: View, by: Float) {
            layer.pivotX = 0f
            layer.pivotY = layer.layoutParams.height.toFloat()
            layer.scaleX = by
            layer.scaleY = by
        }
        text?.let { view ->
            val pictures = rawCues.any { it.bitmap != null }
            view.setPadding(0, 0, if (pictures) 0 else covered, 0)
            shrink(view, if (pictures) part else 1f)
        }
        pictureView?.let { shrink(it, part) }
        shrink(ass, part)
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
        val fromBottom = h - (top + height)
        val lift = liftPx - fromBottom
        val key = listOf(frameLeft, frameTop, frameW, frameH, inTop, inBottom, bars, style, liftPx, asidePx, w, pictureView != null).toString()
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
            left = frameLeft, layerTop = top, layerHeight = height, width = frameW, frameTop = frameTop, frameHeight = frameH,
            pictureTop = picTop, pictureHeight = picH, above = above, below = below, margin = bars.margin,
            lineHeight = picH * style.lineShare, lifted = lift > bars.oneLine,
        )
        text?.let { lay(it, top, height) }
        pictureView?.let { lay(it, top, height) }
        lay(ass, assTop, assHeight)
        text?.let { view ->
            // A share of the picture's height, whatever part of the bars the layer takes in.
            val toPicture = picH.toFloat() / height
            view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.scale * toPicture)
            // A line on its own sits at this height; above the controls or pop-ups while they're up.
            val padPx = maxOf(bars.oneLine, lift).toFloat()
            view.setBottomPaddingFraction(padPx / height)
        }
        ass.setBars(assAbove, assBelow)
        // A smart script's lines where Media3's go: libass measures from its own layer's edges.
        val g = geometry!!
        val belowLayer = (assTop + assHeight) - (top + height)
        val aboveLayer = top - assTop
        val lifted = g.lifted
        fun topGap(lines: Int): Int {
            if (above <= 0) return bars.margin
            // In the middle of the bar above (libass's lines carry their outline, so no margin on top).
            val need = g.lineHeight * lines * (if (lines > 1) TIGHT_LINES else 1f)
            return maxOf((above - need) / 2, 0f).roundToInt()
        }
        ass.setLines(
            AssLines(
                bottomOne = belowLayer + maxOf(bars.oneLine, lift),
                bottomMore = belowLayer + if (lifted) lift else bars.margin,
                topOne = aboveLayer + topGap(1),
                topMore = aboveLayer + topGap(2),
                tight = if (below > 0 && !lifted) TIGHT_LINES else 1f,
            ),
        )
        showCues()
        pictureView?.reapply()
    }

    /** Where everything is, in the player view's pixels, for placing cues. */
    private data class Geometry(
        val left: Int, val layerTop: Int, val layerHeight: Int, val width: Int,
        /** The video's own frame, where files place their subtitles. */
        val frameTop: Int, val frameHeight: Int,
        /** The picture, less any bars inside the frame. */
        val pictureTop: Int, val pictureHeight: Int,
        val above: Int, val below: Int, val margin: Int,
        /** One line at the chosen size with its spacing. */
        val lineHeight: Float,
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
            // Two or more lines, closer together, as low as they fit in the bar; one alone goes by the padding.
            if (g.below <= 0 || g.lifted) return cue
            if (lineCount(cue) < 2) return cue
            return cue.buildUpon()
                .setText(tight(cue.text ?: ""))
                .setLine((g.layerHeight - g.margin).toFloat() / g.layerHeight, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_END)
                .build()
        }
        if (cue.lineType != Cue.LINE_TYPE_FRACTION) return cue
        if (isTopLine(cue, g)) {
            // A top line (an8 in the file, or a top style) moves into the bar above, in its middle when it fits.
            val lines = lineCount(cue)
            val need = g.lineHeight * lines * (if (lines > 1) TIGHT_LINES else 1f)
            val gap = maxOf((g.above - need) / 2, g.margin.toFloat())
            return cue.buildUpon()
                .setText(if (lines > 1) tight(cue.text ?: "") else cue.text ?: "")
                .setLine(gap / g.layerHeight, Cue.LINE_TYPE_FRACTION)
                .setLineAnchor(Cue.ANCHOR_TYPE_START)
                .build()
        }
        // Placed by the file in the video's frame: kept there.
        val y = g.frameTop + cue.line * g.frameHeight
        return cue.buildUpon().setLine((y - g.layerTop) / g.layerHeight, Cue.LINE_TYPE_FRACTION).build()
    }

    private fun lineCount(cue: Cue): Int = (cue.text?.toString()?.trim()?.count { it == '\n' } ?: 0) + 1

    /**
     * A line the file puts at the top without a place of its own (its own position, if any, centred):
     * it sits in the top part of the picture, and there's a bar above to take it.
     */
    private fun isTopLine(cue: Cue, g: Geometry): Boolean {
        if (g.above <= 0 || cue.text.isNullOrBlank() || cue.lineAnchor != Cue.ANCHOR_TYPE_START) return false
        if (cue.position != Cue.DIMEN_UNSET && kotlin.math.abs(cue.position - 0.5f) > 0.05f) return false
        val y = g.frameTop + cue.line * g.frameHeight
        return y <= g.pictureTop + g.pictureHeight * 0.15f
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
        hint = null
        val before = letterbox
        letterbox = null
        applyHint()
        if (letterbox == null && before != null) refresh()
        schedule(FIRST_MS)
    }

    /** Starts from what's known of the title playing now (a new title, or the server's answer came). */
    private fun applyHint() {
        val known = Letterboxes.current
        if (known == hint) return
        if (known == null) {
            // Another title, nothing known of it: what was known of the last one goes.
            if (hint != null) {
                hint = null
                if (letterbox != null) {
                    letterbox = null
                    refresh()
                }
            }
            return
        }
        // The frames already overruled what was known for this title: only the server's answer counts again.
        if (hint == null && finder.sure != null && !known.fromServer) return
        hint = known
        val next = known.letterbox.takeIf { it.top > 0f || it.bottom > 0f }
        if (next != letterbox) {
            letterbox = next
            refresh()
        }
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
        val seen = finder.sure ?: return
        val known = hint
        // What was known stands unless the frames show picture where it says bar (frames only narrow bars).
        if (known != null && !narrower(seen, known.letterbox)) return
        hint = null
        val next = seen.takeIf { it.top > 0f || it.bottom > 0f }
        Letterboxes.playingId?.let { Letterboxes.found(it, seen) }
        if (next != letterbox) {
            letterbox = next
            refresh()
        }
    }

    /** [seen] shows picture where [known] says bar (by more than a row of the small copy). */
    private fun narrower(seen: Letterbox, known: Letterbox): Boolean {
        val row = 1.5f / ROWS
        return seen.top < known.top - row || seen.bottom < known.bottom - row
    }

    private fun area() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.TOP or Gravity.START)

    private companion object {
        /** Lines in a bar sit this much of their usual spacing apart (their letters keep their size). */
        const val TIGHT_LINES = 0.8f

        /** [text] with its lines closer together ([TightLines]). */
        fun tight(text: CharSequence): CharSequence {
            if (text.isEmpty()) return text
            val spans = SpannableString(text)
            spans.setSpan(TightLines(TIGHT_LINES), 0, spans.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
            return spans
        }

        /** The small copy: enough rows to place a bar's edge within about half a percent. */
        const val COLS = 64
        const val ROWS = 180
        /** The first copy, once a title is playing. */
        const val FIRST_MS = 300L
        const val SOON_MS = 500L
        const val LATER_MS = 20_000L
        /** Copies taken every half second (about twelve seconds of playing) before slowing down. */
        const val EARLY_SAMPLES = 24
    }
}

/** This player view's subtitle placement, made on first use (moves Media3's subtitles out of the picture's frame). */
internal fun PlayerView.subtitlePlacement(): SubtitlePlacement =
    (0 until childCount).map { getChildAt(it) }.filterIsInstance<AssSubtitleView>().firstNotNullOfOrNull { it.placement }
        ?: SubtitlePlacement(this)

/**
 * Lines closer together, each [share] of its usual height (taken evenly above and below its letters).
 * A [LanguageFeatureSpan] so that Media3 keeps it when it drops a file's own styling.
 */
@OptIn(UnstableApi::class)
private class TightLines(private val share: Float) : LineHeightSpan, LanguageFeatureSpan {
    override fun chooseHeight(text: CharSequence, start: Int, end: Int, spanstartv: Int, lineHeight: Int, fm: Paint.FontMetricsInt) {
        val cut = ((fm.descent - fm.ascent) * (1 - share)).roundToInt()
        val over = cut / 2
        val under = cut - over
        fm.ascent += over
        fm.top += over
        fm.descent -= under
        fm.bottom -= under
    }
}
