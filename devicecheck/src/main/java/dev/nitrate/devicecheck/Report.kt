package dev.nitrate.devicecheck

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class Outcome(val word: String) { PASSED("Passed"), WARNING("Look at this"), FAILED("Failed"), SKIPPED("Skipped") }

data class Finding(val check: String, val outcome: Outcome, val detail: String, val facts: Map<String, String> = emptyMap(), val pictures: List<String> = emptyList())

/** The run's findings, written after each check so a run cut short still leaves what it found. */
class Report(private val folder: File, private val about: Map<String, String>) {
    private val findings = mutableListOf<Finding>()
    val failed: List<Finding> get() = findings.filter { it.outcome == Outcome.FAILED }
    val summary: String get() = Outcome.entries.mapNotNull { o -> findings.count { it.outcome == o }.takeIf { it > 0 }?.let { "$it ${o.word.lowercase()}" } }.joinToString(", ")

    fun add(finding: Finding) { findings += finding; write(finished = false) }

    fun write(finished: Boolean) {
        File(folder, "report.json").writeText(JSONObject().apply {
            put("finished", finished)
            put("about", JSONObject(about))
            put("findings", JSONArray(findings.map { f ->
                JSONObject().put("check", f.check).put("outcome", f.outcome.name).put("detail", f.detail)
                    .put("facts", JSONObject(f.facts)).put("pictures", JSONArray(f.pictures))
            }))
        }.toString(2))
        File(folder, "report.md").writeText(markdown(finished))
    }

    fun markdown(finished: Boolean) = buildString {
        appendLine("# Nitrate on the TV: $summary")
        appendLine()
        if (!finished) appendLine("**The run stopped before the end.**\n")
        about.forEach { (k, v) -> appendLine("- $k: $v") }
        for (o in listOf(Outcome.FAILED, Outcome.WARNING, Outcome.SKIPPED, Outcome.PASSED)) {
            val some = findings.filter { it.outcome == o }.ifEmpty { null } ?: continue
            appendLine("\n## ${o.word}")
            some.forEach { f ->
                appendLine("\n**${f.check}**" + if (f.detail.isEmpty()) "" else ": ${f.detail}")
                f.facts.forEach { (k, v) -> appendLine("- $k: $v") }
                f.pictures.forEach { appendLine("- Picture: $it") }
            }
        }
    }
}
