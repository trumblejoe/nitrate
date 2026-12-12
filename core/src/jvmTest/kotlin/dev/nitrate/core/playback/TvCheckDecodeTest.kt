package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TvCheckDecodeTest {
    private val caps = caps()

    private fun seen(format: String, title: String, answer: Answer, error: String? = null) =
        format to SeenClip(answer, format, title, 1, decoder = "c2.android.$format.decoder", dropped = 0, error = error)

    @Test
    fun stutteringIsMoreThanOneFrameInTwenty() {
        assertEquals(Answer.YES, TvCheck.decoded(rendered = 480, dropped = 10))
        assertEquals(Answer.NO, TvCheck.decoded(rendered = 400, dropped = 40))
        assertEquals(Answer.YES, TvCheck.decoded(rendered = 0, dropped = 0))
    }

    @Test
    fun whoDecodedIt() {
        assertEquals("Nitrate's decoder", TvCheck.decoderShort("nitrate.ffmpeg.h264"))
        assertEquals("software", TvCheck.decoderShort("c2.android.av1.decoder"))
        assertEquals("hardware", TvCheck.decoderShort("OMX.amlogic.vp9.decoder.awesome"))
    }

    @Test
    fun eachFailedClipGetsItsNarrowestFix() {
        val all = mapOf(
            seen(TvCheck.AV1, "AV1", Answer.NO, error = "ERROR_CODE_DECODING_FAILED"),
            seen(TvCheck.H264_10BIT, "H.264 10-bit", Answer.NO),
            seen(TvCheck.INTERLACED, "Interlaced 1080i", Answer.NO),
            seen(TvCheck.MP2, "MP2 sound (TV recordings)", Answer.NO),
            seen(TvCheck.H264_422, "H.264 4:2:2", Answer.NO),
            seen(TvCheck.VP9, "VP9", Answer.YES),
        )
        val advice = TvCheck.advice(all, caps, PlaybackSettings())
        val changes = advice.mapNotNull { it.change }
        assertEquals(
            listOf(
                SettingsChange.ConvertHere("av1"), SettingsChange.EightBitOnly("h264"), SettingsChange.ConvertHere(CapabilityRules.H264_422),
                SettingsChange.DeinterlaceOnServer, SettingsChange.ConvertHere("mp2"),
            ),
            changes,
        )
        assertEquals("AV1 did not play here.", advice.first().text)
        assertEquals("Server converts MP2 sound (TV recordings)", advice.first { it.change == SettingsChange.ConvertHere("mp2") }.changeLabel)
        val h422 = advice.first { it.change == SettingsChange.ConvertHere(CapabilityRules.H264_422) }
        assertEquals("H.264 4:2:2 stuttered here.", h422.text)
        assertEquals("Server converts H.264 4:2:2 and 4:4:4", h422.changeLabel)
        // Decode clips aren't receiver answers.
        assertTrue(advice.none { "receiver" in it.text })
        assertTrue(TvCheck.quoted(all, null, "mp2").isEmpty())

        // Taken, the fixes aren't offered again.
        val fixed = changes.fold(PlaybackSettings()) { s, c -> c.apply(s) }
        assertTrue(TvCheck.advice(all, caps, fixed).all { it.change == null })
        // And the server then sends progressive video only.
        assertTrue(CapabilityRules.videoLimits(caps, fixed).all { it.progressiveOnly })
    }

    @Test
    fun playingAfterAllUndoesServerConverts() {
        val all = mapOf(seen(TvCheck.VP9, "VP9", Answer.YES))
        val a = TvCheck.advice(all, caps, PlaybackSettings(overrides = mapOf("vp9" to Override.NEVER))).single()
        assertEquals(SettingsChange.ClearOverride("vp9"), a.change)
        val h422 = mapOf(seen(TvCheck.H264_422, "H.264 4:2:2", Answer.YES))
        val b = TvCheck.advice(h422, caps, PlaybackSettings(overrides = mapOf(CapabilityRules.H264_422 to Override.NEVER))).single()
        assertEquals(SettingsChange.ClearOverride(CapabilityRules.H264_422), b.change)
    }
}

class TvCheckDecodeSummaryTest {
    @Test
    fun decodeResultsGoToTheSummaryAsTheirOwnLines() {
        val seen = mapOf(
            "decode_av1" to SeenClip(Answer.NO, TvCheck.AV1, "AV1", 1, decoder = "c2.android.av1.decoder", dropped = 90),
            "hdr10" to SeenClip(Answer.NO, "HDR10", "HDR10", 1),
        )
        val settings = PlaybackSettings(deviceCheck = DeviceCheck(1, "AFTKRT", seen = seen))
        val summary = DeviceSummary.build("TV", "AFTKRT", "Nitrate", 0, caps(), settings, null, emptyList())
        assertEquals("No · software (c2.android.av1.decoder) · 90 frames dropped", summary.seen.first { it.label.english() == "Decode · AV1" }.value)
        val device = HouseholdDevice("u", "U", "d", "TV", 1, summary)
        // HDR10 once: as the disagreement with what Android reports, not also as "not seen".
        assertEquals(listOf("AV1: did not play smoothly here", "Formats · HDR10: Android reports it, but your TV did not show it"), device.problems)
    }
}
