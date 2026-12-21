package dev.nitrate.devicecheck

/** What Nitrate's player said about one play (its log lines, written to the device's log by the test build only). */
class PlayerLog(lines: List<String>) {
    val lines = lines.map(::clean)

    val videoDecoder = last("Video decoder: ")
    val audioDecoder = last("Audio decoder: ")
    val soundOut = last("Audio out: ")
    val ready = this.lines.any { it.startsWith("State ready") }

    /** The player's own errors, those it recovered from (another decoder, a conversion) included. */
    val errors = this.lines.filter { it.startsWith("Error ") || it.startsWith("Couldn't start") || " decoder error" in it || it.startsWith("Audio output error") }
    val convertedAfterFailure = this.lines.any { "retrying as a transcode" in it || "the server converts just that" in it }
    val offeredForStutter = this.lines.any { it.startsWith("Stuttering: ") }
    val dropped = this.lines.sumOf { DROPPED.find(it)?.groupValues?.get(1)?.toInt() ?: 0 }

    private fun last(prefix: String) = lines.lastOrNull { it.startsWith(prefix) }?.removePrefix(prefix)

    companion object {
        const val TAG = "NitratePlayer"
        private val DROPPED = Regex("""^Dropped (\d+) video frames""")
        private val SECRET = Regex("""(?i)((?:api_?key|token)["']?\s*[=:]\s*["']?)[^&"'\s,]+""")

        /** Addresses in error lines may carry a token: never kept. */
        fun clean(line: String) = line.replace(SECRET, "$1…")

        /** The lines of the last play of [id] in `logcat -v raw` output. */
        fun of(logcat: String, id: String): PlayerLog? {
            val all = logcat.lines().map { it.trim() }
            val start = all.indexOfLast { it.startsWith("Load $id ") }
            return if (start < 0) null else PlayerLog(all.drop(start))
        }
    }
}
