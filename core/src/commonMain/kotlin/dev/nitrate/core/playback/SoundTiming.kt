package dev.nitrate.core.playback

import dev.nitrate.core.words.words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.Words
import kotlinx.serialization.Serializable

/**
 * A file with one surround sound format in the user's library (the Companion's format index), for
 * the sound timing check. Never named (an episode's would be a spoiler); one they've watched is
 * picked first, since its sound is heard.
 */
data class SoundFile(
    val codec: String,
    val itemId: String,
    val profile: String? = null,
    val channels: Int? = null,
    val runTimeMs: Long = 0,
    val watched: Boolean = false,
) {
    /** "DTS-HD MA 5.1". */
    val describe: String get() = listOfNotNull(
        profile?.takeIf { it.isNotBlank() } ?: codecLabel(codec),
        channels?.let { n -> when (n) { 6 -> "5.1"; 8 -> "7.1"; 2 -> "2.0"; else -> "$n ch" } },
    ).joinToString(" ")
}

/** What one run of the check saw on the sound's clock ([SyncWatch]). */
@Serializable
data class TimingRun(
    /** How long it played steadily, ms. */
    val playedMs: Long = 0,
    /** Jumps in the clock (the sound held up, or its timing wobbling). */
    val jumps: Int = 0,
    /** Jumps straight back: the device's timing wobbling. */
    val wobbles: Int = 0,
    /** Sound and picture drifting apart. */
    val drifts: Int = 0,
    /** The sound running dry. */
    val underruns: Int = 0,
    /** Whether the sound really went out untouched (passthrough runs); false: the output decoded it. */
    val passedThrough: Boolean = true,
    /** Why it stopped early, if it did: [NO_FILE], [NOT_STARTED] or the player's own error code. */
    val error: String? = null,
) {
    companion object {
        /** No file to play. */
        const val NO_FILE = "no_file"

        /** It never started. */
        const val NOT_STARTED = "not_started"
    }

    /** Whether the clock misbehaved: any wobble or drift, or the clock jumping more than once. */
    val unsteady: Boolean get() = wobbles > 0 || drifts > 0 || jumps > 1
}

/** What the check concluded for one format. */
@Serializable
enum class TimingVerdict(val label: Words, /** In a sentence ("keeps time"). */ val lower: Words) {
    /** Passed through, it kept time. */
    STEADY(words("stiming_keeps_time"), words("stiming_keeps_time_lower")),

    /** Passed through, it didn't; decoded here, it did: passthrough is the trouble. */
    PASSTHROUGH_UNSTEADY(words("stiming_drifts"), words("stiming_drifts_lower")),

    /** Unsteady decoded here too: something else (the network, the device busy), so nothing changed. */
    BOTH_UNSTEADY(words("stiming_unsteady"), words("stiming_unsteady_lower")),

    /** The output decoded it rather than passing it through, so there was no passthrough to time. */
    NOT_PASSED_THROUGH(words("stiming_not_passed"), words("stiming_not_passed_lower")),

    /** It didn't play (an error). */
    FAILED(words("stiming_failed"), words("stiming_failed_lower")),
}

/** What the check changed for a format (undone with [SoundTiming.undo]). */
@Serializable
enum class TimingChange(val label: Words, /** In a sentence, with "since": "decoded here since". */ val since: Words) {
    DECODE_HERE(words("stiming_change_decode"), words("stiming_change_decode_since")),
    SERVER_CONVERTS(words("stiming_change_server"), words("stiming_change_server_since")),
}

/** One format's result, kept in [DeviceCheck.sound] by codec. */
@Serializable
data class SoundTimingResult(
    val codec: String,
    val verdict: TimingVerdict,
    val passedThrough: TimingRun? = null,
    val decoded: TimingRun? = null,
    /** What it changed in Picture & Sound; null: nothing (or undone). */
    val change: TimingChange? = null,
    /** The user put it back as it was. */
    val undone: Boolean = false,
    /** The file's sound, in words ("DTS-HD MA 5.1"). */
    val file: String? = null,
    val atMs: Long = 0,
)

/**
 * The sound timing check (TV): for each surround format this device passes through and the library
 * holds, a few minutes of a real file played out to the receiver while [SyncWatch] watches the
 * sound's clock; when it wobbles or drifts, the same stretch decoded here for comparison. Passthrough
 * unsteady and decoding steady: that format is decoded here from then on (or, with nothing here to
 * decode it, the server converts its sound), with an Undo. Runs unattended; offered at setup.
 */
object SoundTiming {
    /** The formats it times, in order: the ones whose timing devices get wrong most. */
    val CODECS = listOf("dts", "truehd", "eac3", "ac3")

    /** How long a format plays passed through when it keeps time. */
    const val PASS_MS = 4 * 60_000L

    /** How long the comparison plays decoded here. */
    const val DECODED_MS = 2 * 60_000L

    /** How long the check takes at most, for "about N minutes". */
    fun minutes(codecs: Int): Int = ((codecs * PASS_MS + 59_999) / 60_000).toInt()

    /** The formats to time: those this device passes through (what the library holds is the Companion's to say). */
    fun toCheck(caps: DeviceCapabilities): List<String> = CODECS.filter { caps.audio[it]?.passthrough == true }

    /** Where in a file it starts: a third of the way in (past any quiet opening), on a whole second. */
    fun startAt(file: SoundFile): Long = if (file.runTimeMs > 3 * PASS_MS) (file.runTimeMs / 3 / 1000) * 1000 else 0

    /** Whether a run can stop early: it's already shown it can't keep time. */
    fun settled(run: TimingRun): Boolean = run.unsteady || run.error != null || !run.passedThrough

    /** The verdict from a passthrough run and, when it was unsteady, the decoded one. */
    fun verdict(passed: TimingRun, decoded: TimingRun?): TimingVerdict = when {
        passed.error != null -> TimingVerdict.FAILED
        !passed.passedThrough -> TimingVerdict.NOT_PASSED_THROUGH
        !passed.unsteady -> TimingVerdict.STEADY
        // Nothing here decodes it, so no comparison: the server converting its sound is the way out.
        decoded == null -> TimingVerdict.PASSTHROUGH_UNSTEADY
        decoded.error != null -> TimingVerdict.FAILED
        decoded.unsteady -> TimingVerdict.BOTH_UNSTEADY
        else -> TimingVerdict.PASSTHROUGH_UNSTEADY
    }

    /** What to change for [verdict]: decode here where this device can, else the server converts the sound. */
    fun change(codec: String, verdict: TimingVerdict, caps: DeviceCapabilities): TimingChange? = when {
        verdict != TimingVerdict.PASSTHROUGH_UNSTEADY -> null
        caps.audio[codec]?.decoder != null -> TimingChange.DECODE_HERE
        else -> TimingChange.SERVER_CONVERTS
    }

    /**
     * [settings] with [change] made for [codec]. Nothing changes when the user already decodes it
     * here or has the server convert it: the check only ever moves away from passthrough.
     */
    fun apply(settings: PlaybackSettings, codec: String, change: TimingChange?): PlaybackSettings = when {
        change == null -> settings
        codec in settings.decodeHere || settings.overrides[codec] == Override.NEVER -> settings
        change == TimingChange.DECODE_HERE -> settings.copy(decodeHere = settings.decodeHere + codec)
        else -> settings.copy(overrides = settings.overrides + (codec to Override.NEVER))
    }

    /** Whether [apply] would change anything (the result then records the change, so Undo shows). */
    fun changes(settings: PlaybackSettings, codec: String, change: TimingChange?): Boolean = apply(settings, codec, change) != settings

    /** [settings] with [result]'s change put back, and the result marked undone. */
    fun undo(settings: PlaybackSettings, result: SoundTimingResult): PlaybackSettings {
        val back = when (result.change) {
            null -> settings
            TimingChange.DECODE_HERE -> settings.copy(decodeHere = settings.decodeHere - result.codec)
            TimingChange.SERVER_CONVERTS -> settings.copy(overrides = settings.overrides - result.codec)
        }
        val check = back.deviceCheck ?: return back
        val kept = check.sound[result.codec] ?: return back
        return back.copy(deviceCheck = check.copy(sound = check.sound + (result.codec to kept.copy(change = null, undone = true))))
    }

    /** One line for a result: "DTS-HD MA 5.1 · Drifts passed through → Decoded here". */
    fun line(r: SoundTimingResult): Words {
        val what = listOf(Words.plain(r.file ?: codecLabel(r.codec)), r.verdict.label).joined()
        return r.change?.let { words("stiming_line_changed", what, it.label) } ?: if (r.undone) words("stiming_line_undone", what) else what
    }

    /** What it measured, in words, for a run. */
    fun runText(run: TimingRun): Words = when {
        run.error != null -> words("stiming_stopped", when (run.error) { TimingRun.NO_FILE -> words("stiming_no_file"); TimingRun.NOT_STARTED -> words("stiming_not_started"); else -> Words.plain(run.error) })
        !run.passedThrough -> words("stiming_output_decoded")
        else -> listOfNotNull(
            words("stiming_seconds", run.playedMs / 1000),
            run.wobbles.takeIf { it > 0 }?.let { words("stiming_wobbled", it) },
            (run.jumps - 2 * run.wobbles).takeIf { it > 0 }?.let { words("stiming_jumped", it) },
            run.drifts.takeIf { it > 0 }?.let { words("stiming_drifted", it) },
            run.underruns.takeIf { it > 0 }?.let { words("stiming_ran_dry", it) },
        ).let { if (!run.unsteady) it + words("stiming_steady") else it }.joined(words("words_comma"))
    }

    /** Where the check is: which format, which way, how far. */
    data class Progress(
        val codec: String,
        val file: String,
        val decoded: Boolean,
        val playedMs: Long,
        val lengthMs: Long,
        val index: Int,
        val count: Int,
    )

    /**
     * Runs the check over [files] (one per format, from [MediaServer.soundFiles]): each passed
     * through for [PASS_MS] (as real playback sends it: DTS core only when that's chosen), and when
     * its clock misbehaved, decoded here for [DECODED_MS] (when this device has a decoder for it).
     * Each format's result is saved as it's known, with its change made ([apply]); [run] plays one
     * stretch (the Android runner), [progress] hears where it is. Answers the results in order.
     */
    suspend fun check(
        files: List<SoundFile>,
        caps: DeviceCapabilities,
        settings: PlaybackSettingsRepository,
        nowMs: () -> Long,
        run: suspend (file: SoundFile, decode: Boolean, coreOnly: Boolean, lengthMs: Long, played: (Long) -> Unit) -> TimingRun,
        progress: (Progress) -> Unit = {},
    ): List<SoundTimingResult> {
        val ordered = files.sortedBy { CODECS.indexOf(it.codec).let { i -> if (i < 0) CODECS.size else i } }
        return ordered.mapIndexed { i, file ->
            val coreOnly = file.codec == "dts" && settings.current().dtsCoreOnly
            fun told(decoded: Boolean, length: Long): (Long) -> Unit = { ms -> progress(Progress(file.codec, file.describe, decoded, ms, length, i, ordered.size)) }
            told(false, PASS_MS)(0)
            val passed = run(file, false, coreOnly, PASS_MS, told(false, PASS_MS))
            val decoded = if (passed.unsteady && passed.passedThrough && passed.error == null && caps.audio[file.codec]?.decoder != null) {
                told(true, DECODED_MS)(0)
                run(file, true, false, DECODED_MS, told(true, DECODED_MS))
            } else null
            val verdict = verdict(passed, decoded)
            val wanted = change(file.codec, verdict, caps)
            var result = SoundTimingResult(file.codec, verdict, passed, decoded, null, file = file.describe, atMs = nowMs())
            settings.updateBy(SetBySource.SOUND_SYNC) { s ->
                val made = changes(s, file.codec, wanted)
                result = result.copy(change = wanted.takeIf { made })
                val after = apply(s, file.codec, wanted)
                val check = after.deviceCheck ?: DeviceCheck(nowMs(), caps.model)
                after.copy(deviceCheck = check.copy(sound = check.sound + (file.codec to result)))
            }
            result
        }
    }

    /** What How it plays says about [codec]'s timing here; null when it wasn't checked. */
    fun quoted(check: DeviceCheck?, codec: String): Words? {
        val r = check?.sound?.get(codec) ?: return null
        val name = codecLabel(codec)
        return when (r.verdict) {
            TimingVerdict.STEADY -> words("stiming_quoted_steady", name)
            TimingVerdict.PASSTHROUGH_UNSTEADY -> r.change?.let { words("stiming_quoted_drifted_changed", name, it.since) } ?: words("stiming_quoted_drifted", name)
            TimingVerdict.BOTH_UNSTEADY -> words("stiming_quoted_both", name)
            TimingVerdict.NOT_PASSED_THROUGH, TimingVerdict.FAILED -> null
        }
    }
}
