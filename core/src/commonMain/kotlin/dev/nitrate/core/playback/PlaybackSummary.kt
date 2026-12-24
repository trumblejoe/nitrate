package dev.nitrate.core.playback

import dev.nitrate.core.jellyfin.ProfileCheck
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.words.Words

/**
 * The picture's way from the file to the display in a few plain lines, at the top of a playback
 * report: what the file is, what the server did and why, what arrived, who decoded it, HDR or SDR
 * at each step, and, where HDR became SDR, which step did it and why. Built from the same facts as
 * the player's Info ([VideoPath]) and its trail. English on purpose, like the report it's in.
 */
class PlaybackSummary(
    private val plan: PlaybackPlan,
    private val caps: DeviceCapabilities,
    private val settings: PlaybackSettings,
    private val video: VideoPath? = null,
    private val decoder: String? = null,
    /** Nitrate asked the server to convert the whole title (it failed as it is, or the user chose to). */
    private val forced: Boolean = false,
    /** The formats Nitrate asked the server to convert this time. */
    private val convertedParts: Set<String> = emptySet(),
    private val say: suspend (Words) -> String,
) {
    private val file: MediaStream? = plan.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
    private val converted = pictureConverted(plan, video?.serverReport)
    private val range = file?.rangeType?.takeIf { it != "Unknown" }
    private val fileHdr = range != null && range != "SDR" && range != "DOVIWithSDR"
    private val received = video?.inRange
    private val nitrate = caps.engine == PlayerEngine.MEDIA3 && decoder?.let(Decoders::tierOf) == DecoderTier.NITRATE_SOFTWARE

    /** The range the picture leaves this device in, as far as Nitrate can tell; null when it can't. */
    private val sent: String? = when {
        received == null -> null
        received == "SDR" || nitrate || video?.toneMapped == true -> "SDR"
        caps.engine == PlayerEngine.MEDIA3 -> received
        else -> video?.outRange
    }

    suspend fun lines(): List<String> {
        val f = file ?: return emptyList()
        return listOfNotNull(
            "File: " + listOfNotNull(
                codecLabel(f.codec), f.profile, f.bitDepth?.let { "$it-bit" }, size(f.width, f.height),
                f.frameRate?.let { "${formatFps(it)} fps" }, fileRange(f) ?: "HDR or SDR not known",
            ).joinToString(", "),
            "Server: " + server(),
            "Received: " + received(f),
            "Decoded by: " + decoded(),
            "Range: " + listOfNotNull(
                "file " + (fileRange(f) ?: "not known"), "received " + (received ?: "not known"), "sent on as " + (sent ?: "not known"),
            ).joinToString(" -> "),
            "HDR: " + hdr(f),
            video?.let { v -> "Dropped pictures: ${v.droppedFrames}" + (v.playedMs?.let { " in ${time(it)} of playing" } ?: "") },
            video?.pace?.let { "Keeping up: " + it.line(f.frameRate) },
        )
    }

    private suspend fun server(): String {
        val what = when {
            plan.method == PlayMethod.DIRECT_PLAY -> return "sends the file as it is"
            plan.method == PlayMethod.DIRECT_STREAM -> "repackages the file, the picture untouched"
            !converted -> "converts other parts only, the picture untouched"
            else -> "converts the picture" + (video?.convertingTo?.let { ", asked for ${say(it)}" } ?: "")
        }
        return listOfNotNull(what, reasons().takeIf { it.isNotEmpty() }?.let { "because $it" }).joinToString(", ") +
            (video?.serverReport?.let { ". It reports: ${say(it.describe(file?.frameRate))}" } ?: "")
    }

    /** Why the server converts or repackages: its own reasons, and Nitrate's asking for it. */
    private suspend fun reasons(): String = (
        plan.transcodeReasons.map { say(PlaybackTrail.reasonText(it)) } + listOfNotNull(
            "Nitrate asked for a conversion (the file failed to play as it is, or it was chosen)".takeIf { forced },
            "Nitrate asked for ${convertedParts.sorted().joinToString(", ") { codecLabel(it) }} to be converted this time".takeIf { convertedParts.isNotEmpty() },
        )
    ).joinToString("; ")

    private fun received(f: MediaStream): String {
        val v = video ?: return "not known (this player does not say)"
        // Untouched by the server, the file's own depth; converted, only what arrived says.
        val bits = v.inBits ?: f.bitDepth.takeIf { !converted }
        val parts = listOfNotNull(v.inCodec?.let(::codecLabel), bits?.let { "$it-bit" }, size(v.inWidth, v.inHeight), received)
        return if (received == null) "nothing yet" else parts.joinToString(", ")
    }

    private suspend fun decoded(): String {
        val name = decoder ?: return "nothing yet"
        // Other players' decoders are already in words.
        if (caps.engine != PlayerEngine.MEDIA3) return name
        return say(Decoders.describe(name)) + (video?.decoderWhy?.let { ". ${say(it)}" } ?: "")
    }

    /** Whether HDR stayed HDR; where it didn't, the step that made it SDR and why. */
    private suspend fun hdr(f: MediaStream): String {
        if (range == null) return "the server does not say whether the file is HDR" + (received?.let { "; $it arrived" } ?: "")
        if (!fileHdr) return if (received == null || received == "SDR") "none: the file is SDR" else "the server lists the file as SDR, but $received arrived"
        val v = video
        if (v == null || received == null) return "the file is HDR; not known what became of it"
        val notDolbyVision = dolbyVisionLost(v)?.let { " ($it)" }.orEmpty()
        return when {
            received == "SDR" && converted -> "became SDR on the server" + serverToneMapping(v) + ", because ${serverWhy(v)}"
            received == "SDR" -> "the server left the picture untouched, but it arrived without its HDR marking, so it is shown as SDR and its colours may look washed out"
            nitrate -> "became SDR in Nitrate's decoder, because it gives only 8-bit SDR pictures and does not tone-map; the colours may look washed out$notDolbyVision"
            v.toneMapped == true -> "became SDR in this device's decoder, which tone-mapped it, because ${notShown() ?: "HDR to SDR is set to this device"}$notDolbyVision"
            caps.engine != PlayerEngine.MEDIA3 -> when (sent) {
                null -> "reached the player as $received; the player shows HDR on an HDR display and tone-maps it on others, and does not say which"
                "SDR" -> "became SDR in the player, which tone-mapped it, because it is drawing for an SDR display"
                else -> "stayed HDR ($sent)"
            }
            else -> "stayed HDR as far as this device" + (if (converted) ", through the server's conversion" else "") + ": " +
                (v.hdrShown()?.let { say(it) } ?: "sent on as $received; the display's HDR is not known") + notDolbyVision
        }
    }

    /** Where on the server it was tone-mapped, as the Companion reads it; nothing when it can't be told. */
    private suspend fun serverToneMapping(v: VideoPath): String {
        val report = v.serverReport ?: return ""
        report.toneMapPlace?.let { return ", tone-mapped on ${say(it)}" }
        return if (report.parts != null) " without tone mapping (its colours may look washed out)" else ""
    }

    private suspend fun serverWhy(v: VideoPath): String {
        if ("VideoRangeTypeNotSupported" in plan.transcodeReasons) return notShown()
            ?: "only Nitrate's decoder takes this file here, and it does not output HDR".takeIf { file?.let { ProfileCheck.nitrateWouldDecode(it, caps, settings) } == true }
            ?: "the HDR format is not allowed for this device"
        val carries = when {
            v.inCodec == "h264" -> "its H.264 carries no HDR"
            (v.inBits ?: 8) <= 8 -> "it sends 8-bit, which carries no HDR"
            else -> "the server made it SDR"
        }
        return "the picture was converted for another reason (${reasons().ifEmpty { "the server gave none" }}) and $carries"
    }

    /** Why this file's HDR isn't shown as it is here: a choice in Formats, or what the display reports. */
    private suspend fun notShown(): String? = ProfileCheck.rangeCauses(range, caps, settings)?.let { say(it) }

    /** Dolby Vision that went on as HDR10 or HLG, and why. */
    private suspend fun dolbyVisionLost(v: VideoPath): String? {
        if (range?.startsWith("DOVI") != true || received == "Dolby Vision" || received == "SDR" || caps.engine != PlayerEngine.MEDIA3) return null
        val why = ProfileCheck.rangeCauses("DOVI", caps, settings)?.let { say(it) }
            ?: "profile 7 played as its base layer".takeIf { v.profile7 == Profile7Playback.BASE_LAYER }
        return "Dolby Vision went on as $received" + (why?.let { ", because $it" } ?: "")
    }

    /** "Dolby Vision (profile 8) with HDR10", "HDR10+", "SDR"; null when the server doesn't say. */
    private fun fileRange(f: MediaStream): String? {
        val r = range ?: return null
        if (!r.startsWith("DOVI")) return if (r == "HDR10Plus") "HDR10+" else r
        val base = when {
            "HDR10Plus" in r -> "HDR10+"
            "HDR10" in r || r == "DOVIWithEL" -> "HDR10"
            "HLG" in r -> "HLG"
            r == "DOVIWithSDR" -> "SDR"
            else -> null
        }
        return "Dolby Vision" + (f.dvProfile?.let { " (profile $it)" } ?: "") + (base?.let { " with $it" } ?: "")
    }

    private fun size(w: Int?, h: Int?) = if (w != null && h != null && w > 0 && h > 0) "${w}x$h" else null

    private fun time(ms: Long): String = (ms / 1000).let { s -> if (s < 60) "$s s" else "${s / 60} min ${s % 60} s" }

    companion object {
        /** The bits a picture's codec string names ("avc1.6E0028" → 10, "hvc1.1.6.L120.90" → 8); null when it doesn't say. */
        fun bitsOf(codecs: String?): Int? {
            val parts = codecs?.substringBefore(',')?.trim()?.split('.') ?: return null
            return when (parts[0].lowercase()) {
                "avc1", "avc3" -> when (parts.getOrNull(1)?.take(2)?.uppercase()) {
                    "42", "4D", "58", "64" -> 8
                    "6E" -> 10
                    else -> null
                }
                "hvc1", "hev1" -> when (parts.getOrNull(1)?.trimStart('A', 'B', 'C')) { "1" -> 8; "2" -> 10; else -> null }
                "dvh1", "dvhe" -> 10
                "av01", "vp09" -> parts.getOrNull(3)?.toIntOrNull()
                else -> null
            }
        }
    }
}

/** Whether the server converts the picture itself (its own [report] knows best), not only the sound or the container. */
internal fun pictureConverted(plan: PlaybackPlan?, report: ServerConversion?): Boolean {
    if (plan?.method != PlayMethod.TRANSCODE) return false
    report?.videoDirect?.let { return !it }
    if (plan.transcodeReasons.isEmpty()) return true
    return plan.transcodeReasons.any { it.startsWith("Subtitle") } || ConversionSize.pictureReason(plan.transcodeReasons)
}
