package dev.raven.mobile

import androidx.activity.ComponentActivity
import androidx.media3.test.utils.robolectric.ShadowMediaCodecConfig
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.android.AppContainer
import dev.raven.android.playback.PlaybackSession
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.playback.AccountLanguages
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.TrackFacts
import dev.raven.testing.FakeServer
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
            deviceCaps: DeviceCapabilities?, convert: Set<String>, maxBitrate: Int?, maxHeight: Int?, repackage: Boolean,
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

    @Test fun `what is asked as Play is pressed leaves the player nothing to wait for`() {
        val server = SlowServer()
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val container = AppContainer(activity, "test", "0", serverOverride = server)
            fun waitFor(done: () -> Boolean) {
                val end = System.currentTimeMillis() + 20_000
                while (!done() && System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); Thread.sleep(5) }
            }
            server.asked.clear()
            // Pressed: the checks before playing run meanwhile, for as long as these answers take.
            container.playAhead.begin("s2e4", startMs = 0)
            waitFor { server.asked.any { it.what == "languages" } && server.asked.any { it.what == "track readings" } && server.asked.any { it.what == "network" } && server.asked.any { it.what == PLAN } }
            val session = PlaybackSession(
                activity, server, container.playbackSettings, "This device", onEnded = {},
                trackDecider = container.trackDecider, qualityFor = { container.qualityDecision() }, playAhead = container.playAhead,
            )
            val opened = System.nanoTime()
            session.load("s2e4", fromStart = true)
            waitFor { session.plan.value != null }
            assertNotNull(session.error.value?.toString(), session.plan.value)
            val all = server.asked.toList()
            assertEquals("nothing is asked again before it plays", emptyList<String>(), all.filter { it.from >= opened && it.what in setOf(PLAN, "network", "languages", "item and source s2e4") }.map { it.what })
            assertEquals("the title is asked for once", 1, all.count { it.what == "item and source s2e4" })
            // Used once: played again, the title is asked for afresh (its resume point has moved).
            session.load("s2e4", fromStart = true)
            waitFor { server.asked.count { it.what == "item and source s2e4" } == 2 }
            assertEquals(2, server.asked.count { it.what == "item and source s2e4" })
            session.release()
        }
    }

    /** Left at 8 seconds in a file with a full frame every 5: it resumes from the one at 5, but a place asked for is kept to. */
    @Test fun `resuming starts on the last full frame, a chosen place exactly there`() {
        val file = java.io.File.createTempFile("full_frames", ".mkv").apply {
            deleteOnExit()
            writeBytes(PlayStartTest::class.java.getResourceAsStream("/clips/full_frames_5s.mkv")!!.readBytes())
        }
        val fake = FakeServer()
        val server = object : MediaServer by fake {
            override suspend fun itemToPlay(id: String) = fake.itemToPlay(id).let { (item, source) -> item.copy(user = item.user.copy(positionMs = 8_000)) to source }
            override suspend fun resolvePlayback(
                itemId: String, isAudio: Boolean, startMs: Long, forceTranscode: Boolean, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?,
                deviceCaps: DeviceCapabilities?, convert: Set<String>, maxBitrate: Int?, maxHeight: Int?, repackage: Boolean,
            ) = PlaybackPlan(
                itemId = itemId, url = file.path, method = PlayMethod.DIRECT_PLAY, playSessionId = "s", source = fake.mediaSource(itemId),
                isHls = false, audioIndex = null, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = emptyList(),
            )
        }
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val container = AppContainer(activity, "test", "0", serverOverride = server)
            fun startsAt(startMs: Long?): Long {
                val session = PlaybackSession(activity, server, container.playbackSettings, "This device", onEnded = {})
                session.load("s2e4", fromStart = false, startMs = startMs)
                val end = System.currentTimeMillis() + 15_000
                while (session.player.playbackState != androidx.media3.common.Player.STATE_READY && System.currentTimeMillis() < end) {
                    // The clock moves on too: the player's own thread waits on it between looks at the file.
                    ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(5)
                }
                assertEquals(session.eventLog().joinToString("\n"), androidx.media3.common.Player.STATE_READY, session.player.playbackState)
                val at = session.player.currentPosition
                // Skips say how far the full frames were, once it plays again. The controls go exactly where asked; the Skip
                // button to the one before when it's near, else on to the next when that is, else exactly there too.
                var skips = 0
                fun skip(to: Long, by: dev.raven.core.playback.SkipBy, lands: Long, says: String) {
                    fun told() = session.eventLog().filter { "Playing again" in it }
                    val by20s = System.currentTimeMillis() + 20_000
                    session.player.pause()
                    session.skipTo(to, by)
                    while (told().size == skips && System.currentTimeMillis() < by20s) { ShadowLooper.idleMainLooper(20, java.util.concurrent.TimeUnit.MILLISECONDS); Thread.sleep(5) }
                    assert(told().size == ++skips && says in told().last()) { "$to by $by: " + session.eventLog().joinToString("\n") }
                    assertEquals("$to by $by", lands.toDouble(), session.player.currentPosition.toDouble(), 100.0)
                }
                skip(9_000, dev.raven.core.playback.SkipBy.CONTROLS, 9_000, "the full frame before it is 4.0 s back")
                skip(11_400, dev.raven.core.playback.SkipBy.SKIP_BUTTON, 10_000, "1.4 s after a full frame and 3.6 s before the next, so it went back to that one; it's on a full frame")
                skip(14_300, dev.raven.core.playback.SkipBy.SKIP_BUTTON, 15_000, "4.3 s after a full frame and 0.7 s before the next, so it went on to that one; it's on a full frame")
                skip(12_500, dev.raven.core.playback.SkipBy.SKIP_BUTTON, 12_500, "2.5 s after a full frame and 2.5 s before the next, and it went exactly there")
                skip(11_400, dev.raven.core.playback.SkipBy.CONTROLS, 11_400, "the full frame before it is 1.4 s back")
                session.release()
                return at
            }
            assertEquals(8_000.0, startsAt(8_000).toDouble(), 900.0)
            assertEquals(5_000.0, startsAt(null).toDouble(), 900.0)
        }
    }

    private companion object {
        const val TRIP_MS = 150L
        const val PLAN = "how to play it"
    }

    @Test fun `a quality chosen in More is asked for from there on, and Automatic lets it go`() {
        val fake = FakeServer()
        val limits = java.util.concurrent.CopyOnWriteArrayList<Pair<Int?, Int?>>()
        val server = object : MediaServer by fake {
            override suspend fun resolvePlayback(
                itemId: String, isAudio: Boolean, startMs: Long, forceTranscode: Boolean, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?,
                deviceCaps: DeviceCapabilities?, convert: Set<String>, maxBitrate: Int?, maxHeight: Int?, repackage: Boolean,
            ): PlaybackPlan {
                limits += maxBitrate to maxHeight
                return PlaybackPlan(
                    itemId = itemId, url = "http://127.0.0.1:9/video", method = PlayMethod.DIRECT_PLAY, playSessionId = "s${limits.size}", source = fake.mediaSource(itemId),
                    isHls = false, audioIndex = null, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = emptyList(),
                )
            }
        }
        ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
            val container = AppContainer(activity, "test", "0", serverOverride = server)
            val session = PlaybackSession(activity, server, container.playbackSettings, "This device", onEnded = {}, qualityFor = { container.qualityDecision() })
            fun waitFor(what: String, done: () -> Boolean) {
                val end = System.currentTimeMillis() + 20_000
                while (!done()) { check(System.currentTimeMillis() < end) { "$what: $limits" }; ShadowLooper.idleMainLooper(); Thread.sleep(5) }
            }
            container.playersOpen.value = 1
            session.load("m1", fromStart = true)
            waitFor("the first ask") { session.plan.value != null }
            val before = limits.last()
            container.choosePlayerQuality(dev.raven.core.downloads.DownloadQuality.MEDIUM)
            session.qualityChosen()
            waitFor("720p") { limits.last() == (4_160_000 to 720) }
            // The next episode in the same player.
            val asked = limits.size
            session.load("m2", fromStart = true)
            waitFor("the next at 720p") { limits.size > asked && session.plan.value?.itemId == "m2" }
            assertEquals(4_160_000 to 720, limits.last())
            container.choosePlayerQuality(null)
            session.qualityChosen()
            waitFor("Automatic") { limits.last() == before }
            session.release()
        }
    }
}
