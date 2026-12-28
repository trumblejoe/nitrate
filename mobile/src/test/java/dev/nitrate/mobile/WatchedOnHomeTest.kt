package dev.nitrate.mobile

import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.android.AppContainer
import dev.nitrate.android.viewmodel.RowMarks
import dev.nitrate.android.viewmodel.RowsState
import dev.nitrate.android.viewmodel.RowsViewModel
import dev.nitrate.core.MediaServer
import dev.nitrate.core.events.ServerEvent
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.UserState
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.core.partners.GroupTitle
import dev.nitrate.core.partners.PartnersInfo
import dev.nitrate.core.partners.TogetherRow
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.rows.ContinueAndNext
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowsProgress
import dev.nitrate.core.words.Words
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/** Watched, for oneself or a group: shown at once, one load of Home once it's saved, and never an older answer on top. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class WatchedOnHomeTest {
    private fun film(id: String, played: Boolean = false) = MediaItem(id, id, ItemKind.MOVIE, user = UserState(played = played, positionMs = if (played) 0 else 5))
    private fun row(key: String, vararg items: MediaItem) = MediaRow(key, Words.plain(key), items.toList(), RowDisplay())
    private val watched = UserState(played = true)

    private fun withContainer(server: MediaServer, block: (AppContainer) -> Unit) {
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val c = AppContainer(activity, "test", "0", serverOverride = server)
            runBlocking { c.displaySettings.import("user-1", emptyMap()) }
            block(c)
        }
    }

    private fun pass(ms: Long) = repeat((ms / 50).toInt()) { ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS); Thread.sleep(5) }

    @Test fun marksGoOnTheirCards() {
        val group = film("a").copy(watchGroupId = "g")
        val rows = listOf(row(ContinueAndNext.KEY, film("a"), film("b"), film("a").copy(playlistId = "p", playlistCard = true)), row("home/latest/m", film("a")), row(TogetherRow.KEY, group))
        val now = RowMarks.on(rows, mapOf("a" to watched))
        assertEquals(listOf("b", "a"), now[0].items.map { it.id })
        assertTrue("the playlist's own card stays", now[0].items[1].playlistCard)
        assertTrue(now[1].items.single().user.played)
        assertEquals("the group's own progress", rows[2], now[2])
    }

    @Test fun aPressShowsAtOnceAndTheNewestLoadWins() {
        val events = MutableSharedFlow<ServerEvent.UserDataChanged>(extraBufferCapacity = 8)
        val server = object : MediaServer by FakeServer() { override fun watchChanges() = events }
        withContainer(server) { c ->
            var loads = 0
            val vm = RowsViewModel(
                PageKeys.HOME, { emptyList() }, c.displaySettings, server, events.filter { it.reload }.map { },
                loadProgressSkipping = {
                    val n = ++loads
                    flow {
                        // The second load is slow, and has the state from before the press.
                        if (n == 2) delay(1_500)
                        emit(RowsProgress(listOf(row(ContinueAndNext.KEY, if (n < 3) film("a") else film("next"))), true))
                    }
                },
            )
            fun shown() = (vm.state.value as? RowsState.Loaded)?.rows?.flatMap { r -> r.items.map { it.id } }
            pass(1_000)
            assertEquals(listOf("a"), shown())
            assertEquals(1, loads)
            vm.refresh()
            pass(100)
            assertEquals(2, loads)
            events.tryEmit(ServerEvent.UserDataChanged(listOf("a"), mapOf("a" to watched), reload = false))
            pass(600)
            assertEquals("gone at once", emptyList<String>(), shown())
            assertEquals("nothing loaded before it's saved", 2, loads)
            events.tryEmit(ServerEvent.UserDataChanged(listOf("a"), mapOf("a" to watched)))
            pass(3_000)
            assertEquals(listOf("next"), shown())
            assertEquals(3, loads)
        }
    }

    @Test fun aGroupMarkShowsAtOnceAndGoesBackWhenNotSaved() {
        val gate = CompletableDeferred<Unit>()
        val info = PartnersInfo(listOf(WatchGroup("g", "a", "A", emptyList(), 0, titleList = listOf(GroupTitle("a", "A")), ownRecord = setOf("z"))), emptyList(), emptyList())
        val server = object : MediaServer by FakeServer() {
            override suspend fun partners() = info
            override suspend fun markForGroups(groupIds: List<String>, itemIds: List<String>, watched: Boolean): List<String> { gate.await(); error("refused") }
        }
        withContainer(server) { c ->
            runBlocking { c.refreshPartners() }
            fun record() = c.partners.value?.group("g")?.ownRecord
            assertEquals(setOf("z"), record())
            runBlocking {
                val said = async { c.markForGroupsSaid(listOf("g"), listOf("a"), true) }
                delay(50)
                assertEquals(setOf("z", "a"), record())
                // The groups read again meanwhile: still shown.
                c.refreshPartners()
                assertEquals(setOf("z", "a"), record())
                gate.complete(Unit)
                val end = System.currentTimeMillis() + 5_000
                while (!said.isCompleted && System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); delay(10) }
                assertTrue(said.await() != null)
            }
            assertEquals(setOf("z"), record())
        }
    }
}
