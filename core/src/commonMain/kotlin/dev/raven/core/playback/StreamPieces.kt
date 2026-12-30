package dev.raven.core.playback

import dev.raven.core.playback.SkipLog.Companion.filmTime
import kotlin.math.abs

/**
 * The pieces of a stream the server converts or repackages (HLS), as the player asks for them:
 * which one, the part of the film it should hold, and the time stamped in what came. When playback
 * lands in the wrong place this tells a wrong request (a number out of turn) from a wrong answer
 * (the right number holding another part of the film). Only the latest are kept, for the report;
 * odd ones get a log line of their own. Not safe for several threads at once: the caller locks.
 */
class StreamPieces {
    /** One piece asked for. [startMs]: where in the film it belongs, by the server's own playlist. */
    class Piece internal constructor(val number: Int, val startMs: Long?) {
        internal var stampMs: Long? = null
        internal var bytes = 0L
        internal var whole = false
        internal var ended = false
        internal var odd: String? = null

        internal fun said(): String { // English on purpose: the playback log
            val place = startMs?.let { " for ${filmTime(it)}" }.orEmpty()
            val came = if (!ended) ", still loading" else stampMs?.let { ", stamped ${filmTime(it)}" }.orEmpty() + ", ${bytes / 1024} KB" + if (whole) "" else ", broken off" // English on purpose: the playback log
            return "Piece $number$place$came${odd?.let { " ($it)" }.orEmpty()}" // English on purpose: the playback log
        }
    }

    private val recent = ArrayDeque<Piece>()
    private var lastNumber: Int? = null

    /** How far the stamps are from the film's time: the server's converter starts its clock at a few seconds, the same for every piece. */
    private var offset: Long? = null
    private var oddOffset: Long? = null

    /** A new stream. */
    fun reset() {
        recent.clear()
        lastNumber = null
        offset = null
        oddOffset = null
    }

    /** A skip or a reload: the next piece may be any. */
    fun skipped() {
        lastNumber = null
    }

    /** The player asks for [url]. Null when it isn't a piece of a stream. */
    fun asked(url: String): Piece? {
        val number = PIECE.find(url.substringBefore('?'))?.groupValues?.get(1)?.toIntOrNull() ?: return null
        val ticks = TICKS.find(url)?.groupValues?.get(1)?.toLongOrNull()
        val piece = Piece(number, ticks?.div(10_000))
        // The same one again is a retry.
        lastNumber?.let { if (number != it && number != it + 1) piece.odd = "out of turn, after $it" } // English on purpose: the playback log
        lastNumber = number
        recent.addLast(piece)
        while (recent.size > KEPT) recent.removeFirst()
        return piece
    }

    /** [piece] is over: [stampMs] is the time in it (null: not read), [whole] whether all of it came. The line to log when something's odd about it. */
    fun ended(piece: Piece, stampMs: Long?, bytes: Long, whole: Boolean): String? {
        piece.stampMs = stampMs
        piece.bytes = bytes
        piece.whole = whole
        piece.ended = true
        if (stampMs != null && piece.startMs != null) {
            val off = stampMs - piece.startMs
            val usual = offset
            when {
                usual == null -> offset = off
                abs(off - usual) <= FAR_MS -> oddOffset = null
                else -> {
                    piece.odd = listOfNotNull(piece.odd, "holds ${filmTime(stampMs - usual)} of the film").joinToString("; ") // English on purpose: the playback log
                    // Two running that agree: the stream's clock moved (or the first piece was the wrong one).
                    if (oddOffset?.let { abs(off - it) <= FAR_MS } == true) { offset = off; oddOffset = null } else oddOffset = off
                }
            }
        }
        return piece.odd?.let { piece.said() }
    }

    /** The latest pieces, oldest first. */
    fun lines(): List<String> = recent.map { it.said() }

    companion object {
        const val KEPT = 12

        /** A stamp this far from where the others put it is another part of the film. */
        const val FAR_MS = 10_000L

        /** How much of a piece is looked at for its time: it's in the first few packets. */
        const val HEAD_BYTES = 64 * 1024

        // Jellyfin: …/hls1/main/393.ts?…&runtimeTicks=23580000000&…
        private val PIECE = Regex("""/hls1/[^/]+/(\d+)\.\w+$""")
        private val TICKS = Regex("""[?&]runtimeTicks=(\d+)""", RegexOption.IGNORE_CASE)
        private const val PACKET = 188

        /** The first time stamped on sound or picture in the MPEG transport stream starting with [head], in ms; null when there's none (another kind of file). */
        fun stamp(head: ByteArray, length: Int = head.size): Long? {
            fun at(i: Int) = head[i].toInt() and 0xFF
            var p = 0
            while (p + PACKET <= length) {
                if (at(p) != 0x47) return null
                val starts = at(p + 1) and 0x40 != 0
                val control = at(p + 3) shr 4 and 3
                val body = p + 4 + if (control and 2 != 0) at(p + 4) + 1 else 0
                val end = p + PACKET
                if (starts && control and 1 != 0 && body + 14 <= end && at(body) == 0 && at(body + 1) == 0 && at(body + 2) == 1) {
                    val stream = at(body + 3)
                    val media = stream in 0xC0..0xEF || stream == 0xBD || stream == 0xFD
                    if (media && at(body + 7) and 0x80 != 0) {
                        val b = body + 9
                        val ticks = (at(b).toLong() shr 1 and 7 shl 30) or (at(b + 1).toLong() shl 22) or (at(b + 2).toLong() shr 1 shl 15) or
                            (at(b + 3).toLong() shl 7) or (at(b + 4).toLong() shr 1)
                        return ticks / 90
                    }
                }
                p = end
            }
            return null
        }
    }
}
