package dev.nitrate.mobile

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.android.storage.DataCache
import dev.nitrate.android.viewmodel.DetailsViewModel
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A details page opens with what it showed last time while the server is still answering. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = Application::class)
class DetailsCacheTest {
    @Before fun setUp() = Dispatchers.setMain(Dispatchers.Unconfined)
    @After fun tearDown() = Dispatchers.resetMain()

    @Test
    fun cachedDetailsShowUntilFreshOnesArrive() = runBlocking {
        val cache = DataCache(ApplicationProvider.getApplicationContext<Context>())
        val fake = FakeServer()
        val gate = CompletableDeferred<Unit>()
        val server = object : MediaServer by fake {
            override suspend fun getItem(id: String): MediaItem { gate.await(); return MediaItem(id, "Fresh title", ItemKind.MOVIE) }
            override suspend fun similar(itemId: String) = emptyList<MediaItem>()
        }
        val account = server.currentAccountKey ?: "${server.serverUrl}|${server.userId}"
        cache.write(account, "details/m9", dev.nitrate.android.viewmodel.DetailsState(item = MediaItem("m9", "Cached title", ItemKind.MOVIE)), dev.nitrate.android.viewmodel.DetailsState.serializer())

        val vm = DetailsViewModel(server, "m9", null, cache)
        withTimeout(5_000) { vm.state.first { it.item != null } }
        assertEquals("Cached title", vm.state.value.item?.name)

        gate.complete(Unit)
        withTimeout(5_000) { vm.state.first { it.item?.name == "Fresh title" } }
        // And the fresh page is what's remembered next time.
        withTimeout(5_000) {
            while (cache.read(account, "details/m9", dev.nitrate.android.viewmodel.DetailsState.serializer())?.item?.name != "Fresh title") kotlinx.coroutines.delay(20)
        }
    }

    /** A show's page counts a double episode as two, reading the show's episodes once, and keeps count when marks change. */
    @Test
    fun aShowsSeasonsCountADoubleEpisodeAsTwo() = runBlocking {
        val fake = FakeServer()
        val show = fake.allEpisodes("series-1").first().seriesId!!
        var asked = 0
        var states = emptyMap<String, dev.nitrate.core.model.UserState>()
        val server = object : MediaServer by fake {
            // Season 2's first file holds episodes 1 and 2 (the server counts six files, three watched).
            override suspend fun allEpisodes(seriesId: String): List<MediaItem> {
                asked++
                return fake.allEpisodes(seriesId).filter { it.id != "s2e2" }.map { if (it.id == "s2e1") it.copy(indexNumberEnd = 2) else it }
            }
            override suspend fun userStates(ids: List<String>) = states
        }
        val vm = DetailsViewModel(server, show, null, cache = null)
        fun season2() = vm.state.value.seasons.firstOrNull { it.id == "season-2" }?.let { dev.nitrate.core.details.ShowPages.watched(it) }
        withTimeout(5_000) { vm.state.first { it.similar.isNotEmpty() } }
        assertEquals(3 to 6, season2())
        assertEquals(1, asked)
        states = mapOf("s2e1" to dev.nitrate.core.model.UserState(played = false))
        vm.refresh()
        withTimeout(5_000) { while (season2() != 1 to 6) kotlinx.coroutines.delay(20) }
    }

    /**
     * Coming back to a film page (from the player): only the title and the marks of what the page shows
     * are asked for, never its collection or similar titles again.
     */
    @Test
    fun comingBackAsksOnlyForTheTitleAndMarks() = runBlocking {
        val fake = FakeServer()
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = object : MediaServer by fake {
            override suspend fun getItem(id: String): MediaItem { asked += "item"; return fake.getItem(id) }
            override suspend fun collectionsOf(itemId: String): List<MediaItem> { asked += "collections"; return fake.collectionsOf(itemId) }
            override suspend fun collectionItems(collectionId: String): List<MediaItem> { asked += "collection-items"; return fake.collectionItems(collectionId) }
            // Through this server's own calls above (delegated, it would be the fake's, uncounted).
            override suspend fun sagasOf(filmId: String): List<List<MediaItem>> = collectionsOf(filmId).map { collectionItems(it.id) }
            override suspend fun similar(itemId: String): List<MediaItem> { asked += "similar"; return fake.similar(itemId) }
            override suspend fun userStates(ids: List<String>): Map<String, dev.nitrate.core.model.UserState> { asked += "marks"; return emptyMap() }
        }
        val vm = DetailsViewModel(server, "m1", null, cache = null)
        withTimeout(5_000) { vm.state.first { it.similar.isNotEmpty() } }
        assertEquals(listOf("item", "collections", "collection-items", "similar"), asked.toList())
        asked.clear()
        repeat(2) {
            vm.refresh()
            withTimeout(5_000) { while (asked.count { it == "marks" } < it + 1) kotlinx.coroutines.delay(20) }
        }
        assertEquals(listOf("item", "marks", "item", "marks"), asked.toList())
        assertEquals(3, vm.state.value.collection.size)
    }

    /** "More like this" off: the server's costly similar-titles search is never asked for. */
    @Test
    fun noSimilarSearchWhenMoreLikeThisIsOff() = runBlocking {
        val fake = FakeServer()
        var asked = false
        val server = object : MediaServer by fake {
            override suspend fun getItem(id: String): MediaItem = MediaItem(id, "Title", ItemKind.MOVIE)
            override suspend fun similar(itemId: String): List<MediaItem> { asked = true; return emptyList() }
        }
        val vm = DetailsViewModel(server, "m9", null, cache = null, wantsSimilar = { false })
        withTimeout(5_000) { vm.state.first { it.item != null } }
        kotlinx.coroutines.delay(200)
        org.junit.Assert.assertFalse(asked)
    }
}
