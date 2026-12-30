package dev.raven.core.playback

import dev.raven.core.words.Words
import dev.raven.core.words.plural
import dev.raven.core.words.words

/** A fix offered here: a sound choice the account's other devices on the receiver made, or a start from the HDMI report. */
data class ReceiverOffer(
    /** The codec to decode here ("dts", "truehd"…), or null for DTS-HD as its DTS core (or a settings change, [change]). */
    val decode: String?,
    /** How many other devices on the receiver do it (0: from the HDMI report). */
    val devices: Int,
    /** "Another device on DENON-AVR decodes DTS here". */
    val headline: Words,
    /** A settings change instead ([SettingsChange]: the HDMI report's audio sync or speakers). */
    val change: SettingsChange? = null,
    /** The button's words. */
    val action: Words = words("rfix_do_the_same"),
)

/**
 * Fixes follow the receiver: what the account's other devices on the same home network, playing through the same HDMI
 * device ([OutputFacts.name], as each device's summary on the Companion says) chose for their
 * sound, offered here when this device hasn't made the same choice. Offered, never applied by
 * itself; other people's devices and other homes never count (many have a receiver of that name).
 */
object ReceiverFixes {
    fun offers(own: PlaybackSettings, receiver: String, others: List<SoundChoices>): List<ReceiverOffer> {
        if (receiver.isBlank() || others.isEmpty()) return emptyList()
        val decodes = others.flatMap { it.decodeHere }.groupingBy { it }.eachCount()
            .filterKeys { it !in own.decodeHere }
            .map { (codec, n) -> ReceiverOffer(codec, n, plural("rfix_others_decode", n, n, receiver.trim(), codecLabel(codec))) }
        val core = others.count { it.dtsCoreOnly }
            .takeIf { it > 0 && !own.dtsCoreOnly && "dts" !in own.decodeHere }
            ?.let { n -> ReceiverOffer(null, n, plural("rfix_others_dts_core", n, n, receiver.trim())) }
        return (decodes + listOfNotNull(core)).sortedByDescending { it.devices }
    }

    /**
     * The HDMI device's own lip-sync report ([EdidFacts], where the box lets Raven read it) as a
     * starting point for an output never timed here, when its picture and sound latencies differ.
     */
    fun reportedOffer(own: PlaybackSettings, device: String, label: Words, report: EdidFacts?): ReceiverOffer? {
        val r = report ?: return null
        val delay = r.suggestedDelayMs ?: return null
        if (device in own.measuredSync) return null
        return ReceiverOffer(
            decode = null, devices = 0,
            headline = r.name.takeIf { it.isNotBlank() }
                ?.let { words("rfix_reports_delay", it, r.videoLatencyMs ?: 0, r.audioLatencyMs ?: 0, AvSync.signed(delay)) }
                ?: words("rfix_reports_delay_unnamed", r.videoLatencyMs ?: 0, r.audioLatencyMs ?: 0, AvSync.signed(delay)),
            change = SettingsChange.UseReportedDelay(device, label, delay, r.interlacedExtraMs),
            action = words("rfix_use_starting_point"),
        )
    }

    /**
     * The speakers the HDMI device lists ([EdidFacts.speakerLayout]) for an output whose speakers
     * were never set, a device plugged straight in ([OutputKind.HDMI]; over ARC the EDID is the TV's).
     */
    fun speakerOffer(own: PlaybackSettings, output: SoundOutput?, report: EdidFacts?): ReceiverOffer? {
        val o = output?.takeIf { it.kind == OutputKind.HDMI && it.key !in own.speakerLayouts } ?: return null
        val layout = report?.speakerLayout?.takeIf { it != SpeakerLayout.STEREO } ?: return null
        return ReceiverOffer(
            decode = null, devices = 0,
            headline = report.heightSpeakers.takeIf { it > 0 }
                ?.let { plural("rfix_lists_speakers_heights", it, report.name.ifBlank { o.name }, layout.label, it) }
                ?: words("rfix_lists_speakers", report.name.ifBlank { o.name }, layout.label),
            change = SettingsChange.SetSpeakers(o.key, layout),
            action = words("rfix_use"),
        )
    }

    /** [settings] with [offer] taken. */
    fun take(settings: PlaybackSettings, offer: ReceiverOffer): PlaybackSettings = offer.change?.apply(settings) ?: when (offer.decode) {
        null -> settings.withDtsOutput(DtsOutput.CORE)
        "dts" -> settings.withDtsOutput(DtsOutput.DECODE)
        else -> settings.copy(decodeHere = settings.decodeHere + offer.decode)
    }
}
