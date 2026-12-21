package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.RecordChange
import dev.nitrate.core.writing.story.Story

/**
 * Find and replace across a script, and renaming a character everywhere. Nitrate's hidden scene
 * markers are never found or changed.
 */
object FindReplace {
    /** What to look for: [query] as typed, [matchCase] or not, [wholeWord] (not inside a longer word) or not. */
    data class Query(val query: String, val matchCase: Boolean = false, val wholeWord: Boolean = false)

    private fun isWord(c: Char) = c.isLetterOrDigit() || c == '_'

    /** Where [q] is found in [text], in order (never overlapping, never in a scene marker). */
    fun find(text: String, q: Query): List<IntRange> {
        if (q.query.isEmpty()) return emptyList()
        val markers = Outline.markerRanges(text)
        val out = mutableListOf<IntRange>()
        var from = 0
        while (true) {
            val at = text.indexOf(q.query, from, ignoreCase = !q.matchCase)
            if (at < 0) break
            val end = at + q.query.length
            val inMarker = markers.any { at <= it.last && end - 1 >= it.first }
            val whole = !q.wholeWord || ((at == 0 || !isWord(text[at - 1]) || !isWord(q.query.first())) &&
                (end == text.length || !isWord(text[end]) || !isWord(q.query.last())))
            if (!inMarker && whole) {
                out += at until end
                from = end
            } else {
                from = at + 1
            }
        }
        return out
    }

    /** [text] with every match of [q] replaced by [with], and how many were. */
    fun replaceAll(text: String, q: Query, with: String): Pair<String, Int> {
        val found = find(text, q)
        if (found.isEmpty()) return text to 0
        val sb = StringBuilder(text.length)
        var last = 0
        for (r in found) {
            sb.append(text, last, r.first).append(with)
            last = r.last + 1
        }
        sb.append(text, last, text.length)
        return sb.toString() to found.size
    }

    /** The first match at or after [from] (wrapping to the start), or null. */
    fun next(text: String, q: Query, from: Int): IntRange? {
        val found = find(text, q)
        return found.firstOrNull { it.first >= from } ?: found.firstOrNull()
    }

    /** The last match starting before [before] (wrapping to the end), or null. */
    fun previous(text: String, q: Query, before: Int): IntRange? {
        val found = find(text, q)
        return found.lastOrNull { it.first < before } ?: found.lastOrNull()
    }

    /** A character renamed: the new text, how many cues and other mentions changed, and the story change for their list entry. */
    data class Renamed(val text: String, val cues: Int, val mentions: Int, val story: List<RecordChange>)

    /**
     * Renames character [from] to [to] everywhere: their cues (keeping extensions such as
     * "(V.O.)" and dual dialogue's `^`, written in capitals), their name in action, dialogue,
     * headings and notes (as whole words; capitals stay capitals, a capitalised name stays
     * capitalised), and their entry in the Characters list. The title page is left alone.
     */
    fun renameCharacter(text: String, from: String, to: String, story: Story = Story()): Renamed {
        val old = from.trim()
        val new = to.trim()
        if (old.isEmpty() || new.isEmpty() || old == new) return Renamed(text, 0, 0, emptyList())
        val lines = text.split('\n')
        val elements = Fountain.classify(text)
        val q = Query(old, matchCase = false, wholeWord = true)
        var cues = 0
        var mentions = 0
        val out = lines.mapIndexed { i, line ->
            when (elements.getOrNull(i)) {
                Element.TITLE_PAGE -> line
                Element.CHARACTER -> {
                    val m = CUE.find(line)
                    val name = m?.groupValues?.get(2).orEmpty()
                    if (m != null && name.trim().equals(old, ignoreCase = true)) {
                        cues++
                        val g = m.groups[2]!!.range
                        line.substring(0, g.first) + name.replace(name.trim(), new.uppercase()) + line.substring(g.last + 1)
                    } else line
                }
                else -> {
                    val found = find(line, q)
                    if (found.isEmpty()) line else {
                        mentions += found.size
                        val sb = StringBuilder()
                        var last = 0
                        for (r in found) {
                            sb.append(line, last, r.first).append(caseLike(line.substring(r), new))
                            last = r.last + 1
                        }
                        sb.append(line, last, line.length).toString()
                    }
                }
            }
        }.joinToString("\n")
        val changes = story.entries(Story.CHARACTERS).filter { it.name.equals(old, ignoreCase = true) && it.record != null }
            .map { Story.setEntry(it.id, Story.CHARACTERS, caseLike(it.name, new), it.notes) }
        return Renamed(out, cues, mentions, changes)
    }

    /** A cue: optional `@`, the name, then an optional extension and `^`. */
    private val CUE = Regex("""^(\s*@?)([^(^]*?)(\s*(\(.*\))?\s*\^?\s*)$""")

    /** [replacement] written in the case of [found]: all capitals, capitalised, or as typed. */
    private fun caseLike(found: String, replacement: String): String = when {
        found.any { it.isLetter() } && found.none { it.isLowerCase() } -> replacement.uppercase()
        found.firstOrNull()?.isUpperCase() == true -> replacement.replaceFirstChar { it.uppercaseChar() }
        else -> replacement
    }
}
