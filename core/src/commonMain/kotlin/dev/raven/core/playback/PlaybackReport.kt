package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.isBlank
import dev.raven.core.model.MediaItem
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.StreamKind

/**
 * A plain-text report for working out a playback problem: the app and device, what the device
 * reports and what Raven allows from it, the file's streams, what the server decided and why,
 * and what the player did. Sent to the user's own Jellyfin server as a client log; no tokens.
 * English on purpose (a copied-out report); the shared text in it is read through [render]'s `say`.
 */
data class PlaybackReport(
    val app: String,
    val version: String,
    val createdAt: String,
    val caps: DeviceCapabilities,
    val settings: PlaybackSettings,
    val item: MediaItem? = null,
    val plan: PlaybackPlan? = null,
    val videoDecoder: String? = null,
    val audioDecoder: String? = null,
    /** The player's recent events, oldest first. */
    val events: List<String> = emptyList(),
    val error: String? = null,
    /** How smoothly the player's screen drew, by what was open ([FrameStats.lines]). */
    val uiFrames: List<String> = emptyList(),
    /** How smoothly each of the app's screens drew since it started, by screen ([FrameStats.lines]). */
    val screenFrames: List<String> = emptyList(),
    /** The display's refresh rate as the report was made, and whether Raven is holding it at a film's rate (null where unknown). */
    val display: DisplayNow? = null,
    /** The picture's path as the player knows it (what arrived, its range, how it's shown), for the summary. */
    val video: VideoPath? = null,
    /** Raven asked the server to convert it all, or these formats, for this play. */
    val forcedConversion: Boolean = false,
    val convertedParts: Set<String> = emptySet(),
    /** What changed each format's choice, and when ([FormatHistory.lines]). */
    val formatHistory: List<String> = emptyList(),
) {
    /** The report as text, [say] reading shared text ([Words]) in English (app-core's `Words.string()`). */
    suspend fun render(say: suspend (Words) -> String): String = buildString {
        line("$app $version playback report, $createdAt")
        line("Device: ${caps.model}, display ${caps.displayWidth}x${caps.displayHeight}")
        line()

        plan?.let { p ->
            // What the TV check saw and whether it's a Fire TV word how HDR reaches the display.
            val path = video?.copy(
                tvShowedHdr = settings.deviceCheck?.seen?.let(TvCheck::showedHdr) == true,
                fireTv = caps.model.startsWith("Amazon", ignoreCase = true),
            )
            val lines = PlaybackSummary(p, caps, settings, path, videoDecoder, forcedConversion, convertedParts, say).lines()
            if (lines.isNotEmpty()) {
                section("Summary of the picture")
                lines.forEach { line(it) }
                line()
            }
        }

        item?.let { i ->
            section("Item")
            line("${i.displayTitle}${i.episodeLabel?.let { " $it" }.orEmpty()} (${i.kind}, id ${i.id})")
            line()
        }

        plan?.let { p ->
            section("Server decision")
            line("Method: ${p.method}")
            if (p.transcodeReasons.isNotEmpty()) line("Reasons: ${p.transcodeReasons.joinToString(", ")}")
            line("Container: ${p.source.container ?: "?"}, bitrate ${p.source.bitrate?.let { "${it / 1000} kbps" } ?: "?"}")
            line("Audio index: ${p.audioIndex ?: "default"}, subtitle index: ${p.subtitleIndex}")
            line("URL: ${redact(p.url)}")
            line()
            section("File streams")
            p.source.streams.forEach { s ->
                val parts = listOfNotNull(
                    s.codec, s.profile,
                    s.width?.let { w -> s.height?.let { h -> "${w}x$h" } },
                    s.bitDepth?.let { "$it-bit" }, s.rangeType, s.frameRate?.let { "$it fps" },
                    CodecLevels.describeStream(s)?.let { say(it) },
                    s.channelLayout ?: s.channels?.let { "$it ch" },
                    s.language, s.delivery?.name?.lowercase(),
                    "default".takeIf { s.isDefault }, "forced".takeIf { s.isForced }, "external".takeIf { s.isExternal },
                )
                line("#${s.index} ${s.kind}: ${parts.joinToString(", ")}" + (s.title?.let { "  ($it)" } ?: ""))
            }
            line()
        }

        if (videoDecoder != null || audioDecoder != null) {
            section("Decoders in use")
            videoDecoder?.let { line("Video: ${Decoders.tierOf(it).name.lowercase()} ($it)") }
            audioDecoder?.let { line("Audio: ${Decoders.tierOf(it).name.lowercase()} ($it)") }
            line()
        }

        section("What this device reports")
        caps.video.values.sortedBy { it.codec }.forEach { v ->
            val name = if (v.decoderName == DeviceCapabilities.SOFTWARE_VIDEO_DECODER) "Raven's decoder" else v.decoderName // English on purpose: report
            line("Video ${v.codec}: $name (${if (v.hardware) "hardware" else "software"}), up to ${v.maxWidth}x${v.maxHeight}, ${if (v.tenBit) "10-bit" else "8-bit"}" +
                (CodecLevels.describeDecoder(v)?.let { ", $it" } ?: "") +
                if (v.softwareTenBit) ", plus 10-bit in software (FFmpeg) up to ${CapabilityRules.SOFTWARE_MAX_HEIGHT}p" else "")
        }
        caps.audio.values.sortedBy { it.codec }.forEach { a ->
            line("Audio ${a.codec}: decoded by ${a.decoder?.let { say(Decoders.describeReported(it)).replaceFirst("This device's", "this device's") } ?: "nothing here"}, passthrough ${if (a.passthrough) "yes (the TV or receiver can decode it)" else "no"}")
        }
        line("Also passed through untouched: ${caps.passthroughExtras.sorted().joinToString(", ").ifEmpty { "none (DTS-HD goes out as its DTS core, Atmos in E-AC-3 as plain E-AC-3)" }}")
        line("HDR on the display: ${caps.hdr.sorted().joinToString(", ").ifEmpty { "none" }}")
        if (caps.dolbyVisionProfiles.isNotEmpty()) line("Dolby Vision decoder profiles: ${caps.dolbyVisionProfiles.sorted().joinToString(", ")}")
        line()

        section("What Raven allows (sent to the server)")
        CapabilityRules.videoLimits(caps, settings).forEach { l ->
            line("Video ${l.codec}: up to ${l.maxWidth}x${l.maxHeight}, ${if (l.tenBit) "10-bit" else "8-bit"}" + listOfNotNull(
                l.maxLevel?.let { "level ${CodecLevels.label(l.codec, it)}" + (if (l.limitsAbove > 0) " above ${l.limitsAbove}p" else "") },
                l.refs1080?.let { "$it ref frames above 720p" }, l.refs720?.let { "$it at 720p" },
                l.fps4k?.let { "${formatFps(it)} fps above 1080p" }, l.fps1080?.let { "${formatFps(it)} fps at 1080p" },
            ).joinToString("") { ", $it" })
        }
        CapabilityRules.videoCodecs(caps, settings).filterNot { it.allowed }.takeIf { it.isNotEmpty() }
            ?.let { off -> line("Video codecs not allowed (the server converts them): ${off.joinToString(", ") { it.id }}") }
        line("Audio: ${CapabilityRules.audioCodecs(caps, settings).filter { it.allowed }.joinToString(", ") { it.id }}")
        line("Ranges shown as they are: ${CapabilityRules.allowedRangeTypes(caps, settings).joinToString(", ")}")
        line("Max bitrate ${settings.maxBitrate / 1_000_000} Mbps, max resolution ${settings.maxResolution.name}, direct play ${settings.allowDirectPlay}, direct stream ${settings.allowDirectStream}")
        settings.wiringNow?.let { w -> line("Connected: ${w.wiring.name}${if (w.earc == true) " eARC" else if (w.earc == false) " ARC" else ""} (${w.source.name}${w.why.takeIf { !it.isBlank }?.let { ", " + say(it) } ?: ""})") }
        line("Match frame rate: ${settings.frameRateMatch.name}" + (if (settings.frameRateMatch == FrameRateMatch.ALWAYS) ", stay at film's rate ${settings.refreshHold.name}" else "") + ". Tunneled playback ${if (settings.tunneling) "on" else "off"}, server deinterlaces ${if (settings.deinterlaceOnServer) "on" else "off"}, server converts at ${settings.convertSize.name}, audio sync ${settings.audioDelayMs} ms, sound ${SoundMode.of(settings).name}, 3D: ${settings.threeD.name}")
        display?.let { line("Display now: ${it.describe()}") }
        display?.pages()?.let { line("Pages drawn at: $it") }
        line("Conversions asked for: ${dev.raven.core.jellyfin.JellyfinDeviceProfile.conversionSummary(caps, settings)}. HEVC only where the server allows encoding it.")
        line("Dolby Vision profile 7 plays ${CapabilityRules.profile7(caps, settings).name}")
        if (settings.overrides.isNotEmpty()) line("Format choices: ${settings.overrides.entries.joinToString(", ") { "${it.key}=${it.value.name}" }}")
        caps.audio.keys.sorted().filter { FormatChoices.audioChoice(settings, it) != AudioChoice.AUTOMATIC }.takeIf { it.isNotEmpty() }?.let { ids ->
            line("Audio format choices: " + ids.map { id ->
                "$id ${say(FormatChoices.audioChoice(settings, id).label)}" + (FormatChoices.setByWords(settings, id)?.let { " (${say(it)})" } ?: "")
            }.joinToString("; "))
        }
        if (settings.codecMaxHeight.isNotEmpty()) line("Height limits: ${settings.codecMaxHeight}")
        if (settings.codecMaxLevel.isNotEmpty()) line("Level limits: " + settings.codecMaxLevel.entries.joinToString { "${it.key} ${CodecLevels.label(it.key, it.value)}" })
        if (settings.codecMaxRefs.isNotEmpty()) line("Reference-frame limits: ${settings.codecMaxRefs}")
        if (settings.eightBitOnly.isNotEmpty()) line("8-bit only: ${settings.eightBitOnly.joinToString(", ")}")
        if (settings.tenBitAllowed.isNotEmpty()) line("10-bit allowed by test: ${settings.tenBitAllowed.joinToString(", ")}")
        line()

        if (formatHistory.isNotEmpty()) {
            section("Changes to format choices")
            formatHistory.forEach { line(it) }
            line()
        }

        error?.let {
            section("Error")
            line(it)
            line()
        }

        if (uiFrames.isNotEmpty()) {
            section("Screen drawing")
            uiFrames.forEach { line(it) }
            line()
        }

        if (screenFrames.isNotEmpty()) {
            section("Screen drawing across the app")
            screenFrames.forEach { line(it) }
            line()
        }

        if (events.isNotEmpty()) {
            section("Player events")
            events.forEach { line(it) }
        }
    }

    private fun StringBuilder.line(text: String = "") { append(text).append('\n') }
    private fun StringBuilder.section(title: String) { line("== $title ==") }

    companion object {
        /** Query parameters that carry credentials, dropped from any URL in a report. */
        private val SECRET_PARAMS = Regex("([?&])(api_key|apikey|accesstoken|access_token|token|X-Emby-Token|X-MediaBrowser-Token)=[^&]*", RegexOption.IGNORE_CASE)

        fun redact(url: String): String = url.replace(SECRET_PARAMS, "$1$2=<removed>")

        /** Which streams a plan carries, for an event line ([say] as in [render]). */
        suspend fun streamSummary(plan: PlaybackPlan, say: suspend (Words) -> String): String = plan.source.streams
            .filter { it.kind == StreamKind.VIDEO || it.kind == StreamKind.AUDIO }
            .map { s -> listOfNotNull(s.kind.name.lowercase(), s.codec, s.bitDepth?.let { b -> "$b-bit" }, s.rangeType, s.frameRate?.let { f -> "${formatFps(f)} fps" }, CodecLevels.describeStream(s)?.let { say(it) }).joinToString(" ") }
            .joinToString("; ")
    }
}

/** The display's refresh rate now ([hz]), and whether Raven asked for that mode to suit a film ([keptForFilm]) rather than the TV's own. */
data class DisplayNow(
    val hz: Float,
    val keptForFilm: Boolean,
    /** The size of the app's own canvas in pixels (what pages are drawn at), 0 where unknown. */
    val drawnWidth: Int = 0,
    val drawnHeight: Int = 0,
    /** The size of the mode the display is in, 0 where unknown. */
    val modeWidth: Int = 0,
    val modeHeight: Int = 0,
) {
    /**
     * "1920x1080, scaled up by the device to the display's 3840x2160" or "3840x2160, the display's own
     * size": whether pages (and their pictures) reach the screen at its full resolution. English on
     * purpose: a copied-out report.
     */
    fun pages(): String? {
        if (drawnWidth <= 0 || drawnHeight <= 0) return null
        val drawn = "${drawnWidth}x$drawnHeight"
        return when {
            modeWidth <= 0 || modeHeight <= 0 -> drawn
            drawnWidth >= modeWidth && drawnHeight >= modeHeight -> "$drawn, the display's own size"
            else -> "$drawn, scaled up by the device to the display's ${modeWidth}x$modeHeight"
        }
    }

    /** "23.976 Hz, kept at a film's rate by Raven" or "60 Hz, the TV's own rate". */
    fun describe(): String {
        val rate = ((hz * 1000).toLong() / 1000.0).toString().trimEnd('0').trimEnd('.')
        return "$rate Hz, " + if (keptForFilm) "kept at a film's rate by Raven (menus refresh at this rate too)" else "the TV's own rate"
    }
}
