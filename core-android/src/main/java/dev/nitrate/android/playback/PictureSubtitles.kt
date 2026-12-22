package dev.nitrate.android.playback

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Choreographer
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
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import dev.nitrate.core.playback.PicturePack
import dev.nitrate.core.playback.SubtitleFetch
import dev.nitrate.core.playback.SupFile
import java.io.IOException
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
    /** Hears how fetching it goes (off the UI thread). */
    val heard: (PictureFetch) -> Unit = {},
)

/** How fetching a [PictureTrack] goes. */
sealed interface PictureFetch {
    /** The server is still copying the subtitles out of the file. */
    data object Waiting : PictureFetch

    /** An ask failed ([why]) and is made again. */
    data class Again(val why: String) : PictureFetch

    /** Here, after [tookMs]. */
    data class Ready(val sets: Int, val bytes: Int, val tookMs: Long) : PictureFetch

    /** Given up on ([why]). */
    data class Failed(val why: String) : PictureFetch
}

/**
 * Fetches one [track]'s file on a thread of its own, waiting as long as the server takes to copy it
 * out ([SubtitleFetch]); [cancel] ends it at once, whatever it's waiting for.
 */
internal class PictureLoad(private val track: PictureTrack, private val onBytes: (ByteArray, tookMs: Long) -> Unit) {
    @Volatile private var cancelled = false
    @Volatile private var connection: HttpURLConnection? = null
    private val from = System.nanoTime()
    private val elapsedMs get() = (System.nanoTime() - from) / 1_000_000
    private val thread = Thread({ run() }, "nitrate-picture-subs-load").apply { isDaemon = true }

    fun start() = thread.start()

    fun cancel() {
        cancelled = true
        thread.interrupt()
        // Closing a secure connection writes to it, which Android refuses on the UI thread.
        connection?.let { c -> Thread { runCatching { c.disconnect() } }.start() }
    }

    private fun run() {
        val waiting = Handler(Looper.getMainLooper())
        val say = Runnable { if (!cancelled) track.heard(PictureFetch.Waiting) }
        waiting.postDelayed(say, SubtitleFetch.SAY_AFTER_MS)
        try {
            val bytes = fetch() ?: return
            waiting.removeCallbacks(say)
            if (!cancelled) onBytes(bytes, elapsedMs)
        } catch (_: InterruptedException) {
            // Cancelled between asks.
        } catch (e: Exception) {
            if (!cancelled) track.heard(PictureFetch.Failed(e.message ?: e::class.java.simpleName))
        } finally {
            waiting.removeCallbacks(say)
        }
    }

    private fun fetch(): ByteArray? {
        var serverErrors = 0
        while (!cancelled) {
            var code: Int? = null
            var why: String
            try {
                val c = URL(track.url).openConnection() as HttpURLConnection
                connection = c
                try {
                    track.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                    c.connectTimeout = 15_000
                    c.readTimeout = SubtitleFetch.READ_TIMEOUT_MS
                    if (cancelled) return null
                    val answer = c.responseCode
                    if (answer == 200) return c.inputStream.use { it.readBytes() }
                    code = answer
                    why = "HTTP $answer"
                } finally {
                    connection = null
                    c.disconnect()
                }
            } catch (e: IOException) {
                why = e.message ?: e::class.java.simpleName
            }
            if (cancelled) return null
            if (code == 500) serverErrors++
            val wait = SubtitleFetch.askAgainIn(code, serverErrors, elapsedMs)
            if (wait == null) {
                track.heard(PictureFetch.Failed(why))
                return null
            }
            // The Companion's "still copying" is no failure.
            if (code != 202) track.heard(PictureFetch.Again(why))
            Thread.sleep(wait)
        }
        return null
    }
}

/**
 * Picture subtitles drawn over the picture by Media3's own decoders: PGS from a .sup file
 * ([PgsParser]), DVD's VobSub ([VobsubParser]) and DVB ([DvbParser]) from the Companion's pack, the
 * way disc and broadcast subtitles stay pictures (never burned into the video) when the server
 * converts a film whose stream can't carry them. The file is read once ([SupFile], [PicturePack]);
 * each subtitle is decoded only when it comes up, on a worker thread, so a film's thousands of
 * pictures never sit in memory together. Positions are the disc's own, within the picture, except that
 * one at the bottom moves into the black bar below ([SubtitlePlacement]).
 */
@OptIn(UnstableApi::class)
class PictureSubtitleView(context: Context) : FrameLayout(context), Choreographer.FrameCallback {
    var player: Player? = null

    /** Media3's own subtitle view draws the pictures where the disc put them. */
    private val view = SubtitleView(context).also { addView(it, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)) }

    /** Places the pictures in this layer (over the picture and its bars: [SubtitlePlacement]). */
    internal var adjust: ((List<Cue>) -> List<Cue>)? = null
    private var raw: List<Cue> = emptyList()

    private fun setCues(cues: List<Cue>) {
        raw = cues
        view.setCues(adjust?.invoke(cues) ?: cues)
    }

    /** Places the showing pictures again (the layer moved). */
    internal fun reapply() = view.setCues(adjust?.invoke(raw) ?: raw)

    /** Subtitle timing: positive shows them later. */
    var offsetMs: Long = 0

    @Volatile private var track: PictureTrack? = null
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    /** The file on its way (UI thread only). */
    private var loading: PictureLoad? = null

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
        load(next)
        if (next != null) start() else stop()
    }

    /** Fetches [next] on a thread of its own: the worker only decodes, so another track never waits for this one. */
    private fun load(next: PictureTrack?) {
        loading?.cancel()
        loading = null
        val handler = worker ?: return
        handler.post { parsed = null; lastDecoded = -2 }
        next ?: return
        loading = PictureLoad(next) { bytes, tookMs -> handler.post { read(next, bytes, tookMs) } }.also { it.start() }
    }

    /** Splits the file into its subtitles (worker thread). */
    private fun read(next: PictureTrack, data: ByteArray, tookMs: Long) {
        if (track?.key != next.key) return
        val p: SupFile.Parsed
        when (next.mimeType) {
            "application/vobsub", "application/dvbsubs" -> {
                val pack = PicturePack.parse(data) ?: return next.heard(PictureFetch.Failed("unreadable pack, ${data.size} bytes"))
                p = pack.parsed
                parser = if (pack.codec == "dvbsub") DvbParser(listOf(pack.init.copyOf(4))) else VobsubParser(listOf(pack.init))
            }
            else -> {
                p = SupFile.parse(data)
                parser = PgsParser()
            }
        }
        mime = next.mimeType
        parsed = p
        next.heard(PictureFetch.Ready(p.sets.size, data.size, tookMs))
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
        worker = Handler(t.looper)
        load(track)
        busy = false
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        loading?.cancel()
        loading = null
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

/** This player view's picture-subtitle layer, laid over the picture and its bars like Media3's own subtitles. */
fun PlayerView.pictureSubtitles(): PictureSubtitleView = subtitlePlacement().picture
