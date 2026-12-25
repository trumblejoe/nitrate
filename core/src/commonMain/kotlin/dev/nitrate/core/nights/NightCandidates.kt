package dev.nitrate.core.nights

import dev.nitrate.core.MediaServer
import dev.nitrate.core.episodes.UpNext
import dev.nitrate.core.model.CollectionKind
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.pages.ItemQuery
import dev.nitrate.core.pages.QuerySort
import dev.nitrate.core.pages.WatchFilter
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnersInfo
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/**
 * What a movie night may deal, from the host's own library and what Nitrate already knows, asked
 * only when a deal is wanted and kept light (CLAUDE.md "Server load"): a random handful of films
 * and shows the host hasn't finished (each from its place in watch order), the next film of collections they've
 * started, and each watch group's next part where someone else from the group is here.
 * A title held by one of the host's groups is only ever dealt as that group's ([GroupPlace]).
 */
object NightCandidates {
    const val FILMS = 60
    const val SHOWS = 24
    const val RECENT = 5

    /** The fewest asked of each library when several share the handful. */
    const val MIN_EACH = 3

    suspend fun gather(
        server: MediaServer,
        partners: PartnersInfo?,
        standings: Map<String, KeepUp>,
        here: Set<String>,
        becauseOf: Map<String, String> = emptyMap(),
        /** The libraries to deal from (the picker's From), or null for every library. */
        from: List<MediaItem>? = null,
        /** Watched before: films the host has watched are drawn too unless it's Unwatched only (narrowing decides). */
        watched: WatchedBefore = WatchedBefore.DEFAULT,
    ): List<Candidate> = coroutineScope {
        val groups = partners?.groups.orEmpty()
        // Films from film libraries, shows from TV libraries (a mixed library has both).
        val filmLibraries = from?.filter { it.collection == CollectionKind.MOVIES || it.collection == CollectionKind.MIXED }
        val showLibraries = from?.filter { it.collection == CollectionKind.TV_SHOWS || it.collection == CollectionKind.MIXED }
        val filmsOn = filmLibraries == null || filmLibraries.isNotEmpty()
        val showsOn = showLibraries == null || showLibraries.isNotEmpty()

        /** [kind] from each of [libraries] (null: the whole library), sharing [limit] between them. */
        suspend fun query(kind: ItemKind, libraries: List<MediaItem>?, limit: Int, seen: WatchFilter = WatchFilter.UNWATCHED): List<MediaItem> {
            val ids = libraries?.map { it.id } ?: listOf(null)
            val each = (limit / ids.size.coerceAtLeast(1)).coerceAtLeast(MIN_EACH)
            return ids.flatMap { lib ->
                runCatching { server.queryItems(ItemQuery(libraryId = lib, types = listOf(kind), watched = seen, sort = QuerySort.RANDOM, limit = each)) }.getOrDefault(emptyList())
            }
        }
        val groupTitles = groups.flatMap { g -> g.titles.map { it.id } }.toSet()
        fun inAGroup(item: MediaItem) = (item.seriesId ?: item.id) in groupTitles || item.id in groupTitles

        val films = async { if (filmsOn) query(ItemKind.MOVIE, filmLibraries, FILMS, if (watched == WatchedBefore.UNWATCHED_ONLY) WatchFilter.UNWATCHED else WatchFilter.ANY) else emptyList() }
        val shows = async {
            val series = if (showsOn) query(ItemKind.SERIES, showLibraries, SHOWS) else emptyList()
            // Each show from its place in watch order (a placed special included), its next few parts with it.
            series.filterNot { it.id in groupTitles }.map { s ->
                async {
                    runCatching { UpNext.fromNext(server.allEpisodes(s.id)) }.getOrNull()?.takeIf { it.isNotEmpty() }
                        ?.let { parts -> Candidate(parts.take(NightTime.MOST_PARTS), showGenres = s.genres, showRating = s.officialRating) }
                }
            }.awaitAll().filterNotNull()
        }
        // A collection's next film can sit in any library: offered only when dealing from all of them.
        val collections = async { if (from == null) collectionNext(server) else emptyList() }
        val forGroups = async {
            groups.filter { GroupPlace.memberHere(it, here) }.flatMap { g ->
                g.titles.mapNotNull { t -> standings[t.id]?.let { k -> GroupPlace.next(g, t, k)?.let { id -> Triple(g to t.id, id, k) } } }
            }.map { (gt, id, k) ->
                val (g, titleId) = gt
                async {
                    runCatching { server.getItem(id) }.getOrNull()?.let { first ->
                        val rest = k.orderIn(g.id).let { it.drop(it.indexOf(id) + 1) }.take(NightTime.MOST_PARTS - 1)
                        // An episode's own rating is often empty: its show's stands for it (one lookup per title, only where it's needed).
                        val showRating = first.seriesId?.takeIf { first.officialRating.isNullOrBlank() }?.let { runCatching { server.getItem(it).officialRating }.getOrNull() }
                        Candidate(listOf(first) + rest.mapNotNull { r -> runCatching { server.getItem(r) }.getOrNull() }, groupId = g.id, groupName = g.label, groupTitleId = titleId, showRating = showRating)
                    }
                }
            }.awaitAll().filterNotNull().filter { c -> if (c.first.isEpisode) showsOn else filmsOn }
        }
        val fromCollections = collections.await()
        val inCollections = fromCollections.map { it.first.id }.toSet()
        val own = films.await().filterNot { inAGroup(it) || it.id in inCollections }.map { Candidate(listOf(it), because = becauseOf[it.id], fresh = !it.user.played) } +
            shows.await() + fromCollections.filterNot { inAGroup(it.first) }
        own.filterNot { it.first.user.played } + forGroups.await()
    }

    /** For a few films the host watched lately, the next film in each collection holding them that they haven't watched. */
    private suspend fun collectionNext(server: MediaServer): List<Candidate> = coroutineScope {
        val recent = runCatching { server.recentlyWatched(RECENT * 2) }.getOrDefault(emptyList()).filter { it.kind == ItemKind.MOVIE }.take(RECENT)
        recent.map { film ->
            async {
                runCatching { server.collectionsOf(film.id) }.getOrDefault(emptyList()).mapNotNull { set ->
                    val inOrder = runCatching { server.titleItems(set.id) }.getOrDefault(emptyList()).filter { it.kind == ItemKind.MOVIE }
                    val at = inOrder.indexOfFirst { it.id == film.id }
                    inOrder.drop(at + 1).firstOrNull { !it.user.played }?.takeIf { at >= 0 }?.let { Candidate(listOf(it), collection = set.name) }
                }
            }
        }.awaitAll().flatten().distinctBy { it.first.id }
    }

    /**
     * The picks of a show with only its first part known, filled out with the parts after it (one
     * request per show dealt, never for shows not dealt), then fitted to [time] again.
     */
    suspend fun filledOut(server: MediaServer, picks: List<Pick>, time: NightTime): List<Pick> = coroutineScope {
        picks.map { p ->
            async {
                val show = p.item.seriesId
                if (p.parts.size > 1 || show == null || p.groupId != null) return@async p
                val order = runCatching { server.titleItems(show) }.getOrDefault(emptyList())
                val at = order.indexOfFirst { it.id == p.id }
                if (at < 0) return@async p
                val parts = (listOf(order[at]) + order.drop(at + 1).takeWhile { !it.user.played }).take(NightTime.MOST_PARTS)
                Deal.fitted(Candidate(parts), time)?.let { p.copy(parts = it.parts) } ?: p
            }
        }.awaitAll()
    }
}
