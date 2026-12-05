package dev.nitrate.core.diagnostics

import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import kotlinx.serialization.Serializable
import kotlin.random.Random

/** One part of a problem report: a heading and its text. [keepEnd]: when it's too long, its end is kept (a log), else its start (a crash report's opening). */
data class ReportPart(val heading: String, val text: String, val keepEnd: Boolean = true)

/**
 * A problem report: everything one button sends to the user's own server (never anywhere else),
 * so a household's admin can see what went wrong without anyone finding a file. [number] is short
 * enough to read out ("report 7KQ2"); [crash] says the app closed on its own ([crashAtMs] when it
 * did, which the Companion uses to add its own log lines from those minutes).
 */
data class ProblemReport(
    val number: String,
    val app: String,
    val device: String,
    val atMs: Long,
    /** [atMs] in the device's own words (its local time). */
    val sentAt: String,
    val crash: Boolean,
    val crashAtMs: Long?,
    /** [crashAtMs] in the device's own words, when known. */
    val crashedAt: String? = null,
    val note: String,
    val parts: List<ReportPart>,
) {
    /**
     * The report as text, at most [maxChars]: its heading, the person's words, then each part,
     * trimmed fairly when they don't all fit (a log keeps its end, where a crash shows), with sign-in
     * tokens, passwords and the user's own folder name taken out ([Redact]).
     */
    fun render(maxChars: Int = CLIENT_LOG_CHARS, home: String? = null): String {
        val head = buildString {
            appendLine("Nitrate problem report $number")
            appendLine("App: $app")
            appendLine("Device: $device")
            appendLine("Sent: $sentAt")
            appendLine(if (crash) "Nitrate closed on its own" + (crashedAt?.let { " ($it)" } ?: "") else "Sent from Settings")
            appendLine()
            appendLine("What happened: ${note.trim().ifEmpty { "(nothing written)" }}")
        }.let { Redact.text(it, home) }
        val cleaned = parts.filter { it.text.isNotBlank() }.map { it.copy(text = Redact.text(it.text.trimEnd(), home)) }
        val frame = cleaned.sumOf { it.heading.length + 16 }
        val shares = fairShares(cleaned.map { it.text.length }, (maxChars - head.length - frame).coerceAtLeast(0))
        return buildString {
            append(head)
            cleaned.forEachIndexed { i, part ->
                appendLine()
                appendLine("===== ${part.heading} =====")
                appendLine(trim(part.text, shares[i], part.keepEnd))
            }
        }.take(maxChars)
    }

    companion object {
        /** The Companion feature that keeps reports for admins (`/Nitrate/Reports`). */
        const val FEATURE = "reports"

        /** Jellyfin's own client logs take a document up to a million bytes: kept well under, for titles in other alphabets. */
        const val CLIENT_LOG_CHARS = 700_000

        /** What the Companion keeps per report. */
        const val COMPANION_CHARS = 1_800_000

        /** Letters and digits that can't be mistaken for each other when read out (no 0/O, 1/I/L). */
        private const val READABLE = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"

        /** A new report's number: four readable characters. */
        fun number(random: Random = Random.Default): String = (1..4).map { READABLE[random.nextInt(READABLE.length)] }.joinToString("")

        /** Each length's share of [budget]: short ones whole, the rest split evenly among the long ones. */
        internal fun fairShares(lengths: List<Int>, budget: Int): List<Int> {
            val shares = IntArray(lengths.size)
            var left = budget
            val order = lengths.indices.sortedBy { lengths[it] }
            order.forEachIndexed { done, i ->
                val fair = left / (order.size - done)
                shares[i] = minOf(lengths[i], fair)
                left -= shares[i]
            }
            return shares.toList()
        }

        internal fun trim(text: String, max: Int, keepEnd: Boolean): String {
            if (text.length <= max) return text
            val left = text.length - max
            return if (keepEnd) "…($left characters left out)…\n" + text.takeLast(max) else text.take(max) + "\n…($left characters left out)…"
        }
    }
}

/** Takes out of a report what must never leave the device: sign-in tokens, passwords, and the user's own name in folder paths. */
object Redact {
    private const val GONE = "[removed]"

    private val rules = listOf(
        // Jellyfin's Authorization header: MediaBrowser Client="…", Device="…", Token="…".
        Regex("""(?i)(Token\s*=\s*")[^"]*(")""") to "$1$GONE$2",
        // Tokens in addresses and headers: api_key=…, X-Emby-Token: …, access_token=…
        Regex("""(?i)\b(api_?key|access_?token|x-emby-token|x-mediabrowser-token|accesstoken)(["']?\s*[=:]\s*["']?)[^\s&"',;]+""") to "$1$2$GONE",
        // Bearer and basic sign-ins.
        Regex("""(?i)\b(Bearer|Basic)\s+[A-Za-z0-9\-._~+/]+=*""") to "$1 $GONE",
        // Passwords and PINs written as JSON or settings.
        Regex("""(?i)(?<![A-Za-z_])("?(?:pw|password|pin|passcode)"?\s*[:=]\s*)("[^"]*"|\S+)""") to "$1$GONE",
        // Windows, macOS and Linux home folders: the user's name.
        Regex("""(?i)([A-Z]:[\\/]+Users[\\/]+)[^\\/\r\n"':*?<>|]+""") to "$1%USERNAME%",
        Regex("""(/(?:Users|home)/)[^/\r\n"']+""") to "$1~",
    )

    /** [text] with tokens, passwords and the user's folder name taken out; [home] (the user's own folder) shortened to `%USERPROFILE%` first. */
    fun text(text: String, home: String? = null): String {
        var out = text
        home?.trimEnd('\\', '/')?.takeIf { it.length > 3 }?.let { h ->
            out = out.replace(h, "%USERPROFILE%", ignoreCase = true).replace(h.replace('\\', '/'), "%USERPROFILE%", ignoreCase = true)
        }
        rules.forEach { (rule, with) -> out = rule.replace(out, with) }
        return out
    }
}

/** What was playing, in one line, for reports and the "closed while playing" note: how it played and the file's picture and sound. */
object PlayedFile {
    fun describe(plan: PlaybackPlan): String {
        val video = plan.source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
        val audio = plan.source.streams.firstOrNull { it.kind == StreamKind.AUDIO && it.index == plan.audioIndex }
            ?: plan.source.streams.firstOrNull { it.kind == StreamKind.AUDIO }
        val picture = video?.let { v ->
            listOfNotNull(
                listOfNotNull(v.codec, v.profile).joinToString(" ").ifBlank { null },
                if (v.width != null && v.height != null) "${v.width}×${v.height}" else null,
                v.bitDepth?.let { "$it-bit" },
                v.rangeType?.takeIf { it.isNotBlank() && !it.equals("SDR", true) }?.let { r -> r + (v.dvProfile?.let { " (Dolby Vision $it)" } ?: "") },
                v.frameRate?.let { f -> "${(f * 1000).toInt() / 1000.0} fps" },
                "interlaced".takeIf { v.isInterlaced },
            ).joinToString(", ")
        }
        val sound = audio?.let { a -> listOfNotNull(a.codec, a.channelLayout ?: a.channels?.let { "$it ch" }).joinToString(" ") }
        val file = listOfNotNull(plan.source.container, plan.source.bitrate?.let { "${it / 100_000 / 10.0} Mbps" }).joinToString(", ")
        return listOfNotNull(
            plan.method.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
            picture?.ifBlank { null },
            sound?.ifBlank { null },
            file.ifBlank { null },
        ).joinToString(" · ")
    }
}

/** A report as the app sends it to the Companion. */
@Serializable
data class ProblemReportPost(
    val number: String,
    val deviceId: String,
    val deviceName: String,
    val app: String,
    val crash: Boolean,
    val crashAt: Long? = null,
    val note: String = "",
    val text: String,
)

/** A kept report as the admins' list shows it (no text). */
@Serializable
data class ProblemReportSummary(
    val number: String,
    val userName: String,
    val deviceName: String,
    val app: String,
    val at: Long,
    val crash: Boolean,
    val note: String = "",
    val read: Boolean = false,
)

/** One kept report whole: what the device sent, and the server's own log lines from those minutes. */
@Serializable
data class FiledReport(
    val summary: ProblemReportSummary,
    val text: String,
    val serverLines: String = "",
)
