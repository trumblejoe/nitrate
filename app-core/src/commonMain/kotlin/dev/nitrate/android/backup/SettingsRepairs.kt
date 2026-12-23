package dev.nitrate.android.backup

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import dev.nitrate.android.AppStores
import dev.nitrate.android.storage.REPAIRED
import dev.nitrate.android.storage.Repair
import dev.nitrate.android.storage.repair
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/**
 * Settings files that were damaged on this device and put right as they were read
 * (`storage/SettingsFile`): which still wait for the server ([waiting], filled by
 * [DeviceBackupManager]), and what to tell the user once ([notice]).
 */
class SettingsRepairs(private val stores: AppStores) {
    /** The files the user's server keeps something for. */
    internal enum class Part { PLAYBACK, PLUGINS, DISPLAY }

    private fun store(part: Part): DataStore<Preferences> = when (part) {
        Part.PLAYBACK -> stores.playback
        Part.PLUGINS -> stores.plugins
        Part.DISPLAY -> stores.display
    }

    /** Started again empty and not yet filled from the server: until then they mustn't replace the backup there. */
    internal suspend fun waiting(): Set<Part> = Part.entries.filter { store(it).data.first().repair() == Repair.EMPTY }.toSet()

    internal suspend fun settle(parts: Set<Part>, how: Repair) = parts.forEach { part -> store(part).edit { it[REPAIRED] = how.name } }

    /** What happened, a paragraph each; null when nothing did, while the server is still to be asked, or once [dismiss]ed. */
    val notice: Flow<List<Words>?> = combine(listOf(stores.playback, stores.plugins, stores.display, stores.session, stores.profiles).map { it.data }) { all ->
        val (playback, plugins, display, session, profiles) = all.map { it.repair() }
        lines(playback, plugins, display, session, profiles)
    }.distinctUntilChanged()

    suspend fun dismiss() {
        listOf(stores.playback, stores.plugins, stores.display, stores.session, stores.profiles).forEach { store ->
            if (store.data.first().repair() != null) store.edit { it.remove(REPAIRED) }
        }
    }

    private fun lines(playback: Repair?, plugins: Repair?, display: Repair?, session: Repair?, profiles: Repair?): List<Words>? {
        val all = listOfNotNull(playback, plugins, display, session, profiles)
        if (all.isEmpty() || Repair.EMPTY in listOf(playback, plugins, display)) return null
        return buildList {
            add(if (Repair.COPY in all) words("repair_from_copy") else words("repair_no_copy"))
            if (playback == Repair.SERVER) add(words("repair_playback_restored"))
            if (playback == Repair.LOST) add(words("repair_playback_lost"))
            if (plugins == Repair.SERVER) add(words("repair_plugins_restored"))
            if (plugins == Repair.LOST) add(words("repair_plugins_lost"))
            // SettingsSync brings these back; the backup only says which display profile this device uses.
            if (display == Repair.SERVER || display == Repair.LOST) add(words("repair_display"))
            if (session == Repair.EMPTY) add(words("repair_accounts_lost"))
            if (profiles == Repair.EMPTY) add(words("repair_pins_lost"))
        }
    }
}
