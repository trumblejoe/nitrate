package dev.nitrate.core.nights

import dev.nitrate.core.words.joinedAll
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.diary.DiaryEntry
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.WatchGroup
import kotlinx.serialization.Serializable

/**
 * Movie night ("Tonight", docs/features/partners.md): who's here, how long there is
 * and the mood; Nitrate deals three picks from the library ([Deal]), everyone votes ([Votes]), the
 * winner plays through the guards. Guests' queue ([QueuedTitle]) feeds the deal. Everything here
 * is platform-neutral; the Companion (feature `nights`) holds a night for votes and guests.
 */

/** How long there is. "About": a pick may run [SLACK] over. */
@Serializable
enum class NightTime(val minutes: Int?, val label: Words) {
    HALF_HOUR(30, words("night_time_half_hour")),
    HOUR(60, words("night_time_hour")),
    TWO_HOURS(120, words("night_time_two_hours")),
    ALL_NIGHT(null, words("night_time_all_night"));

    /** The most a pick may run, null for no limit. */
    val limitMs: Long? get() = minutes?.let { (it * 60_000L * (1 + SLACK)).toLong() }

    fun fits(ms: Long): Boolean = limitMs?.let { ms <= it } ?: true

    companion object {
        const val SLACK = 0.15
        /** All night still deals at most this many parts of a show in one pick. */
        const val MOST_PARTS = 4
    }
}

/**
 * The rough mood, from a title's genres and tags (Jellyfin's own words, matched without case). Not
 * the TV's mood scenes, which are page backdrops. [ANYTHING] takes everything.
 */
@Serializable
enum class Mood(val label: Words, private val genres: Set<String>, private val tags: Set<String>, private val never: Set<String> = emptySet()) {
    ANYTHING(words("mood_anything"), emptySet(), emptySet()),
    LIGHT(words("mood_light"), setOf("comedy", "animation", "family"), setOf("funny", "light", "lighthearted", "sitcom"), setOf("horror", "war")),
    GRIPPING(words("mood_gripping"), setOf("thriller", "crime", "mystery", "suspense"), setOf("suspense", "heist", "twist", "detective")),
    SCARY(words("mood_scary"), setOf("horror"), setOf("horror", "ghost", "haunted", "slasher", "supernatural")),
    BIG(words("mood_big"), setOf("action", "adventure", "science fiction", "sci-fi & fantasy", "action & adventure", "war"), setOf("blockbuster", "superhero", "explosion", "space")),
    THOUGHTFUL(words("mood_thoughtful"), setOf("drama", "documentary", "history"), setOf("philosophical", "biography", "based on true story", "character study")),
    FEEL_GOOD(words("mood_feel_good"), setOf("family", "romance", "music", "musical"), setOf("feel-good", "heartwarming", "friendship", "uplifting"), setOf("horror", "war"));

    /** Whether [item] (or, for an episode, its show's [showGenres]) fits this mood. */
    fun fits(item: MediaItem, showGenres: List<String> = emptyList()): Boolean {
        if (this == ANYTHING) return true
        val g = (item.genres + showGenres).map { it.lowercase() }.toSet()
        if (g.any { it in never }) return false
        val t = item.tags.map { it.lowercase() }
        return g.any { it in genres } || t.any { it in tags }
    }
}

/**
 * The oldest age a pick may be rated for, on the age scale every country's ratings share
 * (core `family/RatingScale`: Jellyfin's own list, Nitrate's table for the rest: "PG-13" 13, "TV-MA" 17,
 * "15" 15, "FSK 16" 16). [ANY] lets everything in; under a limit an unrated title is left out, as the
 * Family lock and the guest rules do.
 */
/**
 * How much having watched a title before keeps it out of the deal, for everyone here (the host's choice, every app).
 * The Companion counts everyone here, the host included, and says only which titles stay and which nobody has
 * watched; alone or without it, it goes by the host's own Watched. [wire] is what's sent to the Companion.
 */
@Serializable
enum class WatchedBefore(val wire: String, val label: Words) {
    /** Only what nobody here has watched. */
    UNWATCHED_ONLY("unwatched_only", words("nights_watched_unwatched_only")),
    /** What no more than half of those here have watched: one heavy watcher can't empty the deal. */
    MOSTLY_UNWATCHED("mostly_unwatched", words("nights_watched_mostly_unwatched")),
    /** Anything; what nobody here has watched is dealt first. */
    REWATCHES("rewatches", words("nights_watched_rewatches"));

    /** Whether a title the host alone has [played] stays, going by the host's own Watched (alone, or without the Companion). */
    fun keepsAlone(played: Boolean): Boolean = this == REWATCHES || !played

    companion object {
        val DEFAULT = MOSTLY_UNWATCHED
        /** The choice's heading on the picker. */
        val heading: Words get() = words("nights_watched_before")
    }
}

/**
 * One of the host's own playlists under way, for the deal: its [name], the entry it carries on with ([next], carrying
 * the playlist so playing it is a sitting) and the entries after that not reached yet ([ahead], held back).
 */
data class PlaylistUnderWay(val name: String, val next: MediaItem, val ahead: Set<String>)

/** The deal narrowed by the Companion for everyone here: the titles that stay (in order) and those nobody here has watched. */
data class NarrowedDeal(val keep: List<String>, val fresh: Set<String>)

@Serializable
enum class AgeLimit(val maxAge: Int?, val label: Words) {
    ANY(null, words("age_limit_any")),
    ALL_AGES(0, words("age_limit_all_ages")),
    SEVEN(7, words("age_limit_up_to", 7)),
    TEN(10, words("age_limit_up_to", 10)),
    THIRTEEN(13, words("age_limit_up_to", 13)),
    SIXTEEN(16, words("age_limit_up_to", 16));

    /** Whether a title rated [rating] (its own, else its show's) fits, by [scale]. */
    fun fits(rating: String?, scale: dev.nitrate.core.family.RatingScale): Boolean {
        val max = maxAge ?: return true
        val age = scale.ageOf(rating) ?: return false
        return age <= max
    }
}

/** Someone in the room. Guests have no account ([id] is the guest's own id on the night). */
@Serializable
data class NightPerson(val id: String, val name: String, val kind: Kind) {
    @Serializable
    enum class Kind {
        /** Signed in on this TV and ticked. */
        HERE,
        /** From the host's watch groups, said yes on their phone. */
        JOINED,
        /** Asked on their phone, not answered yet: not counted until they join. */
        WAITING,
        /** No account: scanned the code. */
        GUEST,
    }

    /** Counted for "nobody here has watched it" (accounts only: a guest has no history). */
    val hasHistory get() = kind == Kind.HERE || kind == Kind.JOINED
    val votes get() = kind != Kind.WAITING
}

/**
 * Something that may be dealt: [parts] in watching order from where it would start (a film is one;
 * a show its next parts nobody here has seen). [groupId] when it's a watch group's title dealt at
 * the group's next part ([GroupPlace]); the rest are reasons it might suit the room.
 */
data class Candidate(
    val parts: List<MediaItem>,
    val groupId: String? = null,
    val groupName: Words? = null,
    /** The group's title holding [parts] (a show, playlist, collection or film), with [groupId]. */
    val groupTitleId: String? = null,
    /** "Because you watched …": the title it came from. */
    val because: String? = null,
    /** The next film in a collection the host has started: the collection's name. */
    val collection: String? = null,
    /** A show's genres, for an episode's mood. */
    val showGenres: List<String> = emptyList(),
    /** A show's age rating, for an episode that has none of its own. */
    val showRating: String? = null,
    /** How well it suits everyone here, from the Companion (0 none, 1 best; never names anyone). */
    val roomFit: Double = 0.0,
    /** Nobody here has watched it (false: a rewatch for someone, dealt after the rest). */
    val fresh: Boolean = true,
    /** The next title in one of the host's own playlists under way: the playlist's name (its first part carries the playlist, so playing it is a sitting). */
    val playlist: String? = null,
) {
    val first: MediaItem get() = parts.first()
    /** The rating it goes by: its own, else its show's. */
    val rating: String? get() = first.officialRating?.takeIf { it.isNotBlank() } ?: showRating

    /** The title it belongs to: a show's id for an episode, else its own. */
    val titleId: String get() = first.seriesId ?: first.id
}

/** A title added to tonight's queue, by a guest or someone here. [ups] counts its votes. */
@Serializable
data class QueuedTitle(val id: String, val name: String, val addedBy: String?, val ups: Int = 0, val addedAtMs: Long = 0)

/** One of the three dealt. [parts] what it plays, in order, fitting the time. */
data class Pick(
    val parts: List<MediaItem>,
    val why: Words,
    val groupId: String? = null,
    val fromQueue: Boolean = false,
    /** The group's title it's part of, with [groupId] (for "Watching in the same room"). */
    val groupTitleId: String? = null,
) {
    val item: MediaItem get() = parts.first()
    val id: String get() = item.id
    val runtimeMs: Long get() = parts.sumOf { it.runtimeMs ?: 0L }
    /** The title as cards name it: a show's name for an episode ("The Bear"), else its own. */
    val title: String get() = item.displayTitle

    /** "S2:E1 · 1h 42m · then S2:E2, S2:E3" or "1h 56m · 2016": never an episode's name (it may spoil). */
    val facts: Words get() = listOfNotNull<Any>(
        item.takeIf { it.isEpisode }?.let { "S${it.seasonNumber ?: "?"}:E${it.indexNumber ?: "?"}" },
        runtimeMs.takeIf { it > 0 }?.let { dev.nitrate.core.model.formatRuntime(it) },
        item.productionYear?.takeIf { !item.isEpisode }?.toString(),
        item.officialRating?.takeIf { !item.isEpisode },
        then,
    ).joinedAll()

    /** "Group · Tommy" for a group's part ([groups]: the user's), else "Individual" (core `Viewing`). */
    fun viewing(groups: List<WatchGroup>): Words =
        with(dev.nitrate.core.partners.GroupIds) { groups.firstOrNull { it.id == groupId } ?: groups.firstOrNull { same(it.id, groupId) } }?.let { dev.nitrate.core.partners.Viewing.group(it) } ?: dev.nitrate.core.partners.Viewing.INDIVIDUAL

    /** "then S2:E2, S2:E3" for a show's further parts; null for one part. */
    val then: Words? get() = parts.drop(1).takeIf { it.isNotEmpty() }?.let { rest -> words("night_then", rest.joinToString(", ") { "S${it.seasonNumber ?: "?"}:E${it.indexNumber ?: "?"}" }) }
}

/** What the host likes, from their own diary: each genre's lean, -1 (rated low) to 1 (rated high). */
data class Taste(val genres: Map<String, Double> = emptyMap()) {
    fun of(item: MediaItem, showGenres: List<String> = emptyList()): Double {
        val scores = (item.genres + showGenres).mapNotNull { genres[it.lowercase()] }
        return if (scores.isEmpty()) 0.0 else scores.average()
    }

    companion object {
        /** Rated entries only (1–10, half stars); a genre needs two ratings to lean. */
        fun of(entries: List<DiaryEntry>): Taste {
            val byGenre = mutableMapOf<String, MutableList<Int>>()
            entries.forEach { e -> e.rating?.let { r -> e.genres.forEach { byGenre.getOrPut(it.lowercase()) { mutableListOf() } += r } } }
            return Taste(byGenre.filterValues { it.size >= 2 }.mapValues { (_, rs) -> ((rs.average() - 5.5) / 4.5).coerceIn(-1.0, 1.0) })
        }
    }
}

object Deal {
    const val COUNT = 3

    /**
     * Three picks (fewer when the library can't fill them): the most-voted queued title that fits
     * the time and [age] takes the first place, then the best [candidates] that fit the time, [mood] and [age], one
     * per title. [dealtBefore] (Deal again) go last. [seed] varies the order a little each deal.
     * [queued] gives a queued title's parts (null when it can't be played here).
     */
    fun deal(
        candidates: List<Candidate>,
        time: NightTime,
        mood: Mood,
        taste: Taste = Taste(),
        queue: List<QueuedTitle> = emptyList(),
        queued: (QueuedTitle) -> Candidate? = { null },
        dealtBefore: Set<String> = emptySet(),
        seed: Int = 0,
        age: AgeLimit = AgeLimit.ANY,
        scale: dev.nitrate.core.family.RatingScale = dev.nitrate.core.family.RatingScale.BUILT_IN,
    ): List<Pick> {
        val picks = mutableListOf<Pick>()
        val titles = mutableSetOf<String>()
        Queue.ordered(queue).firstNotNullOfOrNull { q ->
            queued(q)?.let { fitted(it, time) }?.takeIf { it.first.id !in dealtBefore && age.fits(it.rating, scale) }?.let { q to it }
        }?.let { (q, c) ->
            picks += Pick(c.parts, words("nights_why_queue", q.addedBy ?: words("night_a_guest")), c.groupId, fromQueue = true, groupTitleId = c.groupTitleId)
            titles += c.titleId
        }
        picks += ranked(candidates, time, mood, taste, dealtBefore, seed, age, scale, skipTitles = titles, limit = COUNT - picks.size)
        return picks
    }

    /** How many titles Browse more shows after the three. */
    const val MORE = 60

    /**
     * Browse more: the rest of what fits the time, [mood] and [age], after [picks], in the order the
     * deal ranks them (the same [seed]), one per title, at most [MORE].
     */
    fun more(
        candidates: List<Candidate>,
        picks: List<Pick>,
        time: NightTime,
        mood: Mood,
        taste: Taste = Taste(),
        dealtBefore: Set<String> = emptySet(),
        seed: Int = 0,
        age: AgeLimit = AgeLimit.ANY,
        scale: dev.nitrate.core.family.RatingScale = dev.nitrate.core.family.RatingScale.BUILT_IN,
    ): List<Pick> = ranked(candidates, time, mood, taste, dealtBefore, seed, age, scale, skipTitles = picks.map { it.item.seriesId ?: it.item.id }.toSet(), limit = MORE)

    /**
     * [candidates] that fit, best first ([dealtBefore] last), one per title and one per collection,
     * leaving out [skipTitles], at most [limit].
     */
    private fun ranked(
        candidates: List<Candidate>, time: NightTime, mood: Mood, taste: Taste, dealtBefore: Set<String>, seed: Int,
        age: AgeLimit, scale: dev.nitrate.core.family.RatingScale, skipTitles: Set<String>, limit: Int,
    ): List<Pick> {
        val picks = mutableListOf<Pick>()
        val titles = skipTitles.toMutableSet()
        val (fresh, again) = fitting(candidates, time, mood, age, scale).partition { it.first.id !in dealtBefore }
        for (c in fresh.sortedByDescending { score(it, taste, seed) } + again.sortedByDescending { score(it, taste, seed) }) {
            if (picks.size >= limit) break
            if (!titles.add(c.titleId)) continue
            c.collection?.let { if (!titles.add("collection:$it")) { titles.remove(c.titleId); continue } }
            picks += Pick(c.parts, why(c), c.groupId, groupTitleId = c.groupTitleId)
        }
        return picks
    }

    /**
     * Whether Deal again has run out: fewer than [COUNT] titles that fit the time, [mood] and [age]
     * haven't been dealt yet tonight, so a fresh random batch should be gathered before dealing.
     */
    fun exhausted(
        candidates: List<Candidate>,
        time: NightTime,
        mood: Mood,
        dealtBefore: Set<String>,
        age: AgeLimit = AgeLimit.ANY,
        scale: dev.nitrate.core.family.RatingScale = dev.nitrate.core.family.RatingScale.BUILT_IN,
    ): Boolean = fitting(candidates, time, mood, age, scale).filter { it.first.id !in dealtBefore }.distinctBy { it.titleId }.size < COUNT

    private fun fitting(candidates: List<Candidate>, time: NightTime, mood: Mood, age: AgeLimit, scale: dev.nitrate.core.family.RatingScale) =
        candidates.mapNotNull { fitted(it, time) }.filter { mood.fits(it.first, it.showGenres) && age.fits(it.rating, scale) }

    /** [c] cut to the parts that fit [time] (at least its first), or null when even that doesn't. */
    fun fitted(c: Candidate, time: NightTime): Candidate? {
        val playable = c.parts.filter { it.isPlayable && it.kind != ItemKind.SERIES }
        if (playable.isEmpty() || !time.fits(playable.first().runtimeMs ?: 0)) return null
        var total = 0L
        val kept = playable.takeWhile { p ->
            total += p.runtimeMs ?: 0
            time.fits(total)
        }.take(if (time.minutes == null) NightTime.MOST_PARTS else Int.MAX_VALUE)
        return c.copy(parts = kept)
    }

    fun why(c: Candidate): Words = when {
        c.groupId != null -> words("nights_why_group", c.groupName ?: words("partners_party_your_group"))
        c.playlist != null -> words("nights_why_playlist", c.playlist)
        c.collection != null -> words("nights_why_collection", c.collection)
        !c.fresh -> words("nights_why_rewatch")
        c.because != null -> words("nights_why_because", c.because)
        else -> words("nights_why_unseen")
    }

    internal fun score(c: Candidate, taste: Taste, seed: Int): Double {
        val item = c.first
        var s = ((item.communityRating ?: 6.5f).toDouble() / 10.0)
        s += 1.5 * taste.of(item, c.showGenres)
        s += 1.5 * c.roomFit
        if (c.groupId != null) s += 1.2
        if (c.collection != null) s += 1.0
        if (c.because != null) s += 0.8
        if (c.playlist != null) s += 1.0
        // What someone here has watched comes after what nobody has, however well regarded.
        if (!c.fresh) s -= 3.0
        return s + jitter(item.id, seed)
    }

    /** A small, steady nudge per title and deal, so Deal again shuffles near-equals. */
    internal fun jitter(id: String, seed: Int): Double {
        var h = seed * 31 + 17
        id.forEach { h = h * 31 + it.code }
        return ((h.toLong() and 0x7fffffff) % 1000) / 1000.0 * 0.35
    }
}

/** Tonight's queue in its voted order: most ups first, then the earliest added. */
object Queue {
    fun ordered(queue: List<QueuedTitle>): List<QueuedTitle> = queue.sortedWith(compareByDescending<QueuedTitle> { it.ups }.thenBy { it.addedAtMs })
}

/** One vote each among the picks, changeable until it plays: a voter's latest counts. */
object Votes {
    /** Pick id → votes, from (voter id → the pick they chose); votes for anything else don't count. */
    fun tally(picks: List<Pick>, votes: Map<String, String>): Map<String, Int> {
        val ids = picks.map { it.id }.toSet()
        return picks.associate { it.id to 0 } + votes.values.filter { it in ids }.groupingBy { it }.eachCount()
    }

    /** The most-voted pick; a tie goes to [focusedId] when it's among the leaders, else the first dealt. */
    fun winner(picks: List<Pick>, votes: Map<String, String>, focusedId: String? = null): Pick? {
        if (picks.isEmpty()) return null
        val t = tally(picks, votes)
        val top = t.values.max()
        val leaders = picks.filter { t[it.id] == top }
        return leaders.firstOrNull { it.id == focusedId } ?: leaders.first()
    }

    /** "3 votes", "1 vote", "No votes". */
    fun words(n: Int): Words = if (n == 0) words("night_no_votes") else plural("night_votes", n, n)
}

/**
 * Where a watch group stands on one of its titles, for the room: the first part not everyone in the
 * group has watched (as a Group Watch Session picks it), never past what its schedule holds back.
 * A group's title is dealt only there, and only with another member of the group in the room.
 */
object GroupPlace {
    /** The id of the part to deal for [group] on [title], or null (all watched, or held back by the schedule). */
    fun next(group: WatchGroup, title: GroupTitle, keepUp: KeepUp): String? {
        val order = keepUp.orderIn(group.id)
        val mine = keepUp.mineIn(group.id)
        val others = keepUp.progress.filter { it.groupId == group.id }
        val first = order.firstOrNull { id -> id !in mine || others.any { id !in it.watched } } ?: return null
        val locked = title.lockedFromId?.let { order.indexOf(it) }?.takeIf { it >= 0 }
        return first.takeUnless { locked != null && order.indexOf(first) >= locked }
    }

    /** Whether someone from [group] other than the host is in the room ([here]: account ids). */
    fun memberHere(group: WatchGroup, here: Set<String>): Boolean = group.others.any { it.id in here }

    /** The members of [group] in the room, the host included: who a Group play counts for ("Watching in the same room"). */
    fun present(group: WatchGroup, here: Set<String>, hostId: String): Set<String> = group.others.map { it.id }.filter { it in here }.toSet() + hostId
}
