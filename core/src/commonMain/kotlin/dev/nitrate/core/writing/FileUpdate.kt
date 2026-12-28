package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.RecordChange
import dev.nitrate.core.writing.story.RecordTypes
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.drafts

/**
 * Bringing a script up to date from a file another app saved (Fade In, Final Draft), without
 * making a new script: what the file changed since the two last agreed comes in, what was written
 * here since stays, and a passage changed in both is the writer's to choose.
 *
 * The two are compared by what each line says and is (a heading, a name, dialogue…), never by
 * Fountain's marks or blank lines, so a trip through another app's format changes nothing by
 * itself. Everything untouched keeps its own line: scene ids (and so comments and cards), notes,
 * sections, scene numbers and dual dialogue, which other apps' files may not carry.
 */
object FileUpdate {
    /** Which version of a passage goes into the script. */
    enum class Side { NITRATE, FILE, BOTH }

    /** One passage that differs: [ours] here and [theirs] in the file, as lines to show (empty: not there). */
    class Change internal constructor(
        /** The heading of the scene it's in, or null before the first. */
        val scene: String?,
        val ours: List<String>,
        val theirs: List<String>,
        /** Changed here too (or it isn't known who changed it): the writer chooses. */
        val conflict: Boolean,
        /** The script's lines it replaces, and what the file has there. */
        internal val from: Int,
        internal val to: Int,
        internal val slice: List<String>,
        internal val oursAt: List<Int>,
    )

    class Merge internal constructor(
        /** The script the changes were worked out on. */
        val text: String,
        val changes: List<Change>,
        /** False when no earlier version both came from is known, so every difference with words on both sides is a [Change.conflict]. */
        val baseKnown: Boolean,
        /** The file has so little of this script that it's probably another one. */
        val unrelated: Boolean,
        /** The file's title page says something else (this script's own is kept). */
        val titleDiffers: Boolean,
    ) {
        /** The change to [text] with [choose] deciding each passage. */
        fun apply(choose: (Change) -> Side): TextOperation = write(this, choose)
    }

    private class Said(val at: Int, val key: String, val heading: Boolean)

    private class Parsed(val lines: List<String>, val units: List<Said>, val bodyStart: Int, val title: List<String>)

    private val SPACES = Regex("""\s+""")
    private val CONTD = Regex("""\(\s*CONT[’']?D\.?\s*\)""", RegexOption.IGNORE_CASE)
    private val INLINE_NOTE = Regex("""\[\[(?!scene:).*?]]""")

    /** What a line says and is, the same however an app writes it down. */
    internal fun key(line: String, e: Element): String {
        val plain = FadeIn.plain(ScreenplayPdf.clean(Outline.stripMarkers(line)).trim(), e)
        val styled = StringBuilder()
        for (c in ScreenplayPdf.emphasis(plain)) {
            val ch = when (c.c) { '’', '‘' -> '\''; '“', '”' -> '"'; '\u00A0' -> ' '; else -> c.c }
            if (!ch.isWhitespace()) {
                if (c.bold) styled.append('\u0001')
                if (c.italic) styled.append('\u0002')
                if (c.underline) styled.append('\u0003')
            }
            styled.append(ch)
        }
        val said = styled.toString().replace("…", "...").replace("—", "--").replace(SPACES, " ").trim()
        return when (e) {
            Element.SCENE_HEADING -> "H:" + said.uppercase()
            Element.CHARACTER -> "C:" + said.replace(CONTD, "").replace(SPACES, " ").trim().uppercase()
            Element.TRANSITION -> "T:" + said.uppercase()
            Element.PARENTHETICAL -> "P:$said"
            // Fade In has no lyrics, and centering may not survive the trip.
            Element.DIALOGUE, Element.LYRIC -> "D:$said"
            else -> "A:$said"
        }
    }

    internal val WRITTEN = setOf(
        Element.SCENE_HEADING, Element.ACTION, Element.CENTERED, Element.CHARACTER, Element.PARENTHETICAL,
        Element.DIALOGUE, Element.LYRIC, Element.TRANSITION,
    )

    private fun parse(text: String): Parsed {
        val lines = text.split('\n')
        val elements = Fountain.classify(text)
        val body = elements.indexOfFirst { it != Element.TITLE_PAGE }.let { if (it < 0) lines.size else it }
        val units = lines.indices.filter { elements[it] in WRITTEN }
            .map { Said(it, key(lines[it], elements[it]), elements[it] == Element.SCENE_HEADING) }
            .filter { it.key.length > 2 } // only a note on the line: nothing of it is in another app's file
        // The title page's values, whatever each app calls their fields.
        val title = lines.take(body).map { it.trim().substringAfter(": ", it.trim().removeSuffix(":").let { v -> if (it.trim().endsWith(":")) "" else v }) }
            .map { it.replace(SPACES, " ").trim() }.filter { it.isNotEmpty() }.sorted()
        return Parsed(lines, units, body, title)
    }

    /**
     * What updating [text] from [file] (as Fountain) would change, counted from whichever of
     * [bases] (earlier versions the two may both come from) is closest to the file.
     */
    fun compare(text: String, file: String, bases: List<String>): Merge {
        val ours = parse(text)
        val theirs = parse(file.replace("\r\n", "\n").replace('\r', '\n'))
        val t = theirs.units.map { it.key }
        val o = ours.units.map { it.key }
        // The version the file grew out of: the one it differs least from.
        val base = bases.distinct().map { b -> parse(b).units.map { it.key } }.filter { it.isNotEmpty() }
            .map { b -> b to LineDiff.align(b, t) }
            .minByOrNull { (b, a) -> b.size + t.size - 2 * a.count { it >= 0 } }
            ?.takeIf { (b, a) -> a.count { it >= 0 } * 2 >= minOf(b.size, t.size) }

        /** Places all agree on: (line of ours, line of the file), and the base's between them. */
        val anchors = mutableListOf<IntArray>()
        if (base != null) {
            val (b, toTheirs) = base
            val toOurs = LineDiff.align(b, o)
            for (i in b.indices) if (toOurs[i] >= 0 && toTheirs[i] >= 0) anchors += intArrayOf(toOurs[i], toTheirs[i], i)
        } else {
            LineDiff.align(o, t).forEachIndexed { i, j -> if (j >= 0) anchors += intArrayOf(i, j, -1) }
        }
        anchors += intArrayOf(o.size, t.size, base?.first?.size ?: -1)

        val changes = mutableListOf<Change>()
        var po = -1; var pt = -1; var pb = -1
        for ((no, nt, nb) in anchors) {
            val oHere = o.subList(po + 1, no)
            val tHere = t.subList(pt + 1, nt)
            val bHere = base?.first?.subList(pb + 1, nb)
            val differs = oHere != tHere
            // Nothing new in the file here: this script's own version stands. With no version to
            // count from, what only this script has stays too, since nothing says it was cut.
            val fileUntouched = if (bHere != null) tHere == bHere else tHere.isEmpty()
            if (differs && !fileUntouched) {
                val from = if (po < 0) ours.bodyStart else ours.units[po].at + 1
                val to = if (no < ours.units.size) ours.units[no].at else ours.lines.size
                val tFrom = if (pt < 0) theirs.bodyStart else theirs.units[pt].at + 1
                val tTo = if (nt < theirs.units.size) theirs.units[nt].at else theirs.lines.size
                val oursAt = (po + 1 until no).map { ours.units[it].at }
                changes += Change(
                    scene = ours.units.subList(0, po + 1).lastOrNull { it.heading }?.let { shown(ours.lines[it.at]) },
                    ours = oursAt.map { shown(ours.lines[it]) },
                    theirs = (pt + 1 until nt).map { shown(theirs.lines[theirs.units[it].at]) },
                    conflict = if (bHere != null) oHere != bHere else oHere.isNotEmpty(),
                    from = from, to = to, slice = theirs.lines.subList(tFrom, tTo).map { Outline.stripMarkers(it) }, oursAt = oursAt,
                )
            }
            po = no; pt = nt; pb = nb
        }
        val shared = LineDiff.align(o, t).count { it >= 0 }
        return Merge(
            text, changes, baseKnown = base != null,
            unrelated = o.isNotEmpty() && t.isNotEmpty() && shared * 4 < minOf(o.size, t.size),
            titleDiffers = theirs.title.isNotEmpty() && theirs.title != ours.title,
        )
    }

    /** Whether the two say the same, however each app writes it down. */
    fun same(a: String, b: String, ignoreCase: Boolean = false): Boolean {
        fun said(text: String) = parse(text).units.map { if (ignoreCase) it.key.uppercase() else it.key }
        return said(a) == said(b)
    }

    /** How much of the shorter of two scripts is in the other too, from 0 to 1. */
    fun likeness(a: String, b: String): Float {
        val x = parse(a).units.map { it.key }
        val y = parse(b).units.map { it.key }
        return if (x.isEmpty() || y.isEmpty()) 0f else LineDiff.align(x, y).count { it >= 0 } / minOf(x.size, y.size).toFloat()
    }

    private fun shown(line: String) = Outline.stripMarkers(line).trim()

    private fun write(m: Merge, choose: (Change) -> Side): TextOperation {
        val lines = m.text.split('\n')
        val elements = Fountain.classify(m.text)
        val taken = m.changes.map { it to choose(it) }.filter { it.second != Side.NITRATE }
        val replaced = taken.filter { it.second == Side.FILE }

        // Headings taken out here and found again in the file keep their scene id (and number), so
        // a scene moved or renamed in the other app keeps its comments and card.
        fun headingKey(line: String) = key(line, Element.SCENE_HEADING)
        val leaving = replaced.flatMap { (c, _) -> c.oursAt.filter { elements[it] == Element.SCENE_HEADING } }
            .filter { Outline.markerRanges(lines[it]).isNotEmpty() }.toMutableList()
        val slices = taken.map { (c, _) -> c.slice.toMutableList() }
        val headings = taken.indices.flatMap { n ->
            val e = Fountain.classify("\n" + slices[n].joinToString("\n") + "\n").drop(1)
            slices[n].indices.filter { e[it] == Element.SCENE_HEADING }.map { n to it }
        }.toMutableList()
        fun give(old: Int, place: Pair<Int, Int>) {
            val (n, i) = place
            val number = Fountain.SCENE_NUMBER.find(Outline.stripMarkers(lines[old]))?.value?.trimEnd()
            val marker = lines[old].substring(Outline.markerRanges(lines[old]).first()).trim()
            val bare = slices[n][i].trimEnd()
            slices[n][i] = bare + (number?.takeIf { Fountain.SCENE_NUMBER.find(bare) == null } ?: "") + " " + marker
        }
        for (old in leaving.toList()) {
            val place = headings.firstOrNull { (n, i) -> headingKey(slices[n][i]) == headingKey(lines[old]) } ?: continue
            give(old, place)
            headings -= place; leaving -= old
        }
        // Renamed: the same number of headings came and went in one passage.
        for ((n, pair) in taken.withIndex()) {
            val (c, side) = pair
            if (side != Side.FILE) continue
            val gone = leaving.filter { it in c.oursAt }
            val came = headings.filter { it.first == n }
            if (gone.size == came.size) gone.zip(came).forEach { (old, place) -> give(old, place) }
        }

        val b = TextOperation.Builder()
        var at = 0
        val starts = IntArray(lines.size + 1)
        for (i in lines.indices) starts[i + 1] = starts[i] + lines[i].length + 1
        for ((n, pair) in taken.withIndex()) {
            val (c, side) = pair
            val slice = slices[n]
            val here = lines.subList(c.from, c.to)
            val next = if (side == Side.BOTH) both(here, slice) else withKept(here, c, elements, slice)
            val start = minOf(starts[c.from], m.text.length)
            val end = minOf(starts[c.to], m.text.length)
            // Whole lines, each ending as the lines around it do; the script's last has no line break.
            val last = c.to == lines.size
            var words = next.joinToString("\n")
            if (!last && next.isNotEmpty()) words += "\n"
            if (last && c.from == lines.size && next.isNotEmpty() && m.text.isNotEmpty() && !m.text.endsWith("\n")) words = "\n" + words
            b.retain(start - at)
            if (words != m.text.substring(start, end)) b.insert(words).delete(end - start) else b.retain(end - start)
            at = end
        }
        return b.retain(m.text.length - at).build()
    }

    /** Both versions, this script's first, as paragraphs of their own. */
    private fun both(here: List<String>, slice: List<String>): List<String> {
        val first = here.dropLastWhile { it.isBlank() }
        val second = slice.dropWhile { it.isBlank() }
        val ending = if (second.lastOrNull()?.isBlank() == false && here.lastOrNull()?.isBlank() == true) listOf("") else emptyList()
        return if (first.all { it.isBlank() }) slice else first + "" + second + ending
    }

    /** The file's lines, with what other apps' files leave out (notes, sections, omitted text) kept from [here]. */
    private fun withKept(here: List<String>, c: Change, elements: List<Element>, slice: List<String>): List<String> {
        val written = c.oursAt.toSet()
        val already = slice.map { it.trim() }.toSet()
        val before = mutableListOf<String>()
        val after = mutableListOf<String>()
        val notes = mutableListOf<String>()
        for ((k, line) in here.withIndex()) {
            val i = c.from + k
            when {
                i in written -> INLINE_NOTE.findAll(line).forEach { notes += it.value }
                line.isBlank() || line.trim() in already || elements[i] == Element.PAGE_BREAK -> Unit
                written.isNotEmpty() && i < written.min() -> before += line
                else -> after += line
            }
        }
        val out = slice.toMutableList()
        // A note inside a line stays inside the line that replaces it, or stands on its own.
        if (notes.isNotEmpty()) {
            val last = out.indexOfLast { it.isNotBlank() }
            if (last >= 0) out[last] = out[last].trimEnd() + " " + notes.filter { it !in slice.joinToString("\n") }.joinToString(" ")
            else after.addAll(0, notes)
        }
        out.indices.forEach { out[it] = out[it].trimEnd() }
        fun block(kept: List<String>) = kept.flatMap { listOf(it, "") }
        if (before.isNotEmpty()) {
            val lead = out.takeWhile { it.isBlank() }
            val rest = out.drop(lead.size)
            out.clear(); out += lead.ifEmpty { listOf("") } + block(before) + rest
        }
        if (after.isNotEmpty()) {
            while (out.isNotEmpty() && out.last().isBlank()) out.removeAt(out.lastIndex)
            out += listOf("") + block(after)
        }
        return out
    }
}

/**
 * The script as it last went to or came from another app, kept with its story so any of the
 * writer's devices can tell what changed since: the last few, as a file may be older than the
 * latest export.
 */
object Exchanges {
    private const val KEPT = 4
    private const val PIECE = 40_000

    /** The versions kept, newest first. */
    fun texts(story: Story): List<String> = records(story).map { r ->
        (0 until (r["parts"]?.toIntOrNull() ?: 0)).joinToString("") { r["t$it"].orEmpty() }
    }

    /** Every earlier version a file may have grown out of: exchanges, and the writer's drafts. */
    fun bases(story: Story): List<String> = texts(story) + story.drafts().map { it.text }

    /** Notes that [text] was exported, or brought in, just now; the oldest kept makes room. */
    fun add(story: Story, text: String, newId: String): List<RecordChange> {
        val kept = records(story)
        val plain = Outline.stripMarkers(text)
        if (plain.isBlank() || texts(story).firstOrNull() == plain) return emptyList()
        val into = kept.takeIf { it.size >= KEPT }?.last()
        val pieces = plain.chunked(PIECE)
        val set = buildMap<String, String?> {
            into?.fields?.keys?.filter { it.startsWith("t") }?.forEach { put(it, null) }
            put("n", (((kept.firstOrNull()?.get("n"))?.toIntOrNull() ?: 0) + 1).toString())
            put("parts", pieces.size.toString())
            pieces.forEachIndexed { i, p -> put("t$i", p) }
        }
        return listOf(RecordChange(into?.id ?: newId, RecordTypes.EXCHANGE, set))
    }

    private fun records(story: Story) = story.records.values.filter { it.type == RecordTypes.EXCHANGE && !it.deleted }
        .sortedByDescending { it["n"]?.toIntOrNull() ?: 0 }
}
