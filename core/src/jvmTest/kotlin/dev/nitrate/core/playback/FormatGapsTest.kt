package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.assertFalse
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.jellyfin.JellyfinDeviceProfile
import dev.nitrate.core.setup.Checkup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Opus and AAC 5.1, HDR10 in AV1 and VP9, the library's HE-AAC and profile 7 files, and subtitles drawn. */
class FormatGapsTest {
    private fun applyAll(results: List<ClipResult>, caps: DeviceCapabilities = caps(), start: PlaybackSettings = PlaybackSettings()) =
        PlaybackTest.suggestions(results, caps, start).fold(start) { s, suggestion -> suggestion.apply(s) }

    private fun subtitle(kind: SubtitleKind) = PlaybackTest.CLIPS.first { it.subtitle == kind }

    // Channel placement

    /** Levels for a 5.1 walk: in each slot one channel at 0 dB, the rest at [rest], with [swap] channels' slots exchanged. */
    private fun walk(rest: Double = -70.0, swap: Pair<Int, Int>? = null): List<List<Double>> = (0 until 6).map { slot ->
        val loud = when (slot) { swap?.first -> swap.second; swap?.second -> swap.first; else -> slot }
        (0 until 6).map { if (it == loud) 0.0 else rest }
    }

    @Test fun `every speaker on its own channel is placed`() {
        assertEquals(Placement(true), ChannelPlacement.judge(walk()))
        assertEquals("Every speaker on its own channel", ChannelPlacement.words(ChannelPlacement.judge(walk()), 6))
    }

    @Test fun `the centre in the front left is named both ways`() {
        val p = ChannelPlacement.judge(walk(swap = 0 to 2))!!
        assertFalse(p.placed)
        assertEquals(listOf("Front left from Centre", "Centre from Front left"), p.misplaced.map { it.english() })
    }

    @Test fun `a speaker heard as loud in another channel isn't placed`() {
        val levels = walk().toMutableList()
        levels[2] = listOf(-3.0, -70.0, 0.0, -70.0, -70.0, -70.0)
        assertEquals(listOf("Centre: also in Front left"), ChannelPlacement.judge(levels)!!.misplaced.map { it.english() })
    }

    @Test fun `a silent slot says so, and stereo can't be judged`() {
        val levels = walk().toMutableList()
        levels[3] = List(6) { -90.0 }
        assertEquals(listOf("Subwoofer: silent"), ChannelPlacement.judge(levels)!!.misplaced.map { it.english() })
        assertNull(ChannelPlacement.judge(List(6) { listOf(0.0, 0.0) }))
        assertTrue(ChannelPlacement.words(null, 2).startsWith("Mixed down to 2 channels"))
    }

    // Subtitles drawn

    private fun samples(drawn: (Long) -> Boolean, drawer: SubtitleDrawer = SubtitleDrawer.PICTURES) =
        (0..SubtitleCheck.CLIP_MS step SubtitleCheck.SAMPLE_MS).map { SubtitleCheck.Sample(it, drawn(it), drawer.takeIf { _ -> drawn(it) }) }

    private val onTime = { t: Long -> SubtitleCheck.CUES.any { t in it } }

    @Test fun `drawn at each line's time passes and names what drew it`() {
        val v = SubtitleCheck.judge(SubtitleKind.PGS, samples(onTime))
        assertEquals(Outcome.PASSED, v.outcome)
        assertEquals("Drawn on time by Media3's picture drawing", v.detail)
        assertEquals(SubtitleDrawer.PICTURES, v.drawer)
    }

    @Test fun `accepted but never drawn fails`() {
        assertEquals(SubtitleCheck.Verdict(Outcome.FAILED, dev.nitrate.core.words.words("subcheck_never"), null), SubtitleCheck.judge(SubtitleKind.VOBSUB, samples({ false })))
    }

    @Test fun `one line of two, or a line left up, fails`() {
        val first = SubtitleCheck.judge(SubtitleKind.ASS, samples({ it in SubtitleCheck.CUES[0] }, SubtitleDrawer.LIBASS))
        assertEquals("Drawn for 1 of 2 lines by libass, styled", first.detail)
        val stuck = SubtitleCheck.judge(SubtitleKind.SRT, samples({ it >= 500 }, SubtitleDrawer.TEXT))
        assertEquals(Outcome.FAILED, stuck.outcome)
        assertEquals("Drawn by Media3's text drawing, but left on screen after its time", stuck.detail)
    }

    @Test fun `a play cut short can't tell`() {
        val v = SubtitleCheck.judge(SubtitleKind.WEBVTT, samples(onTime).filter { it.atMs < 1500 })
        assertEquals("Did not play long enough to tell", v.detail)
    }

    // The clips and their keys

    @Test fun `new clips are listed, each subtitle kind under its own key`() {
        val keys = PlaybackTest.CLIPS.map { it.key }
        assertEquals(keys.size, keys.toSet().size)
        for (k in listOf("opus_51.mka", "aac_51.m4a", "av1_2160p_hdr10.mp4", "vp9_2160p_hdr10.webm")) assertTrue(k, k in keys)
        assertEquals(SubtitleKind.entries.map { "subtitles.mkv#${it.id}" }, keys.filter { it.startsWith("subtitles.mkv") })
        assertTrue(subtitle(SubtitleKind.PGS).claimed(caps(audio = emptyMap(), hdr = emptySet())))
    }

    @Test fun `devices tested before are offered the new ones, subtitles named apart`() {
        val old = PlaybackTest.CLIPS.filter { it.channels == 0 && it.subtitle == null && it.asset !in setOf("av1_2160p_hdr10.mp4", "vp9_2160p_hdr10.webm") }
        val s = PlaybackSettings(deviceCheck = DeviceCheck(1, "Box", clips = old.associate { it.key to CheckedClip(Outcome.PASSED) }))
        val new = Checkup.newPlaybackClips(s)
        assertEquals(setOf("opus_51.mka", "aac_51.m4a", "av1_2160p_hdr10.mp4", "vp9_2160p_hdr10.webm") + SubtitleKind.entries.map { "subtitles.mkv#${it.id}" } +
            PlaybackTest.CLIPS.filter { it.decodedHere }.map { it.key }, new.toSet())
    }

    // Suggestions

    @Test fun `a subtitle kind not drawn offers burning it in, once`() {
        val notDrawn = ClipResult(subtitle(SubtitleKind.VOBSUB), Outcome.FAILED, null, dev.nitrate.core.words.Words.plain("Never drawn"))
        val s = applyAll(listOf(notDrawn, ClipResult(subtitle(SubtitleKind.PGS), Outcome.PASSED, null, dev.nitrate.core.words.Words.plain("Drawn on time"))))
        assertEquals(setOf("vobsub"), s.burnInSubtitles)
        assertTrue(PlaybackTest.suggestions(listOf(notDrawn), caps(), s).isEmpty())
        // Nothing else follows from a subtitle result: no format is converted for it.
        assertTrue(s.overrides.isEmpty())
    }

    @Test fun `Opus 5_1 with the centre misplaced offers the server converting Opus`() {
        val r = ClipResult(clip("Opus 5.1"), Outcome.PASSED, "c2.android.opus.decoder", dev.nitrate.core.words.Words.plain("Played to the end"), channels = 6,
            placement = Placement(false, listOf(dev.nitrate.core.words.words("placement_from", dev.nitrate.core.words.words("speaker_centre"), dev.nitrate.core.words.words("speaker_front_left")))))
        val out = PlaybackTest.suggestions(listOf(pass("Opus stereo"), r), caps(audio = mapOf("opus" to true)), PlaybackSettings())
        assertEquals(listOf("Have the server convert Opus: in Opus 5.1, speakers in the wrong place: Centre from Front left"), out.map { it.description })
        assertEquals(Override.NEVER, out.single().apply(PlaybackSettings()).overrides["opus"])
    }

    @Test fun `AAC 5_1 failing while stereo plays isn't the whole format`() {
        val s = applyAll(listOf(pass("AAC stereo"), fail("AAC 5.1")))
        assertTrue("aac" !in s.overrides)
        // Without a stereo clip playing, the format is.
        assertEquals(Override.NEVER, applyAll(listOf(fail("AAC stereo"), fail("AAC 5.1"))).overrides["aac"])
    }

    @Test fun `AV1 HDR10 failing while HEVC HDR10 plays doesn't convert HDR10 for everything`() {
        val c = caps(video = listOf(video("hevc"), video("av1")))
        val s = applyAll(listOf(pass("HEVC 1080p"), pass("HEVC 4K HDR10"), pass("AV1 1080p"), pass("AV1 4K 10-bit"), fail("AV1 4K HDR10")), c)
        assertTrue(PlaybackSettings.hdrId("HDR10") !in s.overrides)
        // Failing in every codec tried, it does.
        val all = applyAll(listOf(pass("AV1 1080p"), pass("AV1 4K 10-bit"), fail("AV1 4K HDR10"), pass("VP9 1080p"), pass("VP9 4K 10-bit"), fail("VP9 4K HDR10")), c)
        assertEquals(Override.NEVER, all.overrides[PlaybackSettings.hdrId("HDR10")])
    }

    @Test fun `the library's HE-AAC and profile 7 files only say what happened`() {
        val heAac = PlaybackTest.heAacSample(SoundFile("aac", "item-1", "HE-AAC", 2, 60 * 60_000L))
        val p7 = PlaybackTest.profile7Sample(HeaviestFile("hevc", "item-2", 3840, 2160, 23.976, 60_000_000, 10, runTimeMs = 2 * 60 * 60_000L), Profile7Playback.AS_PROFILE_8)
        assertEquals("library:aac:he-aac", heAac.key)
        assertEquals("library:hevc:dv7", p7.key)
        assertEquals(20 * 60_000L, heAac.startMs)
        assertEquals(7, p7.dolbyVisionProfile)
        val out = PlaybackTest.suggestions(listOf(ClipResult(heAac, Outcome.FAILED, null, dev.nitrate.core.words.Words.plain("x")), ClipResult(p7, Outcome.FAILED, null, dev.nitrate.core.words.Words.plain("x"))), caps(), PlaybackSettings())
        assertTrue(out.isEmpty())
    }

    @Test fun `the profile 7 file is reported the way it played`() {
        fun said(r: CheckedClip) = PlaybackTest.libraryOnly(DeviceCheck(1, "Box", clips = mapOf("library:hevc:dv7" to r)), PlaybackTest.PROFILE_7)
        assertEquals("Your profile 7 file played as Dolby Vision, converted to profile 8.1", said(CheckedClip(Outcome.PASSED, profile7 = Profile7Playback.AS_PROFILE_8)))
        assertEquals("Your profile 7 file played as its HDR10 base layer", said(CheckedClip(Outcome.FALLBACK, profile7 = Profile7Playback.BASE_LAYER)))
        assertEquals("Your profile 7 file did not play here as HDR10 (its base layer)", said(CheckedClip(Outcome.FAILED, profile7 = Profile7Playback.BASE_LAYER)))
        // Never claimed without a file.
        assertNull(PlaybackTest.libraryOnly(DeviceCheck(1, "Box"), PlaybackTest.PROFILE_7))
    }

    // What this device plays

    @Test fun `subtitles show once tested, and one not drawn offers burning it in`() {
        val check = DeviceCheck(1, "Box", clips = mapOf(
            subtitle(SubtitleKind.PGS).key to CheckedClip(Outcome.PASSED, drawer = SubtitleDrawer.PICTURES, detail = dev.nitrate.core.words.Words.plain("Drawn on time by Media3's picture drawing")),
            subtitle(SubtitleKind.VOBSUB).key to CheckedClip(Outcome.FAILED, detail = dev.nitrate.core.words.Words.plain("Never drawn")),
        ))
        val rows = DevicePlays.rows(caps(), PlaybackSettings(deviceCheck = check)).filter { it.group == DevicePlays.Group.SUBTITLES }
        assertEquals(listOf("sub:pgs", "sub:vobsub"), rows.map { it.id })
        assertEquals("Playback test: Drawn on time by Media3's picture drawing", rows[0].checks)
        assertNull(rows[0].disagreement)
        val vob = rows[1]
        assertEquals(SettingsChange.BurnInSubtitles("vobsub"), vob.fix)
        assertEquals("Server burns it in", vob.fixLabel)
        val fixed = DevicePlays.rows(caps(), vob.fix!!.apply(PlaybackSettings(deviceCheck = check))).first { it.id == "sub:vobsub" }
        assertEquals("Server burns it in", fixed.choiceLabel)
        assertEquals("server burns it into the picture", fixed.result)
        assertNull(fixed.disagreement)
    }

    @Test fun `sound rows carry the 5_1 walk, and misplaced speakers offer Server converts`() {
        val check = DeviceCheck(1, "Box", clips = mapOf(
            "opus_stereo.webm" to CheckedClip(Outcome.PASSED, "c2.android.opus.decoder"),
            "opus_51.mka" to CheckedClip(Outcome.PASSED, "ffmpeg6.1-opus", channels = 6, placement = Placement(true)),
            "aac_51.m4a" to CheckedClip(Outcome.PASSED, "c2.android.aac.decoder", channels = 6, placement = Placement(false, listOf(dev.nitrate.core.words.words("placement_from", dev.nitrate.core.words.words("speaker_centre"), dev.nitrate.core.words.words("speaker_front_left"))))),
        ))
        val rows = DevicePlays.rows(caps(audio = mapOf("aac" to true, "opus" to true)), PlaybackSettings(deviceCheck = check))
        val opus = rows.first { it.id == "opus" }
        assertEquals("Playback test: stereo plays · 5.1 plays (Nitrate's decoder (ffmpeg6.1-opus), 6 channels, every speaker on its own channel)", opus.checks)
        assertNull(opus.disagreement)
        val aac = rows.first { it.id == "aac" }
        assertEquals("In the playback test, speakers in the wrong place: Centre from Front left", aac.disagreement)
        assertEquals(SettingsChange.ConvertHere("aac"), aac.fix)
    }

    @Test fun `HDR10 names each codec's clip, and one failing is said without converting HDR10`() {
        val check = DeviceCheck(1, "Box", clips = mapOf(
            "hevc_2160p_hdr10.mp4" to CheckedClip(Outcome.PASSED, "c2.vendor.hevc"),
            "av1_2160p_hdr10.mp4" to CheckedClip(Outcome.PASSED, "c2.vendor.av1"),
            "vp9_2160p_hdr10.webm" to CheckedClip(Outcome.FAILED),
        ))
        val row = DevicePlays.rows(caps(video = listOf(video("hevc"), video("av1"), video("vp9"))), PlaybackSettings(deviceCheck = check))
            .first { it.id == PlaybackSettings.hdrId("HDR10") }
        assertTrue(row.checks!!, row.checks!!.contains("Playback test: HEVC plays (This device's hardware (c2.vendor.hevc)) · AV1 plays"))
        assertEquals("VP9 HDR10 did not play in the playback test, though HEVC and AV1 HDR10 did", row.disagreement)
        assertNull(row.fix)
    }

    @Test fun `Dolby Vision quotes the library's profile 7 file only when there is one`() {
        val dv = PlaybackSettings.hdrId("DOVI")
        assertFalse(DevicePlays.rows(caps(), PlaybackSettings()).first { it.id == dv }.checks?.contains("profile 7") == true)
        val check = DeviceCheck(1, "Box", clips = mapOf("library:hevc:dv7" to CheckedClip(Outcome.PASSED, profile7 = Profile7Playback.AS_PROFILE_8)))
        assertEquals("Your profile 7 file played as Dolby Vision, converted to profile 8.1", DevicePlays.rows(caps(), PlaybackSettings(deviceCheck = check)).first { it.id == dv }.checks)
    }

    // The server profile

    @Test fun `a kind burned in is only ever drawn by the server`() {
        fun methods(s: PlaybackSettings, format: String) = JellyfinDeviceProfile.create(caps(), s).subtitleProfiles.filter { it.format == format }.map { it.method }
        assertEquals(listOf("Embed", "Encode"), methods(PlaybackSettings(), "dvdsub"))
        val burn = PlaybackSettings(burnInSubtitles = setOf("vobsub", "srt"))
        assertEquals(listOf("Encode"), methods(burn, "dvdsub"))
        assertEquals(listOf("Encode"), methods(burn, "subrip"))
        assertEquals(listOf("Encode"), methods(burn, "srt"))
        assertTrue("Embed" in methods(burn, "pgssub"))
    }
}
