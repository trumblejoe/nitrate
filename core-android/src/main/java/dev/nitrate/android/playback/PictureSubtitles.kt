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
    /** The Companion's way (PGS): from any place in the film at once, tried before [url]. */
    val liveUrl: String? = null,
)

/** How fetching a [PictureTrack] goes. */
sealed interface PictureFetch {
    /** The server is still copying the subtitles out of the file. */
    data object Waiting : PictureFetch

    /** An ask failed ([why]) and is made again. */
    data class Again(val why: String) : PictureFetch

    /** Here, after [tookMs]. */
    data class Ready(val sets: Int, val bytes: Int, val tookMs: Long) : PictureFetch

    /** Coming from the video as the server reads it, from [fromMs] on; the first answer took [tookMs]. */
    data class Live(val fromMs: Long, val tookMs: Long) : PictureFetch

    /** Given up on ([why]). */
    data class Failed(val why: String) : PictureFetch
}

/**
 * Fetches one [track] on a thread of its own. With a [PictureTrack.liveUrl], from [position] on as the
 * server reads it ([onLive] with each display set, [onLiveEnd] at the film's end); without one, or
 * when that fails, the whole file ([onBytes]), waiting as long as the server takes to copy it out
 * ([SubtitleFetch]). [cancel] ends it at once, whatever it's waiting for.
 */
internal class PictureLoad(
    private val track: PictureTrack,
    private val position: () -> Long,
    private val onLive: (List<SupFile.Piece>) -> Unit,
    private val onLiveEnd: () -> Unit,
    private val onBytes: (ByteArray, tookMs: Long) -> Unit,
) {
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
            if (track.liveUrl != null && live { waiting.removeCallbacks(say) }) return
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

    /**
     * The track from where the film is, as it's read; a lost connection is taken up again from where
     * the film is by then. False when this way doesn't work here (then the whole file is asked for).
     */
    private fun live(answered: () -> Unit): Boolean {
        var failures = 0
        while (!cancelled) {
            val from = position()
            try {
                val c = URL("${track.liveUrl}?startMs=$from").openConnection() as HttpURLConnection
                connection = c
                try {
                    track.headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
                    c.connectTimeout = 15_000
                    c.readTimeout = SubtitleFetch.LIVE_TIMEOUT_MS
                    if (cancelled) return true
                    val code = c.responseCode
                    if (code != 200) throw IOException("HTTP $code")
                    if (c.getHeaderField("Nitrate-Subtitles") != "live") {
                        // There's a copy: the whole track at once.
                        val bytes = c.inputStream.use { it.readBytes() }
                        answered()
                        if (!cancelled) onBytes(bytes, elapsedMs)
                        return true
                    }
                    answered()
                    if (!cancelled) track.heard(PictureFetch.Live(from, elapsedMs))
                    val reader = SupFile.Reader()
                    val buffer = ByteArray(64 * 1024)
                    c.inputStream.use { input ->
                        while (!cancelled) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            val pieces = reader.add(buffer, count)
                            if (pieces.isNotEmpty() && !cancelled) {
                                failures = 0
                                onLive(pieces)
                            }
                        }
                    }
                    if (!cancelled) onLiveEnd()
                    return true
                } finally {
                    connection = null
                    c.disconnect()
                }
            } catch (e: Exception) {
                if (e is InterruptedException) throw e
                if (cancelled) return true
                track.heard(PictureFetch.Again("${e.message ?: e::class.java.simpleName}, from the video"))
                if (++failures >= SubtitleFetch.LIVE_TRIES) return false
                Thread.sleep(1_000L * failures)
            }
        }
        return true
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

    // A track coming as it's read (UI thread, except [at]).
    /** Each display set's own sections, in step with [sets]; null for a whole file ([parsed]). */
    private var pieces: List<ByteArray>? = null
    /** The place in the film (ms), for the loading thread. */
    @Volatile private var at = 0L
    /** Where in the film what's here starts, and whether it goes on to the film's end. */
    private var liveFrom = 0L
    private var liveComplete = false
    /** After a jump to where nothing has been read: when to read on from there (uptime ms), once jumping has stopped. */
    private var rereadAt: Long? = null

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
        clear()
        load(next)
        if (next != null) start() else stop()
    }

    /** Fetches [next] on a thread of its own: the worker only decodes, so another track never waits for this one. */
    private fun load(next: PictureTrack?) {
        loading?.cancel()
        loading = null
        val handler = worker ?: return
        parsedWhole = false
        handler.post { parsed = null; lastDecoded = -2 }
        next ?: return
        at = player?.let { it.currentPosition - offsetMs }?.coerceAtLeast(0) ?: 0
        liveFrom = at
        liveComplete = false
        rereadAt = null
        lateinit var load: PictureLoad
        load = PictureLoad(
            next, { at },
            onLive = { more -> post { if (loading === load) addLive(more) } },
            onLiveEnd = { post { if (loading === load) liveComplete = true } },
            onBytes = { bytes, tookMs -> handler.post { read(next, bytes, tookMs) } },
        )
        loading = load
        load.start()
    }

    private fun clear() {
        sets = emptyList()
        pieces = null
        shown = -2
        shownUntilMs = null
        setCues(emptyList())
    }

    /** Subtitles that just arrived; ones that are here already (sent again after a lost connection) are passed over. */
    private fun addLive(more: List<SupFile.Piece>) {
        val last = sets.lastOrNull()?.startMs ?: -1
        val new = more.filter { it.startMs > last }
        if (new.isEmpty()) return
        pieces = pieces.orEmpty() + new.map { it.sections }
        sets = sets + new.map { SupFile.DisplaySet(it.startMs, 0, it.sections.size) }
    }

    /**
     * A track coming as it's read has only what's between where it was asked for and how far it has
     * been read: after a jump to anywhere else it's asked for again from there.
     */
    private fun followJumps(now: Long) {
        if (track?.liveUrl == null || parsedWhole) return
        val before = at
        at = now.coerceAtLeast(0)
        val read = liveComplete || now <= (sets.lastOrNull()?.startMs ?: liveFrom)
        val here = now >= liveFrom && read
        val time = android.os.SystemClock.uptimeMillis()
        if (now < before - JUMP_MS || now > before + JUMP_MS) rereadAt = if (here) null else time + JUMP_SETTLES_MS
        if (rereadAt?.let { time >= it } == true) {
            clear()
            load(track)
        }
    }

    /** The whole track is here (UI thread). */
    private var parsedWhole = false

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
        post { if (track?.key == next.key) { parsedWhole = true; pieces = null; sets = p.sets; shown = -2; shownUntilMs = null } }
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
        val at = p.currentPosition - offsetMs
        followJumps(at)
        val all = sets
        if (all.isEmpty() || busy) return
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
        val from = loading
        val piece = pieces?.getOrNull(index)
        val live = pieces != null
        handler.post {
            val (cues, until) = if (live) decodeLive(piece) else decode(index)
            post {
                busy = false
                if (loading !== from) return@post
                shown = index
                shownUntilMs = until
                setCues(cues)
            }
        }
    }

    /** The pictures of a display set that came as it was read (null: none before the first). */
    private fun decodeLive(sections: ByteArray?): Pair<List<Cue>, Long?> {
        sections ?: return emptyList<Cue>() to null
        val out = mutableListOf<Cue>()
        runCatching {
            val pgs = parser as? PgsParser ?: PgsParser().also { parser = it }
            pgs.reset()
            pgs.parse(sections, 0, sections.size, SubtitleParser.OutputOptions.allCues()) { out += it.cues }
        }
        return out to null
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

    private companion object {
        /** Further than playing moves between two frames: a jump. */
        const val JUMP_MS = 3_000L
        /** A held seek key jumps many times a second: read on only once it has stopped. */
        const val JUMP_SETTLES_MS = 400L
    }
}

/** This player view's picture-subtitle layer, laid over the picture and its bars like Media3's own subtitles. */
fun PlayerView.pictureSubtitles(): PictureSubtitleView = subtitlePlacement().picture
