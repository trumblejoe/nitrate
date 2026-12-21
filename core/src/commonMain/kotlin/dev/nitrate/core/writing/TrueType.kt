package dev.nitrate.core.writing

/**
 * Just enough TrueType for embedding a font in a PDF, in pure Kotlin so it runs on every
 * platform: the character map (formats 4 and 12), metrics, and a subset that keeps only the
 * glyphs a document uses (other glyphs emptied, ids unchanged, so the PDF can use glyph ids as
 * character ids).
 */
internal class TrueType(private val data: ByteArray) {
    private val tables: Map<String, Pair<Int, Int>> = buildMap {
        val count = u16(4)
        for (i in 0 until count) {
            val at = 12 + i * 16
            val tag = (0 until 4).map { data[at + it].toInt().toChar() }.joinToString("")
            put(tag, u32(at + 8) to u32(at + 12))
        }
    }

    private fun table(tag: String) = tables[tag] ?: throw IllegalArgumentException("No $tag table") // English on purpose: internal fault, the font is bundled

    private val head = table("head").first
    val unitsPerEm = u16(head + 18)
    val bbox = listOf(s16(head + 36), s16(head + 38), s16(head + 40), s16(head + 42))
    private val longLoca = s16(head + 50) == 1
    val glyphCount = u16(table("maxp").first + 4)
    val ascent = s16(table("hhea").first + 4)
    val descent = s16(table("hhea").first + 6)
    val capHeight: Int = tables["OS/2"]?.let { (at, len) -> if (len >= 90 && u16(at) >= 2) s16(at + 88) else null } ?: ascent

    private val cmap: (Int) -> Int = readCmap()

    /** The glyph for code point [cp], 0 (the missing glyph) when the font hasn't one. */
    fun glyph(cp: Int): Int = cmap(cp)

    private fun readCmap(): (Int) -> Int {
        val at = tables["cmap"]?.first ?: return { 0 }
        var best12 = -1
        var best4 = -1
        for (i in 0 until u16(at + 2)) {
            val rec = at + 4 + i * 8
            val platform = u16(rec)
            val encoding = u16(rec + 2)
            val sub = at + u32(rec + 4)
            val format = u16(sub)
            if (format == 12 && (platform == 3 && encoding == 10 || platform == 0)) best12 = sub
            if (format == 4 && (platform == 3 && encoding == 1 || platform == 0)) best4 = sub
        }
        if (best12 >= 0) {
            val sub = best12
            val groups = u32(sub + 12)
            val starts = IntArray(groups) { u32(sub + 16 + it * 12) }
            val ends = IntArray(groups) { u32(sub + 20 + it * 12) }
            val firsts = IntArray(groups) { u32(sub + 24 + it * 12) }
            return { cp ->
                var lo = 0
                var hi = groups - 1
                var found = 0
                while (lo <= hi) {
                    val mid = (lo + hi) ushr 1
                    when {
                        cp < starts[mid] -> hi = mid - 1
                        cp > ends[mid] -> lo = mid + 1
                        else -> { found = firsts[mid] + cp - starts[mid]; break }
                    }
                }
                found
            }
        }
        if (best4 >= 0) {
            val sub = best4
            val segs = u16(sub + 6) / 2
            val ends = sub + 14
            val starts = ends + segs * 2 + 2
            val deltas = starts + segs * 2
            val offsets = deltas + segs * 2
            return { cp ->
                var g = 0
                if (cp <= 0xFFFF) for (s in 0 until segs) {
                    if (cp > u16(ends + s * 2)) continue
                    val start = u16(starts + s * 2)
                    if (cp < start) break
                    val delta = s16(deltas + s * 2)
                    val ro = u16(offsets + s * 2)
                    g = if (ro == 0) (cp + delta) and 0xFFFF else {
                        val gi = u16(offsets + s * 2 + ro + (cp - start) * 2)
                        if (gi == 0) 0 else (gi + delta) and 0xFFFF
                    }
                    break
                }
                g
            }
        }
        return { 0 }
    }

    private fun loca(g: Int): Int {
        val at = table("loca").first
        return if (longLoca) u32(at + g * 4) else u16(at + g * 2) * 2
    }

    /** The font with only [glyphs] (and the glyphs they're built from, and the missing glyph) kept. */
    fun subset(glyphs: Set<Int>): ByteArray {
        val glyf = table("glyf").first
        val keep = HashSet<Int>()
        val todo = ArrayDeque(glyphs + 0)
        while (todo.isNotEmpty()) {
            val g = todo.removeFirst()
            if (g !in 0 until glyphCount || !keep.add(g)) continue
            val start = loca(g)
            if (loca(g + 1) <= start || s16(glyf + start) >= 0) continue
            // A composite glyph: keep the glyphs it's made of.
            var p = glyf + start + 10
            while (true) {
                val flags = u16(p)
                todo += u16(p + 2)
                p += 4 + (if (flags and 0x1 != 0) 4 else 2) + when {
                    flags and 0x8 != 0 -> 2
                    flags and 0x40 != 0 -> 4
                    flags and 0x80 != 0 -> 8
                    else -> 0
                }
                if (flags and 0x20 == 0) break
            }
        }
        val newGlyf = BigEndian()
        val newLoca = BigEndian()
        for (g in 0 until glyphCount) {
            newLoca.u32(newGlyf.size)
            if (g in keep) {
                newGlyf.bytes(data.copyOfRange(glyf + loca(g), glyf + loca(g + 1)))
                while (newGlyf.size % 4 != 0) newGlyf.u8(0)
            }
        }
        newLoca.u32(newGlyf.size)
        val newHead = data.copyOfRange(head, head + table("head").second).also {
            for (k in 8 until 12) it[k] = 0 // checkSumAdjustment
            it[50] = 0; it[51] = 1 // long offsets
        }
        val out = linkedMapOf<String, ByteArray>()
        for (tag in listOf("cvt ", "fpgm", "glyf", "head", "hhea", "hmtx", "loca", "maxp", "prep")) {
            when (tag) {
                "glyf" -> out[tag] = newGlyf.toByteArray()
                "loca" -> out[tag] = newLoca.toByteArray()
                "head" -> out[tag] = newHead
                else -> tables[tag]?.let { (at, len) -> out[tag] = data.copyOfRange(at, at + len) }
            }
        }
        return sfnt(out)
    }

    private fun sfnt(tables: Map<String, ByteArray>): ByteArray {
        val n = tables.size
        var power = 1
        var log = 0
        while (power * 2 <= n) { power *= 2; log++ }
        val file = BigEndian()
        file.u32(0x00010000); file.u16(n); file.u16(power * 16); file.u16(log); file.u16(n * 16 - power * 16)
        var offset = 12 + n * 16
        for ((tag, bytes) in tables) {
            for (c in tag) file.u8(c.code)
            file.u32(checksum(bytes)); file.u32(offset); file.u32(bytes.size)
            offset += (bytes.size + 3) / 4 * 4
        }
        for (bytes in tables.values) {
            file.bytes(bytes)
            while (file.size % 4 != 0) file.u8(0)
        }
        return file.toByteArray()
    }

    private fun checksum(b: ByteArray): Int {
        var sum = 0
        var i = 0
        while (i < b.size) {
            var word = 0
            for (k in 0 until 4) word = (word shl 8) or (if (i + k < b.size) b[i + k].toInt() and 0xff else 0)
            sum += word
            i += 4
        }
        return sum
    }

    private fun u8(i: Int) = data[i].toInt() and 0xff
    private fun u16(i: Int) = (u8(i) shl 8) or u8(i + 1)
    private fun s16(i: Int) = u16(i).toShort().toInt()
    private fun u32(i: Int) = (u16(i) shl 16) or u16(i + 2)
}

private class BigEndian {
    private var buf = ByteArray(4096)
    var size = 0
        private set

    private fun ensure(extra: Int) {
        if (size + extra > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, size + extra))
    }

    fun u8(v: Int) { ensure(1); buf[size++] = v.toByte() }
    fun u16(v: Int) { u8(v ushr 8); u8(v) }
    fun u32(v: Int) { u16(v ushr 16); u16(v) }
    fun bytes(b: ByteArray) { ensure(b.size); b.copyInto(buf, size); size += b.size }
    fun toByteArray() = buf.copyOf(size)
}
