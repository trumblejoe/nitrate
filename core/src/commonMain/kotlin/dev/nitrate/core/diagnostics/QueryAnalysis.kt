package dev.nitrate.core.diagnostics

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.code
/**
 * What makes a request costly for a Jellyfin server, in words, from what it asks (no timing
 * needed): sorting by play date, similar titles, counting every match, full file details…
 */
object QueryHints {
    const val SLOW_MS = 2_000L
    const val LARGE_BYTES = 1_000_000L

    fun of(endpoint: String, params: Map<String, String>, ms: Long? = null, bytes: Long? = null): List<Words> = buildList {
        val p = params.mapKeys { it.key.lowercase() }
        val sort = p["sortby"].orEmpty()
        val fields = p["fields"].orEmpty()
        val recursive = p["recursive"].equals("true", ignoreCase = true)
        val itemsList = endpoint == "/Items" || endpoint.endsWith("/Items") || endpoint == "/Users/{id}/Items"
        if (endpoint.endsWith("/Similar")) add(words("qa_hint_similar"))
        if (sort.contains("DatePlayed", ignoreCase = true)) add(words("qa_hint_date_played"))
        if (sort.contains("Random", ignoreCase = true)) add(words("qa_hint_random"))
        if (itemsList && recursive && p["limit"] == null) add(words("qa_hint_no_limit"))
        if (itemsList && recursive && p["limit"] != null && p["enabletotalrecordcount"]?.equals("false", ignoreCase = true) != true)
            add(words("qa_hint_total_count"))
        if (fields.contains("MediaSources", ignoreCase = true) || fields.contains("MediaStreams", ignoreCase = true))
            add(words("qa_hint_full_details"))
        if (p["searchterm"] != null) add(words("qa_hint_search"))
        if (p["filters"].orEmpty().contains("IsPlayed", ignoreCase = true) && recursive) add(words("qa_hint_watched_filter"))
        if (ms != null && ms >= SLOW_MS) add(words("qa_hint_slow", SLOW_MS / 1000))
        if (bytes != null && bytes >= LARGE_BYTES) add(words("qa_hint_large", LARGE_BYTES / 1_000_000))
    }
}

/** One kind of request ([shape]) over the records looked at. */
data class QueryGroup(
    val endpoint: String,
    val shape: String,
    val count: Int,
    val fetched: Int,
    val shared: Int,
    val failed: Int,
    val totalMs: Long,
    val medianMs: Long,
    val maxMs: Long,
    val bytes: Long,
    val serverMedianMs: Long?,
    val origins: List<String>,
    val hints: List<Words>,
    /** Why the failed ones failed: "403 ×18", "no answer (timed out) ×1". */
    val failures: List<QueryFailure> = emptyList(),
) {
    /** "12× · 3 fetched, 9 shared · 840 ms in all, median 210 ms, max 400 ms · server 180 ms". */
    val counts: Words get() = listOfNotNull(
        words("qa_times", count),
        when {
            failed == 0 -> words("qa_fetched_shared", fetched, shared)
            failures.isEmpty() -> words("qa_fetched_shared_failed", fetched, shared, failed)
            else -> words("qa_fetched_shared_failed_why", fetched, shared, failed, failures.map { it.words }.joined(words("words_comma")))
        },
        if (fetched > 0) words("qa_waited", totalMs, medianMs, maxMs) else words("qa_no_wait"),
        serverMedianMs?.let { words("qa_server_ms", it) },
        if (bytes > 0) Words.plain(QuerySummary.size(bytes)) else null,
    ).joined()
}

/** Failed requests of one kind: the server's [status], else why no answer came ([error]). */
data class QueryFailure(val status: Int?, val error: String?, val count: Int) {
    private val why: Words get() = status?.let { Words.plain(it.toString()) } ?: error?.let { words("qa_no_answer_why", it) } ?: words("qa_no_answer")

    /** "403 ×18", "no answer (timed out) ×1". */
    val words: Words get() = words("qa_failure_times", why, count)

    /** The same for the report sent to the server's log (technical, in English). */
    val report: String get() = (status?.toString() ?: ("no answer" + (error?.let { " ($it)" } ?: ""))) + " ×$count"
}

/** Everything asked from one place ([origin]: a page, a row, a feature). */
data class OriginGroup(val origin: String, val count: Int, val fetched: Int, val shared: Int, val totalMs: Long, val slowest: String?) {
    val counts: Words get() = listOfNotNull(plural("qa_requests", count, count), words("qa_fetched_shared", fetched, shared), words("qa_ms", totalMs), slowest?.let { words("qa_slowest", it) }).joined()
}

/** Sums of a set of records: the costliest kinds of request first, and where they came from. */
data class QuerySummary(
    val records: Int,
    val fetched: Int,
    val shared: Int,
    val failed: Int,
    val totalMs: Long,
    val bytes: Long,
    val groups: List<QueryGroup>,
    val origins: List<OriginGroup>,
) {
    companion object {
        /** A request fetched again within this long of the last fetch of the same shape counts as repeated. */
        const val REPEAT_WINDOW_MS = 60_000L

        fun of(records: List<QueryRecord>): QuerySummary {
            val fetched = records.filter { it.outcome == QueryOutcome.FETCHED }
            val groups = records.groupBy { it.shape }.map { (shape, list) ->
                val got = list.filter { it.outcome == QueryOutcome.FETCHED }
                val times = got.map { it.ms }.sorted()
                val server = got.mapNotNull { it.serverMs }.sorted()
                val repeats = repeats(got)
                QueryGroup(
                    endpoint = list.first().endpoint,
                    shape = shape,
                    count = list.size,
                    fetched = got.size,
                    shared = list.count { it.outcome == QueryOutcome.JOINED || it.outcome == QueryOutcome.KEPT },
                    failed = list.count { it.outcome == QueryOutcome.FAILED },
                    totalMs = got.sumOf { it.ms },
                    medianMs = times.median() ?: 0,
                    maxMs = times.lastOrNull() ?: 0,
                    bytes = got.sumOf { it.bytes ?: 0 },
                    serverMedianMs = server.median(),
                    origins = list.groupingBy { it.origin }.eachCount().entries.sortedByDescending { it.value }.map { it.key },
                    hints = (list.flatMap { it.hints }.distinct() +
                        listOfNotNull(if (repeats >= 2) words("qa_hint_repeats", repeats) else null)),
                    failures = failures(list.filter { it.outcome == QueryOutcome.FAILED }),
                )
            }.sortedWith(compareByDescending<QueryGroup> { it.totalMs }.thenByDescending { it.count })
            val origins = records.groupBy { it.origin }.map { (origin, list) ->
                val got = list.filter { it.outcome == QueryOutcome.FETCHED }
                OriginGroup(
                    origin = origin,
                    count = list.size,
                    fetched = got.size,
                    shared = list.count { it.outcome == QueryOutcome.JOINED || it.outcome == QueryOutcome.KEPT },
                    totalMs = got.sumOf { it.ms },
                    slowest = got.maxByOrNull { it.ms }?.endpoint,
                )
            }.sortedByDescending { it.totalMs }
            return QuerySummary(
                records = records.size,
                fetched = fetched.size,
                shared = records.count { it.outcome == QueryOutcome.JOINED || it.outcome == QueryOutcome.KEPT },
                failed = records.count { it.outcome == QueryOutcome.FAILED },
                totalMs = fetched.sumOf { it.ms },
                bytes = fetched.sumOf { it.bytes ?: 0 },
                groups = groups,
                origins = origins,
            )
        }

        /** "403 ×18", "no answer (timed out) ×1": what the server said (its status), else why nothing came back. */
        private fun failures(failed: List<QueryRecord>): List<QueryFailure> =
            failed.groupingBy { r -> r.status to r.error.takeIf { r.status == null } }.eachCount()
                .entries.sortedByDescending { it.value }.map { (why, n) -> QueryFailure(why.first, why.second, n) }

        /** How many fetches came within [REPEAT_WINDOW_MS] of the one before (same shape). */
        /** The same request fetched again within [REPEAT_WINDOW_MS] of the last time it was. */
        private fun repeats(fetched: List<QueryRecord>): Int =
            fetched.groupBy { it.request ?: it.shape }.values.sumOf { same ->
                same.sortedBy { it.atMs }.zipWithNext().count { (a, b) -> b.atMs - a.atMs in 0 until REPEAT_WINDOW_MS }
            }

        fun size(bytes: Long) = when {
            bytes >= 1_000_000 -> "${bytes / 100_000 / 10.0} MB"
            bytes >= 1_000 -> "${bytes / 1_000} KB"
            else -> "$bytes B"
        }

        private fun List<Long>.median(): Long? = if (isEmpty()) null else this[size / 2]
    }

    /** As text for the server's log: totals, the costliest kinds of request with hints, then by place. */
    fun render(title: String, device: String? = null): String = buildString {
        appendLine("Nitrate query analyzer: $title")
        device?.let { appendLine("Device: $it") }
        appendLine("Requests: $records ($fetched fetched, $shared shared, $failed failed), ${totalMs} ms waited, ${size(bytes)} received")
        appendLine()
        appendLine("Costliest requests (time waited for fetched answers):")
        groups.take(40).forEach { g ->
            appendLine("- ${g.shape}")
            append("    ${g.count}× (${g.fetched} fetched, ${g.shared} shared")
            if (g.failed > 0) append(", ${g.failed} failed")
            if (g.failures.isNotEmpty()) append(": ${g.failures.joinToString(", ") { it.report }}")
            append("), ${g.totalMs} ms total, median ${g.medianMs} ms, max ${g.maxMs} ms")
            g.serverMedianMs?.let { append(", server median $it ms") }
            if (g.bytes > 0) append(", ${size(g.bytes)}")
            appendLine()
            appendLine("    From: ${g.origins.take(5).joinToString("; ")}")
            g.hints.forEach { appendLine("    Hint: ${it.code()}") }
        }
        appendLine()
        appendLine("By page or feature:")
        origins.forEach { o ->
            appendLine("- ${o.origin}: ${o.count} requests (${o.fetched} fetched, ${o.shared} shared), ${o.totalMs} ms" + (o.slowest?.let { ", slowest $it" } ?: ""))
        }
    }

    /** "Requests: 40 (12 fetched, 28 shared) · 3.2 s waited · 1.4 MB". */
    val headline: Words get() = listOf(
        if (failed > 0) plural("qa_headline_failed", records, records, fetched, shared, failed) else plural("qa_headline", records, records, fetched, shared),
        words("qa_ms_waited", totalMs), Words.plain(size(bytes)),
    ).joined()

}

/** One kind of request across the household, from the Companion plugin (no names, titles or search words). */
data class HouseholdQuery(val shape: String, val count: Int, val people: Int, val totalMs: Long, val medianMs: Long, val slowMs: Long, val maxMs: Long) {
    val counts: Words get() = listOf(plural("qa_household_by", people, count, people), words("qa_household_times", totalMs, medianMs, slowMs, maxMs)).joined()
}
