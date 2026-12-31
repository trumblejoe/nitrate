package dev.raven.core.playback

/**
 * Where the wait after a skip went, for the playback log: how far back the full frame is that the
 * decoder has to begin at, when the file from there arrived, and how long Raven's decoder worked.
 * Told by several threads: whoever holds one keeps the calls apart. Times are ms of one steady clock.
 */
class SkipTiming {
    private var from: Long? = null
    private var toMs = 0L
    private var frameMs: Long? = null
    private var decoded = 0
    private var decodeMs = 0L
    private var firstBytes: Long? = null
    private var bytes = 0L
    private var loaded: Long? = null
    private var bytesToPlace = 0L

    /** Goes up with each skip, so that what an earlier one still reads isn't counted for this one ([read]). */
    var number = 0
        private set

    /** The player moves to [toMs], where the file is entered at the full frame at [frameMs] (null: not known). [decoded], [decodeMs]: Raven's decoder so far. */
    fun began(toMs: Long, frameMs: Long?, decoded: Int, decodeMs: Long, atMs: Long) {
        number++
        from = atMs
        this.toMs = toMs
        this.frameMs = frameMs
        this.decoded = decoded
        this.decodeMs = decodeMs
        firstBytes = null
        bytes = 0
        loaded = null
        bytesToPlace = 0
    }

    /** [count] bytes of the file came, through a request made since skip [number]. */
    fun read(number: Int, count: Int, atMs: Long) {
        if (from == null || number != this.number) return
        if (firstBytes == null) firstBytes = atMs
        bytes += count
    }

    /** What's loaded reaches past the place skipped to. */
    fun loadedToPlace(atMs: Long) {
        if (from == null || loaded != null) return
        loaded = atMs
        bytesToPlace = bytes
    }

    /** It plays again: the log's line, or null when no skip was under way. [decoded], [decodeMs]: Raven's decoder's totals now; null when another decodes. */
    fun ready(atMs: Long, decoded: Int?, decodeMs: Long): String? {
        val start = from ?: return null
        from = null
        fun since(ms: Long) = seconds(ms - start)
        // English on purpose, all of it: the playback log.
        return buildList {
            frameMs?.let { add(if (toMs - it < 50) "it's on a full frame" else "the full frame before it is ${seconds(toMs - it)} back") } // English on purpose: the playback log
            val first = firstBytes
            val there = loaded
            when {
                there != null && first == null -> add("the file was loaded that far already") // English on purpose: the playback log
                there != null && first != null -> add(
                    "the file from there began to arrive after ${since(first)} and reached it after ${since(there)}" + // English on purpose: the playback log
                        " (${tenths(bytesToPlace / 100_000)} MB" + (if (there - first >= 100) ", ${bytesToPlace * 8 / 1000 / (there - first)} Mbps" else "") + ")",
                )
                first != null -> add("the file from there began to arrive after ${since(first)}") // English on purpose: the playback log
            }
            if (decoded != null) add("Raven's decoder worked through ${decoded - this@SkipTiming.decoded} pictures, busy ${seconds(decodeMs - this@SkipTiming.decodeMs)}") // English on purpose: the playback log
        }.joinToString("; ", prefix = "Playing again ${since(atMs)} after the skip: ").removeSuffix(": ") // English on purpose: the playback log
    }

    private fun seconds(ms: Long) = "${tenths((ms.coerceAtLeast(0) + 50) / 100)} s"
    private fun tenths(n: Long) = "${n / 10}.${n % 10}"
}
