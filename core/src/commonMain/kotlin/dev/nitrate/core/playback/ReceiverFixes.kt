package dev.nitrate.core.playback

/**
 * What everyone who shared a record for a receiver says about it (Nitrate's shared receiver
 * database, read by the Companion: `/Nitrate/Devices/Community`).
 */
@kotlinx.serialization.Serializable
data class CommunityReceiver(
    val receiver: String,
    val records: Int = 0,
    val claims: Map<String, Int> = emptyMap(),
    val decodedHere: Map<String, Int> = emptyMap(),
    val dtsCoreOnly: Int = 0,
    /** The same per model people named. */
    val models: List<CommunityGroup> = emptyList(),
    /** The same per playing device's model ("AFTKRT"). */
    val devices: List<CommunityGroup> = emptyList(),
)

/** What the shared records of one model, or one playing device, chose ([CommunityReceiver]). */
@kotlinx.serialization.Serializable
data class CommunityGroup(
    val name: String,
    val records: Int = 0,
    val decodedHere: Map<String, Int> = emptyMap(),
    val dtsCoreOnly: Int = 0,
    /** For a model: the same per playing device. */
    val devices: List<CommunityGroup> = emptyList(),
)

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

    /** Fewest shared records, and fewest of them making a choice, before it's offered. */
    const val MIN_SHARED = 2

    /**
     * What most people who shared a record for this receiver chose (at least [MIN_SHARED] of them,
     * and at least half), where this device hasn't: "3 of 5 people with DENON-AVR decode DTS here".
     */
    fun communityOffers(own: PlaybackSettings, community: CommunityReceiver?, model: String = "", device: String = ""): List<ReceiverOffer> {
        val c = community ?: return emptyList()
        // The most like this setup with enough records: the same model and playing device, the same
        // model, the same HDMI name and playing device, then the HDMI name alone.
        val m = model.takeIf { it.isNotBlank() }?.let { wanted -> c.models.firstOrNull { ReceiverModels.key(it.name) == ReceiverModels.key(wanted) } }
        fun onDevice(groups: List<CommunityGroup>) = device.takeIf { it.isNotBlank() }?.let { d -> groups.firstOrNull { it.name.equals(d, ignoreCase = true) } }
        val levels = listOfNotNull(
            m?.let { onDevice(it.devices) }?.let { Triple(it.records, it.decodedHere to it.dtsCoreOnly, "${m.name} and ${it.name}") },
            m?.let { Triple(it.records, it.decodedHere to it.dtsCoreOnly, it.name) },
            onDevice(c.devices)?.let { Triple(it.records, it.decodedHere to it.dtsCoreOnly, "${c.receiver} and ${it.name}") },
            Triple(c.records, c.decodedHere to c.dtsCoreOnly, c.receiver),
        )
        val (records, chose, who) = levels.firstOrNull { it.first >= MIN_SHARED } ?: return emptyList()
        val (decoded, coreOnly) = chose
        fun popular(n: Int) = n >= MIN_SHARED && n * 2 >= records
        fun headline(n: Int, what: String) = "$n of $records people with $who $what"
        val decodes = decoded.filter { (codec, n) -> popular(n) && codec !in own.decodeHere }
            .map { (codec, n) -> ReceiverOffer(codec, n, headline(n, "decode ${codecLabel(codec)} here")) }
        val core = coreOnly.takeIf { popular(it) && !own.dtsCoreOnly && "dts" !in own.decodeHere }
            ?.let { n -> ReceiverOffer(null, n, headline(n, "send DTS-HD as its DTS core")) }
        return (decodes + listOfNotNull(core)).sortedByDescending { it.devices }
    }

    /** [settings] with [offer] taken. */
    fun take(settings: PlaybackSettings, offer: ReceiverOffer): PlaybackSettings = when (offer.decode) {
        null -> settings.withDtsOutput(DtsOutput.CORE)
        "dts" -> settings.withDtsOutput(DtsOutput.DECODE)
        else -> settings.copy(decodeHere = settings.decodeHere + offer.decode)
    }
}
