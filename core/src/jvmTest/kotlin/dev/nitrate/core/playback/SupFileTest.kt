package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class SupFileTest {
    /** One PGS segment: "PG", PTS (90 kHz), DTS, type, size, data. */
    private fun segment(ptsMs: Long, type: Int, data: ByteArray): ByteArray {
        val pts = ptsMs * 90
        return byteArrayOf('P'.code.toByte(), 'G'.code.toByte(),
            (pts shr 24).toByte(), (pts shr 16).toByte(), (pts shr 8).toByte(), pts.toByte(), 0, 0, 0, 0,
            type.toByte(), (data.size shr 8).toByte(), data.size.toByte()) + data
    }

    private val pcs = 0x16
    private val end = 0x80

    @Test fun setsRunFromThePresentationSegmentToTheEndWithoutHeaders() {
        val file = segment(1_000, pcs, byteArrayOf(1, 2, 3)) + segment(1_000, 0x15, byteArrayOf(9)) + segment(1_000, end, ByteArray(0)) +
            segment(3_500, pcs, byteArrayOf(4)) + segment(3_500, end, ByteArray(0))
        val parsed = SupFile.parse(file)
        assertEquals(listOf(1_000L, 3_500L), parsed.sets.map { it.startMs })
        val first = parsed.sets[0]
        assertContentEquals(
            byteArrayOf(pcs.toByte(), 0, 3, 1, 2, 3, 0x15, 0, 1, 9, end.toByte(), 0, 0),
            parsed.sections.copyOfRange(first.offset, first.offset + first.length),
        )
        assertEquals(-1, SupFile.indexAt(parsed.sets, 999))
        assertEquals(0, SupFile.indexAt(parsed.sets, 3_499))
        assertEquals(1, SupFile.indexAt(parsed.sets, 10_000))
    }

    @Test fun aDamagedTailIsLeftOut() {
        val good = segment(500, pcs, byteArrayOf(1)) + segment(500, end, ByteArray(0))
        val cut = segment(900, pcs, byteArrayOf(1, 2, 3, 4)).copyOf(15)
        assertEquals(1, SupFile.parse(good + cut).sets.size)
        assertEquals(0, SupFile.parse("not a sup file at all".encodeToByteArray()).sets.size)
    }

    @Test fun aFileArrivingInPiecesGivesTheSameSets() {
        val file = segment(1_000, pcs, byteArrayOf(1, 2, 3)) + segment(1_000, 0x15, byteArrayOf(9)) + segment(1_000, end, ByteArray(0)) +
            segment(0, 0xFF, ByteArray(0)) + segment(3_500, pcs, byteArrayOf(4)) + segment(0, 0xFF, ByteArray(0)) + segment(3_500, end, ByteArray(0))
        val whole = SupFile.Reader().add(file)
        assertEquals(listOf(1_000L, 3_500L), whole.map { it.startMs })
        assertContentEquals(byteArrayOf(pcs.toByte(), 0, 3, 1, 2, 3, 0x15, 0, 1, 9, end.toByte(), 0, 0), whole[0].sections)
        for (size in 1..file.size) {
            val reader = SupFile.Reader()
            val pieces = file.toList().chunked(size).flatMap { reader.add(it.toByteArray()) }
            assertEquals(whole.map { it.startMs to it.sections.toList() }, pieces.map { it.startMs to it.sections.toList() }, "in $size-byte pieces")
        }
    }
}
