package dev.raven.core.playback

import dev.raven.core.model.AirDates
import kotlinx.serialization.Serializable

/** What changed a format's choice: everything that can write [PlaybackSettings]. Stored by name. */
@Serializable
enum class FormatChanger {
    YOU, PLAYBACK_TEST, TV_CHECK, SOUND_SYNC, FIXER, YOUR_SETUP, OVERVIEW,

    /** Checkup's Undo. */
    CHECKUP_UNDO,

    /** A backup the user chose to restore. */
    BACKUP,

    /** This device's own backup, taken by Raven itself after the settings file was damaged. */
    REPAIR;

    companion object {
        fun of(by: SetBySource): FormatChanger = when (by) {
            SetBySource.YOU -> YOU
            SetBySource.PLAYBACK_TEST -> PLAYBACK_TEST
            SetBySource.TV_CHECK -> TV_CHECK
            SetBySource.SOUND_SYNC -> SOUND_SYNC
            SetBySource.FIXER -> FIXER
            SetBySource.YOUR_SETUP -> YOUR_SETUP
            SetBySource.OVERVIEW -> OVERVIEW
        }
    }
}

/** One format's choice going from [from] to [to] ([FormatHistory.describe]). */
@Serializable
data class FormatChange(val atMs: Long, val id: String, val from: String, val to: String, val by: FormatChanger)

/** The settings file was found damaged at [atMs]; [fromCopy]: its copy took its place, else it started again empty. */
data class SettingsDamage(val atMs: Long, val fromCopy: Boolean)

/**
 * What changed each format's choice, and when, for the playback report: a choice back to Automatic
 * leaves no mark in [PlaybackSettings.setBy]. Kept apart from the settings, so an Undo or a restored
 * backup is one more line here and never replaces it. English on purpose: a copied-out report.
 */
object FormatHistory {
    /** The most changes kept, the oldest let go of first. */
    const val MAX = 60

    /** [history] with every format whose choice differs between [before] and [after]. */
    fun add(history: List<FormatChange>, before: PlaybackSettings, after: PlaybackSettings, by: FormatChanger, nowMs: Long): List<FormatChange> {
        val changes = (FormatChoices.changed(before) + FormatChoices.changed(after)).mapNotNull { id ->
            val from = describe(before, id)
            val to = describe(after, id)
            if (from == to) null else FormatChange(nowMs, id, from, to, by)
        }
        return if (changes.isEmpty()) history else (history + changes).takeLast(MAX)
    }

    /** Everything set for [id], as the report's "Format choices" names it. */
    fun describe(s: PlaybackSettings, id: String): String = listOfNotNull(
        s.overrides[id]?.name,
        "Raven's decoder".takeIf { id in s.ravenDecoder }, // English on purpose: report
        "decoded to PCM".takeIf { id in s.decodeHere },
        s.codecMaxHeight[id]?.let { "up to ${it}p" },
        s.codecMaxLevel[id]?.let { "up to level ${CodecLevels.label(id, it)}" },
        s.codecMaxRefs[id]?.let { "up to $it reference frames" },
        "8-bit only".takeIf { id in s.eightBitOnly },
        "10-bit allowed".takeIf { id in s.tenBitAllowed },
        "DTS core only".takeIf { id == "dts" && s.dtsCoreOnly },
    ).joinToString(", ").ifEmpty { "Automatic" } // English on purpose: report

    /** The report's lines, oldest first, in the device's own time. */
    fun lines(history: List<FormatChange>, damage: SettingsDamage?, offsetMs: Long): List<String> =
        (history.map { it.atMs to "${it.id}: ${it.from} -> ${it.to} (${route(it.by)})" } + listOfNotNull(damage?.let {
            it.atMs to if (it.fromCopy) "The settings file was damaged: Raven put back the copy kept beside it" // English on purpose: report
            else "The settings file was damaged, with no usable copy: Raven started it again empty" // English on purpose: report
        })).sortedBy { it.first }.map { (at, text) -> "${time(at + offsetMs)}  $text" }

    private fun route(by: FormatChanger): String = when (by) {
        FormatChanger.YOU -> "changed in settings"
        FormatChanger.PLAYBACK_TEST -> "a button in the playback test"
        FormatChanger.TV_CHECK -> "a button in the TV and receiver check"
        FormatChanger.SOUND_SYNC -> "the sound timing check"
        FormatChanger.FIXER -> "the playback fixer"
        FormatChanger.YOUR_SETUP -> "a button in Your setup"
        FormatChanger.OVERVIEW -> "a button in the library playback overview"
        FormatChanger.CHECKUP_UNDO -> "Checkup's Undo"
        FormatChanger.BACKUP -> "a backup was restored"
        FormatChanger.REPAIR -> "Raven restored this device's backup, its settings file having been damaged"
    }

    private fun time(localMs: Long): String {
        val d = AirDates.civil(localMs)
        val s = localMs.mod(86_400_000L) / 1000
        return "${d.year}-${two(d.month)}-${two(d.day)} ${two((s / 3600).toInt())}:${two((s / 60 % 60).toInt())}:${two((s % 60).toInt())}"
    }

    private fun two(n: Int) = n.toString().padStart(2, '0')
}
