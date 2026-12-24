package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
/**
 * What the screen and the sound output already tell the box, read before any check: the HDR kinds
 * the screen takes ([DeviceCapabilities.hdr], Jellyfin's names) and the sound formats the output
 * takes untouched, with its channels. The checks confirm what it claims instead of rediscovering
 * it: a TV & receiver clip whose answer this already gives is left out of Run all and the
 * Checkup's count, shown as known, and never counted as a failure ([known]).
 *
 * Android's HDR list isn't trusted where this TV showed HDR in the check while Android listed none
 * (some boxes, Fire TV on Always HDR, send it anyway): then every picture clip is played. A Fire TV
 * listing none ([hdrDoubted]) is asked about HDR10 all the same, so the check can find that out.
 */
data class Baseline(
    /** "HDR10", "HLG", "DOVI", "HDR10Plus"; null: not known. */
    val hdr: Set<String>?,
    /** Sound formats taken untouched ("ac3", "eac3", "truehd", "dts", "dtshd", "mat"); null: not known. */
    val untouched: Set<String>?,
    /** The most channels the output takes. */
    val channels: Int?,
    /** A Fire TV: on Always HDR it lists no HDR and sends it anyway, so an empty list there says nothing about HDR10. */
    val fireTv: Boolean = false,
) {
    /** The box says the screen takes no HDR, but its word isn't enough. */
    private val hdrDoubted: Boolean get() = fireTv && hdr?.isEmpty() == true


    /** Why [clip]'s answer is already known from this, in a few words; null when it's worth playing. */
    fun known(clip: CheckClip, seen: Map<String, SeenClip> = emptyMap()): Words? {
        if (clip.isPicture) {
            val hdr = hdr ?: return null
            if (shownUnreported(seen) || hdrDoubted && clip.format == "HDR10") return null
            if (clip.format in TvCheck.PICTURES && clip.format !in hdr) return if (hdr.isEmpty()) words("baseline_no_hdr") else words("baseline_not_taken", pictureName(clip.format))
            return null
        }
        // The phone's HDR highlights clips stand in for the HDR10 and HLG pictures: known alike.
        if (clip.format.startsWith(TvCheck.PEAKS_PREFIX)) {
            val hdr = hdr ?: return null
            val format = clip.format.removePrefix(TvCheck.PEAKS_PREFIX)
            if (shownUnreported(seen) || hdrDoubted && format == "HDR10") return null
            return if (format !in hdr) (if (hdr.isEmpty()) words("baseline_no_hdr") else words("baseline_not_taken", pictureName(format))) else null
        }
        if (clip.isDecode || clip.isLook || !clip.kind.equals("Sound", ignoreCase = true)) return null
        return when (clip.format.lowercase()) {
            "pcm" -> channels?.takeIf { it < 8 }?.let { plural("baseline_channels", it, it) }
            "ac3", "eac3", "truehd", "dts" -> untouched?.takeIf { clip.format.lowercase() !in it && !(clip.format.equals("truehd", true) && "mat" in it) }
                ?.let { words("baseline_decoded_here") }
            else -> null
        }
    }

    /** The TV showed HDR (the person's latest answer, or the phone's) while Android listed none: Android's list isn't to be trusted here. */
    private fun shownUnreported(seen: Map<String, SeenClip>): Boolean =
        TvCheck.answers(seen).values.any { it.format in TvCheck.PICTURES && it.answer == Answer.YES && it.displayHdr?.isEmpty() == true }

    companion object {
        fun of(caps: DeviceCapabilities?, output: SoundOutput?): Baseline = Baseline(
            hdr = caps?.hdr,
            // An output that lists no formats may simply not say: then nothing about sound is taken as known.
            untouched = output?.claims?.takeIf { it.isNotEmpty() }?.map { it.lowercase() }?.toSet()
                ?: caps?.audio?.filterValues { it.passthrough }?.keys?.takeIf { it.isNotEmpty() },
            channels = output?.maxChannels,
            fireTv = caps?.model?.startsWith("Amazon", ignoreCase = true) == true,
        )

        fun pictureName(id: String) = when (id) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> id }
    }
}
