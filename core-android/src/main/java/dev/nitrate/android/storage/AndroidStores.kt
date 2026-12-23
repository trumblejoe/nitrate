package dev.nitrate.android.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlin.properties.ReadOnlyProperty

// The DataStore files behind the shared stores (one per file per process), where Android has
// always kept them.
internal val Context.playbackDataStore by androidSettingsFile(name = "playback_settings")
internal val Context.searchStore by androidSettingsFile(name = "search_history")
internal val Context.pluginDataStore by androidSettingsFile(name = "plugins")
internal val Context.profilesDataStore by androidSettingsFile(name = "profiles")
internal val Context.displayDataStore by androidSettingsFile(name = "display_settings")

/** Display settings in the file Android has always used. */
fun DisplaySettingsStore(context: Context, deviceKind: dev.nitrate.core.pages.DeviceKind = dev.nitrate.core.pages.DeviceKind.PHONE, deviceName: String) =
    DisplaySettingsStore(context.applicationContext.displayDataStore, deviceKind, deviceName)

/** Last time's screens, in the app's cache folder. */
fun DataCache(context: Context) = DataCache(context.cacheDir.absolutePath)

/** Last time's library lists, in the shared preferences Android has always used. */
fun LibraryCache(context: Context): LibraryCache {
    val prefs = context.getSharedPreferences("libraries", Context.MODE_PRIVATE)
    return LibraryCache(object : KeyValues {
        override fun get(key: String) = prefs.getString(key, null)
        override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
    })
}
internal val Context.sessionDataStore by androidSettingsFile(name = "session")
internal val Context.backupDataStore by androidSettingsFile(name = "device_backup")

/** A [settingsFile] where `preferencesDataStore` keeps its files, opened once per process as that does. */
internal fun androidSettingsFile(name: String): ReadOnlyProperty<Context, DataStore<Preferences>> {
    val lock = Any()
    var opened: DataStore<Preferences>? = null
    return ReadOnlyProperty { context, _ ->
        synchronized(lock) { opened ?: settingsFile(context.applicationContext.preferencesDataStoreFile(name).absolutePath).also { opened = it } }
    }
}
