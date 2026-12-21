package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Outline
import kotlin.math.abs
import kotlin.math.round

/**
 * A Fountain script as a screenplay PDF in the industry's standard layout: US Letter, Courier
 * 12 pt (ten characters to the inch, six lines to the inch), 1.5" left and 1" right margins,
 * 54 lines to a page, numbered from page 2 ("2." top right), and a title page from the Fountain
 * title page.
 *
 * Elements sit where screenplay software puts them (action 1.5", dialogue 2.5", parentheticals
 * 3.1", character names 3.7", transitions to the right margin), with Fountain's emphasis
 * (`*italic*`, `**bold**`, `***both***`, `_underline_`), dual dialogue (`^` after the second
 * name) side by side, scene numbers (`#12A#` at the end of a heading) in both margins and page
 * breaks (`===`). Notes, sections, synopses and boneyard are left out, as Fountain asks.
 *
 * Pages break the way readers expect: a scene heading never ends a page, action splits only with
 * two lines either side, and a speech split across pages says "(MORE)" and starts again under the
 * name with "(CONT'D)".
 *
 * Uses the PDF standard Courier fonts when the text is all WinAnsi (Latin letters, accents and
 * typographic punctuation). Text with other letters (Greek, Cyrillic, more of Latin) embeds the
 * font given in [Options.font] (the apps give Noto Sans Mono, which has Courier's widths), only the
 * glyphs used; letters that font hasn't got print as "?".
 *
 * [Options] chooses A4 paper (57 lines a page) instead of US Letter, numbers every scene, adds
 * "(CONT'D)" when a character speaks again after action in the same scene, and marks a revision.
 */
object ScreenplayPdf {
    const val LINES_PER_PAGE = 54

    /** The paper a PDF is laid out for. */
    @kotlinx.serialization.Serializable
    enum class Paper(internal val width: Double, internal val height: Double, internal val lines: Int) {
        LETTER(612.0, 792.0, LINES_PER_PAGE),
        A4(595.28, 841.89, 57),
    }

    /**
     * How a PDF is printed: [paper]; [sceneNumbers] numbers every scene in both margins (a
     * heading's own `#12A#` wins); [continueds] adds "(CONT'D)" after a name that speaks again
     * after action in the same scene; [revision] marks a revision's changes, on every page or,
     * with [revisedPagesOnly], on only the pages with changes; [font] is a TrueType font with
     * Courier's widths, embedded when the text needs letters outside WinAnsi.
     */
    data class Options(
        val paper: Paper = Paper.LETTER,
        val sceneNumbers: Boolean = false,
        val continueds: Boolean = false,
        val revision: Revision? = null,
        val revisedPagesOnly: Boolean = false,
        val font: ByteArray? = null,
    ) {
        override fun equals(other: Any?) = other is Options && paper == other.paper && sceneNumbers == other.sceneNumbers &&
            continueds == other.continueds && revision == other.revision && revisedPagesOnly == other.revisedPagesOnly && font === other.font
        override fun hashCode() = listOf(paper, sceneNumbers, continueds, revision, revisedPagesOnly).hashCode()
    }

    private const val INCH = 72.0
    private const val CHAR_W = 7.2
    private const val LINE_H = 12.0
    private const val TOP = 72.0
    private const val FONT_SIZE = 12

    private const val LEFT = 1.5 * INCH
    private const val RIGHT = 7.5 * INCH
    private const val ACTION_CHARS = 60
    /** Where revision asterisks go: in the right margin, after a scene number's room. */
    private fun revisionMarkX(paper: Paper) = minOf(8.0 * INCH, paper.width - 0.32 * INCH)

    /** A run of text in one style. */
    internal data class Run(val text: String, val bold: Boolean = false, val italic: Boolean = false, val underline: Boolean = false)

    /** Text placed on a line, [x] in points from the page's left edge. */
    internal data class Piece(val x: Double, val runs: List<Run>) {
        val text get() = runs.joinToString("") { it.text }
    }

    internal enum class Role { PLAIN, NAME, PARENTHETICAL, SPEECH }

    /**
     * One line of a page: nothing (blank), or the pieces on it (two columns for dual dialogue).
     * [lines] are the script lines it prints (0-based, as in the Fountain text).
     */
    internal data class Row(val pieces: List<Piece>, val role: Role = Role.PLAIN, val lines: List<Int> = emptyList()) {
        val text get() = pieces.joinToString("    ") { it.text }
    }

    private val BLANK_ROW = Row(emptyList())

    internal data class Layout(val titlePage: List<Row>?, val pages: List<List<Row>>)

    /** Whether [fountain] has letters the standard Courier fonts can't print (so a font is embedded when one is given). */
    fun needsFont(fountain: String): Boolean {
        var i = 0
        while (i < fountain.length) {
            val c = fountain[i++]
            if (c.code >= 0x80 && c.code !in 0xA0..0xFF && c !in WIN_ANSI_HIGH) return true
        }
        return false
    }

    /**
     * A revision to mark: [label] at the top of every page ("Blue Revision (12/21/26)") and an
     * asterisk in the right margin beside every printed line from [changedLines] (0-based lines of
     * the Fountain text); [color] (RGB) is the revision's colour, for Final Draft's revision set.
     */
    data class Revision(val label: String, val changedLines: Set<Int>, val color: Int = 0x0000FF)

    /** The script as a PDF file, printed as [options] say. */
    fun export(fountain: String, options: Options = Options()): ByteArray {
        val layout = layout(fountain, options)
        var pages: List<Pair<Int, List<Row>>> = layout.pages.mapIndexed { n, rows -> n + 1 to rows }
        val revision = options.revision
        if (revision != null && options.revisedPagesOnly) {
            pages = pages.filter { (_, rows) -> rows.any { row -> row.pieces.isNotEmpty() && row.lines.any { it in revision.changedLines } } }
        }
        val all = (if (layout.titlePage != null && !(revision != null && options.revisedPagesOnly)) listOf(0 to layout.titlePage) else emptyList()) + pages
        val font = options.font?.takeIf { needsFont(fountain) }?.let { runCatching { TrueType(it) }.getOrNull() }
        return write(all, Scripts.titleOf(fountain).orEmpty(), options.paper, revision, font)
    }

    /**
     * The page (1 for the first page after the title page) each line of [fountain] prints on, or 0
     * for lines that don't print (the title page, notes, blank lines).
     */
    fun pagesOf(fountain: String): IntArray = pagesOf(layout(fountain), fountain.count { it == '\n' } + 1)

    internal fun pagesOf(layout: Layout, lineCount: Int): IntArray {
        val out = IntArray(lineCount)
        for ((p, rows) in layout.pages.withIndex()) for (row in rows) for (l in row.lines) if (l in out.indices && out[l] == 0) out[l] = p + 1
        return out
    }

    // ---- Reading the script into blocks --------------------------------------------------------

    private enum class Kind { BLANK, PAGE_BREAK, FIXED, ACTION, DIALOGUE }

    private val CONTINUED = Regex("""\(\s*CONT[’']?D\s*\)""", RegexOption.IGNORE_CASE)
    private const val CONTD = " (CONT'D)" // English on purpose: screenplay page convention

    /** A speech: the name line and what follows it, kept as source so dual dialogue can re-lay it narrower. */
    private data class Speech(val name: String, val lines: List<Pair<Element, String>>, val nameLine: Int = -1, val lineNumbers: List<Int> = emptyList())

    private class Block(
        val kind: Kind,
        val rows: List<Row> = emptyList(),
        val keepWithNext: Boolean = false,
        /** For a single speech: the name and where it sits, for "(MORE)" and "(CONT'D)". */
        val speech: Speech? = null,
        val nameX: Double = 0.0,
    )

    private class Geometry(val nameX: Double, val parenX: Double, val parenChars: Int, val speechX: Double, val speechChars: Int)

    private val SINGLE = Geometry(3.7 * INCH, 3.1 * INCH, 26, 2.5 * INCH, 35)
    private val DUAL_LEFT = Geometry(2.5 * INCH, 2.0 * INCH, 22, 1.5 * INCH, 28)
    private val DUAL_RIGHT = Geometry(5.6 * INCH, 5.1 * INCH, 22, 4.6 * INCH, 28)

    private val INLINE_NOTE = Regex("""\[\[.*?]]""")
    private val INLINE_BONEYARD = Regex("""/\*.*?\*/""")

    internal fun layout(fountain: String, options: Options = Options()): Layout {
        val text = Outline.stripMarkers(fountain).replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")
        val lines = text.split('\n')
        val elements = Fountain.classify(text)
        var i = 0
        val titleLines = mutableListOf<String>()
        while (i < lines.size && elements[i] == Element.TITLE_PAGE) titleLines += lines[i++]
        val blocks = blocks(lines, elements, i, options)
        val perPage = options.paper.lines
        return Layout(titleLines.takeIf { it.isNotEmpty() }?.let { titlePage(it, perPage) }, paginate(blocks, perPage))
    }

    private fun clean(line: String) = INLINE_BONEYARD.replace(INLINE_NOTE.replace(line, ""), "")

    private fun blocks(lines: List<String>, elements: List<Element>, from: Int, options: Options): List<Block> {
        val out = mutableListOf<Block>()
        var afterLeftOut = false
        var sceneCount = 0
        // For "(CONT'D)": who spoke last in this scene, and whether action has come since.
        var lastSpeaker: String? = null
        var actionSince = false
        var i = from
        fun lastIsBlank() = out.lastOrNull()?.kind == Kind.BLANK
        while (i < lines.size) {
            val e = elements[i]
            val line = clean(lines[i])
            when (e) {
                Element.BLANK, Element.TITLE_PAGE -> {
                    // A blank line left behind by a note or section that isn't printed is dropped.
                    if (!(afterLeftOut && lastIsBlank())) out += Block(Kind.BLANK)
                    i++
                }
                Element.NOTE, Element.BONEYARD, Element.SECTION, Element.SYNOPSIS -> {
                    afterLeftOut = true
                    i++
                }
                Element.PAGE_BREAK -> {
                    out += Block(Kind.PAGE_BREAK)
                    i++
                }
                Element.SCENE_HEADING -> {
                    afterLeftOut = false
                    lastSpeaker = null
                    actionSince = false
                    sceneCount++
                    var heading = line.trim()
                    if (heading.startsWith(".") && !heading.startsWith("..")) heading = heading.substring(1).trimStart()
                    val own = Fountain.SCENE_NUMBER.find(heading)?.groupValues?.get(1)
                    if (own != null) heading = Fountain.SCENE_NUMBER.replace(heading, "").trimEnd()
                    val number = own ?: sceneCount.toString().takeIf { options.sceneNumbers }
                    val wrapped = wrap(emphasis(heading), ACTION_CHARS)
                    val rows = wrapped.mapIndexed { n, chars ->
                        val pieces = mutableListOf(Piece(LEFT, runs(chars)))
                        if (n == 0 && number != null) {
                            pieces.add(0, Piece(1.25 * INCH - number.length * CHAR_W, listOf(Run(number))))
                            pieces += Piece(7.6 * INCH, listOf(Run(number)))
                        }
                        Row(pieces, lines = listOf(i))
                    }
                    out += Block(Kind.FIXED, rows, keepWithNext = true)
                    i++
                }
                Element.ACTION, Element.CENTERED, Element.LYRIC -> {
                    afterLeftOut = false
                    val rows = mutableListOf<Row>()
                    if (lastSpeaker != null) actionSince = true
                    while (i < lines.size && elements[i] in setOf(Element.ACTION, Element.CENTERED, Element.LYRIC)) {
                        rows += prose(elements[i], clean(lines[i])).map { if (it.pieces.isEmpty()) it else it.copy(lines = listOf(i)) }
                        i++
                    }
                    out += Block(Kind.ACTION, rows)
                }
                Element.TRANSITION -> {
                    afterLeftOut = false
                    var t = line.trim()
                    if (t.startsWith(">")) t = t.substring(1).trimStart()
                    val at = i
                    out += Block(Kind.FIXED, wrap(emphasis(t), ACTION_CHARS).map { Row(listOf(Piece(RIGHT - it.size * CHAR_W, runs(it))), lines = listOf(at)) })
                    i++
                }
                Element.CHARACTER -> {
                    afterLeftOut = false
                    var name = line.trim()
                    if (name.startsWith("@")) name = name.substring(1).trimStart()
                    val dual = name.endsWith("^")
                    if (dual) name = name.dropLast(1).trimEnd()
                    val speaker = name.substringBefore('(').trim().uppercase()
                    if (options.continueds && !dual && speaker == lastSpeaker && actionSince && !CONTINUED.containsMatchIn(name)) name += CONTD
                    lastSpeaker = if (dual) null else speaker
                    actionSince = false
                    val nameLine = i
                    i++
                    val speech = mutableListOf<Pair<Element, String>>()
                    val numbers = mutableListOf<Int>()
                    while (i < lines.size && elements[i] in setOf(Element.PARENTHETICAL, Element.DIALOGUE)) {
                        speech += elements[i] to clean(lines[i]).trim()
                        numbers += i
                        i++
                    }
                    val s = Speech(name, speech, nameLine, numbers)
                    // The second speaker of dual dialogue joins the speech before it, side by side.
                    val previousIndex = out.indexOfLast { it.kind != Kind.BLANK }
                    val previous = out.getOrNull(previousIndex)
                    if (dual && previous?.kind == Kind.DIALOGUE && previous.speech != null && out.size - previousIndex <= 2) {
                        while (out.size > previousIndex) out.removeAt(out.lastIndex)
                        val left = speechRows(previous.speech, DUAL_LEFT)
                        val right = speechRows(s, DUAL_RIGHT)
                        val rows = (0 until maxOf(left.size, right.size)).map { n ->
                            Row((left.getOrNull(n)?.pieces ?: emptyList()) + (right.getOrNull(n)?.pieces ?: emptyList()), Role.SPEECH, (left.getOrNull(n)?.lines.orEmpty() + right.getOrNull(n)?.lines.orEmpty()))
                        }
                        out += Block(Kind.FIXED, rows)
                    } else {
                        out += Block(Kind.DIALOGUE, speechRows(s, SINGLE), speech = s, nameX = SINGLE.nameX)
                    }
                }
                // Parentheticals and dialogue are read with their name above; one alone prints as action.
                Element.PARENTHETICAL, Element.DIALOGUE -> {
                    afterLeftOut = false
                    val at = i
                    out += Block(Kind.ACTION, prose(Element.ACTION, line).map { if (it.pieces.isEmpty()) it else it.copy(lines = listOf(at)) })
                    i++
                }
            }
        }
        return out
    }

    /** Action, centered text and lyrics. */
    private fun prose(e: Element, raw: String): List<Row> {
        val trimmed = raw.trimEnd()
        return when (e) {
            Element.CENTERED -> {
                val t = trimmed.trim().removePrefix(">").removeSuffix("<").trim()
                wrap(emphasis(t), ACTION_CHARS).map { Row(listOf(Piece((LEFT + RIGHT) / 2 - it.size * CHAR_W / 2, runs(it)))) }
            }
            Element.LYRIC -> {
                val t = trimmed.trim().removePrefix("~").trim()
                wrap(emphasis(t, italic = true), SINGLE.speechChars).map { Row(listOf(Piece(SINGLE.speechX, runs(it)))) }
            }
            else -> {
                val t = if (trimmed.trimStart().startsWith("!")) trimmed.trimStart().substring(1) else trimmed
                if (t.isBlank()) listOf(BLANK_ROW) else wrap(emphasis(t), ACTION_CHARS).map { Row(listOf(Piece(LEFT, runs(it)))) }
            }
        }
    }

    private fun speechRows(s: Speech, g: Geometry): List<Row> {
        val rows = mutableListOf(Row(listOf(Piece(g.nameX, runs(emphasis(s.name)))), Role.NAME, listOfNotNull(s.nameLine.takeIf { it >= 0 })))
        for ((k, pair) in s.lines.withIndex()) {
            val (e, line) = pair
            val source = listOfNotNull(s.lineNumbers.getOrNull(k))
            if (e == Element.PARENTHETICAL) {
                // Wrapped parentheticals line up after the opening bracket.
                wrap(emphasis(line), g.parenChars).forEachIndexed { n, chars ->
                    val x = if (n == 0) g.parenX else g.parenX + CHAR_W
                    rows += Row(listOf(Piece(x, runs(chars))), Role.PARENTHETICAL, source)
                }
            } else {
                wrap(emphasis(line), g.speechChars).forEach { rows += Row(listOf(Piece(g.speechX, runs(it))), Role.SPEECH, source) }
            }
        }
        return rows
    }

    // ---- Pages ---------------------------------------------------------------------------------

    private fun minStart(b: Block) = when (b.kind) {
        Kind.ACTION -> minOf(2, b.rows.size)
        Kind.DIALOGUE -> minOf(3, b.rows.size)
        else -> b.rows.size
    }

    private fun paginate(blocks: List<Block>, perPage: Int): List<List<Row>> {
        val pages = mutableListOf<List<Row>>()
        var page = mutableListOf<Row>()
        fun turn() {
            while (page.lastOrNull()?.pieces?.isEmpty() == true) page.removeAt(page.lastIndex)
            pages += page
            page = mutableListOf()
        }
        fun room() = perPage - page.size

        for ((index, block) in blocks.withIndex()) {
            when (block.kind) {
                Kind.PAGE_BREAK -> if (page.isNotEmpty()) turn()
                Kind.BLANK -> if (page.isNotEmpty() && room() > 0) page += BLANK_ROW
                else -> {
                    // What has to come along with it: a scene heading takes the start of what follows.
                    var needed = block.rows.size
                    if (block.keepWithNext) {
                        var j = index + 1
                        var blanks = 0
                        while (j < blocks.size && blocks[j].kind == Kind.BLANK) { blanks++; j++ }
                        val next = blocks.getOrNull(j)
                        if (next != null && next.kind != Kind.PAGE_BREAK) needed += minOf(blanks, 1) + minStart(next)
                    }
                    if (needed <= room()) {
                        page += block.rows
                        continue
                    }
                    // A heading that can't bring the start of what follows goes to the next page with it.
                    if (block.keepWithNext && page.isNotEmpty()) turn()
                    var rest = block.rows
                    val speech = block.speech
                    while (rest.isNotEmpty()) {
                        if (rest.size <= room()) {
                            page += rest
                            break
                        }
                        val split = when (block.kind) {
                            Kind.ACTION -> splitAction(rest.size, room())
                            Kind.DIALOGUE -> splitSpeech(rest, room())
                            else -> 0
                        }
                        if (split > 0) {
                            page += rest.subList(0, split)
                            if (block.kind == Kind.DIALOGUE && speech != null) {
                                page += Row(listOf(Piece(block.nameX, listOf(Run("(MORE)")))), Role.PARENTHETICAL) // English on purpose: screenplay page convention
                                turn()
                                val name = if (CONTINUED.containsMatchIn(speech.name)) speech.name else speech.name + CONTD
                                val again = Row(listOf(Piece(block.nameX, runs(emphasis(name)))), Role.NAME)
                                rest = listOf(again) + rest.subList(split, rest.size)
                            } else {
                                turn()
                                rest = rest.subList(split, rest.size)
                            }
                        } else if (page.isEmpty()) {
                            // Longer than a whole page: it breaks where the page ends.
                            page += rest.subList(0, perPage)
                            rest = rest.subList(perPage, rest.size)
                            turn()
                        } else {
                            turn()
                        }
                    }
                }
            }
        }
        if (page.isNotEmpty()) turn()
        if (pages.isEmpty()) pages += emptyList<Row>()
        return pages
    }

    /** How many lines of action stay on this page: two or more either side, else none. */
    private fun splitAction(size: Int, room: Int): Int {
        var k = minOf(room, size - 2)
        if (k < 2) k = 0
        return k
    }

    /** How many lines of a speech stay on this page (one more is "(MORE)"): the name and two more, never ending on a parenthetical. */
    private fun splitSpeech(rows: List<Row>, room: Int): Int {
        var k = minOf(room - 1, rows.size - 1)
        while (k > 0 && rows[k - 1].role != Role.SPEECH) k--
        return if (k >= 3) k else 0
    }

    // ---- Title page ----------------------------------------------------------------------------

    private val TITLE_KEY = Regex("""^\s*([A-Za-z][A-Za-z ]*):\s*(.*)$""")

    internal fun titleFields(lines: List<String>): Map<String, List<String>> {
        val fields = linkedMapOf<String, MutableList<String>>()
        var key: String? = null
        for (raw in lines) {
            val m = TITLE_KEY.find(raw)
            if (m != null && !raw.startsWith("   ") && !raw.startsWith("\t")) {
                key = m.groupValues[1].trim().lowercase()
                val list = fields.getOrPut(key) { mutableListOf() }
                m.groupValues[2].trim().takeIf { it.isNotEmpty() }?.let { list += it }
            } else if (key != null && raw.isNotBlank()) {
                fields.getValue(key) += raw.trim()
            }
        }
        return fields
    }

    private fun titlePage(lines: List<String>, perPage: Int): List<Row> {
        val f = titleFields(lines.map { it.replace("\t", "    ") })
        fun get(vararg keys: String) = keys.firstNotNullOfOrNull { k -> f[k]?.takeIf { it.isNotEmpty() } } ?: emptyList()
        val rows = MutableList(perPage) { mutableListOf<Piece>() }
        fun centered(line: String) = wrap(emphasis(line), ACTION_CHARS).map { Piece((LEFT + RIGHT) / 2 - it.size * CHAR_W / 2, runs(it)) }

        var at = 18
        val middle = listOf(get("title"), get("credit"), get("author", "authors"), get("source"))
        for ((n, group) in middle.withIndex()) {
            if (group.isEmpty()) continue
            if (n > 0 && at > 18) at++
            for (line in group) for (piece in centered(line)) if (at < perPage) rows[at++] += piece
            if (n == 0) at++
        }

        // Contact and copyright sit at the bottom left, the draft date and notes at the bottom right.
        fun bottom(values: List<String>, place: (List<Char>) -> Piece) {
            val wrapped = values.flatMap { wrap(emphasis(it), 30) }
            var row = perPage - wrapped.size
            for (w in wrapped) if (row in rows.indices) rows[row++] += place(w.map { it.c })
        }
        val left = get("contact") + get("copyright")
        val right = get("draft date", "date") + get("notes") + get("revision")
        bottom(left) { Piece(LEFT, listOf(Run(it.joinToString("")))) }
        bottom(right) { Piece(RIGHT - it.size * CHAR_W, listOf(Run(it.joinToString("")))) }
        return rows.map { if (it.isEmpty()) BLANK_ROW else Row(it.sortedBy { p -> p.x }) }
    }

    // ---- Emphasis and wrapping -----------------------------------------------------------------

    internal data class StyledChar(val c: Char, val bold: Boolean, val italic: Boolean, val underline: Boolean)

    /** Fountain emphasis: `*italic*`, `**bold**`, `***bold italic***`, `_underline_`, `\*` for a plain star. */
    internal fun emphasis(s: String, bold: Boolean = false, italic: Boolean = false, underline: Boolean = false): List<StyledChar> {
        val out = ArrayList<StyledChar>(s.length)
        var k = 0
        while (k < s.length) {
            val c = s[k]
            if (c == '\\' && k + 1 < s.length && s[k + 1] in "*_\\") {
                out += StyledChar(s[k + 1], bold, italic, underline)
                k += 2
                continue
            }
            if (c == '*' || c == '_') {
                val mark = Fountain.markAt(s, k)
                val close = Fountain.closeOf(s, k + mark.length, mark)
                if (close >= 0) {
                    val inner = s.substring(k + mark.length, close)
                    out += emphasis(
                        inner,
                        bold = bold || mark == "**" || mark == "***",
                        italic = italic || mark == "*" || mark == "***",
                        underline = underline || mark == "_",
                    )
                    k = close + mark.length
                    continue
                }
            }
            out += StyledChar(c, bold, italic, underline)
            k++
        }
        return out
    }

    /** Word wrap at [width] characters; a word longer than the line is cut. */
    internal fun wrap(chars: List<StyledChar>, width: Int): List<List<StyledChar>> {
        if (chars.isEmpty()) return listOf(emptyList())
        val lines = mutableListOf<List<StyledChar>>()
        var start = 0
        while (start < chars.size) {
            if (chars.size - start <= width) {
                lines += chars.subList(start, chars.size)
                break
            }
            var cut = -1
            for (k in start + width downTo start + 1) if (chars[k].c == ' ') { cut = k; break }
            if (cut <= start) {
                lines += chars.subList(start, start + width)
                start += width
            } else {
                lines += chars.subList(start, cut).dropLastWhile { it.c == ' ' }
                start = cut
                while (start < chars.size && chars[start].c == ' ') start++
            }
        }
        return lines
    }

    private fun runs(chars: List<StyledChar>): List<Run> {
        val out = mutableListOf<Run>()
        val sb = StringBuilder()
        var style: StyledChar? = null
        for (ch in chars) {
            if (style != null && (ch.bold != style.bold || ch.italic != style.italic || ch.underline != style.underline)) {
                out += Run(sb.toString(), style.bold, style.italic, style.underline)
                sb.clear()
            }
            style = ch
            sb.append(ch.c)
        }
        if (style != null && sb.isNotEmpty()) out += Run(sb.toString(), style.bold, style.italic, style.underline)
        return out
    }

    // ---- The PDF file --------------------------------------------------------------------------

    /** The embedded font while writing: the glyph each code point printed uses. */
    private class Embedded(val font: TrueType) {
        val used = linkedMapOf<Int, Int>()
        private val question = font.glyph('?'.code)
        fun glyph(cp: Int): Int = used.getOrPut(cp) { font.glyph(cp).takeIf { it != 0 } ?: question }
    }

    /** Writes [pages] (page number to rows; 0 is the title page). */
    private fun write(pages: List<Pair<Int, List<Row>>>, title: String, paper: Paper, revision: Revision?, font: TrueType?): ByteArray {
        val embedded = font?.let(::Embedded)
        val out = StringBuilder()
        val offsets = mutableListOf<Int>()
        fun obj(body: String) {
            offsets += out.length
            out.append(offsets.size).append(" 0 obj\n").append(body).append("\nendobj\n")
        }
        out.append("%PDF-1.4\n")
        val pageIds = pages.indices.map { 8 + it * 2 }
        val fontId = 8 + pages.size * 2
        obj("<< /Type /Catalog /Pages 2 0 R >>")
        obj("<< /Type /Pages /Kids [${pageIds.joinToString(" ") { "$it 0 R" }}] /Count ${pages.size} >>")
        for (name in listOf("Courier", "Courier-Bold", "Courier-Oblique", "Courier-BoldOblique")) {
            obj("<< /Type /Font /Subtype /Type1 /BaseFont /$name /Encoding /WinAnsiEncoding >>")
        }
        obj("<< /Title ${utf16(title)} /Creator (Nitrate) >>")
        val fonts = if (embedded != null) "/F1 3 0 R /F2 4 0 R /F3 5 0 R /F4 6 0 R /F5 $fontId 0 R" else "/F1 3 0 R /F2 4 0 R /F3 5 0 R /F4 6 0 R"
        val markX = revisionMarkX(paper)
        for ((n, page) in pages.withIndex()) {
            val (number, rows) = page
            val content = StringBuilder()
            for ((line, row) in rows.withIndex()) {
                val baseline = paper.height - TOP - line * LINE_H - 9
                for (piece in row.pieces) drawPiece(content, piece, baseline, embedded)
                // A changed line: an asterisk in the right margin, past the scene numbers.
                if (revision != null && number > 0 && row.pieces.isNotEmpty() && row.lines.any { it in revision.changedLines }) {
                    drawPiece(content, Piece(markX, listOf(Run("*"))), baseline, embedded)
                }
            }
            val header = paper.height - 0.5 * INCH - 9
            val label = if (number > 1) "$number." else ""
            if (label.isNotEmpty()) drawPiece(content, Piece(RIGHT - label.length * CHAR_W, listOf(Run(label))), header, embedded)
            if (revision != null && number > 0) {
                // The revision at the top of every page, to the left of the page number.
                val text = revision.label
                val end = RIGHT - (if (label.isEmpty()) 0.0 else (label.length + 3) * CHAR_W)
                drawPiece(content, Piece(end - text.length * CHAR_W, listOf(Run(text))), header, embedded)
            }
            obj("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${num(paper.width)} ${num(paper.height)}] /Resources << /Font << $fonts >> >> /Contents ${pageIds[n] + 1} 0 R >>")
            obj("<< /Length ${content.length} >>\nstream\n$content\nendstream")
        }
        if (embedded != null) writeFont(embedded, ::obj, fontId)
        val xref = out.length
        out.append("xref\n0 ").append(offsets.size + 1).append("\n0000000000 65535 f \n")
        for (o in offsets) out.append(o.toString().padStart(10, '0')).append(" 00000 n \n")
        out.append("trailer\n<< /Size ${offsets.size + 1} /Root 1 0 R /Info 7 0 R >>\n")
        out.append("startxref\n").append(xref).append("\n%%EOF\n")
        return out.toString().encodeToByteArray()
    }

    /**
     * The embedded font as five objects from [id]: a Type 0 font over a TrueType CID font whose
     * character ids are glyph ids, its descriptor, the subset font file (hex, so the file stays
     * ASCII) and the map back to Unicode, so text can be copied and searched.
     */
    private fun writeFont(e: Embedded, obj: (String) -> Unit, id: Int) {
        val f = e.font
        val scale = 1000.0 / f.unitsPerEm
        fun em(v: Int) = num(v * scale)
        val name = "NTRATE+NotoSansMono" // English on purpose: the PDF's font name
        obj("<< /Type /Font /Subtype /Type0 /BaseFont /$name /Encoding /Identity-H /DescendantFonts [${id + 1} 0 R] /ToUnicode ${id + 4} 0 R >>")
        obj("<< /Type /Font /Subtype /CIDFontType2 /BaseFont /$name /CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >> /FontDescriptor ${id + 2} 0 R /DW 600 /CIDToGIDMap /Identity >>")
        obj(
            "<< /Type /FontDescriptor /FontName /$name /Flags 33 /FontBBox [${f.bbox.joinToString(" ") { em(it) }}] /ItalicAngle 0 " +
                "/Ascent ${em(f.ascent)} /Descent ${em(f.descent)} /CapHeight ${em(f.capHeight)} /StemV 80 /FontFile2 ${id + 3} 0 R >>",
        )
        val file = f.subset(e.used.values.toSet())
        val hex = StringBuilder(file.size * 2 + file.size / 32 + 2)
        for ((k, b) in file.withIndex()) {
            val v = b.toInt() and 0xff
            hex.append(HEX[v shr 4]).append(HEX[v and 15])
            if (k % 64 == 63) hex.append('\n')
        }
        hex.append('>')
        obj("<< /Length ${hex.length} /Length1 ${file.size} /Filter /ASCIIHexDecode >>\nstream\n$hex\nendstream")
        val cmap = StringBuilder()
        cmap.append("/CIDInit /ProcSet findresource begin\n12 dict begin\nbegincmap\n")
        cmap.append("/CIDSystemInfo << /Registry (Adobe) /Ordering (UCS) /Supplement 0 >> def\n/CMapName /Adobe-Identity-UCS def\n/CMapType 2 def\n")
        cmap.append("1 begincodespacerange\n<0000> <FFFF>\nendcodespacerange\n")
        val pairs = e.used.entries.filter { it.value != 0 }.distinctBy { it.value }
        for (chunk in pairs.chunked(100)) {
            cmap.append(chunk.size).append(" beginbfchar\n")
            for ((cp, g) in chunk) cmap.append('<').append(hex4(g)).append("> <").append(utf16Hex(cp)).append(">\n")
            cmap.append("endbfchar\n")
        }
        cmap.append("endcmap\nCMapName currentdict /CMap defineresource pop\nend\nend")
        obj("<< /Length ${cmap.length} >>\nstream\n$cmap\nendstream")
    }

    private const val HEX = "0123456789ABCDEF"
    private fun hex4(v: Int) = buildString { for (shift in intArrayOf(12, 8, 4, 0)) append(HEX[(v shr shift) and 15]) }
    private fun utf16Hex(cp: Int): String =
        if (cp < 0x10000) hex4(cp) else (cp - 0x10000).let { hex4(0xD800 + (it shr 10)) + hex4(0xDC00 + (it and 0x3FF)) }

    private fun drawPiece(content: StringBuilder, piece: Piece, baseline: Double, embedded: Embedded?) {
        var x = piece.x
        for (run in piece.runs) {
            if (run.text.isEmpty()) continue
            val width = run.text.length * CHAR_W
            if (embedded != null) {
                // One font for everything: bold drawn with an outline, italic slanted.
                content.append("BT /F5 ").append(FONT_SIZE).append(" Tf ")
                if (run.bold) content.append("2 Tr 0.5 w ")
                if (run.italic) content.append("1 0 0.2 1 ") else content.append("1 0 0 1 ")
                content.append(num(x)).append(' ').append(num(baseline)).append(" Tm <")
                var i = 0
                val t = run.text
                while (i < t.length) {
                    val c = t[i]
                    val cp = if (c.isHighSurrogate() && i + 1 < t.length && t[i + 1].isLowSurrogate()) {
                        i++
                        0x10000 + ((c.code - 0xD800) shl 10) + (t[i].code - 0xDC00)
                    } else c.code
                    i++
                    content.append(hex4(embedded.glyph(cp)))
                }
                content.append("> Tj ")
                if (run.bold) content.append("0 Tr ")
                content.append("ET\n")
            } else {
                val font = when {
                    run.bold && run.italic -> "F4"
                    run.bold -> "F2"
                    run.italic -> "F3"
                    else -> "F1"
                }
                content.append("BT /").append(font).append(' ').append(FONT_SIZE).append(" Tf ")
                    .append(num(x)).append(' ').append(num(baseline)).append(" Td ").append(pdfText(run.text)).append(" Tj ET\n")
            }
            if (run.underline) {
                content.append("0.6 w ").append(num(x)).append(' ').append(num(baseline - 2)).append(" m ")
                    .append(num(x + width)).append(' ').append(num(baseline - 2)).append(" l S\n")
            }
            x += width
        }
    }

    private fun num(d: Double): String {
        val r = round(d * 100).toLong()
        val whole = r / 100
        val frac = abs(r % 100)
        val sign = if (r < 0 && whole == 0L) "-" else ""
        return if (frac == 0L) "$sign$whole" else "$sign$whole." + frac.toString().padStart(2, '0').trimEnd('0')
    }

    /** A PDF string in WinAnsi, kept to ASCII in the file with octal escapes. */
    private fun pdfText(s: String) = buildString {
        append('(')
        for (c in s) {
            val b = winAnsi(c)
            when {
                b == '('.code || b == ')'.code || b == '\\'.code -> append('\\').append(b.toChar())
                b in 32..126 -> append(b.toChar())
                else -> append('\\').append(b.toString(8).padStart(3, '0'))
            }
        }
        append(')')
    }

    /** Text outside WinAnsi (the document's title) as UTF-16 with a byte-order mark. */
    private fun utf16(s: String) = buildString {
        append("<FEFF")
        for (c in s) append(c.code.toString(16).uppercase().padStart(4, '0'))
        append('>')
    }

    private val WIN_ANSI_HIGH = mapOf(
        '\u20AC' to 0x80, '\u201A' to 0x82, '\u0192' to 0x83, '\u201E' to 0x84, '\u2026' to 0x85, '\u2020' to 0x86,
        '\u2021' to 0x87, '\u02C6' to 0x88, '\u2030' to 0x89, '\u0160' to 0x8A, '\u2039' to 0x8B, '\u0152' to 0x8C,
        '\u017D' to 0x8E, '\u2018' to 0x91, '\u2019' to 0x92, '\u201C' to 0x93, '\u201D' to 0x94, '\u2022' to 0x95,
        '\u2013' to 0x96, '\u2014' to 0x97, '\u02DC' to 0x98, '\u2122' to 0x99, '\u0161' to 0x9A, '\u203A' to 0x9B,
        '\u0153' to 0x9C, '\u017E' to 0x9E, '\u0178' to 0x9F,
    )

    internal fun winAnsi(c: Char): Int = when {
        c.code in 32..126 -> c.code
        c.code in 0xA0..0xFF -> c.code
        else -> WIN_ANSI_HIGH[c] ?: '?'.code
    }
}
