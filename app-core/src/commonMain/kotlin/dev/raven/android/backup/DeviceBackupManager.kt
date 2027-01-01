package dev.raven.android.backup

import dev.raven.android.words.string
import dev.raven.core.words.words
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.raven.android.storage.PlaybackSettingsStore
import dev.raven.core.playback.FormatChanger
import dev.raven.android.storage.PluginStore
import dev.raven.android.storage.Repair
import dev.raven.core.MediaServer
import dev.raven.core.backup.BackupCloud
import dev.raven.core.backup.SavedBackup
import dev.raven.core.backup.SavedBackups
import dev.raven.core.backup.BackupSummary
import dev.raven.core.backup.DeviceBackup
import dev.raven.core.backup.DeviceBackups
import dev.raven.core.backup.DeviceSettings
import dev.raven.core.backup.Difference
import dev.raven.core.plugins.RavenPlugin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Offered after signing in on a device that hasn't backed up for this account yet. */
data class SetupOffer(val accountKey: String, val backups: List<BackupSummary>)

/** A backup ready to apply: what this device has, what it would have, and the differences. */
data class RestorePreview(
    val source: BackupSummary,
    val current: DeviceSettings,
    val next: DeviceSettings,
    val differences: List<Difference>,
    /** Hardware results come too (the backup is from the same model). */
    val sameModel: Boolean,
    /** A saved backup's display settings, put into the profile this device uses on apply; null: none. */
    val display: Map<String, String>? = null,
    /**
     * The same restore with what belongs to the TV and sound system too, for when the user says they're
     * the same ones; null: nothing to ask (this device's own backup, another kind of app, or none in it).
     */
    val withRoom: RestorePreview? = null,
)

/**
 * Backs this device's own settings (playback and plugins) up to the signed-in user's Jellyfin data
 * a few seconds after any change, and restores another device's backup when the user chooses one,
 * after showing what would change. Never applies anything by itself, and never overwrites a
 * backup before the user has answered the first "set this device up like…" question.
 */
class DeviceBackupManager(
    private val store: DataStore<Preferences>,
    private val server: MediaServer,
    private val playback: PlaybackSettingsStore,
    private val plugins: PluginStore,
    private val display: dev.raven.android.storage.DisplaySettingsStore,
    private val pluginList: () -> List<RavenPlugin>,
    private val deviceName: String,
    private val model: () -> String,
    private val app: String,
    private val version: String,
    private val repairs: SettingsRepairs,
) {
    private val cloud = BackupCloud(server)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pushJob: Job? = null
    private val settledKey = stringSetPreferencesKey("settled")

    private val _offer = MutableStateFlow<SetupOffer?>(null)
    /** The first-time "set this device up like…" question, when there is one. */
    val offer: StateFlow<SetupOffer?> = _offer

    /**
     * The first-time question is out of the way for this account (answered, or there was nothing
     * to ask): other first-run questions wait for it, since a restore may answer them.
     */
    val settled = store.data.map { prefs -> server.currentAccountKey?.let { it in prefs[settledKey].orEmpty() } == true }

    /** When this account's backup was last saved from this device. */
    val lastSaved = store.data.map { it[savedKey(server.currentAccountKey)] }

    val deviceId: String get() = server.deviceId.orEmpty()

    init {
        scope.launch {
            combine(playback.settings, plugins.enabledOverrides, plugins.allRaw, display.activeProfileOf { server.userId }) { p, e, r, d -> DeviceSettings(p, e, r, d) }
                .distinctUntilChanged()
                .collect { schedulePush() }
        }
    }

    /** After signing in or switching account: back up, or ask once how to set this device up. */
    fun onSignedIn() {
        val key = server.currentAccountKey ?: return
        scope.launch {
            restoreRepaired()
            if (isSettled(key)) { push(); return@launch }
            // Offline: ask next time instead of guessing.
            val backups = runCatching { cloud.list() }.getOrNull() ?: return@launch
            if (backups.isEmpty()) {
                settle(key)
                push()
            } else {
                _offer.value = SetupOffer(key, backups)
            }
        }
    }

    /** Every backup of this account, newest first (this device's own included). */
    suspend fun backups(): List<BackupSummary> = cloud.list()

    /** What restoring [summary]'s backup would change here. */
    suspend fun preview(summary: BackupSummary): RestorePreview? {
        val backup = cloud.load(summary.deviceId) ?: return null
        return preview(backup)
    }

    /** What restoring a backup read from a file would change here; null if the file isn't one. */
    suspend fun previewFile(bytes: ByteArray): RestorePreview? {
        val backup = runCatching { DeviceBackups.json.decodeFromString(DeviceBackup.serializer(), bytes.decodeToString()) }.getOrNull() ?: return null
        return preview(backup)
    }

    private suspend fun preview(backup: DeviceBackup): RestorePreview {
        val current = currentSettings()
        val own = DeviceBackups.ownDevice(backup.deviceId, deviceId)
        val same = own || DeviceBackups.sameModel(backup.summary, model())
        val plain = previewOf(backup, current, DeviceBackups.restored(current, backup.settings, same, ownDevice = own), same)
        // The TV and sound system are another device's own: they come only when the user says they're the same.
        if (own || backup.app != app) return plain
        val room = previewOf(backup, current, DeviceBackups.restored(current, backup.settings, same, sameRoom = true), same)
        return if (room.next.playback == plain.next.playback) plain else plain.copy(withRoom = room)
    }

    private suspend fun previewOf(backup: DeviceBackup, current: DeviceSettings, next: DeviceSettings, same: Boolean): RestorePreview {
        val list = pluginList()
        val names = (dev.raven.core.pages.DisplayProfiles.BUILT_IN + server.userId?.let { display.profiles(it).first() }.orEmpty()).associate { it.id to it.name }
        // A profile the backup used that this account no longer has stays as it is here.
        val usable = next.copy(displayProfile = next.displayProfile?.takeIf { it in names } ?: current.displayProfile)
        val diffs = DeviceBackups.differences(current, usable, list.associate { it.id to it.name.string() }, list.associate { it.id to it.enabledByDefault }, names)
        return RestorePreview(backup.summary, current, usable, diffs, same)
    }

    /** The saved backups of every display profile this account has (grouping is the screen's: [SavedBackups.byDevice]). */
    suspend fun savedBackups(): List<SavedBackup> {
        val user = server.userId ?: return emptyList()
        val ids = dev.raven.core.pages.DisplayProfiles.BUILT_IN.map { it.id } + display.profiles(user).first().map { it.id }
        return cloud.saved(ids)
    }

    /** The display profile this device uses, and its name (saved backups are kept by it). */
    suspend fun currentProfile(): Pair<String, String>? {
        val user = server.userId ?: return null
        return display.activeProfile(user).first() to display.activeProfileName(user).first()
    }

    /**
     * Saves a backup by hand into the next free slot of this device's profile: the profile's display
     * settings and this device's own. Fails, saving nothing, when the profile already has [SavedBackups.MAX].
     */
    suspend fun saveBackup(): Result<SavedBackup> = runCatching {
        val user = server.userId ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("not_signed_in"))
        val (profileId, profileName) = currentProfile() ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("not_signed_in"))
        val taken = cloud.saved(listOf(profileId)).map { it.slot }
        val slot = SavedBackups.freeSlot(taken) ?: error("This profile already has ${SavedBackups.MAX} saved backups. Delete one first.")
        val backup = SavedBackup(
            slot = slot, profileId = profileId, profileName = profileName, savedAtMs = dev.raven.android.nowMs(),
            device = backupOfThisDevice(), display = display.profileEntries(user, profileId),
        )
        cloud.save(backup)
        backup
    }

    /** Deletes a saved backup: the screens offer it only once the backup has been unlocked. */
    suspend fun deleteSaved(backup: SavedBackup): Result<Unit> = runCatching { cloud.delete(backup) }

    /**
     * What restoring a saved backup would change here: this device's own settings as from any backup
     * (what comes from another device: core `SettingsBelonging`), and its display settings put into the profile this
     * device uses (this device keeps its own profile: it doesn't switch to the saving one).
     */
    suspend fun preview(saved: SavedBackup): RestorePreview {
        val base = preview(saved.device)
        return withDisplay(base, saved).copy(withRoom = base.withRoom?.let { withDisplay(it, saved) })
    }

    private suspend fun withDisplay(base: RestorePreview, saved: SavedBackup): RestorePreview {
        val next = base.next.copy(displayProfile = base.current.displayProfile)
        val user = server.userId
        val now = user?.let { u -> currentProfile()?.first?.let { display.profileEntries(u, it) } }.orEmpty()
        val displayChanges = now != saved.display
        val diffs = DeviceBackups.differences(base.current, next, pluginList().associate { it.id to it.name.string() }, pluginList().associate { it.id to it.enabledByDefault },
            (dev.raven.core.pages.DisplayProfiles.BUILT_IN + user?.let { display.profiles(it).first() }.orEmpty()).associate { it.id to it.name }) +
            listOfNotNull(Difference(words("backup_section_display"), words("backup_display_settings"), words("backup_current_settings"), words("backup_saved_settings", saved.profileName, saved.name)).takeIf { displayChanges })
        return base.copy(next = next, differences = diffs, display = saved.display.takeIf { displayChanges })
    }

    /** Applies [preview] to this device, then backs the result up. */
    suspend fun apply(preview: RestorePreview) {
        // The user's own choice of backup: nothing is left to fetch for a file that was damaged.
        repairs.settle(repairs.waiting(), Repair.SERVER)
        playback.restore(FormatChanger.BACKUP) { preview.next.playback }
        preview.next.pluginsEnabled.forEach { (id, on) -> if (preview.current.pluginsEnabled[id] != on) plugins.setEnabled(id, on) }
        preview.next.pluginSettings.forEach { (id, raw) -> if (preview.current.pluginSettings[id] != raw) plugins.saveRaw(id, raw) }
        val user = server.userId
        val profile = preview.next.displayProfile
        if (user != null && profile != null && profile != preview.current.displayProfile) display.useProfile(user, profile)
        // A saved backup's display settings, into the profile this device uses.
        if (user != null && preview.display != null) display.restoreProfile(user, preview.display)
        finishOffer()
        push()
    }

    /** "Not now": this device starts backing up, keeping its own earlier backup (from before a reinstall) apart. */
    suspend fun notNow() {
        val offer = _offer.value
        if (offer != null && offer.backups.any { it.deviceId == deviceId }) runCatching { cloud.keepEarlier(deviceId) }
        finishOffer()
        push()
    }

    /** Backs up now, for the Settings button. */
    suspend fun backUpNow(): Result<Unit> {
        val key = server.currentAccountKey ?: return Result.failure(dev.raven.core.words.WordsException(dev.raven.core.words.words("backup_not_signed_in")))
        if (!restoreRepaired()) return Result.failure(dev.raven.core.words.WordsException(words("repair_backup_waits")))
        settle(key)
        _offer.value = null
        return runCatching { cloud.save(backupOfThisDevice()) }.onSuccess { markSaved(key) }
    }

    /** This device's settings as a file. */
    suspend fun exportFile(): ByteArray = DeviceBackups.json.encodeToString(DeviceBackup.serializer(), backupOfThisDevice()).encodeToByteArray()

    private suspend fun finishOffer() {
        (_offer.value?.accountKey ?: server.currentAccountKey)?.let { settle(it) }
        _offer.value = null
    }

    private fun schedulePush() {
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DELAY_MS)
            push()
        }
    }

    private suspend fun push() {
        val key = server.currentAccountKey ?: return
        if (server.userId == null || !isSettled(key) || !restoreRepaired()) return
        runCatching { cloud.save(backupOfThisDevice()) }.onSuccess { markSaved(key) }
    }

    private val restoring = Mutex()

    /**
     * Settings that started again empty because their file was damaged take this device's own backup
     * (the whole of it: the same device). False while the server can't be asked: nothing is backed
     * up until then, or the defaults would replace the backup. Never stopped halfway: what it
     * restores is itself a change, which starts the next [schedulePush].
     */
    private suspend fun restoreRepaired(): Boolean = withContext(NonCancellable) {
        restoring.withLock {
            val waiting = repairs.waiting()
            if (waiting.isEmpty()) return@withLock true
            val user = server.userId ?: return@withLock false
            val backup = runCatching { cloud.load(deviceId) }.getOrElse { return@withLock false }?.settings
            if (backup != null) {
                if (SettingsRepairs.Part.PLAYBACK in waiting) playback.restore(FormatChanger.REPAIR) { backup.playback }
                if (SettingsRepairs.Part.PLUGINS in waiting) {
                    backup.pluginsEnabled.forEach { (id, on) -> plugins.setEnabled(id, on) }
                    backup.pluginSettings.forEach { (id, raw) -> plugins.saveRaw(id, raw) }
                }
                if (SettingsRepairs.Part.DISPLAY in waiting) backup.displayProfile?.let { display.useProfile(user, it) }
            }
            repairs.settle(waiting, if (backup != null) Repair.SERVER else Repair.LOST)
            true
        }
    }

    private suspend fun currentSettings() = DeviceSettings(
        playback.current(), plugins.enabledOverrides.first(), plugins.allRaw.first(),
        displayProfile = server.userId?.let { display.activeProfile(it).first() },
    )

    private suspend fun backupOfThisDevice() = DeviceBackup(
        deviceId = deviceId,
        deviceName = deviceName,
        model = model(),
        app = app,
        appVersion = version,
        savedAtMs = dev.raven.android.nowMs(),
        settings = currentSettings(),
    )

    /** Whether this device was already set up for the account [key] (answered the backup offer). */
    suspend fun isSettled(key: String) = key in store.data.first()[settledKey].orEmpty()
    private suspend fun settle(key: String) { store.edit { it[settledKey] = it[settledKey].orEmpty() + key } }
    private suspend fun markSaved(key: String) { store.edit { it[savedKey(key)] = dev.raven.android.nowMs() } }
    private fun savedKey(account: String?) = longPreferencesKey("saved_${account.orEmpty()}")

    private companion object {
        const val PUSH_DELAY_MS = 3_000L
    }
}
