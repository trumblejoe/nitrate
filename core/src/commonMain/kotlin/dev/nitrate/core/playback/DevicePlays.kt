package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.listed
/**
 * Settings → Tools → What this device plays: for every format, what Android reports, what the TV's
 * HDMI report says, what the checks found, the user's choice in Formats, and what happens; with a
 * mark where they disagree and, where a setting would settle it, that change offered (never made by
 * itself). Built from what's kept on the device only: no server question, no new check.
 */
object DevicePlays {
    enum class Group(val title: Words) { PICTURE(words("devplays_picture")), HDR(words("devplays_hdr")), SOUND(words("devplays_sound")), SUBTITLES(words("devplays_subtitles")) }

    data class Row(
        /** The Formats id: "hevc", "range:HDR10", "eac3", [ToneMapping.ID]. */
        val id: String,
        val name: Words,
        val group: Group,
        /** What Android reports, in words ("4K, 10-bit, hardware", "passed through", "no"). */
        val android: Words,
        /** What the TV's HDMI report says ("listed", "not listed"); null where it doesn't say or wasn't read. */
        val hdmi: Words?,
        /** What the checks found ("Playback test: plays · TV check: shown"); null: none run for it. */
        val checks: Words?,
        /** The user's choice in Formats; null: Automatic. */
        val choice: Override?,
        /** What happens to it now ("plays here", "server converts the picture", "tone-mapped here"). */
        val result: Words,
        /** Where the sources disagree, in words; null: they don't. */
        val disagreement: Words? = null,
        /** The change that would settle it, and its button's words. */
        val fix: SettingsChange? = null,
        val fixLabel: Words? = null,
        /** The choice in words where Formats' own don't fit (subtitles: "Server burns it in"). */
        val choiceWords: Words? = null,
        /** Whether Android reports it (HDR formats). */
        val reported: Boolean = false,
    ) {
        val choiceLabel: Words get() = choiceWords ?: choice?.let { Words.of(it.label) } ?: words("devplays_automatic")
    }

    /** Every row, picture then HDR then sound then subtitles; formats nothing reports or checked left out, except the common ones. */
    fun rows(caps: DeviceCapabilities, settings: PlaybackSettings): List<Row> =
        picture(caps, settings) + listOfNotNull(h264Profiles(caps, settings), interlaced(caps, settings)) + hdr(caps, settings) + sound(caps, settings) + subtitles(caps, settings)

    /** Whether [row]'s choice is on the Subtitles page (styled files); the other kinds the server draws in are under Advanced. */
    fun setInSubtitles(row: Row): Boolean = row.id == subtitleId(SubtitleKind.ASS)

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
                caps.engine == PlayerEngine.MPV -> words("devplays_sub_mpv")
                caps.engine != PlayerEngine.MEDIA3 -> if (kind == SubtitleKind.SRT || kind == SubtitleKind.WEBVTT) words("devplays_sub_apple") else words("devplays_sub_apple_burns")
                kind == SubtitleKind.ASS -> words("devplays_sub_libass")
                kind.picture -> words("devplays_sub_media3_pictures")
                else -> words("devplays_sub_media3_text")
            }
            val checks = r?.let { words("devplays_test", it.detail ?: if (drawn == true) words("devplays_drawn_on_time") else words("devplays_not_drawn")) }
            var row = Row(
                subtitleId(kind), words("devplays_kind_subtitles", kind.label), Group.SUBTITLES, android, null, checks,
                if (burned) Override.NEVER else null,
                if (burned) words("devplays_server_burns_in") else words("devplays_drawn_here"),
                choiceWords = if (burned) words("devplays_burn_in") else null,
            )
            if (drawn == false && !burned) row = row.copy(
                disagreement = words("devplays_not_drawn_in_test"),
                fix = SettingsChange.BurnInSubtitles(kind.id), fixLabel = words("devplays_burn_in"))
            row
        }.filter { it.checks != null || it.choice != null } // Only what the playback test (TV) found, or a choice made.
    }

    /** The playback test's sound clips of [codec], in words: "stereo plays · 5.1 plays (…, 6 channels, every speaker on its own channel)". */
    private fun soundTest(check: DeviceCheck?, codec: String): Pair<Words?, CheckedClip?> {
        val clips = check?.clips ?: return null to null
        var misplaced: CheckedClip? = null
        val parts = PlaybackTest.CLIPS.filter { it.kind == ClipKind.AUDIO && it.codec == codec }.mapNotNull { c ->
            val r = clips[c.key] ?: return@mapNotNull null
            val plain = c.label.removePrefix(codecLabel(codec)).trim().ifEmpty { c.label }
            val name: Any = if (c.decodedHere) words("devplays_decoded_here_name", plain) else plain
            if (r.placement?.placed == false) misplaced = r
            val played = r.outcome == Outcome.PASSED || r.outcome == Outcome.FALLBACK
            val how = if (c.channels > 2 && played) listOfNotNull(
                r.decoder?.let(Decoders::describe),
                r.channels?.let { plural("devplays_channels", it, it) },
                ChannelPlacement.words(r.placement, r.channels, inSentence = true).takeIf { r.channels != null || r.placement != null },
            ).takeIf { it.isNotEmpty() }?.joined(words("words_comma")) else null
            how?.let { words("devplays_clip_outcome_how", name, r.outcome.lower, it) } ?: words("devplays_clip_outcome", name, r.outcome.lower)
        }
        val library = if (codec == "aac") PlaybackTest.libraryOnly(check, PlaybackTest.HE_AAC) else null
        return listOfNotNull(parts.takeIf { it.isNotEmpty() }?.let { words("devplays_test", it.joined()) }, library?.let { Words.of(it) }).takeIf { it.isNotEmpty() }?.joined() to misplaced
    }

    /** The row's id for interlaced video (1080i TV recordings, DVDs). */
    const val INTERLACED = "interlaced"

    /**
     * Interlaced video: the device's hardware decoders deinterlace it (how well varies by box), its
     * software decoder doesn't (the server does then); the TV check's interlaced clip says whether it
     * looked combed, and "Server deinterlaces" (Picture & Sound) has the server do it for everything.
     */
    private fun interlaced(caps: DeviceCapabilities, settings: PlaybackSettings): Row? {
        if (caps.video.isEmpty()) return null
        val seen = TvCheck.byFormat(settings.deviceCheck?.seen.orEmpty())[TvCheck.INTERLACED]
        val hardware = caps.video.values.any { it.hardware }
        val onServer = settings.deinterlaceOnServer
        var row = Row(
            INTERLACED, words("devplays_interlaced"), Group.PICTURE,
            if (hardware) words("devplays_hardware_deinterlace") else words("devplays_software_only_deinterlace"),
            null,
            seen?.let { words("devplays_tv_check", when (it.answer) { Answer.YES -> words("devplays_smooth_no_comb"); Answer.NO -> words("devplays_looked_combed"); else -> words("devplays_not_sure") }) },
            if (onServer) Override.NEVER else null,
            if (onServer || !hardware) words("devplays_server_deinterlaces_it") else words("devplays_deinterlaced_here"),
        )
        row = when {
            seen?.answer == Answer.NO && !onServer -> row.copy(
                disagreement = words("devplays_combed_but_here"),
                fix = SettingsChange.DeinterlaceOnServer, fixLabel = words("devplays_server_deinterlaces"))
            else -> row
        }
        return row
    }

    /**
     * [codec]'s 10-bit files where Nitrate's software decoder takes them here ([DecodeGroups.H264_TEN_BIT]):
     * what the device check found on the library's own (or how many it hasn't timed), and whether
     * they were too slow; null where that's not how they play.
     */
    private fun tenBitGroup(caps: DeviceCapabilities, settings: PlaybackSettings, codec: String): Pair<Words?, Boolean>? {
        val key = DecodeGroups.H264_TEN_BIT.takeIf { codec == DecodeGroups.codecOf(it) && it in DecodeGroups.here(caps, settings) } ?: return null
        val r = settings.deviceCheck?.clips?.get(PlaybackTest.libraryKey(key))
        return DecodeGroups.libraryNote(settings, key) to (r != null && r.outcome != Outcome.PASSED && r.outcome != Outcome.FALLBACK)
    }

    /**
     * H.264 4:2:2 and 4:4:4 ([CapabilityRules.H264_422]), where the device's decoders lack them and
     * Nitrate's software decoder takes them: the playback test's and the TV check's 4:2:2 clips, and
     * Server converts offered when either stuttered (a slow box can't decode them in software).
     */
    private fun h264Profiles(caps: DeviceCapabilities, settings: PlaybackSettings): Row? {
        val cap = CapabilityRules.h264Profiles(caps, settings) ?: return null
        val name = capabilityLabel(cap.id)
        val clip = PlaybackTest.CLIPS.firstOrNull { it.profile == "high 4:2:2" }
        val test = clip?.let { settings.deviceCheck?.clips?.get(it.key)?.outcome }
        val seen = TvCheck.byFormat(settings.deviceCheck?.seen.orEmpty())[TvCheck.H264_422]
        // The library's own 4:2:2 files, timed here (or how many aren't yet).
        val library = settings.deviceCheck?.clips?.get(PlaybackTest.libraryKey(DecodeGroups.H264_422))?.outcome
        val checks = listOfNotNull(
            test?.let { words("devplays_test", it.lower) },
            seen?.let { words("devplays_tv_check", when (it.answer) { Answer.YES -> words("outcome_passed_lower"); Answer.NO -> words("devplays_not_smooth"); else -> words("devplays_not_sure") }) },
            DecodeGroups.libraryNote(settings, DecodeGroups.H264_422),
        ).takeIf { it.isNotEmpty() }?.joined()
        val choice = settings.overrides[cap.id]
        val row = Row(cap.id, Words.of(name), Group.PICTURE, words("devplays_422_android"), null, checks, choice,
            if (cap.allowed) words("devplays_422_here") else Decoders.serverConverts(cap.id))
        val badly = seen?.answer == Answer.NO || listOfNotNull(test, library).any { it != Outcome.PASSED && it != Outcome.FALLBACK }
        return if (badly && choice == null) row.copy(
            disagreement = words("devplays_422_stuttered"),
            fix = SettingsChange.ConvertHere(cap.id), fixLabel = words("devplays_server_converts", name)) else row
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
            val android = v?.let {
                val bits = words("audiopath_bits", if (it.tenBit) 10 else 8)
                val kind = if (it.hardware) words("devplays_hardware") else words("devplays_software")
                CodecLevels.decoderWords(it)?.let { d -> words("devplays_android_caps_decoder", it.maxHeight, bits, kind, d) } ?: words("devplays_android_caps", it.maxHeight, bits, kind)
            } ?: words("devplays_no")
            val checks = listOfNotNull(
                test?.let { words("devplays_test", it.lower) },
                tvCheck?.let { words("devplays_tv_check", if (it.answer == Answer.YES) words("outcome_passed_lower") else if (it.answer == Answer.NO) words("devplays_not_smooth") else words("devplays_not_sure")) },
                PlaybackTest.measured(settings.deviceCheck, id)?.let { if (it.key == "ptest_hardest_smooth" || it.key == "ptest_hardest_smooth_frames") words("devplays_hardest_smooth") else words("devplays_hardest_demanding") }
                    ?: DecodeGroups.libraryNote(settings, id),
            ).plus(listOfNotNull(tenBitGroup(caps, settings, id)?.first)).takeIf { it.isNotEmpty() }?.joined()
            val plays = test?.let { it == Outcome.PASSED || it == Outcome.FALLBACK } ?: tvCheck?.answer?.let { if (it == Answer.UNSURE) null else it == Answer.YES }
            val choice = settings.overrides[id]
            val name = capabilityLabel(id)
            var row = Row(id, Words.of(name), Group.PICTURE, android, null, checks, choice,
                if (cap.allowed) Decoders.playsHere(id) else Decoders.serverConverts(id))
            // The level and frame-rate clips against the decoder's rating.
            val rated = speedClips(settings.deviceCheck, id, v)
            row = row.copy(checks = listOfNotNull(row.checks, rated?.first).takeIf { it.isNotEmpty() }?.joined())
            val tenBitSlow = tenBitGroup(caps, settings, id)?.second == true
            row = when {
                // Its 10-bit files, decoded in software here, too much for this box: the server converts 10-bit only.
                tenBitSlow && choice == null -> row.copy(
                    disagreement = words("devplays_ten_bit_slow"),
                    fix = SettingsChange.EightBitOnly(id), fixLabel = words("tvcheck_convert_bit_h"))
                rated?.second != null && choice == null -> row.copy(
                    disagreement = rated.second,
                    fix = rated.third, fixLabel = rated.third?.let { words("devplays_set_this_device", name) })
                plays == true && v == null && choice == null -> row.copy(
                    disagreement = words("devplays_plays_unreported"),
                    fix = SettingsChange.ForceAllow(id), fixLabel = words("devplays_set_this_device", name))
                plays == false && v != null && choice == null -> row.copy(
                    disagreement = words("devplays_reported_plays_badly"),
                    fix = SettingsChange.ConvertHere(id), fixLabel = words("devplays_server_converts", name))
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
    private fun speedClips(check: DeviceCheck?, codec: String, v: VideoCodecCaps?): Triple<Words, Words?, SettingsChange?>? {
        val clips = check?.clips ?: return null
        val tried = PlaybackTest.CLIPS.filter { it.codec == codec && (it.level != null && it.fps == 24 || it.fps != 24) }
            .mapNotNull { c -> clips[c.key]?.let { c to (it.outcome == Outcome.PASSED || it.outcome == Outcome.FALLBACK) } }
        if (tried.isEmpty()) return null
        val found = tried.map { (c, ok) -> c.label.removePrefix(codecLabel(codec)).trim().let { n -> if (ok) words("devplays_clip_plays", n) else words("devplays_clip_plays_badly", n) } }.joined()
        val beyond = tried.firstOrNull { (c, ok) -> ok && v != null && !c.claimed(DeviceCapabilities(mapOf(codec to v), emptyMap(), emptySet(), 3840, 2160, "")) }
        val short = tried.firstOrNull { (c, ok) -> !ok && v != null && c.claimed(DeviceCapabilities(mapOf(codec to v), emptyMap(), emptySet(), 3840, 2160, "")) }
        return when {
            beyond != null -> Triple(found, words("devplays_beyond_rating", beyond.first.label.removePrefix(codecLabel(codec)).trim()), SettingsChange.ForceAllow(codec))
            short != null -> Triple(found, words("devplays_rated_but_badly", short.first.label.removePrefix(codecLabel(codec)).trim()), null)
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
                CapabilityRules.hdrFormats(caps, settings).any { it.id == id && it.allowed } -> words("videopath_shown_as", name)
                f == "HDR10Plus" && "HDR10" in allowed -> words("outcome_fallback_lower")
                transfer != null && ToneMapping.here(caps, settings, transfer) -> words("decoders_tone_mapped_here")
                f == "DOVI" && ("DOVIWithHDR10" in allowed) -> words("devplays_hdr10_layer")
                else -> words("decoders_server_tone_maps")
            }
            // The playback test's clips of this HDR in each codec (HEVC, AV1, VP9 for HDR10), decoder named.
            val byCodec = PlaybackTest.CLIPS.filter { it.kind == ClipKind.VIDEO && it.hdr == f && it.dolbyVisionProfile == null }
                .mapNotNull { c -> settings.deviceCheck?.clips?.get(c.key)?.let { c to it } }
            val tested = byCodec.map { (c, r) -> r.decoder?.let { words("devplays_clip_outcome_how", codecLabel(c.codec), r.outcome.lower, Decoders.describe(it)) } ?: words("devplays_clip_outcome", codecLabel(c.codec), r.outcome.lower) }
                .takeIf { it.isNotEmpty() }?.let { words("devplays_test", it.joined()) }
            val ownProfile7 = if (f == "DOVI") PlaybackTest.libraryOnly(settings.deviceCheck, PlaybackTest.PROFILE_7) else null
            val tvSaid = shown?.let { val what = if (it == Answer.YES) words("devplays_shown") else words("devplays_not_shown"); if (phone) words("devplays_tv_check_phone", what, latest?.phone ?: Words.NONE) else words("devplays_tv_check", what) }
            val checks = listOfNotNull(tvSaid, tested, ownProfile7?.let { Words.of(it) }).takeIf { it.isNotEmpty() }?.joined()
            val decodes = { ok: Boolean -> byCodec.filter { (_, r) -> (r.outcome == Outcome.PASSED || r.outcome == Outcome.FALLBACK) == ok }.map { (c, _) -> codecLabel(c.codec) } }
            val someFail = decodes(false).takeIf { it.isNotEmpty() && decodes(true).isNotEmpty() }
            // The TV check wins; without an answer, the HDMI report.
            val takes = shown?.let { it == Answer.YES } ?: inReport
            var row = Row(id, Words.of(name), Group.HDR, if (reported) words("devplays_yes") else words("devplays_no"), inReport?.let { if (it) words("devplays_listed") else words("devplays_not_listed") }, checks, choice, result, reported = reported)
            row = when {
                takes == true && !reported && choice == null -> row.copy(
                    disagreement = if (shown == Answer.YES) (if (phone) words("devplays_phone_measured_unreported") else words("devplays_tv_showed_unreported")) else words("devplays_hdmi_lists_unreported"),
                    fix = SettingsChange.ForceAllow(id), fixLabel = words("devplays_set_this_device", name))
                shown == Answer.NO && (reported || choice == Override.ALWAYS) && choice != Override.NEVER -> row.copy(
                    disagreement = when {
                        choice == Override.ALWAYS && phone -> words("devplays_set_but_phone_not_shown")
                        choice == Override.ALWAYS -> words("devplays_set_but_tv_not_shown")
                        phone -> words("devplays_reported_but_phone_not_shown")
                        else -> words("devplays_reported_but_tv_not_shown")
                    }.let { w -> WiringDetect.hint(id, settings.wiringNow)?.let { listOf(w, it).joined() } ?: w },
                    fix = SettingsChange.ConvertHere(id), fixLabel = words("devplays_server_converts", name))
                shown == null && inReport == false && reported -> row.copy(
                    disagreement = words("devplays_reported_not_listed"))
                // One codec's HDR failing while another's plays is about that codec: Server converts it in Formats if its HDR files fail.
                someFail != null -> row.copy(
                    disagreement = words("devplays_some_codecs_fail", listed(someFail), name, listed(decodes(true))))
                else -> row
            }
            row
        }.filter { it.reported || it.hdmi != null || it.checks != null || it.choice != null || it.id in COMMON_HDR }
        val toneMap = ToneMapping.capability(caps, settings)?.let { cap ->
            Row(
                ToneMapping.ID, Words.of(capabilityLabel(ToneMapping.ID)), Group.HDR,
                words("devplays_asks_decoder"), null,
                listOfNotNull(ToneMapping.found(settings.deviceCheck)?.let { words("devplays_test", it) }, ToneMapping.leftAsHdr(caps, settings)).takeIf { it.isNotEmpty() }?.joined(),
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
                a == null || !a.supported -> words("devplays_no")
                a.passthrough && a.decoder != null -> words("devplays_passed_or_decoded")
                a.passthrough -> words("devplays_passed_through")
                else -> words("devplays_decoded_here")
            }
            val checks = listOfNotNull(
                receiver?.let {
                    if (it.phone != null && it.answer == Answer.NO) words("devplays_tv_check_phone_heard_nothing")
                    else words("devplays_tv_check_receiver", when (it.answer) { Answer.YES -> words("devplays_showed_it"); Answer.NO -> words("devplays_did_not_show_it"); Answer.UNSURE -> words("devplays_not_sure") })
                },
                timing?.let { words("devplays_sound_timing", it.verdict.lower) },
                tested,
            ).takeIf { it.isNotEmpty() }?.joined()
            val choice = settings.overrides[id]
            val result = when {
                !cap.allowed -> Decoders.serverConverts(id)
                id in settings.decodeHere -> words("devplays_decoded_here_chosen")
                a?.passthrough == true -> words("devplays_sent_untouched")
                else -> words("devplays_decoded_here")
            }
            var row = Row(id, Words.of(capabilityLabel(id)), Group.SOUND, android, inReport?.let { if (it) words("devplays_listed") else words("devplays_not_listed") }, checks, choice, result)
            row = when {
                // A 5.1 walk with speakers in the wrong place: the decoder's doing; the server converting it puts them right.
                misplaced != null && choice != Override.NEVER -> row.copy(
                    disagreement = words("devplays_misplaced", ChannelPlacement.words(misplaced.placement, null, inSentence = true)),
                    fix = SettingsChange.ConvertHere(id), fixLabel = words("devplays_server_converts", capabilityLabel(id)))
                inReport == true && a?.passthrough != true -> row.copy(
                    disagreement = words("devplays_listed_not_passed"))
                // Not shown, or nothing heard by the phone, though sent untouched: decoding it here (or the server
                // converting it) is offered alike, never made; settled once it's chosen.
                receiver?.answer == Answer.NO && receiver.passthrough == true && id !in settings.decodeHere && choice != Override.NEVER -> {
                    val notShown = if (receiver.phone != null) words("devplays_phone_heard_nothing") else words("devplays_receiver_not_shown")
                    val decodes = a?.decoder != null
                    row.copy(
                        disagreement = words("devplays_sent_untouched_but", notShown, WiringDetect.hint(id, settings.wiringNow) ?: words("devplays_check_decode_mode")),
                        fix = if (decodes) SettingsChange.DecodeHere(id) else SettingsChange.ConvertHere(id),
                        fixLabel = if (decodes) words("devplays_decode_here", capabilityLabel(id)) else words("devplays_server_converts", capabilityLabel(id)),
                    )
                }
                a?.supported != true && receiver?.answer == Answer.YES && choice == null -> row.copy(
                    disagreement = words("devplays_receiver_showed_unreported"),
                    fix = SettingsChange.ForceAllow(id), fixLabel = words("devplays_set_this_device", capabilityLabel(id)))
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
