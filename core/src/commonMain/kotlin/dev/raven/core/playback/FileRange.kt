package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.words

/** A file's HDR in plain words, with every way it can play, from Jellyfin's range type ("DOVIWithHDR10Plus"). */
object FileRange {
    /** "Dolby Vision (profile 8), also plays as HDR10+ or HDR10"; null when the server doesn't say. */
    fun describe(rangeType: String?, dvProfile: Int?): Words? = when {
        rangeType == null || rangeType == "Unknown" -> null
        rangeType == "HDR10Plus" -> words("range_also", "HDR10+", "HDR10")
        !rangeType.startsWith("DOVI") -> Words.plain(rangeType)
        else -> {
            val name = dvProfile?.let { words("range_dv_profile", it) } ?: Words.plain("Dolby Vision")
            when {
                "HDR10Plus" in rangeType -> words("range_also_two", name, "HDR10+", "HDR10")
                // Dual layer (profile 7): its base layer is always HDR10.
                "HDR10" in rangeType || rangeType == "DOVIWithEL" -> words("range_also", name, "HDR10")
                "HLG" in rangeType -> words("range_also", name, "HLG")
                rangeType == "DOVIWithSDR" -> words("range_also", name, "SDR")
                rangeType == "DOVI" -> words("range_dv_only", name)
                else -> name
            }
        }
    }
}
