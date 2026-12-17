package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * Frames dropped against frames due while a title plays steadily (normal speed, not buffering),
 * from the start or the last seek ([reset]): whether the picture is clearly struggling now, so the
 * player can say so while it's happening rather than only after three long plays
 * ([PlayTrouble.suggestions]).
 */
class StutterWatch {
    var playedMs = 0L
        private set
    var dropped = 0
        private set

    fun played(ms: Long) { playedMs += ms }

    fun dropped(frames: Int) { dropped += frames }

    /** A seek, a new title or a new way of playing: the count starts again. */
    fun reset() { playedMs = 0; dropped = 0 }

    /** Whether at least [MIN_MS] of steady play has dropped at least [SHARE] of the [fps] frames due. */
    fun struggling(fps: Float?): Boolean =
        fps != null && fps > 0f && playedMs >= MIN_MS && dropped >= SHARE * fps * playedMs / 1000f

    companion object {
        /** Steady play needed before judging: the first seconds after a start or a seek drop frames anyway. */
        const val MIN_MS = 10_000L

        /** A quarter of the frames gone: plainly visible, never a stray hiccup. */
        const val SHARE = 0.25f
    }
}

/**
 * What the player offers while the picture stutters: why, in words, "Convert this time" (this play,
 * from here) and the narrowest lasting fix ([PlayTrouble.pictureFix]), labelled for what it does.
 * Never applied by itself (the project's rule: a format is converted only by the user's choice).
 */
data class StutterOffer(
    /** "The picture is stuttering: this device decodes H.264 10-bit 4:2:2/4:4:4 HD in software and cannot keep up." */
    val headline: Words,
    val now: PlaybackFix,
    /** Null when the lasting fix is already the setting. */
    val always: PlaybackFix?,
) {
    companion object {
        /**
         * The offer for a picture played here as [pictureKey] ([PlayTrouble.pictureKey]) in [codec];
         * null for one the server converted (no key: nothing decoded here to fix).
         */
        fun of(pictureKey: String?, codec: String?, settings: PlaybackSettings, nitrateDecodes: Set<String> = emptySet()): StutterOffer? {
            val key = pictureKey ?: return null
            val c = codec?.lowercase() ?: return null
            val what = PlayTrouble.pictureWhat(key) ?: return null
            val headline = if (PlayTrouble.pictureInSoftware(key)) words("stutter_software", what) else words("stutter_hardware", what)
            val now = PlaybackFix.ConvertPart(c, words("doctor_convert_time"), words("doctor_from_moment_play_server"))
            val always = PlayTrouble.pictureFix(key, settings, nitrateDecodes)?.first?.let { change ->
                alwaysLabel(change)?.let { PlaybackFix.Change(change, it, words("stutter_saved")) }
            }
            return StutterOffer(headline, now, always)
        }

        /** "Always convert H.264 4:2:2 and 4:4:4", "Always convert 10-bit H.264", …; null for a change this doesn't offer. */
        fun alwaysLabel(change: SettingsChange): Words? = when (change) {
            is SettingsChange.ConvertHere -> words("stutter_always_convert", if (change.id == CapabilityRules.H264_422) capabilityLabel(change.id) else codecLabel(change.id))
            is SettingsChange.EightBitOnly -> words("stutter_always_convert_ten_bit", codecLabel(change.codec))
            is SettingsChange.LimitHeight -> words("stutter_always_convert_above", codecLabel(change.codec), change.height)
            is SettingsChange.UseNitrateDecoder -> words("stutter_always_nitrate", codecLabel(change.codec))
            else -> null
        }
    }
}
