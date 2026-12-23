package dev.nitrate.android.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

/**
 * The first-run setup (core `setup/FirstRunSetup`): whether this device finished it (device-only,
 * kept beside the backup state, never synced or backed up) and whether it's showing now. While it
 * shows, the separate prompts it replaces (backup offer, speakers, update offers) wait.
 */
class FirstRunSetupStore(private val store: DataStore<Preferences>) {
    private val doneKey = booleanPreferencesKey("first_run_setup_done")
    /** The setup's steps as they were when it last ran here (core `SetupStep` names): an update's new ones show in the Checkup. */
    private val seenKey = androidx.datastore.preferences.core.stringSetPreferencesKey("first_run_setup_seen")
    private val _active = MutableStateFlow(false)
    private val _only = MutableStateFlow<Set<dev.nitrate.core.setup.SetupStep>?>(null)

    /** While it shows: only these steps (the Checkup's "New since your setup"); null: every step that applies. */
    val only: StateFlow<Set<dev.nitrate.core.setup.SetupStep>?> = _only

    /** Asked for from Settings ("Set up this device again"), so steps already answered elsewhere are asked too. */
    var again: Boolean = false
        private set

    /**
     * The steps this device's setup has seen; null when it hasn't finished a setup (nothing is "new
     * since" one). One finished before they were counted saw this version's steps.
     */
    suspend fun seenSteps(): Set<String>? {
        val prefs = store.data.first()
        if (prefs[doneKey] != true) return null
        return prefs[seenKey] ?: dev.nitrate.core.setup.SetupStep.entries.map { it.name }.toSet()
    }

    /** The Checkup's "New since your setup": the setup with only [steps]. */
    fun runOnly(steps: Set<dev.nitrate.core.setup.SetupStep>) {
        _only.value = steps
        _active.value = true
    }

    /** The setup is showing (or about to). */
    val active: StateFlow<Boolean> = _active

    suspend fun isDone(): Boolean = store.data.first()[doneKey] == true

    /**
     * After a sign-in: starts the setup when it applies (core `FirstRunSetup.shouldRun`). A device that
     * was set up for this account before the setup existed is marked done without seeing it.
     */
    suspend fun onSignedIn(accountSettledBefore: Boolean) {
        val done = isDone()
        if (!done && accountSettledBefore) markDone()
        if (dev.nitrate.core.setup.FirstRunSetup.shouldRun(done, accountSettledBefore)) _active.value = true
    }

    /** Settings → "Set up this device again". */
    fun rerun() {
        again = true
        _only.value = null
        _active.value = true
    }

    /** Finished or left: the other prompts may show again. */
    suspend fun finish() {
        markDone()
        _only.value = null
        again = false
        _active.value = false
    }

    private suspend fun markDone() {
        store.edit {
            it[doneKey] = true
            it[seenKey] = dev.nitrate.core.setup.SetupStep.entries.map { s -> s.name }.toSet()
        }
    }
}
