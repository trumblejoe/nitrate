package dev.nitrate.core.playback

import dev.nitrate.core.words.Words

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeterCalibrationTest {
    private val dev = "HDMI:DENON-AVR"
    private val iphone = "ios:iPhone15,2"
    private val pixel = "android:Google Pixel 8"

    @Test fun `the offset is the median difference over the ways both timed`() {
        assertEquals(30, MeterCalibration.offset(mapOf("ac3" to 70, "pcm2" to 60, "eac3" to 100), mapOf("ac3" to 40, "pcm2" to 30, "eac3" to 60, "dts" to 10)))
        assertNull(MeterCalibration.offset(mapOf("dts" to 10), mapOf("ac3" to 40)))
    }

    @Test fun `an iPhone after an Android phone is calibrated and the Android values stay`() {
        val android = MeterCalibration.onSave(PlaybackSettings(), dev, Words.plain("Denon"), mapOf("ac3" to 40, "pcm2" to 30), emptyMap(), pixel, false, 1_000).settings
        assertEquals(40, android.measuredSync[dev]?.sound?.get("ac3"))
        val after = MeterCalibration.onSave(android, dev, Words.plain("Denon"), mapOf("ac3" to 75, "pcm2" to 65), emptyMap(), iphone, false, 2_000)
        assertEquals(35, after.calibration)
        assertEquals(35, after.settings.meterCorrections[iphone])
        assertEquals(40, after.settings.measuredSync[dev]?.sound?.get("ac3"))
        // Later, the same model's results come in corrected here.
        val later = MeterCalibration.onSave(after.settings, dev, Words.plain("Denon"), mapOf("ac3" to 95), emptyMap(), iphone, false, 3_000)
        assertEquals(60, later.settings.measuredSync[dev]?.sound?.get("ac3"))
        assertEquals(35, later.calibration)
    }

    @Test fun `an Android phone after an uncalibrated iPhone calibrates it too`() {
        val ios = MeterCalibration.onSave(PlaybackSettings(), dev, Words.plain("Denon"), mapOf("ac3" to 75), emptyMap(), iphone, false, 1_000)
        assertNull(ios.calibration)
        assertTrue(ios.settings.measuredSync[dev]!!.uncalibrated)
        val android = MeterCalibration.onSave(ios.settings, dev, Words.plain("Denon"), mapOf("ac3" to 40), emptyMap(), pixel, false, 2_000).settings
        assertEquals(35, android.meterCorrections[iphone])
        assertEquals(40, android.measuredSync[dev]?.sound?.get("ac3"))
    }

    @Test fun `too far apart, or already corrected, it's saved as it comes`() {
        val android = MeterCalibration.onSave(PlaybackSettings(), dev, Words.plain("Denon"), mapOf("ac3" to 40), emptyMap(), pixel, false, 0).settings
        val late = MeterCalibration.onSave(android, dev, Words.plain("Denon"), mapOf("ac3" to 75), emptyMap(), iphone, false, MeterCalibration.WINDOW_MS + 1)
        assertNull(late.calibration)
        assertEquals(75, late.settings.measuredSync[dev]?.sound?.get("ac3"))
        val corrected = MeterCalibration.onSave(android, dev, Words.plain("Denon"), mapOf("ac3" to 42), emptyMap(), iphone, true, 10)
        assertEquals(42, corrected.settings.measuredSync[dev]?.sound?.get("ac3"))
        assertTrue(corrected.settings.meterCorrections.isEmpty())
    }
}
