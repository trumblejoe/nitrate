package dev.nitrate.core.writing

/**
 * The script laid out as a screenplay page for the editors: names, parentheticals and dialogue
 * indented and dialogue wrapped to its narrower column, transitions at the right. Only how it's
 * shown: spaces and line breaks put into [shown], never into the script, with every place in the
 * script mapped to its place here and back, so the cursor and selections stay exact.
 *
 * Works in characters (the editors use a fixed-width font). [columns] is how many fit across; a
 * narrow screen gets the same page in proportion, and none (0, not measured yet) no indents.
 */
class ScriptPage(text: String, elements: List<Element>, columns: Int) {
    val shown: String
    /** Where each character of the script (and its end) is in [shown]; only ever goes up. */
    private val at = IntArray(text.length + 1)

    init {
        val out = StringBuilder(text.length + text.length / 2)
        val page = minOf(columns, PAGE)
        var start = 0
        var i = 0
        while (true) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val length = end - start
            val (indent, width) = if (page < NARROWEST || length == 0) NONE else column(elements.getOrNull(i), length, page)
            out.append(" ".repeat(indent))
            var used = 0
            for (c in start until end) {
                // A word that wouldn't fit goes to the next line, unless it starts this one.
                if (width > 0 && used > 0 && text[c] != ' ' && text[c - 1] == ' ' && used + wordLength(text, c, end) > width) {
                    out.append('\n').append(" ".repeat(indent))
                    used = 0
                }
                at[c] = out.length
                out.append(text[c])
                used++
            }
            at[end] = out.length
            if (end == text.length) break
            out.append('\n')
            start = end + 1
            i++
        }
        shown = out.toString()
    }

    fun toShown(offset: Int): Int = at[offset.coerceIn(0, at.size - 1)]

    /** The end of a run ending at [offset] (exclusive): right after its last character, not into the next line's indent. */
    fun endShown(offset: Int): Int = if (offset <= 0) 0 else toShown(offset - 1) + 1

    /** The place in the script at [offset] here; in an indent, the character after it. */
    fun toScript(offset: Int): Int {
        var low = 0
        var high = at.size - 1
        while (low < high) {
            val mid = (low + high) / 2
            if (at[mid] >= offset) high = mid else low = mid + 1
        }
        return low
    }

    companion object {
        /** A screenplay page's width, in characters (Courier 12: six inches of action). */
        const val PAGE = 60
        private const val NARROWEST = 24
        private val NONE = 0 to 0

        private fun wordLength(text: String, from: Int, end: Int): Int {
            var c = from
            while (c < end && text[c] != ' ') c++
            return c - from
        }

        /** An element's indent and the width it wraps to (0: the page's own). */
        private fun column(e: Element?, length: Int, page: Int): Pair<Int, Int> = when (e) {
            Element.DIALOGUE, Element.LYRIC -> page * 10 / PAGE to page * 35 / PAGE
            Element.PARENTHETICAL -> page * 15 / PAGE to page * 25 / PAGE
            Element.CHARACTER -> (page * 20 / PAGE).coerceAtMost((page - length).coerceAtLeast(0)) to 0
            Element.TRANSITION -> (page - length).coerceAtLeast(0) to 0
            Element.CENTERED -> ((page - length) / 2).coerceAtLeast(0) to 0
            else -> NONE
        }
    }
}
