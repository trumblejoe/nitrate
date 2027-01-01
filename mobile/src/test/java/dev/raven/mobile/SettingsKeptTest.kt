package dev.raven.mobile

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.android.storage.PlaybackSettingsStore
import dev.raven.android.sync.SettingsSync
import dev.raven.core.look.AppTheme
import dev.raven.core.pages.DeviceKind
import dev.raven.core.pages.DisplayPrefs
import dev.raven.testing.FakeServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Settings are kept as chosen: saved, synced between two devices, and read back after an update. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class SettingsKeptTest {
    @get:Rule val folder = TemporaryFolder()
    private val user = "user-1"

    private fun data(name: String): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + SupervisorJob())) { folder.root.resolve("$name.preferences_pb") }

    private fun display(name: String) = DisplaySettingsStore(data(name), DeviceKind.PHONE, name)

    /** Two devices on one profile each change a different setting without having seen the other's change. */
    @Test fun twoDevicesChangingDifferentSettingsKeepBoth() = runBlocking {
        val server = FakeServer()
        val phone = display("phone"); val tv = display("tv")
        val phoneSync = SettingsSync(server, phone); val tvSync = SettingsSync(server, tv)
        val id = phone.createProfile(user, "Ours", "phone")
        phoneSync.syncNow(); tvSync.syncNow(); tv.useProfile(user, id)
        phone.savePrefs(user, phone.prefs(user).first().copy(appTheme = AppTheme.PAPER))
        phoneSync.syncNow()
        tv.savePrefs(user, tv.prefs(user).first().copy(year = false))
        tvSync.syncNow(); phoneSync.syncNow()
        listOf(phone, tv).forEach {
            val p = it.prefs(user).first()
            assertEquals(AppTheme.PAPER, p.appTheme)
            assertFalse(p.year)
        }
    }

    /** One choice this version can't read (made by a newer one) costs that choice, not every other. */
    @Test fun oneUnreadableChoiceDoesNotResetTheRest() = runBlocking {
        val key = stringPreferencesKey("settings")
        val store = data("playback")
        store.edit { it[key] = """{"upmixStereo":false,"audioDelayMs":40,"wiring":"SOMETHING_NEWER"}""" }
        val settings = PlaybackSettingsStore(store)
        assertEquals(40, settings.current().audioDelayMs)
        settings.update { it.copy(audioDelayMs = 50) }
        assertFalse(settings.current().upmixStereo)
        assertTrue(store.data.first()[key]!!.contains("\"audioDelayMs\":50"))
    }

    /** Every way a format's choice can change is in the report's history, which an Undo never takes away. */
    @Test fun formatChangesAreKeptThroughAnUndo() = runBlocking {
        val settings = PlaybackSettingsStore(data("history"))
        settings.beforeCheck("tv", dev.raven.android.nowMs())
        settings.updateBy(dev.raven.core.playback.SetBySource.TV_CHECK) { it.copy(overrides = mapOf("range:HDR10" to dev.raven.core.playback.Override.ALWAYS)) }
        settings.undoChecks()
        val lines = settings.formatHistory(0)
        assertEquals(lines.toString(), 2, lines.size)
        assertTrue(lines[0], lines[0].endsWith("range:HDR10: Automatic -> ALWAYS (a button in the TV and receiver check)"))
        assertTrue(lines[1], lines[1].endsWith("range:HDR10: ALWAYS -> Automatic (Checkup's Undo)"))
    }

    /** Saving keeps what a newer version stored beside it. */
    @Test fun savingKeepsWhatANewerVersionStored() = runBlocking {
        val store = data("newer")
        val d = DisplaySettingsStore(store, DeviceKind.PHONE, "newer")
        d.savePrefs(user, DisplayPrefs(year = false))
        val key = store.data.first().asMap().keys.first { it.name.endsWith("prefs") }.let { stringPreferencesKey(it.name) }
        store.edit { it[key] = it[key]!!.dropLast(1) + ",\"fromNewer\":7,\"appTheme\":\"NEWER_THEME\"}" }
        d.savePrefs(user, d.prefs(user).first().copy(runtime = false))
        val raw = store.data.first()[key]!!
        assertTrue(raw, raw.contains("\"fromNewer\":7") && raw.contains("NEWER_THEME") && raw.contains("\"runtime\":false"))
    }

    /** A change saved just before switching account goes to the account it was made on, never the next one. */
    @Test fun switchingAccountNeverSendsOneUsersSettingsToAnother() = runBlocking {
        var signedIn = "user-2"
        val fake = FakeServer()
        val server = object : dev.raven.core.MediaServer by fake { override val userId: String? get() = signedIn }
        val d = display("switch")
        SettingsSync(server, d)
        signedIn = user
        d.savePrefs(user, DisplayPrefs(appTheme = AppTheme.PAPER))
        signedIn = "user-2"
        kotlinx.coroutines.delay(2_200)
        assertTrue("sent to the wrong account: ${fake.customPrefs}", fake.customPrefs.values.none { m -> m.values.any { "PAPER" in it } })
    }

    /** Two presses close together, before the page has drawn the first: both kept. */
    @Test fun twoQuickChangesAreBothKept() = runBlocking {
        val d = display("quick")
        val one = launch(Dispatchers.IO) { repeat(20) { n -> d.updatePrefs(user) { it.copy(homePlaylists = it.homePlaylists + ("a$n" to "A")) } } }
        val two = launch(Dispatchers.IO) { repeat(20) { n -> d.updatePrefs(user) { it.copy(homePlaylists = it.homePlaylists + ("b$n" to "B")) } } }
        one.join(); two.join()
        assertEquals(40, d.prefs(user).first().homePlaylists.size)
    }

    /** Changed here while the server was still answering: kept, and sent with the next look. */
    @Test fun aChangeMadeDuringASyncIsKept() = runBlocking {
        val fake = FakeServer()
        val d = display("during")
        var meanwhile: (suspend () -> Unit)? = { d.updatePrefs(user) { it.copy(runtime = false) } }
        val server = object : dev.raven.core.MediaServer by fake {
            override suspend fun saveCustomPrefs(prefs: Map<String, String>, prefsId: String) {
                fake.saveCustomPrefs(prefs, prefsId)
                meanwhile?.also { meanwhile = null }?.invoke()
            }
        }
        d.updatePrefs(user) { it.copy(year = false) }
        SettingsSync(server, d).syncNow()
        val p = d.prefs(user).first()
        assertFalse(p.year); assertFalse(p.runtime)
    }

    /** Coming back to the app brings in what another device changed, without signing in again. */
    @Test fun comingBackToTheAppBringsOtherDevicesChanges() = runBlocking {
        val server = FakeServer()
        val phone = display("p"); val tv = display("t")
        val id = phone.createProfile(user, "Ours", "phone")
        SettingsSync(server, phone).syncNow(); SettingsSync(server, tv).syncNow(); tv.useProfile(user, id)
        phone.updatePrefs(user) { it.copy(appTheme = AppTheme.PAPER) }
        SettingsSync(server, phone).syncNow()
        SettingsSync(server, tv).returned()
        kotlinx.coroutines.withTimeout(5_000) { tv.prefs(user).first { it.appTheme == AppTheme.PAPER } }
        Unit
    }

    /** After an update, a kept page is only what's shown first: nothing in it is taken as still right. */
    @Test fun anUpdateLoadsEveryRowAgain() = runBlocking {
        val dir = folder.root.resolve("cache").absolutePath
        fun cache(version: String) = dev.raven.android.storage.DataCache(dir, version = version)
        cache("1").write("a", "home", dev.raven.android.storage.CachedPage(emptyList(), stamps = "s", customStamps = mapOf("x" to "y")))
        assertEquals("s", cache("1").read("a", "home")?.stamps)
        val after = cache("2").read("a", "home")
        assertEquals(null, after?.stamps)
        assertTrue(after!!.customStamps.isEmpty())
    }
}
