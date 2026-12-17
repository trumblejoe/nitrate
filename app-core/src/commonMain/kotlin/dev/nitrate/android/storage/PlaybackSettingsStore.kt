package dev.nitrate.android.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json


/** Per-device playback settings in DataStore. Never synced: they describe this device. */
class PlaybackSettingsStore(private val store: DataStore<Preferences>) : PlaybackSettingsRepository {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val key = stringPreferencesKey("settings")

    override val settings: Flow<PlaybackSettings> = store.data.map { prefs ->
        prefs[key]?.let { runCatching { json.decodeFromString<PlaybackSettings>(it) }.getOrNull() } ?: PlaybackSettings()
    }

    override suspend fun current(): PlaybackSettings = settings.first()

    private val beforeKey = stringPreferencesKey("before_check")

    /** Picture & Sound as they were before the last sitting of checks (core `setup/SettingsUndo`); on this device only. */
    val snapshot: Flow<dev.nitrate.core.setup.SettingsSnapshot?> = store.data.map { prefs ->
        prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.nitrate.core.setup.SettingsSnapshot>(it) }.getOrNull() }
    }

    /** A check opened: keeps the settings as they are now, unless this sitting already has a snapshot. */
    suspend fun beforeCheck(part: String, nowMs: Long) {
        store.edit { prefs ->
            val current = prefs[key]?.let { runCatching { json.decodeFromString<PlaybackSettings>(it) }.getOrNull() } ?: PlaybackSettings()
            val old = prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.nitrate.core.setup.SettingsSnapshot>(it) }.getOrNull() }
            if (dev.nitrate.core.setup.SettingsUndo.shouldTake(old, current, nowMs)) {
                prefs[beforeKey] = json.encodeToString(dev.nitrate.core.setup.SettingsSnapshot(part, nowMs, current))
            }
        }
    }

    /** Puts the snapshot's settings back (keeping what the checks found) and forgets it. */
    suspend fun undoChecks() {
        store.edit { prefs ->
            val old = prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.nitrate.core.setup.SettingsSnapshot>(it) }.getOrNull() } ?: return@edit
            val current = prefs[key]?.let { runCatching { json.decodeFromString<PlaybackSettings>(it) }.getOrNull() } ?: PlaybackSettings()
            prefs[key] = json.encodeToString(dev.nitrate.core.setup.SettingsUndo.restore(current, old))
            prefs.remove(beforeKey)
        }
    }

    suspend fun forgetSnapshot() { store.edit { it.remove(beforeKey) } }

    private val seenKey = androidx.datastore.preferences.core.stringSetPreferencesKey("checkup_seen")

    /** The Checkup's reasons the user has seen (core `Checkup.reasonKeys`): the menu's mark is only for new ones. */
    suspend fun checkupSeen(): Set<String> = store.data.first()[seenKey].orEmpty()

    suspend fun markCheckupSeen(keys: Set<String>) { store.edit { it[seenKey] = keys } }

    override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) = updateBy(dev.nitrate.core.playback.SetBySource.YOU, transform)

    override suspend fun updateBy(by: dev.nitrate.core.playback.SetBySource, transform: (PlaybackSettings) -> PlaybackSettings) {
        store.edit { prefs ->
            val current = prefs[key]?.let { runCatching { json.decodeFromString<PlaybackSettings>(it) }.getOrNull() } ?: PlaybackSettings()
            val changed = transform(current)
            // Each format whose choice changed remembers who set it (shown in Formats).
            prefs[key] = json.encodeToString(dev.nitrate.core.playback.FormatChoices.stamp(current, changed, by, dev.nitrate.android.nowMs()))
            // The user's own change while a sitting of checks can still be undone: made in the snapshot
            // too, so Checkup's Undo puts back only what the checks changed.
            if (by !in dev.nitrate.core.setup.SettingsUndo.CHECK_SOURCES && changed != current) {
                prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.nitrate.core.setup.SettingsSnapshot>(it) }.getOrNull() }?.let { old ->
                    prefs[beforeKey] = json.encodeToString(old.copy(settings = dev.nitrate.core.setup.SettingsUndo.carry(current, changed, old.settings)))
                }
            }
        }
    }
}
