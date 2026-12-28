package dev.nitrate.core.playlists

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.words

/**
 * A franchise's titles in an order to watch them (by release, by story…), kept by the Companion as a playlist
 * for each person who follows it. Chosen by [name], kept everywhere by [id], which stays when the name changes. [titles] in it, [here] of them in the user's library, [watched] in the
 * user's playlist of it: also once they stopped following it, as their place waits there; null: never followed.
 */
data class WatchOrder(
    val id: String,
    val name: String,
    val description: String? = null,
    val titles: Int = 0,
    val here: Int = 0,
    val recommended: Boolean = false,
    val following: Boolean = false,
    val playlistId: String? = null,
    val watched: Int? = null,
    /** Where its cover is (text and shapes, no artwork); null: it has none. */
    val cover: String? = null,
) {
    /** Followed before, not now. */
    val before: Boolean get() = !following && watched != null

    /** "414 titles · 412 in your library", or "412 titles". */
    val facts: List<Words> get() = listOfNotNull(plural("orders_titles", titles, titles), words("orders_here", here.toString()).takeIf { here < titles })

    /** How far the user is: "38 of 412 watched"; followed before, "Your place is kept: 61 watched". Null: nothing to say. */
    val progress: Words? get() = when {
        following -> words("orders_watched", (watched ?: 0).toString(), here.toString())
        (watched ?: 0) > 0 -> words("orders_place_kept", watched.toString())
        before -> words("orders_followed_before")
        else -> null
    }
}

/** The orders as "Your watch orders" shows them. */
data class WatchOrderShelf(val following: List<WatchOrder>, val before: List<WatchOrder>, val others: List<WatchOrder>) {
    companion object {
        fun of(orders: List<WatchOrder>): WatchOrderShelf {
            val sorted = first(orders)
            return WatchOrderShelf(sorted.filter { it.following }, sorted.filter { it.before }, sorted.filter { !it.following && !it.before })
        }

        /** The one to watch before the others, each otherwise in the order given. */
        fun first(orders: List<WatchOrder>): List<WatchOrder> = orders.sortedByDescending { it.recommended }
    }
}

/** An order as an admin sees it: [here] of [titles] in the whole library. [own]: made on this server. */
data class AdminWatchOrder(
    val id: String,
    val name: String,
    val description: String? = null,
    val titles: Int = 0,
    val here: Int = 0,
    val recommended: Boolean = false,
    /** Its playlists tell admins how many titles they lack. */
    val showMissing: Boolean = true,
    val own: Boolean = false,
    val cover: String? = null,
) {
    val missing: Int get() = titles - here

    /** "412 of 414 in your library". */
    val line: Words get() = words("orders_here_of", here.toString(), titles.toString())
}

/** A show the lists call [listed], filed under [here] in this library. */
data class ListedShow(val listed: String, val here: String)

/** The watch orders' settings, for admins. */
data class WatchOrderAdmin(
    val on: Boolean = false,
    /** The plugin that used to do this is still installed, so the Companion leaves it to that. */
    val oldPlugin: Boolean = false,
    val names: List<ListedShow> = emptyList(),
    /** Shows in the lists that weren't found here. */
    val notFound: List<String> = emptyList(),
    val orders: List<AdminWatchOrder> = emptyList(),
) {
    val own: List<AdminWatchOrder> get() = orders.filter { it.own }

    companion object {
        const val FEATURE = "watchordersadmin"
    }
}

/** What an order lacks of a show: numbers only ("S01E04-E07"), so nothing gives the story away. [here]: the show is in the library. */
data class MissingEpisodes(val show: String, val here: Boolean, val count: Int, val codes: List<String>)

data class WatchOrderDetail(val shows: List<MissingEpisodes> = emptyList(), val films: Int = 0, val breaks: Int = 0)

/** A film or show found for a list: its [line] there; a show's [seasons], null for a film. */
data class ListTitle(val line: String, val name: String, val year: Int?, val seasons: List<ListSeason>?)

data class ListSeason(val number: Int, val first: Int, val last: Int)

/** One step of a list an admin puts together. */
sealed interface ListStep {
    /** Episodes [first] to [last] of a show's [season] ([show] as its line has it, "Island (2010)"). */
    data class Episodes(val show: String, val season: Int, val first: Int, val last: Int) : ListStep

    /** A film, [line] as the file has it: its name, year and database ids. */
    data class Film(val line: String) : ListStep

    /** A break before what follows; [amount] 0: a place to stop, for as long as anyone likes. */
    data class Pause(val amount: Int, val unit: BreakUnit) : ListStep

    /** A line written by hand that has more to it than the app edits, kept as it is ([show]: whose episodes it is). */
    data class Other(val show: String?, val line: String) : ListStep

    val title: Words get() = when (this) {
        is Episodes -> Words.plain(show)
        is Film -> Words.plain(line.substringAfter(':').substringBefore('|').trim())
        is Pause -> PlaylistBreak("", "", amount, unit).name
        is Other -> Words.plain(show ?: line)
    }

    val detail: Words? get() = when (this) {
        is Episodes -> when {
            season == 0 && first == last -> words("orders_step_special", first.toString())
            season == 0 -> words("orders_step_specials", first.toString(), last.toString())
            first == last -> words("orders_step_episode", season.toString(), first.toString())
            else -> words("orders_step_episodes", season.toString(), first.toString(), last.toString())
        }
        is Film -> words("orders_step_film")
        is Pause -> null
        is Other -> show?.let { Words.plain(line) }
    }
}

/** A list of the admins' own, as its editor has it; [id] null: a new one. */
data class OwnList(val name: String = "", val description: String = "", val steps: List<ListStep> = emptyList(), val id: String? = null)

/** A list's lines read as steps, and written again ("@ Island (2010)", "S01E01-E05", "movie: …", "break: 1 week"). */
object ListSteps {
    private val EPISODES = Regex("""S(\d{1,4})E(\d{1,4})(?:-E?(\d{1,4}))?""", RegexOption.IGNORE_CASE)
    private val LENGTH = Regex("""(\d{1,3})\s*(day|week|month)s?""", RegexOption.IGNORE_CASE)

    fun read(lines: List<String>): List<ListStep> {
        var show: String? = null
        return lines.map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
            when {
                line.startsWith("@") -> { show = line.drop(1).trim(); null }
                line.startsWith("movie:", ignoreCase = true) -> ListStep.Film(line)
                line.startsWith("break:", ignoreCase = true) -> {
                    val length = line.substringAfter(':').trim()
                    val m = LENGTH.matchEntire(length)
                    when {
                        length.isEmpty() -> ListStep.Pause(0, BreakUnit.DAY)
                        m != null -> ListStep.Pause(m.groupValues[1].toInt(), BreakUnit.valueOf(m.groupValues[2].uppercase()))
                        else -> ListStep.Other(null, line)
                    }
                }
                else -> {
                    val m = EPISODES.matchEntire(line)
                    val of = show
                    if (m == null || of == null) ListStep.Other(of, line)
                    else m.groupValues[2].toInt().let { first -> ListStep.Episodes(of, m.groupValues[1].toInt(), first, m.groupValues[3].toIntOrNull() ?: first) }
                }
            }
        }
    }

    fun write(steps: List<ListStep>): List<String> = buildList {
        var show: String? = null
        steps.forEach { step ->
            val of = when (step) { is ListStep.Episodes -> step.show; is ListStep.Other -> step.show; else -> null }
            if (of != null && of != show) add("@ $of")
            show = of
            add(
                when (step) {
                    is ListStep.Episodes -> code(step)
                    is ListStep.Film -> step.line
                    is ListStep.Pause -> if (step.amount <= 0) "break:" else "break: ${step.amount} ${step.unit.name.lowercase()}${if (step.amount == 1) "" else "s"}"
                    is ListStep.Other -> step.line
                },
            )
        }
    }

    private fun code(e: ListStep.Episodes): String {
        fun two(n: Int) = n.toString().padStart(2, '0')
        return "S${two(e.season)}E${two(e.first)}" + if (e.last > e.first) "-E${two(e.last)}" else ""
    }

    /** What choosing [title] adds: the film, or the show's [season], or with none all its seasons (its specials aside). */
    fun of(title: ListTitle, season: ListSeason? = null): List<ListStep> {
        val seasons = title.seasons ?: return listOf(ListStep.Film(title.line))
        val show = title.line.removePrefix("@").trim()
        return (season?.let(::listOf) ?: seasons.filter { it.number > 0 }).map { ListStep.Episodes(show, it.number, it.first, it.last) }
    }

    fun moved(steps: List<ListStep>, from: Int, to: Int): List<ListStep> =
        if (from !in steps.indices || to !in steps.indices) steps else steps.toMutableList().apply { add(to, removeAt(from)) }
}

/** What the server is asked about watch orders (the Companion's `/Nitrate/WatchOrders`); without it, there are none. */
interface WatchOrderServer {
    /** The orders the user could follow, those of [collectionId]'s titles if given; null: watch orders aren't kept here. */
    suspend fun watchOrders(collectionId: String? = null): List<WatchOrder>? = null

    /** Follows the order [id] (which makes the user's playlist of it), or stops (which deletes it). As it now is. */
    suspend fun followOrder(id: String, on: Boolean): WatchOrder = throw UnsupportedOperationException()

    /** Whether the user's playlists of watch orders begin at their next unwatched title. */
    suspend fun ordersStartAtNext(): Boolean = false
    suspend fun setOrdersStartAtNext(on: Boolean) {}

    // ---- Admins ----

    suspend fun watchOrderAdmin(): WatchOrderAdmin? = null
    suspend fun setWatchOrdersOn(on: Boolean): WatchOrderAdmin = throw UnsupportedOperationException()
    suspend fun markOrder(id: String, recommended: Boolean? = null, showMissing: Boolean? = null) {}
    suspend fun watchOrderDetail(id: String): WatchOrderDetail = WatchOrderDetail()

    /** The show the lists call [listed] is [here] in the library; null: no longer. */
    suspend fun nameListedShow(listed: String, here: String?): WatchOrderAdmin = throw UnsupportedOperationException()

    suspend fun ownList(id: String): OwnList = throw UnsupportedOperationException()

    /** Makes [list] (no id), or changes the one with its id, its name included. */
    suspend fun saveOwnList(list: OwnList) {}
    suspend fun deleteOwnList(id: String) {}
    suspend fun listTitles(term: String): List<ListTitle> = emptyList()

    /** The user's playlist [playlistId] as a new list's beginning, and how many of its titles a list can't hold. */
    suspend fun listFromPlaylist(playlistId: String): Pair<OwnList, Int> = throw UnsupportedOperationException()
}
