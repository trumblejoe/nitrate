package dev.nitrate.core.playback

import dev.nitrate.core.words.Words

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.english
import dev.nitrate.core.remote.RemoteSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class AvSyncTest {
    private val ms = 1_000_000L

    /** The TV showing the clip: a flash lasting two frames every period from [firstMs]; [soundLateMs] later, the beep. */
    private fun recording(
        soundLateMs: Long,
        firstMs: Long = 1_700,
        fps: Double = 30.0,
        exposureMs: Double = 12.0,
        flashMs: Long = 83,
        beepMs: Long = 60,
        lengthMs: Long = 32_000,
        seed: Int = 1,
    ): Pair<List<LightSample>, List<ToneSample>> {
        val r = Random(seed)
        val flashes = generateSequence(firstMs) { it + AvSync.PERIOD_MS }.takeWhile { it < lengthMs - 500 }.toList()
        val frame = 1000.0 / fps
        val light = generateSequence(0.0) { it + frame }.takeWhile { it < lengthMs }.map { start ->
            val end = start + exposureMs
            // How much of the exposure the flash lit.
            val lit = flashes.sumOf { f -> (minOf(end, (f + flashMs).toDouble()) - maxOf(start, f.toDouble())).coerceAtLeast(0.0) } / exposureMs
            LightSample((start * ms).toLong(), (exposureMs * ms).toLong(), (18 + 200 * lit + r.nextDouble(-3.0, 3.0)).toFloat())
        }.toList()
        val tone = generateSequence(0L) { it + 2_500_000 }.takeWhile { it < lengthMs * ms }.map { t ->
            val on = flashes.any { f -> val b = (f + soundLateMs) * ms; t >= b && t < b + beepMs * ms }
            ToneSample(t, (if (on) 50f else 1f) * (1 + r.nextFloat() * 0.6f))
        }.toList()
        return light to tone
    }

    @Test fun measuresTheSoundLateOrEarly() {
        for (late in listOf(0L, 45L, 120L, -60L)) {
            val (light, tone) = recording(late, seed = late.toInt() + 7)
            val m = AvSync.measure(light, tone)
            assertNotNull("late $late", m)
            assertTrue("late $late measured ${m!!.soundLateMs}", abs(m.soundLateMs - late) <= 12)
            assertTrue(m.pairs >= 14)
        }
    }

    /** A sound 120 ms late is put right with −120 ms (Audio sync's positive is later). */
    @Test fun correctionIsTheOppositeToTheNearestFiveMs() {
        assertEquals(-120, AvMeasure(118, 15, 4).correctionMs)
        assertEquals(60, AvMeasure(-62, 15, 4).correctionMs)
        assertEquals(0, AvMeasure(2, 15, 4).correctionMs)
    }

    @Test fun noFlashesOrNoBeepsIsNoAnswer() {
        val (light, tone) = recording(40)
        val dark = light.map { it.copy(luma = 20f) }
        assertNull(AvSync.measure(dark, tone))
        assertEquals("Could not see the flashes: point the camera at the screen", AvSync.whyNot(dark, tone).english())
        val silent = tone.map { it.copy(level = 1f) }
        assertNull(AvSync.measure(light, silent))
        assertEquals("Could not hear the beeps: turn the volume up", AvSync.whyNot(light, silent).english())
    }

    @Test fun disagreeingTimingsAreNoAnswer() {
        val (light, _) = recording(0)
        val flashes = AvSync.flashes(light)
        // Beeps scattered round their flashes by up to ±200 ms.
        val r = Random(3)
        val tone = generateSequence(0L) { it + 2_500_000 }.takeWhile { it < 32_000 * ms }.map { t ->
            val on = flashes.withIndex().any { (i, f) -> val b = f + (if (i % 2 == 0) 200 else -150) * ms + r.nextLong(0, 30) * ms; t >= b && t < b + 60 * ms }
            ToneSample(t, if (on) 40f else 1f)
        }.toList()
        assertNull(AvSync.measure(light, tone))
    }

    @Test fun savedPerSoundOutputAndAddedToTheUsersOwn() {
        val receiver = AvSync.deviceKey("HDMI:DENON-AVR", tunneled = false)
        val headphones = AvSync.deviceKey("BLUETOOTH:Buds", tunneled = false)
        var s = PlaybackSettings(audioDelayMs = 25)
        s = AvSync.saved(s, receiver, Words.plain("DENON-AVR (HDMI)"), mapOf("dts" to -60, "pcm2" to 0), mapOf("60" to 20, "dovi" to -40))
        assertEquals(MeasuredSync(Words.plain("DENON-AVR (HDMI)"), mapOf("dts" to -60), mapOf("60" to 20, "dovi" to -40)), s.measuredSync[receiver])
        assertEquals(-35, AvSync.delayFor(s, receiver, "dts"))
        assertEquals(-15, AvSync.delayFor(s, receiver, "dts", rate = "60"))
        assertEquals(-75, AvSync.delayFor(s, receiver, "dts", rate = "24", range = "dovi"))
        // A way out never timed (DTS-HD MA) adds nothing.
        assertEquals(25, AvSync.delayFor(s, receiver, "dtshd"))
        // The receiver's corrections never land on other outputs, or on tunneled playback through it.
        assertEquals(25, AvSync.delayFor(s, headphones, "pcm2"))
        assertEquals(25, AvSync.delayFor(s, AvSync.deviceKey("HDMI:DENON-AVR", tunneled = true), "dts"))
        // Each output keeps its own; nothing to correct removes the output's entry.
        s = AvSync.saved(s, headphones, Words.plain("Buds (Bluetooth)"), mapOf("pcm2" to -180), emptyMap())
        assertEquals(setOf(receiver, headphones), s.measuredSync.keys)
        s = AvSync.saved(s, headphones, Words.plain("Buds (Bluetooth)"), mapOf("pcm2" to 0), emptyMap())
        assertEquals(setOf(receiver), s.measuredSync.keys)
        assertEquals("DTS untouched −60 ms · 60 Hz +20 ms · Dolby Vision −40 ms", s.measuredSync.getValue(receiver).let { AvSync.summary(it.sound, it.picture)?.english() })
        assertEquals("DENON-AVR (HDMI) · tunnelled", AvSync.deviceLabel(Words.plain("DENON-AVR (HDMI)"), tunneled = true).english())
        assertEquals("Decoded here · 5.1", AvSync.outputLabel(AvSync.pcm(6)).english())
        assertEquals("24", AvSync.rateKey(23.976f))
        assertEquals("50", AvSync.rateKey(50f))
        assertEquals("60", AvSync.rateKey(59.94f))
    }

    /** Which picture correction a play uses: profile 7's and HDR10+'s own when measured; HLG falls back to HDR10's. */
    @Test fun pictureCorrectionForAPlay() {
        val m = MeasuredSync(picture = mapOf("dovi7" to -60, "hdr10plus" to -20, "hdr10" to -10))
        assertEquals("dovi7", AvSync.rangeFor("dovi", profile7 = true, hdr10Plus = false, measured = m))
        assertEquals("hdr10", AvSync.rangeFor("hdr10", profile7 = true, hdr10Plus = false, measured = MeasuredSync()))
        assertEquals("hdr10plus", AvSync.rangeFor("hdr10", profile7 = false, hdr10Plus = true, measured = m))
        assertEquals("hdr10", AvSync.rangeFor("hlg", profile7 = false, hdr10Plus = false, measured = m))
        assertEquals("hlg", AvSync.rangeFor("hlg", profile7 = false, hdr10Plus = false, measured = m.copy(picture = m.picture + ("hlg" to -30))))
        assertNull(AvSync.rangeFor(null, profile7 = false, hdr10Plus = false, measured = m))
    }

    /**
     * The split: stereo PCM at 24 Hz is the reference; 5.1 PCM and DTS are sound ways; 60 Hz is the
     * picture at that rate less the stereo way; Dolby Vision less the stereo way (at 24 Hz).
     */
    @Test fun correctionsSplitSoundFromPicture() {
        fun r(format: String, output: String, late: Int, rate: String = "24") = AvSync.Result(format, output, AvMeasure(late, 15, 4), rate = rate)
        val c = AvSync.corrections(listOf(
            r("pcm", "pcm2", 40),
            r("pcm6", "pcm6", 60),
            r("dts", "dts", 120),
            r("picture:60", "pcm2", 20, rate = "60"),
            r("picture:dovi", "pcm2", 90),
            AvSync.Result("truehd", "truehd", null, dev.nitrate.core.words.words("avsync_no_beeps"), "24"),
        ))
        assertEquals(mapOf("pcm2" to -40, "pcm6" to -60, "dts" to -120), c.sound)
        assertEquals(mapOf("60" to 20, "dovi" to -50), c.picture)
        // Profile 7 has its own picture correction, used for profile 7 plays only.
        val with7 = AvSync.corrections(listOf(r("pcm", "pcm2", 40), r("picture:dovi7", "pcm2", 105)))
        assertEquals(mapOf("dovi7" to -65), with7.picture)
        assertEquals("dovi7", AvSync.rangeOf("picture:dovi7"))
        assertEquals("Dolby Vision 7", AvSync.pictureLabel("dovi7").english())
        // HDR10+ has its own too.
        val with10p = AvSync.corrections(listOf(r("pcm", "pcm2", 40), r("picture:hdr10plus", "pcm2", 70)))
        assertEquals(mapOf("hdr10plus" to -30), with10p.picture)
        assertEquals("HDR10+", AvSync.pictureLabel("hdr10plus").english())
    }

    /** 4K is timed on its own, and comes off profile 7's 4K clip, so a 4K Dolby Vision 7 play adds each once. */
    @Test fun fourKIsItsOwnPictureCorrection() {
        fun r(format: String, output: String, late: Int) = AvSync.Result(format, output, AvMeasure(late, 15, 4), rate = "24")
        val c = AvSync.corrections(listOf(r("pcm", "pcm2", 40), r("picture:2160", "pcm2", 70), r("picture:dovi7", "pcm2", 105), r("picture:hdr10", "pcm2", 60)))
        assertEquals(mapOf("2160" to -30, "dovi7" to -35, "hdr10" to -20), c.picture)
        assertEquals("4K", AvSync.pictureLabel("2160").english())
        assertEquals("2160", AvSync.sizeKey(2160))
        assertNull(AvSync.sizeKey(1080))
        // A 4K profile 7 play: the stereo way, 4K and profile 7, once each.
        val s = AvSync.saved(PlaybackSettings(), "HDMI:AVR", Words.plain("AVR (HDMI)"), c.sound, c.picture)
        assertEquals(-40 - 30 - 35, AvSync.delayFor(s, "HDMI:AVR", "pcm2", "24", "dovi7", "2160"))
        // A 1080p HDR10 play: no 4K part.
        assertEquals(-40 - 20, AvSync.delayFor(s, "HDMI:AVR", "pcm2", "24", "hdr10", AvSync.sizeKey(1080)))
    }

    /** The 4K clip times even though its rate (24) was timed already; a second run of it would be skipped. */
    @Test fun fourKClipIsntSkippedForItsRate() = kotlinx.coroutines.test.runTest {
        val played = mutableListOf<String>()
        val results = AvSync.run(
            formats = listOf("picture:2160", "pcm"),
            play = { played += it },
            playing = { _, _ -> AvSync.Playing("pcm2", "24") },
            stop = {},
            record = { kotlinx.coroutines.delay(AvSync.SETTLE_MS + 1); recording(0, seed = played.size) },
        )
        assertEquals(listOf("pcm", "picture:2160", "again:pcm"), results.map { it.format })
        assertEquals("2160", results[1].size)
    }

    @Test fun untimedFormatsAreThoseTheTvSendsAndTheLibraryHolds() {
        val tv = AvSync.untimedOf(setOf(DeviceCapabilities.DTS_HD, DeviceCapabilities.ATMOS_EAC3))
        assertEquals(listOf("dtshd", "eac3joc"), tv)
        val library = listOf(SoundFile("dts", "a", "DTS-HD MA", 6), SoundFile("eac3", "b", "Dolby Digital Plus", 6))
        assertEquals(listOf("dtshd"), AvSync.untimedInLibrary(tv, library))
        assertEquals(tv, AvSync.untimedInLibrary(tv, null))
    }

    /** Decoded first; a second format the TV decodes too is stopped and skipped; each output timed once. */
    @Test fun runTimesEachWayAndPictureOnce() = kotlinx.coroutines.test.runTest {
        // A format the TV decodes to a way already timed is skipped; a rate clip the TV didn't switch
        // for (still 24 Hz) too; HDR always times.
        val played = mutableListOf<String>()
        var stops = 0
        val outputs = mapOf("pcm" to "pcm2", "dts" to "dts", "truehd" to "pcm2", "picture:60" to "pcm2", "picture:hdr10" to "pcm2")
        val results = AvSync.run(
            formats = listOf("picture:hdr10", "truehd", "dts", "picture:60", "pcm"),
            play = { played += it },
            playing = { f, _ -> AvSync.Playing(outputs.getValue(f), "24") },
            stop = { stops++ },
            record = { kotlinx.coroutines.delay(AvSync.SETTLE_MS + 1); recording(if (played.last() == "dts") 80 else 0, seed = played.size) },
        )
        // Stereo again at the end, to check the run against itself.
        assertEquals(listOf("pcm", "dts", "truehd", "picture:60", "picture:hdr10", "pcm"), played)
        assertEquals(2, stops)
        assertEquals(listOf("pcm", "dts", "picture:hdr10", "again:pcm"), results.map { it.format })
        assertEquals("hdr10", results[2].range)
        assertTrue(kotlin.math.abs(results[0].correction!!) < 15)
        assertTrue(results[1].correction!! in -90..-70)
        assertTrue(AvSync.consistency(results).reliable)
        // The repeat never counts as a sound way of its own.
        assertEquals(setOf("pcm2", "dts"), AvSync.corrections(results).sound.keys)
    }

    /** The run is trusted only when the first sound clip and its repeat at the end agree within 30 ms. */
    @Test fun consistencyCheck() {
        fun r(format: String, late: Int?) = AvSync.Result(format, "pcm2", late?.let { AvMeasure(it, 15, 4) }, rate = "24")
        assertTrue(AvSync.consistency(listOf(r("pcm", 40), r("dts", 120), r("again:pcm", 55))).reliable)
        val apart = AvSync.consistency(listOf(r("pcm", -35), r("pcm6", -165), r("again:pcm", 150)))
        assertEquals(185, apart.gapMs)
        assertTrue(!apart.reliable)
        // A repeat that couldn't be timed, or none at all, isn't trusted either.
        assertTrue(!AvSync.consistency(listOf(r("pcm", 40), r("again:pcm", null))).reliable)
        assertTrue(!AvSync.consistency(listOf(r("pcm", 40))).reliable)
    }

    /** The speaker walk: the first beep in every speaker, then one at a time; [levels] each speaker's beep. */
    private fun walk(levels: List<Float>, firstMs: Long = 1_700, lengthMs: Long = 32_000): Pair<List<LightSample>, List<ToneSample>> {
        val (light, _) = recording(0, firstMs = firstMs, lengthMs = lengthMs)
        val flashes = generateSequence(firstMs) { it + AvSync.PERIOD_MS }.takeWhile { it < lengthMs - 500 }.toList()
        val tone = generateSequence(0L) { it + 2_500_000 }.takeWhile { it < lengthMs * ms }.map { t ->
            val k = flashes.indexOfFirst { f -> t >= f * ms && t < (f + 60) * ms }
            val level = when {
                k < 0 -> 1f
                k == 0 -> 80f
                else -> levels[(k - 1) % levels.size]
            }
            ToneSample(t, level, 0.02f)
        }.toList()
        return light to tone
    }

    /** Room quiet throughout, or (with [soundFromMs]) sound without beeps from then on. */
    private fun quiet(soundFromMs: Long? = null, lengthMs: Long = 32_000): List<ToneSample> {
        val r = Random(3)
        return generateSequence(0L) { it + 2_500_000 }.takeWhile { it < lengthMs * ms }.map { t ->
            val loud = soundFromMs != null && t >= soundFromMs * ms
            ToneSample(t, 1f + r.nextFloat(), if (loud) 0.05f + r.nextFloat() * 0.02f else 0.001f + r.nextFloat() * 0.0005f)
        }.toList()
    }

    @Test fun silenceAndNoiseToldApart() {
        val (light, _) = recording(0)
        assertEquals(AvSync.HEARD_NOTHING, AvSync.whyNot(light, quiet()))
        assertEquals(AvSync.HEARD_NOISE, AvSync.whyNot(light, quiet(soundFromMs = 4_000)))
        assertTrue(AvSync.heardSound(quiet(soundFromMs = 4_000)))
        assertTrue(!AvSync.heardSound(quiet()))
    }

    @Test fun speakerWalkFindsAMissingAndAQuietSpeaker() {
        val (light, tone) = walk(listOf(50f, 50f, 1f, 50f, 10f))
        val speakers = AvSync.speakers(light, tone, 6)!!
        assertEquals(listOf("Front left", "Front right", "Centre", "Surround left", "Surround right"), speakers.map { it.name.english() })
        assertTrue(speakers[2].missing)
        assertTrue(speakers[4].quiet)
        assertEquals("Centre: not heard · Surround right: -14 dB", AvSync.speakerSummary(speakers).english())
        val all = AvSync.speakers(walk(listOf(50f, 48f, 52f, 45f, 50f)).first, walk(listOf(50f, 48f, 52f, 45f, 50f)).second, 6)!!
        assertEquals("All 5 speakers heard", AvSync.speakerSummary(all).english())
    }

    @Test fun walkAndLibraryAreHeardNotTimed() = kotlinx.coroutines.test.runTest {
        val played = mutableListOf<String>()
        val outputs = mapOf("pcm" to "pcm2", "walk6" to "pcm6", "walk8" to "pcm6", "library:dtshd" to "dtshd")
        val results = AvSync.run(
            formats = listOf("library:dtshd", "walk8", "walk6", "pcm"),
            play = { played += it },
            playing = { f, _ -> AvSync.Playing(outputs.getValue(f), "24") },
            stop = {},
            record = {
                kotlinx.coroutines.delay(AvSync.SETTLE_MS + 1)
                when (played.last()) {
                    "walk6" -> walk(listOf(50f, 50f, 1f, 50f, 50f))
                    "library:dtshd" -> recording(0).first to quiet()
                    else -> recording(0, seed = played.size)
                }
            },
        )
        // The 7.1 walk is skipped on a 5.1 way out; the repeat is of the first timed clip.
        assertEquals(listOf("pcm", "walk6", "walk8", "library:dtshd", "pcm"), played)
        assertEquals(listOf("pcm", "walk6", "library:dtshd", "again:pcm"), results.map { it.format })
        assertEquals("Centre: not heard", results[1].why?.english())
        assertEquals(AvSync.HEARD_NOTHING, results[2].why)
        assertEquals(listOf("dts"), AvSync.unheard(results))
        assertEquals(setOf("pcm2"), AvSync.corrections(results).sound.keys)
        assertTrue(AvSync.consistency(results).reliable)
    }

    @Test fun libraryStepsPickAWatchedTitle() {
        val files = listOf(
            SoundFile("dts", "a", "DTS-HD MA", 8, 7_200_000, watched = false),
            SoundFile("dts", "b", "DTS-HD MA", 8, 5_400_000, watched = true),
            SoundFile("eac3", "c", "Dolby Digital Plus + Dolby Atmos", 6, 1_500_000),
            SoundFile("dts", "d", "DTS", 6, 3_000_000),
        )
        assertEquals(listOf("library:dtshd", "library:eac3joc"), AvSync.libraryFormats(files))
        assertEquals("b" to 600_000L, AvSync.libraryPick("library:dtshd", files)!!.let { it.first.itemId to it.second })
        // A shorter title starts a third of the way in.
        assertEquals(500_000L, AvSync.libraryPick("library:eac3joc", files)!!.second)
    }

    @Test fun aTvThatDoesntAnswerEndsTheRun() = kotlinx.coroutines.test.runTest {
        val results = AvSync.run(listOf("pcm", "dts"), play = {}, playing = { _, _ -> null }, stop = {}, record = { null })
        assertEquals(1, results.size)
        assertEquals("The TV did not respond: is Nitrate open on it?", results.single().why?.english())
    }

    /**
     * The devices offered: the account's other Nitrate devices but not phones, a TV reporting its
     * remote commands first; another account's never. And the TV acts on the check's messages.
     */
    @Test fun devicesOfferedAndMessagesHeard() {
        fun session(id: String, client: String, user: String = "u1", commands: List<String> = emptyList()) = dev.nitrate.core.admin.ServerSession(
            id, "Joe", client, id, "d-$id", null, null, false, null, null, null, true, true, userId = user, supportedCommands = commands,
        )
        val tvCommands = dev.nitrate.core.admin.GeneralCommand.NAVIGATION.map { it.wire } + dev.nitrate.core.admin.GeneralCommand.CHOOSING
        val sessions = listOf(
            session("desktop", "Nitrate"),
            session("tv", "Nitrate", commands = tvCommands),
            session("phone", "Nitrate Mobile"),
            session("other", "Nitrate", user = "u2", commands = tvCommands),
            session("web", "Jellyfin Web"),
        )
        assertEquals(listOf("tv", "desktop"), AvSync.tvCandidates(sessions, thisDevice = "d-me", userId = "u1").map { it.id })
        assertTrue(dev.nitrate.core.remote.RemotePrompt.isOurs(RemoteSync.HEADER))
    }

    @Test fun messagesRoundTrip() {
        val m = RemoteSync(RemoteSync.Kind.SAVE, "run-1", delays = mapOf("dts" to -60))
        assertEquals(m, RemoteSync.decode(RemoteSync.encode(m)))
        assertNull(RemoteSync.decode("not json"))
    }

    /** HDR clips the screen can't show play as ordinary picture: skipped, not timed as HDR. */
    @Test fun hdrTheScreenCantShowIsSkipped() = kotlinx.coroutines.test.runTest {
        val played = mutableListOf<String>()
        var stops = 0
        val results = AvSync.run(
            formats = listOf("pcm", "picture:hdr10", "picture:dovi7"),
            play = { played += it },
            playing = { _, _ -> AvSync.Playing("pcm2", "24", screenHdr = emptySet()) },
            stop = { stops++ },
            record = { kotlinx.coroutines.delay(AvSync.SETTLE_MS + 1); recording(0, seed = played.size) },
        )
        assertEquals(listOf("pcm", "again:pcm"), results.map { it.format })
        assertEquals(2, stops)
        assertTrue(AvSync.screenShows("dovi7", setOf("hdr10")))
        assertTrue(!AvSync.screenShows("hdr10plus", setOf("hdr10")))
        assertEquals(setOf("hdr10", "dovi"), AvSync.rangesOf(setOf("HDR10", "Dolby Vision")))
    }
}
