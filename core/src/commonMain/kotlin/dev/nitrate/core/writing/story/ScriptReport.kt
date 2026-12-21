package dev.nitrate.core.writing.story

import dev.nitrate.core.writing.Element
import dev.nitrate.core.writing.Fountain
import dev.nitrate.core.writing.ScreenplayPdf
import kotlin.math.roundToInt

/**
 * The numbers a writer or producer asks of a script, from the script itself and its PDF pages:
 * length, each character's speeches and where they appear (with the longest stretch without
 * them), interior and exterior scenes, times of day, each location's scenes and length, and each
 * act's length (from level-one sections, `# Act One`). Lengths are in eighths of a page, as
 * production schedules count them.
 */
data class ScriptReport(
    val pages: Int,
    val scenes: Int,
    val words: Int,
    val characters: List<CharacterStats>,
    val interior: Int,
    val exterior: Int,
    /** INT./EXT. and I/E scenes. */
    val both: Int,
    /** Headings without INT. or EXT. (forced ones such as ".FLASHBACK"). */
    val otherPlaces: Int,
    /** Times of day from the headings ("DAY", "NIGHT"), most scenes first. */
    val times: List<Pair<String, Int>>,
    val locations: List<LocationStats>,
    val sections: List<SectionStats>,
    val sceneLengths: List<SceneLength>,
) {
    data class CharacterStats(
        val name: String,
        val speeches: Int,
        val words: Int,
        val scenes: Int,
        val firstPage: Int,
        val lastPage: Int,
        /** The most pages between two of their speeches (0 with one speech). */
        val longestGap: Int,
    )

    data class LocationStats(val name: String, val scenes: Int, val eighths: Int)

    data class SectionStats(val title: String, val firstPage: Int, val eighths: Int)

    data class SceneLength(val index: Int, val heading: String, val page: Int, val eighths: Int)

    companion object {
        private val BOTH = Regex("""^\.?\s*(INT\.?\s*/\s*EXT|EXT\.?\s*/\s*INT|I/E)[.\s]""", RegexOption.IGNORE_CASE)
        private val INT = Regex("""^\.?\s*INT[.\s]""", RegexOption.IGNORE_CASE)
        private val EXT = Regex("""^\.?\s*(EXT|EST)[.\s]""", RegexOption.IGNORE_CASE)

        fun of(text: String): ScriptReport {
            val layout = ScreenplayPdf.layout(text)
            val lines = text.split('\n')
            val pageOf = ScreenplayPdf.pagesOf(layout, lines.size)
            val elements = Fountain.classify(text)
            val scenes = Outline.scenes(text)

            // Which scene and which section each line belongs to.
            val lineStarts = IntArray(lines.size)
            var at = 0
            for (i in lines.indices) { lineStarts[i] = at; at += lines[i].length + 1 }
            val sceneOfLine = IntArray(lines.size) { -1 }
            for (s in scenes) for (i in lines.indices) if (lineStarts[i] >= s.start && lineStarts[i] < s.end) sceneOfLine[i] = s.index
            val sectionTitles = mutableListOf<Pair<String, Int>>()
            val sectionOfLine = IntArray(lines.size) { -1 }
            val top = lines.indices.filter { elements[it] == Element.SECTION }.minOfOrNull { level(lines[it]) }
            for (i in lines.indices) {
                if (elements[i] == Element.SECTION && level(lines[i]) == top) sectionTitles += lines[i].trim().trimStart('#').trim() to i
                sectionOfLine[i] = sectionTitles.lastIndex
            }

            // Rows on the page for each scene and section: a blank row counts for what printed before it.
            val sceneRows = IntArray(scenes.size)
            val sectionRows = IntArray(sectionTitles.size)
            val sectionFirstPage = IntArray(sectionTitles.size)
            for ((p, rows) in layout.pages.withIndex()) {
                var current = -1
                for (row in rows) {
                    row.lines.firstOrNull()?.let { current = it }
                    if (current < 0) continue
                    sceneOfLine[current].takeIf { it >= 0 }?.let { sceneRows[it]++ }
                    sectionOfLine[current].takeIf { it >= 0 }?.let { s ->
                        sectionRows[s]++
                        if (sectionFirstPage[s] == 0) sectionFirstPage[s] = p + 1
                    }
                }
            }
            fun eighths(rows: Int) = if (rows == 0) 0 else maxOf(1, (rows * 8.0 / ScreenplayPdf.LINES_PER_PAGE).roundToInt())

            // Characters: each cue is a speech; the dialogue under it is their words.
            data class Tally(var name: String, var speeches: Int = 0, var words: Int = 0, val pages: MutableList<Int> = mutableListOf())
            val tallies = LinkedHashMap<String, Tally>()
            var speaker: Tally? = null
            for (i in lines.indices) {
                when (elements[i]) {
                    Element.CHARACTER -> {
                        val name = Outline.characterName(lines[i])
                        speaker = if (name.isEmpty()) null else tallies.getOrPut(name.uppercase()) { Tally(name) }.also { t ->
                            t.speeches++
                            if (pageOf[i] > 0) t.pages += pageOf[i]
                        }
                    }
                    Element.DIALOGUE -> speaker?.let { it.words += wordsIn(lines[i]) }
                    Element.PARENTHETICAL -> Unit
                    else -> speaker = null
                }
            }
            val characters = tallies.values.map { t ->
                val pages = t.pages.sorted()
                CharacterStats(
                    name = t.name,
                    speeches = t.speeches,
                    words = t.words,
                    scenes = scenes.count { s -> s.characters.any { it.equals(t.name, ignoreCase = true) } },
                    firstPage = pages.firstOrNull() ?: 0,
                    lastPage = pages.lastOrNull() ?: 0,
                    longestGap = pages.zipWithNext { a, b -> b - a }.maxOrNull() ?: 0,
                )
            }.sortedWith(compareByDescending<CharacterStats> { it.speeches }.thenBy { it.name })

            val headings = scenes.map { Fountain.SCENE_NUMBER.replace(it.heading, "").trim() }
            val both = headings.count { BOTH.containsMatchIn(it) }
            val interior = headings.count { !BOTH.containsMatchIn(it) && INT.containsMatchIn(it) }
            val exterior = headings.count { !BOTH.containsMatchIn(it) && EXT.containsMatchIn(it) }
            val times = headings.filter { it.contains(" - ") }.map { it.substringAfterLast(" - ").trim().uppercase() }
                .filter { it.isNotEmpty() }.groupingBy { it }.eachCount().toList().sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first })
            val locations = scenes.filter { it.location != null }.groupBy { it.location!! }.map { (name, ss) ->
                LocationStats(name, ss.size, ss.sumOf { eighths(sceneRows[it.index]) })
            }.sortedWith(compareByDescending<LocationStats> { it.scenes }.thenBy { it.name })
            val sceneLengths = scenes.map { s ->
                val headingLine = lineStarts.indexOfFirst { it == s.start }
                SceneLength(s.index, headings[s.index], pageOf.getOrElse(headingLine) { 0 }, eighths(sceneRows[s.index]))
            }

            return ScriptReport(
                pages = if (layout.pages.singleOrNull()?.isEmpty() == true) 0 else layout.pages.size,
                scenes = scenes.size,
                words = Fountain.wordCount(text),
                characters = characters,
                interior = interior,
                exterior = exterior,
                both = both,
                otherPlaces = scenes.size - interior - exterior - both,
                times = times,
                locations = locations,
                sections = sectionTitles.mapIndexed { n, (title, _) -> SectionStats(title, sectionFirstPage[n], eighths(sectionRows[n])) },
                sceneLengths = sceneLengths,
            )
        }

        /** Eighths of a page as schedules write them: "3/8", "1", "2 5/8". */
        fun eighthsText(eighths: Int): String {
            val whole = eighths / 8
            val part = eighths % 8
            return when {
                part == 0 -> whole.toString()
                whole == 0 -> "$part/8"
                else -> "$whole $part/8"
            }
        }

        private fun level(line: String) = line.trim().takeWhile { it == '#' }.length

        private fun wordsIn(line: String) = line.split(Regex("\\s+")).count { w -> w.any { it.isLetterOrDigit() } }
    }
}
