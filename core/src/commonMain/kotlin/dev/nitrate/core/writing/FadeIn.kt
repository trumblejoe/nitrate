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
 * What that structure has no known place for goes over as plain screenplay text, never as
 * Fountain's marks: dual dialogue as two speeches in turn, and scene numbers left out. Final
 * Draft's format, which Fade In imports, carries both. Centering and page breaks are written as
 * the style attributes `align` and `pagebreakbefore`, not yet tried in Fade In itself.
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
    private val TITLE_KEYS = mapOf(
        "title" to "Title",
        "credit" to CREDIT, // no field of its own: a plain line of the title page
        "author" to "Author",
        "authors" to "Author",
        "draft date" to "Draft",
        "draft" to "Draft",
        "contact" to "Contact",
        "copyright" to "Copyright",
    )

    // ---- Fountain -> .fadein ----

    fun export(fountain: String): ByteArray = Zip.write(listOf("document.xml" to toOsfXml(fountain).encodeToByteArray()))

    fun toOsfXml(fountain: String): String {
        val lines = fountain.replace("\r\n", "\n").split('\n')
        val elements = Fountain.classify(fountain)
        val titlePage = parseTitlePage(lines, elements)

        val paras = StringBuilder()
        var pageBreak = false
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
            val text = plain(ScreenplayPdf.clean(lines[i]).trim(), e)
            if (text.isEmpty()) continue
            paras.append("    <para><style basestyle=\"").append(style).append('"')
            if (e == Element.CENTERED) paras.append(" align=\"center\"")
            if (pageBreak) paras.append(" pagebreakbefore=\"1\"")
            pageBreak = false
            paras.append("/>")
            appendRuns(paras, text)
            paras.append("</para>\n")
        }

        val title = StringBuilder()
        for ((bookmark, value) in titlePage) {
            for (line in value.split('\n')) {
                title.append("    <para")
                if (bookmark != CREDIT) title.append(" bookmark=\"").append(bookmark).append('"')
                title.append("><style basestyle=\"Action\"/>")
                appendRuns(title, line)
                title.append("</para>\n")
            }
        }

        val pages = maxOf(1, kotlin.math.ceil(Fountain.estimatePages(fountain)).toInt())
        return buildString {
            append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            append("<document type=\"Open Screenplay Format document\" version=\"40\">\n")
            append("  <info uuid=\"").append(Uuid.random()).append("\" pagecount=\"").append(pages).append("\"/>\n")
            append("  <settings/>\n  <styles/>\n")
            append("  <paragraphs>\n").append(paras).append("  </paragraphs>\n")
            if (title.isEmpty()) append("  <titlepage/>\n") else append("  <titlepage>\n").append(title).append("  </titlepage>\n")
            append("  <lists/>\n")
            append("</document>\n")
        }
    }

    private fun parseTitlePage(lines: List<String>, elements: List<Element>): List<Pair<String, String>> {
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
        return (entries.firstOrNull { it.first.endsWith("document.xml") } ?: entries.firstOrNull { it.first.endsWith(".xml") })?.second
            ?: throw dev.nitrate.core.words.WordsException(dev.nitrate.core.words.words("fadein_no_screenplay"))
    }

    private class Para(val style: String, val text: String, val bookmark: String?, val centered: Boolean, val newPage: Boolean)

    fun fromOsfXml(xml: ByteArray): String {
        // DOCTYPEs and external entities are never resolved by this parser.
        val doc = Xml.parse(xml.decodeToString())
        require(doc.name == "document") { "Not an Open Screenplay Format document" }

        fun paras(container: String): List<Para> {
            val parent = doc.find(container) ?: return emptyList()
            return parent.elements("para").map { p ->
                val styleEl = p.firstElement("style")
                val style = styleEl?.let { st -> listOf("basestyle", "baseStyleName", "basestylename").map(st::attr).firstOrNull { it.isNotEmpty() } }.orEmpty()
                val text = p.elements("text").joinToString("") { t -> t.toFountainRun() }
                Para(style, text, p.attr("bookmark").ifEmpty { null }, styleEl?.attr("align") == "center", styleEl?.attr("pagebreakbefore") == "1")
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
            if (p.text.isNotBlank()) titleFields.getOrPut(key) { mutableListOf() } += p.text.trim()
        }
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

        var previous: String? = null
        for (p in paras("paragraphs")) {
            val text = p.text.trim()
            if (text.isEmpty()) continue
            val inDialogue = p.style in setOf(STYLE_PARENTHETICAL, STYLE_DIALOGUE) &&
                previous in setOf(STYLE_CHARACTER, STYLE_PARENTHETICAL, STYLE_DIALOGUE)
            // Dialogue blocks stay together; everything else is separated by a blank line.
            if (p.newPage) out.append(if (previous != null) "\n===\n" else "===\n")
            if ((previous != null || p.newPage) && !inDialogue) out.append('\n')
            out.append(if (p.centered && p.style == STYLE_ACTION) ">$text<" else toFountainLine(p.style, text)).append('\n')
            previous = p.style
        }
        return out.toString().trimEnd() + "\n"
    }

    /** Adds Fountain force markers where the line wouldn't otherwise be read as [style]. */
    private fun toFountainLine(style: String, text: String): String {
        val upper = text.any { it.isLetter() } && text.none { it.isLowerCase() }
        return when (style) {
            STYLE_SCENE -> if (Regex("""^(INT|EXT|EST|INT\.?/EXT|I/E)[.\s]""", RegexOption.IGNORE_CASE).containsMatchIn(text)) text else ".$text"
            STYLE_CHARACTER -> if (upper) text else "@$text"
            STYLE_PARENTHETICAL -> if (text.startsWith("(")) text else "($text)"
            STYLE_TRANSITION -> if (upper && text.endsWith("TO:")) text else ">$text"
            STYLE_SHOT -> "!$text"
            // An all-caps action line would read as a character or transition.
            else -> if (upper || text.startsWith("!") || text.startsWith(".") || text.startsWith("@")) "!$text" else text
        }
    }


    private fun XmlElement.toFountainRun(): String {
        val raw = text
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
