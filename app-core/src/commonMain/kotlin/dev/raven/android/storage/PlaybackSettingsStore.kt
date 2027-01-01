package dev.raven.android.storage

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.raven.core.playback.FormatChange
import dev.raven.core.playback.FormatChanger
import dev.raven.core.playback.FormatHistory
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.settings.SettingsJson
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json


/** Per-device playback settings in DataStore. Never synced: they describe this device. */
class PlaybackSettingsStore(private val store: DataStore<Preferences>) : PlaybackSettingsRepository {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }
    private val key = stringPreferencesKey("settings")

    /** What's stored; a choice this version can't read costs only itself, never the rest. */
    private fun read(prefs: Preferences): PlaybackSettings =
        prefs[key]?.let { SettingsJson.decode(json, PlaybackSettings.serializer(), it) } ?: PlaybackSettings()

    override val settings: Flow<PlaybackSettings> = store.data.map { prefs ->
        read(prefs)
    }

    override suspend fun current(): PlaybackSettings = settings.first()

    private val beforeKey = stringPreferencesKey("before_check")

    /** Picture & Sound as they were before the last sitting of checks (core `setup/SettingsUndo`); on this device only. */
    val snapshot: Flow<dev.raven.core.setup.SettingsSnapshot?> = store.data.map { prefs ->
        prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.raven.core.setup.SettingsSnapshot>(it) }.getOrNull() }
    }

    /** A check opened: keeps the settings as they are now, unless this sitting already has a snapshot. */
    suspend fun beforeCheck(part: String, nowMs: Long) {
        store.edit { prefs ->
            val current = read(prefs)
            val old = prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.raven.core.setup.SettingsSnapshot>(it) }.getOrNull() }
            if (dev.raven.core.setup.SettingsUndo.shouldTake(old, current, nowMs)) {
                prefs[beforeKey] = json.encodeToString(dev.raven.core.setup.SettingsSnapshot(part, nowMs, current))
            }
        }
    }

    /** Puts the snapshot's settings back (keeping what the checks found) and forgets it. */
    suspend fun undoChecks() {
        store.edit { prefs ->
            val old = prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.raven.core.setup.SettingsSnapshot>(it) }.getOrNull() } ?: return@edit
            val current = read(prefs)
            val restored = dev.raven.core.setup.SettingsUndo.restore(current, old)
            prefs[key] = json.encodeToString(restored)
            note(prefs, current, restored, FormatChanger.CHECKUP_UNDO)
            prefs.remove(beforeKey)
        }
    }

    suspend fun forgetSnapshot() { store.edit { it.remove(beforeKey) } }

    private val seenKey = androidx.datastore.preferences.core.stringSetPreferencesKey("checkup_seen")

    /** The Checkup's reasons the user has seen (core `Checkup.reasonKeys`): the menu's mark is only for new ones. */
    suspend fun checkupSeen(): Set<String> = store.data.first()[seenKey].orEmpty()

    suspend fun markCheckupSeen(keys: Set<String>) { store.edit { it[seenKey] = keys } }

    override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) = updateBy(dev.raven.core.playback.SetBySource.YOU, transform)

    override suspend fun updateBy(by: dev.raven.core.playback.SetBySource, transform: (PlaybackSettings) -> PlaybackSettings) =
        change(by, FormatChanger.of(by), transform)

    /** [update] from a backup, which the format history names as what changed them. */
    internal suspend fun restore(from: FormatChanger, transform: (PlaybackSettings) -> PlaybackSettings) =
        change(dev.raven.core.playback.SetBySource.YOU, from, transform)

    private val historyKey = stringPreferencesKey("format_history")

    /** What changed each format's choice here, and when, for the playback report (core `FormatHistory`); on this device only. */
    suspend fun formatHistory(offsetMs: Long): List<String> = store.data.first().let { FormatHistory.lines(history(it), it.damage(), offsetMs) }

    private fun history(prefs: Preferences): List<FormatChange> =
        prefs[historyKey]?.let { runCatching { json.decodeFromString<List<FormatChange>>(it) }.getOrNull() }.orEmpty()

    private fun note(prefs: MutablePreferences, before: PlaybackSettings, after: PlaybackSettings, by: FormatChanger) {
        val old = history(prefs)
        val new = FormatHistory.add(old, before, after, by, dev.raven.android.nowMs())
        if (new != old) prefs[historyKey] = json.encodeToString(new)
    }

    private suspend fun change(by: dev.raven.core.playback.SetBySource, route: FormatChanger, transform: (PlaybackSettings) -> PlaybackSettings) {
        // Finished even when the page it was made on closes at once.
        withContext(NonCancellable) { store.edit { prefs ->
            val current = read(prefs)
            val changed = transform(current)
            // Each format whose choice changed remembers who set it (shown in Formats).
            val stamped = dev.raven.core.playback.FormatChoices.stamp(current, changed, by, dev.raven.android.nowMs())
            // (Only what changed is written, so what another version stored beside it stays.)
            prefs[key] = SettingsJson.patch(json, PlaybackSettings.serializer(), prefs[key], current, stamped)
            note(prefs, current, stamped, route)
            // The user's own change while a sitting of checks can still be undone: made in the snapshot
            // too, so Checkup's Undo puts back only what the checks changed.
            if (by !in dev.raven.core.setup.SettingsUndo.CHECK_SOURCES && changed != current) {
                prefs[beforeKey]?.let { runCatching { json.decodeFromString<dev.raven.core.setup.SettingsSnapshot>(it) }.getOrNull() }?.let { old ->
                    prefs[beforeKey] = json.encodeToString(old.copy(settings = dev.raven.core.setup.SettingsUndo.carry(current, changed, old.settings)))
                }
            }
        } }
    }
}
