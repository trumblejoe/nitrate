package dev.nitrate.core.playback

/** A fix offered here: a sound choice other household devices on the receiver made, or a start from the HDMI report. */
data class ReceiverOffer(
    /** The codec to decode here ("dts", "truehd"…), or null for DTS-HD as its DTS core (or a settings change, [change]). */
    val decode: String?,
    /** How many other devices on the receiver do it (0: from the HDMI report). */
    val devices: Int,
    /** "Another device on DENON-AVR decodes DTS here". */
    val headline: String,
    /** A settings change instead ([SettingsChange]: the HDMI report's audio sync or speakers). */
    val change: SettingsChange? = null,
    /** The button's words. */
    val action: String = "Do the same",
)

/**
 * Fixes follow the receiver: what other devices in the household playing through the same HDMI
 * device ([OutputFacts.name], as each device's summary on the Companion says) chose for their
 * sound, offered here when this device hasn't made the same choice. Offered, never applied by
 * itself; nothing about the other devices or their people is shown.
 */
object ReceiverFixes {
    fun offers(own: PlaybackSettings, receiver: String, others: List<SoundChoices>): List<ReceiverOffer> {
        if (receiver.isBlank() || others.isEmpty()) return emptyList()
        fun headline(n: Int, what: String) = (if (n == 1) "Another device" else "$n other devices") + " on ${receiver.trim()} " + what
        val decodes = others.flatMap { it.decodeHere }.groupingBy { it }.eachCount()
            .filterKeys { it !in own.decodeHere }
            .map { (codec, n) -> ReceiverOffer(codec, n, headline(n, (if (n == 1) "decodes " else "decode ") + codecLabel(codec) + " here")) }
        val core = others.count { it.dtsCoreOnly }
            .takeIf { it > 0 && !own.dtsCoreOnly && "dts" !in own.decodeHere }
            ?.let { n -> ReceiverOffer(null, n, headline(n, (if (n == 1) "sends" else "send") + " DTS-HD as its DTS core")) }
        return (decodes + listOfNotNull(core)).sortedByDescending { it.devices }
    }

    /**
     * The HDMI device's own lip-sync report ([EdidFacts], where the box lets Nitrate read it) as a
     * starting point for an output never timed here, when its picture and sound latencies differ.
     */
    fun reportedOffer(own: PlaybackSettings, device: String, label: String, report: EdidFacts?): ReceiverOffer? {
        val r = report ?: return null
        val delay = r.suggestedDelayMs ?: return null
        if (device in own.measuredSync) return null
        return ReceiverOffer(
            decode = null, devices = 0,
            headline = "${r.name.ifBlank { "The HDMI device" }} reports picture ${r.videoLatencyMs} ms, audio ${r.audioLatencyMs} ms: audio sync ${AvSync.signed(delay)}",
            change = SettingsChange.UseReportedDelay(device, label, delay, r.interlacedExtraMs),
            action = "Use as a starting point",
        )
    }

    /**
     * The speakers the HDMI device lists ([EdidFacts.speakerLayout]) for an output whose speakers
     * were never set, a device plugged straight in ([OutputKind.HDMI]; over ARC the EDID is the TV's).
     */
    fun speakerOffer(own: PlaybackSettings, output: SoundOutput?, report: EdidFacts?): ReceiverOffer? {
        val o = output?.takeIf { it.kind == OutputKind.HDMI && it.key !in own.speakerLayouts } ?: return null
        val layout = report?.speakerLayout?.takeIf { it != SpeakerLayout.STEREO } ?: return null
        val heights = report.heightSpeakers.takeIf { it > 0 }?.let { " and $it height${if (it == 1) "" else "s"}" }.orEmpty()
        return ReceiverOffer(
            decode = null, devices = 0,
            headline = "${report.name.ifBlank { o.name }} lists ${layout.label} speakers$heights",
            change = SettingsChange.SetSpeakers(o.key, layout),
            action = "Use",
        )
    }

    /** [settings] with [offer] taken. */
    fun take(settings: PlaybackSettings, offer: ReceiverOffer): PlaybackSettings = offer.change?.apply(settings) ?: when (offer.decode) {
        null -> settings.withDtsOutput(DtsOutput.CORE)
        "dts" -> settings.withDtsOutput(DtsOutput.DECODE)
        else -> settings.copy(decodeHere = settings.decodeHere + offer.decode)
    }
}
