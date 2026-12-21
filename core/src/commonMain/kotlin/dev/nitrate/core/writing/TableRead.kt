package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Outline
import kotlinx.serialization.Serializable

/**
 * A table read: the script as the lines read aloud, one speaker each. Characters speak their
 * dialogue; the narrator reads scene headings, action and transitions. Notes, sections,
 * synopses, boneyard and the title page aren't read; emphasis marks and scene numbers are left
 * out of what's spoken.
 */
object TableRead {
    enum class Kind { HEADING, ACTION, DIALOGUE, TRANSITION }

    /**
     * One line read aloud: [speaker] (a character's name in capitals, null for the narrator),
     * what's [spoken], and where it is in the script ([start] to [end], for showing it).
     */
    data class Line(val speaker: String?, val kind: Kind, val spoken: String, val start: Int, val end: Int) {
        val narrated get() = speaker == null
    }

    private val NOTE = Regex("""\[\[.*?]]""")
    private val BONEYARD = Regex("""/\*.*?\*/""")
    private val EMPHASIS = Regex("""(?<!\\)[*_]+""")

    /** What's spoken for [raw]: no notes, boneyard, emphasis marks or forcing marks. */
    private fun clean(raw: String): String =
        EMPHASIS.replace(BONEYARD.replace(NOTE.replace(raw, ""), ""), "").replace("\\*", "*").replace("\\_", "_").trim()

    /** The script read aloud, line by line; [parentheticals] reads a speech's parentheticals too (by the narrator). */
    fun lines(text: String, parentheticals: Boolean = false): List<Line> {
        val lines = text.split('\n')
        val elements = Fountain.classify(text)
        val starts = IntArray(lines.size)
        var at = 0
        for ((i, l) in lines.withIndex()) { starts[i] = at; at += l.length + 1 }
        val out = mutableListOf<Line>()
        var speaker: String? = null
        // The line the speech being read goes on (its lines around parentheticals join), or -1.
        var speech = -1
        var i = 0
        while (i < lines.size) {
            val raw = Outline.stripMarkers(lines[i])
            val start = starts[i]
            val end = start + lines[i].length
            when (elements[i]) {
                Element.SCENE_HEADING -> {
                    speaker = null
                    var h = raw.trim()
                    if (h.startsWith(".") && !h.startsWith("..")) h = h.substring(1)
                    h = Fountain.SCENE_NUMBER.replace(h, "")
                    clean(heading(h)).takeIf { it.isNotEmpty() }?.let { out += Line(null, Kind.HEADING, it, start, end) }
                }
                Element.ACTION, Element.CENTERED -> {
                    speaker = null
                    // A paragraph of action is one line read aloud.
                    val para = StringBuilder()
                    var last = i
                    while (last < lines.size && elements[last] in setOf(Element.ACTION, Element.CENTERED) && lines[last].isNotBlank()) {
                        val t = clean(Outline.stripMarkers(lines[last]).trim().removePrefix("!").removePrefix(">").removeSuffix("<"))
                        if (t.isNotEmpty()) para.append(if (para.isEmpty()) "" else " ").append(t)
                        last++
                    }
                    if (last == i) last = i + 1
                    if (para.isNotEmpty()) out += Line(null, Kind.ACTION, para.toString(), start, starts[last - 1] + lines[last - 1].length)
                    i = last
                    continue
                }
                Element.TRANSITION -> {
                    speaker = null
                    clean(raw.trim().removePrefix(">")).takeIf { it.isNotEmpty() }?.let { out += Line(null, Kind.TRANSITION, it, start, end) }
                }
                Element.CHARACTER -> { speaker = nameOf(raw); speech = -1 }
                Element.LYRIC, Element.DIALOGUE -> {
                    val t = clean(raw.trim().removePrefix("~"))
                    val who = speaker
                    if (t.isNotEmpty()) {
                        if (who != null && speech == out.lastIndex && speech >= 0) {
                            out[speech] = out[speech].let { it.copy(spoken = it.spoken + " " + t, end = end) }
                        } else {
                            out += Line(who, if (who == null) Kind.ACTION else Kind.DIALOGUE, t, start, end)
                            speech = if (who != null) out.lastIndex else -1
                        }
                    }
                }
                Element.PARENTHETICAL -> if (parentheticals) {
                    clean(raw.trim().removePrefix("(").removeSuffix(")")).takeIf { it.isNotEmpty() }?.let { out += Line(null, Kind.ACTION, it, start, end) }
                }
                else -> Unit
            }
            i++
        }
        return out
    }

    /** A cue's character: no `@`, extension or `^`, in capitals. */
    fun nameOf(cue: String): String = cue.trim().removePrefix("@").substringBefore('(').removeSuffix("^").trim().uppercase()

    /** "INT." and "EXT." read in full. */
    private fun heading(h: String): String {
        val m = Regex("""^(INT\.?/EXT|I/E|INT|EXT|EST)\.?\s*""", RegexOption.IGNORE_CASE).find(h) ?: return h
        val word = when (m.groupValues[1].uppercase()) {
            "INT" -> "Interior" // English on purpose: spoken screenplay convention, like the abbreviation it reads
            "EXT" -> "Exterior" // English on purpose: spoken screenplay convention
            "EST" -> "Establishing" // English on purpose: spoken screenplay convention
            else -> "Interior, exterior" // English on purpose: spoken screenplay convention
        }
        return "$word. " + h.substring(m.range.last + 1).replace(" - ", ". ")
    }

    /** The characters with lines, most lines first. */
    fun cast(lines: List<Line>): List<String> =
        lines.mapNotNull { it.speaker }.groupingBy { it }.eachCount().entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key }

    /** The line read at [offset] in the script (or the next one after it). */
    fun lineAt(lines: List<Line>, offset: Int): Int =
        lines.indexOfFirst { offset <= it.end }.takeIf { it >= 0 } ?: (lines.size - 1).coerceAtLeast(0)

    /**
     * Voices for the cast: each character the next of [voices] in turn (the narrator first, so it
     * isn't a character's), keeping [chosen] ones. Null keys are the narrator.
     */
    fun assignVoices(cast: List<String>, voices: List<String>, chosen: Map<String, String> = emptyMap(), narrator: String? = null): Map<String, String> {
        if (voices.isEmpty()) return chosen
        val narr = narrator ?: voices.first()
        val pool = voices.filter { it != narr }.ifEmpty { voices }
        val out = LinkedHashMap<String, String>()
        var k = 0
        for (c in cast) out[c] = chosen[c] ?: pool[k++ % pool.size]
        return out
    }
}

/**
 * What a writer shares while reading a shared script together, on their presence (never kept):
 * the reader [leads] at [line], [playing] or not; the others [follow] the reader (by user id),
 * read [parts] (characters) themselves, and say when they've [done] a line of theirs.
 */
@Serializable
data class ReadingPresence(
    val leads: Boolean = false,
    val line: Int = 0,
    val playing: Boolean = false,
    val follow: String? = null,
    val parts: List<String> = emptyList(),
    val done: Int = -1,
) {
    fun encode(): String = READING_JSON.encodeToString(serializer(), this)

    companion object {
        fun decode(s: String?): ReadingPresence? = s?.let { runCatching { READING_JSON.decodeFromString(serializer(), it) }.getOrNull() }
    }
}

private val READING_JSON = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = false }
