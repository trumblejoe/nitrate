package dev.nitrate.core.playlists

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * One playlist in a stack: [name] is what tells it from the others ("Release order"), [difference] says in
 * a line how what's in it differs. [entries] is everything in it as its own record has it (`PlaylistPlaying.entries`);
 * null while that isn't known (still being read, or it couldn't be).
 */
data class PlaylistVersion(val playlist: MediaItem, val name: String, val entries: List<MediaItem>?, val difference: Words? = null) {
    val status: PlaylistStatus? = entries?.takeIf { it.isNotEmpty() }?.let(PlaylistPlaces::progress)
    /** When it was last played from, if ever. */
    val lastPlayedMs: Long? = entries?.let(PlaylistPlaces::lastPlayedMs)
    /** What carries on in it, once it's been played from; null when it hasn't, or it's finished. */
    val carryOn: MediaItem? = entries?.takeIf { lastPlayedMs != null }?.let(PlaylistPlaces::nextUp)
    val runtimeMs: Long = entries.orEmpty().sumOf { it.runtimeMs ?: 0L }
}

/** The playlists that are versions of one another as one tile; a playlist with no other versions is a stack of itself. */
data class PlaylistStack(val name: String, val versions: List<PlaylistVersion>) {
    val several: Boolean get() = versions.size > 1

    /** The one being watched: played from last, and not finished. */
    val watching: PlaylistVersion? = versions.filter { it.carryOn != null }.maxByOrNull { it.lastPlayedMs ?: 0L }

    /** What Play starts: the one being watched, else the first. */
    val front: PlaylistVersion get() = watching ?: versions.first()

    /** The stack as one card: the first playlist with a picture ([hasPicture]) under the stack's name, tagged as all of them are. */
    fun card(hasPicture: (MediaItem) -> Boolean): MediaItem {
        val face = versions.firstOrNull { hasPicture(it.playlist) } ?: versions.first()
        return face.playlist.copy(
            name = name, tags = versions.flatMap { it.playlist.tags }.distinctBy { it.lowercase() },
            user = face.playlist.user.copy(isFavorite = versions.any { it.playlist.user.isFavorite }),
        )
    }

    fun holds(playlistId: String) = versions.any { it.playlist.id == playlistId }
}

/**
 * Puts playlists that are versions of one series together (Marvel in release order, in chronological order,
 * the Sacred Timeline), by their names and what's in them, and says how each differs.
 */
object PlaylistStacks {
    /**
     * [playlists] as stacks, each where its first playlist was. [contents]: what's in each, by playlist id, for
     * those known (a music playlist's is empty). Those in [apart] are never put with others.
     */
    fun of(playlists: List<MediaItem>, contents: Map<String, List<MediaItem>>, apart: Set<String> = emptySet()): List<PlaylistStack> {
        val sets = playlists.map { p -> contents[p.id]?.mapTo(HashSet()) { it.id } }
        val bases = playlists.map { base(it.name).lowercase() }
        val firsts = playlists.map { firstWord(it.name) }
        // Joined pair by pair: the lowest place in the list stands for its stack.
        val stack = IntArray(playlists.size) { it }
        for (a in playlists.indices) for (b in a + 1 until playlists.size) {
            if (stack[a] == stack[b] || playlists[a].id in apart || playlists[b].id in apart) continue
            if (!together(bases[a], bases[b], firsts[a], firsts[b], sets[a], sets[b])) continue
            val to = minOf(stack[a], stack[b])
            val from = maxOf(stack[a], stack[b])
            for (i in stack.indices) if (stack[i] == from) stack[i] = to
        }
        return playlists.indices.groupBy { stack[it] }.toList().sortedBy { it.first }.map { (_, members) -> stackOf(members.map { playlists[it] }, contents) }
    }

    /**
     * The versions being watched, each on its own under its stack's name, the last played first: what the page
     * begins with. As Home's "Continue your playlists": played from lately ([PlaylistPlaces.ACTIVE_MS]) and not finished.
     */
    fun underWay(stacks: List<PlaylistStack>, nowMs: Long, max: Int = 12): List<PlaylistStack> =
        stacks.flatMap { s -> s.versions.filter { it.carryOn != null && (it.lastPlayedMs ?: 0L) >= nowMs - PlaylistPlaces.ACTIVE_MS }.map { PlaylistStack(s.name, listOf(it)) } }
            .sortedByDescending { it.front.lastPlayedMs ?: 0L }.take(max)

    private fun together(baseA: String, baseB: String, firstA: String, firstB: String, a: Set<String>?, b: Set<String>?): Boolean {
        val sameName = baseA.isNotEmpty() && baseA == baseB
        // Not read yet: by their names alone.
        if (a == null || b == null) return sameName
        if (a.isEmpty() || b.isEmpty()) return false
        val shared = a.count { it in b }
        if (sameName) return shared > 0
        if (firstA.isNotEmpty() && firstA == firstB && shared >= minOf(a.size, b.size) * MOSTLY) return true
        // Named differently: only when nearly everything in both is the same, and there's enough to tell by.
        return minOf(a.size, b.size) >= ENOUGH && shared >= (a.size + b.size - shared) * MOSTLY
    }

    private fun stackOf(playlists: List<MediaItem>, contents: Map<String, List<MediaItem>>): PlaylistStack {
        if (playlists.size == 1) return playlists.single().let { PlaylistStack(it.name, listOf(PlaylistVersion(it, it.name, contents[it.id]))) }
        val name = nameOf(playlists.map { it.name })
        val named = playlists.map { PlaylistVersion(it, versionName(it.name, name), contents[it.id]) }
        val against = against(named)
        val versions = named.map { v -> v.copy(difference = against?.let { difference(v, it) }) }
        return PlaylistStack(
            name,
            versions.sortedWith(
                compareByDescending<PlaylistVersion> { it.lastPlayedMs ?: 0L }
                    .thenByDescending { it.playlist.id == against?.playlist?.id }
                    .thenByDescending { it.entries?.size ?: 0 },
            ),
        )
    }

    // ---- Names ----

    /** What a version is called after (or before) its series' name, longest first. */
    private val VERSION_WORDS = listOf(
        "sacred timeline order", "sacred timeline", "chronological timeline", "chronological order", "chronological", "chronology", "timeline order", "timeline",
        "theatrical release order", "release date order", "release order", "release date", "release", "air date order", "airing order", "air order", "broadcast order",
        "story order", "watch order", "viewing order", "machete order", "complete order", "complete", "essentials", "essential episodes", "essential",
        "films only", "movies only", "shows only", "episodes only", "with shorts", "with specials",
    ) // English on purpose: words matched in playlists' own names
    /** Left at the end once those are gone ("Marvel in Chronological Order", "MCU: The Sacred Timeline"). */
    private val JOINING = listOf(" in", " the", ": the") // English on purpose: words matched in playlists' own names
    private const val EDGES = " -–—:·|,/()[]"

    /** [name] without the words that say which version it is ("Marvel (Release Order)" → "Marvel"); the name itself when that leaves nothing. */
    internal fun base(name: String): String {
        var left = name.trim { it in EDGES }
        var again = true
        while (again) {
            again = false
            if (VERSION_WORDS.any { it.equals(left, ignoreCase = true) }) break
            for (w in VERSION_WORDS) {
                val cut = when {
                    left.length <= w.length -> null
                    left.endsWith(w, ignoreCase = true) && !left[left.length - w.length - 1].isLetterOrDigit() -> left.dropLast(w.length).trim { it in EDGES }.let { cut -> JOINING.firstOrNull { cut.endsWith(it, ignoreCase = true) }?.let { cut.dropLast(it.length) } ?: cut }
                    left.startsWith(w, ignoreCase = true) && !left[w.length].isLetterOrDigit() -> left.drop(w.length)
                    else -> null
                }?.trim { it in EDGES } ?: continue
                if (cut.isEmpty()) continue
                left = cut
                again = true
                break
            }
        }
        return left
    }

    private fun wordsOf(name: String) = name.split(' ').filter { w -> w.any(Char::isLetterOrDigit) }

    private fun plainWord(word: String) = word.filter(Char::isLetterOrDigit).lowercase()

    /** The word a name starts with, past "The", for telling whether two could be the same series. */
    private fun firstWord(name: String): String = wordsOf(base(name)).map(::plainWord).firstOrNull { it != "the" }.orEmpty()

    /** A stack's name: the series' where they all have it, else the words they all start with, else the one most of them have. */
    private fun nameOf(names: List<String>): String {
        val bases = names.map(::base)
        if (bases.all { it.equals(bases.first(), ignoreCase = true) }) return bases.first()
        val split = bases.map(::wordsOf)
        val same = split.first().indices.takeWhile { i -> split.all { s -> i < s.size && plainWord(s[i]) == plainWord(split.first()[i]) } }.size
        val start = split.first().take(same).joinToString(" ").trim { it in EDGES }
        if (start.isNotEmpty() && !start.equals("the", ignoreCase = true)) return start
        return bases.groupBy { it.lowercase() }.values.maxBy { it.size }.first()
    }

    /** [name] without the stack's own name in it; whole when that leaves nothing. */
    private fun versionName(name: String, stack: String): String {
        val at = name.indexOf(stack, ignoreCase = true)
        if (at < 0) return name
        val before = name.take(at).trim { it in EDGES }
        val after = name.drop(at + stack.length).trim { it in EDGES }
        // In the middle of a word ("Batman" in "Batmania"): not the series' name.
        if (name.getOrNull(at + stack.length)?.isLetterOrDigit() == true) return name
        return listOf(before, after).filter { it.isNotEmpty() }.joinToString(" ").replaceFirstChar { it.uppercase() }.ifEmpty { name }
    }

    // ---- What's different ----

    /** The version the others are described against: the one whose titles most others have too, else the biggest. */
    private fun against(versions: List<PlaylistVersion>): PlaylistVersion? {
        val known = versions.filter { !it.entries.isNullOrEmpty() }
        val sets = known.associate { v -> v.playlist.id to v.entries.orEmpty().mapTo(HashSet()) { it.id } }
        return known.maxWithOrNull(
            compareBy<PlaylistVersion> { v -> known.count { sets[it.playlist.id] == sets[v.playlist.id] } }
                .thenBy { it.entries.orEmpty().size }.thenBy { inReleaseOrder(it.entries.orEmpty()) },
        )
    }

    private fun difference(version: PlaylistVersion, against: PlaylistVersion): Words? {
        val own = version.entries?.takeIf { it.isNotEmpty() } ?: return null
        val order = orderOf(version)
        val starts = words("plversion_starts", CatchUps.short(own.first()))
        if (version.playlist.id == against.playlist.id) return listOfNotNull(order, starts).joined(Words.plain(" "))
        val base = against.entries.orEmpty()
        val ownIds = own.mapTo(HashSet()) { it.id }
        val baseIds = base.mapTo(HashSet()) { it.id }
        val more = own.filter { it.id !in baseIds }
        val fewer = base.filter { it.id !in ownIds }
        if (more.isEmpty() && fewer.isEmpty()) {
            if (own.map { it.id } == base.map { it.id }) return words("plversion_same", against.name)
            return listOf(words("plversion_same_titles", against.name), order ?: words("plversion_other_order"), starts).joined(Words.plain(" "))
        }
        return listOfNotNull(
            more.takeIf { it.isNotEmpty() }?.let { adds(it) },
            fewer.takeIf { it.isNotEmpty() }?.let { leavesOut(it) },
            order?.takeIf { it != orderOf(against) },
        ).joined(Words.plain(" "))
    }

    /** How a version is ordered, where that can be told: by its titles' dates, else by its name. */
    private fun orderOf(version: PlaylistVersion): Words? = when {
        inReleaseOrder(version.entries.orEmpty()) -> words("plversion_by_release")
        STORY.any { version.playlist.name.contains(it, ignoreCase = true) } -> words("plversion_by_story")
        else -> null
    }

    private val STORY = listOf("chronolog", "timeline", "story order") // English on purpose: words matched in playlists' own names

    /** Whether they're in the order they came out, but for the odd one (dates in a library are not always right). */
    internal fun inReleaseOrder(entries: List<MediaItem>): Boolean {
        val dates = entries.mapNotNull { it.premiereDateMs }
        if (dates.size < 3 || dates.size < entries.size * MOSTLY) return false
        return dates.zipWithNext().count { (a, b) -> b < a } <= (dates.size - 1) * ODD_ONES
    }

    private fun adds(items: List<MediaItem>): Words = when {
        items.all { it.kind == ItemKind.MOVIE } -> plural("plversion_adds_films", items.size, items.size)
        items.all { it.kind == ItemKind.EPISODE } -> plural("plversion_adds_episodes", items.size, items.size)
        else -> plural("plversion_adds_titles", items.size, items.size)
    }

    private fun leavesOut(items: List<MediaItem>): Words = when {
        items.all { it.kind == ItemKind.MOVIE } -> plural("plversion_leaves_films", items.size, items.size)
        items.all { it.kind == ItemKind.EPISODE } -> plural("plversion_leaves_episodes", items.size, items.size)
        else -> plural("plversion_leaves_titles", items.size, items.size)
    }

    /** This much of two playlists the same makes them versions of one another. */
    private const val MOSTLY = 0.6
    /** With names that have nothing in common, neither may be shorter than this. */
    private const val ENOUGH = 5
    private const val ODD_ONES = 0.03
}
