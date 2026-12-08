package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.listed
/**
 * HDR video on a screen without HDR, turned into SDR by this device's own decoder instead of by the
 * server. Android 12 and later can ask a decoder for SDR pictures from HDR video
 * ([DeviceCapabilities.sdrRequest]); some decoders do it (in the same hardware that decodes, at no
 * cost), others ignore the request and the picture comes out washed out. So it's never assumed:
 * the playback test plays its HDR10 and HLG clips with the request and keeps whether SDR came out
 * ([CheckedClip.toneMapped]). Proven (Automatic), or chosen (This device), the server is told this
 * device takes those HDR files as they are, so it no longer converts the whole film to tone-map it.
 * Server converts turns it off: the server tone-maps, and the player never asks for SDR (HDR that
 * arrives anyway, a download, goes on to the TV as it is).
 *
 * Android can misreport the screen. Automatic doesn't tone-map where there's [evidence] that the
 * TV takes that HDR: the TV check's answer, else the TV's own HDMI report ([dev.nitrate.core.setup.HdmiStamp.hdr]);
 * the TV check wins when they disagree. The HDR is then sent on as HDR, and the checks offer the
 * format on This device so the server sends it too (they never change a setting themselves).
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

    /** Why Automatic leaves HDR as it is: what says the TV takes it. */
    enum class Evidence(val words: Words) {
        TV_CHECK(words("tonemap_ev_tv_check")),
        /** The TV check's answer came from the phone's camera ([SeenClip.phone]). */
        PHONE(words("tonemap_ev_phone")),
        HDMI_REPORT(words("tonemap_ev_hdmi")),
    }

    /**
     * What says the TV takes [t] though Android doesn't report it: the TV check's latest answer for
     * that picture (Yes, or No, which outweighs the HDMI report), else the HDMI report's list; null:
     * nothing does (or the TV check said No).
     */
    fun evidence(settings: PlaybackSettings, t: Transfer): Evidence? {
        val formats = when (t) {
            Transfer.PQ -> setOf("HDR10", "HDR10Plus")
            Transfer.HLG -> setOf("HLG")
        }
        // Each picture's latest answer, the person's or the phone's alike (TvCheck.answers).
        val answers = TvCheck.byFormat(settings.deviceCheck?.seen.orEmpty()).values.filter { it.format in formats && it.answer != Answer.UNSURE }
        if (answers.isNotEmpty()) {
            // Any picture of that kind shown counts (HDR10+ shown is HDR10 shown); else the TV check said No.
            return answers.filter { it.answer == Answer.YES }.maxByOrNull { it.atMs }?.let { if (it.phone != null) Evidence.PHONE else Evidence.TV_CHECK }
        }
        val listed = settings.hdmi?.hdr ?: return null
        return if (formats.any { it in listed }) Evidence.HDMI_REPORT else null
    }

    /**
     * Whether the player asks the decoder for SDR for HDR of [t]: the screen can't show it (as Android
     * reports it, or set in Formats), and HDR to SDR isn't Server converts; on Automatic, only without
     * [evidence] that the TV takes it.
     */
    fun wantSdr(caps: DeviceCapabilities, settings: PlaybackSettings, t: Transfer): Boolean =
        !screenShows(caps, settings, t) && when (settings.overrides[ID]) {
            Override.ALWAYS -> true
            Override.NEVER -> false
            null -> evidence(settings, t) == null
        }

    /** Why HDR of [t] isn't asked for as SDR on a screen Android says can't show it, in words for Info; null when it is asked (or the screen shows it). */
    fun notAskedBecause(caps: DeviceCapabilities, settings: PlaybackSettings, t: Transfer): Words? = when {
        screenShows(caps, settings, t) || wantSdr(caps, settings, t) -> null
        settings.overrides[ID] == Override.NEVER -> words("tonemap_set_server")
        else -> evidence(settings, t)?.words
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
        applies(caps, settings) && wantSdr(caps, settings, t) && when (settings.overrides[ID]) {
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

    /** What the playback test found, for the Formats line: "HDR10: done here · HLG: not done here", or null when untried. */
    fun found(check: DeviceCheck?): Words? {
        val each = Transfer.entries.mapNotNull { t -> proven(check, t)?.let { t to it } }
        if (each.isEmpty()) return null
        return each.map { (t, ok) -> if (ok) words("tonemap_done_here", name(t)) else words("tonemap_not_done_here", name(t)) }.joined()
    }

    /** On Automatic, the kinds left as HDR because the TV takes them, for the Formats line: "Off for HDR10: your TV showed it in the TV check"; null when none. */
    fun leftAsHdr(caps: DeviceCapabilities, settings: PlaybackSettings): Words? {
        if (settings.overrides[ID] != null) return null
        val off = Transfer.entries.filter { !screenShows(caps, settings, it) }.mapNotNull { t -> evidence(settings, t)?.let { t to it } }
        if (off.isEmpty()) return null
        return off.groupBy({ it.second }, { it.first }).entries.map { (e, ts) -> words("tonemap_off_for", listed(ts.map(::name)), e.words) }.joined()
    }

    private fun name(t: Transfer) = if (t == Transfer.PQ) "HDR10" else "HLG"
}
