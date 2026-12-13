package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words

/**
 * Kinds of a codec that Nitrate's software decoder takes on a device whose own decoders take the
 * rest of that codec in hardware: 10-bit H.264 (on 8-bit-only hardware) and H.264 4:2:2/4:4:4 (on
 * hardware without those profiles). Whether a box keeps up with them depends on its processor, not
 * its decoders, so the device check times the library's hardest file of each on its own
 * ([PlaybackTest.librarySample]): the codec's own hardest file plays in hardware and says nothing
 * about them. The keys are the Companion format index's (`/Nitrate/Formats/Heaviest`) and are kept
 * in [DeviceCheck.clips] under [PlaybackTest.libraryKey]: never rename them.
 */
object DecodeGroups {
    const val H264_TEN_BIT = "h264:10bit"
    const val H264_422 = "h264:422"
    val ALL = listOf(H264_TEN_BIT, H264_422)

    /** Whether [key] names one of these rather than a codec. */
    fun isGroup(key: String): Boolean = key in ALL

    /** The codec a key's files are ("h264:422" → "h264"; a codec is itself). */
    fun codecOf(key: String): String = key.substringBefore(':')

    /**
     * The groups Nitrate's software decoder takes here: none where all of H.264 goes one way (set
     * to This device, Nitrate's decoder or Server converts), and none already sent to the server.
     */
    fun here(caps: DeviceCapabilities, settings: PlaybackSettings): List<String> {
        val h = caps.video["h264"] ?: return emptyList()
        if ("h264" in settings.nitrateDecoder || settings.overrides["h264"] != null) return emptyList()
        return listOfNotNull(
            H264_TEN_BIT.takeIf { !h.tenBit && h.softwareTenBit && "h264" !in settings.eightBitOnly },
            H264_422.takeIf { h.softwareProfiles && h.missingProfiles.isNotEmpty() && settings.overrides[CapabilityRules.H264_422] != Override.NEVER },
        )
    }

    /** A key's name: "H.264 10-bit", "H.264 4:2:2 and 4:4:4", or the codec's. */
    fun label(key: String): String = when (key) {
        H264_TEN_BIT -> "H.264 10-bit"
        H264_422 -> capabilityLabel(CapabilityRules.H264_422)
        else -> codecLabel(key)
    }

    /** The narrowest setting that has the server convert a group's files here; null for a codec. */
    fun convert(key: String): SettingsChange? = when (key) {
        H264_TEN_BIT -> SettingsChange.EightBitOnly("h264")
        H264_422 -> SettingsChange.ConvertHere(CapabilityRules.H264_422)
        else -> null
    }

    /** Whether [convert]'s change is already the setting. */
    fun converted(key: String, settings: PlaybackSettings): Boolean = when (key) {
        H264_TEN_BIT -> "h264" in settings.eightBitOnly
        H264_422 -> settings.overrides[CapabilityRules.H264_422] == Override.NEVER
        else -> settings.overrides[key] == Override.NEVER
    } || settings.overrides[codecOf(key)] == Override.NEVER

    /**
     * What the device check found for [key] on the library's own files, else how many there are that
     * it hasn't timed here yet ([PlaybackSettings.libraryFormats]); null when the library has none known.
     */
    fun libraryNote(settings: PlaybackSettings, key: String): Words? =
        PlaybackTest.measured(settings.deviceCheck, key)
            ?: settings.libraryFormats[key]?.let { dev.nitrate.core.words.plural("decodegroups_not_checked", it, it, label(key)) }
}
