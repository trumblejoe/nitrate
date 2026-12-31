package dev.raven.core.diagnostics

import dev.raven.core.model.AirDates
import dev.raven.core.model.UserState

/**
 * One line of the user's own watched marks log (Companion `watchlog`, its `WatchLogBook`): what happened
 * ([kind]) to their own mark or resume point for a title, or to a group's record of it for them.
 * [groups]: the watch groups it was for (null inside for one without a name). [flag]: why it's worth a look.
 */
data class WatchLogEntry(
    val atMs: Long,
    val kind: String,
    val itemId: String,
    val title: String? = null,
    val device: String? = null,
    val app: String? = null,
    val groups: List<String?> = emptyList(),
    val playlist: String? = null,
    val positionMs: Long? = null,
    val completed: Boolean? = null,
    val reason: String? = null,
    val before: UserState? = null,
    val after: UserState? = null,
    val flag: String? = null,
)

/** The watched marks log as text, to read, copy, save or send in a report. English on purpose, like every report: it's read by whoever looks into a problem. */
object WatchLog {
    /** The Companion feature. */
    const val FEATURE = "watchlog"

    /** How far back the log's own page goes, and its most lines (an Android clipboard holds about 500,000 characters). */
    const val DAYS = 14
    const val LINES = 1_500

    /** What a problem report takes along. */
    const val REPORT_DAYS = 3
    const val REPORT_LINES = 400

    fun render(entries: List<WatchLogEntry>, offsetMs: Long, days: Int): String = buildString {
        appendLine("Watched marks log, the last $days days (${entries.size} lines, times UTC${offset(offsetMs)})")
        val flagged = entries.count { it.flag != null }
        if (flagged > 0) appendLine("$flagged to look at, marked CHECK")
        var day: String? = null
        for (e in entries) {
            val local = e.atMs + offsetMs
            val d = AirDates.civil(local).let { "${it.year}-${two(it.month)}-${two(it.day)}" }
            if (d != day) { appendLine(); appendLine(d); day = d }
            val s = local.mod(86_400_000L) / 1000
            appendLine("${two((s / 3600).toInt())}:${two((s / 60 % 60).toInt())}:${two((s % 60).toInt())}  ${e.title ?: if (e.kind == "restored") "Every title" else "(no longer in the library) ${e.itemId}"} · ${line(e)}")
            flag(e.flag)?.let { appendLine("          CHECK: $it") }
        }
    }.trimEnd()

    private fun line(e: WatchLogEntry): String {
        val on = listOfNotNull(e.device, e.app?.let { "($it)" }).joinToString(" ").let { if (it.isEmpty()) "" else " on $it" }
        val at = e.positionMs?.let { " at ${clock(it)}" }.orEmpty()
        val change = change(e.before, e.after)
        return when (e.kind) {
            "started" -> "Started$at$on"
            "stopped" -> "Stopped$at$on, ${if (e.completed == true) "played to the end" else "not to the end"}, ${whose(e)}"
            "said" -> "The app said this is ${whose(e)}" + (e.before?.let { "; own state before: ${state(it)}" } ?: "")
            "goeson" -> "The app is only restarting the stream"
            "changed" -> "Own state $change (${reason(e.reason)})"
            "restored" -> "Marks restored from the copy of ${e.reason}"
            "putback" -> "Own state put back: $change"
            "groupmarked" -> "Marked watched ${whose(e)} (${e.reason})"
            "groupunmarked" -> "Marked unwatched ${whose(e)} (${e.reason})"
            "groupresume" -> if ((e.positionMs ?: 0) > 0) "Resume point kept$at ${whose(e)}" else "Resume point cleared ${whose(e)}"
            else -> listOfNotNull(e.kind, e.reason).joinToString(" ") + at + on
        }
    }

    /** Who a playback or a mark was for. */
    private fun whose(e: WatchLogEntry): String = when {
        e.groups.isNotEmpty() -> "for " + e.groups.joinToString(" and ") { it ?: "a watch group without a name" }
        e.reason == "channel" -> "on a channel"
        e.playlist != null -> "from the playlist ${e.playlist}"
        else -> "their own"
    }

    private fun change(before: UserState?, after: UserState?): String = "${before?.let(::state) ?: "(not known)"} -> ${after?.let(::state) ?: "(not known)"}"

    private fun state(s: UserState): String =
        listOfNotNull(if (s.played) "watched" else "unwatched", s.positionMs.takeIf { it > 0 }?.let { "resume at ${clock(it)}" }, "plays ${s.playCount}").joinToString(", ")

    /** Jellyfin's own reason for a save, in words; the Companion's as they are. */
    private fun reason(r: String?): String = when (r) {
        "TogglePlayed" -> "Watched or Unwatched pressed, in any app"
        "PlaybackFinished" -> "Jellyfin, as a playback stopped"
        "PlaybackProgress" -> "Jellyfin, while playing"
        "PlaybackStart" -> "Jellyfin, as a playback started"
        "Import" -> "imported by the server"
        "UpdateUserData" -> "set directly by an app or a plugin"
        null -> "no reason given"
        else -> r
    }

    private fun flag(f: String?): String? = when (f) {
        "session" -> "counted as their own, though a Live Group Session was on this title then or in the three hours before"
        "aftergroup" -> "counted as their own, though they had played it for a group in the twelve hours before"
        else -> f
    }

    private fun clock(ms: Long): String { val s = ms / 1000; return "${s / 3600}:${two((s / 60 % 60).toInt())}:${two((s % 60).toInt())}" }

    private fun offset(ms: Long): String { val m = (if (ms < 0) -ms else ms) / 60_000; return "${if (ms < 0) "-" else "+"}${two((m / 60).toInt())}:${two((m % 60).toInt())}" }

    private fun two(n: Int) = n.toString().padStart(2, '0')
}
