package dev.nitrate.core.playback

/**
 * A PGS subtitle file (.sup, as Jellyfin hands a Blu-ray's picture subtitles out while it converts
 * the video): segments, each "PG", a 90 kHz presentation time, a decode time, its type and length,
 * then its data. A display set runs from its presentation segment to its end segment and shows from
 * its presentation time until the next set's (an empty set clears the screen).
 *
 * [parse] keeps the sets' segments without the "PG" headers, each set as one run of
 * type-length-data sections: what a PGS decoder reads from a container's subtitle samples
 * (Media3's `PgsParser`), so each set can be decoded only when it's due.
 */
object SupFile {
    /**
     * One display set: when it shows (ms), for how long when that's known (else until the next),
     * and where its sections are in [Parsed.sections].
     */
    data class DisplaySet(val startMs: Long, val offset: Int, val length: Int, val durationMs: Long? = null)

    class Parsed(val sections: ByteArray, val sets: List<DisplaySet>)

    private const val HEADER = 13
    private const val END = 0x80

    /** The display sets of [bytes] in time order; a damaged tail is left out. */
    fun parse(bytes: ByteArray): Parsed {
        val out = ByteArray(bytes.size)
        var written = 0
        val sets = mutableListOf<DisplaySet>()
        var setStart = -1
        var setTime = 0L
        var i = 0
        while (i + HEADER <= bytes.size) {
            if (bytes[i] != 'P'.code.toByte() || bytes[i + 1] != 'G'.code.toByte()) break
            val pts = ((bytes[i + 2].toLong() and 0xFF) shl 24) or ((bytes[i + 3].toLong() and 0xFF) shl 16) or
                ((bytes[i + 4].toLong() and 0xFF) shl 8) or (bytes[i + 5].toLong() and 0xFF)
            val type = bytes[i + 10].toInt() and 0xFF
            val size = ((bytes[i + 11].toInt() and 0xFF) shl 8) or (bytes[i + 12].toInt() and 0xFF)
            if (i + HEADER + size > bytes.size) break
            if (setStart < 0) { setStart = written; setTime = pts / 90 }
            // The section as a decoder reads it: type, length, data.
            bytes.copyInto(out, written, i + 10, i + HEADER + size)
            written += 3 + size
            i += HEADER + size
            if (type == END) {
                sets += DisplaySet(setTime, setStart, written - setStart)
                setStart = -1
            }
        }
        return Parsed(out.copyOf(written), sets.sortedBy { it.startMs })
    }

    /** The index of the set showing at [ms] (the last to start at or before it), or -1 before the first. */
    fun indexAt(sets: List<DisplaySet>, ms: Long): Int {
        var lo = 0
        var hi = sets.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (sets[mid].startMs <= ms) { found = mid; lo = mid + 1 } else hi = mid - 1
        }
        return found
    }

    /** The set showing at [ms]: the last to start at or before it, unless its own duration has run out (-1: none). */
    fun showingAt(sets: List<DisplaySet>, ms: Long): Int {
        val i = indexAt(sets, ms)
        val d = sets.getOrNull(i)?.durationMs ?: return i
        return if (ms < sets[i].startMs + d) i else -1
    }
}
