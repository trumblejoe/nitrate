package dev.nitrate.core.episodes

import dev.nitrate.core.MediaServer
import dev.nitrate.core.collections.CollectionSection
import dev.nitrate.core.collections.CollectionShelf
import dev.nitrate.core.collections.ShelfCollection
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.partners.PlayOrigin
import dev.nitrate.core.plugins.GuardAction
import dev.nitrate.core.plugins.GuardDecision
import dev.nitrate.core.plugins.PluginHost
import dev.nitrate.core.plugins.PluginRegistry
import dev.nitrate.core.plugins.PluginStorage
import dev.nitrate.core.plugins.current
import dev.nitrate.core.words.english
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Playing something from a playlist or collection that's ahead of what the user has watched: asked first, with something safe from it. */
class AheadInListTest {
    private val watched = mutableSetOf<String>()
    private val watchedInPlaylists = mutableSetOf<String>()

    private fun wire(n: Int) = MediaItem("w$n", "Secret $n", ItemKind.EPISODE, seriesId = "wire", seriesName = "The Wire", seasonNumber = 1, indexNumber = n)
    private fun office(n: Int) = MediaItem("o$n", "Joke $n", ItemKind.EPISODE, seriesId = "office", seriesName = "The Office", seasonNumber = 1, indexNumber = n)
    private fun film(id: String, year: Int) = MediaItem(id, id.replaceFirstChar { it.uppercase() }, ItemKind.MOVIE, productionYear = year)
    private val saga = listOf(film("hero", 2008), film("hero2", 2010), film("captain", 2019))
    private val christmas = listOf(film("elves", 2003), film("snow", 2005))

    private var sets = listOf(
        ShelfCollection(MediaItem("c1", "Heroes", ItemKind.BOX_SET), saga, CollectionSection.FRANCHISE),
        ShelfCollection(MediaItem("c2", "Christmas", ItemKind.BOX_SET), christmas, CollectionSection.SMART),
    )
    private var detailed = true

    private val none = java.lang.reflect.Proxy.newProxyInstance(MediaServer::class.java.classLoader, arrayOf(MediaServer::class.java)) { _, m, _ ->
        throw UnsupportedOperationException(m.name)
    } as MediaServer
    private val server = object : MediaServer by none {
        override suspend fun episodesForPlay(seriesId: String) = allEpisodes(seriesId)
        override suspend fun allEpisodes(seriesId: String): List<MediaItem> = (1..5).map { if (seriesId == "wire") wire(it) else office(it) }.map { it.copy(user = UserState(played = it.id in watched)) }
        override suspend fun userStates(ids: List<String>) = ids.associateWith { UserState(played = it in watched) }
        override suspend fun collectionShelf() = CollectionShelf(sets, detailed)
    }

    private val store = object : PluginStorage {
        val kept = MutableStateFlow<Map<String, String>>(emptyMap())
        override val enabledOverrides = flowOf(emptyMap<String, Boolean>())
        override suspend fun setEnabled(pluginId: String, enabled: Boolean) {}
        override fun raw(pluginId: String) = kept.map { it[pluginId] }
        override suspend fun saveRaw(pluginId: String, value: String) { kept.value += pluginId to value }
    }

    private var list: PlayedList? = null
    private val lists = object : PlayedLists {
        override suspend fun listOf(item: MediaItem) = list?.takeIf { it.id == (item.playlistId ?: item.collectionId) }
        override fun seen(itemId: String) = itemId in watchedInPlaylists
    }
    private val registry = PluginRegistry(listOf(PreviousEpisodePlugin), PluginHost(server, store, null, lists))

    private fun playlist(vararg items: MediaItem) { list = PlayedList("p1", true, items.map { it.copy(playlistId = "p1") }) }
    private fun MediaItem.fromPlaylist() = copy(playlistId = "p1")

    /** The question asked before [item] plays; null: none. */
    private suspend fun asked(item: MediaItem, origin: PlayOrigin? = null, answer: (GuardDecision.Ask) -> GuardAction = { GuardAction.Cancel }): GuardDecision.Ask? {
        var said: GuardDecision.Ask? = null
        registry.checkBeforePlay(item, origin) { a -> said = a; answer(a) }
        return said
    }

    private val GuardDecision.Ask.instead get() = (choices.first().action as GuardAction.PlayInstead).item

    @Test fun anEpisodeAheadOffersItsShowsNextFromThePlaylist() = runTest {
        playlist(office(1), wire(3), wire(1))
        val ask = asked(wire(3).fromPlaylist())!!
        assertEquals("This is ahead of where you are", ask.title.english())
        assertEquals("• S1:E2 has not been watched", ask.message.english())
        // Episode 2 isn't in the playlist, so the show from its start; before anything else in it.
        assertEquals("w1", ask.instead.id)
        assertEquals("p1", ask.instead.playlistId)
        assertEquals("Play The Wire S1:E1 instead", ask.choices.first().label.english())
        // Never an episode's own name.
        assertEquals(false, (ask.message.english() + ask.choices.joinToString { it.label.english() }).contains("Secret"))
    }

    @Test fun whatsSafeIsNotAskedAbout() = runTest {
        playlist(wire(1), wire(2), wire(4), christmas[1])
        assertNull("the first", asked(wire(1).fromPlaylist()))
        assertNull("a film in no franchise", asked(christmas[1].fromPlaylist()))
        watched += "w4"
        assertNull("watched before", asked(wire(4).fromPlaylist()))
        // Watched only as sittings of a playlist: the user's own marks don't say so.
        watchedInPlaylists += "w1"
        assertNull("the one before, in a playlist", asked(wire(2).fromPlaylist()))
        assertNull("part watched", asked(wire(3).fromPlaylist().copy(user = UserState(positionMs = 5))))
    }

    @Test fun somethingWatchedIsOfferedWhenNothingElseIsSafe() = runTest {
        watched += "o3"
        playlist(wire(3), wire(5), office(3))
        assertEquals("o3", asked(wire(3).fromPlaylist())!!.instead.id)
        // Nothing at all: where the show itself goes on.
        playlist(wire(3), wire(5))
        assertEquals("w2", asked(wire(3).fromPlaylist())!!.instead.id)
    }

    @Test fun aLongPlaylistsWatchedPartIsPassedOver() = runTest {
        val seen = (1..100).map { film("seen$it", 1950).also { f -> watched += f.id } }
        playlist(wire(3), *seen.toTypedArray(), office(1))
        assertEquals("o1", asked(wire(3).fromPlaylist())!!.instead.id)
    }

    @Test fun aFilmGoesByItsFranchise() = runTest {
        playlist(saga[2], christmas[0], saga[1])
        val ask = asked(saga[2].fromPlaylist())!!
        assertEquals("• Hero2 has not been watched", ask.message.english())
        // Hero2 is ahead too, with Hero not in the playlist.
        assertEquals("elves", ask.instead.id)
        playlist(saga[2], christmas[0], saga[0])
        assertEquals("hero", asked(saga[2].fromPlaylist())!!.instead.id)
        watched += "hero2"
        assertNull(asked(saga[2].fromPlaylist()))
        // Without the Companion nothing says which collections are a story.
        watched.clear(); detailed = false
        assertNull(asked(saga[2].fromPlaylist()))
    }

    @Test fun aFranchisesPageGoesByItsOwnOrder() = runTest {
        // Watched in story order: Captain first.
        val order = listOf(saga[2], saga[0], saga[1]).map { it.copy(collectionId = "c1") }
        list = PlayedList("c1", false, order, isStory = true)
        assertNull(asked(order[0]))
        assertEquals("captain", asked(order[1])!!.instead.id)
        assertEquals(1, asked(order[1])!!.choices.count { it.label.english() == "Play, and don't ask again for this collection" })
    }

    @Test fun quietedForOneListOnly() = runTest {
        playlist(wire(1), wire(3))
        asked(wire(3).fromPlaylist()) { a -> a.choices.first { it.label.english().contains("don't ask again") }.action }.also { ask ->
            (ask!!.choices.first { it.label.english().contains("don't ask again") }.action as GuardAction.RunThenPlay).run()
        }
        assertEquals(setOf("p1"), store.current(PreviousEpisodePlugin.id, PreviousEpisodeSettings()).quietLists)
        assertNull(asked(wire(3).fromPlaylist()))
        assertEquals(listOf(wire(3).fromPlaylist()), registry.checkBeforeShuffle(listOf(wire(3).fromPlaylist())) { error("asked") })
        // On its own, as before.
        assertEquals("You may have missed something", asked(wire(3))!!.title.english())
    }

    @Test fun aGroupGoesByItsOwnPlace() = runTest {
        playlist(wire(3))
        assertEquals("You may have missed something", asked(wire(3).fromPlaylist(), PlayOrigin.GroupCard("g"))!!.title.english())
    }

    @Test fun shuffleKeepsToWhatsSafeWhenAsked() = runTest {
        playlist(wire(3), wire(1), office(1), saga[2], christmas[0])
        val items = list!!.entries
        var said: GuardDecision.Ask? = null
        val safe = registry.checkBeforeShuffle(items) { a -> said = a; a.choices.first().action }
        assertEquals("2 of 5 titles come after something you have not watched yet.", said!!.message.english())
        assertEquals("Shuffle the 3 safe titles", said!!.choices.first().label.english())
        assertEquals(listOf("w1", "o1", "elves"), safe!!.map { it.id })
        assertEquals(items, registry.checkBeforeShuffle(items) { GuardAction.PlayAnyway })
        assertNull(registry.checkBeforeShuffle(items) { GuardAction.Cancel })
        assertEquals(listOf(items[1]), registry.checkBeforeShuffle(listOf(items[1])) { error("asked") })
    }
}
