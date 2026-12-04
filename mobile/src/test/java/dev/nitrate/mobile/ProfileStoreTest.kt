package dev.nitrate.mobile

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.nitrate.android.storage.ProfileStore
import dev.nitrate.core.family.PinTries
import dev.nitrate.core.family.TitleLockSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** PINs are kept only as a salted, slow hash; wrong tries make the pad wait; the title lock stays on the device. */
class ProfileStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val data by lazy {
        PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + SupervisorJob())) { folder.newFile("profiles.preferences_pb").also { it.delete() } }
    }
    private val store by lazy { ProfileStore(data) }

    @Test fun pinsAreSaltedSoTheSamePinNeverStoresTheSame() = runBlocking {
        store.setPin("home|sam", "1234")
        store.setPin("home|mia", "1234")
        val stored = data.data.first().asMap().filterKeys { it.name.startsWith("pin:") }.values.map { it as String }
        assertEquals(2, stored.toSet().size)
        assertTrue(stored.all { it.startsWith("v2:") && "1234" !in it })
        assertTrue(store.check("home|sam", "1234"))
        assertFalse(store.check("home|sam", "4321"))
        assertTrue(store.check("home|nobody", "0000"))
    }

    @Test fun aPinSavedByAnEarlierVersionCountsAsNoneUntilSetAgain() = runBlocking {
        val old = "nitrate-pin|home|sam|2468".encodeUtf8().sha256().hex()
        data.edit { it[stringPreferencesKey("pin:home|sam")] = old }
        assertFalse(store.hasPin("home|sam"))
        assertTrue("home|sam" !in store.locked.first())
    }

    @Test fun wrongTriesMakeThePadWaitEvenForTheRightPin() = runBlocking {
        store.setParentPin("9876")
        repeat(PinTries.FREE) { assertFalse(store.checkParent("0000")) }
        assertTrue(store.tryAgainAt.first() > 0)
        assertFalse(store.checkParent("9876"))
    }

    @Test fun theTitleLockStaysWithTheParentPin() = runBlocking {
        assertFalse(store.hasParentPin.first())
        assertFalse(store.checkParent("1111"))
        store.setParentPin("1111")
        store.setTitleLock(TitleLockSettings(aboveAge = 12, lockUnrated = true))
        assertEquals(TitleLockSettings(12, true), store.titleLock.first())
        assertTrue(store.checkParent("1111"))
        store.setParentPin(null)
        assertFalse(store.titleLock.first().on)
    }
}
