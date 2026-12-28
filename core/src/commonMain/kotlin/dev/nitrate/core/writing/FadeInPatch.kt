package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Outline

/**
 * Puts what was written in Nitrate into the file Fade In saved, instead of writing a new one: every paragraph that says
 * the same stays exactly as Fade In wrote it, and one that was changed keeps everything Nitrate has no words for (its
 * note, synopsis, bookmark, fonts, tags, revision marks) with only its changed words replaced. Settings, styles, lists,
 * pictures and the title page's layout are never touched.
 */
object FadeInPatch {
    /** One of the script's lines, in the file ([para], its [row] in it) or in Nitrate (its line [at]). */
    private class Line(val key: String, val e: Element, val para: Int, val row: Int, val gap: Boolean, val at: Int) {
        /** For Nitrate's lines: the file's line it is, or was. */
        var was: Line? = null
        var same = false
    }

    /** A character with everything the file says about it. */
    private class Mark(val c: Char, val attrs: Map<String, String>)

    private class Raw(val name: String, val start: Int, val end: Int)

    /**
     * [file] with [text]'s words. The title page's fields change only where [text] differs from [base] (the two as
     * they last matched) and Fade In's own doesn't. [file] itself when there's nothing to change in it; null when it
     * can't be made to say what [text] does.
     */
    fun apply(file: ByteArray, text: String, base: String?, name: String): ByteArray? = runCatching {
        val script = Outline.stripMarkers(text.replace("\r\n", "\n"))
        val zipped = file.size >= 2 && file[0] == 'P'.code.toByte() && file[1] == 'K'.code.toByte()
        val entries = if (zipped) Zip.read(file) else listOf("document.xml" to file)
        val at = FadeIn.document(entries)
        val xml = patch(entries[at].second, script, base, name).encodeToByteArray()
        if (xml.contentEquals(entries[at].second)) return@runCatching file
        val done = Zip.write(entries.mapIndexed { i, e -> if (i == at) e.first to xml else e })
        // Some of Fade In's styles are always in capitals.
        done.takeIf { FileUpdate.same(FadeIn.import(it), script, ignoreCase = true) }
    }.getOrNull()

    private fun patch(bytes: ByteArray, script: String, base: String?, name: String): String {
        val xml = bytes.decodeToString()
        val doc = Xml.parse(xml)
        val (was, from) = FadeIn.read(bytes)
        val root = children(xml, 0, xml.length).first { it.name == "document" }
        val parts = inside(xml, root)
        val body = parts.first { it.name == "paragraphs" }
        val out = StringBuilder(xml)
        // From the end, so the places before stay where they are.
        parts.filter { it.name == "paragraphs" || it.name == "titlepage" }.sortedByDescending { it.start }.forEach { part ->
            val new = if (part === body) Body(xml, part, doc, was, from, script).write() else title(xml, part, was, script, base, name)
            if (new != null) out.setRange(part.start, part.end, new)
        }
        // One Nitrate wrote before it knew: Fade In Access opens it, but can't save it.
        val styles = parts.firstOrNull { it.name == "styles" }
        if (styles == null) out.insert(body.start, FadeIn.STYLES.trimStart()) else if (inside(xml, styles).none { it.name == "style" }) out.setRange(styles.start, styles.end, FadeIn.STYLES.trim())
        if (parts.none { it.name == "fadein_settings" }) out.insert(styles?.start ?: body.start, FadeIn.OWN.trimStart())
        return out.toString()
    }

    private class Body(val xml: String, val part: Raw, doc: XmlElement, was: String, from: List<Int>, script: String) {
        val paras = inside(xml, part).filter { it.name == "para" }
        val read = paras.map { Xml.parse(xml.substring(it.start, it.end)) }
        val capitals = FadeIn.capitals(doc)
        val lines = script.split('\n')
        val elements = Fountain.classify(script)
        val old = lined(was.split('\n'), Fountain.classify(was), from)
        val new = lined(lines, elements, null)
        val dual = FadeIn.firstOfTwo(lines, elements)
        /** Whether this file writes a parenthetical's brackets down (Fade In Access doesn't). */
        val brackets = read.filter { FadeIn.styleOf(it) == "Parenthetical" }.map { p -> p.elements("text").joinToString("") { it.text }.trim() }
            .any { it.startsWith("(") }

        fun lined(text: List<String>, es: List<Element>, from: List<Int>?): List<Line> {
            val out = mutableListOf<Line>()
            var last = -2
            for (i in text.indices) {
                if (es[i] !in FileUpdate.WRITTEN) continue
                val key = FileUpdate.key(text[i], es[i])
                if (key.length <= 2) continue
                val para = from?.getOrNull(i) ?: -1
                out += Line(key, es[i], para, if (para >= 0 && out.lastOrNull()?.para == para) out.last().row + 1 else 0, last != i - 1, i)
                last = i
            }
            return out
        }

        /** Finds each of Nitrate's lines in the file: where it was, where it was moved from, or what it was changed from. */
        fun match() {
            val a = LineDiff.align(old.map { it.key }, new.map { it.key })
            val used = BooleanArray(old.size)
            fun take(o: Int, n: Int, same: Boolean) { new[n].was = old[o]; new[n].same = same; used[o] = true }
            a.forEachIndexed { o, n -> if (n >= 0) take(o, n, true) }
            // Moved: a line long enough to be known by its words, and those around it that came along.
            val loose = old.indices.filter { !used[it] }.groupBy { old[it].key }
            fun moves(o: Int, n: Int) = o in old.indices && n in new.indices && !used[o] && new[n].was == null && old[o].key == new[n].key
            for (n in new.indices) {
                if (new[n].was != null || new[n].key.length < KNOWN) continue
                val o = loose[new[n].key]?.firstOrNull { !used[it] } ?: continue
                take(o, n, true)
                var d = 1; while (moves(o + d, n + d)) { take(o + d, n + d, true); d++ }
                d = 1; while (moves(o - d, n - d)) { take(o - d, n - d, true); d++ }
            }
            // Changed: between two lines that stayed, the most alike of what went and what came.
            var po = 0; var pn = 0
            for ((o, n) in a.withIndex().filter { it.value >= 0 }.map { it.index to it.value } + (old.size to new.size)) {
                alike((po until o).filter { !used[it] }, (pn until n).filter { new[it].was == null }) { x, y -> take(x, y, false) }
                po = o + 1; pn = n + 1
            }
        }

        fun alike(os: List<Int>, ns: List<Int>, take: (Int, Int) -> Unit) {
            if (os.isEmpty() || ns.isEmpty() || os.size.toLong() * ns.size > 40_000) return
            val ow = os.map { words(old[it].key) }; val nw = ns.map { words(new[it].key) }
            val best = Array(os.size + 1) { FloatArray(ns.size + 1) }
            fun score(i: Int, j: Int): Float {
                val x = old[os[i]]; val y = new[ns[j]]
                if (x.key[0] != y.key[0]) return 0f
                val left = ow[i].toMutableList()
                val alike = 2f * nw[j].count { left.remove(it) } / (ow[i].size + nw[j].size)
                return if (alike >= 0.3f) alike else if (x.key[0] == 'H' || x.key[0] == 'C') 0.05f else 0f
            }
            for (i in os.indices.reversed()) for (j in ns.indices.reversed()) {
                val s = score(i, j)
                best[i][j] = maxOf(best[i + 1][j], best[i][j + 1], if (s > 0f) s + best[i + 1][j + 1] else 0f)
            }
            var i = 0; var j = 0
            while (i < os.size && j < ns.size) {
                val s = score(i, j)
                if (s > 0f && best[i][j] == s + best[i + 1][j + 1]) { take(os[i], ns[j]); i++; j++ } else if (best[i][j] == best[i + 1][j]) i++ else j++
            }
        }

        private fun words(key: String) = key.drop(2).lowercase().split(' ')

        fun write(): String? {
            match()
            // Lines of Nitrate's that make one paragraph of the file's.
            val groups = mutableListOf<MutableList<Line>>()
            for ((i, l) in new.withIndex()) {
                val now = groups.lastOrNull()
                val last = now?.last()
                val p = l.was?.para
                val split = l.gap && !(l.same && l.was!!.gap)
                val joins = last != null && l.e == last.e && !split && when {
                    p != null -> now.lastOrNull { it.was != null }?.was?.let { it.para == p && it.row < l.was!!.row } == true
                    l.e == Element.ACTION -> true
                    else -> now.any { it.was != null } && new.getOrNull(i + 1)?.was?.para == now.last { it.was != null }.was!!.para
                }
                if (joins) now.add(l) else groups += mutableListOf(l)
            }
            val said = old.map { it.para }.toSet()
            val count = old.groupingBy { it.para }.eachCount()
            val kept = groups.mapNotNull { g -> g.firstOrNull { it.was != null }?.was?.para }.toSet()
            // What says nothing (blank lines, pictures) stays after what it stood after. A blank line whose paragraph went goes with it.
            val silent = mutableMapOf<Int, MutableList<Int>>()
            var before = -1
            var gone = false
            for (p in paras.indices) when {
                p in kept -> { before = p; gone = false }
                p in said -> gone = true
                !gone || !plain(p) -> silent.getOrPut(before) { mutableListOf() } += p
            }
            val out = mutableListOf<String>()
            fun quiet(p: Int) = silent.remove(p)?.forEach { out += raw(it) }
            quiet(-1)
            val written = mutableSetOf<Int>()
            var changed = false
            var speaker = -1
            for (g in groups) {
                val p = g.firstOrNull { it.was != null }?.was?.para
                val whole = p != null && p !in written && g.all { it.same } && g.size == count[p]
                var para = if (whole) raw(p!!) else { changed = true; build(p, g, again = p in written) }
                if (g.first().e == Element.CHARACTER) {
                    if (g.first().at in dual) {
                        para = styled(para, "dualdialogue")
                        // It speaks beside the next one now, not beside the one before.
                        if (speaker >= 0) out[speaker] = styled(out[speaker], "dualdialogue", on = false)
                    }
                    speaker = out.size
                } else if (g.first().e != Element.DIALOGUE && g.first().e != Element.PARENTHETICAL && g.first().e != Element.LYRIC) speaker = -1
                if (broken(g.first().at)) para = styled(para, "pagebreakbefore")
                out += para
                if (p != null && written.add(p)) quiet(p)
            }
            silent.values.flatten().sorted().forEach { out += raw(it) }
            if (!changed && out == paras.map { xml.substring(it.start, it.end) }) return null
            return "<paragraphs>\n    " + out.joinToString("\n    ") + "\n  </paragraphs>"
        }

        /** Whether Nitrate's script breaks the page just before its line [at]. */
        fun broken(at: Int): Boolean {
            var i = at - 1
            while (i >= 0 && (elements[i] == Element.BLANK || elements[i] == Element.PAGE_BREAK)) { if (elements[i] == Element.PAGE_BREAK) return true; i-- }
            return false
        }

        fun raw(p: Int) = xml.substring(paras[p].start, paras[p].end)
        fun plain(p: Int) = read[p].attributes.isEmpty() && read[p].children.none { it is XmlElement && it.name != "style" && it.name != "text" }

        /** The paragraph [g] makes: [p] with other words, or a new one ([again]: p's own is written already, this is cut from it). */
        fun build(p: Int?, g: List<Line>, again: Boolean): String {
            val e = g.first().e
            val was = p?.let { rows(read[it]) }
            val caps = p != null && FadeIn.styleOf(read[p]) in capitals
            val open = if (p != null) was!!.flatten().firstOrNull()?.c == '(' else brackets
            val marks = mutableListOf<Mark>()
            var row = -1
            for (l in g) {
                var now: List<ScreenplayPdf.StyledChar> = ScreenplayPdf.emphasis(FadeIn.plain(ScreenplayPdf.clean(lines[l.at]).trim(), l.e))
                if (l.e == Element.PARENTHETICAL && !open) {
                    if (now.firstOrNull()?.c == '(') now = now.drop(1)
                    if (now.lastOrNull()?.c == ')') now = now.dropLast(1)
                }
                val full = l.was?.let { w -> was?.withIndex()?.filter { r -> r.value.any { !it.c.isWhitespace() } }?.getOrNull(w.row)?.index }
                if (marks.isNotEmpty()) {
                    // Empty lines inside the paragraph stay.
                    val breaks = if (full != null && row in 0 until full) full - row else 1
                    repeat(breaks) { marks += Mark('\n', marks.last().attrs) }
                }
                marks += woven(full?.let { was!![it] }.orEmpty(), now, caps)
                if (full != null) row = full
            }
            val text = runs(marks)
            if (p == null) {
                val style = when (e) {
                    Element.SCENE_HEADING -> "Scene Heading"; Element.CHARACTER -> "Character"; Element.PARENTHETICAL -> "Parenthetical"
                    Element.DIALOGUE, Element.LYRIC -> "Dialogue"; Element.TRANSITION -> "Transition"; else -> "Action"
                }
                return "<para><style basestyle=\"$style\"${if (e == Element.CENTERED) " align=\"center\"" else ""}/>$text</para>"
            }
            return withText(raw(p), text, again)
        }
    }

    /** The file's words a [now] line shares with what it [was] keep all they had; new ones look like those before them. */
    private fun woven(was: List<Mark>, now: List<ScreenplayPdf.StyledChar>, caps: Boolean, plain: Boolean = true): List<Mark> {
        fun <T> words(of: List<T>, c: (T) -> Char): List<List<T>> = buildList<MutableList<T>> {
            for (x in of) if (isNotEmpty() && c(x).isLetterOrDigit() && c(last().last()).isLetterOrDigit()) last() += x else add(mutableListOf(x))
        }
        fun norm(s: String): String = (if (caps) s.uppercase() else s).map { when (it) { '’', '‘' -> '\''; '“', '”' -> '"'; '\u00A0' -> ' '; else -> it } }.joinToString("")
        val a = words(was) { it.c }
        val b = words(now) { it.c }
        val from = IntArray(b.size) { -1 }
        LineDiff.align(a.map { w -> norm(w.map { it.c }.joinToString("")) }, b.map { w -> norm(w.map { it.c }.joinToString("")) }).forEachIndexed { i, j -> if (j >= 0) from[j] = i }
        fun look(m: Mark?) = m?.attrs.orEmpty().filterKeys { it !in OF_THE_WORD }
        fun as_(attrs: Map<String, String>, c: ScreenplayPdf.StyledChar): Map<String, String> {
            var out = attrs
            for ((k, on) in listOf("bold" to c.bold, "italic" to c.italic, "underline" to c.underline)) if (on != (out[k] == "1") && (plain || on)) out = if (on) out + (k to "1") else out - k
            return out
        }
        val out = mutableListOf<Mark>()
        for ((j, word) in b.withIndex()) {
            val w = from[j].takeIf { it >= 0 }?.let { a[it] }
            if (w != null && w.size == word.size) word.forEachIndexed { k, c -> out += Mark(w[k].c, as_(w[k].attrs, c)) }
            else word.forEach { c -> out += Mark(c.c, as_(look(out.lastOrNull() ?: was.firstOrNull()), c)) }
        }
        return out
    }

    /** The words of a paragraph, line by line. */
    private fun rows(p: XmlElement): List<List<Mark>> {
        val rows = mutableListOf(mutableListOf<Mark>())
        for (t in p.elements("text")) for (c in t.text.replace("\r\n", "\n").replace("\t", "")) if (c == '\n') rows += mutableListOf<Mark>() else rows.last() += Mark(c, t.attributes)
        return rows.map { r -> r.dropWhile { it.c == ' ' }.dropLastWhile { it.c == ' ' } }
    }

    private fun runs(marks: List<Mark>): String {
        if (marks.isEmpty()) return "<text></text>"
        val out = StringBuilder()
        var i = 0
        while (i < marks.size) {
            val attrs = marks[i].attrs
            val end = (i until marks.size).firstOrNull { marks[it].attrs != attrs } ?: marks.size
            out.append("<text")
            attrs.forEach { (k, v) -> out.append(' ').append(k).append("=\"").append(Xml.escape(v).replace("\n", "&#xA;")).append('"') }
            out.append('>').append(Xml.escape(marks.subList(i, end).map { it.c }.joinToString(""))).append("</text>")
            i = end
        }
        return out.toString()
    }

    /** [para] saying [text]; [bare] is a second one cut from it, which takes its style and none of its notes. */
    private fun withText(para: String, text: String, bare: Boolean): String {
        val tag = Xml.tagEnd(para, 0)!!
        val out = StringBuilder(if (bare) "<para>" else para.substring(0, tag + 1))
        var put = false
        for (c in children(para, tag + 1, para.lastIndexOf("</"))) {
            if (c.name == "text" || c.name == "image") {
                if (!put) out.append(text)
                put = true
                if (c.name == "text") continue
            }
            if (!bare || c.name == "style") out.append(para, c.start, c.end)
        }
        if (!put) out.append(text)
        return out.append("</para>").toString()
    }

    /** [para] with its style's [attribute] [on]. */
    private fun styled(para: String, attribute: String, on: Boolean = true): String {
        val tag = Xml.tagEnd(para, 0)!!
        val style = children(para, tag + 1, para.lastIndexOf("</")).firstOrNull { it.name == "style" } ?: return if (!on) para else para.substring(0, tag + 1) + "<style $attribute=\"1\"/>" + para.substring(tag + 1)
        val at = style.start + "<style".length
        val end = Xml.tagEnd(para, style.start)!!.let { if (para[it - 1] == '/') it - 1 else it }
        val had = Regex("\\s$attribute\\s*=\\s*(\"[^\"]*\"|'[^']*')").find(para.substring(at, end))
        if ((had != null && had.value.any { it == '1' }) == on) return para
        val rest = para.substring(at, end).let { s -> if (had != null) s.removeRange(had.range) else s }
        return para.substring(0, at) + rest.trimEnd() + (if (on) " $attribute=\"1\"" else "") + para.substring(end)
    }

    private fun title(xml: String, part: Raw, was: String, script: String, base: String?, name: String): String? {
        if (base == null) return null
        fun fields(text: String) = FadeIn.parseTitlePage(text.split('\n'), Fountain.classify(text)).filter { it.first.isNotEmpty() }.groupBy({ it.first }, { it.second }).mapValues { it.value.joinToString("\n") }
        val now = fields(script); val before = fields(base); val there = fields(was)
        val set = now.filter { (k, v) -> v != before[k] && before[k] == there[k] && !(k == "Title" && before[k] == null && v == name) }
        if (set.isEmpty()) return null
        fun chars(v: String) = v.split('\n').map { ScreenplayPdf.emphasis(it.trim()) }
        val done = mutableSetOf<String>()
        val paras = if (xml[part.end - 2] == '/') emptyList() else inside(xml, part)
        val out = paras.mapNotNull { c ->
            val raw = xml.substring(c.start, c.end)
            val p = Xml.parse(raw)
            val field = p.attr("bookmark").takeIf { c.name == "para" && it in set } ?: return@mapNotNull raw
            if (!done.add(field)) return@mapNotNull null
            val had = rows(p)
            val marks = mutableListOf<Mark>()
            chars(set.getValue(field)).forEachIndexed { i, l ->
                if (i > 0) marks += Mark('\n', marks.lastOrNull()?.attrs.orEmpty())
                marks += woven(had.getOrNull(i) ?: had.first(), l, caps = false, plain = false)
            }
            withText(raw, runs(marks), bare = false)
        } + (set.keys - done).map { k ->
            val marks = mutableListOf<Mark>()
            chars(set.getValue(k)).forEachIndexed { i, l -> if (i > 0) marks += Mark('\n', emptyMap()); marks += woven(emptyList(), l, caps = false) }
            "<para bookmark=\"$k\"><style basestyle=\"Normal Text\"/>${runs(marks)}</para>"
        }
        return "<titlepage>\n    " + out.joinToString("\n    ") + "\n  </titlepage>"
    }

    private fun inside(s: String, r: Raw): List<Raw> = Xml.tagEnd(s, r.start)!!.let { t -> if (s[t - 1] == '/') emptyList() else children(s, t + 1, s.lastIndexOf("</", r.end - 1)) }

    /** The elements directly in [s] between [from] and [to], and where each is. */
    private fun children(s: String, from: Int, to: Int): List<Raw> {
        val out = mutableListOf<Raw>()
        var i = from; var depth = 0; var start = 0; var name = ""
        while (true) {
            i = s.indexOf('<', i)
            if (i < 0 || i >= to) return out
            when {
                s.startsWith("<!--", i) -> i = s.indexOf("-->", i) + 3
                s.startsWith("<![CDATA[", i) -> i = s.indexOf("]]>", i) + 3
                s.startsWith("<?", i) || s.startsWith("<!", i) -> i = s.indexOf('>', i) + 1
                s.startsWith("</", i) -> { i = s.indexOf('>', i) + 1; if (--depth == 0) out += Raw(name, start, i) }
                else -> {
                    val end = Xml.tagEnd(s, i)!!
                    if (depth == 0) { start = i; name = s.substring(i + 1, end).takeWhile { !it.isWhitespace() && it != '/' } }
                    if (s[end - 1] == '/') { if (depth == 0) out += Raw(name, start, end + 1) } else depth++
                    i = end + 1
                }
            }
        }
    }

    /** What belongs to a word itself, never to one written beside it. */
    private val OF_THE_WORD = setOf("revision", "revision_by", "tag_label", "tag_category", "link")
    /** A key this long is known by its words when it turns up elsewhere. */
    private const val KNOWN = 14
}
