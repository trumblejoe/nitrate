package dev.nitrate.core.writing

/** Screenplay elements of the Fountain format (https://fountain.io), one per line. */
enum class Element {
    TITLE_PAGE, SCENE_HEADING, ACTION, CHARACTER, PARENTHETICAL, DIALOGUE, TRANSITION,
    CENTERED, LYRIC, SECTION, SYNOPSIS, NOTE, BONEYARD, PAGE_BREAK, BLANK,
}

/**
 * A line-based Fountain classifier: enough for highlighting, page estimates and element shortcuts.
 * Follows the spec's rules for forced elements (".", "!", "@", ">", "~") and the blank-line
 * context that decides scene headings, characters and transitions.
 */
object Fountain {
    private val SCENE = Regex("""^(INT|EXT|EST|INT\.?/EXT|I/E)[.\s]""", RegexOption.IGNORE_CASE)
    private val TITLE_KEY = Regex("""^[A-Za-z][A-Za-z ]*:""")

    fun classify(text: String): List<Element> {
        val lines = text.split('\n')
        val out = MutableList(lines.size) { Element.ACTION }
        var inBoneyard = false
        var inTitlePage = lines.firstOrNull()?.let { TITLE_KEY.containsMatchIn(it) } == true

        fun blank(i: Int) = i < 0 || i >= lines.size || lines[i].isBlank()

        for ((i, raw) in lines.withIndex()) {
            val line = raw.trim()
            if (inTitlePage) {
                if (line.isEmpty()) { inTitlePage = false; out[i] = Element.BLANK } else out[i] = Element.TITLE_PAGE
                continue
            }
            if (inBoneyard || line.startsWith("/*")) {
                out[i] = Element.BONEYARD
                inBoneyard = !line.contains("*/")
                continue
            }
            val previous = if (i > 0) out[i - 1] else Element.BLANK
            out[i] = when {
                line.isEmpty() -> Element.BLANK
                line.startsWith("[[") && line.endsWith("]]") -> Element.NOTE
                line.startsWith("===") -> Element.PAGE_BREAK
                line.startsWith("#") -> Element.SECTION
                line.startsWith("=") -> Element.SYNOPSIS
                line.startsWith("~") -> Element.LYRIC
                line.startsWith("!") -> Element.ACTION
                line.startsWith(">") && line.endsWith("<") -> Element.CENTERED
                line.startsWith(">") -> Element.TRANSITION
                line.startsWith(".") && !line.startsWith("..") -> Element.SCENE_HEADING
                line.startsWith("@") -> Element.CHARACTER
                // Inside a dialogue block until the next blank line.
                previous in DIALOGUE_BLOCK && line.startsWith("(") -> Element.PARENTHETICAL
                previous in DIALOGUE_BLOCK -> Element.DIALOGUE
                // A heading has a blank line either side (a forced one, ".", needs neither).
                blank(i - 1) && blank(i + 1) && SCENE.containsMatchIn(line) -> Element.SCENE_HEADING
                blank(i - 1) && blank(i + 1) && isUpper(line) && line.endsWith("TO:") -> Element.TRANSITION
                // "INT. HOUSE" with text right under it is action, not a name with dialogue.
                blank(i - 1) && !blank(i + 1) && isUpper(line.substringBefore('(')) && !SCENE.containsMatchIn(line) -> Element.CHARACTER
                else -> Element.ACTION
            }
        }
        return out
    }

    private val DIALOGUE_BLOCK = setOf(Element.CHARACTER, Element.PARENTHETICAL, Element.DIALOGUE)

    private fun isUpper(s: String) = s.any { it.isLetter() } && s.none { it.isLowerCase() }

    /** Characters per line by element on a standard screenplay page, for page estimates. */
    private fun width(e: Element) = when (e) {
        Element.DIALOGUE, Element.LYRIC -> 35
        Element.PARENTHETICAL -> 25
        else -> 61
    }

    /** Roughly 55 lines to a page in standard screenplay format. */
    fun estimatePages(text: String): Double {
        val lines = text.split('\n')
        val elements = classify(text)
        var count = 0
        for ((i, e) in elements.withIndex()) count += printedLines(e, lines[i])
        return count / 55.0
    }

    /** Lines one line of the script takes on the page, roughly (0 for what doesn't print). */
    internal fun printedLines(e: Element, line: String): Int = when (e) {
        Element.TITLE_PAGE, Element.NOTE, Element.BONEYARD, Element.SECTION, Element.SYNOPSIS -> 0
        Element.BLANK -> 1
        else -> maxOf(1, (dev.nitrate.core.writing.story.Outline.stripMarkers(line).trim().length + width(e) - 1) / width(e))
    }

    fun wordCount(text: String) = dev.nitrate.core.writing.story.Outline.stripMarkers(text).split(Regex("\\s+")).count { w -> w.any { it.isLetterOrDigit() } }

    /** A run of emphasis in a line: [start] to [end] (exclusive) with its marks, so editors can style it in place. */
    data class Emphasis(val start: Int, val end: Int, val mark: String) {
        val bold get() = mark == "**" || mark == "***"
        val italic get() = mark == "*" || mark == "***"
        val underline get() = mark == "_"
    }

    /** Fountain emphasis in one line (`*italic*`, `**bold**`, `***bold italic***`, `_underline_`), outer runs before the ones inside them. */
    fun emphasis(line: String): List<Emphasis> {
        val out = mutableListOf<Emphasis>()
        fun scan(from: Int, to: Int) {
            var k = from
            while (k < to) {
                val c = line[k]
                if (c == '\\') {
                    k += 2
                    continue
                }
                if (c == '*' || c == '_') {
                    val mark = markAt(line, k)
                    val close = closeOf(line, k + mark.length, mark, to)
                    if (close >= 0) {
                        out += Emphasis(k, close + mark.length, mark)
                        scan(k + mark.length, close)
                        k = close + mark.length
                        continue
                    }
                }
                k++
            }
        }
        scan(0, line.length)
        return out
    }

    private fun runLength(s: String, at: Int, limit: Int): Int {
        var n = 0
        while (at + n < limit && s[at + n] == s[at]) n++
        return n
    }

    /** The emphasis mark that starts at [at]: "_", or one to three stars. */
    internal fun markAt(s: String, at: Int): String = if (s[at] == '_') "_" else "*".repeat(minOf(3, runLength(s, at, s.length)))

    /**
     * Where [mark], opened just before [from], closes before [limit], or -1: the mark has to touch
     * text on both sides ("5 * 3 * 2" isn't emphasis), and runs opened inside it close first.
     */
    internal fun closeOf(s: String, from: Int, mark: String, limit: Int = s.length): Int {
        if (from >= limit || s[from].isWhitespace()) return -1
        var j = from
        while (j < limit) {
            val c = s[j]
            when {
                c == '\\' -> j += 2
                c == mark[0] && j > from && !s[j - 1].isWhitespace() && runLength(s, j, limit) >= mark.length -> return j
                c == '*' || c == '_' -> {
                    val inner = markAt(s, j)
                    val close = closeOf(s, j + inner.length, inner, limit)
                    j = if (close >= 0) close + inner.length else j + runLength(s, j, limit)
                }
                else -> j++
            }
        }
        return -1
    }

    /** A scene number written at the end of a heading ("INT. HOUSE - DAY #12A#"). */
    internal val SCENE_NUMBER = Regex("""\s*#([^#\s]+)#\s*$""")

    /** Rewrites one line as [element], for the element shortcuts. */
    fun convertLine(line: String, element: Element): String {
        val bare = line.trim().removePrefix(".").removePrefix("!").removePrefix("@").removePrefix(">")
            .removeSurrounding("(", ")").trim()
        return when (element) {
            Element.SCENE_HEADING -> if (SCENE.containsMatchIn(bare)) bare.uppercase() else ".${bare.uppercase()}"
            Element.CHARACTER -> bare.uppercase()
            Element.PARENTHETICAL -> "($bare)"
            Element.TRANSITION -> bare.uppercase().let { if (it.endsWith("TO:")) it else ">$it" }
            Element.ACTION -> if (isUpper(bare)) "!$bare" else bare
            else -> bare
        }
    }
}
