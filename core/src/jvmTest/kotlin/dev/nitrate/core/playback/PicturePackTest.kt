package dev.nitrate.core.playback

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PicturePackTest {
    /** A pack written the way the Companion writes it (PicturePack.ToBytes). */
    private fun pack(codec: String, init: ByteArray, vararg subtitles: Triple<Long, Long, ByteArray>): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply {
            write("NSUB".encodeToByteArray())
            writeByte(1)
            writeByte(codec.length)
            write(codec.encodeToByteArray())
            writeInt(init.size)
            write(init)
            writeInt(subtitles.size)
            subtitles.forEach { (start, duration, data) ->
                writeLong(start)
                writeLong(duration)
                writeInt(data.size)
                write(data)
            }
        }
        return bytes.toByteArray()
    }

    @Test fun readsTheCompanionsPack() {
        val bytes = pack("dvdsub", byteArrayOf(7, 7), Triple(1_500L, -1L, byteArrayOf(1)), Triple(4_000L, 900L, byteArrayOf(2, 3)))
        val p = PicturePack.parse(bytes)!!
        assertEquals("dvdsub", p.codec)
        assertContentEquals(byteArrayOf(7, 7), p.init)
        val sets = p.parsed.sets
        assertEquals(listOf(1_500L, 4_000L), sets.map { it.startMs })
        assertEquals(listOf(null, 900L), sets.map { it.durationMs })
        assertContentEquals(byteArrayOf(2, 3), p.parsed.sections.copyOfRange(sets[1].offset, sets[1].offset + sets[1].length))
    }

    @Test fun aSubtitleWithADurationGoesAwayWhenItEnds() {
        val sets = PicturePack.parse(pack("dvdsub", ByteArray(0), Triple(1_000L, 2_000L, byteArrayOf(1)), Triple(10_000L, -1L, byteArrayOf(2))))!!.parsed.sets
        assertEquals(-1, SupFile.showingAt(sets, 500))
        assertEquals(0, SupFile.showingAt(sets, 2_999))
        assertEquals(-1, SupFile.showingAt(sets, 3_000))
        // No duration: until the next one.
        assertEquals(1, SupFile.showingAt(sets, 60_000))
    }

    @Test fun notAPack() {
        assertNull(PicturePack.parse("PG".encodeToByteArray()))
        assertNull(PicturePack.parse(ByteArray(0)))
    }

    @Test fun aDamagedTailIsLeftOut() {
        val bytes = pack("dvbsub", ByteArray(4), Triple(0L, -1L, byteArrayOf(1, 2, 3)), Triple(5_000L, -1L, byteArrayOf(4, 5, 6)))
        assertEquals(1, PicturePack.parse(bytes.copyOf(bytes.size - 2))!!.parsed.sets.size)
    }
}
