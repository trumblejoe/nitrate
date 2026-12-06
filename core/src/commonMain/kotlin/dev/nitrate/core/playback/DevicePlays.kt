package dev.nitrate.core.playback

/**
 * Settings → Tools → What this device plays: for every format, what Android reports, what the TV's
 * HDMI report says, what the checks found, the user's choice in Formats, and what happens; with a
 * mark where they disagree and, where a setting would settle it, that change offered (never made by
 * itself). Built from what's kept on the device only: no server question, no new check.
 */
object DevicePlays {
    enum class Group(val title: String) { PICTURE("Picture"), HDR("HDR"), SOUND("Sound"), SUBTITLES("Subtitles") }

    data class Row(
        /** The Formats id: "hevc", "range:HDR10", "eac3", [ToneMapping.ID]. */
        val id: String,
        val name: String,
        val group: Group,
        /** What Android reports, in words ("4K, 10-bit, hardware", "passed through", "no"). */
        val android: String,
        /** What the TV's HDMI report says ("listed", "not listed"); null where it doesn't say or wasn't read. */
        val hdmi: String?,
        /** What the checks found ("Playback test: plays · TV check: shown"); null: none run for it. */
        val checks: String?,
        /** The user's choice in Formats; null: Automatic. */
        val choice: Override?,
        /** What happens to it now ("plays here", "server converts the picture", "tone-mapped here"). */
        val result: String,
        /** Where the sources disagree, in words; null: they don't. */
        val disagreement: String? = null,
        /** The change that would settle it, and its button's words. */
        val fix: SettingsChange? = null,
        val fixLabel: String? = null,
        /** The choice in words where Formats' own don't fit (subtitles: "Server burns it in"). */
        val choiceWords: String? = null,
    ) {
        val choiceLabel: String get() = choiceWords ?: choice?.label ?: "Automatic"
    }

    /** Every row, picture then HDR then sound then subtitles; formats nothing reports or checked left out, except the common ones. */
    fun rows(caps: DeviceCapabilities, settings: PlaybackSettings): List<Row> =
        picture(caps, settings) + listOfNotNull(interlaced(caps, settings)) + hdr(caps, settings) + sound(caps, settings) + subtitles(caps, settings)

    /** A subtitle row's id ("sub:pgs"). */
    fun subtitleId(kind: SubtitleKind) = "sub:${kind.id}"

    /**
     * Subtitles: each kind, as the playback test found it drawn (its subtitle clip, one track of each
     * kind), and whether the server burns it in here. A kind that wasn't drawn offers "Server burns it in".
     */
    private fun subtitles(caps: DeviceCapabilities, settings: PlaybackSettings): List<Row> {
        val clips = settings.deviceCheck?.clips.orEmpty()
        return SubtitleKind.entries.map { kind ->
            val r = clips[PlaybackTest.CLIPS.first { it.subtitle == kind }.key]
            val burned = kind.id in settings.burnInSubtitles
            val drawn = r?.let { it.outcome == Outcome.PASSED }
            val android = when {
                caps.engine == PlayerEngine.MPV -> "mpv draws it"
                caps.engine != PlayerEngine.MEDIA3 -> if (kind == SubtitleKind.SRT || kind == SubtitleKind.WEBVTT) "Apple's player draws it" else "the server burns it in for Apple's player"
                kind == SubtitleKind.ASS -> "libass draws it, styled (Media3 as plain text without it)"
                kind.picture -> "Media3 draws the pictures"
                else -> "Media3 draws the text"
            }
            val checks = r?.let { "Playback test: " + (it.detail ?: if (drawn == true) "drawn on time" else "not drawn").replaceFirstChar { c -> c.lowercase() } }
            var row = Row(
                subtitleId(kind), "${kind.label} subtitles", Group.SUBTITLES, android, null, checks,
                if (burned) Override.NEVER else null,
                if (burned) "server burns it into the picture" else "drawn here",
                choiceWords = if (burned) "Server burns it in" else null,
            )
            if (drawn == false && !burned) row = row.copy(
                disagreement = "Not drawn in the playback test",
                fix = SettingsChange.BurnInSubtitles(kind.id), fixLabel = "Server burns it in")
            row
        }.filter { it.checks != null || it.choice != null } // Only what the playback test (TV) found, or a choice made.
    }

    /** The playback test's sound clips of [codec], in words: "stereo plays · 5.1 plays (…, 6 channels, every speaker on its own channel)". */
    private fun soundTest(check: DeviceCheck?, codec: String): Pair<String?, CheckedClip?> {
        val clips = check?.clips ?: return null to null
        var misplaced: CheckedClip? = null
        val parts = PlaybackTest.CLIPS.filter { it.kind == ClipKind.AUDIO && it.codec == codec }.mapNotNull { c ->
            val r = clips[c.key] ?: return@mapNotNull null
            val name = c.label.removePrefix(codecLabel(codec)).trim().ifEmpty { c.label }
            if (r.placement?.placed == false) misplaced = r
            val played = r.outcome == Outcome.PASSED || r.outcome == Outcome.FALLBACK
            val how = if (c.channels > 2 && played) listOfNotNull(
                r.decoder?.let(Decoders::describe),
                r.channels?.let { "$it channels" },
                ChannelPlacement.words(r.placement, r.channels).replaceFirstChar { it.lowercase() }.takeIf { r.channels != null || r.placement != null },
            ).joinToString(", ").ifEmpty { null } else null
            "$name ${r.outcome.label.lowercase()}" + (how?.let { " ($it)" }.orEmpty())
        }
        val library = if (codec == "aac") PlaybackTest.libraryOnly(check, PlaybackTest.HE_AAC) else null
        return (listOfNotNull(parts.joinToString(" · ").ifEmpty { null }?.let { "Playback test: $it" }, library).joinToString(" · ").ifEmpty { null }) to misplaced
    }

    /** The row's id for interlaced video (1080i TV recordings, DVDs). */
    const val INTERLACED = "interlaced"

    /**
     * Interlaced video: the device's hardware decoders deinterlace it (how well varies by box), its
     * software decoder doesn't (the server does then); the TV check's interlaced clip says whether it
     * looked combed, and "Server deinterlaces" (Picture & sound) has the server do it for everything.
     */
    private fun interlaced(caps: DeviceCapabilities, settings: PlaybackSettings): Row? {
        if (caps.video.isEmpty()) return null
        val seen = TvCheck.byFormat(settings.deviceCheck?.seen.orEmpty())[TvCheck.INTERLACED]
        val hardware = caps.video.values.any { it.hardware }
        val onServer = settings.deinterlaceOnServer
        var row = Row(
            INTERLACED, "Interlaced video (1080i, DVDs)", Group.PICTURE,
            if (hardware) "hardware decoders deinterlace (how well depends on the box)" else "software only: does not deinterlace",
            null,
            seen?.let { "TV check: " + when (it.answer) { Answer.YES -> "smooth, no comb lines"; Answer.NO -> "looked combed"; else -> "not sure" } },
            if (onServer) Override.NEVER else null,
            if (onServer || !hardware) "server deinterlaces it" else "deinterlaced here",
        )
        row = when {
            seen?.answer == Answer.NO && !onServer -> row.copy(
                disagreement = "Looked combed in the TV check, but it is deinterlaced here",
                fix = SettingsChange.DeinterlaceOnServer, fixLabel = "Server deinterlaces")
            else -> row
        }
        return row
    }

    /** How many rows disagree. */
    fun disagreements(rows: List<Row>): Int = rows.count { it.disagreement != null }

    // Picture: video codecs.
    private fun picture(caps: DeviceCapabilities, settings: PlaybackSettings): List<Row> {
        val seen = TvCheck.answers(settings.deviceCheck?.seen.orEmpty()).values
        return CapabilityRules.videoCodecs(caps, settings).mapNotNull { cap ->
            val id = cap.id
            val v = caps.video[id]
            val test = playbackTest(settings.deviceCheck, id)
            val tvCheck = seen.filter { it.format == id && it.format in TvCheck.DECODE_FORMATS }.maxByOrNull { it.atMs }
            if (v == null && test == null && tvCheck == null && settings.overrides[id] == null && id !in COMMON_VIDEO) return@mapNotNull null
            val android = v?.let { "${it.maxHeight}p, ${if (it.tenBit) "10-bit" else "8-bit"}, ${if (it.hardware) "hardware" else "software"}" + (CodecLevels.describeDecoder(it)?.let { d -> ", $d" } ?: "") } ?: "no"
            val checks = listOfNotNull(
                test?.let { "Playback test: ${it.label.lowercase()}" },
                tvCheck?.let { "TV check: " + if (it.answer == Answer.YES) "plays" else if (it.answer == Answer.NO) "did not play smoothly" else "not sure" },
                PlaybackTest.measured(settings.deviceCheck, id)?.let { if ("played smoothly" in it) "your hardest file: smooth" else "your hardest file: too demanding" },
            ).joinToString(" · ").ifEmpty { null }
            val plays = test?.let { it == Outcome.PASSED || it == Outcome.FALLBACK } ?: tvCheck?.answer?.let { if (it == Answer.UNSURE) null else it == Answer.YES }
            val choice = settings.overrides[id]
            val name = capabilityLabel(id)
            var row = Row(id, name, Group.PICTURE, android, null, checks, choice,
                if (cap.allowed) Decoders.playsHere(id) else Decoders.serverConverts(id))
            // The level and frame-rate clips against the decoder's rating.
            val rated = speedClips(settings.deviceCheck, id, v)
            row = row.copy(checks = listOfNotNull(row.checks, rated?.first).joinToString(" · ").ifEmpty { null })
            row = when {
                rated?.second != null && choice == null -> row.copy(
                    disagreement = rated.second,
                    fix = rated.third, fixLabel = rated.third?.let { "Set $name to This device" })
                plays == true && v == null && choice == null -> row.copy(
                    disagreement = "Plays in the checks, though this device does not report it",
                    fix = SettingsChange.ForceAllow(id), fixLabel = "Set $name to This device")
                plays == false && v != null && choice == null -> row.copy(
                    disagreement = "This device reports it, but it did not play well in the checks",
                    fix = SettingsChange.ConvertHere(id), fixLabel = "Server converts $name")
                else -> row
            }
            row
        }
    }

    /**
     * The playback test's level and frame-rate clips for [codec], against the decoder's rating: what
     * they found, and where they disagree with it (played beyond its rating: This device lifts the
     * limits sent to the server; rated for it but didn't play well: nothing to change, said).
     */
    private fun speedClips(check: DeviceCheck?, codec: String, v: VideoCodecCaps?): Triple<String, String?, SettingsChange?>? {
        val clips = check?.clips ?: return null
        val tried = PlaybackTest.CLIPS.filter { it.codec == codec && (it.level != null && it.fps == 24 || it.fps != 24) }
            .mapNotNull { c -> clips[c.key]?.let { c to (it.outcome == Outcome.PASSED || it.outcome == Outcome.FALLBACK) } }
        if (tried.isEmpty()) return null
        val found = tried.joinToString(" · ") { (c, ok) -> "${c.label.removePrefix(codecLabel(codec)).trim()}: ${if (ok) "plays" else "does not play well"}" }
        val beyond = tried.firstOrNull { (c, ok) -> ok && v != null && !c.claimed(DeviceCapabilities(mapOf(codec to v), emptyMap(), emptySet(), 3840, 2160, "")) }
        val short = tried.firstOrNull { (c, ok) -> !ok && v != null && c.claimed(DeviceCapabilities(mapOf(codec to v), emptyMap(), emptySet(), 3840, 2160, "")) }
        return when {
            beyond != null -> Triple(found, "The playback test played ${beyond.first.label.removePrefix(codecLabel(codec)).trim()}, beyond what its decoder is rated for", SettingsChange.ForceAllow(codec))
            short != null -> Triple(found, "Its decoder is rated for ${short.first.label.removePrefix(codecLabel(codec)).trim()}, but it did not play well in the playback test", null)
            else -> Triple(found, null, null)
        }
    }

    /** The playback test's result for [codec]'s plainest clip (8-bit SDR, smallest), or its plainest HDR one where that's all. */
    private fun playbackTest(check: DeviceCheck?, codec: String): Outcome? {
        val clips = check?.clips ?: return null
        return PlaybackTest.CLIPS.filter { it.kind == ClipKind.VIDEO && it.codec == codec && it.dolbyVisionProfile == null && it.level == null && it.fps == 24 }
            .sortedWith(compareBy({ it.hdr != null }, { it.tenBit }, { it.height }))
            .firstNotNullOfOrNull { clips[it.key]?.outcome }
    }

    // HDR: each format, then HDR to SDR where it applies.
    private fun hdr(caps: DeviceCapabilities, settings: PlaybackSettings): List<Row> {
        // Each question's latest answer, the person's or the phone's (TvCheck.answers): the same decisions either way.
        val seen = TvCheck.answers(settings.deviceCheck?.seen.orEmpty()).values
        val listed = settings.hdmi?.hdr
        val allowed = CapabilityRules.allowedRangeTypes(caps, settings).toSet()
        val rows = DeviceCapabilities.HDR_FORMATS.map { f ->
            val id = PlaybackSettings.hdrId(f)
            val name = TvCheck.pictureName(f)
            val reported = f in caps.hdr
            val inReport = listed?.let { f in it }
            val latest = seen.filter { it.format == f && it.answer != Answer.UNSURE }.maxByOrNull { it.atMs }
            val shown = latest?.answer
            val phone = latest?.phone != null
            val choice = settings.overrides[id]
            val transfer = ToneMapping.transferOf(f)
            val result = when {
                CapabilityRules.hdrFormats(caps, settings).any { it.id == id && it.allowed } -> "shown as $name"
                f == "HDR10Plus" && "HDR10" in allowed -> "plays as HDR10"
                transfer != null && ToneMapping.here(caps, settings, transfer) -> "tone-mapped here"
                f == "DOVI" && ("DOVIWithHDR10" in allowed) -> "plays as its HDR10 layer"
                else -> "server tone-maps"
            }
            // The playback test's clips of this HDR in each codec (HEVC, AV1, VP9 for HDR10), decoder named.
            val byCodec = PlaybackTest.CLIPS.filter { it.kind == ClipKind.VIDEO && it.hdr == f && it.dolbyVisionProfile == null }
                .mapNotNull { c -> settings.deviceCheck?.clips?.get(c.key)?.let { c to it } }
            val tested = byCodec.joinToString(" · ") { (c, r) -> "${codecLabel(c.codec)} ${r.outcome.label.lowercase()}" + (r.decoder?.let { " (${Decoders.describe(it)})" }.orEmpty()) }
                .ifEmpty { null }?.let { "Playback test: $it" }
            val ownProfile7 = if (f == "DOVI") PlaybackTest.libraryOnly(settings.deviceCheck, PlaybackTest.PROFILE_7) else null
            val tvSaid = shown?.let { "TV check: " + (if (it == Answer.YES) "shown" else "not shown") + (if (phone) " (measured by your phone: ${latest?.phone})" else "") }
            val checks = listOfNotNull(tvSaid, tested, ownProfile7).joinToString(" · ").ifEmpty { null }
            val decodes = { ok: Boolean -> byCodec.filter { (_, r) -> (r.outcome == Outcome.PASSED || r.outcome == Outcome.FALLBACK) == ok }.map { (c, _) -> codecLabel(c.codec) } }
            val someFail = decodes(false).takeIf { it.isNotEmpty() && decodes(true).isNotEmpty() }
            // The TV check wins; without an answer, the HDMI report.
            val takes = shown?.let { it == Answer.YES } ?: inReport
            var row = Row(id, name, Group.HDR, if (reported) "yes" else "no", inReport?.let { if (it) "listed" else "not listed" }, checks, choice, result)
            row = when {
                takes == true && !reported && choice == null -> row.copy(
                    disagreement = if (shown == Answer.YES) (if (phone) "Your phone measured it on the TV" else "Your TV showed it") + ", though Android does not report it" else "The HDMI report lists it, though Android does not",
                    fix = SettingsChange.ForceAllow(id), fixLabel = "Set $name to This device")
                shown == Answer.NO && (reported || choice == Override.ALWAYS) && choice != Override.NEVER -> row.copy(
                    disagreement = "${if (choice == Override.ALWAYS) "Set to This device" else "Android reports it"}, but " + (if (phone) "your phone measured it not shown on the TV" else "your TV did not show it") +
                        (WiringDetect.hint(id, settings.wiringNow)?.let { " · $it" } ?: ""),
                    fix = SettingsChange.ConvertHere(id), fixLabel = "Server converts $name")
                shown == null && inReport == false && reported -> row.copy(
                    disagreement = "Android reports it, but the HDMI report does not list it: the TV & receiver check settles it")
                // One codec's HDR failing while another's plays is about that codec: Server converts it in Formats if its HDR files fail.
                someFail != null -> row.copy(
                    disagreement = "${someFail.joinToString(" and ")} $name did not play in the playback test, though ${decodes(true).joinToString(" and ")} $name did")
                else -> row
            }
            row
        }.filter { it.android == "yes" || it.hdmi != null || it.checks != null || it.choice != null || it.id in COMMON_HDR }
        val toneMap = ToneMapping.capability(caps, settings)?.let { cap ->
            Row(
                ToneMapping.ID, capabilityLabel(ToneMapping.ID), Group.HDR,
                "asks the decoder (Android 12+)", null,
                listOfNotNull(ToneMapping.found(settings.deviceCheck)?.let { "Playback test: $it" }, ToneMapping.leftAsHdr(caps, settings)).joinToString(" · ").ifEmpty { null },
                settings.overrides[ToneMapping.ID],
                if (cap.allowed) Decoders.playsHere(ToneMapping.ID) else Decoders.serverConverts(ToneMapping.ID),
            )
        }
        return rows + listOfNotNull(toneMap)
    }

    // Sound: each codec, decoded here or sent on untouched.
    private fun sound(caps: DeviceCapabilities, settings: PlaybackSettings): List<Row> {
        val seen = TvCheck.answers(settings.deviceCheck?.seen.orEmpty()).values
        val listed = settings.hdmi?.formats
        return CapabilityRules.audioCodecs(caps, settings).mapNotNull { cap ->
            val id = cap.id
            val a = caps.audio[id]
            val bitstream = id in AudioPath.BITSTREAM_CODECS
            val inReport = if (bitstream) listed?.let { l -> l.any { it == id || (id == "dts" && it == "dtshd") || (id == "eac3" && it == "eac3joc") } } else null
            val receiver = seen.filter { it.format == id && it.format !in TvCheck.DECODE_FORMATS }.maxByOrNull { it.atMs }
            val timing = settings.deviceCheck?.sound?.get(id)
            val (tested, misplaced) = soundTest(settings.deviceCheck, id)
            if (a?.supported != true && receiver == null && timing == null && tested == null && settings.overrides[id] == null && id !in COMMON_AUDIO) return@mapNotNull null
            val android = when {
                a == null || !a.supported -> "no"
                a.passthrough && a.decoder != null -> "passed through, or decoded here"
                a.passthrough -> "passed through"
                else -> "decoded here"
            }
            val checks = listOfNotNull(
                receiver?.let {
                    if (it.phone != null && it.answer == Answer.NO) "TV check: your phone heard nothing"
                    else "TV check: receiver " + when (it.answer) { Answer.YES -> "showed it"; Answer.NO -> "did not show it"; Answer.UNSURE -> "not sure" }
                },
                timing?.let { "Sound timing: ${it.verdict.label.lowercase()}" },
                tested,
            ).joinToString(" · ").ifEmpty { null }
            val choice = settings.overrides[id]
            val result = when {
                !cap.allowed -> Decoders.serverConverts(id)
                id in settings.decodeHere -> "decoded here (your choice)"
                a?.passthrough == true -> "sent untouched"
                else -> "decoded here"
            }
            var row = Row(id, capabilityLabel(id), Group.SOUND, android, inReport?.let { if (it) "listed" else "not listed" }, checks, choice, result)
            row = when {
                // A 5.1 walk with speakers in the wrong place: the decoder's doing; the server converting it puts them right.
                misplaced != null && choice != Override.NEVER -> row.copy(
                    disagreement = "In the playback test, " + misplaced.placement!!.misplaced.joinToString("; ").replaceFirstChar { it.lowercase() },
                    fix = SettingsChange.ConvertHere(id), fixLabel = "Server converts ${capabilityLabel(id)}")
                inReport == true && a?.passthrough != true -> row.copy(
                    disagreement = "The HDMI report lists it, but Android does not pass it through: check the device's sound output setting (Surround: Auto or Best available)")
                // Not shown, or nothing heard by the phone, though sent untouched: decoding it here (or the server
                // converting it) is offered alike, never made; settled once it's chosen.
                receiver?.answer == Answer.NO && receiver.passthrough == true && id !in settings.decodeHere && choice != Override.NEVER -> {
                    val notShown = if (receiver.phone != null) "your phone heard nothing from the receiver" else "the receiver did not show it"
                    val decodes = a?.decoder != null
                    row.copy(
                        disagreement = WiringDetect.hint(id, settings.wiringNow)?.let { "Sent untouched, but $notShown: $it" }
                            ?: "Sent untouched, but $notShown: check its input decode mode (Auto)",
                        fix = if (decodes) SettingsChange.DecodeHere(id) else SettingsChange.ConvertHere(id),
                        fixLabel = if (decodes) "Decode ${capabilityLabel(id)} here" else "Server converts ${capabilityLabel(id)}",
                    )
                }
                a?.supported != true && receiver?.answer == Answer.YES && choice == null -> row.copy(
                    disagreement = "The receiver showed it, though Android does not report it",
                    fix = SettingsChange.ForceAllow(id), fixLabel = "Set ${capabilityLabel(id)} to This device")
                else -> row
            }
            row
        }
    }

    /** Shown even when nothing reports them: what most libraries hold. */
    private val COMMON_VIDEO = setOf("h264", "hevc", "av1")
    private val COMMON_HDR = setOf("HDR10", "DOVI").map(PlaybackSettings::hdrId).toSet()
    private val COMMON_AUDIO = setOf("aac", "ac3", "eac3", "truehd", "dts")
}
