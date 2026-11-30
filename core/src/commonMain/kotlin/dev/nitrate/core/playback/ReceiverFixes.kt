package dev.nitrate.core.playback

/** A sound choice another device on the same receiver made that this one hasn't. */
data class ReceiverOffer(
    /** The codec to decode here ("dts", "truehd"…), or null for DTS-HD as its DTS core. */
    val decode: String?,
    /** How many other devices on the receiver do it. */
    val devices: Int,
    /** "Another device on DENON-AVR decodes DTS here". */
    val headline: String,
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

    /** [settings] with [offer] taken. */
    fun take(settings: PlaybackSettings, offer: ReceiverOffer): PlaybackSettings = when (offer.decode) {
        null -> settings.withDtsOutput(DtsOutput.CORE)
        "dts" -> settings.withDtsOutput(DtsOutput.DECODE)
        else -> settings.copy(decodeHere = settings.decodeHere + offer.decode)
    }
}
