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

/**
 * What everyone who shared a record from one playing device (TV box model) has the server convert
 * for its picture (the Companion's `/Nitrate/Devices/Box`).
 */
@kotlinx.serialization.Serializable
data class BoxCommunity(
    val device: String,
    val records: Int = 0,
    val serverConverts: Map<String, Int> = emptyMap(),
    val eightBitOnly: Map<String, Int> = emptyMap(),
    val heightLimited: Map<String, Int> = emptyMap(),
    /** The same per TV it's plugged into. */
    val tvs: List<BoxTv> = emptyList(),
    /** How many ran the playback test's HDR to SDR on this box, per kind ("HDR10", "HLG"), and how many saw its decoder do it ([ToneMapping]). */
    val toneMapTried: Map<String, Int> = emptyMap(),
    val toneMapped: Map<String, Int> = emptyMap(),
)

/** What everyone with one TV box and one TV has the server convert ([BoxCommunity]). */
@kotlinx.serialization.Serializable
data class BoxTv(
    val tv: String,
    val records: Int = 0,
    val serverConverts: Map<String, Int> = emptyMap(),
    val eightBitOnly: Map<String, Int> = emptyMap(),
    val heightLimited: Map<String, Int> = emptyMap(),
)

/** A sound or picture choice others made that this device hasn't. */
data class ReceiverOffer(
    /** The codec to decode here ("dts", "truehd"…), or null for DTS-HD as its DTS core (or a picture choice, [change]). */
    val decode: String?,
    /** How many other devices on the receiver do it. */
    val devices: Int,
    /** "Another device on DENON-AVR decodes DTS here". */
    val headline: String,
    /** A picture choice instead ([SettingsChange]: convert 10-bit, above 1080p, or always), or shared audio sync. */
    val change: SettingsChange? = null,
    /** The button's words. */
    val action: String = "Do the same",
)

/**
 * Audio sync measured by people elsewhere with the same receiver (by its HDMI name, and its model
 * when they gave one) and the same TV, the median of each way out and picture (the shared database,
 * read by the Companion: `/Nitrate/Devices/Delays`). [model] and [device] are empty when this answer
 * isn't narrowed to one receiver model or one TV box.
 */
@kotlinx.serialization.Serializable
data class CommunityDelays(
    val receiver: String = "",
    val model: String = "",
    val tv: String = "",
    val device: String = "",
    val records: Int = 0,
    val sound: Map<String, Int> = emptyMap(),
    val picture: Map<String, Int> = emptyMap(),
    /** How many shared what the HDMI device reports of its lip-sync, and the medians. */
    val reportedRecords: Int = 0,
    val reportedVideoMs: Int? = null,
    val reportedAudioMs: Int? = null,
    /** The receiver firmware these were measured on, when they were picked for matching ours. */
    val firmware: String = "",
)

/**
 * What setups elsewhere with the same TV found it takes from devices plugged straight in (the
 * shared database, read by the Companion: `/Nitrate/Devices/Tv`): [hdr] is "none" or HDR kinds
 * joined by commas ("HDR10,HLG"), the answer most of the [records] gave ([agreeing] of them).
 */
@kotlinx.serialization.Serializable
data class CommunityTv(
    val tv: String = "",
    val hdr: String = "",
    val records: Int = 0,
    val agreeing: Int = 0,
) {
    /** The HDR kinds, as the screen names them ("Dolby Vision", "HDR10+"); empty for none. */
    val kinds: List<String> get() = if (hdr == "none") emptyList() else hdr.split(',').filter { it.isNotBlank() }.map(Baseline::pictureName)
}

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

    /**
     * What most people who shared a record from this playing device (at least [MIN_SHARED], and at
     * least half) have the server convert for its picture, where this device doesn't:
     * "3 of 4 people with AFTKRT convert 10-bit HEVC".
     */
    fun boxOffers(own: PlaybackSettings, box: BoxCommunity?, tv: String = "", caps: DeviceCapabilities? = null): List<ReceiverOffer> {
        val whole = box ?: return emptyList()
        // The same TV box on the same TV first, when enough people shared it.
        val onTv = tv.takeIf { it.isNotBlank() }?.let { t -> whole.tvs.firstOrNull { ReceiverModels.key(it.tv) == ReceiverModels.key(t) } }
            ?.takeIf { it.records >= MIN_SHARED }
        val b = onTv?.let { BoxCommunity("${whole.device} and ${it.tv}", it.records, it.serverConverts, it.eightBitOnly, it.heightLimited) } ?: whole
        if (b.records < MIN_SHARED) return emptyList()
        fun popular(n: Int) = n >= MIN_SHARED && n * 2 >= b.records
        fun offer(n: Int, what: String, change: SettingsChange) = ReceiverOffer(null, n, "$n of ${b.records} people with ${b.device} $what", change)
        val always = b.serverConverts.filter { (id, n) -> popular(n) && own.overrides[id] != Override.NEVER }
            .map { (id, n) -> offer(n, "have the server convert ${if (id.startsWith("range:")) capabilityLabel(id) else codecLabel(id)}", SettingsChange.ConvertHere(id)) }
        val tenBit = b.eightBitOnly.filter { (codec, n) -> popular(n) && codec !in own.eightBitOnly && own.overrides[codec] != Override.NEVER }
            .map { (codec, n) -> offer(n, "convert 10-bit ${codecLabel(codec)}", SettingsChange.EightBitOnly(codec)) }
        val above = b.heightLimited.filter { (codec, n) -> popular(n) && (own.codecMaxHeight[codec] ?: Int.MAX_VALUE) > 1080 && own.overrides[codec] != Override.NEVER }
            .map { (codec, n) -> offer(n, "convert ${codecLabel(codec)} above 1080p", SettingsChange.LimitHeight(codec, 1080)) }
        return (always + tenBit + above + listOfNotNull(caps?.let { toneMapOffer(own, whole, it) })).sortedByDescending { it.devices }
    }

    /**
     * HDR to SDR on this box's decoder, where most who tried it with the playback test saw it work and
     * this device hasn't tried it or chosen ([ToneMapping]): "3 of 3 people with AFTKRT: its decoder
     * turns HDR10 into SDR", offered as HDR to SDR on This device. Per box, whatever the TV.
     */
    fun toneMapOffer(own: PlaybackSettings, box: BoxCommunity, caps: DeviceCapabilities): ReceiverOffer? {
        if (!ToneMapping.applies(caps, own) || own.overrides[ToneMapping.ID] != null) return null
        val kinds = ToneMapping.Transfer.entries.filter { t ->
            val name = if (t == ToneMapping.Transfer.PQ) "HDR10" else "HLG"
            val tried = box.toneMapTried[name] ?: 0
            val done = box.toneMapped[name] ?: 0
            !ToneMapping.screenShows(caps, own, t) && ToneMapping.proven(own.deviceCheck, t) == null && tried >= MIN_SHARED && done * 2 > tried
        }
        if (kinds.isEmpty()) return null
        val names = kinds.map { if (it == ToneMapping.Transfer.PQ) "HDR10" else "HLG" }
        val done = names.minOf { box.toneMapped[it] ?: 0 }
        val tried = names.maxOf { box.toneMapTried[it] ?: 0 }
        return ReceiverOffer(null, done, "$done of $tried people with ${box.device}: its decoder turns ${names.joinToString(" and ")} into SDR", SettingsChange.ForceAllow(ToneMapping.ID))
    }

    /** [settings] with [offer] taken. */
    /**
     * Shared audio sync as a starting point for the sound output [device] ([AvSync.deviceKey]) when
     * the phone never measured it here: what [community] setups like this one measured. Taken, it
     * stands until the phone's own check replaces it.
     */
    fun delayOffer(own: PlaybackSettings, device: String, label: String, community: CommunityDelays?): ReceiverOffer? {
        val c = community?.takeIf { it.records > 0 && (it.sound.isNotEmpty() || it.picture.isNotEmpty()) } ?: return null
        if (device in own.measuredSync) return null
        val setup = listOfNotNull(c.model.ifBlank { c.receiver }.takeIf { it.isNotBlank() }, c.tv.takeIf { it.isNotBlank() }).joinToString(" + ")
        return ReceiverOffer(
            decode = null, devices = c.records,
            headline = "Audio sync from ${c.records} ${if (c.records == 1) "setup" else "setups"} with $setup" +
                (if (c.firmware.isNotBlank()) " on firmware ${c.firmware}" else "") + ": ${AvSync.summary(c.sound, c.picture)}",
            change = SettingsChange.UseSharedDelays(device, label, c.sound, c.picture, c.records),
            action = "Use as a start",
        )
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
            headline = "${r.name.ifBlank { "The HDMI device" }} reports picture ${r.videoLatencyMs} ms, sound ${r.audioLatencyMs} ms: audio sync ${AvSync.signed(delay)}",
            change = SettingsChange.UseReportedDelay(device, label, delay, r.interlacedExtraMs),
            action = "Use as a start",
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

    /**
     * What setups like this one report of their lip-sync over HDMI ([CommunityDelays.reportedRecords]),
     * as a starting point when nobody measured one and this box can't read its own report.
     */
    fun sharedReportOffer(own: PlaybackSettings, device: String, label: String, community: CommunityDelays?): ReceiverOffer? {
        val c = community?.takeIf { it.reportedRecords > 0 } ?: return null
        val delay = EdidFacts(videoLatencyMs = c.reportedVideoMs, audioLatencyMs = c.reportedAudioMs).suggestedDelayMs ?: return null
        if (device in own.measuredSync) return null
        val setup = listOfNotNull(c.model.ifBlank { c.receiver }.takeIf { it.isNotBlank() }, c.tv.takeIf { it.isNotBlank() }).joinToString(" + ")
        return ReceiverOffer(
            decode = null, devices = c.reportedRecords,
            headline = "$setup report picture ${c.reportedVideoMs} ms, sound ${c.reportedAudioMs} ms (${c.reportedRecords} ${if (c.reportedRecords == 1) "setup" else "setups"}): audio sync ${AvSync.signed(delay)}",
            change = SettingsChange.UseReportedDelay(device, label, delay),
            action = "Use as a start",
        )
    }

    fun take(settings: PlaybackSettings, offer: ReceiverOffer): PlaybackSettings = offer.change?.apply(settings) ?: when (offer.decode) {
        null -> settings.withDtsOutput(DtsOutput.CORE)
        "dts" -> settings.withDtsOutput(DtsOutput.DECODE)
        else -> settings.copy(decodeHere = settings.decodeHere + offer.decode)
    }
}
