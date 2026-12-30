package dev.raven.mobile

import dev.raven.testing.en
import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.android.AppContainer
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.StreamKind
import dev.raven.testing.FakeServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Tracks picked on a details page are kept: for good for a film, for the whole show for an episode. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class TrackPicksTest {
    @Test fun picksAreRememberedAndComeBack() {
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val c = AppContainer(activity, "test", "0", serverOverride = FakeServer())
            runBlocking {
                c.displaySettings.import("user-1", emptyMap())
                val film = MediaItem("m1", "Raven", ItemKind.MOVIE)
                // To start with: English, and the forced English signs track (the file's forced flag, which nothing contradicts, comes before the server's "off").
                val first = c.trackSetup(film)
                assertEquals(1 to 4, first.audioIndex to first.subtitleIndex)
                c.pickTrack(film, first, StreamKind.AUDIO, 2)
                c.pickTrack(film, c.trackSetup(film), StreamKind.SUBTITLE, 4)
                // Opening the film again (a new screen): Japanese with the signs track.
                val again = c.trackSetup(film)
                assertEquals(2 to 4, again.audioIndex to again.subtitleIndex)
                assertEquals("Japanese · Stereo", again.audioName.en())
                // A short track whose kind isn't known from its contents says Forced, not a guessed kind.
                assertEquals("English · Forced", again.subtitleName.en())
                // An episode's pick carries to the next episode of the show.
                val ep1 = MediaItem("e1", "One", ItemKind.EPISODE, seriesId = "s1")
                c.pickTrack(ep1, c.trackSetup(ep1), StreamKind.AUDIO, 2)
                assertEquals(2, c.trackSetup(MediaItem("e2", "Two", ItemKind.EPISODE, seriesId = "s1")).audioIndex)
                // Full subtitles turned off: the next episode's forced track still shows.
                suspend fun subtitles(show: String, index: Int) = MediaItem("e1", "One", ItemKind.EPISODE, seriesId = show).let { c.pickTrack(it, c.trackSetup(it), StreamKind.SUBTITLE, index) }
                suspend fun nextStarts(show: String) = c.trackSetup(MediaItem("e2", "Two", ItemKind.EPISODE, seriesId = show)).subtitleIndex
                val full = first.source.streams.first { it.kind == StreamKind.SUBTITLE && !it.isForced }.index
                c.pickTrack(ep1.copy(seriesId = "s2"), subtitles("s2", full), StreamKind.SUBTITLE, -1)
                assertEquals(4, nextStarts("s2"))
                // The forced track itself turned off: off for the show.
                subtitles("s3", -1)
                assertEquals(-1, nextStarts("s3"))
                // Another film still starts with the server's picks.
                assertEquals(1, c.trackSetup(MediaItem("m2", "Other", ItemKind.MOVIE)).audioIndex)
            }
        }
    }
}
