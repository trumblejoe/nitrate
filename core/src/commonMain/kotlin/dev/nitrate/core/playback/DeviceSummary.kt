package dev.nitrate.core.playback

import kotlinx.serialization.Serializable

@Serializable
data class SummaryLine(val label: String, val value: String)

@Serializable
data class SummaryTitle(val itemId: String, val name: String, val delivery: String, val reason: String? = null)

/** The sound output a device plays through, as it describes itself ([SoundOutput]). */
@Serializable
data class OutputFacts(
    /** The HDMI device's own name ("DENON-AVR"), empty when it gives none. */
    val name: String,
    /** "HDMI", "HDMI eARC", "Bluetooth"… */
    val kind: String,
    val maxChannels: Int? = null,
    /** What it says it takes untouched ([SoundOutput.claims]). */
    val claims: List<String> = emptyList(),
    /** Its model as the user chose or typed it ([PlaybackSettings.receiverModels]), empty when not said. */
    val model: String = "",
    /** What the HDMI device's EDID says, where this box lets Nitrate read it. */
    val reported: EdidFacts? = null,
    /** The networked receiver's firmware, where it says ([dev.nitrate.core.setup.Checkup.VERSION_RECEIVER]). */
    val firmware: String = "",
    /** How the box is wired ([Wiring.key]: "tv", "tv-receiver", "receiver-tv"), empty when not known. */
    val wiring: String = "",
) {
    companion object {
        fun of(o: SoundOutput, model: String = "", reported: EdidFacts? = null, firmware: String = "", wiring: Wiring? = null) =
            OutputFacts(o.name.trim(), o.kind.label, o.maxChannels, o.claims, model.trim(), reported, firmware.trim().take(40), wiring?.key.orEmpty())
    }
}

/**
 * What a device's picture side is like, for its admin and (when shared) Nitrate's shared receiver
 * database: the HDR its display reports, its Dolby Vision decoder profiles, the display's refresh
 * rates, its frame-rate matching, and what it has the server convert.
 */
@Serializable
data class PictureFacts(
    /** HDR formats Android reports for the display ("HDR10", "HDR10Plus", "HLG", "DOVI"). */
    val hdr: List<String> = emptyList(),
    val dolbyVision: List<Int> = emptyList(),
    /** The display's refresh rates at its current size ("23.976", "50", "59.94"…). */
    val rates: List<String> = emptyList(),
    /** Match frame rate's choice ("Seamless only", "Always", "Off"). */
    val frameRateMatch: String = "",
    val choices: PictureChoices = PictureChoices(),
    /** The TV's model as the user chose or typed it ([PlaybackSettings.tvModel]). */
    val tv: String = "",
    /** The playback test's HDR to SDR finding: "HDR10"/"HLG" → whether this device's decoder turned it into SDR ([ToneMapping.proven]); only kinds it tried. */
    val toneMaps: Map<String, Boolean> = emptyMap(),
    /**
     * What HDR the TV takes from devices, measured with nothing between ([tvHdrOf]): "none", kinds
     * joined by commas ("HDR10,HLG"), or empty when not known. Shared so others with the same TV
     * know without testing.
     */
    val tvHdr: String = "",
) {
    companion object {
        fun of(caps: DeviceCapabilities, settings: PlaybackSettings, display: DisplaySnapshot?) = PictureFacts(
            hdr = caps.hdr.sorted(),
            dolbyVision = caps.dolbyVisionProfiles.sorted(),
            rates = display?.let { d ->
                d.modes.filter { it.width == d.current.width && it.height == d.current.height }
                    .map { rateLabel(it.refreshRate) }.distinct().sortedBy { it.toDoubleOrNull() ?: 0.0 }
            }.orEmpty(),
            frameRateMatch = settings.frameRateMatch.label,
            choices = PictureChoices.of(settings),
            tv = settings.tvModel,
            toneMaps = ToneMapping.Transfer.entries.mapNotNull { t ->
                ToneMapping.proven(settings.deviceCheck, t)?.let { (if (t == ToneMapping.Transfer.PQ) "HDR10" else "HLG") to it }
            }.toMap(),
            tvHdr = tvHdrOf(settings, caps),
        )

        /**
         * The TV's own HDR from devices: the straight-in test's reading, else what the screen offers
         * when the box is plugged straight into the TV; empty otherwise (through a receiver the
         * answer may be the receiver's).
         */
        fun tvHdrOf(settings: PlaybackSettings, caps: DeviceCapabilities?): String {
            val kinds = settings.straightIn?.hdr?.map(::hdrId)
                ?: caps?.hdr?.takeIf { settings.wiringNow?.wiring == Wiring.TV }?.toList()
                ?: return ""
            val known = kinds.filter { it in HDR_IDS }.distinct().sorted()
            return if (kinds.isEmpty()) "none" else known.joinToString(",")
        }

        private val HDR_IDS = setOf("HDR10", "HLG", "DOVI", "HDR10Plus")

        /** Display names ("Dolby Vision", "HDR10+") to the ids shared records use. */
        fun hdrId(name: String): String = when (name) { "Dolby Vision" -> "DOVI"; "HDR10+" -> "HDR10Plus"; else -> name }

        /** "23.976", "24", "59.94": to three places, no trailing zeros. */
        fun rateLabel(hz: Float): String {
            val thousandths = kotlin.math.round(hz * 1000.0).toLong()
            val whole = thousandths / 1000
            val part = (thousandths % 1000).toString().padStart(3, '0').trimEnd('0')
            return if (part.isEmpty()) whole.toString() else "$whole.$part"
        }
    }
}

/** What a device has the server convert for its picture ([PlaybackSettings] overrides, 10-bit and height limits). */
@Serializable
data class PictureChoices(
    /** Formats set to Server converts (codecs, "range:DOVI"…). */
    val serverConverts: List<String> = emptyList(),
    /** Codecs converted when 10-bit. */
    val eightBitOnly: List<String> = emptyList(),
    /** Codecs converted above a height. */
    val heightLimits: Map<String, Int> = emptyMap(),
) {
    companion object {
        fun of(s: PlaybackSettings) = PictureChoices(
            serverConverts = s.overrides.filterValues { it == Override.NEVER }.keys.filter { it.startsWith("range:") || it in DeviceCapabilities.VIDEO_CODECS }.sorted(),
            eightBitOnly = s.eightBitOnly.sorted(),
            heightLimits = s.codecMaxHeight.entries.sortedBy { it.key }.associate { it.key to it.value },
        )
    }
}

/** How a device sends sound, where another device on the same receiver could do the same. */
@Serializable
data class SoundChoices(
    /** Codecs decoded here rather than sent untouched ([PlaybackSettings.decodeHere]). */
    val decodeHere: List<String> = emptyList(),
    /** DTS-HD sent as its DTS core ([PlaybackSettings.dtsCoreOnly]). */
    val dtsCoreOnly: Boolean = false,
) {
    val isEmpty: Boolean get() = decodeHere.isEmpty() && !dtsCoreOnly

    companion object {
        fun of(s: PlaybackSettings) = SoundChoices(s.decodeHere.sorted(), s.dtsCoreOnly)
    }
}

@Serializable
data class SummaryTest(
    val itemId: String,
    val name: String,
    val summary: String,
    val ok: Boolean,
    val answers: List<SummaryLine> = emptyList(),
    val differences: List<String> = emptyList(),
)

/**
 * One device's playback summary for its household's admin (Companion feature `devices`): how its
 * library plays there (counts and the titles converted), its settings that decide it, what Android
 * reports for HDR, its test plays and what its user saw at the TV and receiver. Each device sends
 * its own; only admins read them all ([HouseholdDevice]).
 */
@Serializable
data class DeviceSummary(
    val deviceName: String,
    val model: String,
    val app: String,
    val atMs: Long,
    val library: String? = null,
    val settings: List<SummaryLine> = emptyList(),
    val displayHdr: List<String> = emptyList(),
    val counts: List<SummaryLine> = emptyList(),
    val converted: List<SummaryTitle> = emptyList(),
    val tests: List<SummaryTest> = emptyList(),
    val seen: List<SummaryLine> = emptyList(),
    /** How real plays went per sound output and way out ([PlayTrouble.summaryLines]). */
    val plays: List<SummaryLine> = emptyList(),
    /** The sound output it plays through now, and what it claims. */
    val output: OutputFacts? = null,
    /** How it sends sound there ([ReceiverFixes]). */
    val sound: SoundChoices = SoundChoices(),
    /** The phone's audio sync check per output: label → "Sound … · Picture …" ([AvSync.summary]). */
    val measured: List<SummaryLine> = emptyList(),
    /** What the phone measured on this sound output, as numbers (never values taken from the shared database). */
    val delays: MeasuredDelays? = null,
    /** The picture side ([PictureFacts]). */
    val picture: PictureFacts? = null,
    /** The Checkup's due checks here: check → why ([dev.nitrate.core.setup.Checkup.summaryLines]). */
    val checkup: List<SummaryLine> = emptyList(),
    /** Formats where Android, the HDMI report and the checks disagree: format → what disagrees ([DevicePlays]). */
    val formats: List<SummaryLine> = emptyList(),
    /** How real plays went here over the last 30 days ([PlayQuality.lines]): starts, buffering, conversions. */
    val quality: List<SummaryLine> = emptyList(),
) {
    companion object {
        /** Most converted titles kept, so the summary stays small. */
        const val MAX_TITLES = 400

        /** Before a decode clip's title in [seen] ("Decode · AV1"). */
        const val DECODE_LABEL = "Decode · "

        fun build(
            deviceName: String,
            model: String,
            app: String,
            atMs: Long,
            caps: DeviceCapabilities,
            settings: PlaybackSettings,
            overview: PlaybackOverview?,
            tests: Collection<TestPlayResult>,
            output: SoundOutput? = null,
            display: DisplaySnapshot? = null,
            reported: EdidFacts? = null,
            checkup: List<SummaryLine> = emptyList(),
        ): DeviceSummary = DeviceSummary(
            checkup = checkup,
            formats = DevicePlays.rows(caps, settings).mapNotNull { r -> r.disagreement?.let { SummaryLine(r.name, it) } },
            quality = PlayQuality.lines(settings.playQuality, atMs),
            deviceName = deviceName,
            model = model,
            app = app,
            atMs = atMs,
            library = overview?.library,
            settings = PlaybackOverview.settingsSummary(settings).map { (k, v) -> SummaryLine(k, v) },
            displayHdr = caps.hdr.sorted(),
            counts = overview?.let { o -> OverviewFilter.entries.map { SummaryLine(it.label, o.count(it).toString()) } }.orEmpty(),
            converted = overview?.entries.orEmpty()
                .filter { it.prediction.delivery == PredictedDelivery.CONVERTED || it.prediction.delivery == PredictedDelivery.SOUND_CONVERTED }
                .take(MAX_TITLES)
                .map { SummaryTitle(it.item.id, it.name, it.prediction.delivery.label, it.prediction.reasons.firstOrNull()) },
            tests = tests.sortedByDescending { it.atMs }.take(50).map { t ->
                SummaryTest(
                    t.itemId, t.name, t.summary, t.ok,
                    answers = TestPlay.questions(t).mapNotNull { q -> t.answers[q.id]?.let { SummaryLine(q.text.substringBefore("?") + "?", it.label) } },
                    differences = t.trail?.differences.orEmpty(),
                )
            },
            seen = settings.deviceCheck?.seen.orEmpty().values.sortedBy { it.title }.map { s ->
                SummaryLine(
                    if (s.format in TvCheck.DECODE_FORMATS) "${DECODE_LABEL}${s.title}" else if (s.format == TvCheck.BLACK_LEVEL || s.format == TvCheck.FILM_GRAIN) "Look · ${s.title}" else s.title,
                    s.answer.label + (s.passthrough?.let { if (it) " (sent untouched)" else " (decoded on the device)" } ?: "") + (s.receiver?.let { " · receiver said $it" } ?: "") +
                        (s.decoder?.let { " · ${TvCheck.decoderKind(it)} ($it)" } ?: "") + (s.dropped?.takeIf { it > 0 }?.let { " · $it frames dropped" } ?: "") + (s.error?.let { " · $it" } ?: ""),
                )
            },
            plays = PlayTrouble.summaryLines(settings),
            output = output?.let {
                OutputFacts.of(it, settings.receiverModels[it.key].orEmpty(), reported,
                    settings.versions[dev.nitrate.core.setup.Checkup.VERSION_RECEIVER]?.version?.takeIf { _ -> settings.receiver != null }.orEmpty(),
                    settings.wiringNow?.wiring)
            },
            sound = SoundChoices.of(settings),
            measured = settings.measuredSync.values.sortedBy { it.label }.map { SummaryLine(
                    it.label + (if (it.shared > 0) " · shared start" else if (it.base != 0) " · HDMI report" else ""),
                    listOfNotNull(it.base.takeIf { b -> b != 0 }?.let { b -> "All ${AvSync.signed(b)}" }, AvSync.summary(it.sound, it.picture).takeIf { s -> s.isNotEmpty() }).joinToString(" · "),
                ) },
            delays = output?.let { o -> settings.measuredSync[AvSync.deviceKey(o.key, tunneled = false)] }
                ?.takeIf { it.byPhone && (it.sound.isNotEmpty() || it.picture.isNotEmpty()) }
                ?.let { MeasuredDelays(it.sound, it.picture) },
            picture = PictureFacts.of(caps, settings, display),
        )
    }
}

/** A household device's latest summary, as the server keeps it. */
data class HouseholdDevice(
    val userId: String,
    val userName: String,
    val deviceId: String,
    val deviceName: String,
    val atMs: Long,
    /** Null when it came from an app that sends something this one can't read. */
    val summary: DeviceSummary?,
    /** When an admin last asked it to run its checks, if ever. */
    val checkupAskedMs: Long? = null,
) {
    /** Picture or sound converted: the count from its overview, when it read one. */
    val convertedCount: Int?
        get() = summary?.counts?.filter { it.label == OverviewFilter.PICTURE.label || it.label == OverviewFilter.SOUND.label }
            ?.takeIf { it.isNotEmpty() }?.sumOf { it.value.toIntOrNull() ?: 0 }

    /** What stands out: tests not as predicted, things not seen at the TV or receiver. */
    val problems: List<String>
        get() = buildList {
            val s = summary ?: return@buildList
            s.tests.filter { !it.ok }.forEach { add("${it.name}: ${it.summary}") }
            // A format whose check disagrees with Android is said once, as the disagreement (what's set, and why it matters).
            val disagreed = s.formats.map { it.label }.toSet()
            s.seen.filter { it.value.startsWith(Answer.NO.label) && it.label !in disagreed }.forEach {
                // Decode clips' lines name their decoder; the others are what the TV or receiver showed.
                add(when {
                    it.label.startsWith(DeviceSummary.DECODE_LABEL) -> "${it.label.removePrefix(DeviceSummary.DECODE_LABEL)}: didn't play smoothly here"
                    it.label.startsWith("Look · ") -> it.label.removePrefix("Look · ").let { l -> if ("grain" in l.lowercase()) "$l: grain not drawn" else "$l: looked wrong (colour range)" }
                    else -> "${it.label}: not seen at the TV or receiver"
                })
            }
            s.plays.filter { ':' in it.value && !it.value.endsWith(": fine") }.forEach { add("${it.label}: ${it.value}") }
            s.checkup.forEach { add("Checkup · ${it.label}: ${it.value}") }
            s.formats.forEach { add("Formats · ${it.label}: ${it.value}") }
            addAll(PlayQuality.problems(s.quality))
        }
}

object Household {
    /** Titles converted on more than one device, most first: worth a version every device plays as it is. */
    fun mostConverted(devices: List<HouseholdDevice>): List<Pair<SummaryTitle, Int>> =
        devices.flatMap { d -> d.summary?.converted.orEmpty().map { d.deviceId to it } }
            .groupBy { it.second.itemId }
            .map { (_, list) -> list.first().second to list.map { it.first }.distinct().size }
            .filter { it.second > 1 }
            .sortedWith(compareByDescending<Pair<SummaryTitle, Int>> { it.second }.thenBy { it.first.name })
}

/** "just now", "5 min ago", "3 h ago", "2 days ago". */
fun agoLabel(atMs: Long, nowMs: Long): String {
    val s = ((nowMs - atMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> "just now"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> "${s / 86_400} day${if (s / 86_400 == 1L) "" else "s"} ago"
    }
}

/** Audio sync the phone measured on one sound output, by way out and by picture ([MeasuredSync]), for the shared receiver database. */
@kotlinx.serialization.Serializable
data class MeasuredDelays(val sound: Map<String, Int> = emptyMap(), val picture: Map<String, Int> = emptyMap())
