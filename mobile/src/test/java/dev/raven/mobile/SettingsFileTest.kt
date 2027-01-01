package dev.raven.mobile

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.raven.android.AppStores
import dev.raven.android.backup.DeviceBackupManager
import dev.raven.android.backup.SettingsRepairs
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.android.storage.PlaybackSettingsStore
import dev.raven.android.storage.PluginStore
import dev.raven.android.storage.ProfileStore
import dev.raven.android.storage.settingsFile
import dev.raven.core.MediaServer
import dev.raven.core.pages.DeviceKind
import dev.raven.testing.FakeServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A settings file damaged on the device: put right from its copy, else from the server, and said once. */
@org.junit.runner.RunWith(org.robolectric.RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class SettingsFileTest {
    @get:Rule val folder = TemporaryFolder()
    private val key = stringPreferencesKey("settings")

    private fun file(name: String) = File(folder.root, "$name.preferences_pb")
    private fun copy(name: String) = File(folder.root, "$name.preferences_pb.copy")
    private val garbage = ByteArray(64) { 0xFF.toByte() }

    /** The app running once: its files opened, then closed so the next run can open them again. */
    private fun <T> run(block: suspend Run.() -> T): T = runBlocking {
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try { Run(scope).block() } finally { (scope.coroutineContext.job as Job).cancelAndJoin() }
    }

    private inner class Run(private val scope: CoroutineScope) {
        fun store(name: String): DataStore<Preferences> = settingsFile(file(name).absolutePath, scope)
        val stores by lazy { AppStores(store("display"), store("playback"), store("session"), store("search"), store("plugins"), store("profiles"), store("backup")) }
        val repairs by lazy { SettingsRepairs(stores) }
        val playback by lazy { PlaybackSettingsStore(stores.playback) }
        val display by lazy { DisplaySettingsStore(stores.display, DeviceKind.PHONE, "phone") }
        fun backups(server: MediaServer) =
            DeviceBackupManager(stores.backup, server, playback, PluginStore(stores.plugins), display, { emptyList() }, "Phone", { "Model" }, "mobile", "1", repairs)
        suspend fun said() = withTimeout(10_000) { repairs.notice.filterNotNull().first() }.map { it.key }
    }

    @Test fun aDamagedFileTakesItsCopy() {
        listOf(garbage, ByteArray(0), ByteArray(64)).forEach { damage ->
            run { store("a").edit { it[key] = "one" }; store("b") }
            file("a").writeBytes(damage)
            run {
                val a = store("a")
                assertEquals("one", a.data.first()[key])
                a.edit { it[key] = "one" }
            }
            run { assertEquals("still there the next time", "one", store("a").data.first()[key]) }
        }
    }

    @Test fun aFileFromBeforeCopiesGetsOneAsItIsRead() {
        run { store("a").edit { it[key] = "one" } }
        copy("a").delete()
        run { store("a").data.first() }
        file("a").writeBytes(garbage)
        run { assertEquals("one", store("a").data.first()[key]) }
    }

    /** Signing out empties the file: the copy mustn't bring the account back. */
    @Test fun whatWasRemovedStaysRemoved() {
        run { store("a").apply { edit { it[key] = "one" }; edit { it.remove(key) } } }
        run { assertTrue(store("a").data.first().asMap().isEmpty()) }
    }

    @Test fun pinsSurviveADamagedFile() {
        run { ProfileStore(stores.profiles).setParentPin("1234") }
        file("profiles").writeBytes(garbage)
        run {
            assertTrue(ProfileStore(stores.profiles).hasParentPin.first())
            assertEquals(listOf("repair_from_copy"), said())
            repairs.dismiss()
            assertNull(repairs.notice.first())
        }
    }

    /** Neither the file nor its copy can be read: the backup comes back, and is never replaced with defaults meanwhile. */
    @Test fun withNoCopyTheServersBackupComesBack() {
        val fake = FakeServer()
        run {
            playback.update { it.copy(audioDelayMs = 40, overrides = mapOf("vc1" to dev.raven.core.playback.Override.NEVER)) }
            backups(fake).backUpNow().getOrThrow()
        }
        val saved = fake.customPrefs.toMap()
        file("playback").writeBytes(garbage); copy("playback").writeBytes(garbage)
        var reachable = false
        val server = object : MediaServer by fake {
            override suspend fun loadCustomPrefs(prefsId: String, fresh: Boolean) = if (reachable) fake.loadCustomPrefs(prefsId, fresh) else error("offline")
        }
        run {
            val backups = backups(server)
            backups.onSignedIn()
            assertTrue(backups.backUpNow().isFailure)
            delay(4_000)
            assertEquals("the backup is left alone", saved, fake.customPrefs.toMap())
            assertNull("nothing said yet", repairs.notice.first())
            assertEquals(0, playback.current().audioDelayMs)
        }
        reachable = true
        run {
            backups(server).onSignedIn()
            assertEquals(listOf("repair_no_copy", "repair_playback_restored"), said())
            assertEquals(40, playback.current().audioDelayMs)
            repairs.dismiss()
            val history = playback.formatHistory(0)
            assertEquals(history.toString(), 2, history.size)
            assertTrue(history[0], "started it again empty" in history[0])
            assertTrue(history[1], "vc1: Automatic -> NEVER (Raven restored this device's backup" in history[1])
        }
    }

    /** The report goes on saying the copy was used after the notice is dismissed. */
    @Test fun aCopyPutBackIsInTheFormatHistory() {
        run { playback.update { it.copy(overrides = mapOf("vc1" to dev.raven.core.playback.Override.NEVER)) } }
        file("playback").writeBytes(garbage)
        run {
            repairs.dismiss()
            val history = playback.formatHistory(0)
            assertEquals(history.toString(), 2, history.size)
            assertTrue(history[1], "put back the copy" in history[1])
        }
    }

    @Test fun withNoBackupEitherItSaysSo() {
        file("playback").writeBytes(garbage); file("profiles").writeBytes(garbage)
        run {
            backups(FakeServer()).onSignedIn()
            assertEquals(listOf("repair_no_copy", "repair_playback_lost", "repair_pins_lost"), said())
            assertFalse(ProfileStore(stores.profiles).hasParentPin.first())
        }
    }
}
