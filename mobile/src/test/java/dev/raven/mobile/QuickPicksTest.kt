package dev.raven.mobile

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.android.AppContainer
import dev.raven.core.companion.QuickPicks
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.testing.FakeServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** A title's quick replies are worked out once and kept: doing it at every redraw held the TV's player up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class QuickPicksTest {
    private val container = AppContainer(ApplicationProvider.getApplicationContext<android.content.Context>(), "test", "0", serverOverride = FakeServer())
    private fun film(id: String, overview: String) = MediaItem(id, "Film", ItemKind.MOVIE, overview = overview)

    @Test fun aTitlesRepliesAreWorkedOutOnceAndKept(): Unit = runBlocking {
        val film = film("q1", "A wizard finds a dragon.")
        assertEquals(QuickPicks.PLAIN, container.quickPicksReady(film))
        val made = container.quickPicks(film)
        assertEquals(listOf("🪄", "🐉"), made.emojis.take(2))
        assertSame(made, container.quickPicks(film.copy()))
        assertSame(made, container.quickPicksReady(film))
    }

    @Test fun anotherTitleOrChangedDetailsAreWorkedOutAfresh(): Unit = runBlocking {
        val film = film("q1", "A wizard finds a dragon.")
        val made = container.quickPicks(film)
        assertEquals(QuickPicks.PLAIN, container.quickPicksReady(film("q2", "A pirate.")))
        assertEquals(QuickPicks.PLAIN, container.quickPicksReady(null))
        assertNotEquals(made, container.quickPicks(film("q1", "A robot bakes.")))
    }
}
