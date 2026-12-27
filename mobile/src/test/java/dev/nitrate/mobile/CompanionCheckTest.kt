package dev.nitrate.mobile

import androidx.activity.ComponentActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.android.AppContainer
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Asking the server's Companion what it offers: a failed ask never forgets what was known, and one
 * that failed at start is asked again when the app comes back into view (one failure at sign-in
 * used to hide Watch groups and every other Companion feature until the app was closed).
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class CompanionCheckTest {
    /** A server whose Companion can't be reached while [down]. */
    private class Flaky : dev.nitrate.core.MediaServer by FakeServer() {
        var down = false
        private val fake = FakeServer()
        override suspend fun companion() = if (down) error("Unable to resolve host") else fake.companion()
    }

    private fun features(c: AppContainer) = c.companion.value?.features.orEmpty()

    @Test fun aFailedAskKeepsWhatWasKnown() = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
        val server = Flaky()
        val c = AppContainer(activity, "test", "0", serverOverride = server)
        runBlocking { c.refreshCompanionForTests() }
        assertTrue(features(c).toString(), "partners" in features(c))
        server.down = true
        runBlocking { c.refreshCompanionForTests() }
        assertTrue("still known after a failed ask: ${features(c)}", "partners" in features(c))
    }.let { }

    @Test fun oneThatFailedAtStartIsAskedAgainWhenTheAppIsShown() = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
        val server = Flaky().apply { down = true }
        val c = AppContainer(activity, "test", "0", serverOverride = server)
        runBlocking { c.refreshCompanionForTests() }
        assertEquals(null, c.companion.value)
        server.down = false
        c.onAppShown()
        ShadowLooper.idleMainLooper()
        assertTrue("asked again on coming back: ${features(c)}", "partners" in features(c))
    }.let { }

    private fun invites(c: AppContainer) = c.partners.value?.incoming.orEmpty().map { it.id }

    /** An app that knows its groups, with no invites yet; then [missed] while it couldn't hear of one. */
    private fun anInviteFoundBy(missed: (AppContainer, FakeServer) -> Unit) = ActivityScenario.launch(ComponentActivity::class.java).onActivity { activity ->
        val server = FakeServer()
        val withInvite = server.partnerInfo
        server.partnerInfo = withInvite.copy(incoming = emptyList())
        val c = AppContainer(activity, "test", "0", serverOverride = server)
        // Nothing notified here: a notification half said as the test ends keeps the shared words and
        // settings files busy, and the next test class in this run waits for them for ever.
        runBlocking { notifying(c, false) }
        runBlocking { c.refreshCompanionForTests() }
        c.remote.start()
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.Connected)
        ShadowLooper.idleMainLooper()
        assertEquals(emptyList<String>(), invites(c))
        server.partnerInfo = withInvite
        missed(c, server)
        ShadowLooper.idleMainLooper()
        assertEquals(withInvite.incoming.map { it.id }, invites(c))
        c.remote.stop()
        runBlocking { notifying(c, true) }
    }.let { }

    private suspend fun notifying(c: AppContainer, on: Boolean) = with(c.newEpisodes) {
        setInvitesEnabled(on); setPartnerRequestsEnabled(on); setPartyRemindersEnabled(on)
    }

    @Test fun anInviteThatCameWhileAwayIsFoundOnComingBack() = anInviteFoundBy { c, _ -> c.onAppShown() }

    @Test fun anInviteThatCameWhileDisconnectedIsFoundOnReconnecting() = anInviteFoundBy { _, server ->
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.Disconnected)
        server.serverEvents.tryEmit(dev.nitrate.core.events.ServerEvent.Connected)
    }
}
