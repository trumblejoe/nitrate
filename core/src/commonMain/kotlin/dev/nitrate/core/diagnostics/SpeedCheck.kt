package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
/** How a step did: within what's normal, a bit slow, or slow enough to feel. */
enum class Rating(val label: Words) { GOOD(words("speed_good")), OK(words("speed_ok")), SLOW(words("speed_slow")), FAILED(words("speed_failed")) }

/**
 * One timed part of a server speed check, repeated [samplesMs].size times; the middle value is
 * what's judged, so one hiccup doesn't decide it.
 */
data class SpeedStep(
    val id: String,
    val label: Words,
    /** What the step measures, in words. */
    val detail: Words,
    val samplesMs: List<Long> = emptyList(),
    /** Extra facts, e.g. "38 items" or "23.4 Mbps". */
    val extra: Words? = null,
    /** Download speed in megabits per second (the download step only). */
    val mbps: Double? = null,
    val error: String? = null,
    /** Parts timed separately (Home's rows), slowest first: name to milliseconds. */
    val parts: List<Pair<Words, Long>> = emptyList(),
) {
    val medianMs: Long? get() = samplesMs.sorted().takeIf { it.isNotEmpty() }?.let { it[it.size / 2] }

    val rating: Rating get() {
        if (error != null) return Rating.FAILED
        mbps?.let { return if (it >= 40) Rating.GOOD else if (it >= 10) Rating.OK else Rating.SLOW }
        val m = medianMs ?: return Rating.FAILED
        val (good, ok) = SpeedCheck.LIMITS[id] ?: (500L to 1500L)
        return if (m <= good) Rating.GOOD else if (m <= ok) Rating.OK else Rating.SLOW
    }

    /** "42 ms (38–55)" or the speed for the download step. */
    val result: Words get() = when {
        error != null -> words("speed_result_failed", error)
        mbps != null -> words("speed_mbps", (mbps * 10).toLong() / 10.0)
        else -> medianMs?.let { m -> if (samplesMs.size > 1) words("speed_ms_range", m, samplesMs.min(), samplesMs.max()) else words("speed_ms", m) } ?: Words.plain("—")
    }
}

/** A finished check: every step and what they add up to. */
data class SpeedReport(
    val app: String,
    val device: String,
    val server: String,
    val createdAt: String,
    val steps: List<SpeedStep>,
) {
    /** Plain-English findings: what is slow and why, or that all is well. */
    val findings: List<Words> get() = SpeedCheck.findings(steps)

    /** The whole check as text, for the clipboard and the server's logs; [say] puts words in the app's language. */
    suspend fun render(say: suspend (Words) -> String): String = buildString {
        append("$app server speed check, $createdAt\n")
        append("Device: $device\nServer: $server\n\n")
        append("== Findings ==\n")
        findings.forEach { append("- ").append(say(it)).append('\n') }
        append("\n== Steps ==\n")
        steps.forEach { s ->
            append("${say(s.label)}: ${say(s.result)} [${say(s.rating.label)}]")
            s.extra?.let { append(" — ").append(say(it)) }
            append('\n')
            append("  ").append(say(s.detail)).append('\n')
            if (s.samplesMs.size > 1) append("  samples: ${s.samplesMs.joinToString(", ")} ms\n")
            s.parts.forEach { (name, ms) -> append("    ${say(name)}: $ms ms\n") }
        }
    }
}

object SpeedCheck {
    const val PING = "ping"
    const val SIGNED_IN = "me"
    const val LIBRARIES = "views"
    const val LIBRARIES_NO_CHANNELS = "views_local"
    const val SEARCH = "search"
    const val HOME = "home"
    const val DOWNLOAD = "download"
    const val PARSE = "parse"

    /** Per step: (good up to, OK up to) in milliseconds. */
    val LIMITS = mapOf(
        PING to (60L to 150L),
        SIGNED_IN to (150L to 400L),
        LIBRARIES to (200L to 500L),
        LIBRARIES_NO_CHANNELS to (200L to 500L),
        SEARCH to (500L to 1500L),
        HOME to (1200L to 3000L),
        PARSE to (80L to 250L),
    )

    /** What the steps say together: the network, the server or this device. */
    fun findings(steps: List<SpeedStep>): List<Words> {
        fun med(id: String) = steps.firstOrNull { it.id == id }?.takeIf { it.error == null }?.medianMs
        val out = mutableListOf<Words>()
        steps.filter { it.error != null }.forEach { out += words("speed_step_failed", it.label, it.error.orEmpty()) }
        val ping = med(PING)
        if (ping != null && ping > 150) out += words("speed_slow_network", ping)
        val libraries = med(LIBRARIES)
        if (libraries != null && libraries - (ping ?: 0) > 800) {
            val work = libraries - (ping ?: 0)
            val plain = med(LIBRARIES_NO_CHANNELS)
            out += when {
                plain != null && plain * 2 < libraries && libraries - plain > 500 -> words("speed_slow_libraries_channels", work, plain)
                plain != null -> words("speed_slow_libraries_server", work, plain)
                else -> words("speed_slow_libraries", work)
            }
        }
        val search = med(SEARCH)
        if (search != null && search - (ping ?: 0) > 700) out += words("speed_slow_search", search - (ping ?: 0))
        val parse = med(PARSE)
        if (parse != null && parse > 250) out += words("speed_slow_reading", parse)
        val home = med(HOME)
        val homeStep = steps.firstOrNull { it.id == HOME }
        if (home != null && home > 3000) {
            val slowest = homeStep?.parts?.firstOrNull()
            out += slowest?.let { (name, ms) -> words("speed_slow_home_row", home / 1000.0, name, ms / 1000.0) } ?: words("speed_slow_home", home / 1000.0)
        }
        steps.firstOrNull { it.id == DOWNLOAD }?.mbps?.let { if (it < 10) out += words("speed_slow_download", (it * 10).toLong() / 10.0) }
        if (out.isEmpty()) out += words("speed_all_normal")
        return out
    }
}
