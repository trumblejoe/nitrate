package dev.raven.android.storage

import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okio.FileSystem
import okio.Path
import okio.Path.Companion.toPath
import okio.buffer
import okio.use

/**
 * How a settings file that couldn't be read was put right, kept in the file itself ([REPAIRED])
 * until the user has been told (`backup/SettingsRepairs`), so it outlasts the app closing.
 */
internal enum class Repair {
    /** Just found damaged: [CopyCheck] settles it before anything reads the file. */
    DAMAGED,

    /** Replaced with the copy kept beside it. */
    COPY,

    /** Started again empty: the copy was no use either. */
    EMPTY,

    /** Started again empty, then filled from what the user's server keeps. */
    SERVER,

    /** Started again empty, and the server had nothing for it. */
    LOST,
}

internal val REPAIRED = stringPreferencesKey("raven_repaired")

/** When the file was last found damaged, and whether its copy took its place: kept after the user has been told, for the playback report. */
private val DAMAGED_AT = longPreferencesKey("raven_damaged_at")
private val DAMAGE_COPIED = booleanPreferencesKey("raven_damage_copied")

internal fun Preferences.damage(): dev.raven.core.playback.SettingsDamage? =
    this[DAMAGED_AT]?.let { dev.raven.core.playback.SettingsDamage(it, this[DAMAGE_COPIED] == true) }

private fun Preferences.damagedNow(fromCopy: Boolean): Preferences = toMutablePreferences().apply {
    this[DAMAGED_AT] = dev.raven.android.nowMs()
    this[DAMAGE_COPIED] = fromCopy
}

internal fun Preferences.repair(): Repair? = this[REPAIRED]?.let { stored -> Repair.entries.find { it.name == stored } }

/**
 * The settings file at [path] (one instance per file per process). A copy of what was last saved is
 * kept beside it, and takes its place when the file is damaged (power lost while writing), so
 * nothing needs the server and what is kept nowhere else (sign-ins, PINs) survives too. With no
 * usable copy the file starts again empty rather than stopping the app from opening.
 */
fun settingsFile(path: String, scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())): DataStore<Preferences> {
    val copy = SettingsCopy("$path.copy".toPath())
    val inner = PreferenceDataStoreFactory.createWithPath(
        corruptionHandler = ReplaceFileCorruptionHandler { preferencesOf(REPAIRED to Repair.DAMAGED.name) },
        migrations = listOf(CopyCheck(copy)),
        scope = scope,
        produceFile = { path.toPath() },
    )
    return CopiedDataStore(inner, copy)
}

/**
 * Runs once as the file is first read, putting the copy in a damaged file's place. A file cut to nothing reads as "no settings" rather than as
 * damaged, so an empty one with a copy beside it that isn't takes the copy; and a file from before
 * copies were kept gets its first one.
 */
private class CopyCheck(private val copy: SettingsCopy) : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean {
        if (currentData.repair() == Repair.DAMAGED) return true
        if (currentData.asMap().isEmpty()) return copy.usable() != null
        if (!copy.exists()) copy.write(currentData)
        return false
    }

    override suspend fun migrate(currentData: Preferences): Preferences {
        val kept = copy.usable() ?: return preferencesOf(REPAIRED to Repair.EMPTY.name).damagedNow(fromCopy = false)
        // A copy made while its file still waited for the server goes on waiting.
        return if (kept.repair() == Repair.EMPTY) kept else kept.toMutablePreferences().apply { this[REPAIRED] = Repair.COPY.name }.damagedNow(fromCopy = true)
    }

    override suspend fun cleanUp() = Unit
}

/** [inner], with every change written to [copy] once it is safely in the file. */
private class CopiedDataStore(private val inner: DataStore<Preferences>, private val copy: SettingsCopy) : DataStore<Preferences> {
    private val lock = Mutex()
    private var copied: Preferences? = null

    override val data: Flow<Preferences> get() = inner.data

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
        val saved = inner.updateData(transform)
        withContext(NonCancellable + Dispatchers.IO) {
            lock.withLock {
                // What's in the file now, not [saved]: of two changes at once, the later one stays in the copy.
                val now = inner.data.first()
                if (now != copied && copy.write(now)) copied = now
            }
        }
        return saved
    }
}

/** The copy beside a settings file. Never throws: without one, the file works as it would alone. */
private class SettingsCopy(private val path: Path) {
    private val fs = FileSystem.SYSTEM

    fun exists(): Boolean = runCatching { fs.exists(path) }.getOrDefault(false)

    /** What the copy holds; null when there is none, it's damaged too, or it's empty. */
    suspend fun usable(): Preferences? = runCatching { fs.source(path).buffer().use { PreferencesSerializer.readFrom(it) } }.getOrNull()?.takeIf { it.asMap().isNotEmpty() }

    /** Written aside and moved into place, so a copy is always whole. */
    suspend fun write(settings: Preferences): Boolean = runCatching {
        path.parent?.let { fs.createDirectories(it) }
        val aside = "$path.tmp".toPath()
        fs.openReadWrite(aside).use { file ->
            file.resize(0)
            file.sink().buffer().use { PreferencesSerializer.writeTo(settings, it) }
            file.flush()
        }
        fs.atomicMove(aside, path)
    }.isSuccess
}
