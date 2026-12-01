package dev.nitrate.core.playback

/**
 * HDR video on a screen without HDR, turned into SDR by this device's own decoder instead of by the
 * server. Android 12 and later can ask a decoder for SDR pictures from HDR video
 * ([DeviceCapabilities.sdrRequest]); some decoders do it (in the same hardware that decodes, at no
 * cost), others ignore the request and the picture comes out washed out. So it's never assumed:
 * the playback test plays its HDR10 and HLG clips with the request and keeps whether SDR came out
 * ([CheckedClip.toneMapped]). Proven (Automatic), or chosen (This device), the server is told this
 * device takes those HDR files as they are, so it no longer converts the whole film to tone-map it;
 * Server converts keeps the server's tone-mapping. The player always asks for SDR when the screen
 * can't show the HDR it's given: a picture the decoder can't fix is no worse for asking.
 *
 * Its choice sits with the formats' ([PlaybackSettings.overrides] under [ID]).
 */
object ToneMapping {
    /** The format choice's stored id: never rename. */
    const val ID = "tonemap"

    /** How an HDR picture's brightness is coded: PQ (HDR10, HDR10+, Dolby Vision's HDR10 layer) or HLG. */
    enum class Transfer { PQ, HLG }

    /** What a range type's picture is, for a screen that shows it as it is or not; null for SDR or Dolby Vision alone (no HDR layer to tone-map). */
    fun transferOf(rangeType: String?): Transfer? = when (rangeType) {
        "HDR10", "HDR10Plus", "DOVIWithHDR10", "DOVIWithHDR10Plus", "DOVIWithEL", "DOVIWithELHDR10Plus" -> Transfer.PQ
        "HLG", "DOVIWithHLG" -> Transfer.HLG
        else -> null
    }

    /** Whether the screen shows [t] as HDR (allowed in Formats), so nothing needs tone-mapping. */
    fun screenShows(caps: DeviceCapabilities, settings: PlaybackSettings, t: Transfer): Boolean {
        val allowed = CapabilityRules.hdrFormats(caps, settings).filter { it.allowed }.map { it.id.removePrefix("range:") }.toSet()
        return when (t) {
            Transfer.PQ -> "HDR10" in allowed
            Transfer.HLG -> "HLG" in allowed
        }
    }

    /** Whether this device can be asked at all: Media3 on Android 12 or later, with a screen missing some HDR. */
    fun applies(caps: DeviceCapabilities, settings: PlaybackSettings): Boolean =
        caps.engine == PlayerEngine.MEDIA3 && caps.sdrRequest && Transfer.entries.any { !screenShows(caps, settings, it) }

    /** What the playback test found for [t]: true when an HDR clip came out as SDR, false when it was asked and didn't, null when untried. */
    fun proven(check: DeviceCheck?, t: Transfer): Boolean? {
        val tried = check?.clips.orEmpty().mapNotNull { (key, c) ->
            val clip = PlaybackTest.CLIPS.firstOrNull { it.key == key } ?: return@mapNotNull null
            c.toneMapped?.takeIf { transferOf(clip.hdr) == t && clip.dolbyVisionProfile == null }
        }
        return when {
            tried.isEmpty() -> null
            else -> tried.any { it }
        }
    }

    /** Whether HDR of [t] plays here as it is, turned into SDR by the decoder: the screen lacks it, and it's proven or chosen. */
    fun here(caps: DeviceCapabilities, settings: PlaybackSettings, t: Transfer): Boolean =
        applies(caps, settings) && !screenShows(caps, settings, t) && when (settings.overrides[ID]) {
            Override.ALWAYS -> true
            Override.NEVER -> false
            null -> proven(settings.deviceCheck, t) == true
        }

    /** The range types the server may send as they are because they're tone-mapped here. */
    fun ranges(caps: DeviceCapabilities, settings: PlaybackSettings): List<String> = buildList {
        if (here(caps, settings, Transfer.PQ)) addAll(listOf("HDR10", "HDR10Plus", "DOVIWithHDR10", "DOVIWithHDR10Plus", "DOVIWithEL", "DOVIWithELHDR10Plus"))
        if (here(caps, settings, Transfer.HLG)) addAll(listOf("HLG", "DOVIWithHLG"))
    }

    /** Its line in Formats (Automatic / This device / Server converts), where it applies: claimed means proven by the playback test. */
    fun capability(caps: DeviceCapabilities, settings: PlaybackSettings): EffectiveCapability? {
        if (!applies(caps, settings)) return null
        val proven = Transfer.entries.any { proven(settings.deviceCheck, it) == true }
        return EffectiveCapability(ID, proven, Transfer.entries.any { here(caps, settings, it) })
    }

    /** What the playback test found, for the Formats line: "Proven by the playback test", "Not done here", or null when untried. */
    fun found(check: DeviceCheck?): String? {
        val each = Transfer.entries.mapNotNull { t -> proven(check, t)?.let { t to it } }
        if (each.isEmpty()) return null
        return each.joinToString(" · ") { (t, ok) -> "${if (t == Transfer.PQ) "HDR10" else "HLG"}: " + if (ok) "done here" else "not done here" }
    }
}
