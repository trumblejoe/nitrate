package dev.nitrate.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EdidTest {
    /** An EDID as a TV behind a receiver would give it: its name, an HDMI block with latencies, and its sound formats. */
    private fun edid(video: Int = 41, audio: Int = 11, latencies: Boolean = true): ByteArray {
        val b = ByteArray(256)
        byteArrayOf(0, -1, -1, -1, -1, -1, -1, 0).copyInto(b)
        // "GSM": G=7, S=19, M=13.
        val maker = (7 shl 10) or (19 shl 5) or 13
        b[8] = (maker shr 8).toByte(); b[9] = maker.toByte()
        // The name descriptor (0xFC) in the first of the four.
        val d = 54
        b[d + 3] = 0xFC.toByte()
        "LG TV SSCR2\n".forEachIndexed { i, c -> b[d + 5 + i] = c.code.toByte() }
        b[126] = 1
        // The CTA-861 extension: audio block, then the HDMI vendor block.
        val e = 128
        b[e] = 0x02; b[e + 1] = 3
        var i = e + 4
        val sads = listOf(
            listOf((1 shl 3) or 7, 0x7F, 7),        // LPCM, 8 channels
            listOf((10 shl 3) or 7, 0x07, 1),       // E-AC-3 with Atmos (JOC)
            listOf((12 shl 3) or 7, 0x04, 0),       // MAT (TrueHD)
            listOf((11 shl 3) or 7, 0x04, 0),       // DTS-HD
        )
        b[i++] = ((1 shl 5) or (sads.size * 3)).toByte()
        sads.flatten().forEach { b[i++] = it.toByte() }
        val vsdb = listOf(0x03, 0x0C, 0x00, 0x11, 0x00, 0x00, 0x3C, if (latencies) 0x80 else 0x00, video, audio)
        b[i++] = ((3 shl 5) or vsdb.size).toByte()
        vsdb.forEach { b[i++] = it.toByte() }
        b[e + 2] = (i - e).toByte()
        return b
    }

    @Test
    fun readsNameLatenciesAndFormats() {
        val f = Edid.parse(edid())!!
        assertEquals("LG TV SSCR2", f.name)
        assertEquals("GSM", f.maker)
        assertEquals(80, f.videoLatencyMs)
        assertEquals(20, f.audioLatencyMs)
        assertEquals(listOf("eac3", "eac3joc", "truehd", "dtshd"), f.formats)
        assertEquals(8, f.pcmChannels)
        // Behind another device: the TV's first input, then that device's first.
        assertEquals("1.1.0.0", f.address)
        // The picture takes 60 ms longer than the sound: start the sound 60 ms later.
        assertEquals(60, f.suggestedDelayMs)
        assertTrue(f.describe().startsWith("LG TV SSCR2 · picture 80 ms, sound 20 ms · Dolby Digital Plus, Dolby Digital Plus with Atmos"), f.describe())
    }

    @Test
    fun noLatenciesNoSuggestionAndNotAnEdidIsNothing() {
        assertNull(Edid.parse(edid(latencies = false))!!.suggestedDelayMs)
        // 255: no such output; within 15 ms: in sync already.
        assertNull(Edid.parse(edid(audio = 255))!!.suggestedDelayMs)
        assertNull(Edid.parse(edid(video = 11, audio = 9))!!.suggestedDelayMs)
        assertNull(Edid.parse(ByteArray(128)))
        assertNull(Edid.parse("not an edid".encodeToByteArray()))
    }

    @Test
    fun hexTextAsSomeBoxesWriteIt() {
        val hex = edid().joinToString("") { ((it.toInt() and 0xFF) + 0x100).toString(16).substring(1) }.chunked(32).joinToString("\n")
        assertEquals("LG TV SSCR2", Edid.parse(Edid.fromHex(hex)!!)!!.name)
        assertNull(Edid.fromHex("zz"))
    }

    @Test
    fun theReportIsAStartingPointUntilThePhoneMeasures() {
        val output = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)
        val device = AvSync.deviceKey(output.key, tunneled = false)
        val offer = ReceiverFixes.reportedOffer(PlaybackSettings(), device, output.label, Edid.parse(edid()))!!
        assertEquals("🔌", offer.mark)
        assertEquals("LG TV SSCR2 reports picture 80 ms, sound 20 ms: audio sync +60 ms", offer.headline)
        val taken = ReceiverFixes.take(PlaybackSettings(), offer)
        // Every way out and picture gets it.
        assertEquals(60, AvSync.delayFor(taken, device, "dts", "60", "hdr10"))
        assertNull(ReceiverFixes.reportedOffer(taken, device, output.label, Edid.parse(edid())))
        // Never shared on as a measurement; the phone's own check replaces it.
        assertNull(DeviceSummary.build("TV", "AFTKRT", "Nitrate", 0, caps(), taken, null, emptyList(), output = output).delays)
        val measured = AvSync.saved(taken, device, output.label, mapOf("pcm2" to -30), emptyMap())
        assertEquals(-30, AvSync.delayFor(measured, device, "pcm2"))
    }
}
