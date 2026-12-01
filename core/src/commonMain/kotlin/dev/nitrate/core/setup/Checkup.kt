package dev.nitrate.core.setup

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

/**
 * The checks a device can run, gathered in one place (Settings → Checkup): what each covers, whether
 * it's been run, and why it's worth running again. Worked out from what the checks already keep
 * ([PlaybackSettings.deviceCheck], [PlaybackSettings.measuredSync], [PlaybackSettings.speakerLayouts])
 * and when the HDMI setup last changed ([HdmiStamp]); nothing here runs a check or changes a setting.
 */
enum class CheckupPart(val id: String, val title: String, val covers: String, val takes: String, val tvOnly: Boolean = true) {
    SPEAKERS("speakers", "Speakers", "What speakers this sound output has, for spreading stereo over them", "a moment", tvOnly = false),
    PLAYBACK_TEST("playback", "Playback test", "Which formats this device decodes itself, and a refresh-rate switch", "about 3 min"),
    TV_CHECK("tvcheck", "TV & receiver check", "HDR badges, sound formats, black level and what plays here, as you see them", "about half a minute a clip"),
    SOUND_TIMING("soundtiming", "Sound timing check", "Surround formats sent to the receiver keep time", "about 4 min a format"),
    AUDIO_SYNC("avsync", "Audio sync check", "Sound against picture for each format, timed by your phone", "about 10 min"),
}

enum class CheckupState(val label: String) {
    TO_DO("Not run yet"),
    RUN_AGAIN("Run again"),
    NEW_PARTS("New parts"),
    UP_TO_DATE("Up to date"),
    NOT_HERE("Not available"),
}

/** One check's place in the Checkup: why it's due, if it is, and how much of it is new. */
data class CheckupItem(
    val part: CheckupPart,
    val state: CheckupState,
    /** Why, in a few words each ("New sound output: Denon AVR (HDMI)", "TV or receiver changed"). */
    val reasons: List<String> = emptyList(),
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
data class HdmiStamp(val signature: String, val label: String, val sinceMs: Long = 0)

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

    /** How many are due, for the Settings line ("2 to run"). */
    fun dueCount(items: List<CheckupItem>): Int = items.count { it.due }

    /** Fixes real plays suggest ([PlayTrouble]), shown beside the checks: they're offered in Picture & sound. */
    fun fromPlays(settings: PlaybackSettings): Int = PlayTrouble.suggestions(settings).size

    private fun speakers(f: CheckupFacts): CheckupItem? {
        val o = f.output ?: return null
        if (o.stereoOnly) return null
        val chosen = f.settings.speakerLayouts[o.key]
            ?: return CheckupItem(CheckupPart.SPEAKERS, CheckupState.TO_DO, listOf("New sound output: ${o.label}"))
        val reported = f.report?.speakerLayout
        return if (reported != null && reported != chosen) {
            CheckupItem(CheckupPart.SPEAKERS, CheckupState.RUN_AGAIN, listOf("${chosen.label} chosen · HDMI report: ${reported.label}"))
        } else {
            CheckupItem(CheckupPart.SPEAKERS, CheckupState.UP_TO_DATE, listOf("${chosen.label} on ${o.label}"))
        }
    }

    private fun playbackTest(f: CheckupFacts): CheckupItem {
        val dc = f.settings.deviceCheck
        if (dc == null || dc.clips.isEmpty()) return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.TO_DO)
        if (dc.model != f.model) return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.RUN_AGAIN, listOf("Run on another model (${dc.model})"), dc.atMs)
        if (dc.system.isNotBlank() && f.system != null && dc.system != f.system) {
            return CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.RUN_AGAIN, listOf("This device's software updated"), dc.atMs)
        }
        val new = newPlaybackClips(f.settings)
        return if (new.isNotEmpty()) {
            CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.NEW_PARTS, listOf(count(new.size, "new format")), dc.atMs, new)
        } else CheckupItem(CheckupPart.PLAYBACK_TEST, CheckupState.UP_TO_DATE, lastMs = dc.atMs)
    }

    /** The playback test's clips this device hasn't played yet (an update added them). */
    fun newPlaybackClips(settings: PlaybackSettings): List<String> {
        val done = settings.deviceCheck?.clips?.keys.orEmpty()
        return PlaybackTest.CLIPS.filter { it.key !in done }.map { it.key }
    }

    private fun tvCheck(f: CheckupFacts): CheckupItem {
        val seen = f.settings.deviceCheck?.seen.orEmpty()
        val clips = f.clips
        if (clips != null && clips.isEmpty()) return CheckupItem(CheckupPart.TV_CHECK, CheckupState.NOT_HERE, listOf("Needs the Nitrate Companion on your server"))
        val last = seen.values.maxOfOrNull { it.atMs }
        if (seen.isEmpty()) return CheckupItem(CheckupPart.TV_CHECK, CheckupState.TO_DO)
        changedSince(f, last)?.let { return CheckupItem(CheckupPart.TV_CHECK, CheckupState.RUN_AGAIN, listOf(it), last) }
        val new = newTvClips(seen.keys, clips.orEmpty())
        return if (new.isNotEmpty()) CheckupItem(CheckupPart.TV_CHECK, CheckupState.NEW_PARTS, listOf(count(new.size, "new clip")), last, new.map { it.id })
        else CheckupItem(CheckupPart.TV_CHECK, CheckupState.UP_TO_DATE, lastMs = last)
    }

    /** The TV & receiver clips not answered yet on this device. */
    fun newTvClips(seen: Set<String>, clips: List<CheckClip>): List<CheckClip> = clips.filter { it.id !in seen }

    private fun soundTiming(f: CheckupFacts): CheckupItem? {
        if (f.timeable.isEmpty()) return null
        if (!f.companion) return CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.NOT_HERE, listOf("Needs the Nitrate Companion on your server"))
        val results = f.settings.deviceCheck?.sound.orEmpty()
        if (results.isEmpty()) return CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.TO_DO)
        val last = results.values.maxOfOrNull { it.atMs }
        changedSince(f, last)?.let { return CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.RUN_AGAIN, listOf(it), last) }
        val new = f.timeable.filter { it !in results }
        return if (new.isNotEmpty()) CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.NEW_PARTS, listOf(count(new.size, "new format")), last, new)
        else CheckupItem(CheckupPart.SOUND_TIMING, CheckupState.UP_TO_DATE, lastMs = last)
    }

    private fun audioSync(f: CheckupFacts): CheckupItem {
        val o = f.output
        val key = AvSync.deviceKey(o?.key, f.settings.tunneling)
        val m = f.settings.measuredSync[key]
            ?: return CheckupItem(
                CheckupPart.AUDIO_SYNC, CheckupState.TO_DO,
                listOfNotNull(o?.let { "Not timed for ${it.label}" + if (f.settings.tunneling) " · tunneled" else "" }),
            )
        if (!m.byPhone) {
            val from = if (m.shared > 0) "shared setups" else "the HDMI report"
            return CheckupItem(CheckupPart.AUDIO_SYNC, CheckupState.RUN_AGAIN, listOf("Starting point from $from: time it to be sure"), m.atMs.takeIf { it > 0 })
        }
        changedSince(f, m.atMs)?.let { return CheckupItem(CheckupPart.AUDIO_SYNC, CheckupState.RUN_AGAIN, listOf(it), m.atMs) }
        return CheckupItem(CheckupPart.AUDIO_SYNC, CheckupState.UP_TO_DATE, listOfNotNull(m.label.takeIf { it.isNotBlank() }), m.atMs)
    }

    /** "TV or receiver changed" when the HDMI device changed after [lastMs]. */
    private fun changedSince(f: CheckupFacts, lastMs: Long?): String? {
        val h = f.settings.hdmi ?: return null
        return if (lastMs != null && h.sinceMs > lastMs) "TV or receiver changed: ${h.label}" else null
    }

    private fun count(n: Int, what: String) = "$n $what" + if (n == 1) "" else "s"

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
        val sig = signature(report)
        val old = settings.hdmi
        if (old?.signature == sig) return settings
        val label = listOf(report.maker, report.name).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "HDMI device" }
        return settings.copy(hdmi = HdmiStamp(sig, label, sinceMs = if (old == null) 0 else nowMs))
    }

    /**
     * Setup steps an update added since this device's setup ran ([seen]: the steps the setup had
     * then), that apply here: offered on their own, so nothing already set is asked again. The ones
     * the Checkup itself covers (speakers, sound timing) aren't repeated.
     */
    fun newSetupSteps(seen: Set<String>?, applicable: List<SetupStep>): List<SetupStep> =
        if (seen == null) emptyList() else applicable.filter { it != SetupStep.DONE && it.name !in seen && it !in COVERED }

    private val COVERED = setOf(SetupStep.SOUND, SetupStep.SOUND_TIMING)
}

/**
 * Picture & sound as they were before a check (Settings → Checkup → Undo): taken when a check opens,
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

    /** The settings from [before], keeping what checks found and noted since (results aren't settings). */
    fun restore(current: PlaybackSettings, before: SettingsSnapshot): PlaybackSettings = before.settings.copy(
        deviceCheck = current.deviceCheck,
        troubles = current.troubles,
        hdmi = current.hdmi,
        speakerAskLater = current.speakerAskLater,
        learnedFailures = current.learnedFailures,
        failedTitles = current.failedTitles,
    )

    /** What Undo would change, as backups word it, plus the settings checks change that backups don't list. */
    fun changes(current: PlaybackSettings, before: SettingsSnapshot): List<Difference> {
        val back = restore(current, before)
        if (back == current) return emptyList()
        val listed = DeviceBackups.differences(DeviceSettings(playback = current), DeviceSettings(playback = back)) + buildList {
            fun line(setting: String, from: String, to: String) { if (from != to) add(Difference("Playback", setting, from, to)) }
            fun onOff(b: Boolean) = if (b) "On" else "Off"
            fun list(s: Collection<String>) = s.sorted().joinToString(", ").ifEmpty { "None" }
            line("Measured audio sync", list(current.measuredSync.values.map { it.label.ifBlank { "?" } }), list(back.measuredSync.values.map { it.label.ifBlank { "?" } }))
            if (current.measuredSync != back.measuredSync && current.measuredSync.keys == back.measuredSync.keys) line("Measured audio sync", "Changed", "As before")
            line("Decoded here", list(current.decodeHere), list(back.decodeHere))
            line("DTS", current.dtsOutput.label, back.dtsOutput.label)
            line("Night mode", onOff(current.nightMode), onOff(back.nightMode))
            line("Dialogue boost", onOff(current.dialogueBoost), onOff(back.dialogueBoost))
            line("Sync drifting sound", onOff(current.autoResync), onOff(back.autoResync))
            line("Receiver models", list(current.receiverModels.values), list(back.receiverModels.values))
            line("TV model", current.tvModel.ifBlank { "Not said" }, back.tvModel.ifBlank { "Not said" })
        }
        return listed.ifEmpty { listOf(Difference("Playback", "Other settings", "Changed", "As before")) }
    }
}
