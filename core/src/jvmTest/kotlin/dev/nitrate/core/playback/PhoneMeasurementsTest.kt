package dev.nitrate.core.playback

import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneMeasurementsTest {
    @Test fun `the copied measurements hold the numbers behind each answer and nothing else`() {
        val tones = mapOf(440 to (0 until 200).map { ToneSample(it * 50_000_000L, if (it % 20 < 10) 0.01f else 0.0001f) })
        val sound = PhoneWatch.see("badge_dts", WatchKind.SOUND, tones = tones)
        val text = PhoneWatch.measurementsText(
            phone = "Pixel 8", tv = "Living room TV",
            seen = listOf("DTS" to sound, "HDR10" to PhoneSeen("look_peaks_hdr10", WatchKind.HDR_PEAKS, peakRatio = 3.14159f)),
            syncLines = listOf("eac3 (HDMI): sound 40 ms late, 12 pairs, spread 8 ms"),
        )
        assertTrue(text, "Phone: Pixel 8 · TV: Living room TV" in text)
        assertTrue(text, "badge_dts (DTS, sound): heard=true · 440Hz loud=0.01 quiet=1.0E-4" in text)
        assertTrue(text, "look_peaks_hdr10 (HDR10, hdr_peaks): peakRatio=3.14" in text)
        assertTrue(text, text.endsWith("eac3 (HDMI): sound 40 ms late, 12 pairs, spread 8 ms"))
    }
}
