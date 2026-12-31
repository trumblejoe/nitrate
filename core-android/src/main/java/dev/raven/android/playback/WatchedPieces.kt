package dev.raven.android.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import dev.raven.core.playback.SkipTiming
import dev.raven.core.playback.StreamPieces

/**
 * The player's requests to the server, passed straight through, with the pieces of a converted
 * stream noted on the way (core [StreamPieces]): their numbers, and the time in the first packets; and
 * how much came since the last skip ([SkipTiming], locked on itself).
 */
class WatchedPieces(private val requests: DataSource.Factory, private val timing: SkipTiming, private val log: (String) -> Unit) : DataSource.Factory {
    private val pieces = StreamPieces()

    fun reset() = synchronized(pieces) { pieces.reset() }
    fun skipped() = synchronized(pieces) { pieces.skipped() }
    fun lines(): List<String> = synchronized(pieces) { pieces.lines() }

    override fun createDataSource(): DataSource = Watched(requests.createDataSource())

    private inner class Watched(private val source: DataSource) : DataSource {
        private var piece: StreamPieces.Piece? = null
        private var head: ByteArray? = null
        private var read = 0L
        private var whole = false
        private var skip = 0

        override fun addTransferListener(listener: TransferListener) = source.addTransferListener(listener)
        override fun getUri(): Uri? = source.uri
        override fun getResponseHeaders(): Map<String, List<String>> = source.responseHeaders

        override fun open(dataSpec: DataSpec): Long {
            read = 0
            whole = false
            skip = synchronized(timing) { timing.number }
            piece = synchronized(pieces) { pieces.asked(dataSpec.uri.toString()) }
            head = if (piece != null) ByteArray(StreamPieces.HEAD_BYTES) else null
            return source.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val n = source.read(buffer, offset, length)
            if (n > 0) synchronized(timing) { timing.read(skip, n, android.os.SystemClock.elapsedRealtime()) }
            if (piece == null) return n
            if (n == C.RESULT_END_OF_INPUT) whole = true
            if (n > 0) {
                head?.let { h -> if (read < h.size) System.arraycopy(buffer, offset, h, read.toInt(), minOf(n, h.size - read.toInt())) }
                read += n
            }
            return n
        }

        override fun close() {
            try {
                source.close()
            } finally {
                val done = piece
                val start = head
                piece = null
                head = null
                if (done != null && start != null) {
                    val stamp = StreamPieces.stamp(start, minOf(read, start.size.toLong()).toInt())
                    synchronized(pieces) { pieces.ended(done, stamp, read, whole) }?.let(log)
                }
            }
        }
    }
}
