package dev.nitrate.core.writing

import kotlin.uuid.Uuid

/**
 * Converts between Fountain and Fade In's native `.fadein` files: a ZIP holding `document.xml`
 * in Open Screenplay Format (OSF). Writes OSF 4.0; reads 4.0, 2.x and 1.2.
 *
 * There is no published OSF specification. The structure follows the open-source parsers
 * (the `osf` Rust crate and `rsdoiel/osf`): `<para>` elements with a base style
 * (`basestyle`, `baseStyleName` or `basestylename`) and `<text>` runs that may be bold,
 * italic or underlined; title page fields are `<titlepage>` paragraphs with a `bookmark`.
 *
 * The style attributes `align`, `pagebreakbefore` and `dualdialogue` are the ones Fade In Access's own page reads and
 * writes; the last stands on the first of the two names, where Fountain's `^` is on the second. Scene numbers have no
 * known place and are left out. A file that came from Fade In is changed with [FadeInPatch], never written anew.
 */
object FadeIn {
    private const val STYLE_SCENE = "Scene Heading"
    private const val STYLE_ACTION = "Action"
    private const val STYLE_CHARACTER = "Character"
    private const val STYLE_PARENTHETICAL = "Parenthetical"
    private const val STYLE_DIALOGUE = "Dialogue"
    private const val STYLE_TRANSITION = "Transition"
    private const val STYLE_SHOT = "Shot"

    private const val CREDIT = ""

    /** Fountain title page keys to OSF title page bookmarks. Other keys have no Fade In field and are dropped. */
    internal val TITLE_KEYS = mapOf(
        "title" to "Title",
        "credit" to CREDIT, // no field of its own: a plain line of the title page
        "author" to "Author",
        "authors" to "Author",
        "draft date" to "Draft",
        "draft" to "Draft",
        "contact" to "Contact",
        "copyright" to "Copyright",
    )

    /** Fade In's own part of a file: without it Fade In Access can't save. */
    internal const val OWN = "  <fadein_settings saved_with=\"Nitrate\"/>\n"

    /**
     * The styles every script has, as the standard screenplay page sets them (tenths of a millimetre). Fade In Access
     * opens a file without them but never saves it, so what's written there would be lost.
     */
    internal val STYLES = buildString {
        append("  <styles>\n    <style name=\"Normal Text\" builtin=\"1\" builtin_index=\"0\" font=\"Courier Screenplay\" size=\"12\"/>\n")
        listOf(
            STYLE_SCENE to "style_enter=\"Action\" style_tab_after=\"Action\" spacebefore=\"2.0\" keepwithnext=\"1\" allcaps=\"1\"",
            STYLE_ACTION to "style_enter=\"Action\" style_tab_before=\"Character\" spacebefore=\"1.0\"",
            STYLE_CHARACTER to "style_enter=\"Dialogue\" style_tab_before=\"Action\" style_tab_after=\"Parenthetical\" spacebefore=\"1.0\" keepwithnext=\"1\" leftindent=\"559\" allcaps=\"1\"",
            STYLE_PARENTHETICAL to "style_enter=\"Dialogue\" style_tab_before=\"Dialogue\" style_tab_after=\"Dialogue\" keepwithnext=\"1\" leftindent=\"406\" rightindent=\"508\"",
            STYLE_DIALOGUE to "style_enter=\"Action\" style_tab_before=\"Parenthetical\" style_tab_after=\"Parenthetical\" leftindent=\"254\" rightindent=\"381\"",
            STYLE_TRANSITION to "style_enter=\"Scene Heading\" style_tab_after=\"Action\" spacebefore=\"1.0\" align=\"right\" allcaps=\"1\"",
            STYLE_SHOT to "style_enter=\"Action\" style_tab_after=\"Action\" spacebefore=\"1.0\" keepwithnext=\"1\" allcaps=\"1\"",
        ).forEachIndexed { i, (name, how) -> append("    <style name=\"$name\" builtin=\"1\" builtin_index=\"${i + 1}\" basestyle=\"Normal Text\" size=\"12\" $how/>\n") }
        append("    <header_style basestyle=\"Normal Text\"/>\n    <footer_style basestyle=\"Normal Text\"/>\n  </styles>\n")
    }

    // ---- Fountain -> .fadein ----

    /** The version Fade In Access writes: it stops to ask before opening an older one. A file for any Fade In says 40, which older apps open too. */
    const val ACCESS_VERSION = 50

    fun export(fountain: String, version: Int = 40): ByteArray = Zip.write(listOf("document.xml" to toOsfXml(fountain, version).encodeToByteArray()))

    fun toOsfXml(fountain: String, version: Int = 40): String {
        val lines = fountain.replace("\r\n", "\n").split('\n')
        val elements = Fountain.classify(fountain)
        val titlePage = parseTitlePage(lines, elements)

        val paras = StringBuilder()
        var pageBreak = false
        val dual = firstOfTwo(lines, elements)
        for ((i, e) in elements.withIndex()) {
            if (e == Element.PAGE_BREAK) pageBreak = true
            val style = when (e) {
                Element.SCENE_HEADING -> STYLE_SCENE
                Element.ACTION, Element.CENTERED -> STYLE_ACTION
                Element.CHARACTER -> STYLE_CHARACTER
                Element.PARENTHETICAL -> STYLE_PARENTHETICAL
                Element.DIALOGUE, Element.LYRIC -> STYLE_DIALOGUE
                Element.TRANSITION -> STYLE_TRANSITION
                // Notes, sections, synopses and boneyard have no OSF paragraph.
                else -> null
            } ?: continue
            // Fade In draws a parenthetical's brackets itself.
            val text = plain(ScreenplayPdf.clean(lines[i]).trim(), e).let { if (e == Element.PARENTHETICAL) it.removePrefix("(").removeSuffix(")") else it }
            if (text.isEmpty()) continue
            paras.append("    <para><style basestyle=\"").append(style).append('"')
            if (e == Element.CENTERED) paras.append(" align=\"center\"")
            if (pageBreak) paras.append(" pagebreakbefore=\"1\"")
            if (i in dual) paras.append(" dualdialogue=\"1\"")
            pageBreak = false
            paras.append("/>")
            appendRuns(paras, text)
            paras.append("</para>\n")
        }

        val title = StringBuilder()
        fun space(lines: Int) = repeat(lines) { title.append("    <para><style basestyle=\"Action\"/><text></text></para>\n") }
        // Laid out as Fade In's own: the title and who wrote it in the middle of the page, the rest below.
        val (middle, below) = titlePage.partition { it.first == "Title" || it.first == "Author" || it.first == CREDIT }
        for ((n, field) in (middle + below).withIndex()) {
            val (bookmark, value) = field
            space(if (n == 0 && middle.isNotEmpty()) 16 else if (n == middle.size) 14 else 1)
            for (line in value.split('\n')) {
                title.append("    <para")
                if (bookmark != CREDIT) title.append(" bookmark=\"").append(bookmark).append('"')
                title.append(if (n < middle.size) "><style basestyle=\"Action\" align=\"center\"/>" else "><style basestyle=\"Action\"/>")
                appendRuns(title, line)
                title.append("</para>\n")
            }
        }

        val pages = maxOf(1, kotlin.math.ceil(Fountain.estimatePages(fountain)).toInt())
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<document type=\"Open Screenplay Format document\" version=\"$version\">\n")
            append("  <info uuid=\"").append(Uuid.random()).append("\" pagecount=\"").append(pages).append("\"/>\n")
            append("  <settings page_width=\"2159\" page_height=\"2794\" margin_top=\"254\" margin_bottom=\"254\" margin_left=\"381\" margin_right=\"254\" normal_linesperinch=\"6.0\"/>\n")
            append(OWN)
            append(STYLES)
            append("  <paragraphs>\n").append(paras).append("  </paragraphs>\n")
            if (title.isEmpty()) append("  <titlepage/>\n") else append("  <titlepage>\n").append(title).append("  </titlepage>\n")
            append("  <lists/>\n")
            append("</document>\n")
        }
    }

    /** The names whose speech stands beside the next one: Fountain marks the second of the two (`^`), Fade In the first. */
    internal fun firstOfTwo(lines: List<String>, elements: List<Element>): Set<Int> = buildSet {
        var name = -1
        for ((i, e) in elements.withIndex()) {
            if (e == Element.SCENE_HEADING || e == Element.TRANSITION || e == Element.ACTION) name = -1
            if (e != Element.CHARACTER) continue
            if (name >= 0 && ScreenplayPdf.clean(dev.nitrate.core.writing.story.Outline.stripMarkers(lines[i])).trimEnd().endsWith("^")) add(name)
            name = i
        }
    }

    internal fun parseTitlePage(lines: List<String>, elements: List<Element>): List<Pair<String, String>> {
        val out = mutableListOf<Pair<String, String>>()
        var key: String? = null
        val value = StringBuilder()
        fun flush() {
            val bookmark = key?.let { TITLE_KEYS[it.lowercase()] }
            if (bookmark != null && value.isNotBlank()) out += bookmark to value.toString().trim()
            value.clear()
        }
        for ((i, e) in elements.withIndex()) {
            if (e != Element.TITLE_PAGE) break
            val line = lines[i]
            val match = Regex("""^([A-Za-z][A-Za-z ]*):\s*(.*)$""").find(line)
            if (match != null && !line.first().isWhitespace()) {
                flush()
                key = match.groupValues[1].trim()
                value.append(match.groupValues[2])
            } else {
                // Indented continuation line of a multi-line value.
                if (value.isNotEmpty()) value.append('\n')
                value.append(line.trim())
            }
        }
        flush()
        return out
    }

    /** Removes Fountain's own marks (forcing, scene numbers, dual dialogue), which aren't part of the text. */
    internal fun plain(line: String, e: Element): String = when (e) {
        Element.SCENE_HEADING -> Fountain.SCENE_NUMBER.replace(line.removePrefix("."), "").trim()
        Element.ACTION -> line.removePrefix("!")
        Element.CHARACTER -> line.removePrefix("@").removeSuffix("^").trim()
        Element.TRANSITION -> line.removePrefix(">")
        Element.CENTERED -> line.removePrefix(">").removeSuffix("<").trim()
        Element.LYRIC -> line.removePrefix("~")
        else -> line
    }

    /** Writes `<text>` runs, turning Fountain's ***bold italic***, **bold**, *italic* and _underline_ into attributes. */
    private fun appendRuns(sb: StringBuilder, text: String) {
        val chars = ScreenplayPdf.emphasis(text)
        if (chars.isEmpty()) { sb.append("<text></text>"); return }
        var start = 0
        while (start < chars.size) {
            val s = chars[start]
            var end = start
            while (end < chars.size && chars[end].bold == s.bold && chars[end].italic == s.italic && chars[end].underline == s.underline) end++
            sb.append("<text")
            if (s.bold) sb.append(" bold=\"1\"")
            if (s.italic) sb.append(" italic=\"1\"")
            if (s.underline) sb.append(" underline=\"1\"")
            sb.append('>').append(Xml.escape(chars.subList(start, end).joinToString("") { it.c.toString() })).append("</text>")
            start = end
        }
    }

    // ---- .fadein -> Fountain ----

    /** Accepts a `.fadein` ZIP or raw OSF XML. */
    fun import(bytes: ByteArray): String {
        val xml = if (bytes.size >= 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) unzipDocument(bytes) else bytes
        return fromOsfXml(xml)
    }

    private fun unzipDocument(bytes: ByteArray): ByteArray {
        val entries = Zip.read(bytes)
        return entries.getOrNull(document(entries))?.second
            ?: throw dev.nitrate.core.words.WordsException(dev.nitrate.core.words.words("fadein_no_screenplay"))
    }

    /** Which of a file's entries is the screenplay, or -1. */
    internal fun document(entries: List<Pair<String, ByteArray>>): Int =
        entries.indexOfFirst { it.first.endsWith("document.xml") }.let { i -> if (i >= 0) i else entries.indexOfFirst { it.first.endsWith(".xml") } }

    private class Para(val at: Int, val style: String, val text: String, val plain: String, val bookmark: String?, val centered: Boolean, val newPage: Boolean, val dual: Boolean)

    /** What a title page Fade In made says until the writer fills it in. */
    private val PLACEHOLDERS = mapOf("Title" to "TITLE", "Author" to "Author's Name", "Copyright" to "Copyright (c)", "Draft" to "Draft\ninformation", "Contact" to "Contact\ninformation")

    /** The styles Fade In shows in capitals however they were typed. */
    internal fun capitals(doc: XmlElement): Set<String> =
        doc.firstElement("styles")?.elements("style").orEmpty().filter { it.attr("allcaps") == "1" }.map { it.attr("name") }.toSet()

    internal fun styleOf(para: XmlElement): String =
        para.firstElement("style")?.let { st -> listOf("basestyle", "baseStyleName", "basestylename").map(st::attr).firstOrNull { it.isNotEmpty() } }.orEmpty()

    fun fromOsfXml(xml: ByteArray): String = read(xml).first

    /** The script as Fountain, and for each of its lines which of the file's paragraphs it's from (-1 for none). */
    internal fun read(xml: ByteArray): Pair<String, List<Int>> {
        // DOCTYPEs and external entities are never resolved by this parser.
        val doc = Xml.parse(xml.decodeToString())
        require(doc.name == "document") { "Not an Open Screenplay Format document" }

        val capitals = capitals(doc)

        fun paras(container: String): List<Para> {
            val parent = doc.find(container) ?: return emptyList()
            return parent.elements("para").mapIndexed { i, p ->
                val styleEl = p.firstElement("style")
                val style = styleOf(p)
                val text = p.elements("text").joinToString("") { t -> t.toFountainRun() }.let { if (style in capitals) it.uppercase() else it }
                Para(i, style, text, p.elements("text").joinToString("") { it.text }.replace("\r\n", "\n").trim(), p.attr("bookmark").ifEmpty { null }, styleEl?.attr("align") == "center", styleEl?.attr("pagebreakbefore") == "1", styleEl?.attr("dualdialogue") == "1")
            }
        }

        val out = StringBuilder()

        // Title page: v2/v4 bookmarks, else v1.2 <info> attributes (skipping Fade In's placeholders).
        val titleFields = linkedMapOf<String, MutableList<String>>()
        for (p in paras("titlepage")) {
            val key = when (p.bookmark) {
                "Title" -> "Title"; "Author" -> "Author"; "Draft" -> "Draft date"
                "Contact" -> "Contact"; "Copyright" -> "Copyright"
                null -> "Credit".takeIf { FinalDraft.CREDIT.matches(p.text.trim()) }
                else -> null
            } ?: continue
            // The words alone: a title page's underlining is its layout.
            if (p.text.isBlank() || p.bookmark != null && p.plain == PLACEHOLDERS[p.bookmark]) continue
            titleFields.getOrPut(key) { mutableListOf() } += p.plain.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
        }
        if (titleFields.keys == setOf("Credit")) titleFields.clear() // "Written by", and nobody named yet
        if (titleFields.isEmpty()) {
            val info = doc.firstElement("info")
            info?.attr("title")?.takeIf { it.isNotBlank() && it != "Untitled" }?.let { titleFields["Title"] = mutableListOf(it) }
            info?.attr("written_by")?.takeIf { it.isNotBlank() && it != "Written by" }?.let { titleFields["Author"] = mutableListOf(it) }
        }
        for ((key, values) in titleFields) {
            if (values.size == 1) out.append(key).append(": ").append(values[0]).append('\n')
            else { out.append(key).append(":\n"); values.forEach { out.append("    ").append(it).append('\n') } }
        }
        if (titleFields.isNotEmpty()) out.append('\n')

        val from = MutableList(out.count { it == '\n' }) { -1 }
        fun put(line: String, para: Int = -1) { out.append(line).append('\n'); from += para }
        var previous: String? = null
        var beside = false
        for (p in paras("paragraphs")) {
            // A paragraph may hold line breaks of its own: each line is one of Fountain's, a gap in action staying one.
            val lines = p.text.trim().split('\n').map { it.trim() }
            if (lines.all { it.isEmpty() }) continue
            val dialogue = p.style == STYLE_PARENTHETICAL || p.style == STYLE_DIALOGUE
            val inDialogue = dialogue && previous in setOf(STYLE_CHARACTER, STYLE_PARENTHETICAL, STYLE_DIALOGUE)
            val oneLine = p.style == STYLE_SCENE || p.style == STYLE_CHARACTER || p.style == STYLE_TRANSITION
            // Dialogue blocks stay together; everything else is separated by a blank line.
            if (p.newPage) { if (previous != null) put(""); put("===") }
            if ((previous != null || p.newPage) && !inDialogue) put("")
            for ((n, text) in lines.withIndex()) {
                if (text.isEmpty()) { if (!dialogue && !oneLine) put(""); continue }
                if (n > 0 && oneLine) put("")
                val said = if (p.centered && p.style == STYLE_ACTION) ">$text<" else toFountainLine(p.style, text)
                // On the first line "CUT TO:" would be a title page's field.
                val line = if (out.isEmpty() && TITLE_FIELD.containsMatchIn(said)) (if (p.style == STYLE_TRANSITION) ">$said" else "!$said") else said
                put(if (beside && p.style == STYLE_CHARACTER) "$line ^" else line, p.at)
            }
            if (p.style == STYLE_CHARACTER) beside = p.dual else if (!dialogue) beside = false
            previous = p.style
        }
        return out.toString().trimEnd() + "\n" to from
    }

    private val TITLE_FIELD = Regex("""^[A-Za-z][A-Za-z ]*:""")
    private val HEADING = Regex("""^(INT|EXT|EST|INT\.?/EXT|I/E)[.\s]""", RegexOption.IGNORE_CASE)

    /** Adds Fountain force markers where the line wouldn't otherwise be read as [style]. */
    private fun toFountainLine(style: String, text: String): String {
        val upper = text.any { it.isLetter() } && text.none { it.isLowerCase() }
        return when (style) {
            STYLE_SCENE -> if (HEADING.containsMatchIn(text)) text else ".$text"
            STYLE_CHARACTER -> if (upper) text else "@$text"
            STYLE_PARENTHETICAL -> if (text.startsWith("(")) text else "($text)"
            STYLE_TRANSITION -> if (upper && text.endsWith("TO:")) text else ">$text"
            STYLE_SHOT -> "!$text"
            STYLE_DIALOGUE -> text
            // An all-caps action line would read as a character or transition.
            else -> if (upper || text.first() in "!.@>~#=" || HEADING.containsMatchIn(text)) "!$text" else text
        }
    }


    private fun XmlElement.toFountainRun(): String {
        val raw = text.replace("\r\n", "\n").replace("\t", "") // as Fade In reads it
        if (raw.isBlank()) return raw
        // Each line carries its own marks, since Fountain's never cross a line.
        if ('\n' in raw) return raw.split('\n').joinToString("\n") { marked(it) }
        return marked(raw)
    }

    private fun XmlElement.marked(raw: String): String {
        if (raw.isBlank()) return raw
        // Keep surrounding spaces outside the markers so emphasis stays valid Fountain.
        val lead = raw.takeWhile { it == ' ' }
        val trail = raw.takeLastWhile { it == ' ' }
        var core = raw.trim().replace("*", "\\*").replace("_", "\\_")
        if (attr("underline") == "1") core = "_${core}_"
        val bold = attr("bold") == "1"
        val italic = attr("italic") == "1"
        core = when {
            bold && italic -> "***$core***"
            bold -> "**$core**"
            italic -> "*$core*"
            else -> core
        }
        return lead + core + trail
    }
}
