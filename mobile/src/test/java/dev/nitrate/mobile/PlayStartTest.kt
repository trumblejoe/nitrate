package dev.nitrate.mobile

import androidx.activity.ComponentActivity
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.android.AppContainer
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.playback.AccountLanguages
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.TrackFacts
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * How many answers from the server have to come one after another before the player knows what to
 * play: each is a trip there and back that the viewer waits for. What can be asked together is.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class PlayStartTest {
    @get:Rule val codecs: ShadowMediaCodecConfig = ShadowMediaCodecConfig.withAllDefaultSupportedCodecs()

    private class Asked(val what: String, val from: Long, val to: Long)

    /** A server that takes [TRIP_MS] over each answer, and writes down when each was asked and answered. */
    private class SlowServer(private val fake: FakeServer = FakeServer()) : MediaServer by fake {
        val asked = java.util.Collections.synchronizedList(mutableListOf<Asked>())
        private suspend fun <T> trip(what: String, answer: suspend () -> T): T {
            val from = System.nanoTime()
            withContext(Dispatchers.Default) { delay(TRIP_MS) }
            return answer().also { asked += Asked(what, from, System.nanoTime()) }
        }
        override suspend fun getItem(id: String): MediaItem = trip("item $id") { fake.getItem(id) }
        override suspend fun itemToPlay(id: String) = trip("item and source $id") { fake.itemToPlay(id) }
        override suspend fun mediaSource(itemId: String) = trip("source $itemId") { fake.mediaSource(itemId) }
        override suspend fun inServerNetwork(): Boolean? = trip("network") { true }
        override suspend fun trackFacts(itemId: String, read: Boolean): TrackFacts? = trip("track readings") { fake.trackFacts(itemId, read) }
        override suspend fun accountLanguages(): AccountLanguages = trip("languages") { fake.accountLanguages() }
        override suspend fun resolvePlayback(
            itemId: String, isAudio: Boolean, startMs: Long, forceTranscode: Boolean, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?,
            deviceCaps: DeviceCapabilities?, convert: Set<String>, maxBitrate: Int?, repackage: Boolean,
        ): PlaybackPlan = trip(PLAN) {
            PlaybackPlan(
                itemId = itemId, url = "http://127.0.0.1:9/video", method = PlayMethod.DIRECT_PLAY, playSessionId = "s", source = fake.mediaSource(itemId),
                isHls = false, audioIndex = audioIndex, subtitleIndex = subtitleIndex ?: -1, externalSubtitles = emptyList(), transcodeReasons = emptyList(),
            )
        }
    }

    /** The most of [asked] that came strictly one after another. */
    private fun oneAfterAnother(asked: List<Asked>): Int {
        var free = Long.MIN_VALUE
        return asked.sortedBy { it.to }.count { a -> (a.from >= free).also { if (it) free = a.to } }
    }

    @Test fun `an episode waits for three answers in a row, not one for each question`() {
        val server = SlowServer()
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val container = AppContainer(activity, "test", "0", serverOverride = server)
            val session = PlaybackSession(
                activity, server, container.playbackSettings, "This device", onEnded = {},
                trackDecider = container.trackDecider, qualityFor = { container.qualityDecision() },
            )
            server.asked.clear()
            session.load("s2e4", fromStart = true)
            val end = System.currentTimeMillis() + 20_000
            while (session.plan.value == null && System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); Thread.sleep(5) }
            assertNotNull(session.error.value?.toString(), session.plan.value)
            val all = server.asked.toList()
            val plan = all.first { it.what == PLAN }
            val before = all.filter { it.to <= plan.to }
            val first = all.minOf { it.from }
            println("PLAYSTART ${(plan.to - first) / 1_000_000} ms: " + before.joinToString { "${it.what} ${(it.from - first) / 1_000_000}-${(it.to - first) / 1_000_000}" })
            session.release()
            // The title with its file; what its tracks are chosen by, all at once; how to play it.
            assertEquals(3, oneAfterAnother(before))
        }
    }

    private companion object {
        const val TRIP_MS = 150L
        const val PLAN = "how to play it"
    }
}
