package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Outline

/** A change an editor applies: the whole new text and where the cursor goes. */
data class TypedEdit(val text: String, val caret: Int)

/** Suggestions for the line being typed: each option replaces [start] to [end]. */
data class Completion(val start: Int, val end: Int, val options: List<String>) {
    fun apply(text: String, option: String) = TypedEdit(text.replaceRange(start, end, option), start + option.length)
}

/**
 * Help while typing a screenplay, the way screenplay software works, for every app's editor:
 * suggestions for names, scene headings, places, times of day and transitions ([complete]); Enter
 * that leaves the blank lines Fountain needs ([afterEnter]); Tab that changes what the line is
 * ([cycle]); and line conversions that keep the blank lines right ([convert]).
 *
 * Works on the editor's own text, scene markers included (they're kept on their headings).
 */
object ScriptAssist {
    private val HEADING_PREFIX = Regex("""^(\.?\s*)(INT\.?/EXT\.?|I/E|INT|EXT|EST)[.\s]+""", RegexOption.IGNORE_CASE)
    private val MARKERS = Regex("""\s*\[\[scene:[a-z0-9]{4,16}]]""")

    // English on purpose: screenplay conventions written into the script file, like Fountain's own syntax.
    private val PREFIXES = listOf("INT. ", "EXT. ", "INT./EXT. ", "EST. ")
    private val TIMES = listOf("DAY", "NIGHT", "CONTINUOUS", "LATER", "MOMENTS LATER", "MORNING", "EVENING", "SAME") // English on purpose: screenplay conventions
    private val TRANSITIONS = listOf("CUT TO:", "FADE OUT.", "FADE TO:", "DISSOLVE TO:", "SMASH CUT TO:", "MATCH CUT TO:", "FADE IN:") // English on purpose: screenplay conventions
    private val EXTENSIONS = listOf("V.O.)", "O.S.)", "O.C.)", "CONT'D)") // English on purpose: screenplay conventions

    private class Line(val start: Int, val end: Int, val text: String) {
        val bare get() = MARKERS.replace(text, "").trim()
    }

    private fun lineAt(text: String, at: Int): Line {
        val start = if (at == 0) 0 else text.lastIndexOf('\n', at - 1) + 1
        val end = text.indexOf('\n', at).let { if (it < 0) text.length else it }
        return Line(start, end, text.substring(start, end))
    }

    private fun lineBefore(text: String, line: Line): Line? = if (line.start == 0) null else lineAt(text, line.start - 1)

    private fun lineAfter(text: String, line: Line): Line? = if (line.end >= text.length) null else lineAt(text, line.end + 1)

    private fun isUpper(s: String) = s.any { it.isLetter() } && s.none { it.isLowerCase() }

    private fun isBlank(line: Line?) = line == null || line.bare.isEmpty()

    /** A character cue being typed: after a blank line, in capitals (or forced with "@"), and not a heading or transition. */
    private fun looksLikeName(bare: String) = bare.isNotEmpty() &&
        (bare.startsWith("@") || (isUpper(bare.substringBefore('(')) && !HEADING_PREFIX.containsMatchIn(bare) && !bare.endsWith("TO:") && !bare.startsWith(">") && !bare.startsWith("!") && !bare.startsWith(".")))

    private fun nameOf(cue: String) = MARKERS.replace(cue, "").trim().removePrefix("@").removeSuffix("^").trim().substringBefore('(').trim()

    // ---- Suggestions ---------------------------------------------------------------------------

    /** What to offer at [caret] (null when nothing fits, or there's text after the cursor on its line). */
    fun complete(text: String, caret: Int, max: Int = 6): Completion? {
        if (caret < 0 || caret > text.length) return null
        val line = lineAt(text, caret)
        if (MARKERS.replace(text.substring(caret, line.end), "").isNotBlank()) return null
        val typed = text.substring(line.start, caret)
        val afterBlank = isBlank(lineBefore(text, line))
        val elements = Fountain.classify(text)
        val lines = text.split('\n')
        val here = text.substring(0, line.start).count { it == '\n' }

        // Scene headings: the place, then the time of day.
        val prefix = HEADING_PREFIX.find(typed)
        if (prefix != null && (afterBlank || typed.trimStart().startsWith("."))) {
            val rest = typed.substring(prefix.range.last + 1)
            val headings = lines.indices.filter { it != here && elements[it] == Element.SCENE_HEADING }.map { MARKERS.replace(lines[it], "").trim() }
            val dash = rest.lastIndexOf(" - ")
            return if (dash >= 0) {
                val segment = rest.substring(dash + 3)
                val used = headings.mapNotNull { h -> Fountain.SCENE_NUMBER.replace(h, "").substringAfterLast(" - ", "").trim().takeIf { it.isNotEmpty() } }
                val options = ranked(used + TIMES).filter { it.startsWith(segment, ignoreCase = true) && !it.equals(segment, ignoreCase = true) }
                options.takeIf { it.isNotEmpty() }?.let { Completion(caret - segment.length, caret, it.take(max).map { o -> matchCase(o, segment) }) }
            } else {
                val places = ranked(headings.mapNotNull { Outline.locationOf(it) })
                val options = places.filter { it.startsWith(rest, ignoreCase = true) && !it.equals(rest, ignoreCase = true) }
                options.takeIf { it.isNotEmpty() }?.let { Completion(caret - rest.length, caret, it.take(max).map { o -> matchCase(o, rest) + " - " }) }
            }
        }
        if (!afterBlank) return null

        // A fresh line after someone spoke: who's likely to speak next.
        if (typed.isEmpty()) {
            val before = lineBefore(text, line)?.let { lineBefore(text, it) }
            val inTalk = before != null && text.substring(0, before.start).count { it == '\n' }.let { elements.getOrNull(it) in setOf(Element.DIALOGUE, Element.PARENTHETICAL) }
            if (!inTalk) return null
            val next = speakers(lines, elements, here).take(3)
            return next.takeIf { it.isNotEmpty() }?.let { Completion(caret, caret, it) }
        }

        val bare = typed.trim()
        if (!isUpper(bare.removePrefix("@").ifEmpty { "A" }) && !bare.startsWith("@")) return null
        // A name's extension: "MAYA (" offers "V.O.)" and the rest.
        if ('(' in bare && looksLikeName(bare)) {
            val segment = typed.substringAfterLast('(')
            val options = EXTENSIONS.filter { it.startsWith(segment, ignoreCase = true) && it != segment }
            return options.takeIf { it.isNotEmpty() }?.let { Completion(caret - segment.length, caret, it.take(max)) }
        }
        val options = mutableListOf<String>()
        if (!bare.startsWith("@")) {
            options += PREFIXES.filter { it.startsWith(bare) && it.trim() != bare }
            if (bare.length >= 2) options += TRANSITIONS.filter { it.startsWith(bare) && it != bare }
        }
        val forced = bare.startsWith("@")
        val wanted = bare.removePrefix("@")
        options += speakers(lines, elements, here).filter { it.startsWith(wanted, ignoreCase = forced) && it != wanted }.map { if (forced) "@$it" else it }
        return options.takeIf { it.isNotEmpty() }?.let { Completion(line.start + typed.indexOf(bare), caret, it.distinct().take(max)) }
    }

    /** Most used first, keeping the first spelling of each. */
    private fun ranked(values: List<String>): List<String> {
        val counts = linkedMapOf<String, Pair<String, Int>>()
        for (v in values) {
            val key = v.uppercase()
            val c = counts[key]
            counts[key] = (c?.first ?: v) to ((c?.second ?: 0) + 1)
        }
        return counts.values.sortedByDescending { it.second }.map { it.first }
    }

    /** A suggestion in capitals unless the writer is typing in lower case. */
    private fun matchCase(option: String, typed: String) = if (typed.any { it.isLowerCase() } && typed.none { it.isUpperCase() }) option.lowercase() else option

    /**
     * Every speaker, the likeliest next first: in a conversation the one before the last speaker
     * (people take turns), then the last one, then everyone by how often they speak.
     */
    private fun speakers(lines: List<String>, elements: List<Element>, here: Int): List<String> {
        val all = lines.indices.filter { it != here && elements[it] == Element.CHARACTER }.map { nameOf(lines[it]) }.filter { it.isNotEmpty() }
        val sceneStart = (here - 1 downTo 0).firstOrNull { elements[it] == Element.SCENE_HEADING } ?: 0
        val recent = (here - 1 downTo sceneStart).filter { elements[it] == Element.CHARACTER }.map { nameOf(lines[it]) }.distinct()
        val turn = listOfNotNull(recent.getOrNull(1), recent.getOrNull(0))
        return (turn + ranked(all)).distinctBy { it.uppercase() }
    }

    // ---- Enter ---------------------------------------------------------------------------------

    /**
     * After Enter typed a line break at [caret] (the text before it was [before]): the blank lines
     * screenplays need. A name gets dialogue straight under it, a parenthetical too; dialogue,
     * action, headings and transitions get a blank line, and one after the new line when text
     * follows. Null to keep the plain line break (a blank line, the title page, mid-line).
     */
    fun afterEnter(before: String, caret: Int): TypedEdit? {
        if (caret < 0 || caret > before.length) return null
        val line = lineAt(before, caret)
        // Only at the end of a line (a scene marker after the cursor stays on its heading).
        if (MARKERS.replace(before.substring(caret, line.end), "").isNotEmpty()) return null
        if (line.bare.isEmpty()) return null
        val elements = Fountain.classify(before)
        val index = before.substring(0, line.start).count { it == '\n' }
        val element = elements.getOrNull(index) ?: return null
        val previous = lineBefore(before, line)
        val single = when {
            element == Element.TITLE_PAGE || element == Element.BONEYARD -> return null
            element == Element.PARENTHETICAL -> true
            element == Element.CHARACTER -> true
            element == Element.DIALOGUE -> false
            isBlank(previous) && looksLikeName(line.bare) -> true
            else -> false
        }
        if (single) {
            // Only the marker needs mending: the break goes after it.
            if (line.end == caret) return null
            return TypedEdit(before.substring(0, line.end) + "\n" + before.substring(line.end), line.end + 1)
        }
        val next = lineAfter(before, line)
        val after = if (next != null && next.bare.isNotEmpty()) "\n" else ""
        return TypedEdit(before.substring(0, line.end) + "\n\n" + after + before.substring(line.end), line.end + 2)
    }

    /**
     * For an editor's text change: when it was Enter alone (one line break typed at a collapsed
     * cursor), the change [afterEnter] makes instead; else null (apply the change as it came).
     */
    fun enterTyped(oldText: String, oldCaret: Int, oldHadSelection: Boolean, newText: String, newCaret: Int): TypedEdit? {
        if (oldHadSelection || newText.length != oldText.length + 1 || newCaret != oldCaret + 1) return null
        if (oldCaret !in 0..oldText.length || newText[oldCaret] != '\n') return null
        if (!newText.startsWith(oldText.substring(0, oldCaret)) || !newText.endsWith(oldText.substring(oldCaret))) return null
        return afterEnter(oldText, oldCaret)
    }

    // ---- Tab and conversions -------------------------------------------------------------------

    private val CYCLE = listOf(Element.ACTION, Element.CHARACTER, Element.SCENE_HEADING, Element.TRANSITION)

    /**
     * Tab: changes what the cursor's line is. In a speech, dialogue and parenthetical swap (an
     * empty line there gets brackets to type in); elsewhere action, character, scene heading and
     * transition take turns ([backwards] for Shift+Tab). Null when there's nothing to change.
     */
    fun cycle(text: String, caret: Int, backwards: Boolean = false): TypedEdit? {
        val line = lineAt(text, caret)
        val elements = Fountain.classify(text)
        val index = text.substring(0, line.start).count { it == '\n' }
        val previous = lineBefore(text, line)
        val previousElement = if (previous == null) null else elements.getOrNull(index - 1)
        val previousIsName = previous != null && (previousElement == Element.CHARACTER || (isBlank(previous.let { lineBefore(text, it) }) && looksLikeName(previous.bare)))
        val inSpeech = previous != null && !isBlank(previous) && (previousIsName || previousElement in setOf(Element.PARENTHETICAL, Element.DIALOGUE))
        if (line.bare.isEmpty()) {
            if (!inSpeech) return null
            return TypedEdit(text.replaceRange(line.start, line.end, "()"), line.start + 1)
        }
        val current = elements.getOrNull(index)
        if (inSpeech) return convert(text, caret, if (current == Element.PARENTHETICAL) Element.DIALOGUE else Element.PARENTHETICAL)
        val now = when {
            current == Element.SCENE_HEADING -> Element.SCENE_HEADING
            current == Element.TRANSITION -> Element.TRANSITION
            current == Element.CHARACTER || (isBlank(previous) && looksLikeName(line.bare)) -> Element.CHARACTER
            else -> Element.ACTION
        }
        val at = CYCLE.indexOf(now)
        val next = CYCLE[(at + (if (backwards) CYCLE.size - 1 else 1)) % CYCLE.size]
        return convert(text, caret, next)
    }

    /**
     * Makes the cursor's line [element] (the element buttons and Ctrl+1–6 as well as Tab), adding
     * the blank lines it needs to be read as that: before a name, heading or transition, and after
     * a heading or transition. A heading keeps its scene marker.
     */
    fun convert(text: String, caret: Int, element: Element): TypedEdit {
        val line = lineAt(text, caret)
        val marker = MARKERS.find(line.text)?.value?.trim()
        val converted = Fountain.convertLine(line.bare, element)
        val kept = if (element == Element.SCENE_HEADING && marker != null) "$converted $marker" else converted
        val needsBlankBefore = element in setOf(Element.CHARACTER, Element.SCENE_HEADING, Element.TRANSITION)
        val needsBlankAfter = element in setOf(Element.SCENE_HEADING, Element.TRANSITION)
        val before = if (needsBlankBefore && !isBlank(lineBefore(text, line))) "\n" else ""
        val after = if (needsBlankAfter && !isBlank(lineAfter(text, line))) "\n" else ""
        val newText = text.substring(0, line.start) + before + kept + after + text.substring(line.end)
        return TypedEdit(newText, line.start + before.length + converted.length)
    }
}
