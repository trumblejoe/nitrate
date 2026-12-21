package dev.nitrate.core.writing

import dev.nitrate.core.writing.story.Scene
import dev.nitrate.core.writing.story.Story

/**
 * English spell checking for screenplays, on the device (nothing is sent anywhere), from a word
 * list with the most common words first (the apps ship SCOWL's size-60 English list).
 *
 * What a screenplay doesn't want flagged isn't: character cues, words in capitals (names as
 * they're introduced, sounds, headings), notes, boneyard, the title page and scene markers; the
 * script's own names (characters, places, and every entry in its lists) are learned, and so are
 * the writer's own words ([extra], lower case). Possessives ('s) and hyphenated words are checked
 * by their parts; a capitalised word may be a common word starting a sentence.
 */
class SpellCheck private constructor(
    /** Lower-case words, sorted, for binary search, with their commonness (0 most common). */
    private val lower: Array<String>,
    private val rank: IntArray,
    /** Words written with capitals in the list (names, "iPhone"), as written. */
    private val cased: Set<String>,
    /** Every word as written, most common first, for suggestions. */
    private val byLength: Map<Int, List<String>>,
) {
    /** [cased] by its lower case, for suggestions. */
    private val casedLower: Map<String, String> = cased.associateBy { it.lowercase() }

    /** Whether [word] (one word, no spaces) is spelt right, with [extra] (lower case) known too. */
    fun knows(word: String, extra: Set<String> = emptySet()): Boolean {
        val w = word.replace('\u2019', '\'')
        if (w.isEmpty() || w.any { it.isDigit() }) return true
        val l = w.lowercase()
        if (l in extra) return true
        val allLower = w == l
        val capitalised = w[0].isUpperCase() && w.substring(1) == w.substring(1).lowercase()
        return when {
            allLower -> indexOf(l) >= 0
            capitalised -> indexOf(l) >= 0 || w in cased
            else -> w in cased || l in extra
        }
    }

    private fun indexOf(l: String): Int = lower.asList().binarySearch(l).let { if (it >= 0) it else -1 }

    /** The words in [text] that aren't known, as ranges of the text. */
    fun misspelled(text: String, extra: Set<String> = emptySet()): List<IntRange> {
        val out = ArrayList<IntRange>()
        val elements = Fountain.classify(text)
        var lineStart = 0
        for ((i, line) in text.split('\n').withIndex()) {
            if (elements.getOrNull(i) !in SKIPPED) checkLine(line, lineStart, extra, out)
            lineStart += line.length + 1
        }
        return out
    }

    private fun checkLine(line: String, base: Int, extra: Set<String>, out: MutableList<IntRange>) {
        // Notes ([[…]], scene markers included) and boneyard (/*…*/) in a line are left alone.
        val skip = ArrayList<IntRange>()
        for (m in INLINE_SKIP.findAll(line)) skip += m.range
        for (m in WORD.findAll(line)) {
            if (skip.any { m.range.first in it }) continue
            val word = m.value
            if (word.length < 2 || word == word.uppercase()) continue
            var start = m.range.first
            for (part in word.split('-')) {
                val bare = part.trim('\'', '\u2019').let { possessive(it) }
                if (bare.isNotEmpty() && bare != bare.uppercase() && !knows(bare, extra)) {
                    val at = part.indexOf(bare.first()).coerceAtLeast(0)
                    out += (base + start + at) until (base + start + at + bare.length)
                }
                start += part.length + 1
            }
        }
    }

    /** "Maya's" → "Maya", "dogs'" → "dogs". */
    private fun possessive(w: String): String = when {
        w.endsWith("'s") || w.endsWith("\u2019s") || w.endsWith("'S") || w.endsWith("\u2019S") -> w.dropLast(2)
        else -> w
    }

    /** Up to [max] known words close to [word] (one letter added, dropped, changed or two swapped; else two), the most common first, written in its case. */
    fun suggestions(word: String, extra: Set<String> = emptySet(), max: Int = 5): List<String> {
        val l = word.replace('\u2019', '\'').lowercase()
        if (l.isEmpty()) return emptyList()
        val ones = edits(l)
        var found = ones.filter { isWord(it) }.distinct()
        if (found.isEmpty() && l.length in 3..20) {
            // Two edits: the words one edit from [l]'s one-edit neighbours, found from words of a near length.
            found = near(l)
        }
        // Two letters swapped is the commonest slip, so those come first; then the most common words.
        val swaps = (0 until l.length - 1).map { i -> l.substring(0, i) + l[i + 1] + l[i] + l.substring(i + 2) }.toSet()
        val ranked = found.sortedWith(compareBy({ it !in swaps }, { rankOf(it) })).take(max)
        return ranked.map { matchCase(word, it) }
    }

    private fun isWord(l: String) = indexOf(l) >= 0 || l in casedLower

    private fun rankOf(l: String): Int = indexOf(l).let { if (it >= 0) rank[it] else Int.MAX_VALUE - 1 }

    /** Words within two edits of [l]: only those of a length within two are tried, so it stays quick. */
    private fun near(l: String): List<String> {
        val out = ArrayList<String>()
        for (len in (l.length - 2)..(l.length + 2)) {
            for (w in byLength[len].orEmpty()) {
                if (distanceAtMost2(l, w.lowercase())) out += w.lowercase()
                if (out.size >= 40) return out
            }
        }
        return out
    }

    private fun matchCase(original: String, word: String): String = when {
        original.isNotEmpty() && original == original.uppercase() -> word.uppercase()
        original.firstOrNull()?.isUpperCase() == true -> word.replaceFirstChar { it.uppercase() }
        else -> if (indexOf(word) >= 0) word else casedLower[word] ?: word
    }

    private fun edits(w: String): List<String> {
        val out = ArrayList<String>(w.length * 54 + 26)
        for (i in 0..w.length) {
            val a = w.substring(0, i)
            val b = w.substring(i)
            if (b.isNotEmpty()) out += a + b.substring(1)
            if (b.length > 1) out += a + b[1] + b[0] + b.substring(2)
            for (c in LETTERS) {
                if (b.isNotEmpty()) out += a + c + b.substring(1)
                out += a + c + b
            }
        }
        return out
    }

    companion object {
        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz'"
        private val WORD = Regex("""[\p{L}][\p{L}'\u2019-]*[\p{L}]|[\p{L}]""")
        private val INLINE_SKIP = Regex("""\[\[.*?]]|/\*.*?\*/""")
        private val SKIPPED = setOf(Element.CHARACTER, Element.TITLE_PAGE, Element.NOTE, Element.BONEYARD, Element.PAGE_BREAK, Element.SCENE_HEADING, Element.TRANSITION)

        /** A checker from a word list, one word a line, the most common first. */
        fun of(list: String): SpellCheck {
            val words = list.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
            val lowerRanks = HashMap<String, Int>(words.size * 2)
            val cased = HashSet<String>()
            for ((i, w) in words.withIndex()) {
                if (w == w.lowercase()) { if (w !in lowerRanks) lowerRanks[w] = i } else cased += w
            }
            val sorted = lowerRanks.keys.toTypedArray().also { it.sort() }
            val rank = IntArray(sorted.size) { lowerRanks.getValue(sorted[it]) }
            return SpellCheck(sorted, rank, cased, words.groupBy { it.length })
        }

        /** The script's own words: characters, places, every list entry's name, scene headings' places. */
        fun learned(story: Story, scenes: List<Scene>): Set<String> {
            val names = buildList {
                for (s in scenes) { addAll(s.characters); s.location?.let(::add) }
                for (list in story.lists()) for (e in story.listItems(list, scenes)) add(e.name)
            }
            return names.flatMap { n -> WORD.findAll(n).map { possessiveOf(it.value).lowercase() }.toList() }.toSet()
        }

        private fun possessiveOf(w: String) = w.removeSuffix("'s").removeSuffix("\u2019s").removeSuffix("'S").removeSuffix("\u2019S")

        /** Whether [a] and [b] are at most two edits apart (insertions, deletions, changes, swaps). */
        internal fun distanceAtMost2(a: String, b: String): Boolean {
            if (kotlin.math.abs(a.length - b.length) > 2) return false
            val n = b.length
            var prev2 = IntArray(n + 1)
            var prev = IntArray(n + 1) { it }
            var cur = IntArray(n + 1)
            for (i in 1..a.length) {
                cur[0] = i
                var best = cur[0]
                for (j in 1..n) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    var v = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + cost)
                    if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) v = minOf(v, prev2[j - 2] + 1)
                    cur[j] = v
                    if (v < best) best = v
                }
                if (best > 2) return false
                val t = prev2; prev2 = prev; prev = cur; cur = t
            }
            return prev[n] <= 2
        }
    }
}
