package dev.nitrate.android.playback

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.text.SubtitleParser
import androidx.media3.extractor.text.dvb.DvbParser
import androidx.media3.extractor.text.pgs.PgsParser
import androidx.media3.extractor.text.vobsub.VobsubParser
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dev.nitrate.core.playback.PicturePack
import dev.nitrate.core.playback.SupFile
import java.net.HttpURLConnection
import java.net.URL

/**
 * A picture subtitle handed out as a file while the server converts the video: PGS as the server's
 * .sup ([mimeType] application/pgs), or a DVD/DVB track as the Companion's pack
 * (application/vobsub, application/dvbsubs; [PicturePack]).
 */
class PictureTrack(
    /** Changes when the track does (item and stream). */
    val key: String,
    val url: String,
    val headers: Map<String, String>,
    val mimeType: String = "application/pgs",
)

/**
 * Picture subtitles drawn over the picture by Media3's own decoders: PGS from a .sup file
 * ([PgsParser]), DVD's VobSub ([VobsubParser]) and DVB ([DvbParser]) from the Companion's pack, the
 * way disc and broadcast subtitles stay pictures (never burned into the video) when the server
 * converts a film whose stream can't carry them. The file is read once ([SupFile], [PicturePack]);
 * each subtitle is decoded only when it comes up, on a worker thread, so a film's thousands of
 * pictures never sit in memory together. Positions are the disc's own, within the picture.
 */
@OptIn(UnstableApi::class)
class PictureSubtitleView(context: Context) : FrameLayout(context), Choreographer.FrameCallback {
    var player: Player? = null

    /** Media3's own subtitle view draws the pictures where the disc put them. */
    private val view = SubtitleView(context).also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    private fun setCues(cues: List<Cue>) = view.setCues(cues)

    /** Subtitle timing: positive shows them later. */
    var offsetMs: Long = 0

    @Volatile private var track: PictureTrack? = null
    private var thread: HandlerThread? = null
    private var worker: Handler? = null

    // On the worker thread only.
    private var parsed: SupFile.Parsed? = null
    private var parser: SubtitleParser = PgsParser()
    private var mime = "application/pgs"
    /** DVB's decoder keeps the page between subtitles: the last one it was given, so the next follows on. */
    private var lastDecoded = -2

    // On the UI thread.
    @Volatile private var sets: List<SupFile.DisplaySet> = emptyList()
    private var shown = -2
    /** When the subtitle showing ends by its own timing (its decoder's, else none); then it's cleared. */
    private var shownUntilMs: Long? = null
    private var busy = false
    private var running = false

    /** Shows [next] (null: none). Loading happens off the UI thread. */
    fun setTrack(next: PictureTrack?) {
        if (next?.key == track?.key) return
        track = next
        sets = emptyList()
        shown = -2
        shownUntilMs = null
        setCues(emptyList())
        worker?.post { load(next) }
        if (next != null) start() else stop()
    }

    private fun load(next: PictureTrack?) {
        parsed = null
        lastDecoded = -2
        next ?: return
        // The Companion answers 202 while it copies the track out of the file: asked again shortly.
        var bytes: ByteArray? = null
        for (attempt in 0 until 60) {
            if (track?.key != next.key) return
            val (code, body) = runCatching {
                val c = URL(next.url).openConnection() as HttpURLConnection
                next.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                try { c.responseCode.let { it to if (it == 200) c.inputStream.use { s -> s.readBytes() } else null } } finally { c.disconnect() }
            }.getOrNull() ?: return
            if (code == 200) { bytes = body; break }
            if (code != 202) return
            Thread.sleep(3_000)
        }
        val data = bytes ?: return
        val p: SupFile.Parsed
        when (next.mimeType) {
            "application/vobsub", "application/dvbsubs" -> {
                val pack = PicturePack.parse(data) ?: return
                p = pack.parsed
                parser = if (pack.codec == "dvbsub") DvbParser(listOf(pack.init.copyOf(4))) else VobsubParser(listOf(pack.init))
            }
            else -> {
                p = SupFile.parse(data)
                parser = PgsParser()
            }
        }
        if (track?.key != next.key) return
        mime = next.mimeType
        parsed = p
        post { if (track?.key == next.key) { sets = p.sets; shown = -2; shownUntilMs = null } }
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
        val t = HandlerThread("nitrate-picture-subs").apply { start() }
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
        val at = p.currentPosition - offsetMs
        val index = SupFile.showingAt(all, at)
        if (index == shown) {
            // Its own timing ran out (a DVD subtitle's stop time): cleared until the next.
            if (shownUntilMs?.let { at >= it } == true) {
                shownUntilMs = null
                setCues(emptyList())
            }
            return
        }
        val handler = worker ?: return
        busy = true
        val key = track?.key
        handler.post {
            val (cues, until) = decode(index)
            post {
                busy = false
                if (track?.key != key) return@post
                shown = index
                shownUntilMs = until
                setCues(cues)
            }
        }
    }

    /**
     * The pictures of subtitle [index] (none before the first, after one's own duration, or for one
     * that clears the screen), and when the decoder says they go away (ms; null: at the next).
     */
    private fun decode(index: Int): Pair<List<Cue>, Long?> {
        val p = parsed ?: return emptyList<Cue>() to null
        val set = p.sets.getOrNull(index) ?: return emptyList<Cue>() to null
        val out = mutableListOf<Cue>()
        var durationUs = C.TIME_UNSET
        runCatching {
            if (mime == "application/dvbsubs") {
                // DVB pages build on the ones before: carried on from the last, else from a few back.
                val from = if (index == lastDecoded + 1) index else maxOf(0, index - 4).also { parser.reset() }
                for (i in from..index) {
                    val s = p.sets[i]
                    out.clear()
                    parser.parse(p.sections, s.offset, s.length, SubtitleParser.OutputOptions.allCues()) { out += it.cues; durationUs = it.durationUs }
                }
                lastDecoded = index
            } else {
                parser.reset()
                parser.parse(p.sections, set.offset, set.length, SubtitleParser.OutputOptions.allCues()) { out += it.cues; durationUs = it.durationUs }
            }
        }
        val until = if (set.durationMs == null && durationUs != C.TIME_UNSET && durationUs > 0) set.startMs + durationUs / 1_000 else null
        return out to until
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
