package dev.nitrate.core.nights

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.english
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.pages.ItemQuery
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.KeepUp
import dev.nitrate.core.partners.PartnerProgress
import dev.nitrate.core.partners.PartnersInfo
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.writing.UserRef
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import dev.nitrate.core.words.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NightCandidatesTest {
    private val min = 60_000L
    private fun film(id: String, played: Boolean = false) = MediaItem(id, "Film $id", ItemKind.MOVIE, runtimeMs = 100 * min, user = UserState(played = played))
    private fun ep(id: String, show: String, e: Int, played: Boolean = false) =
        MediaItem(id, "Ep $id", ItemKind.EPISODE, runtimeMs = 30 * min, seriesId = show, seriesName = show, seasonNumber = 1, indexNumber = e, user = UserState(played = played))

    private val bear = (1..5).map { ep("bear$it", "bear", it) }
    private val loki = (1..5).map { ep("loki$it", "loki", it, played = it <= 2) }
    /** A show nobody has started whose watch order opens with a special placed before season 1. */
    private val prequel = listOf(ep("pre1", "pre", 1), ep("pre2", "pre", 2), ep("pre0", "pre", 1).copy(seasonNumber = 0, airsBeforeSeason = 1, airsBeforeEpisode = 1))
    private val alien = listOf(film("alien1", played = true), film("alien2"), film("alien3"))
    private val queries = mutableListOf<ItemQuery>()

    private val server: MediaServer = run {
        val unused = java.lang.reflect.Proxy.newProxyInstance(MediaServer::class.java.classLoader, arrayOf(MediaServer::class.java)) { _, m, _ -> error("not used: ${m.name}") } as MediaServer
        object : MediaServer by unused {
            override suspend fun queryItems(query: ItemQuery): List<MediaItem> {
                queries += query
                return if (query.types == listOf(ItemKind.MOVIE)) listOf(film("a"), film("b"), film("alien2"))
                else listOf(MediaItem("bear", "The Bear", ItemKind.SERIES), MediaItem("loki", "Loki", ItemKind.SERIES, genres = listOf("Comedy")), MediaItem("pre", "Prequel", ItemKind.SERIES))
            }
            override suspend fun allEpisodes(seriesId: String) = (bear + loki + prequel).filter { it.seriesId == seriesId }
            override suspend fun getItem(id: String) = (bear + loki + alien).first { it.id == id }
            override suspend fun recentlyWatched(limit: Int) = listOf(alien[0])
            override suspend fun collectionsOf(itemId: String) = if (itemId == "alien1") listOf(MediaItem("set", "Alien Collection", ItemKind.BOX_SET)) else emptyList()
            override suspend fun titleItems(titleId: String) = when (titleId) { "set" -> alien; "loki" -> loki; "bear" -> bear; else -> emptyList() }
        }
    }

    private val group = WatchGroup("g", "bear", "The Bear", listOf(UserRef("tommy", "Tommy")), 0, ownRecord = setOf("bear1", "bear2"),
        titleList = listOf(GroupTitle("bear", "The Bear")))
    private val partners = PartnersInfo(listOf(group), emptyList(), emptyList())
    private val standings = mapOf("bear" to KeepUp("bear", bear.map { it.id }, emptySet(), listOf(PartnerProgress("g", "tommy", "Tommy", setOf("bear1"), "bear1", "bear2")),
        own = mapOf("g" to setOf("bear1", "bear2"))))

    @Test fun aGroupsShowIsOnlyDealtAtItsPlaceWithAMemberHere() = runBlocking {
        val without = NightCandidates.gather(server, partners, standings, here = setOf("kim"))
        assertFalse(without.any { it.first.seriesId == "bear" }, "nobody from the group here: not dealt at all, not even alone")
        val with = NightCandidates.gather(server, partners, standings, here = setOf("tommy"))
        val g = with.single { it.groupId == "g" }
        assertEquals("bear2", g.first.id, "the first part not everyone in the group has watched")
        assertEquals(listOf("bear2", "bear3", "bear4", "bear5"), g.parts.map { it.id })
        assertEquals("Tommy", g.groupName?.english())
    }

    @Test fun ownCandidatesComeFromTheLibraryNextUpAndCollections() = runBlocking {
        val all = NightCandidates.gather(server, partners, standings, here = emptySet(), becauseOf = mapOf("a" to "Arrival"))
        assertEquals("Arrival", all.single { it.first.id == "a" }.because)
        assertEquals("Alien Collection", all.single { it.first.id == "alien2" }.collection, "the next film of a collection started, once")
        assertEquals("loki3", all.single { it.first.seriesId == "loki" }.first.id)
        assertEquals(listOf("Comedy"), all.single { it.first.seriesId == "loki" }.showGenres)
        assertEquals(listOf("loki3", "loki4", "loki5"), all.single { it.first.seriesId == "loki" }.parts.map { it.id }, "its next parts come along, no further request")
        assertEquals("pre0", all.single { it.first.seriesId == "pre" }.first.id, "a show not started opens where its watch order does: the special placed before season 1")
        assertTrue(queries.all { it.limit <= NightCandidates.FILMS }, "a handful, never the whole library")
    }

    @Test fun aDealtShowIsFilledOutWithItsNextParts() = runBlocking {
        val pick = Pick(listOf(loki[2]), Words.plain("why"))
        val filled = NightCandidates.filledOut(server, listOf(pick), NightTime.HOUR).single()
        assertEquals(listOf("loki3", "loki4"), filled.parts.map { it.id })
    }

    @Test fun fromDealsOnlyFromTheLibrariesTicked() = runBlocking {
        val films = MediaItem("lib-films", "Films", ItemKind.LIBRARY, collection = dev.nitrate.core.model.CollectionKind.MOVIES)
        val kids = MediaItem("lib-kids", "Kids", ItemKind.LIBRARY, collection = dev.nitrate.core.model.CollectionKind.MOVIES)
        queries.clear()
        val onlyFilms = NightCandidates.gather(server, partners, standings, here = setOf("tommy"), from = listOf(films, kids))
        assertEquals(listOf("lib-films", "lib-kids"), queries.map { it.libraryId }, "each film library asked, no shows")
        assertTrue(onlyFilms.none { it.first.isEpisode }, "no TV library ticked: no episodes, a group's neither")
        assertTrue(onlyFilms.none { it.collection != null }, "a collection's next film can sit anywhere: only when dealing from every library")
    }
}

