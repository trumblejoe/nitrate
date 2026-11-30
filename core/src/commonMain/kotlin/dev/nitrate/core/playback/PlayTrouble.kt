package dev.nitrate.core.playback

import kotlinx.serialization.Serializable

/**
 * How one way of playing has gone on this device, counted from real viewing (never test clips):
 * plays long enough to judge ([PlayTrouble.MIN_PLAY_MS]), and how many of them had each trouble.
 * Kept per device in [PlaybackSettings.troubles], sent in the device's summary to its admin.
 */
@Serializable
data class TroubleTally(
    /** The sound output and the way out in words ("DENON-AVR (HDMI) · DTS-HD MA / DTS:X untouched"). */
    val label: String = "",
    val plays: Int = 0,
    /** Sound and picture drifted apart, or the sound's clock kept jumping back and forth. */
    val drifted: Int = 0,
    /** The sound kept running dry, or its output restarted. */
    val dropouts: Int = 0,
    /** The picture dropped frames again and again. */
    val jerky: Int = 0,
    val lastMs: Long = 0,
) {
    val troubled: Int get() = maxOf(drifted, dropouts, jerky)
}

/** What one play showed, as it closed. */
data class PlayOutcome(
    /** [AvSync.deviceKey] of the sound output it played on. */
    val device: String,
    val deviceLabel: String,
    /** How the sound went out ([AvSync.outputLabel]'s keys: "pcm6", "dtshd", "truehd"…). */
    val output: String,
    /** How long it played smoothly enough to judge (at normal speed, not buffering). */
    val playedMs: Long,
    val drifted: Boolean,
    val dropouts: Boolean,
    val jerky: Boolean,
)

/** A fix worth offering, from what real plays showed. */
data class TroubleSuggestion(
    val key: String,
    val tally: TroubleTally,
    /** "DTS-HD MA / DTS:X drifted in 3 of 4 plays". */
    val headline: String,
    /** The codec to decode here instead of sending untouched ("dts", "truehd"…), when that's the fix. */
    val decode: String?,
)

/**
 * Trouble counted from real viewing, per sound output and way the sound goes out. Nothing changes
 * by itself (the project's rule: a format is only converted or decoded by the user's choice): a way
 * out that most plays had trouble with is offered a fix ([suggestions]), which the user takes or
 * dismisses ([dismissed] starts the count again).
 */
object PlayTrouble {
    /** A play shorter than this (smooth, normal-speed time) says too little to count. */
    const val MIN_PLAY_MS = 5 * 60_000L

    /** Plays needed before anything is offered. */
    const val MIN_PLAYS = 3

    /** A play's dropped frames count as trouble past this many a minute. */
    const val JERKY_PER_MINUTE = 10

    /** Most tallies kept (oldest go first). */
    const val MAX_TALLIES = 40

    fun key(device: String, output: String) = "$device|$output"

    /** Whether [dropped] frames over [playedMs] of smooth play is trouble. */
    fun jerky(dropped: Int, playedMs: Long): Boolean =
        playedMs > 0 && dropped * 60_000L / playedMs > JERKY_PER_MINUTE

    /** [settings] with [outcome] counted (unchanged when it was too short to judge). */
    fun record(settings: PlaybackSettings, outcome: PlayOutcome, atMs: Long): PlaybackSettings {
        if (outcome.playedMs < MIN_PLAY_MS) return settings
        val key = key(outcome.device, outcome.output)
        val old = settings.troubles[key] ?: TroubleTally()
        val new = old.copy(
            label = "${outcome.deviceLabel} · ${AvSync.outputLabel(outcome.output)}",
            plays = old.plays + 1,
            drifted = old.drifted + if (outcome.drifted) 1 else 0,
            dropouts = old.dropouts + if (outcome.dropouts) 1 else 0,
            jerky = old.jerky + if (outcome.jerky) 1 else 0,
            lastMs = atMs,
        )
        val all = (settings.troubles + (key to new)).entries
            .sortedByDescending { it.value.lastMs }.take(MAX_TALLIES).associate { it.key to it.value }
        return settings.copy(troubles = all)
    }

    /** [settings] with [key]'s count started again (the user said Not now, or took the fix). */
    fun dismissed(settings: PlaybackSettings, key: String): PlaybackSettings = settings.copy(troubles = settings.troubles - key)

    /** The codec "Decode here" would take for a way out sent untouched ("dtshd" → "dts"); null for decoded sound. */
    fun codecOf(output: String): String? = when (output) {
        "dts", "dtshd", "dtsuhd" -> "dts"
        "truehd" -> "truehd"
        "eac3", "eac3joc" -> "eac3"
        "ac3" -> "ac3"
        else -> null
    }

    /**
     * Ways out where most plays (at least [MIN_PLAYS]) had trouble, worst first. Sound sent
     * untouched that drifted or dropped out is offered "Decode here"; anything else is told, with
     * the playback fixer and the checks as the way on.
     */
    fun suggestions(settings: PlaybackSettings): List<TroubleSuggestion> =
        settings.troubles.mapNotNull { (key, t) ->
            if (t.plays < MIN_PLAYS || t.troubled * 2 < t.plays || t.troubled < 2) return@mapNotNull null
            val output = key.substringAfterLast('|')
            // Decoded here now: this way out isn't used any more.
            if (codecOf(output)?.let { it in settings.decodeHere } == true) return@mapNotNull null
            val soundTrouble = maxOf(t.drifted, t.dropouts)
            val decode = codecOf(output)?.takeIf { soundTrouble * 2 >= t.plays }
            val what = when (t.troubled) {
                t.drifted -> "drifted"
                t.dropouts -> "dropped out"
                else -> "stuttered"
            }
            TroubleSuggestion(key, t, "${AvSync.outputLabel(output)} $what in ${t.troubled} of ${t.plays} plays", decode)
        }.sortedByDescending { it.tally.troubled.toDouble() / it.tally.plays }

    /** One line per tally for the device's summary ("… · 4 plays: 3 drifted"). */
    fun summaryLines(settings: PlaybackSettings): List<SummaryLine> =
        settings.troubles.values.sortedByDescending { it.lastMs }.map { t ->
            val parts = listOfNotNull(
                "${t.drifted} drifted".takeIf { t.drifted > 0 },
                "${t.dropouts} dropped out".takeIf { t.dropouts > 0 },
                "${t.jerky} stuttered".takeIf { t.jerky > 0 },
            )
            SummaryLine(t.label, "${t.plays} play${if (t.plays == 1) "" else "s"}" + if (parts.isEmpty()) ": fine" else ": " + parts.joinToString(", "))
        }
}
