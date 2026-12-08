package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.assertFalse
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
        return sealed(b)
    }

    /** Each block's last byte set so the block adds up to 0, as a real EDID's does. */
    private fun sealed(b: ByteArray): ByteArray {
        for (base in b.indices step 128) {
            val sum = (base until base + 127).sumOf { b[it].toInt() and 0xFF }
            b[base + 127] = ((256 - sum % 256) % 256).toByte()
        }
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
        assertTrue(f.describe().startsWith("LG TV SSCR2 · picture 80 ms, audio 20 ms · Dolby Digital Plus, Dolby Digital Plus with Atmos"), f.describe())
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
    fun aBlockThatDoesntAddUpIsSkipped() {
        // A damaged extension: the name still reads, but no latency or format is made up from it.
        val damaged = edid().also { it[128 + 10] = (it[128 + 10] + 1).toByte() }
        val f = Edid.parse(damaged)!!
        assertEquals("LG TV SSCR2", f.name)
        assertNull(f.videoLatencyMs)
        assertTrue(f.formats.isEmpty())
        // A damaged base block: nothing at all.
        assertNull(Edid.parse(edid().also { it[20] = (it[20] + 1).toByte() }))
    }

    /** HDMI 2.1: the base block says one extension for older devices; the override block says how many there really are. */
    @Test
    fun theOverrideBlockCountsTheRealExtensions() {
        val b = ByteArray(384)
        edid().copyInto(b, 0, 0, 128)
        // Block 1: the override block (extended tag 0x78, count 2) and nothing else.
        b[128] = 0x02; b[129] = 3
        b[132] = ((7 shl 5) or 2).toByte(); b[133] = 0x78; b[134] = 2
        b[130] = 7
        // Block 2: the audio block (Dolby TrueHD only).
        b[256] = 0x02; b[257] = 3
        b[260] = ((1 shl 5) or 3).toByte(); b[261] = ((12 shl 3) or 7).toByte(); b[262] = 0x04; b[263] = 0
        b[258] = 8
        sealed(b)
        assertEquals(2, Edid.eeodbCount(b))
        assertEquals(listOf("truehd"), Edid.parse(b)!!.formats)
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
        assertEquals("LG TV SSCR2 reports picture 80 ms, audio 20 ms: audio sync +60 ms", offer.headline)
        val taken = ReceiverFixes.take(PlaybackSettings(), offer)
        // Every way out and picture gets it.
        assertEquals(60, AvSync.delayFor(taken, device, "dts", "60", "hdr10"))
        assertNull(ReceiverFixes.reportedOffer(taken, device, output.label, Edid.parse(edid())))
        // Not the phone's own timing; the phone's own check replaces it.
        assertFalse(taken.measuredSync.getValue(device).byPhone)
        val measured = AvSync.saved(taken, device, output.label, mapOf("pcm2" to -30), emptyMap())
        assertEquals(-30, AvSync.delayFor(measured, device, "pcm2"))
        assertTrue(measured.measuredSync.getValue(device).byPhone)
    }

    @Test
    fun theHdmiReportGoesIntoTheSummaryWithTheOutput() {
        val output = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)
        val report = EdidFacts("DENON-AVR", "DON", 80, 20, listOf("dts"), 8, "2.3.0.0")
        val summary = DeviceSummary.build("TV", "AFTKRT", "Nitrate", 0, caps(), PlaybackSettings(), null, emptyList(), output = output, reported = report)
        assertEquals(report, summary.output!!.reported)
    }

    private fun real(name: String) = Edid.parse(Edid.fromHex(javaClass.getResource("/edid/$name")!!.readText())!!)!!

    /** Real EDIDs (linuxhw/EDID, CC BY 4.0), checked against what edid-decode reads from them. */
    @Test
    fun realReceiversTvsAndASoundbar() {
        val avr = real("denon-avrhd.hex")
        assertEquals("DENON-AVRHD", avr.name)
        assertEquals("DON", avr.maker)
        assertEquals(setOf("dts", "ac3", "dtshd", "eac3", "eac3joc", "truehd"), avr.formats.toSet())
        assertEquals(8, avr.pcmChannels)
        assertTrue(avr.dtsX)
        assertTrue(avr.truehdAtmos)
        assertEquals("4.2.0.0", avr.address)
        // Like most real receivers, it gives no lip-sync latencies: nothing is suggested.
        assertNull(avr.videoLatencyMs)
        assertNull(avr.suggestedDelayMs)

        assertEquals(setOf("dts", "ac3", "dtshd", "eac3", "eac3joc", "truehd"), real("denon-avr.hex").formats.toSet())
        assertEquals("2.3.0.0", real("denon-avr.hex").address)

        val lg = real("lg-tv-sscr2-atmos.hex")
        assertEquals("LG TV SSCR2", lg.name)
        assertEquals(setOf("ac3", "dts", "dtshd", "eac3", "eac3joc", "truehd"), lg.formats.toSet())
        assertTrue(lg.dtsX && lg.truehdAtmos)

        // A newer LG TV straight into the box: stereo PCM only, on its first input.
        val lg2024 = real("lg-tv-2024.hex")
        assertTrue(lg2024.formats.isEmpty())
        assertEquals(2, lg2024.pcmChannels)
        assertEquals("1.0.0.0", lg2024.address)

        // A soundbar: its name padded with spaces, stereo PCM, behind the TV's second input.
        val bar = real("yamaha-yas-207.hex")
        assertEquals("YAS-207", bar.name)
        assertEquals(2, bar.pcmChannels)
        assertEquals("2.1.0.0", bar.address)
    }

    @Test
    fun whatTheReceiverListsAgainstWhatTheBoxSends() {
        val avr = real("denon-avr.hex")
        // The box sends only Dolby Digital and DTS untouched (a Fire TV on "Dolby Digital Plus" off, say).
        val box = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8, claims = listOf("ac3", "dts"))
        val notes = avr.disagreements(box)
        assertEquals(1, notes.size)
        assertTrue(notes[0].startsWith("DENON-AVR lists Dolby Digital Plus, Dolby Digital Plus with Atmos, DTS-HD and DTS:X, Dolby TrueHD with Atmos, but this box does not send them untouched"), notes[0])
        // The box claims more than a stereo soundbar lists.
        val bar = real("yamaha-yas-207.hex").disagreements(SoundOutput(OutputKind.HDMI, "YAS-207", 2, claims = listOf("ac3")))
        assertTrue(bar.single().startsWith("This box says it can send Dolby Digital untouched, but YAS-207 does not list it"), bar.single())
        // In agreement, or over ARC (the EDID is the TV's then): nothing to say.
        assertTrue(avr.disagreements(box.copy(claims = listOf("ac3", "eac3", "eac3joc", "dts", "dtshd", "truehd"))).isEmpty())
        assertTrue(avr.disagreements(box.copy(kind = OutputKind.HDMI_ARC)).isEmpty())
    }

    /** On a computer the receiver read over HDMI stands for the sound output; a plain stereo screen doesn't. */
    @Test
    fun aReceiverReadOverHdmiIsTheComputersSoundOutput() {
        val avr = real("denon-avr.hex").asOutput()!!
        assertEquals("HDMI:DENON-AVR", avr.key)
        assertEquals(8, avr.maxChannels)
        assertNull(real("lg-tv-2024.hex").asOutput())
        // Its summary then carries the receiver and its report, as a TV box's would.
        val summary = DeviceSummary.build("PC", "PC (Windows, mpv)", "Nitrate", 0, caps(), PlaybackSettings(receiverModels = mapOf(avr.key to "AVR-S540BT")), null, emptyList(), output = avr, reported = real("denon-avr.hex"))
        assertEquals("DENON-AVR", summary.output!!.name)
        assertEquals("AVR-S540BT", summary.output!!.model)
        assertEquals("DENON-AVR", summary.output!!.reported!!.name)
    }

    /**
     * Every real EDID in the test set (58 receivers, soundbars and TVs from linuxhw/EDID) read as
     * edid-decode read it: name, sound formats, PCM channels, DTS:X, TrueHD with Atmos, HDMI address,
     * lip-sync latencies (`expected.json`, made by tools/edid-fixtures.py).
     */
    @Test
    fun everyRealEdidReadsAsEdidDecodeReadsIt() {
        val expected = kotlinx.serialization.json.Json.parseToJsonElement(javaClass.getResource("/edid/expected.json")!!.readText()).jsonObject
        assertTrue(expected.size >= 50, "the test set is there")
        val wrong = expected.mapNotNull { (file, e) ->
            val want = e.jsonObject
            fun str(k: String) = want[k]!!.jsonPrimitive.content
            fun int(k: String) = want[k]!!.jsonPrimitive.intOrNull
            fun bool(k: String) = want[k]!!.jsonPrimitive.boolean
            val f = real(file)
            val diffs = listOfNotNull(
                "name ${f.name} ≠ ${str("name")}".takeIf { f.name != str("name") },
                "formats ${f.formats.sorted()} ≠ ${want["formats"]!!.jsonArray.map { it.jsonPrimitive.content }}".takeIf { f.formats.sorted() != want["formats"]!!.jsonArray.map { it.jsonPrimitive.content } },
                "PCM ${f.pcmChannels} ≠ ${int("pcmChannels")}".takeIf { f.pcmChannels != int("pcmChannels") },
                "DTS:X ${f.dtsX}".takeIf { f.dtsX != bool("dtsX") },
                "TrueHD Atmos ${f.truehdAtmos}".takeIf { f.truehdAtmos != bool("truehdAtmos") },
                "address ${f.address} ≠ ${str("address")}".takeIf { f.address != str("address") },
                "latency ${f.videoLatencyMs}/${f.audioLatencyMs} ≠ ${int("videoLatencyMs")}/${int("audioLatencyMs")}".takeIf { f.videoLatencyMs != int("videoLatencyMs") || f.audioLatencyMs != int("audioLatencyMs") },
                "interlaced ${f.interlacedVideoLatencyMs}/${f.interlacedAudioLatencyMs}".takeIf { f.interlacedVideoLatencyMs != int("interlacedVideoLatencyMs") || f.interlacedAudioLatencyMs != int("interlacedAudioLatencyMs") },
                "speakers ${f.speakers} ≠ ${want["speakers"]!!.jsonArray.map { it.jsonPrimitive.content }}".takeIf { f.speakers.toSet() != want["speakers"]!!.jsonArray.map { it.jsonPrimitive.content }.toSet() },
                "HDR ${f.hdr} ≠ ${want["hdr"]!!.jsonArray.map { it.jsonPrimitive.content }}".takeIf { f.hdr != want["hdr"]!!.jsonArray.map { it.jsonPrimitive.content } },
                "HDR nits ${f.hdrMaxNits} ≠ ${int("hdrMaxNits")}".takeIf { f.hdrMaxNits != int("hdrMaxNits") },
                "RGB range ${f.rgbRangeSelectable}".takeIf { f.rgbRangeSelectable != bool("rgbRangeSelectable") },
            )
            diffs.takeIf { it.isNotEmpty() }?.let { "$file: ${it.joinToString("; ")}" }
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    @Test
    fun speakersFromTheReceiverAreOfferedWhenNeverSet() {
        val onkyo = real("onkyo-av-receiver-onk1457-2021.hex")
        assertEquals(SpeakerLayout.SEVEN_ONE, onkyo.speakerLayout)
        assertEquals(2, onkyo.heightSpeakers)
        val output = SoundOutput(OutputKind.HDMI, onkyo.name, 8)
        val offer = ReceiverFixes.speakerOffer(PlaybackSettings(), output, onkyo)!!
        assertTrue(offer.headline.endsWith("lists 7.1 speakers and 2 heights"), offer.headline)
        val set = ReceiverFixes.take(PlaybackSettings(), offer)
        assertEquals(SpeakerLayout.SEVEN_ONE, set.speakerLayouts[output.key])
        // Set already, over ARC (the TV's EDID), or a stereo soundbar: nothing offered.
        assertNull(ReceiverFixes.speakerOffer(set, output, onkyo))
        assertNull(ReceiverFixes.speakerOffer(PlaybackSettings(), output.copy(kind = OutputKind.HDMI_ARC), onkyo))
        assertNull(ReceiverFixes.speakerOffer(PlaybackSettings(), SoundOutput(OutputKind.HDMI, "YAS-207", 2), real("yamaha-yas-207.hex")))
    }

    @Test
    fun theTvsHdrAgainstWhatAndroidReports() {
        val lg = real("lg-tv-sscr2-atmos.hex")
        assertEquals(listOf("HDR10", "HLG", "DOVI"), lg.hdr)
        // A Fire TV that reports only HDR10 on a Dolby Vision TV.
        val notes = lg.hdrNotes(setOf("HDR10"))
        assertTrue(notes.single().startsWith("LG TV SSCR2 lists HLG, Dolby Vision, but Android does not report them"), notes.single())
        assertTrue(lg.hdrNotes(setOf("HDR10", "HLG", "DOVI")).isEmpty())
        // Android reporting what the device doesn't list points at what's in between.
        assertTrue(real("denon-avrhd.hex").hdrNotes(setOf("HDR10", "HLG", "DOVI")).single().startsWith("Android reports Dolby Vision, but DENON-AVRHD does not list it"))
        assertEquals(1015, real("marantz-avr-mji0059-2022.hex").hdrMaxNits)
    }

    @Test
    fun interlacedLatenciesGiveTheirOwnDelay() {
        // Progressive 80/20 ms; interlaced 120/20 ms: 1080i needs 40 ms more than progressive.
        val f = Edid.parse(withInterlaced(video = 61, audio = 11))!!
        assertEquals(120, f.interlacedVideoLatencyMs)
        assertEquals(20, f.interlacedAudioLatencyMs)
        assertEquals(40, f.interlacedExtraMs)
        val output = SoundOutput(OutputKind.HDMI, "DENON-AVR", 8)
        val device = AvSync.deviceKey(output.key, tunneled = false)
        val taken = ReceiverFixes.take(PlaybackSettings(), ReceiverFixes.reportedOffer(PlaybackSettings(), device, output.label, f)!!)
        assertEquals(60, AvSync.delayFor(taken, device, "pcm2"))
        assertEquals(100, AvSync.delayFor(taken, device, "pcm2", interlaced = true))
        assertEquals("1080i", AvSync.pictureLabel(AvSync.INTERLACED))
    }

    /** [edid] with the HDMI block carrying interlaced latencies too. */
    private fun withInterlaced(video: Int, audio: Int): ByteArray {
        val b = edid()
        val e = 128
        // The audio block is 1 + 12 bytes from e + 4; the HDMI block follows it.
        val h = e + 4 + 13
        val payload = listOf(0x03, 0x0C, 0x00, 0x11, 0x00, 0x00, 0x3C, 0xC0, 41, 11, video, audio)
        b[h] = ((3 shl 5) or payload.size).toByte()
        payload.forEachIndexed { i, v -> b[h + 1 + i] = v.toByte() }
        b[e + 2] = (h + 1 + payload.size - e).toByte()
        return sealed(b)
    }

    @Test
    fun aWrongBlackLevelSaysWhatToSet() {
        val seen = mapOf("look_blacklevel" to SeenClip(Answer.NO, TvCheck.BLACK_LEVEL, "Black level", 1))
        val advice = TvCheck.advice(seen, caps(), PlaybackSettings(), rgbRangeSelectable = false).single()
        assertTrue(advice.text.startsWith("The black level looked wrong"), advice.text)
        assertTrue(advice.text.endsWith("set both by hand."))
        // Not a sound check: no receiver advice from it.
        assertTrue(TvCheck.advice(seen, caps(), PlaybackSettings()).none { "receiver" in it.text })
        assertTrue(TvCheck.advice(mapOf("look_blacklevel" to SeenClip(Answer.YES, TvCheck.BLACK_LEVEL, "Black level", 1)), caps(), PlaybackSettings()).isEmpty())
    }
}
