package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.plural
import dev.raven.core.words.joined
import dev.raven.core.words.joinedAll
import dev.raven.core.model.formatOneDecimal
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The picture's path while playing, for the player's Info panel: what the file has, how this
 * device decodes it, what the display is set to (and takes), how smoothly it's going, and how
 * subtitles are drawn. Each part is null until the player knows it.
 */
data class VideoPath(
    /** The video the decoder gets (from the player, else the server's stream info). */
    val inCodec: String? = null,
    val inWidth: Int? = null,
    val inHeight: Int? = null,
    val inFps: Float? = null,
    /** HDR as the decoder is told: "Dolby Vision", "HDR10", "HLG" or "SDR". */
    val inRange: String? = null,
    /** The file's own range when it differs (e.g. Dolby Vision profile 7 sent on as 8.1 or HDR10). */
    val fileRange: String? = null,
    val profile7: Profile7Playback? = null,
    /** A profile 7 file's kind (MEL or FEL), once found while playing. */
    val dvLayers: DolbyVisionLayers? = null,
    val software: Boolean = false,
    val tunneled: Boolean = false,
    /** The display's current mode and the HDR kinds it takes ("HDR10", "HLG", "Dolby Vision", "HDR10+"). */
    val displayWidth: Int? = null,
    val displayHeight: Int? = null,
    val displayHz: Float? = null,
    val displayHdr: Set<String>? = null,
    /** Smoothness: frames dropped since this title started, seconds ready ahead, network speed. */
    val droppedFrames: Int = 0,
    val bufferedMs: Long? = null,
    val networkBps: Long? = null,
    val fileBps: Long? = null,
    /** How subtitles are drawn, and the second one (dual subtitles). */
    val subtitles: Words? = null,
    val secondSubtitle: Words? = null,
    /** What the server converts to, when it does ("H.264 · 1920 px wide · 8 Mbps"). */
    val convertingTo: Words? = null,
    /** What the server says it's doing while it converts or repackages (with the Companion, each part as it really is). */
    val serverReport: ServerConversion? = null,
    /** The TV check's answers say the TV showed an HDR clip (`TvCheck.showedHdr`). */
    val tvShowedHdr: Boolean = false,
    /** An Amazon Fire TV, whose Dynamic Range setting decides what goes out. */
    val fireTv: Boolean = false,
    /** Sound and picture knocked out of step while playing ([SyncWatch]), in a sentence. */
    val syncTrouble: Words? = null,
    /** HDR on a screen without it: true when this device's decoder turned it into SDR, false when it was asked and didn't ([ToneMapping]); null when not asked. */
    val toneMapped: Boolean? = null,
    /** HDR on a screen Android says can't show it, not asked for as SDR on purpose: why ("your TV showed it in the TV check"; [ToneMapping.notAskedBecause]). */
    val sentAsHdr: Words? = null,
    /** The file's level and reference frames, and the decoder's rating ("4.1 · 16 ref frames (need 5.1) · decoder up to 5.1"). */
    val level: Words? = null,
    /** Why the decoder is the one it is when it isn't this device's hardware ([Decoders.pictureWhy]). */
    val decoderWhy: Words? = null,
    /** The bits a colour the decoder gets, as the stream says; null when it doesn't. */
    val inBits: Int? = null,
    /** How long it has played steadily, which [droppedFrames] is counted over. */
    val playedMs: Long? = null,
    /** The range the player draws in, where it says (mpv): "SDR", "HDR10" or "HLG". */
    val outRange: String? = null,
    /** How well Raven's decoder keeps up, where it decodes. */
    val pace: PicturePace? = null,
    /** A Dolby Vision file decoded as the picture underneath it (HDR10, HLG or SDR), not as Dolby Vision. */
    val baseLayer: Boolean = false,
    /** Why it isn't played as Dolby Vision, where [baseLayer]. */
    val baseLayerWhy: Words? = null,
) {
    /** Every row, in the order the picture travels: [serverRows], [deviceRows], [screenRows]. */
    fun rows(): List<Pair<Words, Words>> = serverRows() + deviceRows() + screenRows()

    /** What the server makes of the picture when it converts or repackages: what it sends, and how it's doing it. */
    fun serverRows(): List<Pair<Words, Words>> = buildList {
        convertingTo?.let { add(words("videopath_converts_to") to it) }
        serverReport?.let { add(words("videopath_working") to it.describe(inFps)) }
    }

    /** What this device receives and how it's handled here (who decodes it is [Decoders], beside these). */
    fun deviceRows(): List<Pair<Words, Words>> = buildList {
        val shown = listOfNotNull(inCodec?.let(::codecLabel), size(inWidth, inHeight), inFps?.takeIf { it > 0 }?.let { words("videopath_fps", fps(it)) }, inRange)
        if (shown.isNotEmpty()) add(RECEIVES to shown.joinedAll())
        hdrPath()?.let { add(words("videopath_hdr") to it) }
        baseLayerWhy?.takeIf { baseLayer }?.let { add(words("videopath_why_not_dv") to it) }
        level?.let { add(words("videopath_level") to it) }
        decoderWhy?.let { add(words("videopath_why_this_decoder") to it) }
        if (tunneled) add(words("videopath_decoding") to words("videopath_tunnelled"))
        subtitles?.let { add(words("videopath_subtitles") to (secondSubtitle?.let { s -> words("videopath_subtitles_second", it, s) } ?: it)) }
    }

    /** The display, how smoothly it's going, and what's worth fixing. */
    fun screenRows(): List<Pair<Words, Words>> = buildList {
        val size = size(displayWidth, displayHeight)
        val hz = displayHz?.takeIf { it > 0 }?.let { fps(it) }
        val display = when {
            size != null && hz != null -> words("videopath_display_at", size, hz)
            size != null -> Words.plain(size)
            hz != null -> words("videopath_hz", hz)
            else -> null
        }
        if (display != null) add(words("videopath_display") to listOfNotNull(display, displayHdr?.let { if (it.isEmpty()) words("videopath_no_hdr") else Words.plain(it.sorted().joinToString(", ")) }).joined())
        add(words("videopath_smoothness") to listOfNotNull(
            plural("videopath_dropped_frames", droppedFrames, droppedFrames),
            bufferedMs?.let { words("videopath_s_ready", formatOneDecimal(it / 1000.0)) },
            networkBps?.takeIf { it > 0 }?.let { n -> fileBps?.let { f -> words("videopath_network_needs", mbps(n), mbps(f)) } ?: words("videopath_network", mbps(n)) },
        ).joined())
        notes().forEach { add(words("videopath_note") to it) }
    }

    /** The file's HDR, how it's sent to the decoder, and whether the display shows it as such. */
    fun hdrPath(): Words? {
        val range = inRange ?: return null
        if (range == "SDR" && fileRange == null) return null
        val name: Any = fileRange?.takeIf { it != range }?.let { words("videopath_from_to", it, range) } ?: range
        val kind = dvLayers?.short
        val how = when (if (baseLayer) Profile7Playback.BASE_LAYER else profile7) {
            Profile7Playback.AS_PROFILE_8 -> kind?.let { words("videopath_p8_kind", name, it) } ?: words("videopath_p8", name)
            Profile7Playback.BASE_LAYER -> kind?.let { words("videopath_base_kind", name, it) } ?: words("videopath_base", name)
            Profile7Playback.DOLBY_VISION -> kind?.let { words("videopath_named", name, it) } ?: Words.of(name)
            else -> Words.of(name)
        }
        return listOfNotNull(how, hdrShown()).joined(words("words_comma"))
    }

    /** Whether the display shows the HDR as such ("shown as HDR10", "tone-mapped to SDR here"); null for SDR or when not known. */
    fun hdrShown(): Words? {
        val range = inRange ?: return null
        return when {
            range == "SDR" -> null
            // Raven's decoder hands on 8-bit SDR pictures and doesn't tone-map.
            software -> words("videopath_raven_sdr")
            toneMapped == true -> words("videopath_tone_mapped_here")
            toneMapped == false -> words("videopath_sent_hdr_no_tonemap")
            sentAsHdr != null -> words("videopath_sent_hdr_because", sentAsHdr)
            displayHdr == null -> null
            range in displayHdr -> words("videopath_shown_as", range)
            range == "Dolby Vision" && "HDR10" in displayHdr -> words("videopath_shown_hdr10_no_dv")
            // Raven sends it on as HDR; what the device does with it Android doesn't say.
            else -> hdrUnreported(displayHdr, tvShowedHdr, fireTv, inSentence = true)
        }
    }

    /** What's worth fixing, plainly. */
    fun notes(): List<Words> = buildList {
        val content = inFps?.takeIf { it > 0 }
        val display = displayHz?.takeIf { it > 0 }
        if (content != null && display != null && !cadenceFits(content, display)) {
            add(words("videopath_judder_note", fps(content), fps(display)))
        }
        syncTrouble?.let { add(it) }
        if (droppedFrames >= DROPPED_WARN) add(words("videopath_dropped_note"))
        val need = fileBps
        if (need != null && networkBps != null && networkBps in 1 until need && (bufferedMs ?: Long.MAX_VALUE) < LOW_BUFFER_MS) {
            add(words("videopath_network_note"))
        }
    }

    companion object {
        const val DROPPED_WARN = 30

        /** The label of the row that says what this device receives (the player's Info puts it first). */
        val RECEIVES = words("videopath_receives")

        /**
         * HDR sent on to a display Android says doesn't take it. Raven can't see the HDMI signal
         * and Android doesn't say whether the device converts it to SDR (Fire TV's Adaptive) or sends
         * it as HDR anyway (Always HDR), so it says what it knows, the TV check's answer, and the tip.
         */
        fun hdrUnreported(displayHdr: Set<String>, tvShowedHdr: Boolean, fireTv: Boolean, inSentence: Boolean = false): Words {
            val reports = if (displayHdr.isEmpty()) words("videopath_reports_no_hdr") else words("videopath_reports_only", displayHdr.sorted().joinToString(", "))
            val tip = if (fireTv) words("videopath_tip_fire_tv") else words("videopath_tip_device")
            return when {
                tvShowedHdr && inSentence -> words("videopath_unreported_showed_lower", reports, tip)
                tvShowedHdr -> words("videopath_unreported_showed", reports, tip)
                inSentence -> words("videopath_unreported_lower", reports, tip)
                else -> words("videopath_unreported", reports, tip)
            }
        }
        const val LOW_BUFFER_MS = 5_000L

        /**
         * Whether each frame shows for a whole number of refreshes: the display's rate is a whole
         * multiple of the film's (24 on 24, 48 or 120; 25 on 50; 29.97 on 59.94), within 0.05% (24 on 23.976 still slips a frame every 40 s).
         */
        fun cadenceFits(fps: Float, hz: Float): Boolean {
            val ratio = hz / fps
            val whole = ratio.roundToInt()
            return whole >= 1 && abs(ratio - whole) / whole < 0.0005f
        }

        /**
         * What a server conversion makes, from the stream address it hands out (its VideoCodec,
         * MaxWidth/MaxHeight and VideoBitrate). Null when it isn't converting the video.
         */
        fun convertingTo(url: String): Words? {
            fun param(name: String) = Regex("[?&]$name=([^&]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
            val codec = param("VideoCodec")?.split("%2C", ",", ignoreCase = true)?.firstOrNull()?.takeIf { it.isNotBlank() } ?: return null
            if (url.contains("static=true", ignoreCase = true)) return null
            val name = when (codec.lowercase()) {
                "h264" -> "H.264"
                "hevc", "h265" -> "HEVC"
                "av1" -> "AV1"
                "vp9" -> "VP9"
                else -> codec.uppercase()
            }
            val size = param("MaxHeight")?.let { words("videopath_up_to_p", it) } ?: param("MaxWidth")?.let { words("videopath_up_to_px", it) }
            val rate = param("VideoBitrate")?.toLongOrNull()?.let { mbps(it) }
            return listOfNotNull(name, size, rate).joinedAll()
        }

        private fun mbps(bps: Long) = words("videopath_mbps", formatOneDecimal(bps / 1_000_000.0))
    }

    private fun size(w: Int?, h: Int?) = if (w != null && h != null && w > 0 && h > 0) "$w×$h" else null

    private fun fps(v: Float): String {
        val r = (v * 1000).roundToInt() / 1000.0
        return if (r == r.toInt().toDouble()) r.toInt().toString() else r.toString().trimEnd('0')
    }
}
