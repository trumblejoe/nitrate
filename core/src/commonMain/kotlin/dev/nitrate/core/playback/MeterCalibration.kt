package dev.nitrate.core.playback

import dev.nitrate.core.words.Words

/**
 * Calibrating an iPhone's audio sync check against an Android phone's. The Android meter places
 * the microphone's sound by the recorder's own timestamps; the iPhone's goes by Apple's reported
 * input latency, which can be off by a fixed amount per model. When both time the same setup within
 * [WINDOW_MS], the difference is that iPhone's offset: the TV keeps the Android phone's values,
 * remembers the offset for that iPhone model ([PlaybackSettings.meterCorrections]) and tells the
 * iPhone, which takes it off its own results from then on, on any TV
 * ([PlaybackSettings.ownMeterCorrection]). [KNOWN] holds offsets measured this way per model.
 */
object MeterCalibration {
    /** Two checks this close together count as the same setup. */
    const val WINDOW_MS = 2 * 60 * 60_000L

    /** Offsets measured per iPhone model ("ios:iPhone15,2" → ms to take off its sound corrections). */
    val KNOWN: Map<String, Int> = emptyMap()

    fun isIphone(meter: String?): Boolean = meter?.startsWith("ios:") == true
    fun isAndroid(meter: String?): Boolean = meter?.startsWith("android:") == true

    /**
     * The iPhone's offset: the median of its sound corrections less the Android phone's, over the
     * ways out both timed; null when they share none.
     */
    fun offset(iphone: Map<String, Int>, android: Map<String, Int>): Int? {
        val diffs = iphone.keys.intersect(android.keys).map { iphone.getValue(it) - android.getValue(it) }.sorted()
        if (diffs.isEmpty()) return null
        val n = diffs.size
        return if (n % 2 == 1) diffs[n / 2] else (diffs[n / 2 - 1] + diffs[n / 2]) / 2
    }

    /** [delays] with [correction] taken off each sound way (pictures are relative to the sound, so they stay). */
    fun corrected(delays: Map<String, Int>, correction: Int): Map<String, Int> = delays.mapValues { it.value - correction }

    /** What the TV does with a phone's SAVE: the settings to keep, and a calibration to tell the phone. */
    data class Saved(val settings: PlaybackSettings, val calibration: Int?)

    /**
     * The TV saving a phone's measurement for [device]: an iPhone's uncorrected result has this TV's
     * known offset for its model taken off; with none known, if an Android phone timed the same
     * output within [WINDOW_MS], the offset is worked out, kept, the Android values stay, and it's
     * told to the iPhone. An Android phone's result after an uncalibrated iPhone's does the same the
     * other way round. Anything else is saved as it comes.
     */
    fun onSave(
        settings: PlaybackSettings, device: String, label: Words, sound: Map<String, Int>, picture: Map<String, Int>,
        meter: String?, corrected: Boolean, nowMs: Long,
    ): Saved {
        val old = settings.measuredSync[device]
        val m = meter.orEmpty()
        if (isIphone(m) && !corrected) {
            settings.meterCorrections[m]?.let { known ->
                return Saved(AvSync.saved(settings, device, label, corrected(sound, known), picture, nowMs, m), known)
            }
            if (old != null && old.byPhone && isAndroid(old.meter) && nowMs - old.atMs <= WINDOW_MS) {
                offset(sound, old.sound)?.let { off -> return Saved(settings.copy(meterCorrections = settings.meterCorrections + (m to off)), off) }
            }
            return Saved(AvSync.saved(settings, device, label, sound, picture, nowMs, m, uncalibrated = true), null)
        }
        var next = settings
        if (isAndroid(m) && old != null && old.uncalibrated && isIphone(old.meter) && nowMs - old.atMs <= WINDOW_MS) {
            offset(old.sound, sound)?.let { off -> next = next.copy(meterCorrections = next.meterCorrections + (old.meter to off)) }
        }
        return Saved(AvSync.saved(next, device, label, sound, picture, nowMs, m), null)
    }
}
