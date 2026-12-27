package dev.nitrate.core.writing

/**
 * Final Draft's `.fdx` files (XML) to and from Fountain: scene headings (with scene numbers),
 * action, character, parenthetical, dialogue, transitions, shots, centered text, lyrics, dual
 * dialogue, forced page breaks, bold/italic/underline, and the title page. Notes, sections,
 * synopses and boneyard are Fountain's own and aren't written. A revision being marked is
 * written as Final Draft's revision set: its changed lines carry the set's mark and colour.
 */
object FinalDraft {
    // ---- Export --------------------------------------------------------------------------------

    private class Para(val type: String, val text: String, val number: String? = null, val center: Boolean = false, var newPage: Boolean = false, var revised: Boolean = false)

    private sealed class Node {
        class One(val p: Para) : Node()
        class Dual(val paras: List<Para>) : Node()
    }

    fun export(fountain: String, revision: ScreenplayPdf.Revision? = null): ByteArray {
        val text = fountain.replace("\r\n", "\n").replace('\r', '\n').replace("\t", "    ")
        val lines = text.split('\n')
        val elements = Fountain.classify(text)
        var i = 0
        val titleLines = mutableListOf<String>()
        while (i < lines.size && elements[i] == Element.TITLE_PAGE) titleLines += lines[i++]

        val nodes = mutableListOf<Node>()
        var pageBreak = false
        val changed = revision?.changedLines.orEmpty()
        fun add(p: Para) {
            if (pageBreak) { p.newPage = true; pageBreak = false }
            if (i in changed) p.revised = true
            nodes += Node.One(p)
        }
        while (i < lines.size) {
            val raw = ScreenplayPdf.clean(lines[i])
            val line = raw.trim()
            // Only a note on this line of a speech or action: nothing to write.
            if (line.isEmpty() && elements[i] != Element.BLANK) { i++; continue }
            when (elements[i]) {
                Element.SCENE_HEADING -> {
                    var heading = line
                    if (heading.startsWith(".") && !heading.startsWith("..")) heading = heading.substring(1).trimStart()
                    val number = Fountain.SCENE_NUMBER.find(heading)?.groupValues?.get(1)
                    if (number != null) heading = Fountain.SCENE_NUMBER.replace(heading, "")
                    add(Para("Scene Heading", heading, number))
                }
                Element.ACTION -> add(Para("Action", if (line.startsWith("!")) line.substring(1) else raw.trimEnd()))
                Element.CENTERED -> add(Para("Action", line.removePrefix(">").removeSuffix("<").trim(), center = true))
                Element.LYRIC -> add(Para("Lyrics", line.removePrefix("~").trim()))
                Element.TRANSITION -> add(Para("Transition", line.removePrefix(">").trim()))
                Element.PARENTHETICAL -> add(Para("Parenthetical", line))
                Element.DIALOGUE -> add(Para("Dialogue", line))
                Element.CHARACTER -> {
                    var name = line.removePrefix("@").trim()
                    val dual = name.endsWith("^")
                    if (dual) name = name.dropLast(1).trimEnd()
                    if (dual) {
                        // The speech just before (name, parentheticals, dialogue) and this one sit side by side.
                        val start = nodes.indexOfLast { it is Node.One && it.p.type == "Character" }
                        val before = if (start >= 0) nodes.subList(start, nodes.size).map { (it as? Node.One)?.p } else emptyList()
                        if (start >= 0 && before.drop(1).all { it != null && it.type in setOf("Parenthetical", "Dialogue") }) {
                            val first = before.filterNotNull()
                            while (nodes.size > start) nodes.removeAt(nodes.lastIndex)
                            val second = mutableListOf(Para("Character", name))
                            second[0].revised = i in changed
                            i++
                            while (i < lines.size && elements[i] in setOf(Element.PARENTHETICAL, Element.DIALOGUE)) {
                                second += Para(if (elements[i] == Element.PARENTHETICAL) "Parenthetical" else "Dialogue", ScreenplayPdf.clean(lines[i]).trim(), revised = i in changed)
                                i++
                            }
                            nodes += Node.Dual(first + second)
                            continue
                        }
                    }
                    add(Para("Character", name))
                }
                Element.PAGE_BREAK -> pageBreak = true
                Element.BLANK, Element.TITLE_PAGE, Element.NOTE, Element.BONEYARD, Element.SECTION, Element.SYNOPSIS -> Unit
            }
            i++
        }

        val out = StringBuilder()
        out.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"no\" ?>\n")
        out.append("<FinalDraft DocumentType=\"Script\" Template=\"No\" Version=\"5\">\n<Content>\n")
        for (n in nodes) when (n) {
            is Node.One -> out.append(paragraph(n.p))
            is Node.Dual -> {
                out.append("<Paragraph><DualDialogue>\n")
                n.paras.forEach { out.append(paragraph(it)) }
                out.append("</DualDialogue></Paragraph>\n")
            }
        }
        out.append("</Content>\n")
        if (revision != null) {
            // One revision set, the one being marked, shown in its colour with an asterisk.
            val c = revision.color
            val color = "#" + listOf(16, 8, 0).joinToString("") { shift -> ((c shr shift) and 0xff).toString(16).padStart(2, '0').uppercase().repeat(2) }
            out.append("<Revisions ActiveSet=\"1\" Location=\"7.75\" RevisionMode=\"FALSE\" RevisionsShown=\"Active\" ShowAllMarks=\"FALSE\" ShowAllSets=\"FALSE\">\n")
            out.append("<Revision Color=\"").append(color).append("\" FullRevision=\"FALSE\" ID=\"1\" Mark=\"*\" Name=\"").append(Xml.escape(revision.label))
                .append("\" PageColor=\"#FFFFFFFFFFFF\" Style=\"\"/>\n</Revisions>\n")
        }
        if (titleLines.isNotEmpty()) out.append(titlePage(ScreenplayPdf.titleFields(titleLines)))
        out.append("</FinalDraft>\n")
        return out.toString().encodeToByteArray()
    }

    private fun paragraph(p: Para): String = buildString {
        append("<Paragraph")
        if (p.center) append(" Alignment=\"Center\"")
        p.number?.let { append(" Number=\"").append(Xml.escape(it)).append('"') }
        if (p.newPage) append(" StartsNewPage=\"Yes\"")
        append(" Type=\"").append(p.type).append("\">")
        append(runs(p.text, p.revised))
        append("</Paragraph>\n")
    }

    /** Fountain emphasis as Final Draft's styled text runs. */
    private fun runs(text: String, revised: Boolean = false): String {
        val chars = ScreenplayPdf.emphasis(text)
        if (chars.isEmpty()) return if (revised) "<Text RevisionID=\"1\"></Text>" else "<Text></Text>"
        val out = StringBuilder()
        var start = 0
        while (start < chars.size) {
            val s = chars[start]
            var end = start
            while (end < chars.size && chars[end].bold == s.bold && chars[end].italic == s.italic && chars[end].underline == s.underline) end++
            val style = listOfNotNull("Bold".takeIf { s.bold }, "Italic".takeIf { s.italic }, "Underline".takeIf { s.underline }).joinToString("+")
            out.append("<Text")
            if (revised) out.append(" RevisionID=\"1\"")
            if (style.isNotEmpty()) out.append(" Style=\"").append(style).append('"')
            out.append('>').append(Xml.escape(chars.subList(start, end).joinToString("") { it.c.toString() })).append("</Text>")
            start = end
        }
        return out.toString()
    }

    private fun titlePage(fields: Map<String, List<String>>): String {
        fun get(vararg keys: String) = keys.firstNotNullOfOrNull { k -> fields[k]?.takeIf { it.isNotEmpty() } } ?: emptyList()
        val out = StringBuilder("<TitlePage>\n<Content>\n")
        fun line(text: String, align: String) = out.append("<Paragraph Alignment=\"").append(align).append("\" Type=\"Action\">").append(runs(text)).append("</Paragraph>\n")
        repeat(16) { line("", "Center") }
        val groups = listOf(get("title"), get("credit"), get("author", "authors"), get("source")).filter { it.isNotEmpty() }
        groups.forEachIndexed { n, g ->
            if (n > 0) line("", "Center")
            g.forEach { line(it, "Center") }
        }
        val left = get("contact") + get("copyright")
        val right = get("draft date", "date") + get("notes") + get("revision")
        if (left.isNotEmpty() || right.isNotEmpty()) repeat(12) { line("", "Left") }
        left.forEach { line(it, "Left") }
        right.forEach { line(it, "Right") }
        out.append("</Content>\n</TitlePage>\n")
        return out.toString()
    }

    // ---- Import --------------------------------------------------------------------------------

    /** Whether [bytes] look like a Final Draft file. */
    fun looksLike(bytes: ByteArray): Boolean = bytes.take(512).toByteArray().decodeToString().contains("<FinalDraft")

    fun import(bytes: ByteArray): String {
        val root = Xml.parse(bytes.decodeToString().removePrefix("\uFEFF"))
        require(root.name == "FinalDraft") { "Not a Final Draft file" } // English on purpose: an internal fault, logged only
        val out = StringBuilder()

        root.firstElement("TitlePage")?.firstElement("Content")?.let { content ->
            val title = titleFieldsFrom(content.elements("Paragraph"))
            for ((key, values) in title) {
                if (values.size == 1) out.append(key).append(": ").append(values[0]).append('\n')
                else { out.append(key).append(":\n"); values.forEach { out.append("    ").append(it).append('\n') } }
            }
            if (title.isNotEmpty()) out.append('\n')
        }

        var previous: String? = null
        fun write(p: XmlElement, dualSecond: Boolean) {
            val type = p.attr("Type")
            val text = p.elements("Text").joinToString("") { it.toFountainRun() }.replace('\n', ' ').trim()
            if (text.isEmpty()) return
            val inSpeech = type in setOf("Parenthetical", "Dialogue") && previous in setOf("Character", "Parenthetical", "Dialogue")
            if (p.attr("StartsNewPage") == "Yes") out.append(if (previous != null) "\n===\n" else "===\n")
            if (previous != null && !inSpeech) out.append('\n')
            out.append(lineFor(type, text, p.attr("Number").takeIf { it.isNotBlank() }, p.attr("Alignment") == "Center", dualSecond)).append('\n')
            previous = type
        }
        for (p in root.firstElement("Content")?.elements("Paragraph").orEmpty()) {
            val dual = p.firstElement("DualDialogue")
            if (dual != null) {
                var characters = 0
                for (inner in dual.elements("Paragraph")) {
                    if (inner.attr("Type") == "Character") characters++
                    write(inner, dualSecond = characters == 2 && inner.attr("Type") == "Character")
                }
            } else {
                write(p, dualSecond = false)
            }
        }
        return out.toString().trimEnd() + "\n"
    }

    private val SCENE_START = Regex("""^(INT|EXT|EST|INT\.?/EXT|I/E)[.\s]""", RegexOption.IGNORE_CASE)

    /** One paragraph as a Fountain line, forced where Fountain wouldn't read it as [type] on its own. */
    private fun lineFor(type: String, text: String, number: String?, center: Boolean, dualSecond: Boolean): String {
        val upper = text.any { it.isLetter() } && text.none { it.isLowerCase() }
        return when (type) {
            "Scene Heading" -> (if (SCENE_START.containsMatchIn(text)) text else ".$text") + (number?.let { " #$it#" } ?: "")
            "Character" -> (if (upper) text else "@$text") + (if (dualSecond) " ^" else "")
            "Parenthetical" -> if (text.startsWith("(")) text else "($text)"
            "Dialogue" -> text
            "Transition" -> if (upper && text.endsWith("TO:")) text else ">$text"
            "Lyrics" -> "~$text"
            "New Act", "End of Act" -> ">$text<"
            "Shot" -> "!$text"
            else -> when {
                center -> ">$text<"
                // An all-caps action line would read as a character, heading or transition.
                upper || text.startsWith("!") || text.startsWith(".") || text.startsWith("@") || text.startsWith(">") || text.startsWith("~") || SCENE_START.containsMatchIn(text) -> "!$text"
                else -> text
            }
        }
    }

    internal val CREDIT = Regex("""^((written|screenplay|story|teleplay)( and \w+)?\s+)?by$""", RegexOption.IGNORE_CASE)

    /** Final Draft's title page is free text: the first line is the title, a "Written by" line the credit, the line after it the author, the rest contact (left) or draft (right). */
    private fun titleFieldsFrom(paragraphs: List<XmlElement>): Map<String, List<String>> {
        val lines = paragraphs.map { p -> p.elements("Text").joinToString("") { it.toFountainRun() }.trim() to p.attr("Alignment") }
            .filter { it.first.isNotEmpty() }
        if (lines.isEmpty()) return emptyMap()
        val fields = linkedMapOf<String, MutableList<String>>()
        fields["Title"] = mutableListOf(lines[0].first)
        var k = 1
        val credit = lines.drop(1).indexOfFirst { CREDIT.matches(it.first.replace(Regex("[*_]"), "")) }
        if (credit >= 0) {
            k = credit + 1
            fields["Credit"] = mutableListOf(lines[k].first)
            k++
            if (k < lines.size) { fields["Author"] = mutableListOf(lines[k].first); k++ }
        }
        for ((text, align) in lines.drop(k)) {
            fields.getOrPut(if (align == "Right") "Draft date" else "Contact") { mutableListOf() } += text
        }
        return fields
    }

    private fun XmlElement.toFountainRun(): String {
        val raw = text
        if (raw.isBlank()) return raw
        val lead = raw.takeWhile { it == ' ' }
        val trail = raw.takeLastWhile { it == ' ' }
        var core = raw.trim().replace("*", "\\*").replace("_", "\\_")
        val style = attr("Style").split('+').map { it.trim() }.toSet()
        if ("AllCaps" in style) core = core.uppercase()
        if ("Underline" in style) core = "_${core}_"
        val bold = "Bold" in style
        val italic = "Italic" in style
        core = when {
            bold && italic -> "***$core***"
            bold -> "**$core**"
            italic -> "*$core*"
            else -> core
        }
        return lead + core + trail
    }
}
