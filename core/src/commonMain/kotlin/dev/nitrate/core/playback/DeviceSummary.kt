package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.code
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.joinedAll
import kotlinx.serialization.Serializable

/** One line of a device's summary: [label] and [value]; [problem]: worth the admin's eye. */
@Serializable
data class SummaryLine(val label: Words, val value: Words, val problem: Boolean = false)

@Serializable
data class SummaryTitle(val itemId: String, val name: String, val delivery: Words, val reason: Words? = null)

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
    /** Its brand and model as the user gave them ([Equipment.receiverLabel]), empty when not said. */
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
            OutputFacts(o.name.trim(), o.kind.name, o.maxChannels, o.claims, model.trim(), reported, firmware.trim().take(40), wiring?.key.orEmpty())
    }
}

/**
 * What a device's picture side is like, for its admin: the HDR its display reports, its Dolby
 * Vision decoder profiles, the display's refresh rates, its frame-rate matching, and what it has
 * the server convert.
 */
@Serializable
data class PictureFacts(
    /** HDR formats Android reports for the display ("HDR10", "HDR10Plus", "HLG", "DOVI"). */
    val hdr: List<String> = emptyList(),
    val dolbyVision: List<Int> = emptyList(),
    /** The display's refresh rates at its current size ("23.976", "50", "59.94"…). */
    val rates: List<String> = emptyList(),
    /** Match frame rate's choice ("Seamless only", "Always", "Off"). */
    val frameRateMatch: Words = Words.NONE,
    val choices: PictureChoices = PictureChoices(),
    /** The TV's brand and model as the user gave them ([Equipment.tvLabel]). */
    val tv: String = "",
    /** The playback test's HDR to SDR finding: "HDR10"/"HLG" → whether this device's decoder turned it into SDR ([ToneMapping.proven]); only kinds it tried. */
    val toneMaps: Map<String, Boolean> = emptyMap(),
) {
    companion object {
        fun of(caps: DeviceCapabilities, settings: PlaybackSettings, display: DisplaySnapshot?) = PictureFacts(
            hdr = caps.hdr.sorted(),
            dolbyVision = caps.dolbyVisionProfiles.sorted(),
            rates = display?.let { d ->
                d.modes.filter { it.width == d.current.width && it.height == d.current.height }
                    .map { rateLabel(it.refreshRate) }.distinct().sortedBy { it.toDoubleOrNull() ?: 0.0 }
            }.orEmpty(),
            frameRateMatch = Words.of(settings.frameRateMatch.label),
            choices = PictureChoices.of(settings),
            tv = Equipment.tvLabel(settings),
            toneMaps = ToneMapping.Transfer.entries.mapNotNull { t ->
                ToneMapping.proven(settings.deviceCheck, t)?.let { (if (t == ToneMapping.Transfer.PQ) "HDR10" else "HLG") to it }
            }.toMap(),
        )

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
            serverConverts = s.overrides.filterValues { it == Override.NEVER }.keys.filter { it.startsWith("range:") || it in DeviceCapabilities.VIDEO_CODECS || it == CapabilityRules.H264_422 }.sorted(),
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
    val summary: Words,
    val ok: Boolean,
    val answers: List<SummaryLine> = emptyList(),
    val differences: List<Words> = emptyList(),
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
    /** The picture side ([PictureFacts]). */
    val picture: PictureFacts? = null,
    /** The Checkup's due checks here: check → why ([dev.nitrate.core.setup.Checkup.summaryLines]). */
    val checkup: List<SummaryLine> = emptyList(),
    /** Formats where Android, the HDMI report and the checks disagree: format → what disagrees ([DevicePlays]). */
    val formats: List<SummaryLine> = emptyList(),
    /** How real plays went here over the last 30 days ([PlayQuality.lines]): starts, buffering, conversions. */
    val quality: List<SummaryLine> = emptyList(),
    /** What stands out for the admin ([HouseholdDevice.problems]), worked out as it was built. */
    val problems: List<Words> = emptyList(),
) {
    companion object {
        /** Most converted titles kept, so the summary stays small. */
        const val MAX_TITLES = 400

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
        ): DeviceSummary {
          val formats = DevicePlays.rows(caps, settings).mapNotNull { r -> r.disagreement?.let { SummaryLine(Words.of(r.name), Words.of(it)) } }
          val testLines = tests.sortedByDescending { it.atMs }.take(50).map { t ->
                SummaryTest(
                    t.itemId, t.name, t.summary, t.ok,
                    answers = TestPlay.questions(t).mapNotNull { q -> t.answers[q.id]?.let { SummaryLine(q.text, it.label) } },
                    differences = t.trail?.differences.orEmpty(),
                )
            }
          val plays = PlayTrouble.summaryLines(settings)
          return DeviceSummary(
            checkup = checkup,
            formats = formats,
            quality = PlayQuality.lines(settings.playQuality, atMs),
            deviceName = deviceName,
            model = model,
            app = app,
            atMs = atMs,
            library = overview?.library,
            settings = PlaybackOverview.settingsSummary(settings).map { (k, v) -> SummaryLine(Words.of(k), Words.of(v)) },
            displayHdr = caps.hdr.sorted(),
            counts = overview?.let { o -> OverviewFilter.entries.map { SummaryLine(Words.of(it.label), Words.plain(o.count(it).toString())) } }.orEmpty(),
            converted = overview?.entries.orEmpty()
                .filter { it.prediction.delivery == PredictedDelivery.CONVERTED || it.prediction.delivery == PredictedDelivery.SOUND_CONVERTED }
                .take(MAX_TITLES)
                .map { SummaryTitle(it.item.id, it.name, Words.of(it.prediction.delivery.label), it.prediction.reasons.firstOrNull()) },
            tests = testLines,
            seen = settings.deviceCheck?.seen.orEmpty().values.sortedBy { it.title }.map { s ->
                SummaryLine(
                    when {
                        s.format in TvCheck.DECODE_FORMATS -> words("devsum_decode", s.shownTitle)
                        s.format == TvCheck.BLACK_LEVEL || s.format == TvCheck.FILM_GRAIN || s.format == TvCheck.CADENCE -> words("devsum_look", s.shownTitle)
                        else -> s.shownTitle
                    },
                    listOfNotNull(
                        s.passthrough?.let { if (it) words("devsum_answer_sent_untouched", s.answer.label) else words("devsum_answer_decoded", s.answer.label) } ?: s.answer.label,
                        s.receiver?.let { words("devsum_receiver_reported", it) },
                        s.phone?.let { words("devsum_phone", it) },
                        s.decoder?.let { words("devsum_decoder", TvCheck.decoderShort(it), it) },
                        s.dropped?.takeIf { it > 0 }?.let { words("devsum_frames_dropped", it) },
                        s.error?.let { Words.plain(it) },
                    ).joined(),
                    problem = s.answer == Answer.NO,
                )
            },
            plays = plays,
            output = output?.let {
                OutputFacts.of(it, Equipment.receiverLabel(settings, it.key), reported,
                    settings.versions[dev.nitrate.core.setup.Checkup.VERSION_RECEIVER]?.version?.takeIf { _ -> settings.receiver != null }.orEmpty(),
                    settings.wiringNow?.wiring)
            },
            sound = SoundChoices.of(settings),
            measured = settings.measuredSync.values.sortedBy { it.label.code() }.map { SummaryLine(
                    if (it.base != 0) words("devsum_hdmi_report", it.label) else it.label,
                    listOfNotNull(it.base.takeIf { b -> b != 0 }?.let { b -> words("devsum_all", AvSync.signed(b)) }, AvSync.summary(it.sound, it.picture)).joinedAll(),
                ) },
            picture = PictureFacts.of(caps, settings, display),
            problems = buildList {
                testLines.filter { !it.ok }.forEach { add(words("devsum_problem", Words.plain(it.name), it.summary)) }
                // A format whose check disagrees with Android is said once, as the disagreement (what's set, and why it matters).
                val disagreed = formats.map { it.label }.toSet()
                settings.deviceCheck?.seen.orEmpty().values.sortedBy { it.title }
                    .filter { it.answer == Answer.NO && it.shownTitle !in disagreed }
                    .forEach { s ->
                        add(when {
                            s.format in TvCheck.DECODE_FORMATS -> words("devsum_problem_not_smooth", s.shownTitle)
                            s.format == TvCheck.FILM_GRAIN -> words("devsum_problem_grain", s.shownTitle)
                            s.format == TvCheck.CADENCE -> words("devsum_problem_judders", s.shownTitle)
                            s.format == TvCheck.BLACK_LEVEL -> words("devsum_problem_colour_range", s.shownTitle)
                            else -> words("devsum_problem_not_seen", s.shownTitle)
                        })
                    }
                plays.filter { it.problem }.forEach { add(words("devsum_problem", it.label, it.value)) }
                checkup.forEach { add(words("devsum_problem_checkup", it.label, it.value)) }
                formats.forEach { add(words("devsum_problem_formats", it.label, it.value)) }
                addAll(PlayQuality.problems(settings.playQuality, atMs))
            },
          )
        }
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
        get() = summary?.counts?.filter { it.label == Words.of(OverviewFilter.PICTURE.label) || it.label == Words.of(OverviewFilter.SOUND.label) }
            ?.takeIf { it.isNotEmpty() }?.sumOf { it.value.args.firstOrNull()?.toString()?.toIntOrNull() ?: 0 }

    /** What stands out: tests not as predicted, things not seen at the TV or receiver ([DeviceSummary.problems]). */
    val problems: List<Words> get() = summary?.problems.orEmpty()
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
fun agoLabel(atMs: Long, nowMs: Long): Words {
    val s = ((nowMs - atMs) / 1000).coerceAtLeast(0)
    return when {
        s < 60 -> words("devsum_just_now")
        s < 3600 -> words("devsum_minutes_ago", s / 60)
        s < 86_400 -> words("devsum_hours_ago", s / 3600)
        else -> (s / 86_400).toInt().let { plural("devsum_days_ago", it, it) }
    }
}
