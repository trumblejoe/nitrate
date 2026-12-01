package dev.nitrate.core.playback

/**
 * A DVD (VobSub) or DVB picture subtitle track as the Companion hands it out
 * (`GET /Nitrate/Subtitles/{itemId}/{index}/Pictures`; Jellyfin itself can only burn these into a
 * converted picture): "NSUB", version 1, the codec, the decoder's set-up data (Matroska's
 * CodecPrivate: a VobSub's .idx header with its palette and size, a DVB stream's page ids), then each
 * subtitle's start, duration (-1: until the next) and bytes; big-endian. Each subtitle is one
 * [SupFile.DisplaySet], decoded only when it's due by Media3's own VobSub or DVB decoder.
 */
class PicturePack(
    /** "dvdsub" or "dvbsub". */
    val codec: String,
    /** The decoder's set-up data. */
    val init: ByteArray,
    /** The subtitles' bytes and times, as [SupFile.parse] gives a .sup's. */
    val parsed: SupFile.Parsed,
) {
    companion object {
        /** The pack in [bytes], or null when it isn't one (a damaged tail is left out). */
        fun parse(bytes: ByteArray): PicturePack? {
            var i = 0
            fun has(n: Int) = i + n <= bytes.size
            fun int(): Int {
                val v = ((bytes[i].toInt() and 0xFF) shl 24) or ((bytes[i + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[i + 2].toInt() and 0xFF) shl 8) or (bytes[i + 3].toInt() and 0xFF)
                i += 4
                return v
            }
            fun long(): Long {
                val hi = int().toLong() and 0xFFFFFFFFL
                val lo = int().toLong() and 0xFFFFFFFFL
                return (hi shl 32) or lo
            }
            if (!has(6) || bytes.decodeToString(0, 4) != "NSUB" || bytes[4].toInt() != 1) return null
            val codecLength = bytes[5].toInt() and 0xFF
            i = 6
            if (!has(codecLength + 4)) return null
            val codec = bytes.decodeToString(i, i + codecLength)
            i += codecLength
            val initLength = int()
            if (initLength < 0 || !has(initLength + 4)) return null
            val init = bytes.copyOfRange(i, i + initLength)
            i += initLength
            val count = int()
            val sets = ArrayList<SupFile.DisplaySet>(count.coerceIn(0, 100_000))
            repeat(count) {
                if (!has(20)) return@repeat
                val start = long()
                val duration = long()
                val length = int()
                if (length < 0 || !has(length)) return@repeat
                sets += SupFile.DisplaySet(start, i, length, duration.takeIf { it >= 0 })
                i += length
            }
            return PicturePack(codec, init, SupFile.Parsed(bytes, sets.sortedBy { it.startMs }))
        }
    }
}
