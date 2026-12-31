package dev.raven.android

import dev.raven.android.words.said
import dev.raven.core.words.words
import dev.raven.android.words.string
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.serializer
import kotlinx.coroutines.launch

import dev.raven.android.remote.RemoteControlHub
import dev.raven.android.storage.DisplaySettingsStore
import dev.raven.android.storage.PlaybackSettingsStore
import dev.raven.android.storage.PluginStore
import dev.raven.android.storage.SearchHistoryStore
import dev.raven.android.storage.SessionStore
import dev.raven.android.storage.ProfileStore
import dev.raven.core.model.SessionState
import dev.raven.core.model.MediaItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import dev.raven.core.events.ServerEvent
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import dev.raven.android.sync.SettingsSync
import dev.raven.android.writing.WritingStore
import dev.raven.core.MediaServer
import dev.raven.core.admin.AccountInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import dev.raven.core.downloads.DownloadManager
import dev.raven.core.downloads.DownloadStore
import dev.raven.core.downloads.FileDownloadStore
import dev.raven.core.episodes.PreviousEpisodePlugin
import dev.raven.core.jellyfin.JellyfinClient
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.plugins.PluginHost
import dev.raven.core.plugins.PluginRegistry
import dev.raven.core.writing.WritingPlugin
import kotlinx.io.files.Path

/**
 * Manual dependency container shared by the TV and phone/tablet apps. Each app passes its own
 * [clientName] and [version], which the server shows in its device list.
 */
class AppContainer(
    /** What differs per platform: storage, the network engine, the decoder probe, notifications… */
    val platform: AppPlatform,
    private val clientName: String,
    private val version: String,
    /** Replaces the Jellyfin server, for screenshot tests and previews. */
    serverOverride: MediaServer? = null,
    /** Replaces the downloads database, for screenshot tests. */
    downloadStoreOverride: DownloadStore? = null,
) {
    /** The accounts signed in on this device. */
    private val signIns = SessionStore(platform.stores.session)

    /** Which built-in display profile this device starts on. */
    val deviceKind: dev.raven.core.pages.DeviceKind = platform.deviceKind

    val displaySettings = DisplaySettingsStore(platform.stores.display, deviceKind, platform.identity.deviceName)

    val playbackSettings = PlaybackSettingsStore(platform.stores.playback)

    /**
     * For saves started from a screen that may close at once (a picker closing on the press that
     * chose): they finish even when the screen's own scope is cancelled.
     */
    val saveScope: kotlinx.coroutines.CoroutineScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)

    /** Changes the signed-in user's display settings, as they're stored at that moment; finishes even when the page closes at once. */
    fun changePrefs(change: (dev.raven.core.pages.DisplayPrefs) -> dev.raven.core.pages.DisplayPrefs) {
        val user = server.userId ?: return
        saveScope.launch { displaySettings.updatePrefs(user, change) }
    }

    /** A display profile just made here, while it's asked how it should look ([startProfile]); null: none. */
    val newProfile = kotlinx.coroutines.flow.MutableStateFlow<NewProfile?>(null)

    /** Audiobook bookmarks, synced with the user's display settings (the same on every device). */
    val bookmarks: dev.raven.core.music.BookmarkStore by lazy { displaySettings.bookmarks { server.userId } }

    /** The listening player (music): lives as long as the app, so browsing never stops it. */
    private val listeningLazy = lazy {
        platform.listening(server, playbackSettings, object : dev.raven.core.music.ListenDownloads {
            override fun file(itemId: String) = downloads.find(itemId)?.let(downloads::videoPath)
            override suspend fun played(itemId: String, positionMs: Long, durationMs: Long, ended: Boolean) =
                downloads.recordPlayback(itemId, positionMs, durationMs, ended)
        })
    }
    val listening: dev.raven.core.music.Listening? by listeningLazy

    /** Probed once: decoder lists don't change while the app runs. */
    /** Signing the TV in to Fade In Access from the phone. */
    val fadeInSignIn: dev.raven.android.writing.FadeInSignIn by lazy { dev.raven.android.writing.FadeInSignIn(server, platform.secretStore()) }

    val capabilities: DeviceCapabilities by lazy { platform.probeCapabilities() }

    /** Each page's rows as last loaded, so pages open with them while fresh ones load. */
    val dataCache: dev.raven.android.storage.DataCache by lazy { dev.raven.android.storage.DataCache(platform.cacheDir, version = platform.identity.version) }

    /** Video playlists in their own order: where each was left, what plays next, those under way for Home. */
    val playlists: dev.raven.android.playlists.PlaylistPlaying by lazy {
        dev.raven.android.playlists.PlaylistPlaying(server, dataCache, ::nowMs, playlistRecords, groups = { partners.value?.groups.orEmpty() }, onMarked = ::pagesChanged, utcOffsetMs = platform::utcOffsetMs, collectionInOrder = ::collectionInOrder).also { p ->
            // A playlist sitting's stop goes to the playlist's own record; seen in a playlist isn't a spoiler.
            dev.raven.core.partners.Spoilers.seenInPlaylists = p::seenInPlaylists
            recordsScope.launch { p.followStops() }
        }
    }

    private val recordsScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)

    /**
     * Each playlist's own record: on the server when the Companion keeps them (it moves a record on as a
     * sitting stops, even with the app closed), else with the user's synced settings (one shared entry per
     * playlist).
     */
    private val playlistRecords = object : dev.raven.android.playlists.PlaylistRecordStore {
        private val inSettings = SettingsPlaylistRecords()

        /** The Companion's, when it keeps them. */
        private suspend fun onServer(): Boolean = runCatching { server.keepsPlaylistRecords() }.getOrDefault(false)

        /** Whether [id]'s is there: a rewatch's, or a watchlist title's, only with a Companion that knows them. */
        private suspend fun onServer(id: String): Boolean = when {
            dev.raven.core.playlists.PlaylistRuns.isListed(id) -> runCatching { server.keepsWatchlists() }.getOrDefault(false)
            dev.raven.core.playlists.PlaylistRuns.isRewatch(id) -> runCatching { server.keepsRewatches() }.getOrDefault(false)
            else -> onServer()
        }

        override suspend fun get(playlistId: String) = if (onServer(playlistId)) server.playlistRecord(playlistId) else inSettings.get(playlistId)
        override suspend fun put(record: dev.raven.core.playlists.PlaylistRecord) =
            if (onServer(record.playlistId)) server.putPlaylistRecord(record) else inSettings.put(record)
        override suspend fun all(): List<dev.raven.core.playlists.PlaylistRecord> {
            inSettings.dropOld()
            if (!onServer()) return inSettings.all()
            // An earlier Companion: playlists' records there, rewatches and what's on watchlists with the settings.
            val rewatches = runCatching { server.keepsRewatches() }.getOrDefault(true)
            val lists = runCatching { server.keepsWatchlists() }.getOrDefault(true)
            val here = if (rewatches && lists) emptyList() else inSettings.all().filter { r ->
                !lists && dev.raven.core.playlists.PlaylistRuns.isListed(r.playlistId) || !rewatches && dev.raven.core.playlists.PlaylistRuns.isRewatch(r.playlistId)
            }
            return server.playlistRecords() + here
        }
        override suspend fun remove(run: String) = if (onServer(run)) server.removeRecord(run) else inSettings.remove(run)
    }

    /** Playlist records in the user's synced settings (one shared `plrecord:` entry per playlist). */
    private inner class SettingsPlaylistRecords : dev.raven.android.playlists.PlaylistRecordStore {
        private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        private fun name(id: String) = dev.raven.core.pages.DisplayProfiles.PLAYLIST_RECORD + id
        override suspend fun get(playlistId: String): dev.raven.core.playlists.PlaylistRecord? {
            val user = server.userId ?: return null
            val raw = displaySettings.entriesStartingWith(user, name(playlistId)).first()[name(playlistId)] ?: return null
            return runCatching { json.decodeFromString(dev.raven.core.playlists.PlaylistRecord.serializer(), raw) }.getOrNull()
        }
        override suspend fun put(record: dev.raven.core.playlists.PlaylistRecord): dev.raven.core.playlists.PlaylistRecord {
            val user = server.userId ?: return record
            displaySettings.saveEntry(user, name(record.playlistId), json.encodeToString(dev.raven.core.playlists.PlaylistRecord.serializer(), record))
            return record
        }
        override suspend fun remove(run: String) {
            val user = server.userId ?: return
            displaySettings.saveEntry(user, name(run), null)
        }
        /**
         * Removes the old `plrec:` records (started from the user's own watching, so dropped): read with
         * every user's records at sign-in, so they go wherever they're left.
         */
        suspend fun dropOld() {
            val user = server.userId ?: return
            val old = runCatching { displaySettings.entriesStartingWith(user, dev.raven.core.pages.DisplayProfiles.OLD_PLAYLIST_RECORD).first().keys }.getOrDefault(emptySet())
            for (name in old) runCatching { displaySettings.saveEntry(user, name, null) }
        }
        override suspend fun all(): List<dev.raven.core.playlists.PlaylistRecord> {
            val user = server.userId ?: return emptyList()
            return displaySettings.entriesStartingWith(user, dev.raven.core.pages.DisplayProfiles.PLAYLIST_RECORD).first().values
                .mapNotNull { runCatching { json.decodeFromString(dev.raven.core.playlists.PlaylistRecord.serializer(), it) }.getOrNull() }
        }
    }

    /** From the sign-in kept on the device, never from the server: Home has the lists' names as it opens, and offline. */
    private val watchlistAccount: kotlinx.coroutines.flow.Flow<dev.raven.android.playlists.WatchlistBook.Account?> =
        if (serverOverride != null) kotlinx.coroutines.flow.flowOf(serverOverride.userId?.let { dev.raven.android.playlists.WatchlistBook.Account(serverOverride.currentAccountKey ?: it, it) })
        else signIns.signedIn.map { s -> s?.let { dev.raven.android.playlists.WatchlistBook.Account(it.key, it.userId) } }

    /** The user's watchlists, and which of them Home shows on this device. */
    val watchlists: dev.raven.android.playlists.WatchlistBook by lazy {
        dev.raven.android.playlists.WatchlistBook(server, displaySettings, playlists, platform.stores.session, watchlistAccount, recordsScope, ::nowMs, onChanged = ::pagesChanged)
    }

    /**
     * Where a play starts that wasn't given a place: a watch group's card at the group's own resume
     * point (0: the start); a playlist's card ([MediaItem.playlistId]) as a sitting of that playlist, at
     * the playlist's own resume point; null otherwise (the user's own). Said for every play, so a
     * playlist sitting is known as it starts (even one played from the start).
     */
    fun playStartMs(origin: dev.raven.core.partners.PlayOrigin?, item: dev.raven.core.model.MediaItem): Long? {
        if (origin is dev.raven.core.partners.PlayOrigin.GroupCard) {
            // The group's play, never a sitting; from a playlist of the group's, that playlist says what follows.
            val from = groupPlaylistOf(origin.groupId, item)
            if (from != null) playlists.startedForGroup(from, item.id, origin.groupId) else playlists.playsOnItsOwn(item.id)
            return groupStartMs(origin, item)
        }
        val playlistId = item.playlistId
        if (playlistId == null) {
            // Played on its own: not a sitting of any playlist, whatever was started before.
            playlists.playsOnItsOwn(item.id)
            return null
        }
        playlists.startedFrom(playlistId, item.id)
        return playlists.resumeIn(playlistId, item.id)
    }

    val server: MediaServer = serverOverride ?: JellyfinClient(
        engine = platform.serverEngine(),
        identity = platform.identity,
        sessionStorage = signIns,
        capabilities = { capabilities },
        playbackSettings = playbackSettings,
        textCache = dataCache.text,
        deviceKeys = platform.deviceKeys(),
    ).also { it.utcOffsetMs = platform::utcOffsetMs }

    val settingsSync = SettingsSync(server, displaySettings)

    val writing by lazy {
        WritingStore(platform.filesDir, server).also { store ->
            store.account = server.currentAccountKey
            store.author = { server.userId.orEmpty() to (account.value?.name ?: "Me") }
        }
    }

    /** Raven's copies of scripts in Fade In Access; null where Access opens in the browser. */
    val fadeInCopies: dev.raven.android.writing.FadeInCopies? by lazy {
        platform.fadeInPages()?.let { pages -> dev.raven.android.writing.FadeInCopies(writing, pages, networkScope) { server.currentAccountKey } }
    }

    /** Shared screenplays (Companion plugin): links scripts here to shared ones, per account. */
    /** The writing goal, spelling words and days of writing, synced to the writer's other devices. */
    val writingSync by lazy { dev.raven.android.writing.WritingSync(displaySettings, writing, platform.identity.deviceId) }
    val sharedWriting by lazy { dev.raven.android.writing.SharedWriting(writing, server, companion) { account.value?.name } }

    /** Where downloads are saved (removed with the app). */
    private val downloadDir by lazy { dev.raven.android.files.File(platform.downloadDir) }

    /** Offline downloads (phone and tablet app). */
    val downloads by lazy {
        DownloadManager(
            server = server,
            store = downloadStoreOverride ?: FileDownloadStore(Path(platform.filesDir, "downloads.json")),
            engine = platform.downloadEngine(),
            root = Path(downloadDir.absolutePath),
            scheduler = platform.downloadScheduler(),
            trackMemory = trackMemory,
            describedAudio = ::prefersDescribedAudio,
        ).also { dl ->
            dl.chooseTracks = { item, source, facts, original -> decideTracks(item, source, facts, original).let { it.audioIndex to it.subtitleIndex } }
            dl.originalLanguageOf = { originalLanguage(it) }
            dl.followed = { settings, playedHere -> keptSources(settings, playedHere) }
            dl.groupResume = { group, item -> partnersState.value?.group(group)?.resume?.get(item)?.positionMs ?: 0L }
            dl.playlistResume = { playlist, item -> playlists.resumeIn(playlist, item) }
            dl.playlistStop = { playlist, item, at, runtime, played -> playlists.stoppedOffline(playlist, item, at, runtime, played) }
        }
    }

    /**
     * What "Shows you're watching" keeps here besides the shows the user set: the shows played
     * lately, the playlists part-way through (by their own records) and the watch groups' titles (by
     * each group's record, downloaded as the group's). Reads the server: throws when it can't, so
     * nothing is let go for lack of an answer.
     */
    private suspend fun keptSources(settings: dev.raven.core.downloads.DownloadSettings, playedHere: Set<String>): List<dev.raven.core.downloads.KeepSource> {
        val keeping = dev.raven.core.downloads.Keeping
        val quality = settings.quality
        val hevc = settings.hevc && !quality.isOriginal
        val count = settings.followCount
        val out = mutableListOf<dev.raven.core.downloads.KeepSource>()
        fun playable(items: List<dev.raven.core.model.MediaItem>) = items.filter { it.isPlayable && it.kind != dev.raven.core.model.ItemKind.AUDIO && it.kind != dev.raven.core.model.ItemKind.AUDIOBOOK }
        // The user's own shows, played lately.
        for ((seriesId, name) in keeping.followedShows(server.recentlyPlayed(200), nowMs(), settings.followSkip)) {
            val next = keeping.nextEpisodes(server.allEpisodes(seriesId), playedHere, count)
            if (next.isNotEmpty()) out += dev.raven.core.downloads.KeepSource(keeping.showKey(seriesId), dev.raven.core.downloads.KeepKind.SHOW, name, next, quality, hevc)
        }
        // Playlists part-way through, by their own records (what carries on from where each was left).
        if (settings.followPlaylists) {
            for (r in playlists.satInSince(nowMs() - keeping.LAPSE_MS).take(keeping.MAX_FOLLOWED)) {
                // Entries from the Companion's facts are ids and watch state only: the ones kept are read whole.
                val rest = playable(playlists.remaining(r.playlistId).take(count).map { e -> if (e.name.isNotEmpty()) e else runCatching { server.getItem(e.id) }.getOrDefault(e) })
                if (rest.isEmpty()) continue
                val name = playlists.name(r.playlistId) ?: "Playlist"
                out += dev.raven.core.downloads.KeepSource(keeping.playlistKey(r.playlistId), dev.raven.core.downloads.KeepKind.PLAYLIST, name, rest, quality, hevc, playlistId = r.playlistId)
            }
        }
        // The watch groups' titles, by each group's own record; parts the schedule hasn't opened yet wait.
        if (settings.followGroups && companion.value?.features?.contains("groupwatch") == true) {
            val info = server.partners()
            val standings = server.groupStandings()
            for (g in info.groups) for (t in g.titles) {
                val k = standings[t.id] ?: continue
                val ids = keeping.groupNext(k, g.id, count + 5).filterNot { g.locks(it, k.orderIn(g.id)) }.take(count)
                if (ids.isEmpty()) continue
                val items = if (k.noun == "episode") server.allEpisodes(t.id).associateBy { it.id }.let { byId -> ids.mapNotNull(byId::get) }
                    else ids.mapNotNull { id -> runCatching { server.getItem(id) }.getOrNull() }
                val parts = playable(items)
                if (parts.isEmpty()) continue
                out += dev.raven.core.downloads.KeepSource(
                    keeping.groupKey(g.id, t.id), dev.raven.core.downloads.KeepKind.GROUP,
                    dev.raven.core.words.words("downloads_keep_group_title", t.name, dev.raven.core.partners.Viewing.group(g)).string(), parts, quality, hevc, groupId = g.id,
                )
            }
        }
        return out
    }

    /**
     * Who a play of a download counts for, by where it was started (as an online play is): a
     * group's card (or the guard's answer) for that group, "Watch individually" for the user, a
     * playlist's place for a sitting of it; else null (the download's own: its group's, or the user's).
     * Taken once, as the player starts.
     */
    fun downloadCounts(item: dev.raven.core.model.MediaItem): dev.raven.core.downloads.PlayCounts? {
        when (val origin = watchPartners.takeOrigin(plugins.host, item)) {
            is dev.raven.core.partners.PlayOrigin.GroupCard -> return dev.raven.core.downloads.PlayCounts.Group(origin.groupId)
            dev.raven.core.partners.PlayOrigin.ForMyself -> return dev.raven.core.downloads.PlayCounts.Own
            else -> {}
        }
        return playlists.startedPlaylist(item.id)?.let { dev.raven.core.downloads.PlayCounts.Playlist(it) }
    }

    /** What search looks through beyond films and shows: the areas the user has libraries for (from the list kept on the device). */
    fun searchAreas(): Set<dev.raven.core.search.SearchArea> =
        dev.raven.core.search.SearchScope.areas(runCatching { libraryCache.cached(server) }.getOrDefault(emptyList()))

    /** Whether this device downloads (phones, tablets, the iPhone and iPad, computers; not the TV). */
    val canDownload: Boolean get() = deviceKind != dev.raven.core.pages.DeviceKind.TV

    /**
     * Packing for trips: plans synced with the user's settings (planned on any device, the TV
     * included), and this device's share packed, said and cleared (`docs/features/playback.md`).
     */
    val trips by lazy {
        dev.raven.android.trips.Trips(
            server, displaySettings, settingsSync,
            downloads = { if (canDownload) downloads else null },
            me = {
                if (!canDownload) null
                else dev.raven.core.downloads.Packer(
                    deviceId = platform.identity.deviceId, name = platform.identity.deviceName,
                    kind = when {
                        platform.appKind == "desktop" -> "computer"
                        deviceKind == dev.raven.core.pages.DeviceKind.TABLET -> "tablet"
                        else -> "phone"
                    },
                )
            },
            freeBytes = { if (canDownload) runCatching { downloadSpaceFree() }.getOrNull() else null },
            hevcHere = { capabilities.video.containsKey("hevc") },
            onMobileData = { runCatching { platform.onMobileData() }.getOrDefault(false) },
            local = platform.libraryKeyValues,
            notifier = { newEpisodes },
            now = ::nowMs,
            playlistRemaining = { id -> playlists.remaining(id) },
        )
    }

    /** Packs for trips in the background, a little after opening and whenever a plan changes (never before Home). */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun packForTrips() {
        if (!canDownload) return
        tripsJob?.cancel()
        tripsJob = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Packing for a trip")) {
            kotlinx.coroutines.delay(15_000)
            runCatching { trips.pack() }
            trips.trips().drop(1).debounce(3_000).collect { runCatching { trips.pack() } }
        }
    }
    private var tripsJob: kotlinx.coroutines.Job? = null

    /** The signed-in user's audio-description preference (a display setting, so it follows them). */
    suspend fun prefersDescribedAudio(): Boolean {
        val user = server.userId ?: return false
        return runCatching { displaySettings.prefs(user).first().describedAudio }.getOrDefault(false)
    }

    /** Recent searches, per account: follows the account signed in (null while switching or signed out). */
    val searchHistory by lazy { SearchHistoryStore(platform.stores.search, account.map { if (it == null) null else server.currentAccountKey }) }

    /** The server's live connection: remote control and live updates. */
    /** "Still watching?": episodes rolling on with nobody pressing anything (fed by the players). */
    val stillWatching = dev.raven.core.playback.StillWatching(::nowMs)

    /**
     * Puts things back as they were at the last press: that episode's resume point (a little
     * earlier), and the episodes that played on by themselves since unwatched again.
     */
    suspend fun rewindStillWatching(rewind: dev.raven.core.playback.StillWatching.Rewind) {
        // The last stops first: what's put back must not be moved on by them afterwards.
        server.stopsSettled()
        val run = runCatching { playlists.rewound(rewind) }.getOrNull()
        // From a playlist, only its record moved; in a rewatch, what the user hadn't seen before counted for them too.
        if (run == null || dev.raven.core.playlists.PlaylistRuns.isRewatch(run)) rewind.unwatch.forEach { runCatching { server.setPlayed(it, false) } }
        if (run == null) runCatching { server.saveUserData(rewind.back.itemId, rewind.back.positionMs, rewind.back.wasPlayed, nowMs()) }
        stillWatching.clear()
    }

    /** The title to go back to after [rewindStillWatching], still the sitting it was (a playlist's, a rewatch's). */
    suspend fun titleAfter(rewind: dev.raven.core.playback.StillWatching.Rewind): MediaItem? =
        runCatching { server.getItem(rewind.back.itemId) }.getOrNull()?.let { item -> playlists.satIn(item.id)?.let { item.copy(playlistId = it) } ?: item }

    /** [rewindStillWatching], then [then] with the title to resume (null: nothing to go back to), outliving the player. */
    fun stillWatchingRewind(rewind: dev.raven.core.playback.StillWatching.Rewind?, then: (dev.raven.core.model.MediaItem?) -> Unit) {
        networkScope.launch {
            rewind?.let { rewindStillWatching(it) }
            then(rewind?.let { titleAfter(it) })
        }
    }

    /** Receivers on the home network ([dev.raven.core.receiver.NetworkReceivers]): its own HTTP client, never carrying the server's credentials. */
    val receivers: dev.raven.core.receiver.ReceiverReader by lazy {
        dev.raven.core.receiver.NetworkReceivers(io.ktor.client.HttpClient(platform.downloadEngine()))
    }

    val remote: RemoteControlHub by lazy {
        // A TV or PC can be steered round its pages from a phone (arrows, OK, Back, Home) and chosen for.
        if (platform.steerable) server.acceptCommands(
            dev.raven.core.admin.GeneralCommand.NAVIGATION.map { it.wire } + dev.raven.core.admin.GeneralCommand.CHOOSING,
        )
        RemoteControlHub(server, syncPlay, onItemsAdded = { newEpisodes.checkSoon() }, onPlay = ::askedToPlay)
    }

    /** Plays sent to the user's other devices, counting for the playlist or rewatch they were played from. */
    val playThere: dev.raven.android.remote.PlayThere by lazy { dev.raven.android.remote.PlayThere(server, playlists, groupPlaying) { remote } }

    private val groupPlaying = object : dev.raven.android.remote.PlayThere.Groups {
        override fun answered(item: dev.raven.core.model.MediaItem) = watchPartners.takeOrigin(plugins.host, item)
        override fun playingFor(item: dev.raven.core.model.MediaItem) = (upNextOrigin(item) as? dev.raven.core.partners.PlayOrigin.GroupCard)?.groupId
        override fun startMs(groupId: String, item: dev.raven.core.model.MediaItem) = groupStartMs(dev.raven.core.partners.PlayOrigin.GroupCard(groupId), item)
        override fun holds(groupId: String, item: dev.raven.core.model.MediaItem) = detailsOrigin(groupId, item) != null
        override fun present(groupId: String, item: dev.raven.core.model.MediaItem) =
            titleOf(groupId, item)?.let { watchPartners.roomOn(plugins.host, it) }?.takeIf { it.groupId == groupId }?.present.orEmpty()

        override fun startsFor(item: dev.raven.core.model.MediaItem, groupId: String?, present: List<String>) {
            val origin = groupId?.let { dev.raven.core.partners.PlayOrigin.GroupCard(it) }
            if (groupId != null && present.isNotEmpty()) titleOf(groupId, item)?.let { watchPartners.setRoom(plugins.host, it, dev.raven.core.partners.SameRoom(groupId, present)) }
            watchPartners.noteOrigin(item, plugins.host, origin)
            // What follows it, from a playlist of the group's.
            if (origin != null) playStartMs(origin, item)
        }

        private fun titleOf(groupId: String, item: dev.raven.core.model.MediaItem) = dev.raven.core.partners.TogetherRow.titleOf(item, groupStandings.value, groupId)
    }

    private fun askedToPlay(play: dev.raven.core.events.ServerEvent.Play, said: dev.raven.core.remote.RemoteSitting?) =
        playThere.asked(play, said, remote.active?.nowPlaying()?.item?.id)

    /**
     * Library or watch-state changes, for pages to reload. A library scan sends many changes in a
     * row, so those wait until it settles; watch state (the server's push, or its own answer just
     * after a playback stopped or Watched was pressed here) goes through at once, but only once it's
     * saved: until then a page would read the old state (`UserDataChanged.reload`).
     */
    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val serverChanges: kotlinx.coroutines.flow.Flow<Unit>
        get() = kotlinx.coroutines.flow.merge(
            remote.events.filter { it is ServerEvent.LibraryChanged }.map { }.debounce(LIBRARY_SETTLE_MS),
            server.watchChanges().filter { it.reload }.map { },
            localChanges,
        )

    private val localChanges = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Pages reload as for a server push: after something done here changes what they show (an invite answered...). */
    fun pagesChanged() { localChanges.tryEmit(Unit) }

    /**
     * SyncPlay, kept only for compatibility: the server's own live groups (other clients, older
     * Raven apps); Raven's own is a Live Group Session ([groupSessions]).
     */
    val syncPlay by lazy {
        dev.raven.core.syncplay.SyncPlayController(server, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate))
    }

    private val companionState = MutableStateFlow<dev.raven.core.companion.CompanionInfo?>(null)

    /** The Raven Companion server plugin, when the server has it (null until known or without it). */
    val companion: StateFlow<dev.raven.core.companion.CompanionInfo?> = companionState

    /** Live Group Sessions (Companion feature `sessions`): this device's, the join prompt, the players' notices. */
    val groupSessions by lazy { dev.raven.android.partners.GroupSessions(server, networkScope, ::nowMs) }

    /** Asks to watch together: the group asked to start a Live Group Session, someone else hosting it. */
    val groupAsks by lazy { dev.raven.android.partners.GroupAsks(server, networkScope) }

    /** This device's movie night ("Tonight"): who's here, time and mood, three picks and the votes. */
    /** Browse more on Tonight's picks: the rest of what fits, as a slideshow of artwork (nothing runs while it's closed). */
    val discover by lazy { dev.raven.android.discover.DiscoverModel({ server }, networkScope) }

    val movieNights by lazy {
        dev.raven.android.nights.MovieNights(
            server, networkScope,
            partners = { partnersState.value },
            standings = { standingsState.value },
            host = { accountState.value?.let { it.id to it.name } },
            diaryOn = { companion.value?.features?.contains(dev.raven.core.diary.Diary.FEATURE) == true },
            nightsOn = { nightsAvailable() },
            shown = { family.shown(it) },
            ratingScale = { family.scale() },
            ownPlaylists = { playlists.underWay() },
        )
    }

    /** Movie nights on the Companion (votes from phones, guests by a QR code). */
    fun nightsAvailable(): Boolean = companion.value?.features?.contains(dev.raven.core.nights.ServerNight.FEATURE) == true

    /** The server takes asks to watch together (Companion feature `asks`). */
    fun asksAvailable(): Boolean = companion.value?.features?.contains(dev.raven.core.partners.WatchAsk.FEATURE) == true

    /**
     * Starts the Live Group Session [ask] asked for, hosted here (the user took it): its part and
     * group, as "Start a Live Group Session" does. The part to play, or an error.
     */
    suspend fun startAsked(ask: dev.raven.core.partners.WatchAsk): Pair<dev.raven.core.model.MediaItem?, String?> {
        val item = runCatching { server.getItem(ask.itemId) }.getOrNull() ?: return null to words("ask_title_not_on_server").string()
        val group = partners.value?.group(ask.runId) ?: run { refreshPartners(); partners.value?.group(ask.runId) }
        val error = startWatchingNow(item, group)
        return (if (error == null) item.copy(watchGroupId = ask.runId) else null) to error
    }

    /** Whether the server has Live Group Sessions ("Start a Live Group Session"; older plugins: hidden). */
    fun sessionsAvailable(): Boolean = companion.value?.features?.contains(dev.raven.core.partners.GroupWatchSession.FEATURE) == true

    /** Live chat (needs the Companion plugin): follows this device's Live Group Session. */
    val chat by lazy {
        dev.raven.core.companion.GroupChat(server, networkScope) { server.userId }.also { chat ->
            networkScope.launch {
                kotlinx.coroutines.flow.combine(groupSessions.current, companionState) { session, companion ->
                    if (companion?.chat == true) session?.id else null
                }.collect { chat.follow(it) }
            }
        }
    }

    /**
     * Group chat for one playback (Companion `notes`, or live in this device's Live Group Session): the
     * title's notes pinned along it, popping up as they're reached. The player calls `start` and
     * `at`, and `close` when it goes. When the title turns out to be shared with a watch group (its
     * notes, loaded anyway, list the groups), the groups are reloaded once for this playback, so new
     * members and renamed accounts are known; unshared titles cost nothing more. With chat histories
     * (Companion `chats`) it starts on a new chat and plays an earlier one only when picked.
     */
    fun timelineChat(scope: kotlinx.coroutines.CoroutineScope, live: Boolean): dev.raven.core.companion.TimelineChat =
        dev.raven.core.companion.TimelineChat(
            server, scope, { server.userId }, chat.takeIf { live },
            liveNotes = { companionState.value?.features?.contains("livenotes") != false },
            threadsOn = { companionState.value?.features?.contains("threads") == true },
            soloOn = { companionState.value?.features?.contains("solothreads") == true },
            onShared = { networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch partners")) { refreshPartners() } },
        ) { nowMs() }

    /** Shows whose cast, genres and tags an episode's quick replies were made from, this run (one request per show). */
    private val chatShows = mutableMapOf<String, dev.raven.core.model.MediaItem>()

    /**
     * The chat's one-press chips for [item]: its own emojis, its main characters' names and the
     * usual phrases (core `QuickReplies`, worked out here; nothing is sent anywhere). A film has all
     * it needs already; an episode's show is fetched once per show for its cast, genres and tags.
     * Worked out once per title, off the thread that draws, and kept until another title's are.
     */
    suspend fun quickPicks(item: dev.raven.core.model.MediaItem): dev.raven.core.companion.QuickPicks = picksMaking.withLock {
        picksMade?.takeIf { it.first == item }?.let { return@withLock it.second }
        val showId = item.seriesId?.takeIf { item.kind == dev.raven.core.model.ItemKind.EPISODE }
        val show = showId?.let { id ->
            chatShows[id] ?: runCatching { server.getItem(id) }.getOrNull()?.also { chatShows[id] = it }
        }
        val picks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { dev.raven.core.companion.QuickReplies.forTitle(item, show) }
        // Without its show (the server didn't answer) they're only what could be had: asked for again next time.
        if (showId == null || show != null) picksMade = item to picks
        picks
    }

    private val picksMaking = kotlinx.coroutines.sync.Mutex()
    @kotlin.concurrent.Volatile private var picksMade: Pair<dev.raven.core.model.MediaItem, dev.raven.core.companion.QuickPicks>? = null

    /** What a screen shows for [item] before [quickPicksFlow] answers: its own when they're made already, else the usual ones. */
    fun quickPicksReady(item: dev.raven.core.model.MediaItem?): dev.raven.core.companion.QuickPicks =
        picksMade?.takeIf { item != null && it.first.id == item.id }?.second ?: dev.raven.core.companion.QuickPicks.PLAIN

    /** [quickPicks] with the user's most used replies first, kept up as they send more. */
    fun quickPicksFlow(item: dev.raven.core.model.MediaItem): kotlinx.coroutines.flow.Flow<dev.raven.core.companion.QuickPicks> = kotlinx.coroutines.flow.flow {
        val picks = quickPicks(item)
        val user = server.userId
        if (user == null) emit(picks)
        else displaySettings.repliesUsed(user).collect { emit(dev.raven.core.companion.QuickReplies.withMostUsed(picks, it)) }
    }

    /** A message went out: counted when it's one of [picks]' replies, so the most used come first. */
    suspend fun replySent(text: String, picks: dev.raven.core.companion.QuickPicks) {
        val user = server.userId ?: return
        val line = picks.replies.flatMap { it.lines }.firstOrNull { it.string() == text } ?: return
        displaySettings.replyUsed(user, line, nowMs())
    }

    /** Tests: asks the (fake) server for its Companion plugin now, as signing in does. */
    suspend fun refreshCompanionForTests() = refreshCompanion()

    private var scriptSyncJob: kotlinx.coroutines.Job? = null
    private var writingSyncJob: kotlinx.coroutines.Job? = null

    /**
     * Keeps this profile's scripts in step with its server (Companion plugin): after sign-in, a
     * few seconds after scripts change here, and every few minutes for ones made elsewhere.
     */
    private fun syncScripts() {
        scriptSyncJob?.cancel()
        scriptSyncJob = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Script sync")) {
            launch {
                @OptIn(kotlinx.coroutines.FlowPreview::class)
                writing.docs.map { docs -> docs.map { it.id to it.sharedId }.toSet() }.distinctUntilChanged().drop(1).debounce(3_000).collect { runCatching { sharedWriting.autoSync() } }
            }
            while (true) {
                runCatching { sharedWriting.autoSync() }
                kotlinx.coroutines.delay(5 * 60_000L)
            }
        }
    }

    /** When the Companion was last asked about (0: not since signing in). */
    private var companionCheckedAt = 0L
    private var companionRetry: kotlinx.coroutines.Job? = null

    /** What the Companion offers was changed here (watch orders turned on): asked again at once. */
    suspend fun companionChanged() = refreshCompanion()

    /**
     * Asks the server's Companion what it offers. A failed ask (no network yet, the server
     * restarting, the plugin mid-update) keeps what was known and tries again after 30 s, 2 min
     * and 10 min: settled once at sign-in, one failure used to hide every Companion feature (Watch
     * groups in Settings, invites answering from their card) until the app was closed.
     */
    private suspend fun refreshCompanion() {
        val answer = runCatching { server.companion() }
        if (answer.isFailure) { retryCompanion(); return }
        companionCheckedAt = nowMs()
        companionState.value = answer.getOrNull()
        if (companionState.value?.features?.contains(dev.raven.core.account.TrustedDevice.FEATURE) == true) {
            networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Trusted devices")) { trustDevice(); refreshReturns() }
        }
        if (companionState.value?.features?.contains("scripts") == true) syncScripts()
        if (companionState.value?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) == true) {
            refreshPartners()
            followStandings()
            followParties()
            // Asks sent while the app was closed are asked now.
            if (asksAvailable()) groupAsks.refresh()
            if (sessionsAvailable()) groupSessions.refreshLive()
            if (nightsAvailable()) movieNights.refreshAsks()
        }
        chat
    }

    private fun retryCompanion() {
        if (companionRetry?.isActive == true) return
        companionRetry = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Companion")) {
            for (wait in listOf(30_000L, 120_000L, 600_000L)) {
                kotlinx.coroutines.delay(wait)
                if (server.currentAccountKey == null) return@launch
                if (runCatching { server.companion() }.isSuccess) { refreshCompanion(); return@launch }
            }
        }
    }

    private val appShownState = MutableStateFlow(0L)

    /** When the app last came back into view: slow checks (another device playing, invites) look again then. */
    val appShown: StateFlow<Long> = appShownState

    /**
     * The app came back into view: a dropped live connection is tried at once and invites that came
     * meanwhile are looked for; the Companion is asked again when it hasn't been for 10 minutes (a
     * plugin updated meanwhile may offer more). Light requests, one each.
     */
    fun onAppShown() {
        appShownState.value = nowMs()
        networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Trusted devices")) { refreshReturns() }
        // A session that started or ended while the app was away.
        if (server.currentAccountKey != null && sessionsAvailable()) networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch partners")) { groupSessions.refreshLive() }
        if (server.currentAccountKey == null) return
        remote.hurry()
        val companionDue = nowMs() - companionCheckedAt >= 10 * 60_000L
        networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch partners")) {
            lookForInvites()
            // After the look: it reads the groups too, and would hide from the look that an invite is new.
            if (companionDue) refreshCompanion()
        }
        if (!companionDue) return
        // Its answer isn't needed: a sign-in gone while the app was away is noticed by it (confirmRefused).
        networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Signed in?")) { server.checkSession() }
    }

    /**
     * What the Catch up page is for: [next]. [checked]: it came up as [next] was being played, every
     * check before playing already passed, so its Play goes straight on.
     */
    data class CatchUpAsk(val next: MediaItem, val playlistId: String?, val checked: Boolean)

    /** What the Catch up page shows (set just before it opens). */
    var catchUpAsk: CatchUpAsk? = null
        private set

    // What Catch up was opened for last: playing that goes straight on, never to the page again.
    private var caughtUpWith: String? = null

    /**
     * Whether the Catch up page comes before playing [item] (resumed or played as the next one, not from
     * the top on purpose or at a moment picked): it's been long enough since the show (or the
     * playlist it plays in) was last watched, and there are pictures to show. Asks only for what the
     * server knows, never opening a media file, and gives up after a moment so playing never waits long.
     */
    suspend fun catchUpDue(item: MediaItem): Boolean {
        val user = server.userId ?: return false
        if (item.id == caughtUpWith || item.mediaKind == dev.raven.core.model.MediaKind.AUDIO) return false
        // With others, the group decides when it starts.
        if (groupSessions.current.value != null || syncPlay.group.value != null) return false
        return kotlinx.coroutines.withTimeoutOrNull(CATCH_UP_LOOK_MS) {
            runCatching {
                val prefs = displaySettings.prefs(user).first()
                val playlist = playlists.startingFrom(item.id)
                fun due(last: Long?) = dev.raven.core.recap.CatchUps.due(prefs, last, nowMs(), playlist = playlist != null)
                // Nothing to ask when it's switched off, or the title itself was part watched lately.
                if ((if (playlist != null) prefs.playlistRecapAfterDays else prefs.recapAfterDays) <= 0) return@runCatching false
                if (item.user.lastPlayedMs?.let { !due(it) } == true) return@runCatching false
                val ask = CatchUpAsk(item, playlist, checked = true)
                val found = catchUp(ask)?.takeIf { due(it.lastWatchedMs) } ?: return@runCatching false
                val shown = found.titles[found.open].item.id
                if (server.stillUrl(shown, 0, 320) == null && server.trickplay(shown, null) == null) return@runCatching false
                openingCatchUp(item, playlist, checked = true)
                true
            }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
        } ?: false
    }

    /** The Catch up page is about to open for [next] ([playlistId]: in that playlist). */
    fun openingCatchUp(next: MediaItem, playlistId: String? = null, checked: Boolean = false) {
        catchUpAsk = CatchUpAsk(next, playlistId, checked)
        caughtUpWith = next.id
    }

    /** What there is to flip through before [ask]'s title, or null: only what was watched, and nothing locked on this device. */
    suspend fun catchUp(ask: CatchUpAsk): dev.raven.core.recap.CatchUp? =
        dev.raven.core.recap.CatchUps.before(server, ask.next, ask.playlistId?.let { playlists.inOrder(it) }) { !family.isLocked(it) }

    /** The next one to play in a video playlist, when there's something before it to catch up on (its page's More). */
    fun canCatchUp(entries: List<MediaItem>, next: MediaItem?): Boolean =
        next != null && dev.raven.core.recap.CatchUps.lastWatched(entries, next) != null

    /**
     * Whether [next], about to be played, may have something to catch up on (its page's More): a title left
     * partway, or any episode but the very first (whether one before it was watched, the page finds out).
     */
    fun canCatchUp(next: MediaItem?): Boolean = next != null &&
        ((!next.user.played && next.user.positionMs >= dev.raven.core.recap.CatchUps.PART_WATCHED_MS && (next.kind == dev.raven.core.model.ItemKind.EPISODE || next.kind == dev.raven.core.model.ItemKind.MOVIE)) ||
            (next.kind == dev.raven.core.model.ItemKind.EPISODE && ((next.seasonNumber ?: 1) > 1 || (next.indexNumber ?: 1) > 1)))

    /** Whether the user may change [playlistId] (core `PlaylistEditing`); not while that can't be found out. */
    suspend fun mayEditPlaylist(playlistId: String): Boolean {
        val id = dev.raven.core.playlists.PlaylistRuns.playlist(playlistId)
        if (accountState.value == null) refreshAccount()
        val admin = accountState.value?.isAdmin == true
        val fromPlugin = playlists.loadGuides().containsKey(id) || !playlists.guidesKnown
        if (!dev.raven.core.playlists.PlaylistEditing.allowed(fromPlugin, admin, serverAllows = true)) return false
        return runCatching { server.canEditPlaylist(id) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(false)
    }

    /** A music playlist carries on from its first track not played yet, or not. Shared on every device. */
    suspend fun setRecapPlaylist(playlistId: String, on: Boolean) {
        val user = server.userId ?: return
        displaySettings.updatePrefs(user) { it.copy(recapPlaylists = dev.raven.core.playlists.PlaylistRuns.playlist(playlistId).let { id -> if (on) it.recapPlaylists + id else it.recapPlaylists - id }) }
    }

    /**
     * What Play on [picked] (a show's or season's card) plays: its episode (core `PlayTargets`). A show watched
     * already and being watched again carries on with its rewatch.
     */
    suspend fun episodeToPlay(picked: MediaItem): MediaItem? {
        // From a collection or playlist on a watchlist: the show's next one there.
        if (picked.isListed && (picked.kind == dev.raven.core.model.ItemKind.SERIES || picked.kind == dev.raven.core.model.ItemKind.SEASON)) playlists.nextOnList(picked.playlistId!!, picked)?.let { return it }
        if (picked.kind == dev.raven.core.model.ItemKind.SERIES && picked.watchGroupId == null && playlists.rewatchOf(picked.id) != null) {
            val own = runCatching { dev.raven.core.playback.PlayTargets.nextOf(server, picked.id) }
            if (own.isSuccess && own.getOrNull() == null) playlists.nextInRewatch(picked.id)?.let { return it }
        }
        return dev.raven.core.playback.PlayTargets.episodeFor(server, picked)
    }

    /** Does [choice] about [showId]'s rewatch ([fromId]: the episode or season it begins with); why not, in words, when it couldn't. */
    suspend fun rewatchSaid(choice: dev.raven.core.playlists.RewatchChoice, showId: String, fromId: String?): String? = try {
        when (choice) {
            dev.raven.core.playlists.RewatchChoice.STOP -> { playlists.stopRewatch(showId); null }
            dev.raven.core.playlists.RewatchChoice.FROM_HERE -> if (playlists.startRewatch(showId, fromId)) null else words("rewatch_nothing").string()
            else -> if (playlists.startRewatch(showId)) null else words("rewatch_nothing").string()
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        e.said() ?: words("server_no_response").string()
    }

    /** Watching shows with partners (see [dev.raven.core.partners.WatchPartnersPlugin]). */
    val watchPartners = dev.raven.core.partners.WatchPartnersPlugin()

    /** Group marks pressed here and not saved yet: shown at once, and over any read of the groups that doesn't have them. */
    private class PendingGroupMark(val groupIds: List<String>, val itemIds: List<String>, val watched: Boolean)
    private val pendingGroupMarks = MutableStateFlow<List<PendingGroupMark>>(emptyList())

    /** One group mark sent at a time, in the order pressed. */
    private val groupMarkLock = kotlinx.coroutines.sync.Mutex()

    private fun withPendingMarks(info: dev.raven.core.partners.PartnersInfo?): dev.raven.core.partners.PartnersInfo? =
        pendingGroupMarks.value.fold(info) { i, m -> i?.marked(m.groupIds, m.itemIds, m.watched) }

    private val partnersState = MutableStateFlow<dev.raven.core.partners.PartnersInfo?>(null)

    /** This user's watch partners and requests (null until known, or without the Companion plugin). */
    val partners: StateFlow<dev.raven.core.partners.PartnersInfo?> = partnersState

    init {
        // Kept as fresh as Home's row: an invite that arrived since the app opened answers a tap on its card.
        server.onPartnersLoaded { partnersState.value = withPendingMarks(it?.copy(live = groupSessions.liveNow.value)) }
        server.onPlaylistsChanged { playlists.playlistsChanged() }
    }

    /** Requests to answer, shown when the app opens until answered or put off ("Later" hides them until next time). */
    val partnerRequestsLater = MutableStateFlow(emptySet<String>())

    /** The invite into a watch group to ask about now, as it arrives or as the app opens; null: none waiting, or put off. */
    val partnerInvite: kotlinx.coroutines.flow.Flow<dev.raven.core.partners.IncomingRequest?> by lazy {
        combine(partnersState, partnerRequestsLater) { info, later -> info?.incoming?.firstOrNull { it.id !in later } }.distinctUntilChanged()
    }

    /** "Not now", or answered: [partnerInvite] goes on to the next. */
    fun partnerInviteSeen(id: String) { partnerRequestsLater.value += id }

    private val standingsState = MutableStateFlow<Map<String, dev.raven.core.partners.KeepUp>>(emptyMap())

    /** Where the user stands in each show they watch with a group (cards say "Will is 2 ahead"). */
    val groupStandings: StateFlow<Map<String, dev.raven.core.partners.KeepUp>> = standingsState
    private var standingsJob: kotlinx.coroutines.Job? = null

    /** Reloads [groupStandings] (after sign-in, when watched state changes, after leaving a player). */
    fun refreshGroupStandings(delayMs: Long = 0) {
        standingsJob?.cancel()
        standingsJob = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch partners")) {
            kotlinx.coroutines.delay(delayMs)
            runCatching { server.groupStandings() }.onSuccess { standingsState.value = it }
            // What a schedule locks moves as the group watches: cards and spoiler hiding go by it.
            if (partnersState.value?.groups.orEmpty().any { it.schedule?.active == true }) refreshPartners()
        }
    }

    suspend fun refreshPartners() {
        runCatching { server.partners() }.onSuccess { partnersState.value = withPendingMarks(it?.copy(live = groupSessions.liveNow.value)); partiesChanged(); askOfSessions() }
    }

    /**
     * Watch parties (Companion feature `party`): the prompts the Companion's news brings to the open
     * app, and their choices. Phones also set their own reminders from the groups' party times.
     */
    val parties by lazy {
        dev.raven.android.partners.WatchParties(
            server,
            groups = { partnersState.value?.whole.orEmpty() },
            updated = { groupId, party ->
                partnersState.value = partnersState.value?.let { info ->
                    val title = dev.raven.core.partners.GroupIds.title(groupId)
                    info.copy(groups = info.groups.map {
                        // Where each title has its own session, only that title's; else the one they share.
                        val its = dev.raven.core.partners.GroupIds.same(it.id, groupId) &&
                            (it.schedule?.party?.separate != true || title == null || dev.raven.core.partners.GroupIds.title(it.id) == title)
                        if (its) it.copy(party = party) else it
                    })
                }
                partiesChanged()
            },
            joinSession = { id -> groupSessions.join(id)?.let { error(it) } },
            canChoose = { companionOffers(dev.raven.core.partners.SessionTitles.PARTS) },
        )
    }

    /** Schedule changes as the Companion tells them: Yes/No to someone's ask, a note when one passes, fails or lapses. */
    val scheduleAsks by lazy {
        dev.raven.android.partners.ScheduleAsks(
            vote = { runTogether(it) },
            changed = { networkScope.launch { refreshPartners(); pagesChanged() } },
        )
    }

    private var followingParties = false

    /** Listens for the Companion's watch party news on the live connection (sent, never polled). */
    private fun followParties() {
        if (followingParties) return
        followingParties = true
        networkScope.launch { remote.partyNews.collect { parties.heard(it) } }
        networkScope.launch { remote.scheduleNews.collect { scheduleAsks.heard(it) } }
        networkScope.launch { remote.sessionNews.collect { groupSessions.heard(it) } }
        networkScope.launch { groupSessions.liveNow.collect { sessionsLive(it) } }
        networkScope.launch { remote.askNews.collect { groupAsks.heard(it) } }
        networkScope.launch { remote.nightNews.collect { movieNights.heard(it) } }
        // A new invite: the card shows on Home, and the device notifies at once (not at its next 15-minute look).
        networkScope.launch {
            remote.inviteNews.collect {
                refreshPartners()
                pagesChanged()
                runCatching { newEpisodes.checkInvites() }
                refreshReturns()
            }
        }
        networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch partners")) { remote.reconnected.collect { lookForInvites() } }
    }

    /**
     * Invites (and asks to watch together) that came while this app couldn't hear of them: it was
     * away, or the live connection was down. One light request; pages reload only for a new invite.
     */
    private suspend fun lookForInvites() {
        if (server.currentAccountKey == null || companionState.value?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) != true) return
        val before = partnersState.value?.incoming.orEmpty().map { it.id }.toSet()
        refreshPartners()
        if (partnersState.value?.incoming.orEmpty().any { it.id !in before }) {
            pagesChanged()
            runCatching { newEpisodes.checkInvites() }
        }
        if (asksAvailable()) groupAsks.refresh()
    }

    /** Which Live Group Sessions are going on now: the groups' cards and Coming up say so at once. */
    private suspend fun sessionsLive(live: List<dev.raven.core.partners.GroupWatchSession>) {
        val before = partnersState.value?.live.orEmpty()
        partnersState.value = partnersState.value?.copy(live = live)
        showComingWeek()
        // One ended: what the group had planned is over with it (its card must not say it never started).
        if (before.any { b -> live.none { it.id == b.id } }) refreshPartners()
    }

    /** The groups' parties changed: a phone moves its own reminders (TVs show the prompts only while open). */
    private fun partiesChanged() {
        if (deviceKind == dev.raven.core.pages.DeviceKind.TV) return
        val groups = partnersState.value?.sessions ?: return
        saveScope.launch { runCatching { newEpisodes.scheduleParties(groups, nowMs()) } }
    }

    /** A session about to start, or ready to, whose news this app missed (closed, asleep or offline as it was sent). */
    private fun askOfSessions() {
        val info = partnersState.value ?: return
        parties.look(info.sessions) { g -> info.live.any { it.live && it.channelId == null && dev.raven.core.partners.GroupIds.same(it.runId, g.id) } }
    }

    /** Opens [groupId]'s watch party (a tapped reminder): one quick look at it, then its prompt. */
    suspend fun openParty(groupId: String) {
        if (partnersState.value == null) refreshPartners()
        val group = partnersState.value?.let { info -> info.sessions.firstOrNull { it.id == groupId } ?: info.wholeGroup(groupId) } ?: return
        val party = runCatching { server.watchParty(groupId) }.getOrNull() ?: group.party ?: return
        parties.open(group.copy(party = party))
    }

    /** Whether groups with several titles can share their sessions out, choose the next one's title, and go on with another ([dev.raven.core.partners.SessionTitles]). */
    fun sessionTitles(): Boolean = companionOffers(dev.raven.core.partners.SessionTitles.FEATURE)

    /** Whether a group's sessions can follow its releases ([dev.raven.core.partners.PartyTime.withReleases]). */
    fun sessionReleases(): Boolean = companionOffers(dev.raven.core.partners.PartyTime.RELEASES)

    /** Opens [groupId]'s waiting schedule change (a tapped notification): the groups looked at once, then its Yes/No. */
    suspend fun openScheduleAsk(groupId: String) {
        refreshPartners()
        partnersState.value?.wholeGroup(groupId)?.let { scheduleAsks.open(it) }
    }

    /**
     * The user is first to join tonight's watch party: the live session starts and the others are
     * invited (as "Watch it together now"), and the others' apps learn which session it is. The app
     * then plays the part through the guards. Returns an error, if any.
     */
    suspend fun startParty(start: dev.raven.android.partners.PartyOutcome.Start): String? {
        runTogether(start.choice)?.let { return it }
        groupSessions.current.value?.id?.let { session -> runCatching { server.partySession(start.groupId, session) } }
        return null
    }

    private val invitesState = MutableStateFlow<List<dev.raven.core.partners.WatchInvite>>(emptyList())

    /** Watch-together invites waiting for this user (Companion feature `together`), newest first. */
    val watchInvites: StateFlow<List<dev.raven.core.partners.WatchInvite>> = invitesState

    /** Whether the server can carry watch-together invites. */
    fun invitesAvailable(): Boolean = companion.value?.features?.contains("together") == true

    suspend fun refreshInvites() {
        if (!invitesAvailable()) { invitesState.value = emptyList(); return }
        runCatching { server.watchInvites() }.onSuccess { invitesState.value = it }
    }

    /**
     * Joins an older watch-together invite: a Live Group Session's when it is one (its player
     * opens), else (sent by an older app) the SyncPlay group, kept for them; clears the invite.
     */
    suspend fun joinInvite(invite: dev.raven.core.partners.WatchInvite) {
        if (sessionsAvailable() && groupSessions.join(invite.groupId) == null) Unit else syncPlay.join(invite.groupId)
        dismissInvite(invite)
    }

    /** Turns an invite down (or clears one already acted on). */
    suspend fun dismissInvite(invite: dev.raven.core.partners.WatchInvite) {
        invitesState.value = invitesState.value.filterNot { it.id == invite.id }
        runCatching { server.dismissWatchInvite(invite.id) }
    }

    /** After leaving a player: where the user stands in shared shows has likely moved. */
    fun afterWatching() = refreshGroupStandings(3_000)

    private var followingStandings = false

    /** Once the user's watched state changes, refreshes where they stand in shared shows. */
    private fun followStandings() {
        if (followingStandings) return
        followingStandings = true
        networkScope.launch {
            remote.events.filter { it is ServerEvent.UserDataChanged }.collect { refreshGroupStandings(2_500) }
        }
    }

    /**
     * Carries out a choice from a "Watching together" card ([dev.raven.core.partners.TogetherRow]):
     * answering an invite, catching up, counting an episode for a group, spoilers by the user's own
     * progress, leaving a group. Choices that open something (Start, Invite, OpenShow, WatchNow's
     * player) are each app's. Home and the standings reload after. Returns an error message, if any.
     */
    suspend fun runTogether(choice: dev.raven.core.partners.TogetherChoice): String? {
        val result = runCatching {
            when (choice) {
                is dev.raven.core.partners.TogetherChoice.Accept -> { server.acceptPartner(choice.request.id); Unit }
                is dev.raven.core.partners.TogetherChoice.Decline -> server.declinePartner(choice.request.id)
                is dev.raven.core.partners.TogetherChoice.CatchUp -> {
                    // In the group's own record only (the user's own watched state stays theirs); older servers: Jellyfin's.
                    val groupId = choice.groupId
                    if (groupId != null && companion.value?.features?.contains("groupwatch") == true) server.markForGroups(listOf(groupId), choice.episodeIds)
                    else {
                        choice.episodeIds.forEach { server.setPlayed(it, true) }
                        groupId?.let { server.watchedWithGroup(it, choice.episodeIds, emptyList()) }
                    }
                    Unit
                }
                is dev.raven.core.partners.TogetherChoice.WatchedWith -> { server.watchedTogether(choice.episodeId, choice.groupId); Unit }
                // In that group's record only; never the user's own watched state.
                is dev.raven.core.partners.TogetherChoice.Mark -> { server.markForGroups(listOf(choice.groupId), choice.itemIds, choice.watched); Unit }
                // Everyone in the group here (changeable in the player); the app then plays from the group's card.
                is dev.raven.core.partners.TogetherChoice.InTheRoom ->
                    watchPartners.setRoom(plugins.host, choice.titleId, dev.raven.core.partners.SameRoom(choice.groupId, choice.present))
                is dev.raven.core.partners.TogetherChoice.RemoveTitle -> server.removeGroupTitle(choice.group.id, choice.titleId)
                is dev.raven.core.partners.TogetherChoice.OwnSpoilers -> {
                    val user = server.userId ?: return null
                    displaySettings.updatePrefs(user) { it.copy(ownSpoilerShows = if (choice.on) it.ownSpoilerShows + choice.seriesId else it.ownSpoilerShows - choice.seriesId) }
                }
                is dev.raven.core.partners.TogetherChoice.Leave -> server.leaveGroup(choice.group.id)
                is dev.raven.core.partners.TogetherChoice.WatchNow -> startWatchingNow(choice)
                is dev.raven.core.partners.TogetherChoice.Vote -> server.voteSchedule(choice.groupId, choice.changeId, choice.yes)
                else -> Unit
            }
        }
        refreshPartners()
        refreshGroupStandings(1_000)
        pagesChanged()
        return result.exceptionOrNull()?.let { it.said() ?: words("action_did_not_work").string() }
    }

    /** Names [groupId] for everyone in it (any member may; empty takes its name away). Returns an error, if any. */
    suspend fun renameGroup(groupId: String, name: String): String? {
        val r = runCatching { server.renameGroup(groupId, name.trim()) }
        refreshPartners()
        return r.exceptionOrNull()?.let { it.said() ?: words("action_did_not_work").string() }
    }

    /** Adds [titles] to [groupId] (any member may). Returns an error, if any. */
    suspend fun addGroupTitles(groupId: String, titles: List<dev.raven.core.model.MediaItem>): String? {
        val r = runCatching { titles.forEach { server.addGroupTitle(groupId, it.id, it.name) } }
        refreshPartners()
        refreshGroupStandings(1_000)
        pagesChanged()
        return r.exceptionOrNull()?.let { it.said() ?: words("action_did_not_work").string() }
    }

    /**
     * Where Up Next's [next] plays from: the same title carries on from where its playback started
     * (a group's card, "for myself"), for the guards and the next player.
     */
    fun upNextOrigin(next: dev.raven.core.model.MediaItem): dev.raven.core.partners.PlayOrigin? =
        watchPartners.upNextOrigin(plugins.host, next, groupStandings.value)

    /**
     * Where a play from a details page opened from watch group [groupId]'s card starts: that
     * group's card for a part of its titles, like playing the card itself; null (elsewhere) for
     * anything else, or when the page was opened any other way ([groupId] null).
     */
    /**
     * The details page's Chat choice, following its Group/Individual pill ([groupId]: the watch group
     * it's watched in, whose conversations it offers; null: Individual, the user's own conversations
     * and those shared with them): offered where the Companion keeps chat and there is a
     * conversation to have (Group: the title is in that group; Individual: the Companion keeps
     * Individual conversations). One request when the choice is opened.
     */
    fun detailsChat(groupId: String?): dev.raven.android.playback.DetailsChat = dev.raven.android.playback.DetailsChat(
        choosable = { item ->
            val features = companionState.value?.features
            features?.contains("notes") == true && (
                if (groupId == null) features.contains("solothreads")
                else partners.value?.on(item.seriesId ?: item.id)?.any { dev.raven.core.partners.GroupIds.same(it.id, groupId) } == true
            )
        },
        threads = { item ->
            if (companionState.value?.features?.contains("threads") != true) dev.raven.core.companion.ChatLists()
            else runCatching { server.titleThreads(item.id) }.getOrNull().let { page ->
                if (groupId != null) dev.raven.core.companion.ChatLists(page?.threads.orEmpty().filter { dev.raven.core.partners.GroupIds.same(it.groupId, groupId) })
                else dev.raven.core.companion.ChatLists(
                    emptyList(),
                    page?.solo.orEmpty(),
                    page?.soloOn == true && companionState.value?.features?.contains("solothreads") == true,
                )
            }
        },
        chatOn = { prefs -> prefs.groupChatOn() },
        favourite = { item, threadId, on -> server.favouriteThread(item.id, threadId, on) },
        startThread = { item, groupId -> server.startThread(item.id, groupId) },
        startSolo = { item -> server.startSoloThread(item.id) },
        shareChoices = { id -> server.shareChoices(id) },
        share = { id, groups, people, names -> server.shareThread(id, groups, people, names) },
        unshare = { id, groups, people -> server.unshareThread(id, groups, people) },
        delete = { id -> server.deleteThread(id) },
        viewing = groupId,
    )

    fun detailsOrigin(groupId: String?, item: dev.raven.core.model.MediaItem): dev.raven.core.partners.PlayOrigin? =
        dev.raven.core.partners.PlayOrigin.fromDetails(groupId, item, partners.value, groupStandings.value)

    private val countAsksState = MutableStateFlow<List<dev.raven.core.partners.CountAsk>>(emptyList())

    /**
     * "Also count it for Suzy, where it's next too?": playbacks from a group's card that finished
     * and are next in other groups too, asked once the player has closed (TV dialog, phone sheet).
     */
    val countAsks: StateFlow<List<dev.raven.core.partners.CountAsk>> = countAsksState

    private fun asked(ask: dev.raven.core.partners.CountAsk) {
        countAsksState.value = countAsksState.value.let { list ->
            val same = list.indexOfFirst { it.sameAs(ask) }
            if (same < 0) list + ask else list.mapIndexed { i, a -> if (i == same) a.copy(itemIds = (a.itemIds + ask.itemIds).distinct()) else a }
        }
    }

    /** The answer: "All groups where it is next" ([all]) counts it there too; "Just this group" leaves it as it is (counted already). */
    suspend fun answerCounting(ask: dev.raven.core.partners.CountAsk, all: Boolean): String? {
        countAsksState.value = countAsksState.value - ask
        if (!all) return null
        val r = runCatching { server.markForGroups(ask.others, ask.itemIds) }
        refreshGroupStandings(1_000)
        pagesChanged()
        return r.exceptionOrNull()?.let { it.said() ?: words("action_did_not_work").string() }
    }

    /** Which of [group]'s titles anyone in it has watched some of at its own pace: a broadcast schedule can begin fresh or carry that over. */
    fun startedInGroup(group: dev.raven.core.partners.WatchGroup): Set<String> =
        partners.value?.each(group.wholeId).orEmpty().filter { it.broadcastYear == null }.flatMap { g ->
            g.titles.filter { t ->
                !g.ownRecord.isNullOrEmpty() || g.resume.isNotEmpty() || groupStandings.value[t.id]?.progress.orEmpty().any { it.groupId == g.id && it.watched.isNotEmpty() }
            }.map { it.id }
        }.toSet()

    /** Asks [groupId] to change its schedule (it takes effect once most of the group agrees). Returns an error, if any. */
    suspend fun proposeSchedule(groupId: String, schedule: dev.raven.core.partners.GroupSchedule): String? {
        val r = runCatching { server.proposeSchedule(groupId, schedule) }
        refreshPartners()
        pagesChanged()
        return r.exceptionOrNull()?.let { it.said() ?: words("action_did_not_work").string() }
    }

    /** After [proposeSchedule]: whether the group still has to agree (with no one else to ask, it has changed already). */
    fun askedGroup(groupId: String): Boolean = partners.value?.wholeGroup(groupId)?.pending != null

    /**
     * What to start watching with someone (shows, films, playlists, collections): what was watched
     * lately, or anything in the library matching [query].
     */
    suspend fun togetherShows(query: String): List<dev.raven.core.model.MediaItem> = runCatching {
        // Titles locked on this device are already left out by the server's lists (`FamilyLock.shown`).
        if (query.isBlank()) server.recentlyWatched(20)
        else server.findTitles(query, dev.raven.core.partners.TogetherRow.KINDS, 40)
    }.getOrDefault(emptyList())

    /**
     * The title picker's places to browse (core `partners/TitleBrowse`): from the library list kept on
     * the device (asked for once when there's none yet), in this device's order without hidden ones.
     */
    suspend fun togetherPlaces(prefs: dev.raven.core.pages.DisplayPrefs): List<dev.raven.core.partners.TitleBrowse.Place> {
        val libraries = runCatching { libraryCache.cached(server).ifEmpty { libraryCache.refresh(server) } }.getOrDefault(emptyList())
        val (order, hidden) = dev.raven.core.partners.TitleBrowse.libraryOrder(prefs, tv = deviceKind == dev.raven.core.pages.DeviceKind.TV)
        return dev.raven.core.partners.TitleBrowse.places(libraries, order, hidden)
    }

    /**
     * [pages] with the next page of [place]'s titles in [order] (from [letter] on); titles locked on
     * this device are left out by the server's `queryPage`. When the server can't answer, the list
     * ends where it is.
     */
    suspend fun togetherPage(
        place: dev.raven.core.partners.TitleBrowse.Place,
        order: dev.raven.core.partners.TitleBrowse.Order,
        letter: String?,
        pages: dev.raven.core.partners.TitleBrowse.Pages,
    ): dev.raven.core.partners.TitleBrowse.Pages = runCatching {
        val (items, total) = server.queryPage(dev.raven.core.partners.TitleBrowse.query(place, order, letter), pages.next, dev.raven.core.partners.TitleBrowse.PAGE)
        // Only the first page carries the server's count.
        pages.plus(items, dev.raven.core.partners.TitleBrowse.PAGE, total.takeIf { pages.next == 0 })
    }.getOrElse { pages.copy(total = pages.next) }

    /**
     * "Start a Live Group Session": a Live Group Session of the group on the part (or the group's live
     * one), the members told at once ("Tommy started a Live Group Session · Join"; the server pushes it), and
     * what it plays to the end counts for the group. The app then plays the part, which waits for
     * the countdown (everyone joining within the first minute starts together).
     */
    private suspend fun startWatchingNow(choice: dev.raven.core.partners.TogetherChoice.WatchNow, startMs: Long = 0, gatherMinutes: Int = 0) {
        if (!sessionsAvailable()) throw dev.raven.core.words.WordsException(dev.raven.core.words.words("party_needs_newer_companion"))
        if (choice.groupId.isEmpty()) throw dev.raven.core.words.WordsException(dev.raven.core.words.words("party_pick_group"))
        // A part the group's schedule hasn't let out: said before anyone is asked to join.
        watchPartners.refusedInSession(plugins.host, choice.groupId, choice.episode)?.let { error(it.string()) }
        val wasIn = groupSessions.current.value?.id
        val joined = groupSessions.start(choice.groupId, choice.episode.id, startMs, gatherMinutes)
        // The group's live session is on something else: that one's to join, not this part.
        if (joined.session.itemId != choice.episode.id) {
            if (wasIn != joined.session.id) groupSessions.leave()
            throw dev.raven.core.words.WordsException(dev.raven.core.words.words("party_other_title_running"))
        }
        // While this device stays in it, what the group hasn't watched plays as watching together (a schedule that doesn't allow playing ahead).
        watchPartners.watchingNow(plugins.host, choice.groupId, joined.session.id)
    }

    /**
     * A play the guards turned down (or that couldn't start): a Live Group Session on it this device
     * is in, started or joined to play it, is left, since nothing here will play it; staying in it
     * left everyone waiting on a part nobody could open.
     */
    fun playTurnedDown(item: dev.raven.core.model.MediaItem) {
        if (groupSessions.current.value?.itemId == item.id) groupSessions.leave()
    }

    /** A profile 7 file's kind (MEL or FEL) as found when it played on this device (kept on the device). */
    fun dvLayersOf(itemId: String?): dev.raven.core.playback.DolbyVisionLayers? =
        itemId?.let { id -> runCatching { platform.libraryKeyValues.get("dv.layers.$id") }.getOrNull() }?.let(dev.raven.core.playback.DolbyVisionLayers::parse)

    /** Remembers what [dvLayersOf] says for [itemId] (told by the player once it has seen enough frames). */
    fun rememberDvLayers(itemId: String, layers: dev.raven.core.playback.DolbyVisionLayers) {
        runCatching { platform.libraryKeyValues.put("dv.layers.$itemId", layers.name) }
    }

    /**
     * The last playback's log (the device, the server's decision, the player's events, kept as it
     * plays and when it closes), so a playback that went wrong can be reported after leaving it.
     * Kept on the device only; sent only in a report the user sends ([problemReport]).
     */
    fun keepPlaybackLog(player: PlayerReport) {
        val itemId = player.item?.id ?: return
        networkScope.launch {
            runCatching {
                val text = playbackReport(player)
                dev.raven.android.files.File("${platform.filesDir}/$LAST_PLAYBACK_FILE").writeText("$itemId\n$text")
            }
        }
    }

    /** The last playback's log when it was of [itemId] (else null). */
    fun lastPlaybackLog(itemId: String): String? = runCatching {
        val text = dev.raven.android.files.File("${platform.filesDir}/$LAST_PLAYBACK_FILE").takeIf { it.exists() }?.readText() ?: return null
        text.substringAfter('\n').takeIf { text.substringBefore('\n') == itemId }
    }.getOrNull()

    /** What went wrong when the app last closed on an error (written on the device only, Android's `CrashNote`), if it did. */
    fun lastCrash(): String? = runCatching {
        dev.raven.android.files.File("${platform.filesDir}/last-crash.txt").takeIf { it.exists() }?.readText()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * A problem report for the household's admin, gathered from what this device keeps: the
     * person's words ([note]), what [extra] the caller knows (the desktop's "closed while playing"
     * note), the last crash, this device's own logs and details ([AppPlatform.reportParts]), its
     * playback report and its last playback's log, and [playing] when asked for from the player. [crash]: sent because the app closed on its own
     * ([crashAtMs] when it did). Read off the main thread; nothing leaves the device until
     * [sendProblemReport].
     */
    suspend fun problemReport(
        note: String,
        crash: Boolean,
        crashAtMs: Long? = null,
        crashedAt: String? = null,
        extra: List<dev.raven.core.diagnostics.ReportPart> = emptyList(),
        /** The playback on screen as the report was asked for from the player (null: asked from elsewhere). */
        playing: PlayerReport? = null,
    ): dev.raven.core.diagnostics.ProblemReport {
        // Taken here, on the caller's (main) thread, where the screens are measured.
        val screens = screenDrawing.lines()
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            // The server's part, given a few seconds: a report goes without it when the server doesn't answer.
            val marks = if (!companionOffers(dev.raven.core.diagnostics.WatchLog.FEATURE)) null else kotlinx.coroutines.withTimeoutOrNull(REPORT_WATCH_LOG_MS) {
                runCatching { watchLogText(dev.raven.core.diagnostics.WatchLog.REPORT_DAYS, dev.raven.core.diagnostics.WatchLog.REPORT_LINES) }
                    .getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e; "Could not read: ${e.message}" } // English on purpose: the report
            } ?: "The server did not answer in time" // English on purpose: the report
            val parts = buildList {
                addAll(extra)
                playing?.let { p -> runCatching { playbackReport(p, screens) }.getOrNull()?.let { add(dev.raven.core.diagnostics.ReportPart("This playback", it, keepEnd = false)) } }
                lastCrash()?.let { add(dev.raven.core.diagnostics.ReportPart("Raven closed unexpectedly", it, keepEnd = false)) }
                marks?.let { add(dev.raven.core.diagnostics.ReportPart("Watched marks", it)) }
                addAll(runCatching { platform.reportParts() }.getOrElse { listOf(dev.raven.core.diagnostics.ReportPart("This device", "Could not read: ${it.message}")) })
                runCatching { playbackReport(null, screens) }.getOrNull()?.let { add(dev.raven.core.diagnostics.ReportPart("Playback report", it, keepEnd = false)) }
                runCatching { dev.raven.android.files.File("${platform.filesDir}/$LAST_PLAYBACK_FILE").takeIf { it.exists() }?.readText()?.substringAfter('\n') }
                    .getOrNull()?.let { add(dev.raven.core.diagnostics.ReportPart("The last playback", it, keepEnd = false)) }
            }
            dev.raven.core.diagnostics.ProblemReport(
                number = dev.raven.core.diagnostics.ProblemReport.number(),
                app = "Raven ${updater.versionName} (${platform.appKind})",
                device = platform.identity.deviceName,
                atMs = nowMs(),
                sentAt = platform.timestamp(),
                crash = crash,
                crashAtMs = crashAtMs,
                crashedAt = crashedAt,
                note = note,
                parts = parts,
            )
        }
    }

    /** "Restore my marks"; once restored, every kept list goes, and the pages load again. */
    val marksRestoring by lazy { dev.raven.android.marks.MarksRestoring(server, saveScope) { server.forgetAnswers(); pagesChanged() } }

    /** The user's own watched marks log of the last [days] days as text, at most [lines] of it ([dev.raven.core.diagnostics.WatchLog]). */
    suspend fun watchLogText(days: Int = dev.raven.core.diagnostics.WatchLog.DAYS, lines: Int = dev.raven.core.diagnostics.WatchLog.LINES): String =
        dev.raven.core.diagnostics.WatchLog.render(server.watchLog(days, lines), platform.utcOffsetMs(), days)

    /** [report] as it would be sent, for "See what's sent". */
    fun problemReportText(report: dev.raven.core.diagnostics.ProblemReport): String =
        report.render(if (reportsKept()) dev.raven.core.diagnostics.ProblemReport.COMPANION_CHARS else dev.raven.core.diagnostics.ProblemReport.CLIENT_LOG_CHARS, platform.homeFolder())

    /** Whether the server keeps reports for its admins (Companion feature `reports`), else they go into its logs. */
    fun reportsKept(): Boolean = companionState.value?.features?.contains(dev.raven.core.diagnostics.ProblemReport.FEATURE) == true

    /**
     * Sends [report] to the user's own server, never anywhere else: into the admins' Reports list
     * when the Companion keeps them, else into Jellyfin's own logs (Dashboard → Logs). The last
     * crash note is forgotten once it's sent. Where it went, in words.
     */
    suspend fun sendProblemReport(report: dev.raven.core.diagnostics.ProblemReport): Result<SentReport> = runCatching {
        val home = platform.homeFolder()
        val kept = if (reportsKept()) runCatching {
            server.sendProblemReport(
                dev.raven.core.diagnostics.ProblemReportPost(
                    number = report.number, deviceId = platform.identity.deviceId, deviceName = report.device, app = report.app,
                    crash = report.crash, crashAt = report.crashAtMs, note = report.note,
                    text = report.render(dev.raven.core.diagnostics.ProblemReport.COMPANION_CHARS, home),
                ),
            )
        }.getOrNull() else null
        val sent = if (kept != null) SentReport(kept, "your server's Reports list (Settings → Tools → Reports)")
        else try {
            SentReport(report.number, "your server's logs as ${server.sendClientLog(report.render(dev.raven.core.diagnostics.ProblemReport.CLIENT_LOG_CHARS, home))} (Jellyfin Dashboard → Logs)")
        } catch (e: Exception) {
            if (e.message.orEmpty().contains("403")) error("Your server does not accept app logs: Jellyfin Dashboard → General → Allow client log upload")
            throw e
        }
        clearLastCrash()
        sent
    }

    /** Players open now (each player screen counts itself while it's showing). */
    val playersOpen = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Whether something is playing (a player open, or music and audiobooks): updates wait for it. */
    fun busyPlaying(): Boolean = playersOpen.value > 0 || (listeningLazy.isInitialized() && listening?.state?.value?.playing == true)

    /** Forgets [lastCrash] (after it's been copied or put away). */
    fun clearLastCrash() { runCatching { dev.raven.android.files.File("${platform.filesDir}/last-crash.txt").delete() } }

    /** This device's Live Group Session as the playback guards see it (a group that watches together only asks for it). */
    private val togetherSession = object : dev.raven.core.plugins.TogetherSession {
        override fun participants(): List<String> = groupSessions.current.value?.members.orEmpty().map { it.name }
        override fun sessionId(): String? = groupSessions.current.value?.id
        override fun available(): Boolean = sessionsAvailable()
        override suspend fun start(item: dev.raven.core.model.MediaItem, groupId: String, userIds: List<String>, names: dev.raven.core.words.Words) {
            startWatchingNow(dev.raven.core.partners.TogetherChoice.WatchNow(item, groupId, userIds, names))
        }
    }

    /**
     * A page's group mark ([dev.raven.core.partners.GroupMarks]): [itemIds] marked watched (or
     * not) in [groupIds]' own records only, never the user's own watched state. Shown at once; then
     * sent (whether or not the page it was pressed on is still open), and the groups, standings and
     * Home are read again. Not saved: the marks go back, and the result says why.
     */
    suspend fun markForGroups(groupIds: List<String>, itemIds: List<String>, watched: Boolean): Result<Unit> {
        val mark = PendingGroupMark(groupIds, itemIds, watched)
        val before = partnersState.value
        pendingGroupMarks.update { it + mark }
        partnersState.value = before?.marked(groupIds, itemIds, watched)
        return networkScope.async {
            groupMarkLock.withLock {
                val done = runCatching { server.markForGroups(groupIds, itemIds, watched); Unit }
                if (done.isFailure) {
                    // Put back even when the groups can't be read again just now.
                    pendingGroupMarks.update { it - mark }
                    val had = before?.groups.orEmpty().associate { it.id to it.ownRecord }
                    partnersState.value = withPendingMarks(partnersState.value?.let { info ->
                        info.copy(groups = info.groups.map { g ->
                            if (g.id !in had) g else g.copy(ownRecord = had[g.id].let { was ->
                                val touched = itemIds.toSet()
                                if (was == null) g.ownRecord?.minus(touched)?.takeIf { it.isNotEmpty() } else g.ownRecord.orEmpty() - touched + (was intersect touched)
                            })
                        })
                    })
                }
                refreshPartners()
                pendingGroupMarks.update { it - mark }
                refreshGroupStandings()
                pagesChanged()
                done
            }
        }.await()
    }

    /** [markForGroups] from a page's mark: what to tell the user when it wasn't saved, else null. */
    suspend fun markForGroupsSaid(groupIds: List<String>, itemIds: List<String>, watched: Boolean): String? =
        markForGroups(groupIds, itemIds, watched).exceptionOrNull()?.let { e ->
            val why = e.said() ?: words("server_no_response").string()
            (if (watched) words("details_mark_watched_failed", why) else words("details_mark_unwatched_failed", why)).string()
        }

    /** The group's title [item] is watched from when that's a list rather than the item itself or its show (which decide by themselves what follows). */
    private fun groupPlaylistOf(groupId: String, item: dev.raven.core.model.MediaItem): String? {
        val group = partners.value?.group(groupId) ?: return null
        item.playlistId?.let(dev.raven.core.playlists.PlaylistRuns::playlist)?.takeIf(group::holds)?.let { return it }
        if (group.holds(item.id) || item.seriesId?.let(group::holds) == true) return null
        return group.titles.firstOrNull { t -> groupStandings.value[t.id]?.order?.contains(item.id) == true }?.id
    }

    /** Passes a break in one of group [groupId]'s playlists for everyone in it ([afterId]: the title it comes after), or brings it back. */
    suspend fun passGroupBreak(groupId: String, afterId: String, passed: Boolean): Result<Unit> {
        val done = runCatching { server.passGroupBreak(groupId, afterId, passed) }
        refreshPartners()
        pagesChanged()
        return done
    }

    /** [markForGroups] for a playlist's [entries] up to and including [itemId] (an entry, or a show or season put in whole), or, unwatched, from it on. */
    suspend fun markUpToForGroup(groupId: String, entries: List<dev.raven.core.model.MediaItem>, itemId: String, watched: Boolean): Result<Unit> {
        fun inside(e: dev.raven.core.model.MediaItem) = e.id == itemId || e.seriesId == itemId || e.seasonId == itemId
        val ids = (if (watched) entries.take(entries.indexOfLast(::inside) + 1) else entries.dropWhile { !inside(it) }).map { it.id }.distinct()
        return if (ids.isEmpty()) Result.success(Unit) else markForGroups(listOf(groupId), ids, watched)
    }

    /**
     * A playlist from the beginning again in [group], for the user: their marks and resume points on its
     * [entries] there, and its breaks passed ([breaksAfter]: the titles its breaks come after), which are
     * the whole group's. The other members' marks and everyone's own watched state stay as they are.
     */
    suspend fun resetForGroup(group: dev.raven.core.partners.WatchGroup, entries: List<dev.raven.core.model.MediaItem>, breaksAfter: Collection<String>): Result<Unit> {
        val ids = entries.map { it.id }.distinct()
        val done = runCatching {
            for (id in ids.filter(group.resume::containsKey)) server.setGroupResume(group.id, id, 0)
            for (after in breaksAfter.filter(group.breaksPassed::contains)) server.passGroupBreak(group.id, after, false)
            val watched = ids.filter { group.ownRecord?.contains(it) == true }
            if (watched.isNotEmpty()) server.markForGroups(listOf(group.id), watched, false)
        }
        refreshPartners()
        refreshGroupStandings()
        pagesChanged()
        return done
    }

    /**
     * Where a play from group [origin]'s card starts: the group's own resume point on [item], or
     * the start (0), never the user's solo resume point. Null for any other origin, or without the
     * Companion's `groupresume` (Jellyfin's resume point then, as before).
     */
    fun groupStartMs(origin: dev.raven.core.partners.PlayOrigin?, item: dev.raven.core.model.MediaItem): Long? {
        val card = origin as? dev.raven.core.partners.PlayOrigin.GroupCard ?: return null
        if (companion.value?.features?.contains(dev.raven.core.partners.WatchPartners.RESUME_FEATURE) != true) return null
        val group = partnersState.value?.group(card.groupId) ?: return null
        return group.resume[item.id]?.positionMs ?: 0L
    }

    /**
     * Who one playback is watched with, for the player's "With…" chip ([dev.raven.core.partners.WatchCompany]):
     * from the groups, standings and this device's Live Group Session already loaded, nothing polled. What's
     * played to the end in the same room is counted for those there (`watchedWithGroup`), and the
     * standings reload after.
     */
    fun watchCompany(scope: kotlinx.coroutines.CoroutineScope): dev.raven.core.partners.WatchCompany =
        dev.raven.core.partners.WatchCompany(
            scope, partners, groupStandings, groupSessions.current,
            selfName = { accountState.value?.name },
            onLists = kotlinx.coroutines.flow.combine(playlists.sittingsNow, watchlists.lists) { now, lists ->
                now.mapNotNull { (item, run) -> lists.firstOrNull { it.id == dev.raven.core.playlists.PlaylistRuns.listOf(run) }?.let { item to it.name } }.toMap()
            },
            chosen = { title -> watchPartners.chosenOn(plugins.host, title) },
            onChosen = { title, with -> watchPartners.choose(plugins.host, title, with) },
            room = { title -> watchPartners.roomOn(plugins.host, title) },
            onRoom = { title, room -> watchPartners.setRoom(plugins.host, title, room) },
            record = { group, items, present ->
                networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch groups")) {
                    runCatching { server.watchedWithGroup(group, items, present) }
                    refreshGroupStandings(1_000)
                }
            },
            originOf = { item -> watchPartners.takeOrigin(plugins.host, item) },
            onPlaying = { title, origin -> watchPartners.nowPlaying(plugins.host, title, origin) },
            // What a playback counted for, in those groups' records (older servers keep none: nothing to write).
            mark = { groups, items ->
                if (companion.value?.features?.contains("groupwatch") == true) networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch groups")) {
                    runCatching { server.markForGroups(groups, items) }
                    refreshGroupStandings(1_000)
                    pagesChanged()
                }
            },
            ask = { if (companion.value?.features?.contains("groupwatch") == true) asked(it) },
            // Watched for groups: the server puts the user's own state back when it stops (a group watch isn't theirs).
            forGroups = { item, groups, before ->
                networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch groups")) { runCatching { server.groupPlay(item, groups, before) } }
            },
            // Left part-way for a group: the group's own resume point; Home then shows it on the group's card, not in Continue Watching.
            resume = { group, item, at ->
                if (companion.value?.features?.contains(dev.raven.core.partners.WatchPartners.RESUME_FEATURE) == true) networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Watch groups")) {
                    runCatching { server.setGroupResume(group, item, at) }
                    refreshPartners()
                    pagesChanged()
                }
            },
            // The counts are made as the player closes: never on the player screen's own scope, which is cancelled then.
            writes = networkScope,
        )

    /**
     * "Start a Live Group Session" from the player's group panel: a Live Group Session of [group] on [item] from
     * [startMs] (where the player is), or the group's live one; the player already showing [item]
     * keeps pace with it (held there for the countdown). Returns an error message, if any.
     */
    suspend fun startWatchingNow(item: dev.raven.core.model.MediaItem, group: dev.raven.core.partners.WatchGroup?, startMs: Long = 0, gatherMinutes: Int = 0): String? = runCatching {
        val g = group ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("party_pick_group"))
        startWatchingNow(dev.raven.core.partners.TogetherChoice.WatchNow(item, g.id, g.others.map { it.id }, dev.raven.core.partners.WithChip.nameOf(g)), startMs, gatherMinutes)
    }.exceptionOrNull()?.let { it.said() ?: words("session_start_failed").string() }

    /** "Add them to the group too?": the usual watch-group invite of [userIds] into [group] (each reads "sent"). */
    suspend fun inviteToGroup(group: dev.raven.core.partners.WatchGroup, userIds: List<String>): String? {
        val r = runCatching { userIds.forEach { server.askPartner(it, null, group.seriesId, group.seriesName, group.id, titles = group.allTitles.distinctBy { it.id }) } }
        refreshPartners()
        return r.exceptionOrNull()?.let { it.said() ?: words("invites_send_failed").string() }
    }

    /** Comics read from the server, kept on the device (see [dev.raven.android.comics.ComicLibrary]). */
    /** Comic catalogs (OPDS, CLU) the server's admin set up in the Companion plugin, reached through the server. */
    val catalogs by lazy { dev.raven.android.comics.CatalogStore(server, platform.stores.plugins, platform.downloadEngine()) }
    val comics by lazy { dev.raven.android.comics.ComicLibrary(server, platform.cacheDir, platform.downloadEngine(), pdf = platform.pdfPages(), pictures = platform.pictureReader(), now = ::nowMs) }

    /** Each show's own title-theme choices (`ttheme:<id>`). */
    val titleThemes by lazy { dev.raven.android.themes.TitleThemeChoices(displaySettings) { server.userId } }

    /** Theme videos behind details pages (asked only while they're on). */
    val themeVideos by lazy {
        // Where earlier builds kept the title clips the Companion made (retired): their space comes back.
        for (old in listOf("clips", "openings", "moments")) dev.raven.android.files.File("${platform.filesDir}/$old").let { dir -> dir.listFiles()?.forEach { it.delete() }; dir.delete() }
        dev.raven.android.themes.ThemeVideoFinder(server)
    }

    /** Theme music behind details pages (each app's details screens ask for it; players stop it). */
    val themeMusic: dev.raven.android.playback.ThemeMusic by lazy { platform.themeMusic(server) }
    /** Text-to-speech for screenplay table reads (null where the device has none), started on first use. */
    val speech: dev.raven.android.writing.Speech? by lazy { platform.speech() }

    /** Per-show audio and subtitle languages, for the signed-in user. */
    val trackMemory by lazy { displaySettings.trackMemory { server.userId } }

    private val accountState = MutableStateFlow<AccountInfo?>(null)

    /** The signed-in account (null until known, or offline); admin tools show only for admins. */
    val account: StateFlow<AccountInfo?> = accountState

    /** Re-reads the account, after sign-in or when the server comes back. A failed ask keeps what was known (leaving the account clears it). */
    suspend fun refreshAccount() {
        runCatching { server.account() }.onSuccess { accountState.value = it }
    }

    /**
     * Settings opened: the account and the Companion are asked for again where they aren't known
     * (one failed request at the start would otherwise hide the admin and Companion pages until
     * the app was closed). Nothing is asked when both are known.
     */
    suspend fun askWhatIsUnknown() {
        if (server.currentAccountKey == null) return
        if (accountState.value == null) refreshAccount()
        if (companionCheckedAt == 0L) refreshCompanion()
    }

    /**
     * Whether Manage (details, locks, IDs, Identify, refresh, images) shows on a title: admins
     * always; metadata editors (Companion feature `metadata`) when the title's library is in their
     * scope (the server says, kept briefly); nobody else, with nothing asked.
     */
    suspend fun canManageMetadata(itemId: String): Boolean {
        val a = accountState.value ?: return false
        if (a.isAdmin) return true
        if (!a.metadataEditor.isEditor) return false
        return runCatching { server.canEditMetadata(itemId) }.getOrDefault(false)
    }

    /** Bulk editing on a library's list: admins, or metadata editors whose scope covers [libraryId]. */
    fun canBulkEditMetadata(libraryId: String?): Boolean = accountState.value?.canEditMetadataIn(libraryId) == true

    /** Admins' Users switch and the log of edits ("Metadata edits"): only with the Companion's metadata editors. */
    fun offersMetadataEditors(): Boolean =
        accountState.value?.isAdmin == true && companionOffers(dev.raven.core.admin.MetadataEditors.FEATURE)

    private val companionUpdatesState = MutableStateFlow<dev.raven.core.companion.CompanionUpdates?>(null)

    /**
     * Where the Companion plugin's own updates stand, for admins (null for everyone else, or until
     * Settings asks): a newer version waiting for a server restart shows at the top of Settings.
     */
    val companionUpdates: StateFlow<dev.raven.core.companion.CompanionUpdates?> = companionUpdatesState

    private fun canSeeCompanionUpdates() = accountState.value?.isAdmin == true &&
        companionState.value?.features?.contains(dev.raven.core.companion.CompanionUpdates.FEATURE) == true

    /** Asks where the Companion's updates stand (admins; one request, when Settings opens). */
    suspend fun refreshCompanionUpdates() {
        if (!canSeeCompanionUpdates()) { companionUpdatesState.value = null; return }
        runCatching { server.companionUpdates() }.onSuccess { companionUpdatesState.value = it }
    }

    /** "Check for updates now": the Companion looks and installs a newer version at once. Returns an error, if any. */
    suspend fun checkCompanionUpdates(): String? {
        if (!canSeeCompanionUpdates()) return words("companion_update_admin_only").string()
        return runCatching { server.checkCompanionUpdates() }.fold({ companionUpdatesState.value = it; null }, { it.said() ?: words("companion_updates_not_checked").string() })
    }

    /** "Restart now": restarts the server to finish the Companion's update. Returns why it didn't, if it didn't. */
    suspend fun restartForCompanionUpdate(): String? =
        runCatching { server.restartForCompanionUpdate() }.fold(
            { companionUpdatesState.value = companionUpdatesState.value?.copy(restartNeeded = false, lastCheck = words("companion_restarting").string()); null },
            { e -> refreshCompanionUpdates(); e.said() ?: words("companion_not_restarted").string() },
        )

    /** New-episode notifications (phone). */
    val newEpisodes: dev.raven.android.notifications.NewEpisodeNotifier by lazy { platform.newEpisodes(server) }

    /**
     * Builds a playback report (this device, what Raven allows, and [session]'s item, server
     * decision and player events if given) as text.
     */
    /**
     * How smoothly the app's screens draw, by screen (the TV app feeds it from its window; the
     * player keeps its own, by what's open). Fed and read on the main thread.
     */
    val screenDrawing = dev.raven.core.playback.FrameStats(prefix = "On")

    /** The display's refresh rate now, for the playback report: set by an app that can read it (the TV app). */
    var displayNow: () -> dev.raven.core.playback.DisplayNow? = { null }

    suspend fun playbackReport(player: PlayerReport? = null, screens: List<String> = emptyList()): String =
        dev.raven.core.playback.PlaybackReport(
            app = clientName,
            version = version,
            createdAt = platform.timestamp(),
            caps = capabilities,
            settings = playbackSettings.current(),
            item = player?.item,
            plan = player?.plan,
            videoDecoder = player?.videoDecoder,
            audioDecoder = player?.audioDecoder,
            events = player?.events.orEmpty() + listOfNotNull(player?.item?.id?.let { trackNote(it) }?.takeIf { note -> player.events.none { note in it } }),
            error = player?.error?.string(),
            uiFrames = player?.uiFrames.orEmpty(),
            screenFrames = screens,
            display = runCatching { displayNow() }.getOrNull(),
            video = player?.video,
            forcedConversion = player?.forcedConversion == true,
            convertedParts = player?.convertedParts.orEmpty(),
        ).render { it.string() }

    // ---- Ways of watching: which audio and subtitles each title starts with ----

    private var languagesKept: Pair<Long, dev.raven.core.playback.AccountLanguages>? = null
    private val originalsKept = mutableMapOf<String, String?>()
    private val trackNotes = LinkedHashMap<String, String>()
    private val TRACK_ASK_MS = 3_000L

    /** The account's language settings on the server, asked at most every ten minutes. */
    suspend fun accountLanguages(): dev.raven.core.playback.AccountLanguages {
        languagesKept?.takeIf { nowMs() - it.first < 10 * 60_000L }?.let { return it.second }
        val answer = runCatching { server.accountLanguages() }.getOrNull() ?: return languagesKept?.second ?: dev.raven.core.playback.AccountLanguages()
        languagesKept = nowMs() to answer
        return answer
    }

    /** The original language of [item]'s show (an episode asks its show once per app run) or of the film itself. */
    suspend fun originalLanguage(item: MediaItem): String? {
        item.originalLanguage?.let { return it }
        val show = item.seriesId ?: return null
        if (show in originalsKept) return originalsKept[show]
        val language = runCatching { server.getItem(show).originalLanguage }.getOrNull()
        originalsKept[show] = language
        return language
    }

    /**
     * The audio and subtitles [item] starts with from [source], by the order of choice (core
     * `TrackChooser`): the show's way of watching or picks, the starting way (own history from
     * five shows of the language, else the household's), the file's tags where its tracks agree,
     * then the server's picks. [facts] and [original] are given for a download (what it kept);
     * otherwise asked for. The decision is noted for the playback log. [usingFile]: the title is
     * being played or worked on, so the server may read its file; a page only looked at never wakes the disk.
     */
    suspend fun decideTracks(
        item: MediaItem, source: dev.raven.core.model.MediaSource,
        facts: dev.raven.core.playback.TrackFacts? = null, original: String? = null, offline: Boolean = false, usingFile: Boolean = false,
    ): dev.raven.core.playback.TrackSetup {
        val key = dev.raven.core.playback.TrackSelection.memoryKey(item)
        val choice = runCatching { trackMemory.get(key) }.getOrNull()
        // Each server ask waits a few seconds at most (a download may be playing with no network).
        suspend fun <T> soon(block: suspend () -> T): T? = if (offline) null else kotlinx.coroutines.withTimeoutOrNull(TRACK_ASK_MS) { block() }
        // Another version of the title (another file) has its own tracks, so its own readings.
        val readingsId = source.id?.takeIf { it.replace("-", "").lowercase() != item.id.replace("-", "").lowercase() } ?: item.id
        // Asked together: a play waits for all three.
        val (askedLanguage, readings, languages) = kotlinx.coroutines.coroutineScope {
            val spoken = async { original ?: soon { originalLanguage(item) } }
            val read = async { facts ?: soon { runCatching { server.trackFacts(readingsId, read = usingFile) }.getOrNull() } }
            val account = async { soon { accountLanguages() } ?: languagesKept?.second ?: dev.raven.core.playback.AccountLanguages() }
            Triple(spoken.await(), read.await(), account.await())
        }
        // Unknown to Jellyfin: the language of the audio the file marks default, where it has several (encoders mark the original so).
        val originalLanguage = askedLanguage ?: dev.raven.core.playback.TrackKinds.originalFromDefault(source)
        val inputs = dev.raven.core.playback.TrackInputs(
            source = source,
            choice = choice,
            facts = readings,
            originalLanguage = originalLanguage,
            describedAudio = prefersDescribedAudio(),
            languages = languages,
        )
        val decision = dev.raven.core.playback.TrackSelection.decide(inputs)
        val kinds = dev.raven.core.playback.TrackKinds.subtitles(source, readings, originalLanguage)
        noteTracks(item.id, decision.describe(source, kinds) + (if (readings == null) " (no subtitle readings from the Companion)" else "") +
            (originalLanguage?.let { "; original language $it" } ?: "; original language unknown"))
        return dev.raven.core.playback.TrackSetup(
            source = source,
            audioIndex = decision.audioIndex,
            subtitleIndex = decision.subtitleIndex,
            labels = dev.raven.core.playback.TrackLabels(
                kinds, originalLanguage,
                // With the Companion, a kind it hasn't read yet is a guess from the name, and says so (read when it's played, or overnight).
                markUnread = !offline && companionOffers("tracks"),
            ),
            ways = dev.raven.core.playback.WayOfWatching.offered(source, originalLanguage, languages),
            way = decision.way ?: choice?.way,
            wayIsOwn = choice?.way != null,
            originalLanguage = originalLanguage,
            ownLanguage = languages.own,
            decision = decision,
        )
    }

    /** What the player asks for first, asked as Play is pressed. */
    val playAhead = dev.raven.android.playback.PlayAhead(
        server, scope = { playAheadScope },
        decide = { item, source -> decideTracks(item, source, usingFile = true) },
        quality = { qualityDecision() },
    )
    private val playAheadScope by lazy { kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate + dev.raven.core.diagnostics.QueryOrigin("Player")) }

    /** [decideTracks] and [rememberPick] for the players. */
    val trackDecider: dev.raven.core.playback.TrackDecider = object : dev.raven.core.playback.TrackDecider {
        override suspend fun decide(item: MediaItem, source: dev.raven.core.model.MediaSource, facts: dev.raven.core.playback.TrackFacts?, originalLanguage: String?) =
            (if (facts == null && originalLanguage == null) playAhead.tracks(item, source) else null) ?: decideTracks(item, source, facts, originalLanguage, usingFile = true)

        override suspend fun picked(item: MediaItem, setup: dev.raven.core.playback.TrackSetup, kind: dev.raven.core.model.StreamKind, index: Int, audioIndex: Int?, subtitleIndex: Int) =
            rememberPick(item, setup, kind, index, audioIndex, subtitleIndex)

        override suspend fun subtitleLook(item: MediaItem) = subtitleLookFor(item)

        override suspend fun setSubtitleLook(item: MediaItem, look: dev.raven.core.playback.SubtitleLook?) = rememberSubtitleLook(item, look)

        override suspend fun showLook(item: MediaItem) = showLookFor(item)

        override suspend fun subtitleAccent(item: MediaItem) = subtitleAccentFor(item)

        override suspend fun setSubtitleAccent(item: MediaItem, argb: Long?) = rememberSubtitleAccent(item, argb)

        override suspend fun lookFromHousehold(item: MediaItem) = subtitleLookIsHouseholds(item)
    }

    /** Each show's artwork accent (ARGB) as the apps read it from its artwork (details page, player), for its smart subtitle look. */
    private val showAccents = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Int>>(emptyMap())

    /** The apps note a show's artwork accent when they have it, for [showLookFor]. */
    fun noteShowAccent(item: MediaItem, argb: Int) {
        val key = dev.raven.core.playback.TrackSelection.memoryKey(item)
        showAccents.update { (it - key + (key to argb)).let { m -> if (m.size > 200) m - m.keys.first() else m } }
    }

    /**
     * [item]'s show's own look for smart subtitles: its genres' typeface, and the colour this person
     * picked for it, else the household's (stage 4), else its artwork's accent (when the app has read it).
     */
    suspend fun showLookFor(item: MediaItem): dev.raven.core.playback.ShowLook {
        val key = dev.raven.core.playback.TrackSelection.memoryKey(item)
        val base = dev.raven.core.playback.ShowLook.of(item.genres, showAccents.value[key])
        val picked = subtitleAccentFor(item)
            ?: householdLookFor(item)?.accent?.let { dev.raven.core.playback.SmartSubtitles.hexColour(it, 0L) }?.takeIf { it != 0L }
        return picked?.let { dev.raven.core.playback.ShowLook.withAccent(base, it) } ?: base
    }

    /**
     * The subtitle look for [item]'s show: the one this person picked in the player, else the one the
     * household chose most (stage 4); null follows the device's.
     */
    suspend fun subtitleLookFor(item: MediaItem): dev.raven.core.playback.SubtitleLook? =
        ownChoice(item)?.subtitleLook ?: householdLookFor(item)?.look

    /** Whether [item]'s show's look is the household's (this person hasn't picked one, someone else has). */
    suspend fun subtitleLookIsHouseholds(item: MediaItem): Boolean =
        ownChoice(item)?.subtitleLook == null && householdLookFor(item)?.look != null

    /** The colour this person picked for [item]'s show's foreign lines and songs (ARGB), or null. */
    suspend fun subtitleAccentFor(item: MediaItem): Long? = ownChoice(item)?.subtitleAccent

    private suspend fun ownChoice(item: MediaItem) =
        runCatching { trackMemory.get(dev.raven.core.playback.TrackSelection.memoryKey(item)) }.getOrNull()

    /** Remembers the subtitle look picked in the player for [item]'s show (every episode; null follows the household's, then the device's). */
    suspend fun rememberSubtitleLook(item: MediaItem, look: dev.raven.core.playback.SubtitleLook?) {
        changeChoice(item) { it.copy(subtitleLook = look) }
    }

    /** Remembers the colour picked for [item]'s show ([argb]; null: the household's, else the artwork's). */
    suspend fun rememberSubtitleAccent(item: MediaItem, argb: Long?) {
        changeChoice(item) { it.copy(subtitleAccent = argb) }
    }

    private suspend fun changeChoice(item: MediaItem, change: (dev.raven.core.playback.LanguageChoice) -> dev.raven.core.playback.LanguageChoice) {
        val key = dev.raven.core.playback.TrackSelection.memoryKey(item)
        val before = runCatching { trackMemory.get(key) }.getOrNull() ?: dev.raven.core.playback.LanguageChoice(version = dev.raven.core.playback.TrackMemory.VERSION)
        trackMemory.set(key, change(before))
        sendMyLooks()
    }

    /** Each show's household look, asked at most every ten minutes per show. */
    private val householdLooks = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Pair<Long, dev.raven.core.playback.HouseholdLook?>>>(emptyMap())

    /** The household's look for [item]'s show (Companion), kept ten minutes; null without the Companion or when nobody picked one. */
    suspend fun householdLookFor(item: MediaItem): dev.raven.core.playback.HouseholdLook? {
        val key = dev.raven.core.playback.TrackSelection.memoryKey(item)
        householdLooks.value[key]?.takeIf { nowMs() - it.first < 10 * 60_000L }?.let { return it.second }
        val answer = kotlinx.coroutines.withTimeoutOrNull(3_000) { runCatching { server.householdLook(key) }.getOrNull() }?.takeIf { it.people > 0 }
        householdLooks.update { (it + (key to (nowMs() to answer))).let { m -> if (m.size > 200) m - m.keys.first() else m } }
        return answer
    }

    /** Sends this person's own looks and colours per show to the Companion, for the household's (counts only). */
    private fun sendMyLooks() {
        networkScope.launch {
            runCatching {
                server.setMyLooks(trackMemory.all().filterValues { it.subtitleLook != null || it.subtitleAccent != null }
                    .mapValues { it.value.subtitleLook to it.value.subtitleAccent })
            }
        }
    }

    /** The last track decision per title, for its playback log. */
    fun noteTracks(itemId: String, line: String) {
        trackNotes.remove(itemId)
        trackNotes[itemId] = line
        while (trackNotes.size > 20) trackNotes.remove(trackNotes.keys.first())
    }

    fun trackNote(itemId: String): String? = trackNotes[itemId]

    /** The audio and subtitles [item] will start with, with its file ([source] when it's at hand), for a details page or download dialog; [usingFile] for a player or the track maker (see [decideTracks]). */
    suspend fun trackSetup(item: MediaItem, usingFile: Boolean = false, source: dev.raven.core.model.MediaSource? = null): dev.raven.core.playback.TrackSetup =
        decideTracks(item, source ?: server.mediaSource(item.id), usingFile = usingFile)

    /** The user picked a track for [item] before playing: remembered for its show (or itself), as in the player. */
    suspend fun pickTrack(item: MediaItem, setup: dev.raven.core.playback.TrackSetup, kind: dev.raven.core.model.StreamKind, index: Int): dev.raven.core.playback.TrackSetup {
        val audio = if (kind == dev.raven.core.model.StreamKind.AUDIO) index else setup.audioIndex
        val subtitle = if (kind == dev.raven.core.model.StreamKind.SUBTITLE) index else setup.subtitleIndex
        rememberPick(item, setup, kind, index, audio, subtitle)
        val picked = if (kind == dev.raven.core.model.StreamKind.AUDIO) setup.copy(audioIndex = index) else setup.copy(subtitleIndex = index)
        val now = runCatching { trackMemory.get(dev.raven.core.playback.TrackSelection.memoryKey(item)) }.getOrNull()
        return picked.copy(way = now?.way ?: picked.way, wayIsOwn = now?.way != null)
    }

    /**
     * Remembers a track picked in the player or on a details page: that kind of track for the
     * show (or title), and, where the show offers ways of watching, the way the picks now say
     * (a switch between two tracks of the same kind keeps the way). The person's pick always wins.
     * [setup] holds the tracks as they were until the pick, [audioIndex] and [subtitleIndex] as they are after it.
     */
    suspend fun rememberPick(
        item: MediaItem, setup: dev.raven.core.playback.TrackSetup, kind: dev.raven.core.model.StreamKind, index: Int,
        audioIndex: Int?, subtitleIndex: Int,
    ) {
        val streams = setup.source.streams
        val original = setup.originalLanguage
        fun known(i: Int): dev.raven.core.playback.KnownSubtitle? = setup.labels?.kinds?.get(i)
            ?: streams.firstOrNull { it.kind == dev.raven.core.model.StreamKind.SUBTITLE && it.index == i }
                ?.let { dev.raven.core.playback.TrackKinds.subtitle(it, null, 0, original) }
        val key = dev.raven.core.playback.TrackSelection.memoryKey(item)
        var choice = dev.raven.core.playback.TrackMemory.remember(
            kind, streams, index, trackMemory.get(key),
            shortBefore = known(setup.subtitleIndex)?.kind?.partial == true, shortNow = known(subtitleIndex)?.kind?.partial == true,
        )
        if (setup.ways.isNotEmpty()) {
            val audio = streams.firstOrNull { it.kind == dev.raven.core.model.StreamKind.AUDIO && it.index == audioIndex }
            val way = dev.raven.core.playback.WayOfWatching.fromPicks(audio, known(subtitleIndex), original)
            choice = dev.raven.core.playback.TrackMemory.withWay(choice, way, original)
        }
        trackMemory.set(key, choice)
    }

    private var encodersKept: Pair<Long, dev.raven.core.playback.ServerEncoders?>? = null

    /**
     * How the server converts, asked at most once every ten minutes (an admin may change it), for
     * How it plays and the overview to say where a conversion runs; null when it can't be known.
     */
    suspend fun serverEncoders(): dev.raven.core.playback.ServerEncoders? {
        encodersKept?.takeIf { nowMs() - it.first < 10 * 60_000L }?.let { return it.second }
        val withCompanion = companionState.value?.features?.contains("encoders") == true
        val answer = runCatching { server.serverEncoders(withCompanion) }.getOrNull()
        encodersKept = nowMs() to answer
        return answer
    }

    /** How [itemId] would play on this device and why, before playing it (details page), with the tracks it would start with. */
    suspend fun checkPlayback(itemId: String, isAudio: Boolean = false, item: MediaItem? = null): dev.raven.core.playback.PlaybackDiagnosis {
        val tracks = item?.let { runCatching { trackSetup(it) }.getOrNull() }
        val plan = server.resolvePlayback(
            itemId = itemId, isAudio = isAudio, startMs = 0, forceTranscode = false,
            audioIndex = tracks?.audioIndex, subtitleIndex = tracks?.subtitleIndex, mediaSourceId = dev.raven.android.playback.VersionChoices[itemId],
        )
        val settings = playbackSettings.current()
        // The device's part (decoder, HDR, sound, refresh rate), for the file and tracks the server answered for.
        val prediction = runCatching {
            dev.raven.core.jellyfin.ProfileCheck.predict(capabilities, settings, plan.source, plan.audioIndex, plan.subtitleIndex, itemId, platform.displaySnapshot(), dvLayersOf(itemId), picturesFromCompanion(), serverEncoders())
        }.getOrNull()
        return dev.raven.core.playback.PlaybackDoctor.diagnose(plan, capabilities, settings).copy(plan = plan, prediction = prediction)
    }

    /**
     * How every film and episode the user can see (in [libraryId], or all) would play on this device,
     * worked out here from each file's details: Settings → Library playback overview.
     */
    suspend fun playbackOverview(libraryId: String?, libraryName: String, onProgress: (Int, Int) -> Unit = { _, _ -> }, letter: String? = null): dev.raven.core.playback.PlaybackOverview {
        val settings = playbackSettings.current()
        val display = platform.displaySnapshot()
        val pictures = picturesFromCompanion()
        val encoders = serverEncoders()
        val sources = server.playbackSources(libraryId, onProgress, letter)
        val entries = dev.raven.core.playback.PlaybackOverview.build(sources) { item, source ->
            dev.raven.core.jellyfin.ProfileCheck.predict(capabilities, settings, source, itemId = item.id, display = display, dvLayers = dvLayersOf(item.id), picturesFromCompanion = pictures, encoders = encoders)
        }
        val overview = dev.raven.core.playback.PlaybackOverview(
            entries = entries,
            app = "$clientName $version",
            device = "${capabilities.model} (${platform.identity.deviceName})",
            createdAt = platform.timestamp(),
            settings = dev.raven.core.playback.PlaybackOverview.settingsSummary(settings),
            library = libraryName,
        )
        lastOverview = libraryId to overview
        lastOverviewLetter = letter
        shareWithAdmin()
        return overview
    }

    /** Saves the overview in the server's logs (Dashboard → Logs), for the admin; returns the file name. */
    suspend fun sendPlaybackOverview(overview: dev.raven.core.playback.PlaybackOverview): Result<String> =
        runCatching { server.sendClientLog(overview.report(testPlays.value.values) { it.string() }) }

    /** The last overview read (library id → overview), so coming back from a test play doesn't read the library again. */
    var lastOverview: Pair<String?, dev.raven.core.playback.PlaybackOverview>? = null

    /** The letter [lastOverview] was read for (null: every title). */
    var lastOverviewLetter: String? = null

    private val _testPlays = kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.raven.core.playback.TestPlayResult>>(emptyMap())
    private var testPlaysAccount: String? = null

    /**
     * Test plays from the playback overview (by item id): what really happened when each title
     * played for a short while here. Kept per account on this device and in its overview reports.
     */
    val testPlays: kotlinx.coroutines.flow.StateFlow<Map<String, dev.raven.core.playback.TestPlayResult>> = _testPlays

    private val testPlaySerializer = kotlinx.serialization.builtins.MapSerializer(String.serializer(), dev.raven.core.playback.TestPlayResult.serializer())

    /** Reads this account's saved test plays (once per account). */
    suspend fun loadTestPlays() {
        val account = server.currentAccountKey ?: return
        if (testPlaysAccount == account) return
        testPlaysAccount = account
        _testPlays.value = runCatching { dataCache.read(account, "testplays", testPlaySerializer) }.getOrNull().orEmpty()
    }

    /** Keeps a test play's result (replacing an earlier one of the same title). */
    suspend fun saveTestPlay(result: dev.raven.core.playback.TestPlayResult) {
        loadTestPlays()
        _testPlays.value = _testPlays.value + (result.itemId to result)
        server.currentAccountKey?.let { runCatching { dataCache.write(it, "testplays", _testPlays.value, testPlaySerializer) } }
        shareWithAdmin()
    }

    private var shareJob: kotlinx.coroutines.Job? = null

    /**
     * The sound output, or on a computer (which knows none) the receiver, soundbar or TV it reads
     * over HDMI ([dev.raven.core.playback.EdidFacts.asOutput]): what the household summary, offers
     * and the model picker go by.
     */
    fun soundOutputOrHdmi(report: dev.raven.core.playback.EdidFacts? = runCatching { platform.hdmiReport() }.getOrNull()): dev.raven.core.playback.SoundOutput? =
        platform.soundOutput() ?: report?.asOutput()

    /**
     * What the Checkup (core `setup/Checkup`) goes by here: the checks' kept results, the sound
     * output, the HDMI device's report (noted, so a check run before it changed says so), and the
     * Companion's TV & receiver clips (asked only on the TV, which runs that check).
     */
    suspend fun checkupFacts(tv: Boolean, askClips: Boolean = tv, note: Boolean = true): dev.raven.core.setup.CheckupFacts {
        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { platform.hdmiReport() }.getOrNull() }
        if (note) {
            noteHdmi(report)
            noteVersions()
            noteCheckupAsk()
            // How it's wired, kept for next time: never waited for (a receiver that's off takes seconds to not answer).
            if (tv) networkScope.launch { runCatching { detectWiring(report) } }
        }
        val clips = if (!askClips) null else runCatching {
            server.checkClips().filter { it.isPicture || it.isDecode || it.isLook || it.kind.equals("Sound", ignoreCase = true) }
        }.getOrNull()
        // What the library holds to time here, asked with the clips (the Checkup's own pages only).
        if (askClips && note) noteLibraryFormats()
        return dev.raven.core.setup.CheckupFacts(
            tv = tv,
            settings = playbackSettings.current(),
            model = capabilities.model,
            output = soundOutputOrHdmi(report),
            report = report,
            clips = clips,
            timeable = dev.raven.core.playback.SoundTiming.toCheck(capabilities),
            companion = companion.value != null,
            system = platform.systemBuild(),
            caps = capabilities,
        )
    }

    /**
     * Reads what the library holds that the device check times on its own files here (the Companion's
     * format index, [dev.raven.core.playback.PlaybackTest.libraryFormats]) and keeps it
     * ([dev.raven.core.playback.PlaybackSettings.libraryFormats]) when it changed: a format with
     * nothing timed here becomes a new part of the playback test. Nothing without the Companion.
     */
    suspend fun noteLibraryFormats(files: List<dev.raven.core.playback.HeaviestFile>? = null) {
        val settings = playbackSettings.current()
        val read = files ?: kotlinx.coroutines.withTimeoutOrNull(8_000) {
            runCatching { server.heaviestFiles(dev.raven.core.playback.PlaybackTest.sampleCodecs(capabilities, settings)) }.getOrNull()
        } ?: return
        val found = dev.raven.core.playback.PlaybackTest.libraryFormats(capabilities, read)
        if (found != settings.libraryFormats) playbackSettings.update { it.copy(libraryFormats = found) }
    }

    /**
     * Works out how this box is wired to the TV and receiver ([dev.raven.core.playback.WiringDetect]):
     * the networked receiver's input (asked over the home network only), the HDMI report, Android's
     * name for the HDMI device. Notes it when it changed; the last found when nothing says now.
     */
    suspend fun detectWiring(report: dev.raven.core.playback.EdidFacts? = null): dev.raven.core.playback.WiringFound? {
        val s = playbackSettings.current()
        val r = report ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { platform.hdmiReport() }.getOrNull() }
        val output = runCatching { platform.soundOutput() }.getOrNull()
        val input = s.receiver?.let { link -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { receivers.input(link) }.getOrNull() } }
        val known = s.receiver != null || output?.let { it.key in s.receiverModels || it.key in s.receiverBrands } == true
        val found = dev.raven.core.playback.WiringDetect.detect(r, output, input, known, capabilities.model)
            ?: return s.wiringFound?.takeUnless { it.source == dev.raven.core.playback.WiringSource.HDMI && output?.name.equals(capabilities.model, ignoreCase = true) }
                .also { if (it == null && s.wiringFound != null) playbackSettings.update { p -> p.copy(wiringFound = null) } }
        if (found != s.wiringFound) playbackSettings.update { it.copy(wiringFound = found) }
        return found
    }

    /** Notes the HDMI device just read ([dev.raven.core.setup.Checkup.noteHdmi]); nothing when it's the same one. */
    suspend fun noteHdmi(report: dev.raven.core.playback.EdidFacts?) {
        // The HDMI report where it can be read, else what Android sees of the TV and receiver.
        val id = report?.let(dev.raven.core.setup.Checkup::identity)
            ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { platform.hdmiStandIn() }.getOrNull() }
            ?: return
        // With the report, what it lists for HDR is kept too (ToneMapping goes by it).
        val note = { s: dev.raven.core.playback.PlaybackSettings ->
            if (report != null) dev.raven.core.setup.Checkup.noteHdmi(s, report, nowMs()) else dev.raven.core.setup.Checkup.noteHdmi(s, id, nowMs())
        }
        val before = playbackSettings.current()
        if (note(before) == before) return
        playbackSettings.update(note)
        // A new TV or receiver: the admin's Household devices page hears which checks it makes due.
        if (playbackSettings.current().hdmi?.sinceMs != before.hdmi?.sinceMs) shareWithAdmin()
    }

    /**
     * Notes this device's system build and the networked receiver's firmware (asked over the home
     * network, never the server), so checks run before an update say so.
     */
    suspend fun noteVersions() {
        val system = runCatching { platform.systemBuild() }.getOrNull()
        val link = playbackSettings.current().receiver
        val firmware = link?.let { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { receivers.firmware(it) }.getOrNull() } }
        val before = playbackSettings.current()
        var after = dev.raven.core.setup.Checkup.noteVersion(before, dev.raven.core.setup.Checkup.VERSION_SYSTEM, system, "", nowMs())
        if (link != null) after = dev.raven.core.setup.Checkup.noteVersion(after, dev.raven.core.setup.Checkup.VERSION_RECEIVER, firmware, link.name.ifBlank { link.brand.label }, nowMs())
        if (after.versions == before.versions) return
        playbackSettings.update { it.copy(versions = after.versions) }
        // An update: the admin's Household devices page hears which checks it makes due.
        if (after.versions.values.any { v -> before.versions.values.none { it.version == v.version && it.label == v.label } && v.sinceMs > 0 }) shareWithAdmin()
    }

    /** Whether an admin asked this device for a checkup since last time (Companion `devices`): its checks come due. */
    suspend fun noteCheckupAsk() {
        if (companionState.value?.features?.contains("devices") != true) return
        val at = runCatching { server.checkupAsked() }.getOrNull() ?: return
        val before = playbackSettings.current()
        if (dev.raven.core.setup.Checkup.noteAsked(before, at) == before) return
        playbackSettings.update { dev.raven.core.setup.Checkup.noteAsked(it, at) }
    }

    /** The user said the TV or receiver was updated: its timing checks come due (Checkup). */
    suspend fun saidUpdated() {
        playbackSettings.update { dev.raven.core.setup.Checkup.saidUpdated(it, nowMs()) }
        shareWithAdmin()
    }

    private val _checkupNudge = kotlinx.coroutines.flow.MutableStateFlow(false)

    /**
     * The TV's Checkup has a reason to run something that the user hasn't seen yet: a quiet mark on
     * the menu's Settings stop until the Checkup is opened ([checkupSeen]). Never a pop-up.
     */
    val checkupNudge: StateFlow<Boolean> = _checkupNudge

    /** Works the mark out again from what's kept here (no server question); TV only. */
    suspend fun refreshCheckupNudge() {
        if (deviceKind != dev.raven.core.pages.DeviceKind.TV) return
        val items = dev.raven.core.setup.Checkup.items(checkupFacts(tv = true, askClips = false, note = false))
        val keys = dev.raven.core.setup.Checkup.reasonKeys(items) + dev.raven.core.setup.Checkup.formatKeys(capabilities, playbackSettings.current())
        _checkupNudge.value = (keys - playbackSettings.checkupSeen()).isNotEmpty()
    }

    /** The Checkup was opened: what it says now has been seen. */
    suspend fun checkupSeen(items: List<dev.raven.core.setup.CheckupItem>) {
        playbackSettings.markCheckupSeen(dev.raven.core.setup.Checkup.reasonKeys(items) + dev.raven.core.setup.Checkup.formatKeys(capabilities, playbackSettings.current()))
        _checkupNudge.value = false
    }

    /** A check opened ([dev.raven.core.setup.CheckupPart.id]): Picture & Sound kept as they are, for the Checkup's Undo. */
    suspend fun beforeCheck(part: String) = playbackSettings.beforeCheck(part, nowMs())

    /**
     * Fixes to offer here ([dev.raven.core.playback.ReceiverFixes]): what the account's other devices
     * at home on the receiver named [receiver] chose for their sound (none without the Companion), then the
     * HDMI device's own lip-sync report and speakers.
     */
    suspend fun receiverOffers(receiver: String): List<dev.raven.core.playback.ReceiverOffer> {
        val own = playbackSettings.current()
        // The HDMI device's own lip-sync report (where the box lets Raven read it), needing no server.
        val report = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { platform.hdmiReport() }.getOrNull() }
        val output = soundOutputOrHdmi(report)
        // Kept for the sound output, or (a computer, where none is known) for the display it read.
        val reported = when {
            output != null -> dev.raven.core.playback.ReceiverFixes.reportedOffer(
                own, dev.raven.core.playback.AvSync.deviceKey(output.key, tunneled = false), dev.raven.core.playback.AvSync.deviceLabel(output.label, tunneled = false), report,
            )
            report != null && report.name.isNotBlank() -> dev.raven.core.playback.ReceiverFixes.reportedOffer(own, dev.raven.core.playback.AvSync.displayKey(report.name), dev.raven.core.words.Words.plain(report.name), report)
            else -> null
        }
        // The speakers the receiver lists, for an output whose speakers were never set.
        val speakers = dev.raven.core.playback.ReceiverFixes.speakerOffer(own, output, report)
        if (receiver.isBlank() || companionState.value?.features?.contains("devices") != true) return listOfNotNull(reported, speakers)
        val others = runCatching { server.receiverChoices(receiver) }.getOrDefault(emptyList())
        return dev.raven.core.playback.ReceiverFixes.offers(own, receiver, others) + listOfNotNull(reported, speakers)
    }

    /**
     * Sends this device's playback summary (its last overview, test plays and TV check) for the
     * server's admin, a few seconds after the latest change, when the server has the Companion
     * plugin and this device hasn't switched it off ([dev.raven.core.playback.PlaybackSettings.shareWithAdmin]).
     */
    fun shareWithAdmin() {
        shareJob?.cancel()
        shareJob = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Household devices")) {
            kotlinx.coroutines.delay(3_000)
            val settings = playbackSettings.current()
            if (!settings.shareWithAdmin) return@launch
            if (companionState.value?.features?.contains("devices") != true) return@launch
            loadTestPlays()
            val reported = runCatching { platform.hdmiReport() }.getOrNull()
            val summary = dev.raven.core.playback.DeviceSummary.build(
                deviceName = platform.identity.deviceName, model = capabilities.model, app = "$clientName $version", atMs = nowMs(),
                caps = capabilities, settings = settings, overview = lastOverview?.second, tests = testPlays.value.values,
                output = soundOutputOrHdmi(reported),
                display = runCatching { platform.displaySnapshot() }.getOrNull(),
                reported = reported,
                checkup = runCatching {
                    dev.raven.core.setup.Checkup.summaryLines(dev.raven.core.setup.Checkup.items(checkupFacts(tv = deviceKind == dev.raven.core.pages.DeviceKind.TV, askClips = false, note = false)))
                }.getOrDefault(emptyList()),
            )
            runCatching { server.sendDeviceSummary(summary) }
        }
    }

    /** Forgets every test play. */
    suspend fun clearTestPlays() {
        _testPlays.value = emptyMap()
        server.currentAccountKey?.let { runCatching { dataCache.write(it, "testplays", _testPlays.value, testPlaySerializer) } }
    }

    /** The Companion hands out DVD/DVB picture subtitles, which this device then draws itself (never burned in). */
    fun picturesFromCompanion(): Boolean = companion.value?.features?.contains("picturesubs") == true

    /** How [itemId] would play here, worked out on the device alone (no call to the server's playback decision). */
    suspend fun predictPlayback(itemId: String, source: dev.raven.core.model.MediaSource, audioIndex: Int? = null, subtitleIndex: Int? = null): dev.raven.core.playback.PlaybackPrediction =
        dev.raven.core.jellyfin.ProfileCheck.predict(capabilities, playbackSettings.current(), source, audioIndex, subtitleIndex, itemId, platform.displaySnapshot(), dvLayersOf(itemId), picturesFromCompanion(), serverEncoders())

    /** Applies a fix found by [checkPlayback] (settings and versions; tracks are chosen in the player). */
    suspend fun applyPlaybackFix(itemId: String, fix: dev.raven.core.playback.PlaybackFix) {
        when (fix) {
            is dev.raven.core.playback.PlaybackFix.Change -> playbackSettings.updateBy(dev.raven.core.playback.SetBySource.FIXER, fix.change::apply)
            is dev.raven.core.playback.PlaybackFix.UseVersion -> dev.raven.android.playback.VersionChoices.set(itemId, fix.versionId)
            else -> Unit
        }
    }


    /**
     * Times typical requests from this device to the server (see [MediaServer.speedCheck]),
     * reporting each step as it finishes, and returns the whole report.
     */
    /** The last Library images overview, kept while the app runs (admins; Companion feature `imagesurvey`). */
    var lastImageOverview: Pair<dev.raven.core.admin.ImageOverviewAsk, dev.raven.core.admin.ImageOverview>? = null
        private set

    /** The overview's "Fix these" run, read by Manage (opened with its route's `run`): kept here, too long for a route. */
    var imageFixRun: List<dev.raven.core.admin.FixStep> = emptyList()

    /** The Library images overview for [ask] (kept as [lastImageOverview]). */
    suspend fun imageOverview(ask: dev.raven.core.admin.ImageOverviewAsk): dev.raven.core.admin.ImageOverview =
        server.imageOverview(ask).also { lastImageOverview = ask to it }

    /** The Coming up page: what airs in the next weeks and what the user's watch groups have planned. */
    suspend fun comingUp(from: Long = playlists.today(), days: Int = dev.raven.core.comingup.ComingUp.DAYS): dev.raven.core.comingup.ComingUpPage = kotlinx.coroutines.coroutineScope {
        val upcoming = async { server.comingUp(days, from) }
        val schedules = async { runCatching { playlists.comingRound(from, days) }.getOrDefault(emptyList()) }
        val groups = partners.value?.whole.orEmpty()
        // Through the usual lists, so a title locked on this device is never named here.
        val ids = groups.flatMap { g -> g.titles.map { it.id } }.distinct()
        val titles = (if (ids.isEmpty()) emptyList() else runCatching { server.cardsFor(ids) }.getOrDefault(emptyList())).associateBy { it.id }
        dev.raven.core.comingup.ComingUpPage(upcoming.await(), dev.raven.core.comingup.ComingUp.shownGroups(groups, titles.keys), titles, schedules.await())
    }

    private val comingWeekState = MutableStateFlow<dev.raven.core.comingup.ComingUpWeek?>(null)

    /** What the user has coming up in the next seven days (null until read): the TV menu's Coming up stop and the phone's calendar button. */
    val comingWeek: StateFlow<dev.raven.core.comingup.ComingUpWeek?> = comingWeekState
    private var comingWeekJob: kotlinx.coroutines.Job? = null
    private var comingWeekAt = 0L
    private var comingWeekGroups: Any? = null

    /** The week as last read, with the groups it may name (none with only locked titles). */
    private var comingWeekRead: Pair<dev.raven.core.comingup.ComingUpWeek, List<dev.raven.core.partners.WatchGroup>>? = null

    /** [comingWeek] from what was read, with the Live Group Sessions going on now. */
    private fun showComingWeek() {
        val (week, groups) = comingWeekRead ?: return
        val today = dev.raven.core.comingup.ComingUp.today(nowMs(), platform.utcOffsetMs())
        comingWeekState.value = week.copy(days = dev.raven.core.comingup.ComingUp.withLive(week.days, groupSessions.liveNow.value, groups, today))
    }

    /**
     * Reads [comingWeek] again in the background when it is older than [olderThanMs], from another day, or the
     * watch groups have changed since. Asked once Home shows (never awaited by it), and as the week is looked at.
     */
    fun refreshComingWeek(olderThanMs: Long = COMING_WEEK_MS) {
        val groups = partnersState.value?.whole
        val now = nowMs()
        fun day(ms: Long) = dev.raven.core.comingup.ComingUp.today(ms, platform.utcOffsetMs())
        val fresh = now - comingWeekAt < olderThanMs && day(comingWeekAt) == day(now) && groups == comingWeekGroups
        if (fresh || server.currentAccountKey == null) return
        comingWeekAt = now
        comingWeekGroups = groups
        comingWeekJob?.cancel()
        comingWeekJob = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Coming up")) {
            val days = dev.raven.core.comingup.ComingUp.ROW_DAYS
            try {
                val page = comingUp(day(now), days)
                comingWeekRead = dev.raven.core.comingup.ComingUpWeek(dev.raven.core.comingup.ComingUp.days(page.upcoming, page.groups, now, day(now), days = days, schedules = page.schedules, titles = page.titles)) to page.groups
                showComingWeek()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // What was read before stays; asked again the next time it's looked at.
                comingWeekAt = 0L
                if (comingWeekState.value == null) comingWeekState.value = dev.raven.core.comingup.ComingUpWeek(emptyList(), failed = true)
            }
        }
    }

    /** The last Server stats, kept while the app runs (admins; Companion feature `serverstats`). */
    var lastServerStats: Pair<dev.raven.core.stats.StatsPeriod, dev.raven.core.stats.ServerStats>? = null
        private set

    /** What the whole server watched in [period] (kept as [lastServerStats]). */
    suspend fun serverStats(period: dev.raven.core.stats.StatsPeriod): dev.raven.core.stats.ServerStats =
        server.serverStats(period.days).also { lastServerStats = period to it }

    /** The last Library use (Server stats' other part), kept while the app runs (admins; Companion feature `libraryuse`). */
    var lastLibraryUse: dev.raven.core.stats.LibraryUse? = null
        private set

    /** How much of the libraries gets watched (kept as [lastLibraryUse]). */
    suspend fun libraryUse(): dev.raven.core.stats.LibraryUse = server.libraryUse().also { lastLibraryUse = it }

    /** The last playback part of Server stats, kept while the app runs (admins; Companion feature `playbackstats`). */
    var lastPlaybackStats: Pair<dev.raven.core.stats.StatsPeriod, dev.raven.core.stats.PlaybackStats>? = null
        private set

    /** How plays in [period] were sent and why the server converted (kept as [lastPlaybackStats]). */
    suspend fun playbackStats(period: dev.raven.core.stats.StatsPeriod): dev.raven.core.stats.PlaybackStats =
        server.playbackStats(period.days).also { lastPlaybackStats = period to it }

    /** The last Free up space list, kept while the app runs (admins; Companion feature `space`). */
    var lastSpace: Pair<dev.raven.core.admin.SpaceAsk, dev.raven.core.admin.SpaceOverview>? = null
        private set

    /** Free up space for [ask] (kept as [lastSpace]). */
    suspend fun spaceOverview(ask: dev.raven.core.admin.SpaceAsk): dev.raven.core.admin.SpaceOverview =
        server.spaceOverview(ask).also { lastSpace = ask to it }

    /** Deletes [title] and its files for good ([dev.raven.core.admin.SpaceRefused] when the server won't), and the list without it. */
    suspend fun deleteForSpace(ask: dev.raven.core.admin.SpaceAsk, shown: dev.raven.core.admin.SpaceOverview, title: dev.raven.core.admin.SpaceTitle): dev.raven.core.admin.SpaceOverview {
        server.deleteForSpace(title.id, ask.age)
        return shown.without(title.id).also { lastSpace = ask to it }
    }

    /** The last library health check, kept while the app runs: (library id or null for all, findings). */
    /** The letter [lastHealth] was checked for (null: every title). */
    var lastHealthLetter: String? = null

    var lastHealth: Pair<String?, Map<dev.raven.core.diagnostics.HealthCheck, List<dev.raven.core.diagnostics.HealthFinding>>>? = null
        private set

    /**
     * Checks a library (null: all) for missing artwork, descriptions and matches, unmerged
     * copies, what this device always has to convert, and missing episodes.
     */
    suspend fun checkLibraryHealth(libraryId: String?, letter: String? = null): Map<dev.raven.core.diagnostics.HealthCheck, List<dev.raven.core.diagnostics.HealthFinding>> {
        // The plugin's timing check, when it's there (admins; the health check is for admins).
        val timing = runCatching { server.fileTimingIssues() }.getOrDefault(emptyList())
        val scan = server.healthScan(libraryId, letter)
        // What each file's subtitles hold (Companion), for the tracks checks.
        val facts = runCatching { server.trackFacts(scan.titles.flatMap { t -> t.tracks.map { it.first.id } }.distinct()) }.getOrDefault(emptyList()).associateBy { it.itemId }
        val found = dev.raven.core.diagnostics.LibraryHealth.findings(scan, capabilities, playbackSettings.current(), timing, facts, accountLanguages())
        lastHealth = libraryId to found
        lastHealthLetter = letter
        return found
    }

    // ---- Track fixes (Companion `trackfixes`, admins): tags fixed in files, tracks made beside them ----

    private fun filesOf(finding: dev.raven.core.diagnostics.HealthFinding) = (listOf(finding.item) + finding.related).associateBy { it.id }

    /** Fixes the tags of every file in [finding], one at a time, each refusal kept with its reason. */
    suspend fun fixTags(finding: dev.raven.core.diagnostics.HealthFinding): dev.raven.core.diagnostics.TrackFixOutcome {
        val files = filesOf(finding)
        val done = mutableListOf<dev.raven.core.diagnostics.TrackFix>()
        val refused = mutableListOf<Pair<dev.raven.core.words.Words, dev.raven.core.words.Words>>()
        for ((itemId, changes) in finding.tagFixes) {
            val label = files[itemId]?.let { dev.raven.core.diagnostics.HealthLabels.of(it) } ?: finding.label
            runCatching { server.fixTags(itemId, changes) }
                .onSuccess { done += it }
                .onFailure { refused += label to ((it as? dev.raven.core.words.WordsException)?.words ?: dev.raven.core.words.words("health_server_refused_change")) }
        }
        return dev.raven.core.diagnostics.TrackFixOutcome(done, refused)
    }

    /** Makes a forced track (signs, songs and lines in another language) beside every file in [finding], from the full track it names. */
    suspend fun makeSigns(finding: dev.raven.core.diagnostics.HealthFinding): dev.raven.core.diagnostics.TrackFixOutcome {
        val files = filesOf(finding)
        val done = mutableListOf<dev.raven.core.diagnostics.TrackFix>()
        val refused = mutableListOf<Pair<dev.raven.core.words.Words, dev.raven.core.words.Words>>()
        for ((itemId, source) in finding.signsFrom) {
            val label = files[itemId]?.let { dev.raven.core.diagnostics.HealthLabels.of(it) } ?: finding.label
            runCatching { server.makeTrack(itemId, dev.raven.core.diagnostics.TrackFixes.FORCED, source) }
                .onSuccess { done += it }
                .onFailure { refused += label to ((it as? dev.raven.core.words.WordsException)?.words ?: dev.raven.core.words.words("health_server_refused_track")) }
        }
        return dev.raven.core.diagnostics.TrackFixOutcome(done, refused)
    }

    /** Makes a forced track beside [item]'s video from its subtitle track [sourceIndex], for audio [audioIndex], less the preview's lines [leaveOut]. */
    suspend fun makeTrack(item: MediaItem, kind: String, sourceIndex: Int, previewId: String? = null, audioIndex: Int? = null, leaveOut: List<Int> = emptyList()): dev.raven.core.diagnostics.TrackFix =
        server.makeTrack(item.id, kind, sourceIndex, previewId, audioIndex, leaveOut)

    /**
     * Save as a track (admins): [item]'s plain text subtitle track [index] in the smart look as this
     * device draws it ([look], the device's subtitle style, the show's own look), written beside the
     * video as a styled subtitle file for other players. Listed under the changes, with Undo.
     */
    suspend fun saveStyledTrack(item: MediaItem, source: dev.raven.core.model.MediaSource, index: Int, look: dev.raven.core.playback.SubtitleLook): dev.raven.core.diagnostics.TrackFix {
        val text = server.subtitleText(item.id, source, index, "srt")
        val lines = runCatching { server.smartLines(item.id, index) }.getOrDefault(dev.raven.core.playback.SmartLines.NONE)
        val smart = if (look == dev.raven.core.playback.SubtitleLook.SMART_MINE) look else dev.raven.core.playback.SubtitleLook.SMART
        val script = dev.raven.core.playback.SmartSubtitles.toAss(
            dev.raven.core.playback.SmartSubtitles.parse(text), lines, playbackSettings.current().subtitleStyle, smart, showLookFor(item),
        )
        return server.saveStyledTrack(item.id, index, script)
    }

    /** The episodes of [item] (a show or a season) that have a file, for making tracks for them all. */
    suspend fun episodesOf(item: MediaItem): List<MediaItem> = when (item.kind) {
        dev.raven.core.model.ItemKind.SEASON -> server.episodes(item.seriesId ?: item.parentId ?: item.id, item.id)
        dev.raven.core.model.ItemKind.SERIES -> server.seasons(item.id).flatMap { server.episodes(item.id, it.id) }
        else -> listOf(item)
    }.filter { it.kind == dev.raven.core.model.ItemKind.EPISODE && !it.isMissing }

    /** The languages [episodes]' first one has full text subtitles in, to make a season's tracks from. */
    suspend fun batchLanguages(episodes: List<MediaItem>): List<String> {
        val first = episodes.firstOrNull() ?: return emptyList()
        val setup = runCatching { trackSetup(first) }.getOrNull() ?: return emptyList()
        return setup.labels?.kinds?.values.orEmpty()
            .filter { it.kind.dialogue && !it.made && !dev.raven.core.diagnostics.TrackFixes.isPgs(it.stream.codec) && it.stream.codec?.lowercase() !in setOf("dvdsub", "dvd_subtitle", "dvbsub", "dvb_subtitle") }
            .mapNotNull { it.stream.language?.let { l -> dev.raven.core.playback.Languages.normal(l) } }.distinct()
    }

    /** Starts making a [kind] track for each of [episodes] on the Companion, from its full text subtitles in [language] (admins). */
    suspend fun startTrackBatch(episodes: List<MediaItem>, kind: String, language: String?): dev.raven.core.diagnostics.TrackBatch =
        server.startTrackBatch(episodes.map { it.id }, kind, language)

    /** How the last batch of tracks is going. */
    suspend fun trackBatch(): dev.raven.core.diagnostics.TrackBatch? = server.trackBatch()

    /** The lines a track would have, for the admin to look over before it is written. */
    suspend fun previewTrack(item: MediaItem, kind: String, sourceIndex: Int, audioIndex: Int? = null): dev.raven.core.diagnostics.TrackPreview =
        server.previewTrack(item.id, kind, sourceIndex, audioIndex)

    /** The changes made to files, newest first, each with its title's name (episodes by number, never their names). */
    suspend fun trackFixes(): List<Pair<dev.raven.core.diagnostics.TrackFix, dev.raven.core.words.Words>> {
        // Made tracks needing attention first (however old), then the newest changes.
        val all = server.trackFixes()
        val fixes = (all.filter { it.flagged } + all.take(100)).distinctBy { it.id }
        val names = fixes.map { it.itemId }.distinct().associateWith { id -> runCatching { dev.raven.core.diagnostics.HealthLabels.of(server.getItem(id)) }.getOrNull() }
        return fixes.map { it to (names[it.itemId] ?: dev.raven.core.words.words("health_a_title")) }
    }

    /** Undoes a change made to a file: the tags put back, or the made track removed. */
    suspend fun undoTrackFix(id: String): dev.raven.core.diagnostics.TrackFix = server.undoTrackFix(id)

    /**
     * Removes a subtitle track Raven made ([choice], an undo of the change that made it; admins),
     * then gives [item]'s tracks again once the server's rescan no longer lists it (up to 20 s).
     */
    suspend fun removeMadeTrack(item: MediaItem, setup: dev.raven.core.playback.TrackSetup, choice: dev.raven.core.playback.TrackChoice): dev.raven.core.playback.TrackSetup {
        server.undoTrackFix(choice.madeFix ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("trackfix_not_made_by_raven")))
        val before = setup.source.streams.size
        repeat(10) {
            kotlinx.coroutines.delay(2_000)
            val now = runCatching { server.mediaSource(item.id) }.getOrNull()
            if (now != null && now.streams.size < before) return decideTracks(item, now)
        }
        return trackSetup(item)
    }

    /**
     * Removes every made track the Companion flags (a copy of the full track, a duplicate, or a file
     * already gone), each as an undo; returns how many were removed and the first refusal, if any.
     */
    suspend fun removeFlaggedTracks(): Pair<Int, String?> {
        var removed = 0
        var refusal: String? = null
        for (fix in server.trackFixes().filter { it.flagged }) {
            runCatching { server.undoTrackFix(fix.id) }.onSuccess { removed++ }.onFailure { e -> if (refusal == null) refusal = e.said() }
        }
        return removed to refusal
    }

    /** Carries out a health fix that changes the server (admins); the others open a screen. */
    suspend fun applyHealthFix(finding: dev.raven.core.diagnostics.HealthFinding, fix: dev.raven.core.diagnostics.HealthFix) = when (fix) {
        dev.raven.core.diagnostics.HealthFix.FIND_IMAGES -> server.refreshItem(finding.item.id, dev.raven.core.admin.RefreshMode.MISSING, replaceImages = false, regenerateTrickplay = false)
        dev.raven.core.diagnostics.HealthFix.FIND_METADATA -> server.refreshItem(finding.item.id, dev.raven.core.admin.RefreshMode.MISSING, replaceImages = false, regenerateTrickplay = false)
        dev.raven.core.diagnostics.HealthFix.MERGE -> server.mergeVersions(listOf(finding.item.id) + finding.related.map { it.id })
        else -> Unit
    }

    suspend fun speedCheck(onStep: (dev.raven.core.diagnostics.SpeedStep) -> Unit): dev.raven.core.diagnostics.SpeedReport {
        val steps = server.speedCheck(onStep)
        return dev.raven.core.diagnostics.SpeedReport(
            app = "$clientName $version",
            device = "${capabilities.model} (${platform.identity.deviceName})",
            server = server.serverUrl.orEmpty(),
            createdAt = platform.timestamp(),
            steps = steps,
        )
    }

    /** Saves a speed check in the server's logs (Dashboard → Logs); returns the file name. */
    /** Every request made to the server this run (the query analyzer); null when the server client records none. */
    val queryLog: dev.raven.core.diagnostics.QueryLog? get() = server.queryLog

    /** Whether the server's Companion plugin times requests too. */
    fun serverTimesQueries(): Boolean = companion.value?.features?.contains(QUERY_TIMES_FEATURE) == true

    /** Adds the server's own times to the log's requests (Companion feature `querytimes`); false without it. */
    suspend fun fetchServerQueryTimes(): Boolean {
        val log = queryLog ?: return false
        if (!serverTimesQueries()) return false
        val times = runCatching { dev.raven.core.diagnostics.withQueryOrigin("Query analyzer") { server.serverQueryTimes(log.run) } }.getOrNull() ?: return false
        log.addServerTimes(times)
        return true
    }

    /**
     * Notices "that intro was wrong" from skipping it and going straight back (players call
     * `skipped` on a Skip and `position` as they play); sent to the Companion's corrections.
     */
    val skipWatch = dev.raven.core.companion.SkipWatch { item, part -> networkScope.launch { server.segmentFeedback(item, part) } }

    /** Whether the Companion plugin offers [feature] (as last asked). */
    fun companionOffers(feature: String): Boolean = companion.value?.features?.contains(feature) == true

    /** This year's real watch time from the Companion (null without it): [fromMs, toMs), the device's time zone. */
    suspend fun watchTime(fromMs: Long, toMs: Long, offsetMs: Long): dev.raven.core.companion.WatchTime? {
        if (!companionOffers("watching")) return null
        val sittings = runCatching { server.sittings(fromMs, toMs) }.getOrNull() ?: return null
        return dev.raven.core.companion.WatchTime.of(sittings, offsetMs)
    }

    /** Whether this admin can time Watched/Unwatched and the server's watch-change listeners (Companion `watchtiming`). */
    fun canTimeWatched(): Boolean = account.value?.isAdmin == true && companionOffers(dev.raven.core.diagnostics.WatchTiming.FEATURE)

    /** Each kind of request's typical time day by day (admins, Companion `querytimes`); empty otherwise. */
    suspend fun queryTrends(days: Int = 30): List<dev.raven.core.companion.QueryTrend> =
        if (account.value?.isAdmin != true || !companionOffers("querytimes")) emptyList()
        else runCatching { dev.raven.core.diagnostics.withQueryOrigin("Query analyzer") { server.queryTrends(days) } }.getOrDefault(emptyList())

    /** Titles that failed or were converted on the household's devices (admins, Companion `problems`); empty otherwise. */
    suspend fun problemTitles(): List<dev.raven.core.companion.ProblemTitle> =
        if (account.value?.isAdmin != true || !companionOffers("problems")) emptyList()
        else runCatching { server.problemTitles() }.getOrDefault(emptyList())

    /** Every person's requests by kind over the last two hours, for admins with the Companion plugin; empty otherwise. */
    suspend fun householdQueries(): List<dev.raven.core.diagnostics.HouseholdQuery> =
        if (account.value?.isAdmin != true || !serverTimesQueries()) emptyList()
        else dev.raven.core.diagnostics.withQueryOrigin("Query analyzer") { server.householdQueries() }

    /** Library and custom page ids → names, so origins read "Library Films" rather than an id. */
    suspend fun queryNames(): Map<String, String> {
        val libraries = runCatching { libraryCache.cached(server) }.getOrDefault(emptyList()).associate { it.id to it.name }
        val pages = runCatching { userIdOrNull()?.let { displaySettings.customPages(it).first() } }.getOrNull().orEmpty().associate { it.id to it.title }
        return libraries + pages
    }

    private fun userIdOrNull() = server.userId

    /** Saves the analyzer's summary of [records] in the server's logs (Dashboard → Logs). */
    suspend fun sendQueryReport(title: String, records: List<dev.raven.core.diagnostics.QueryRecord>): Result<String> = runCatching {
        val names = queryNames()
        val readable = records.map { it.copy(origin = dev.raven.core.diagnostics.QueryLog.readable(it.origin, names)) }
        server.sendClientLog(dev.raven.core.diagnostics.QuerySummary.of(readable).render(title, platform.identity.deviceName))
    }

    suspend fun sendSpeedReport(report: dev.raven.core.diagnostics.SpeedReport): Result<String> =
        runCatching { server.sendClientLog(report.render { it.string() }) }

    /** Libraries as last seen, for menus that should be whole at once. */
    val libraryCache by lazy { dev.raven.android.storage.LibraryCache(platform.libraryKeyValues) }

    /** Updates from the project's releases, for whichever app this is (phone or TV). */
    val updater: dev.raven.android.update.AppUpdater by lazy { platform.updater() }

    /** PIN locks and "who's watching" for the accounts saved here. */
    val profiles by lazy { ProfileStore(platform.stores.profiles) }

    /** The lock on grown-up titles on this device (Settings → Family): every play path and screen asks it. */
    val family by lazy {
        dev.raven.android.family.FamilyLock(profiles, { server }).also { f ->
            // Every list leaves out what's locked here; locking or unlocking reloads the pages.
            (server as? dev.raven.core.jellyfin.JellyfinClient)?.hidden = f::shown
            saveScope.launch {
                kotlinx.coroutines.flow.combine(f.settings, f.unlocks) { a, b -> a to b }.drop(1).collect { pagesChanged() }
            }
            saveScope.launch { f.settings.collect { f.onState.value = it.on } }
        }
    }

    /**
     * [items] as they may stand outside the app, where anyone in the room sees them (the TV's home
     * screen): by the same spoiler rules as every screen, without what the parent PIN locks (even while it's
     * unlocked in the app). Pictures can't be blurred there: a spoiler shows its show's instead. Everything is
     * asked for afresh, as the app may be closed; it throws when that fails, so nothing is shown by half the rules.
     */
    suspend fun shownOutside(items: List<dev.raven.core.model.MediaItem>): List<dev.raven.core.model.MediaItem> {
        val user = server.userId ?: return emptyList()
        val prefs = displaySettings.prefs(user).first()
        val groups = server.companion()?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) == true
        val info = if (groups) server.partners() else null
        val standings = if (groups) server.groupStandings() else emptyMap()
        playlists.loadRecords()
        return family.shownLocked(items).map { item ->
            val name = dev.raven.core.partners.Spoilers.name(item).string()
            dev.raven.core.partners.Spoilers.safe(item, prefs, emptyList(), info, blurs = false, written = { name }) {
                dev.raven.core.partners.PartLock.of(it, info, standings) != null
            }
        }
    }

    /** A child's screen time and bedtime on this device, while their display profile is in use (Settings → Family). */
    val childTime by lazy {
        dev.raven.android.family.ChildTime(
            profiles, remote,
            activeKey = kotlinx.coroutines.flow.flow { emit(server.userId?.let { u -> "$u:" + displaySettings.activeProfile(u).first() }) },
            activeName = kotlinx.coroutines.flow.flow { emit(server.userId?.let { u -> displaySettings.activeProfileName(u).first() }) },
            scope = saveScope,
            companion = { server.takeIf { companionOffers(FAMILY) } },
            deviceId = { server.deviceId ?: platform.identity.deviceId },
        )
    }

    /** Whether children's limits are kept on the Companion (every device of the child's), not only here. */
    fun familyOnServer(): Boolean = companionOffers(FAMILY)

    /**
     * Makes [profile] of [userId] a child's with [limits] (null: not a child's). With the Companion it's
     * kept there for every device, and only an account that manages the server may change it; else on
     * this device. Answers why it couldn't, or null when done.
     */
    suspend fun saveChildLimits(userId: String, profile: dev.raven.core.pages.DisplayProfile, limits: dev.raven.core.family.ChildLimits?): String? {
        if (familyOnServer()) {
            if (account.value?.isAdmin != true) return words("family_admin_only").string()
            runCatching { server.saveFamilyLimits(userId, profile.id, profile.name, limits) }.onFailure { return it.said() ?: words("family_save_failed").string() }
        }
        childTime.setLimits(childKey(userId, profile.id), limits)
        return null
    }

    /** The key a child's limits are kept under: "<userId>:<display profile id>". */
    fun childKey(userId: String, profileId: String) = "$userId:$profileId"

    /** Whether [item] may start here: the lock on grown-up titles, then a child's time. Every play path asks this. */
    suspend fun mayPlay(item: dev.raven.core.model.MediaItem): Boolean = family.mayPlay(item) && childTime.mayStart(item)

    /** The player's own check as it loads [itemId] ([load] gives the item): the title lock, then a child's time. */
    suspend fun mayPlayId(itemId: String, load: suspend (String) -> dev.raven.core.model.MediaItem?): Boolean {
        if (!family.mayPlayId(itemId, load)) return false
        if (childTime.state.value == null && !childTime.childActive()) return true
        val item = runCatching { load(itemId) }.getOrNull() ?: return true
        return childTime.mayStart(item)
    }

    init {
        // From the start (widgets, channels and notifications read lists without any screen open).
        family
        childTime.start()
    }

    /**
     * The first-run setup's questions of taste (look, subtitles, spoilers) this user is asked here: those not
     * answered yet, or all of them when the setup is run again.
     */
    suspend fun setupQuestions(tv: Boolean): Set<dev.raven.core.setup.SetupStep> {
        val prefs = displaySettings.prefs(server.userId ?: return emptySet()).first()
        return buildSet {
            if (dev.raven.core.setup.SetupLook.shouldAsk(prefs, tv, setup.again)) add(dev.raven.core.setup.SetupStep.LOOK)
            if (dev.raven.core.setup.SetupQuestions.subtitles(playbackSettings.settings.first().subtitleStyle, setup.again)) add(dev.raven.core.setup.SetupStep.SUBTITLES)
            if (dev.raven.core.setup.SetupQuestions.spoilers(prefs, setup.again)) add(dev.raven.core.setup.SetupStep.SPOILERS)
        }
    }

    /**
     * After signing in or switching account, and as the app starts with a saved sign-in: settings,
     * account details and the live connection. [offerSetup] false (the phone apps' ordinary start)
     * leaves the first-run setup alone: it belongs to signing in, not to opening the app.
     */
    suspend fun onSignedIn(offerSetup: Boolean = true) {
        refusedState.value = null
        settingsSync.pull()
        writingSyncJob?.cancel()
        writingSyncJob = writingSync.start(networkScope) { server.userId }
        // The first-run setup decides before the backup offer settles a device with no other backups.
        if (offerSetup) setup.onSignedIn(accountSettledBefore = server.currentAccountKey?.let { backups.isSettled(it) } ?: true)
        backups.onSignedIn()
        remote.start()
        // Not waited for: Home shouldn't wait on the account details (admin tools appear when they arrive).
        networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Sign-in")) { refreshAccount() }
        networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Sign-in")) { refreshCompanion() }
        refreshGroupStandings()
        writing.account = server.currentAccountKey
        watchNetwork()
        packForTrips()
        loadPlaylistRecords()
        // What this device plays, read once Home has settled: asked for by the first play, it held up the screen as Play was pressed.
        recordsScope.launch { kotlinx.coroutines.delay(PROBE_AFTER_MS); runCatching { capabilities } }
    }

    private val PROBE_AFTER_MS = 5_000L

    /** The user's playlists' own records into memory (spoilers and resume points need them at once). */
    fun loadPlaylistRecords() {
        recordsScope.launch { runCatching { playlists.loadRecords() } }
    }

    private val networkScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate + dev.raven.core.diagnostics.QueryOrigin("In the background"))
    private var networkWatched = false
    private var reconnecting: kotlinx.coroutines.Job? = null

    /**
     * When the network changes (out of the house, onto mobile data, back home), moves to whichever
     * of the server's addresses answers and restarts the live connection if the address changed.
     */
    private fun watchNetwork() {
        if (networkWatched) return
        networkWatched = true
        platform.watchNetwork(::reconnectSoon)
    }

    private fun reconnectSoon() {
        forgetNetworkPlace()
        reconnecting?.cancel()
        reconnecting = networkScope.launch {
            // Networks settle in a moment; don't chase every flap.
            kotlinx.coroutines.delay(1_500)
            reconnect()
        }
    }

    private class Measured<T>(val server: String?, val atMs: Long, val value: T)
    private var placeKnown: Measured<Boolean?>? = null
    private var speedKnown: Measured<Long?>? = null
    private val qualityLock = kotlinx.coroutines.sync.Mutex()

    /** The network changed: where the device is, and the speed to the server, are found again. */
    private fun forgetNetworkPlace() {
        placeKnown = null
        speedKnown = null
    }

    /**
     * The quality limit for a playback starting now: at home the home limit; away (the server says
     * this device isn't on its network, a VPN included) or on mobile data, that limit, or with Auto,
     * 70% of a quick speed test to the server (`TravelQuality`). Where the device is stays known for
     * [PLACE_KEPT_MS] and the speed for [SPEED_KEPT_MS], both forgotten when the network changes. At
     * most a few seconds (the speed test), and only away or on mobile data with Auto.
     */
    suspend fun qualityDecision(): dev.raven.core.playback.QualityDecision = qualityLock.withLock {
        val settings = playbackSettings.current()
        val now = nowMs()
        val url = server.serverUrl
        val inNetwork = placeKnown?.takeIf { it.server == url && now - it.atMs < PLACE_KEPT_MS }?.value
            ?: server.inServerNetwork().also { placeKnown = Measured(url, now, it) }
        val place = dev.raven.core.playback.TravelQuality.place(inNetwork, runCatching { platform.onMobileData() }.getOrDefault(false))
        val measured = if (!dev.raven.core.playback.TravelQuality.needsMeasuring(settings, place)) null
        else speedKnown?.takeIf { it.server == url && now - it.atMs < SPEED_KEPT_MS }?.value
            ?: server.measureBitrate().also { speedKnown = Measured(url, nowMs(), it) }
        dev.raven.core.playback.TravelQuality.decide(settings, place, measured)
    }

    /** Re-picks the server address now (also after the addresses change). */
    suspend fun reconnect(): SessionState {
        if (server.currentAccountKey == null) return SessionState.NONE
        val before = server.serverUrl
        val state = server.reconnect()
        if (state == SessionState.VALID && server.serverUrl != before) {
            remote.reconnect()
        } else if (state == SessionState.VALID) remote.hurry()
        return state
    }

    /** Saves a server's home, VPN and away addresses; if it's the current one, moves to whichever answers. */
    suspend fun saveServerAddresses(serverUrl: String, local: String?, vpn: String?, remote: String?): SessionState {
        val before = server.serverUrl
        val state = server.saveServerAddresses(serverUrl, local, vpn, remote)
        if (state == SessionState.VALID && server.serverUrl != before) {
            this.remote.reconnect()
        }
        return state
    }

    // ---- Trusted devices: coming back after a lost sign-in ----

    private var trustedFor: String? = null

    /** Leaves this device's key with the server, once per account and run. */
    private suspend fun trustDevice() {
        val key = server.currentAccountKey ?: return
        if (trustedFor == key) return
        runCatching { server.trustThisDevice() }.onSuccess { trustedFor = key }
    }

    private val returnsState = MutableStateFlow<List<dev.raven.core.account.TrustedDevice>>(emptyList())

    /** Devices waiting for this administrator's approval to sign back in. */
    val returnsWaiting: StateFlow<List<dev.raven.core.account.TrustedDevice>> = returnsState

    /** Looks for devices waiting (administrators only; nothing is asked for anyone else). */
    suspend fun refreshReturns() {
        if (companionState.value?.features?.contains(dev.raven.core.account.TrustedDevice.FEATURE) != true) { returnsState.value = emptyList(); return }
        if (accountState.value == null) refreshAccount()
        if (accountState.value?.isAdmin != true) { returnsState.value = emptyList(); return }
        val account = server.currentAccountKey
        runCatching { server.trustedDevices() }.onSuccess { all -> if (server.currentAccountKey == account) returnsState.value = all.filter { it.waiting } }
    }

    private val refusedState = MutableStateFlow<dev.raven.core.model.SavedAccount?>(null)

    /** The open account, once its sign-in stopped working while the app was open: its app shows it being brought back. */
    val refused: StateFlow<dev.raven.core.model.SavedAccount?> = refusedState
    private var refusedJob: kotlinx.coroutines.Job? = null

    /** A request was refused: asks once more whether the sign-in itself is gone (some requests are refused for less). */
    private fun confirmRefused() {
        if (refusedJob?.isActive == true || refusedState.value != null) return
        refusedJob = networkScope.launch(dev.raven.core.diagnostics.QueryOrigin("Signed in?")) {
            val key = server.currentAccountKey ?: return@launch
            if (server.checkSession() == SessionState.EXPIRED && server.currentAccountKey == key) {
                // It may be trusted afresh after signing in again.
                trustedFor = null
                refusedState.value = refusedAccount()
            } else kotlinx.coroutines.delay(30_000)
        }
    }

    init { server.refusedListener = ::confirmRefused }

    /** The saved account the server just refused, to bring back at start; null when there's none. */
    suspend fun refusedAccount(): dev.raven.core.model.SavedAccount? =
        server.currentAccountKey?.let { key -> server.savedAccounts().firstOrNull { it.key == key } }

    /**
     * Brings the saved account [key] back, for as long as it takes (until cancelled): the sign-in
     * tried again, else this device's proof, sooner at first. [onState] says where it stands; returns
     * once the account is open.
     */
    suspend fun bringBack(key: String, onState: (dev.raven.core.account.ComeBack) -> Unit) {
        var tries = 0
        while (true) {
            val state = server.comeBack(key)
            if (state == dev.raven.core.account.ComeBack.BACK) {
                if (switchAccount(key) == SessionState.VALID) return
                onState(dev.raven.core.account.ComeBack.AWAY)
            } else onState(state)
            tries++
            kotlinx.coroutines.delay(
                when {
                    state == dev.raven.core.account.ComeBack.NOT_TRUSTED -> 60_000L
                    tries < 24 -> 5_000L
                    else -> 20_000L
                },
            )
        }
    }

    /** Switches to a saved account; on VALID everything follows the new user. */
    suspend fun switchAccount(key: String): SessionState {
        val previous = server.currentAccountKey
        leaveSession()
        val state = server.switchAccount(key)
        if (state == SessionState.VALID) {
            onSignedIn()
        } else if (previous != null && previous != key) {
            // Couldn't open it (server away, or it needs signing in again): stay on the account
            // that was open, so the screens behind don't act on the new one.
            if (server.switchAccount(previous) == SessionState.VALID) onSignedIn()
        }
        return state
    }

    /** Signs out of the current account and forgets it here. */
    suspend fun signOut() {
        leaveSession()
        server.currentAccountKey?.let { profiles.forget(it); dataCache.forget(it); searchHistory.forget(it); fadeInSignIn.forget(it) }
        server.logout()
    }

    /** Forgets a saved account that isn't current. */
    suspend fun forgetAccount(key: String) {
        profiles.forget(key)
        dataCache.forget(key)
        searchHistory.forget(key)
        fadeInSignIn.forget(key)
        server.forgetAccount(key)
    }

    /** Where to go at startup or after signing out: true when the "who's watching" picker should show. */
    suspend fun shouldPickProfile(state: SessionState): Boolean {
        val saved = server.savedAccounts()
        return when (state) {
            SessionState.NONE -> saved.isNotEmpty()
            SessionState.VALID -> {
                val current = server.currentAccountKey
                // A locked profile can't be reopened without its PIN.
                (current != null && profiles.hasPin(current)) || (saved.size > 1 && profiles.askAtStart.first())
            }
            else -> false
        }
    }

    private suspend fun leaveSession() {
        if (syncPlay.inGroup) syncPlay.leave()
        groupSessions.clear()
        groupAsks.clear()
        movieNights.end()
        marksRestoring.clear()
        remote.stop()
        // The music belongs to the account that's leaving (its reports, its library).
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { listening?.stop() }
        family.forgetServer()
        returnsState.value = emptyList()
        trustedFor = null
        accountState.value = null
        companionState.value = null; companionCheckedAt = 0L; companionRetry?.cancel()
        companionUpdatesState.value = null
        // Group standings belong to the account that's leaving.
        standingsState.value = emptyMap()
        // So do its watch parties: nothing asked, no reminders set.
        parties.clear()
        scheduleAsks.clear()
        partnersState.value = null
        // And what's coming up for it.
        comingWeekJob?.cancel(); comingWeekState.value = null; comingWeekRead = null; comingWeekAt = 0L; comingWeekGroups = null
        countAsksState.value = emptyList()
        if (deviceKind != dev.raven.core.pages.DeviceKind.TV) runCatching { newEpisodes.scheduleParties(emptyList(), nowMs()) }
        writing.account = null
        sharedWriting.forgetHistories()
        writingSyncJob?.cancel()
        scriptSyncJob?.cancel()
        themeMusic.stop()
    }

    /** Free space where downloads are saved. */
    fun downloadSpaceFree(): Long = downloadDir.also { it.mkdirs() }.usableSpace()

    /** Implemented by each app's Application so background work can find the container. */
    interface Owner {
        val container: AppContainer
    }

    private val pluginStore = PluginStore(platform.stores.plugins)

    /** Collection [id]'s titles in the order the user chose for it ([detail]: what the Companion adds, where it's known). */
    private suspend fun collectionInOrder(id: String, detail: dev.raven.core.collections.CollectionDetail?): List<dev.raven.core.model.MediaItem> {
        val view = displaySettings.view(server.userId.orEmpty(), dev.raven.core.collections.CollectionsView.KEY, dev.raven.core.collections.CollectionsView()).first()
        return dev.raven.core.details.CollectionPages.view(id, server.collectionItems(id), detail, view).titles
    }

    private suspend fun collectionInOrder(id: String) = collectionInOrder(id, runCatching { server.collectionDetail(id) }.getOrNull())

    /** The playlist or collection's page something is played from, for the check on what's ahead of the user in it. */
    private fun playedLists() = object : dev.raven.core.episodes.PlayedLists {
        override fun seen(itemId: String) = playlists.seenInPlaylists(itemId)

        override suspend fun listOf(item: dev.raven.core.model.MediaItem): dev.raven.core.episodes.PlayedList? {
            // A rewatch isn't a list, nor is a show or film on a watchlist: the show's own order says what's ahead of the user.
            item.playlistId?.takeUnless(dev.raven.core.playlists.PlaylistRuns::isTitle)?.let { run ->
                return dev.raven.core.episodes.PlayedList(
                    dev.raven.core.playlists.PlaylistRuns.playlist(run), isPlaylist = !dev.raven.core.playlists.PlaylistRuns.isCollection(run),
                    entries = playlists.inOrderOwn(run).map { it.copy(playlistId = run) },
                )
            }
            val id = item.collectionId ?: return null
            val detail = runCatching { server.collectionDetail(id) }.getOrNull()
            return dev.raven.core.episodes.PlayedList(
                id, isPlaylist = false,
                // In the order the user chose for it.
                entries = collectionInOrder(id, detail).map { it.copy(collectionId = id) },
                isStory = dev.raven.core.episodes.AheadInList.isStory(detail?.section),
            )
        }
    }

    val plugins = PluginRegistry(
        all = listOf(PreviousEpisodePlugin, watchPartners, WritingPlugin, dev.raven.core.channels.ChannelsPlugin),
        host = PluginHost(server, pluginStore, togetherSession, playedLists()),
    )

    /** The first-run setup: whether it's showing, and whether this device finished it. */
    val setup by lazy { dev.raven.android.backup.FirstRunSetupStore(platform.stores.backup) }

    /**
     * Backups to copy from in the setup: the backup offer's after a first sign-in, else (the setup
     * run again from Settings) every other device's.
     */
    suspend fun setupBackups(): List<dev.raven.core.backup.BackupSummary> =
        backups.offer.value?.backups ?: runCatching { backups.backups() }.getOrDefault(emptyList()).filter { it.deviceId != backups.deviceId }

    /** This device's playback and plugin settings, backed up to the user's server and restorable on another device. */
    val backups by lazy {
        dev.raven.android.backup.DeviceBackupManager(
            store = platform.stores.backup,
            server = server,
            playback = playbackSettings,
            plugins = pluginStore,
            display = displaySettings,
            pluginList = { plugins.all },
            deviceName = platform.identity.deviceName,
            model = { capabilities.model },
            app = platform.appKind,
            version = version,
            repairs = repairs,
        )
    }

    /** Settings files that were damaged on this device, and what became of them. */
    val repairs by lazy { dev.raven.android.backup.SettingsRepairs(platform.stores) }

    companion object {
        /** How long the week ahead ([comingWeek]) stays as read, unless the day or the watch groups change first. */
        private const val COMING_WEEK_MS = 15 * 60_000L

        /** How long Play waits at most to find out whether Catch up comes first. */
        private const val CATCH_UP_LOOK_MS = 2_000L

        /** The Companion keeps children's screen time (`/Raven/Family`). */
        const val FAMILY = "family"
        /** Playlist records kept in settings were moved up to the Companion (per account, this device). */
        /** The Companion plugin feature that times requests on the server. */
        const val QUERY_TIMES_FEATURE = "querytimes"

        /** How long where the device is (home or away) stays known, unless the network changes first. */
        const val PLACE_KEPT_MS = 2 * 60_000L

        /** How long Auto's speed test stays good, unless the network changes first. */
        const val SPEED_KEPT_MS = 10 * 60_000L
    }
}

/** How long a library scan's changes are let settle before pages reload (`AppContainer.serverChanges`). */
private const val LIBRARY_SETTLE_MS = 1_700L

/** The longest a report waits for the server's watched marks log. */
private const val REPORT_WATCH_LOG_MS = 5_000L

/** The last playback's log on the device (`AppContainer.keepPlaybackLog`). */
private const val LAST_PLAYBACK_FILE = "last-playback.txt"

/** A problem report sent: the [number] to quote, and [where] it's kept, in words. */
data class SentReport(val number: String, val where: String)
