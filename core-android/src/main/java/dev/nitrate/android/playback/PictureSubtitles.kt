package dev.nitrate.android.playback

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.pgs.PgsParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dev.nitrate.core.playback.SupFile
import java.net.HttpURLConnection
import java.net.URL

/** A picture subtitle (PGS) the server hands out as a file while it converts the video. */
class PictureTrack(
    /** Changes when the track does (item and stream). */
    val key: String,
    val url: String,
    val headers: Map<String, String>,
)

/**
 * PGS subtitles from a .sup file, drawn over the picture by Media3's own PGS decoder ([PgsParser]):
 * the way Blu-ray subtitles stay pictures (never burned into the video) when the server converts a
 * film whose stream can't carry them. The file is read once ([SupFile]); each display set is
 * decoded only when it comes up, on a worker thread, so a film's thousands of pictures never sit in
 * memory together. Positions are the disc's own, within the picture.
 */
@OptIn(UnstableApi::class)
class PictureSubtitleView(context: Context) : FrameLayout(context), Choreographer.FrameCallback {
    var player: Player? = null

    /** Media3's own subtitle view draws the pictures where the disc put them. */
    private val view = SubtitleView(context).also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    private fun setCues(cues: List<Cue>) = view.setCues(cues)

    /** Subtitle timing: positive shows them later. */
    var offsetMs: Long = 0

    private var track: PictureTrack? = null
    private var thread: HandlerThread? = null
    private var worker: Handler? = null

    // On the worker thread only.
    private var parsed: SupFile.Parsed? = null
    private val parser = PgsParser()

    // On the UI thread.
    @Volatile private var sets: List<SupFile.DisplaySet> = emptyList()
    private var shown = -2
    private var busy = false
    private var running = false

    /** Shows [next] (null: none). Loading happens off the UI thread. */
    fun setTrack(next: PictureTrack?) {
        if (next?.key == track?.key) return
        track = next
        sets = emptyList()
        shown = -2
        setCues(emptyList())
        worker?.post { load(next) }
        if (next != null) start() else stop()
    }

    private fun load(next: PictureTrack?) {
        parsed = null
        next ?: return
        val bytes = runCatching {
            val c = URL(next.url).openConnection() as HttpURLConnection
            next.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            try { if (c.responseCode == 200) c.inputStream.use { it.readBytes() } else null } finally { c.disconnect() }
        }.getOrNull() ?: return
        val p = SupFile.parse(bytes)
        if (track?.key != next.key) return
        parsed = p
        post { if (track?.key == next.key) { sets = p.sets; shown = -2 } }
    }

    private fun start() {
        if (running || !isAttachedToWindow || track == null) return
        running = true
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun stop() {
        running = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val t = HandlerThread("nitrate-pgs").apply { start() }
        thread = t
        worker = Handler(t.looper).apply { val current = track; post { load(current) } }
        busy = false
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        thread?.quitSafely()
        thread = null
        worker = null
        parsed = null
        super.onDetachedFromWindow()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        Choreographer.getInstance().postFrameCallback(this)
        val p = player ?: return
        val all = sets
        if (all.isEmpty() || busy) return
        val index = SupFile.indexAt(all, p.currentPosition - offsetMs)
        if (index == shown) return
        val handler = worker ?: return
        busy = true
        val key = track?.key
        handler.post {
            val cues = decode(index)
            post {
                busy = false
                if (track?.key != key) return@post
                shown = index
                setCues(cues)
            }
        }
    }

    /** The pictures of display set [index] (none before the first, or for a set that clears the screen). */
    private fun decode(index: Int): List<Cue> {
        val p = parsed ?: return emptyList()
        val set = p.sets.getOrNull(index) ?: return emptyList()
        val out = mutableListOf<Cue>()
        runCatching {
            parser.reset()
            parser.parse(p.sections, set.offset, set.length, SubtitleParser.OutputOptions.allCues()) { out += it.cues }
        }
        return out
    }
}

/** This player view's picture-subtitle layer, laid over the video (inside the frame sized to the picture). */
fun PlayerView.pictureSubtitles(): PictureSubtitleView {
    val frame = findViewById<AspectRatioFrameLayout>(androidx.media3.ui.R.id.exo_content_frame) as ViewGroup? ?: this
    (0 until frame.childCount).map { frame.getChildAt(it) }.filterIsInstance<PictureSubtitleView>().firstOrNull()?.let { return it }
    val view = PictureSubtitleView(context)
    frame.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    return view
}
