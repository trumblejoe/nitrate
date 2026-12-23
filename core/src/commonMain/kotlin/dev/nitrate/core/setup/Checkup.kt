package dev.nitrate.core.setup

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.isBlank
import dev.nitrate.core.words.words
import dev.nitrate.core.words.code
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.backup.DeviceBackups
import dev.nitrate.core.backup.DeviceSettings
import dev.nitrate.core.backup.Difference
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.CheckClip
import dev.nitrate.core.playback.EdidFacts
import dev.nitrate.core.playback.PlayTrouble
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackTest
import dev.nitrate.core.playback.SoundOutput
import dev.nitrate.core.playback.Speakers
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import dev.nitrate.core.playback.SetBySource

/**
 * The checks a device can run, gathered in one place (Settings → Checkup): what each covers, whether
 * it's been run, and why it's worth running again. Worked out from what the checks already keep
 * ([PlaybackSettings.deviceCheck], [PlaybackSettings.measuredSync], [PlaybackSettings.speakerLayouts])
 * and when the HDMI setup last changed ([HdmiStamp]); nothing here runs a check or changes a setting.
 */
enum class CheckupPart(val id: String, val title: Words, val covers: Words, val takes: Words, val tvOnly: Boolean = true) {
    SPEAKERS("speakers", words("checkup_speakers"), words("checkup_speakers_covers"), words("checkup_speakers_takes"), tvOnly = false),
    PLAYBACK_TEST("playback", words("checkup_playback"), words("checkup_playback_covers"), words("checkup_playback_takes")),
    TV_CHECK("tvcheck", words("checkup_tvcheck"), words("checkup_tvcheck_covers"), words("checkup_tvcheck_takes")),
    SOUND_TIMING("soundtiming", words("checkup_timing"), words("checkup_timing_covers"), words("checkup_timing_takes")),
    AUDIO_SYNC("avsync", words("checkup_sync"), words("checkup_sync_covers"), words("checkup_sync_takes")),
}

enum class CheckupState(val label: Words) {
    TO_DO(words("checkup_state_to_do")),
    RUN_AGAIN(words("checkup_state_run_again")),
    NEW_PARTS(words("checkup_state_new_parts")),
    UP_TO_DATE(words("checkup_state_up_to_date")),
    NOT_HERE(words("checkup_state_not_here")),
}

/** One check's place in the Checkup: why it's due, if it is, and how much of it is new. */
data class CheckupItem(
    val part: CheckupPart,
    val state: CheckupState,
    /** Why, in a few words each ("New sound output: Denon AVR (HDMI)", "TV or receiver changed"). */
    val reasons: List<Words> = emptyList(),
    /** When it last ran (ms), if it has. */
    val lastMs: Long? = null,
    /** Parts the check gained since it ran (clips, formats): offered as "New ones only". */
    val newParts: List<String> = emptyList(),
) {
    val due: Boolean get() = state == CheckupState.TO_DO || state == CheckupState.RUN_AGAIN || state == CheckupState.NEW_PARTS
}

/**
 * The HDMI device the box last read (EDID, where it can: core [EdidFacts]) and since when, kept per
 * device so a check run before a new TV or receiver came along can say so. [sinceMs] 0: the first
 * reading, when nothing is known to have changed.
 */
@Serializable
data class HdmiStamp(
    val signature: String,
    val label: String,
    val sinceMs: Long = 0,
    /** A different reading not yet confirmed ([HdmiIdentity.confirmed] false), and when it was first seen. */
    val pending: String? = null,
    val pendingSinceMs: Long = 0,
    /** The HDR formats the HDMI report lists ("HDR10", "HLG"…), when it could be read; null with only Android's stand-in ([dev.nitrate.core.playback.ToneMapping]). */
    val hdr: Set<String>? = null,
    /** The sound formats the HDMI report lists ([dev.nitrate.core.playback.AvSync.outputLabel] keys: "ac3", "eac3", "truehd", "dts"…), when it could be read. */
    val formats: Set<String>? = null,
)

/**
 * A software version the Checkup watches ([Checkup.VERSION_SYSTEM]: this device's system build;
 * [Checkup.VERSION_RECEIVER]: the networked receiver's firmware; [Checkup.VERSION_SAID]: the user
 * said the TV or receiver was updated) and since when it's been this one ([sinceMs] 0: the first
 * reading, when nothing is known to have changed). [label] is the receiver's name, shown in the
 * Checkup's reason; empty for the others.
 */
@Serializable
data class VersionStamp(val version: String, val label: String, val sinceMs: Long = 0)

/**
 * Who's on the other end of HDMI, as far as this device can tell: from the HDMI report (EDID,
 * [confirmed]), or where that can't be read, from what Android itself sees (the TV's picture modes
 * and HDR types, the HDMI sound output's name and formats), which a TV turning off can change for a
 * moment: such a reading counts only once it's seen again a while later ([Checkup.CONFIRM_MS]).
 */
data class HdmiIdentity(val signature: String, val label: String, val confirmed: Boolean)

/**
 * One sound output this device has known (speakers chosen, audio sync timed, or a receiver model
 * said for it), whether or not it's connected now: its checks can only run while it is.
 */
data class OutputStatus(
    val key: String,
    val label: Words,
    val inUse: Boolean,
    val speakers: dev.nitrate.core.playback.SpeakerLayout? = null,
    /** Audio sync: when it was timed (ms), and whether by the phone or only a starting point. */
    val syncedAtMs: Long? = null,
    val syncTimed: Boolean = false,
    val model: String? = null,
) {
    /** Headphones, Bluetooth and the like: no speakers to ask about. */
    val stereoOnly: Boolean get() = key.substringBefore(':').let { k -> dev.nitrate.core.playback.OutputKind.entries.firstOrNull { it.name == k }?.stereoOnly == true }
}

/** What the Checkup goes by on this device. */
data class CheckupFacts(
    val tv: Boolean,
    val settings: PlaybackSettings,
    /** This device's model ([dev.nitrate.core.playback.DeviceCapabilities.model]). */
    val model: String,
    /** The sound output in use (or on a computer, the HDMI device's). */
    val output: SoundOutput?,
    /** The HDMI device's own report, where the box can read it. */
    val report: EdidFacts? = null,
    /** The Companion's TV & receiver clips; null: not known (no answer yet), empty: none (no Companion). */
    val clips: List<CheckClip>? = null,
    /** Surround formats this device sends untouched ([dev.nitrate.core.playback.SoundTiming.toCheck]). */
    val timeable: List<String> = emptyList(),
    val companion: Boolean = false,
    /** This device's system build now ([dev.nitrate.core.playback.DeviceCheck.system]); null where it isn't known. */
    val system: String? = null,
    /** What this device reports it plays (for parts that apply only to some devices, such as HDR to SDR here). */
    val caps: dev.nitrate.core.playback.DeviceCapabilities? = null,
)

object Checkup {

    /** Each check that applies here, the ones worth running first. */
    fun items(f: CheckupFacts): List<CheckupItem> = buildList {
        speakers(f)?.let(::add)
        if (f.tv) {
            add(playbackTest(f))
            add(tvCheck(f))
            soundTiming(f)?.let(::add)
            add(audioSync(f))
        }
    }.sortedBy { if (it.due) 0 else if (it.state == CheckupState.UP_TO_DATE) 1 else 2 }

    /**
     * Every sound output this device has known, the one in use first: speakers, audio sync (timed
     * here or only a starting point, and when), the receiver model said for it.
     */
    fun outputs(settings: PlaybackSettings, current: SoundOutput?): List<OutputStatus> {
        val keys = (listOfNotNull(current?.key) + settings.speakerLayouts.keys + settings.receiverBrands.keys + settings.receiverModels.keys +
            settings.measuredSync.keys.map { it.substringBefore('#') }.filter { ':' in it && !it.startsWith("display:") }).distinct()
        return keys.map { key ->
            val sync = settings.measuredSync[AvSync.deviceKey(key, settings.tunneling)] ?: settings.measuredSync[key]
            OutputStatus(
                key = key,
                label = if (key == current?.key) current.label else outputLabel(key),
                inUse = key == current?.key,
                speakers = settings.speakerLayouts[key],
                syncedAtMs = sync?.atMs?.takeIf { it > 0 },
                syncTimed = sync?.byPhone == true,
                model = dev.nitrate.core.playback.Equipment.receiverLabel(settings, key).ifBlank { null },
            )
        }.sortedByDescending { it.inUse }
    }

    /** An output's line in words: speakers, audio sync, model, and whether it's connected ([date] words a time). */
    fun outputDetail(o: OutputStatus, date: (Long) -> String): Words = listOfNotNull(
        o.speakers?.let { words("checkup_out_speakers", it.label) } ?: words("checkup_out_speakers_not_set").takeUnless { o.stereoOnly },
        when {
            o.syncTimed && o.syncedAtMs != null -> words("checkup_out_sync_timed", date(o.syncedAtMs))
            o.syncedAtMs != null -> words("checkup_out_sync_start")
            else -> words("checkup_out_sync_not_timed")
        },
        o.model?.let { Words.plain(it) },
        words("checkup_out_not_connected").takeUnless { o.inUse },
    ).joined()

    /** "DENON-AVR (HDMI)" from a stored output key ("HDMI:DENON-AVR"). */
    fun outputLabel(key: String): Words {
        val kind = dev.nitrate.core.playback.OutputKind.entries.firstOrNull { it.name == key.substringBefore(':') }
        val name = key.substringAfter(':', "").trim()
        return when {
            kind == null -> Words.plain(key)
            name.isBlank() -> kind.label
            else -> words("output_named", name, kind.label)
        }
    }

    /** The due checks for the admin's Household devices page: check → state and why. */
    fun summaryLines(items: List<CheckupItem>): List<dev.nitrate.core.playback.SummaryLine> =
        items.filter { it.due }.map { dev.nitrate.core.playback.SummaryLine(it.part.title, (listOf(it.state.label) + it.reasons).joined()) }

    /** Each due check with its reasons, as the menu's mark remembers them: a new reason marks Settings again. */
    fun reasonKeys(items: List<CheckupItem>): Set<String> =
        items.filter { it.due }.map { "${it.part.id}:${it.state.name}:${it.reasons.joinToString("|") { r -> r.code() }}" }.toSet()

    /** Run what's due: the due checks that can run here, in the Checkup's order (speakers first, the phone's audio sync last). */
    fun runOrder(items: List<CheckupItem>): List<CheckupItem> = items.filter { it.due }.sortedBy { it.part.ordinal }

    /**
     * Roughly how long [items] take, in minutes, for "about 25 min": speakers a moment, the playback
     * test 3, the TV check a half minute a clip (8 when its clips aren't known), sound timing 4 a
     * format, the phone's audio sync about 10.
     */
    fun minutes(items: List<CheckupItem>, clips: Int? = null, formats: Int = 1): Int = items.sumOf { i ->
        when (i.part) {
            CheckupPart.SPEAKERS -> 1
            CheckupPart.PLAYBACK_TEST -> if (i.state == CheckupState.NEW_PARTS) 1 else 3
            CheckupPart.TV_CHECK -> if (i.state == CheckupState.NEW_PARTS) (i.newParts.size + 1) / 2 else clips?.let { (it + 1) / 2 } ?: 8
            CheckupPart.SOUND_TIMING -> 4 * (if (i.state == CheckupState.NEW_PARTS) i.newParts.size else formats).coerceAtLeast(1)
            CheckupPart.AUDIO_SYNC -> 10
        }
    }.coerceAtLeast(1)

    /** A snapshot's check in words ("run": Run what's due). */
    fun partTitle(id: String): Words = if (id == "run") words("checkup_run_due") else CheckupPart.entries.firstOrNull { it.id == id }?.title ?: words("checkup_a_check")

    /** How many are due, for the Settings line ("2 to run"). */
    fun dueCount(items: List<CheckupItem>): Int = items.count { it.due }

    /**
     * Formats where what the device reports, the HDMI report and the checks disagree
     * ([dev.nitrate.core.playback.DevicePlays]), as the menu's mark remembers them: a new one marks
     * Settings again, as a due check does.
     */
    fun formatKeys(caps: dev.nitrate.core.playback.DeviceCapabilities, settings: PlaybackSettings): Set<String> =
        dev.nitrate.core.playback.DevicePlays.rows(caps, settings).mapNotNull { r -> r.disagreement?.let { "formats:${r.id}:${it.code()}" } }.toSet()

    /** Fixes real plays suggest ([PlayTrouble]), shown beside the checks: they're offered in Picture & Sound. */
    fun fromPlays(settings: PlaybackSettings): Int = PlayTrouble.suggestions(settings).size

    private fun speakers(f: CheckupFacts): CheckupItem? {
        val o = f.output ?: return null
        if (o.stereoOnly) return null
        val chosen = f.settings.speakerLayouts[o.key]
            ?: return CheckupItem(CheckupPart.SPEAKERS, CheckupState.TO_DO, listOf(words("checkup_new_output", o.label)))
        val reported = f.report?.speakerLayout
        return if (reported != null && reported != chosen) {
            CheckupItem(CheckupPart.SPEAKERS, CheckupState.RUN_AGAIN, listOf(words("checkup_speakers_differ", chosen.label, reported.label)))
        } else {
            CheckupItem(CheckupPart.SPEAKERS, CheckupState.UP_TO_DATE, listOf(words("checkup_speakers_on", chosen.label, o.label)))
        }
    }

    private fun playbackTest(f: CheckupFacts): CheckupItem {
        val dc = f.settings.deviceCheck
        if (dc == null || dc.clips.isEmpty()) return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.TO_DO)
        if (dc.model != f.model) return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.RUN_AGAIN, listOf(words("checkup_other_model", dc.model)), dc.atMs)
        f.settings.versions[VERSION_ASKED]?.takeIf { it.sinceMs > dc.atMs }?.let {
            return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.RUN_AGAIN, listOf(words("checkup_admin_asked")), dc.atMs)
        }
        if (dc.system.isNotBlank() && f.system != null && dc.system != f.system) {
            return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.RUN_AGAIN, listOf(words("checkup_system_updated")), dc.atMs)
        }
        val new = newPlaybackClips(f.settings, f.caps)
        return if (new.isNotEmpty()) {
            // Clips played before, asked again only for HDR to SDR here, are named so.
            val again = new.count { it in dc.clips }
            // Subtitle kinds are named apart from sound and picture formats, and the library's own formats apart from both.
            val subtitles = new.count { k -> k !in dc.clips && PlaybackTest.CLIPS.any { it.key == k && it.subtitle != null } }
            val library = new.count { it.startsWith(PlaybackTest.libraryKey("")) }
            val reasons = listOfNotNull(
                (new.size - again - subtitles - library).takeIf { it > 0 }?.let { plural("checkup_new_formats", it, it) },
                library.takeIf { it > 0 }?.let { plural("checkup_library_formats", it, it) },
                subtitles.takeIf { it > 0 }?.let { plural("checkup_subtitle_kinds", it, it) },
                words("checkup_hdr_to_sdr").takeIf { again > 0 },
            )
            CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.NEW_PARTS, reasons, dc.atMs, new)
        } else CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.UP_TO_DATE, lastMs = dc.atMs)
    }

    /**
     * The playback test's clips this device hasn't played yet (an update added them), HDR clips
     * played before the test asked the decoder for SDR on a screen without that HDR ([ToneMapping]),
     * and formats the library now holds that weren't timed on its own files here
     * ([PlaybackSettings.libraryFormats], as [PlaybackTest.libraryKey]s: a 4:2:2 show added since).
     */
    fun newPlaybackClips(settings: PlaybackSettings, caps: dev.nitrate.core.playback.DeviceCapabilities? = null): List<String> {
        val done = settings.deviceCheck?.clips.orEmpty()
        val toneMap = caps != null && dev.nitrate.core.playback.ToneMapping.applies(caps, settings)
        val clips = PlaybackTest.CLIPS.filter { clip ->
            val c = done[clip.key] ?: return@filter true
            val t = dev.nitrate.core.playback.ToneMapping.transferOf(clip.hdr)
            toneMap && t != null && clip.dolbyVisionProfile == null && c.toneMapped == null &&
                !dev.nitrate.core.playback.ToneMapping.screenShows(caps!!, settings, t)
        }.map { it.key }
        // Only what's still timed here (a kind since set to Server converts drops out).
        val sampled = caps?.let { PlaybackTest.sampleCodecs(it, settings).toSet() }
        val library = settings.libraryFormats.keys.filter { (sampled == null || it in sampled) && PlaybackTest.libraryKey(it) !in done }.sorted().map(PlaybackTest::libraryKey)
        return clips + library
    }

    private fun tvCheck(f: CheckupFacts): CheckupItem {
        val seen = f.settings.deviceCheck?.seen.orEmpty()
        val clips = f.clips
        if (clips != null && clips.isEmpty()) return CheckupItem(CheckupPart.TV_CHECK, CheckupState.NOT_HERE, listOf(words("checkup_needs_companion")))
        val last = seen.values.maxOfOrNull { it.atMs }
        if (seen.isEmpty()) return CheckupItem(CheckupPart.TV_CHECK, CheckupState.TO_DO)
        changedSince(f, last)?.let { return CheckupItem(CheckupPart.TV_CHECK, CheckupState.RUN_AGAIN, listOf(it), last) }
        // Clips the screen's and output's own report already answer aren't new work (Baseline).
        val baseline = dev.nitrate.core.playback.Baseline.of(f.caps, f.output)
        val new = newTvClips(seen.keys, clips.orEmpty()).filter { baseline.known(it, seen) == null }
        return if (new.isNotEmpty()) CheckupItem(CheckupPart.TV_CHECK, CheckupState.NEW_PARTS, listOf(plural("checkup_new_clips", new.size, new.size)), last, new.map { it.id })
        else CheckupItem(CheckupPart.TV_CHECK, CheckupState.UP_TO_DATE, lastMs = last)
    }

    /**
     * The TV & receiver questions not answered yet on this device (by the person or a phone: a
     * phone's answer is kept under the question it answers). Without a phone, never the phone-only
     * clips ([dev.nitrate.core.playback.PhoneWatch.PHONE_ONLY]): only a watching phone plays those.
     * With one ([phone]), its own questions (film motion) not measured yet are new too; its stand-ins
     * never are (their questions are), [dev.nitrate.core.playback.PhoneWatch.withPhone] plays them.
     */
    fun newTvClips(seen: Set<String>, clips: List<CheckClip>, phone: Boolean = false): List<CheckClip> {
        val answered = seen.map { dev.nitrate.core.playback.PhoneWatch.answers(it) ?: it }.toSet()
        return clips.filter {
            it.id !in answered && (!dev.nitrate.core.playback.PhoneWatch.isPhoneOnly(it) || phone && dev.nitrate.core.playback.PhoneWatch.isOwnQuestion(it))
        }
    }

    private fun soundTiming(f: CheckupFacts): CheckupItem? {
        if (f.timeable.isEmpty()) return null
        if (!f.companion) return CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.NOT_HERE, listOf(words("checkup_needs_companion")))
        val results = f.settings.deviceCheck?.sound.orEmpty()
        if (results.isEmpty()) return CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.TO_DO)
        val last = results.values.maxOfOrNull { it.atMs }
        changedSince(f, last)?.let { return CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.RUN_AGAIN, listOf(it), last) }
        val new = f.timeable.filter { it !in results }
        return if (new.isNotEmpty()) CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.NEW_PARTS, listOf(plural("checkup_new_formats", new.size, new.size)), last, new)
        else CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.UP_TO_DATE, lastMs = last)
    }

    private fun audioSync(f: CheckupFacts): CheckupItem {
        val o = f.output
        val key = AvSync.deviceKey(o?.key, f.settings.tunneling)
        val m = f.settings.measuredSync[key]
            ?: return CheckupItem(
                CheckupPart.AUDIO_SYNC, CheckupState.TO_DO,
                listOfNotNull(o?.let { if (f.settings.tunneling) words("checkup_not_timed_tunnelled", it.label) else words("checkup_not_timed", it.label) }),
            )
        if (!m.byPhone) {
            return CheckupItem(CheckupPart.AUDIO_SYNC, CheckupState.RUN_AGAIN, listOf(words("checkup_starting_point")), m.atMs.takeIf { it > 0 })
        }
        changedSince(f, m.atMs)?.let { return CheckupItem(CheckupPart.AUDIO_SYNC, CheckupState.RUN_AGAIN, listOf(it), m.atMs) }
        return CheckupItem(CheckupPart.AUDIO_SYNC, CheckupState.UP_TO_DATE, listOfNotNull(m.label.takeUnless { it.isBlank }), m.atMs)
    }

    /** "TV or receiver changed" when the HDMI device changed after [lastMs]. */
    /**
     * Why a check run at [lastMs] is out of date: a new TV or receiver, the receiver's or this
     * device's software updated since, or the user saying the TV or receiver was updated.
     */
    private fun changedSince(f: CheckupFacts, lastMs: Long?): Words? {
        lastMs ?: return null
        val s = f.settings
        s.hdmi?.takeIf { it.sinceMs > lastMs }?.let { return words("checkup_hdmi_changed", it.label) }
        s.versions[VERSION_RECEIVER]?.takeIf { it.sinceMs > lastMs }?.let { return words("checkup_receiver_updated", it.label, it.version) }
        s.versions[VERSION_SAID]?.takeIf { it.sinceMs > lastMs }?.let { return words("checkup_said_updated") }
        s.versions[VERSION_ASKED]?.takeIf { it.sinceMs > lastMs }?.let { return words("checkup_admin_asked") }
        s.versions[VERSION_SYSTEM]?.takeIf { it.sinceMs > lastMs }?.let { return words("checkup_system_updated") }
        return null
    }

    const val VERSION_SYSTEM = "system"
    const val VERSION_RECEIVER = "receiver"
    const val VERSION_SAID = "said"
    const val VERSION_ASKED = "asked"

    /** An admin asked this device to run its checks at [askedAtMs]: everything run before it comes due (once per ask). */
    fun noteAsked(settings: PlaybackSettings, askedAtMs: Long?): PlaybackSettings {
        val at = askedAtMs?.takeIf { it > 0 } ?: return settings
        if ((settings.versions[VERSION_ASKED]?.sinceMs ?: 0) >= at) return settings
        return settings.copy(versions = settings.versions + (VERSION_ASKED to VersionStamp(at.toString(), "", sinceMs = at)))
    }

    /**
     * [settings] with [key]'s version noted: the first reading counts from 0, a different one from
     * [nowMs]; nothing read ([version] null or blank) says nothing about a change.
     */
    fun noteVersion(settings: PlaybackSettings, key: String, version: String?, label: String, nowMs: Long): PlaybackSettings {
        val v = version?.trim()?.takeIf { it.isNotEmpty() } ?: return settings
        val old = settings.versions[key]
        if (old?.version == v) return settings
        return settings.copy(versions = settings.versions + (key to VersionStamp(v, label, sinceMs = if (old == null) 0 else nowMs)))
    }

    /** The user said the TV or receiver was updated (one the box can't read): its timing checks come due. */
    fun saidUpdated(settings: PlaybackSettings, nowMs: Long): PlaybackSettings =
        settings.copy(versions = settings.versions + (VERSION_SAID to VersionStamp(nowMs.toString(), "", sinceMs = nowMs)))

    /** A reading that isn't the HDMI report counts once it's seen again at least this long after. */
    const val CONFIRM_MS = 60_000L

    /** The HDMI report as an identity: confirmed at once. */
    fun identity(r: EdidFacts): HdmiIdentity =
        HdmiIdentity(signature(r), listOf(r.maker, r.name).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "HDMI device" }, confirmed = true)

    /**
     * What Android sees of the TV and receiver when the HDMI report can't be read: the picture modes
     * ("3840x2160@60"…), HDR types, and the HDMI sound output's name, channels and formats.
     */
    fun standIn(modes: List<String>, hdr: Collection<String>, output: SoundOutput?): HdmiIdentity? {
        if (modes.isEmpty() && output == null) return null
        val sig = listOf(
            modes.distinct().sorted().joinToString("+"), hdr.sorted().joinToString("+"),
            output?.key.orEmpty(), output?.maxChannels ?: "", output?.claims.orEmpty().sorted().joinToString("+"),
        ).joinToString("|")
        val biggest = modes.mapNotNull { m -> m.substringBefore('@').split('x').mapNotNull(String::toIntOrNull).takeIf { it.size == 2 } }.maxByOrNull { it[0] * it[1] }
        val label = output?.name?.takeIf { it.isNotBlank() }
            ?: listOfNotNull("a TV", biggest?.let { if (it[1] >= 2160) "4K" else "${it[1]}p" }, hdr.sorted().firstOrNull()).joinToString(" · ")
        return HdmiIdentity("android|$sig", label, confirmed = false)
    }

    /** What identifies the HDMI device and what it says about itself; never its serial (never read). */
    fun signature(r: EdidFacts): String = listOf(
        r.maker, r.name, r.videoLatencyMs, r.audioLatencyMs, r.interlacedVideoLatencyMs, r.interlacedAudioLatencyMs,
        r.formats.sorted().joinToString("+"), r.pcmChannels, r.dtsX, r.truehdAtmos, r.speakers.joinToString("+"), r.hdr.sorted().joinToString("+"),
    ).joinToString("|")

    /**
     * [settings] with the HDMI device just read ([report]) noted: unchanged when it's the same one (or
     * nothing could be read: that says nothing about a change); the first reading counts from 0.
     */
    fun noteHdmi(settings: PlaybackSettings, report: EdidFacts?, nowMs: Long): PlaybackSettings {
        report ?: return settings
        val id = identity(report)
        val noted = noteHdmi(settings, id, nowMs)
        // What the report lists for HDR, kept with the device it's from (not with one still unconfirmed).
        val h = noted.hdmi ?: return noted
        val hdr = report.hdr.toSet()
        val formats = report.formats.toSet()
        return if (h.signature == id.signature && (h.hdr != hdr || h.formats != formats)) noted.copy(hdmi = h.copy(hdr = hdr, formats = formats)) else noted
    }

    /**
     * [settings] with [id] noted: the first reading counts from 0; a confirmed change counts at once;
     * an unconfirmed one waits as [HdmiStamp.pending] until the same reading comes again [CONFIRM_MS]
     * later (a TV off for a moment, then back, leaves nothing behind). A reading of the other kind
     * (report against stand-in) starts afresh without counting as a change.
     */
    fun noteHdmi(settings: PlaybackSettings, id: HdmiIdentity?, nowMs: Long): PlaybackSettings {
        id ?: return settings
        val old = settings.hdmi ?: return settings.copy(hdmi = HdmiStamp(id.signature, id.label))
        if (old.signature == id.signature) return if (old.pending == null) settings else settings.copy(hdmi = old.copy(pending = null, pendingSinceMs = 0))
        val sameKind = old.signature.startsWith("android|") == id.signature.startsWith("android|")
        if (!sameKind) return settings.copy(hdmi = HdmiStamp(id.signature, id.label, sinceMs = old.sinceMs))
        if (id.confirmed) return settings.copy(hdmi = HdmiStamp(id.signature, id.label, sinceMs = nowMs))
        return when {
            old.pending != id.signature -> settings.copy(hdmi = old.copy(pending = id.signature, pendingSinceMs = nowMs))
            nowMs - old.pendingSinceMs >= CONFIRM_MS -> settings.copy(hdmi = HdmiStamp(id.signature, id.label, sinceMs = nowMs))
            else -> settings
        }
    }

    /**
     * Setup steps an update added since this device's setup ran ([seen]: the steps the setup had
     * then), that apply here: offered on their own, so nothing already set is asked again. The ones
     * the Checkup itself covers (speakers, sound timing) aren't repeated.
     */
    fun newSetupSteps(seen: Set<String>?, applicable: List<SetupStep>): List<SetupStep> =
        if (seen == null) emptyList() else applicable.filter { it != SetupStep.DONE && it.name !in seen && it !in COVERED }

    /** The questions of taste, offered alone only while unanswered (`AppContainer.setupQuestions`). */
    val QUESTIONS = setOf(SetupStep.LOOK, SetupStep.SUBTITLES, SetupStep.SPOILERS)

    private val COVERED = setOf(SetupStep.SOUND, SetupStep.SOUND_TIMING)
}

/**
 * Picture & Sound as they were before a check (Settings → Checkup → Undo): taken when a check opens,
 * kept on the device only, one at a time. Undo puts the settings back and keeps what the checks
 * found ([SettingsUndo.restore]).
 */
@Serializable
data class SettingsSnapshot(val part: String, val atMs: Long, val settings: PlaybackSettings)

object SettingsUndo {
    /** A later check within this long counts with the earlier one: Undo puts back the whole sitting. */
    const val SITTING_MS = 6 * 60 * 60_000L

    /** Whether opening a check now takes a new snapshot over [old]: none yet, an old sitting, or nothing changed since. */
    fun shouldTake(old: SettingsSnapshot?, current: PlaybackSettings, nowMs: Long): Boolean =
        old == null || nowMs - old.atMs > SITTING_MS || changes(current, old).isEmpty()

    /** Who changes settings on a check's behalf: what Undo puts back. Everything else is the user's own (or a fact noted). */
    val CHECK_SOURCES = setOf(SetBySource.PLAYBACK_TEST, SetBySource.TV_CHECK, SetBySource.SOUND_SYNC)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /**
     * [snapshot] with the change from [before] to [after] made in it too: a change the user made
     * while a sitting's snapshot is kept (in Formats, More, the player's offers), so Undo puts back
     * only what the checks changed, never the user's own choices. Field by field, and within maps
     * and sets entry by entry, so a check's change to another entry of the same map stays undone.
     */
    fun carry(before: PlaybackSettings, after: PlaybackSettings, snapshot: PlaybackSettings): PlaybackSettings {
        if (before == after) return snapshot
        val b = json.encodeToJsonElement(PlaybackSettings.serializer(), before).jsonObject
        val a = json.encodeToJsonElement(PlaybackSettings.serializer(), after).jsonObject
        val s = json.encodeToJsonElement(PlaybackSettings.serializer(), snapshot).jsonObject.toMutableMap()
        for (k in b.keys + a.keys) {
            val was = b[k]
            val now = a[k]
            if (was == now) continue
            val there = s[k]
            s[k] = when {
                (was is JsonObject || now is JsonObject) && (was == null || was is JsonObject) && (now == null || now is JsonObject) && (there == null || there is JsonObject) -> {
                    val wasMap = (was as? JsonObject).orEmpty()
                    val nowMap = (now as? JsonObject).orEmpty()
                    val out = (there as? JsonObject).orEmpty().toMutableMap()
                    for (e in wasMap.keys + nowMap.keys) {
                        if (wasMap[e] == nowMap[e]) continue
                        val v = nowMap[e]
                        if (v == null) out.remove(e) else out[e] = v
                    }
                    JsonObject(out)
                }
                (was is JsonArray || now is JsonArray) && (was == null || was is JsonArray) && (now == null || now is JsonArray) && (there == null || there is JsonArray) &&
                    (was as? JsonArray).orEmpty().all { it is JsonPrimitive } && (now as? JsonArray).orEmpty().all { it is JsonPrimitive } -> {
                    // A set: what was taken out and put in.
                    val wasList = (was as? JsonArray).orEmpty()
                    val nowList = (now as? JsonArray).orEmpty()
                    val removed = wasList.filter { it !in nowList }
                    val added = nowList.filter { it !in wasList }
                    JsonArray((there as? JsonArray).orEmpty().filter { it !in removed } + added.filter { it !in (there as? JsonArray).orEmpty() })
                }
                else -> now ?: JsonNull
            }
            if (s[k] == JsonNull && now == null) s.remove(k)
        }
        return runCatching { json.decodeFromJsonElement(PlaybackSettings.serializer(), JsonObject(s)) }.getOrDefault(snapshot)
    }

    /** The settings from [before], keeping what checks found and noted since (results aren't settings). */
    fun restore(current: PlaybackSettings, before: SettingsSnapshot): PlaybackSettings = before.settings.copy(
        deviceCheck = current.deviceCheck,
        troubles = current.troubles,
        hdmi = current.hdmi,
        versions = current.versions,
        meterCorrections = current.meterCorrections,
        ownMeterCorrection = current.ownMeterCorrection,
        speakerAskLater = current.speakerAskLater,
        learnedFailures = current.learnedFailures,
        failedTitles = current.failedTitles,
        playQuality = current.playQuality,
    )

    /** What Undo would change, as backups word it, plus the settings checks change that backups don't list. */
    fun changes(current: PlaybackSettings, before: SettingsSnapshot): List<Difference> {
        val back = restore(current, before)
        if (back == current) return emptyList()
        val listed = DeviceBackups.differences(DeviceSettings(playback = current), DeviceSettings(playback = back)) + buildList {
            fun line(setting: Words, from: Words, to: Words) { if (from != to) add(Difference(words("backup_section_playback"), setting, from, to)) }
            fun onOff(b: Boolean) = if (b) words("backup_on") else words("backup_off")
            fun list(s: Collection<String>) = if (s.isEmpty()) words("backup_none") else Words.plain(s.sorted().joinToString(", "))
            fun names(s: Collection<Words>) = if (s.isEmpty()) words("backup_none") else s.sortedBy { it.code() }.joined(words("words_comma"))
            line(words("checkup_undo_measured_sync"), names(current.measuredSync.values.map { it.label.takeUnless { l -> l.isBlank } ?: Words.plain("?") }), names(back.measuredSync.values.map { it.label.takeUnless { l -> l.isBlank } ?: Words.plain("?") }))
            if (current.measuredSync != back.measuredSync && current.measuredSync.keys == back.measuredSync.keys) line(words("checkup_undo_measured_sync"), words("checkup_undo_changed"), words("checkup_undo_as_before"))
            line(words("checkup_undo_decoded_here"), list(current.decodeHere), list(back.decodeHere))
            line(words("checkup_undo_dts"), current.dtsOutput.label, back.dtsOutput.label)
            line(words("checkup_undo_night_mode"), onOff(current.nightMode), onOff(back.nightMode))
            line(words("checkup_undo_dialogue_boost"), onOff(current.dialogueBoost), onOff(back.dialogueBoost))
            line(words("checkup_undo_fuller_dialogue"), onOff(current.fullerDialogue), onOff(back.fullerDialogue))
            line(words("checkup_undo_resync"), onOff(current.autoResync), onOff(back.autoResync))
            fun receivers(s: PlaybackSettings) = list((s.receiverBrands.keys + s.receiverModels.keys).map { dev.nitrate.core.playback.Equipment.receiverLabel(s, it).ifBlank { dev.nitrate.core.playback.Equipment.OTHER } })
            line(words("checkup_undo_receiver_models"), receivers(current), receivers(back))
            line(words("checkup_undo_tv_model"), dev.nitrate.core.playback.Equipment.tvLabel(current).ifBlank { null }?.let { Words.plain(it) } ?: words("backup_not_set"), dev.nitrate.core.playback.Equipment.tvLabel(back).ifBlank { null }?.let { Words.plain(it) } ?: words("backup_not_set"))
        }
        return listed.ifEmpty { listOf(Difference(words("backup_section_playback"), words("checkup_undo_other"), words("checkup_undo_changed"), words("checkup_undo_as_before"))) }
    }
}
