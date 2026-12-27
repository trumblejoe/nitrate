package dev.nitrate.core.writing

/**
 * Which lines of a script changed since an earlier copy, for revision marks and comparing with a
 * draft. Lines are matched the way patience diff does it: lines found once in both copies anchor
 * the match (screenplay lines are mostly unique), the stretches between them are matched again,
 * and short stretches with no unique line fall back to a longest common subsequence.
 */
object LineDiff {
    /** Stretches up to this many line pairs are matched exactly; longer ones without anchors count as changed. */
    private const val EXACT_LIMIT = 40_000

    /**
     * Indexes of [now]'s lines that are new or changed since [before]. Where lines were only
     * removed, the line after the gap (or before it, at the end) is marked, so a cut still shows.
     * Lines are compared without trailing spaces.
     */
    fun changed(before: List<String>, now: List<String>): Set<Int> {
        val a = before.map { it.trimEnd() }
        val b = now.map { it.trimEnd() }
        val out = HashSet<Int>()
        match(a, 0, a.size, b, 0, b.size, out)
        return out
    }

    /** For each of [a]'s lines the line of [b] it's matched with, or -1; matches never cross. Matched as [changed] does, spaces included. */
    fun align(a: List<String>, b: List<String>): IntArray {
        val out = IntArray(a.size) { -1 }
        align(a, 0, a.size, b, 0, b.size, out)
        return out
    }

    private fun align(a: List<String>, aLo0: Int, aHi0: Int, b: List<String>, bLo0: Int, bHi0: Int, out: IntArray) {
        var aLo = aLo0; var aHi = aHi0; var bLo = bLo0; var bHi = bHi0
        while (aLo < aHi && bLo < bHi && a[aLo] == b[bLo]) out[aLo++] = bLo++
        while (aLo < aHi && bLo < bHi && a[aHi - 1] == b[bHi - 1]) out[--aHi] = --bHi
        if (aLo == aHi || bLo == bHi) return
        val inA = (aLo until aHi).groupBy { a[it] }
        val inB = (bLo until bHi).groupBy { b[it] }
        val anchors = increasing((aLo until aHi).mapNotNull { i ->
            val j = inB[a[i]]?.singleOrNull() ?: return@mapNotNull null
            if (inA.getValue(a[i]).size == 1) intArrayOf(i, j) else null
        })
        if (anchors.isNotEmpty()) {
            var pa = aLo; var pb = bLo
            for ((i, j) in anchors) {
                align(a, pa, i, b, pb, j, out)
                out[i] = j
                pa = i + 1; pb = j + 1
            }
            align(a, pa, aHi, b, pb, bHi, out)
            return
        }
        val n = aHi - aLo; val m = bHi - bLo
        if (n.toLong() * m > EXACT_LIMIT) return
        val len = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            len[i][j] = if (a[aLo + i] == b[bLo + j]) len[i + 1][j + 1] + 1 else maxOf(len[i + 1][j], len[i][j + 1])
        }
        var i = 0; var j = 0
        while (i < n && j < m) when {
            a[aLo + i] == b[bLo + j] -> out[aLo + i++] = bLo + j++
            len[i + 1][j] >= len[i][j + 1] -> i++
            else -> j++
        }
    }

    fun changed(before: String, now: String): Set<Int> = changed(before.split('\n'), now.split('\n'))

    private fun match(a: List<String>, aLo0: Int, aHi0: Int, b: List<String>, bLo0: Int, bHi0: Int, out: MutableSet<Int>) {
        var aLo = aLo0; var aHi = aHi0; var bLo = bLo0; var bHi = bHi0
        while (aLo < aHi && bLo < bHi && a[aLo] == b[bLo]) { aLo++; bLo++ }
        while (aLo < aHi && bLo < bHi && a[aHi - 1] == b[bHi - 1]) { aHi--; bHi-- }
        if (aLo == aHi && bLo == bHi) return
        if (bLo == bHi) { removedAt(bLo, b.size, out); return }
        if (aLo == aHi) { for (j in bLo until bHi) out += j; return }

        // Lines appearing exactly once on each side, in an order both sides agree on.
        val countA = HashMap<String, Int>(); val posA = HashMap<String, Int>()
        for (i in aLo until aHi) { countA[a[i]] = (countA[a[i]] ?: 0) + 1; posA[a[i]] = i }
        val countB = HashMap<String, Int>(); val posB = HashMap<String, Int>()
        for (j in bLo until bHi) { countB[b[j]] = (countB[b[j]] ?: 0) + 1; posB[b[j]] = j }
        val pairs = ArrayList<IntArray>()
        for (i in aLo until aHi) {
            val line = a[i]
            if (line.isBlank() || countA[line] != 1 || countB[line] != 1) continue
            pairs += intArrayOf(i, posB.getValue(line))
        }
        val anchors = increasing(pairs)
        if (anchors.isEmpty()) {
            exact(a, aLo, aHi, b, bLo, bHi, out)
            return
        }
        var pa = aLo; var pb = bLo
        for (p in anchors) {
            match(a, pa, p[0], b, pb, p[1], out)
            pa = p[0] + 1; pb = p[1] + 1
        }
        match(a, pa, aHi, b, pb, bHi, out)
    }

    /** The longest run of pairs increasing on both sides (patience sorting), in order. */
    private fun increasing(pairs: List<IntArray>): List<IntArray> {
        if (pairs.isEmpty()) return emptyList()
        val tails = ArrayList<Int>()
        val prev = IntArray(pairs.size) { -1 }
        for ((k, p) in pairs.withIndex()) {
            var lo = 0; var hi = tails.size
            while (lo < hi) {
                val mid = (lo + hi) / 2
                if (pairs[tails[mid]][1] < p[1]) lo = mid + 1 else hi = mid
            }
            if (lo > 0) prev[k] = tails[lo - 1]
            if (lo == tails.size) tails += k else tails[lo] = k
        }
        val out = ArrayList<IntArray>()
        var k = tails.last()
        while (k >= 0) { out += pairs[k]; k = prev[k] }
        return out.reversed()
    }

    /** A longest common subsequence for a short stretch; a long one with nothing in common is all changed. */
    private fun exact(a: List<String>, aLo: Int, aHi: Int, b: List<String>, bLo: Int, bHi: Int, out: MutableSet<Int>) {
        val n = aHi - aLo; val m = bHi - bLo
        if (n.toLong() * m > EXACT_LIMIT) { for (j in bLo until bHi) out += j; return }
        val len = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) for (j in m - 1 downTo 0) {
            len[i][j] = if (a[aLo + i] == b[bLo + j]) len[i + 1][j + 1] + 1 else maxOf(len[i + 1][j], len[i][j + 1])
        }
        var i = 0; var j = 0
        var removed = false
        while (i < n || j < m) {
            when {
                i < n && j < m && a[aLo + i] == b[bLo + j] -> {
                    if (removed) { removedAt(bLo + j, b.size, out); removed = false }
                    i++; j++
                }
                // Removals first, so a line replaced by another is marked once, as the new line.
                j < m && (i == n || len[i][j + 1] > len[i + 1][j]) -> { out += bLo + j; j++; removed = false }
                else -> { removed = true; i++ }
            }
        }
        if (removed) removedAt(bLo + m, b.size, out)
    }

    private fun removedAt(j: Int, size: Int, out: MutableSet<Int>) {
        if (size == 0) return
        out += if (j < size) j else size - 1
    }
}
