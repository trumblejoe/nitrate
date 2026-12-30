package dev.raven.android.storage

import dev.raven.android.words.string
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.raven.core.pages.CustomPage
import dev.raven.core.playback.LanguageChoice
import dev.raven.core.playback.TrackMemoryStore
import dev.raven.core.pages.DeviceKind
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.DisplayProfile
import dev.raven.core.pages.DisplayProfiles
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.OwnRowLook
import dev.raven.core.pages.PageLayout
import dev.raven.core.pages.RowLooks
import dev.raven.core.pages.titleBySource
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.settings.SettingsJson
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/**
 * Per-user display settings: row overrides (row key to [RowDisplay]), page layouts and view
 * options, what's shown about items, custom pages and per-series languages.
 *
 * Each user's entries are a flat map of name to JSON so the whole set can be synced with the
 * server ([SettingsSync]). Most settings belong to a display profile ([DisplayProfiles]): this
 * device's choice of profile is kept here only ("active_<user>", never synced), and names are
 * stored under that profile. A built-in profile is never written to: the first change made on one
 * saves into a new profile named after this device.
 */
class DisplaySettingsStore(
    private val store: DataStore<Preferences>,
    /** Which built-in profile this device starts on. */
    val deviceKind: DeviceKind = DeviceKind.PHONE,
    /** Name for a profile started by a change made on a built-in one. */
    private val deviceName: String,
) {
    @PublishedApi
    // An option from a newer version (a new row style or ink) reads as the default instead of
    // making the whole entry unreadable.
    internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = false; coerceInputValues = true }

    /** Called after any local change, with the user whose settings changed. */
    var onChanged: (userId: String) -> Unit = {}

    /** One change to what's stored, in the order asked for, finished even when the page it was made on closes at once. */
    @PublishedApi
    internal suspend fun change(edit: suspend (MutablePreferences) -> Unit) {
        withContext(NonCancellable) { store.edit(edit) }
    }

    private fun prefix(userId: String) = "u_$userId::"
    private fun prefKey(userId: String, name: String) = stringPreferencesKey(prefix(userId) + name)
    private fun activeKey(userId: String) = stringPreferencesKey("active_$userId")

    // ---- Profiles ----

    private fun customProfiles(prefs: Preferences, userId: String): List<DisplayProfile> =
        prefs[prefKey(userId, DisplayProfiles.PROFILES)]?.let { DisplayProfiles.profilesOf(mapOf(DisplayProfiles.PROFILES to it)) }.orEmpty()

    /** The profile this device uses for [userId]: its choice, else "My settings" if there is one, else the built-in for this kind of device. */
    @PublishedApi
    internal fun activeId(prefs: Preferences, userId: String): String {
        val custom = customProfiles(prefs, userId)
        val chosen = prefs[activeKey(userId)]
        return when {
            chosen != null && (DisplayProfiles.isBuiltIn(chosen) || custom.any { it.id == chosen }) -> chosen
            custom.any { it.id == DisplayProfiles.MIGRATED_ID } -> DisplayProfiles.MIGRATED_ID
            else -> deviceKind.builtInId
        }
    }

    @PublishedApi
    internal fun resolve(prefs: Preferences, userId: String, name: String) =
        prefKey(userId, DisplayProfiles.scoped(activeId(prefs, userId), name))

    /** The user's own profiles (built-in ones are [DisplayProfiles.BUILT_IN]). */
    fun profiles(userId: String): Flow<List<DisplayProfile>> = store.data.map { customProfiles(it, userId) }

    /** The id of the profile this device uses. */
    fun activeProfile(userId: String): Flow<String> = store.data.map { activeId(it, userId) }

    /** The name of the profile this device uses (for "applies to" labels on settings). */
    fun activeProfileName(userId: String): Flow<String> = store.data.map { prefs ->
        val id = activeId(prefs, userId)
        (DisplayProfiles.BUILT_IN + customProfiles(prefs, userId)).firstOrNull { it.id == id }?.name ?: "?"
    }

    /** The profile this device uses for whoever [userId] says is signed in (re-read on every change). */
    fun activeProfileOf(userId: () -> String?): Flow<String?> = store.data.map { prefs -> userId()?.let { activeId(prefs, it) } }

    /** This device uses [profileId] from now on (only here). */
    suspend fun useProfile(userId: String, profileId: String) {
        change { it[activeKey(userId)] = profileId }
    }

    /** Starts a profile called [name] as a copy of [from] (a built-in one starts from the defaults), and uses it here. */
    suspend fun createProfile(userId: String, name: String, from: String): String {
        val id = newId()
        change { prefs ->
            val copies = DisplayProfiles.copy(entries(prefs, userId), from, id)
            copies.forEach { (n, raw) -> prefs[prefKey(userId, n)] = raw }
            prefs[prefKey(userId, DisplayProfiles.PROFILES)] = DisplayProfiles.profilesJson(customProfiles(prefs, userId) + DisplayProfile(id, name.trim()))
            prefs[activeKey(userId)] = id
        }
        onChanged(userId)
        return id
    }

    suspend fun renameProfile(userId: String, profileId: String, name: String) {
        change { prefs ->
            prefs[prefKey(userId, DisplayProfiles.PROFILES)] =
                DisplayProfiles.profilesJson(customProfiles(prefs, userId).map { if (it.id == profileId) it.copy(name = name.trim()) else it })
        }
        onChanged(userId)
    }

    /** Deletes one of the user's profiles everywhere; devices using it go back to their built-in one. */
    suspend fun deleteProfile(userId: String, profileId: String) {
        if (DisplayProfiles.isBuiltIn(profileId)) return
        change { prefs ->
            entries(prefs, userId).keys.filter { it.startsWith(DisplayProfiles.prefix(profileId)) }.forEach { prefs.remove(prefKey(userId, it)) }
            val left = customProfiles(prefs, userId).filterNot { it.id == profileId }
            if (left.isEmpty()) prefs.remove(prefKey(userId, DisplayProfiles.PROFILES)) else prefs[prefKey(userId, DisplayProfiles.PROFILES)] = DisplayProfiles.profilesJson(left)
            if (prefs[activeKey(userId)] == profileId) prefs.remove(activeKey(userId))
        }
        onChanged(userId)
    }

    /** What's shown about items in another profile (for importing its radial menu). */
    fun prefsOf(userId: String, profileId: String): Flow<DisplayPrefs> = store.data.map { prefs ->
        prefs[prefKey(userId, DisplayProfiles.scoped(profileId, PREFS))]?.let { runCatching { DisplayPrefs.decode(json, it) }.getOrNull() } ?: DisplayPrefs()
    }

    /**
     * The profile to write [name] to: the active one, or for a profile setting on a built-in
     * profile, a new profile named after this device (built-in profiles never change).
     */
    private fun writableProfile(prefs: MutablePreferences, userId: String, name: String): String {
        val active = activeId(prefs, userId)
        if (DisplayProfiles.isShared(name) || !DisplayProfiles.isBuiltIn(active)) return active
        val id = newId()
        val taken = customProfiles(prefs, userId).map { it.name }.toSet()
        val label = generateSequence(1) { it + 1 }.map { if (it == 1) deviceName else "$deviceName $it" }.first { it !in taken }
        prefs[prefKey(userId, DisplayProfiles.PROFILES)] = DisplayProfiles.profilesJson(customProfiles(prefs, userId) + DisplayProfile(id, label))
        prefs[activeKey(userId)] = id
        return id
    }

    private fun newId() = kotlin.uuid.Uuid.random().toHexString().take(12)

    private fun entries(prefs: Preferences, userId: String): Map<String, String> {
        val prefix = prefix(userId)
        return prefs.asMap().mapNotNull { (key, value) -> if (key.name.startsWith(prefix) && value is String) key.name.removePrefix(prefix) to value else null }.toMap()
    }

    /** Moves settings saved before profiles into "My settings" (once; nothing happens after that). */
    suspend fun migrateLocal(userId: String): Boolean {
        var migrated = false
        val name = dev.raven.core.words.words("profile_migrated_name").string()
        change { prefs ->
            val current = entries(prefs, userId)
            if (!DisplayProfiles.isLegacy(current)) return@change
            val next = DisplayProfiles.migrate(current, name) { old -> sharedFromLegacy(old[PREFS]) }
            current.keys.forEach { prefs.remove(prefKey(userId, it)) }
            next.forEach { (n, raw) -> prefs[prefKey(userId, n)] = raw }
            migrated = true
        }
        return migrated
    }

    private fun sharedFromLegacy(rawPrefs: String?): String? {
        val old = rawPrefs?.let { runCatching { json.decodeFromString<DisplayPrefs>(it) }.getOrNull() } ?: return null
        return json.encodeToString(SharedPrefs(hideSpoilers = old.hideSpoilers))
    }

    // ---- Rows ----

    fun overrides(userId: String): Flow<Map<String, RowDisplay>> =
        store.data.map { prefs -> decodeRows(prefs[resolve(prefs, userId, ROWS)]) }.distinctUntilChanged()

    suspend fun save(userId: String, row: MediaRow, display: RowDisplay) {
        change { prefs ->
            val current = decodeRows(prefs[resolve(prefs, userId, ROWS)])
            val updated = if (display == row.defaultDisplay) current - row.key else current + (row.key to display)
            if (updated == current) return@change
            val profile = writableProfile(prefs, userId, ROWS)
            prefs[prefKey(userId, DisplayProfiles.scoped(profile, ROWS))] = json.encodeToString(updated)
            // What the row is called, for listing it away from its page (the changes under Style).
            val titles = decodeTitles(prefs[resolve(prefs, userId, ROW_TITLES)])
            prefs[prefKey(userId, DisplayProfiles.scoped(profile, ROW_TITLES))] = json.encodeToString(if (row.key in updated) titles + (row.key to row.title) else titles - row.key)
        }
        onChanged(userId)
    }

    /** The rows with a look of their own, on every page: the app's rows by key, and the user's own rows given another look than they start with. */
    fun rowLooks(userId: String): Flow<List<OwnRowLook>> = store.data.map { prefs ->
        val titles = decodeTitles(prefs[resolve(prefs, userId, ROW_TITLES)])
        val app = decodeRows(prefs[resolve(prefs, userId, ROWS)]).map { (key, look) -> OwnRowLook(key, titles[key], look.normalized()) }
        val own = rowLayouts(prefs, userId).flatMap { (name, layout) ->
            val page = dev.raven.core.pages.PageLooks.ownerOf(name.removePrefix(LAYOUT))
            layout.entries.filter { RowLooks.isOwn(it) }.map { OwnRowLook(it.rowKey, it.titleBySource(), it.display!!.normalized(), page) }
        }
        (app + own).sortedBy { it.key }
    }.distinctUntilChanged()

    /** The rows with these [keys] (null: every row) go back to the look they come with. */
    suspend fun clearRowLooks(userId: String, keys: Set<String>? = null) {
        var changed = false
        change { prefs ->
            val rows = decodeRows(prefs[resolve(prefs, userId, ROWS)])
            val left = if (keys == null) emptyMap() else rows - keys
            if (left != rows) {
                val profile = writableProfile(prefs, userId, ROWS)
                prefs[prefKey(userId, DisplayProfiles.scoped(profile, ROWS))] = json.encodeToString(left)
                prefs[prefKey(userId, DisplayProfiles.scoped(profile, ROW_TITLES))] = json.encodeToString(decodeTitles(prefs[resolve(prefs, userId, ROW_TITLES)]).filterKeys { it in left })
                changed = true
            }
            rowLayouts(prefs, userId).forEach { (name, layout) ->
                val next = PageLayout(layout.entries.map { if (it.isCustom && it.display != null && (keys == null || it.rowKey in keys)) it.copy(display = null) else it })
                if (next == layout) return@forEach
                prefs[prefKey(userId, DisplayProfiles.scoped(writableProfile(prefs, userId, name), name))] = json.encodeToString(next)
                changed = true
            }
        }
        if (changed) onChanged(userId)
    }

    /** Each page's row layout, by its entry's name (the profile's, and the custom pages' shared ones). */
    private fun rowLayouts(prefs: Preferences, userId: String): Map<String, PageLayout> {
        val own = DisplayProfiles.prefix(activeId(prefs, userId))
        return entries(prefs, userId).mapNotNull { (stored, raw) ->
            val name = stored.removePrefix(own)
            // Only where this entry is the one the page reads: another profile's, or a leftover, isn't.
            if (!name.startsWith(LAYOUT) || DisplayProfiles.scoped(activeId(prefs, userId), name) != stored) return@mapNotNull null
            runCatching { json.decodeFromString<PageLayout>(raw) }.getOrNull()?.let { name to it }
        }.toMap()
    }

    private fun decodeTitles(raw: String?): Map<String, dev.raven.core.words.Words> =
        raw?.let { runCatching { json.decodeFromString<Map<String, dev.raven.core.words.Words>>(it) }.getOrNull() }.orEmpty()

    /** Saved view options for a page (e.g. a library), or [default] when nothing is stored. */
    inline fun <reified T> view(userId: String, pageKey: String, default: T): Flow<T> = stored(userId, VIEW + pageKey, default)

    /** A stored entry decoded as [T], or [default] when missing or unreadable. */
    @PublishedApi
    internal inline fun <reified T> stored(userId: String, name: String, default: T): Flow<T> = rawFlow(userId, name).map { raw ->
        raw?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() } ?: default
    }

    suspend inline fun <reified T> saveView(userId: String, pageKey: String, value: T) =
        saveRaw(userId, VIEW + pageKey, json.encodeToString(value))

    /** Changes a page's saved view options as they're stored at that moment ([default] when none are). */
    suspend inline fun <reified T> updateView(userId: String, pageKey: String, default: T, noinline change: (T) -> T) =
        updateStored(userId, VIEW + pageKey, default, change)

    @PublishedApi
    internal suspend inline fun <reified T> updateStored(userId: String, name: String, default: T, noinline change: (T) -> T) =
        updateRaw(userId, name) { raw -> json.encodeToString(change(raw?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() } ?: default)) }

    /**
     * The views chosen in each library, by its id (its All list and its other lists alike; `browse/<library>…`),
     * in the profile this device uses. A library where nothing was chosen isn't there: it follows the style.
     */
    fun libraryViews(userId: String): Flow<Map<String, Set<dev.raven.core.pages.BrowseView>>> = store.data.map { prefs ->
        libraryLists(prefs, userId).entries.groupBy({ it.key.removePrefix(LIBRARY_LISTS).substringBefore('/') }, { it.value.view }).mapValues { it.value.toSet() }
    }

    /** Shows [libraries]' lists in [view]; their sort, filters and columns stay. */
    suspend fun useLibraryView(userId: String, libraries: Set<String>, view: dev.raven.core.pages.BrowseView) {
        libraryLists(store.data.first(), userId).forEach { (key, options) ->
            if (key.removePrefix(LIBRARY_LISTS).substringBefore('/') in libraries) updateView(userId, key, options) { it.copy(view = view) }
        }
    }

    private fun libraryLists(prefs: Preferences, userId: String): Map<String, dev.raven.core.pages.BrowseOptions> {
        val start = DisplayProfiles.scoped(activeId(prefs, userId), VIEW + LIBRARY_LISTS)
        return entries(prefs, userId).filterKeys { it.startsWith(start) }.mapNotNull { (name, raw) ->
            runCatching { json.decodeFromString<dev.raven.core.pages.BrowseOptions>(raw) }.getOrNull()?.let { LIBRARY_LISTS + name.removePrefix(start) to it }
        }.toMap()
    }

    /** Entries whose names start with [start] (shared ones, such as trips), by name. */
    fun entriesStartingWith(userId: String, start: String): Flow<Map<String, String>> =
        store.data.map { prefs -> entries(prefs, userId).filterKeys { it.startsWith(start) } }

    /** Saves or (with null) removes a shared entry by its own name. */
    suspend fun saveEntry(userId: String, name: String, raw: String?) = if (raw == null) removeRaw(userId, name) else saveRaw(userId, name, raw)

    @PublishedApi
    internal fun rawFlow(userId: String, name: String): Flow<String?> =
        store.data.map { it[resolve(it, userId, name)] }.distinctUntilChanged()

    @PublishedApi
    internal suspend fun saveRaw(userId: String, name: String, raw: String) = updateRaw(userId, name) { raw }

    /** Changes one entry from what's stored at that moment (null: nothing) to what [next] makes of it (null: removed). */
    @PublishedApi
    internal suspend fun updateRaw(userId: String, name: String, next: (String?) -> String?) {
        var changed = false
        change { prefs ->
            val key = resolve(prefs, userId, name)
            val now = prefs[key]
            val raw = next(now)
            if (raw == now) return@change
            if (raw == null) prefs.remove(key) else prefs[prefKey(userId, DisplayProfiles.scoped(writableProfile(prefs, userId, name), name))] = raw
            changed = true
        }
        if (changed) onChanged(userId)
    }

    // ---- Pages ----

    /** A page's row layout (Home, a library, or a custom page). */
    fun layout(userId: String, pageKey: String): Flow<PageLayout> = stored(userId, LAYOUT + pageKey, PageLayout())

    /** Changes a page's row layout as it's stored at that moment, so moves made close together are all kept. */
    suspend fun updateLayout(userId: String, pageKey: String, change: (PageLayout) -> PageLayout) = updateRaw(userId, LAYOUT + pageKey) { raw ->
        val now = raw?.let { runCatching { json.decodeFromString<PageLayout>(it) }.getOrNull() } ?: PageLayout()
        change(now).takeIf { it.entries.isNotEmpty() }?.let { json.encodeToString(it) }
    }

    suspend fun saveLayout(userId: String, pageKey: String, layout: PageLayout) =
        if (layout.entries.isEmpty()) removeRaw(userId, LAYOUT + pageKey) else saveRaw(userId, LAYOUT + pageKey, json.encodeToString(layout))

    /** A library page's tabs as arranged (empty: never arranged; `LibraryTabs.resolve` fills in the rest). */
    fun libraryTabs(userId: String, libraryId: String): Flow<List<dev.raven.core.pages.LibraryTab>> = stored(userId, TABS + libraryId, emptyList())

    suspend fun saveLibraryTabs(userId: String, libraryId: String, tabs: List<dev.raven.core.pages.LibraryTab>) =
        saveRaw(userId, TABS + libraryId, json.encodeToString(tabs))

    fun customPages(userId: String): Flow<List<CustomPage>> = stored(userId, PAGES, emptyList())

    suspend fun saveCustomPages(userId: String, pages: List<CustomPage>) = saveRaw(userId, PAGES, json.encodeToString(pages))

    /** Deletes a custom page and its rows. */
    suspend fun deleteCustomPage(userId: String, id: String) {
        val pages = customPages(userId).first().filterNot { it.id == id }
        saveCustomPages(userId, pages)
        removeRaw(userId, LAYOUT + PageKeys.custom(id))
    }

    /**
     * What to show about items (ratings, overviews, badges...). Spoiler hiding and the shows kept to the
     * user's own spoiler rules ("follow my own progress") are the user's on every device and profile,
     * kept apart from the display profile ([SharedPrefs]), as are the playlists marked for recaps.
     */
    fun prefs(userId: String): Flow<DisplayPrefs> = store.data.map { readPrefs(it, userId) }.distinctUntilChanged()

    private fun readPrefs(prefs: Preferences, userId: String): DisplayPrefs {
        val own = prefs[resolve(prefs, userId, PREFS)]?.let { runCatching { DisplayPrefs.decode(json, it) }.getOrNull() } ?: DisplayPrefs()
        val shared = prefs[prefKey(userId, DisplayProfiles.SHARED)]?.let { SettingsJson.decode(json, SharedPrefs.serializer(), it) }
        return if (shared != null) own.copy(hideSpoilers = shared.hideSpoilers, spoilersAsked = shared.spoilersAsked, recapPlaylists = shared.recapPlaylists, ownSpoilerShows = shared.ownSpoilerShows)
        else own.copy(spoilersAsked = false, recapPlaylists = emptySet(), ownSpoilerShows = emptySet())
    }

    /** Saves [prefs] whole; a change to one setting goes through [updatePrefs]. */
    suspend fun savePrefs(userId: String, prefs: DisplayPrefs) = updatePrefs(userId) { prefs }

    /**
     * Changes [prefs] as they're stored at that moment (never as a page last drew them), so changes made
     * close together are all kept; only what changed is written.
     */
    suspend fun updatePrefs(userId: String, change: (DisplayPrefs) -> DisplayPrefs) {
        fun shared(p: DisplayPrefs) = SharedPrefs(hideSpoilers = p.hideSpoilers, spoilersAsked = p.spoilersAsked, recapPlaylists = p.recapPlaylists, ownSpoilerShows = p.ownSpoilerShows)
        // Only a change to the profile's own settings is saved to it (so turning spoilers on or
        // off, or marking a playlist, doesn't start a profile from a built-in one).
        fun own(p: DisplayPrefs) = p.copy(hideSpoilers = false, spoilersAsked = false, recapPlaylists = emptySet(), ownSpoilerShows = emptySet())
        var changed = false
        change { prefs ->
            val before = readPrefs(prefs, userId)
            val after = change(before)
            if (shared(before) != shared(after)) {
                val key = prefKey(userId, DisplayProfiles.SHARED)
                prefs[key] = SettingsJson.patch(json, SharedPrefs.serializer(), prefs[key], shared(before), shared(after))
                changed = true
            }
            if (own(before) != own(after)) {
                val raw = prefs[resolve(prefs, userId, PREFS)]
                prefs[prefKey(userId, DisplayProfiles.scoped(writableProfile(prefs, userId, PREFS), PREFS))] =
                    SettingsJson.patch(json, DisplayPrefs.serializer(), raw, own(before), own(after))
                changed = true
            }
        }
        if (changed) onChanged(userId)
    }

    /** Audio and subtitle languages remembered per show, as a [TrackMemoryStore] for [userId]. */
    fun trackMemory(userId: () -> String?): TrackMemoryStore = object : TrackMemoryStore {
        override suspend fun get(seriesId: String): LanguageChoice? =
            userId()?.let { stored<Map<String, LanguageChoice>>(it, TRACKS, emptyMap()).first()[seriesId] }

        override suspend fun set(seriesId: String, choice: LanguageChoice) {
            val user = userId() ?: return
            updateStored<Map<String, LanguageChoice>>(user, TRACKS, emptyMap()) { it + (seriesId to choice) }
        }

        override suspend fun all(): Map<String, LanguageChoice> =
            userId()?.let { stored<Map<String, LanguageChoice>>(it, TRACKS, emptyMap()).first() }.orEmpty()
    }

    /** How often the user has sent each quick reply. */
    fun repliesUsed(userId: String): Flow<Map<String, dev.raven.core.companion.ReplyUse>> = stored(userId, DisplayProfiles.REPLIES, emptyMap())

    suspend fun replyUsed(userId: String, line: dev.raven.core.words.Words, nowMs: Long) =
        updateStored(userId, DisplayProfiles.REPLIES, emptyMap<String, dev.raven.core.companion.ReplyUse>()) { dev.raven.core.companion.QuickReplies.used(it, line, nowMs) }

    /** Audiobook bookmarks for [userId], the same on every device. */
    fun bookmarks(userId: () -> String?): dev.raven.core.music.BookmarkStore = object : dev.raven.core.music.BookmarkStore {
        override fun bookmarks(itemId: String): Flow<List<dev.raven.core.music.Bookmark>> =
            userId()?.let { stored<List<dev.raven.core.music.Bookmark>>(it, DisplayProfiles.BOOKMARKS + itemId, emptyList()) } ?: kotlinx.coroutines.flow.flowOf(emptyList())

        override suspend fun save(itemId: String, bookmarks: List<dev.raven.core.music.Bookmark>) {
            val user = userId() ?: return
            if (bookmarks.isEmpty()) removeRaw(user, DisplayProfiles.BOOKMARKS + itemId)
            else saveRaw(user, DisplayProfiles.BOOKMARKS + itemId, json.encodeToString(bookmarks))
        }
    }

    @PublishedApi
    internal suspend fun removeRaw(userId: String, name: String) = updateRaw(userId, name) { null }

    /** The last copy agreed with the server, for merging setting by setting ([SettingsSync]). */
    suspend fun syncBase(userId: String): Map<String, String>? =
        store.data.first()[stringPreferencesKey("base_$userId")]?.let { runCatching { json.decodeFromString<Map<String, String>>(it) }.getOrNull() }

    suspend fun setSyncBase(userId: String, base: Map<String, String>) {
        change { it[stringPreferencesKey("base_$userId")] = json.encodeToString(base) }
    }

    /** [profileId]'s own settings, names without the profile's prefix: a saved backup's display part. */
    suspend fun profileEntries(userId: String, profileId: String): Map<String, String> {
        val prefix = DisplayProfiles.prefix(profileId)
        return entries(store.data.first(), userId).filterKeys { it.startsWith(prefix) }.mapKeys { it.key.removePrefix(prefix) }
    }

    /**
     * Replaces the settings of the profile this device uses with [profile] (a saved backup's display
     * part); on a built-in profile, a new one named after this device takes them (built-ins never change).
     * Shared settings (custom pages, languages…) are left as they are.
     */
    suspend fun restoreProfile(userId: String, profile: Map<String, String>) {
        change { prefs ->
            val id = writableProfile(prefs, userId, PREFS)
            val prefix = DisplayProfiles.prefix(id)
            entries(prefs, userId).keys.filter { it.startsWith(prefix) }.forEach { prefs.remove(prefKey(userId, it)) }
            profile.filterKeys { !DisplayProfiles.isShared(it) }.forEach { (name, raw) -> prefs[prefKey(userId, prefix + name)] = raw }
        }
        onChanged(userId)
    }

    /** All of a user's entries, name to JSON. */
    suspend fun export(userId: String): Map<String, String> = entries(store.data.first(), userId)

    /** Replaces a user's entries with [entries]. Does not trigger [onChanged]. */
    suspend fun import(userId: String, entries: Map<String, String>) {
        val prefix = prefix(userId)
        change { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith(prefix) }.forEach { prefs.remove(it) }
            entries.forEach { (name, raw) -> prefs[prefKey(userId, name)] = raw }
        }
    }

    /** Undoes one change: the entries that differ between [before] and [after] it ([export]) go back; anything else, changed since or not, stays. */
    suspend fun putBack(userId: String, before: Map<String, String>, after: Map<String, String>) {
        val names = (before.keys + after.keys).filter { before[it] != after[it] }
        if (names.isEmpty()) return
        change { prefs -> names.forEach { name -> before[name]?.let { prefs[prefKey(userId, name)] = it } ?: prefs.remove(prefKey(userId, name)) } }
        onChanged(userId)
    }

    /** A sync's outcome: [merged] with whatever changed here since [local] was read. Does not trigger [onChanged]. */
    suspend fun applySync(userId: String, local: Map<String, String>, merged: Map<String, String>) {
        change { prefs ->
            val now = entries(prefs, userId)
            val next = DisplayProfiles.merge(local, now, merged)
            (now.keys - next.keys).forEach { prefs.remove(prefKey(userId, it)) }
            next.forEach { (name, raw) -> if (now[name] != raw) prefs[prefKey(userId, name)] = raw }
        }
    }

    private fun decodeRows(raw: String?): Map<String, RowDisplay> =
        raw?.let { runCatching { json.decodeFromString<Map<String, RowDisplay>>(it) }.getOrNull() }.orEmpty()

    @PublishedApi
    internal companion object {
        const val ROWS = "rows"
        const val ROW_TITLES = "row_titles"
        const val VIEW = "view:"
        private const val LIBRARY_LISTS = "browse/"
        const val LAYOUT = "layout:"
        const val PAGES = "pages"
        const val TABS = "tabs:"
        const val PREFS = "prefs"
        const val TRACKS = "tracks"
    }
}

/** Display settings that are the same on every device, whatever its profile. */
@kotlinx.serialization.Serializable
internal data class SharedPrefs(val hideSpoilers: Boolean = false, val spoilersAsked: Boolean = false, val recapPlaylists: Set<String> = emptySet(), val ownSpoilerShows: Set<String> = emptySet())
