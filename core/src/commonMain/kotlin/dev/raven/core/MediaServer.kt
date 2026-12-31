package dev.raven.core

import dev.raven.core.model.DiscoveredServer
import dev.raven.core.model.ImageKind
import dev.raven.core.model.SavedAccount
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.MediaSource
import dev.raven.core.model.Person
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.QuickConnectRequest
import dev.raven.core.model.RemoteUserData
import dev.raven.core.model.SearchResults
import dev.raven.core.model.TrickplayInfo
import dev.raven.core.model.ServerAddress
import dev.raven.core.model.ServerUser
import dev.raven.core.model.SessionState
import dev.raven.core.model.SavedServer
import dev.raven.core.model.AddressCheck
import dev.raven.core.admin.AccountInfo
import dev.raven.core.admin.GeneralCommand
import dev.raven.core.events.ServerEvent
import dev.raven.core.playback.RemoteSubtitle
import dev.raven.core.admin.ActivityEntry
import dev.raven.core.admin.ImageType
import dev.raven.core.admin.ItemImage
import dev.raven.core.admin.ItemMetadata
import dev.raven.core.admin.RefreshMode
import dev.raven.core.admin.RemoteImage
import dev.raven.core.admin.RemoteMatch
import dev.raven.core.admin.ServerSession
import dev.raven.core.admin.ServerTask
import dev.raven.core.admin.SessionCommand
import dev.raven.core.admin.UserAccount
import dev.raven.core.admin.UserPermissions
import dev.raven.core.downloads.TranscodeSpec
import dev.raven.core.pages.ItemQuery
import dev.raven.core.playback.ChannelClip
import dev.raven.core.rows.MediaRow
import kotlinx.coroutines.flow.Flow

enum class LibrarySort(val label: dev.raven.core.words.Words) {
    NAME(dev.raven.core.words.words("library_sort_name")),
    DATE_ADDED(dev.raven.core.words.words("library_sort_date_added")),
    RELEASE_DATE(dev.raven.core.words.words("library_sort_release_date")),
    RATING(dev.raven.core.words.words("library_sort_rating")),
    RANDOM(dev.raven.core.words.words("library_sort_random")),
}

/**
 * Everything the apps need from a media server, in Raven's own types. Screens talk only to
 * this. [dev.raven.core.jellyfin.JellyfinClient] implements it for every platform.
 */
interface MediaServer : dev.raven.core.playlists.WatchOrderServer {
    /** Signed-in user's id; scopes per-user settings. */
    val userId: String?

    /**
     * How many titles each row asks for at first (`rows/RowTitles`, the user's Titles per row):
     * set by the pages before they load their rows.
     */
    var rowLimit: Int
        get() = dev.raven.core.rows.RowTitles.DEFAULT
        set(_) {}

    /** Address of the signed-in server, for messages. */
    val serverUrl: String?

    // ---- Session ----
    suspend fun restoreSession(): SessionState
    suspend fun checkSession(): SessionState

    /** Resolves what the user typed ("192.168.1.5", "jelly.example.com") to a reachable server. */
    suspend fun findServer(input: String): ServerAddress

    /** Servers answering a broadcast on the local network. */
    fun discoverServers(): Flow<DiscoveredServer>
    suspend fun publicUsers(serverUrl: String): List<ServerUser>

    /** Throws [dev.raven.core.model.InvalidCredentialsException] for a wrong username or password. */
    suspend fun login(serverUrl: String, username: String, password: String)
    suspend fun quickConnectEnabled(serverUrl: String): Boolean
    suspend fun startQuickConnect(serverUrl: String): QuickConnectRequest
    suspend fun quickConnectApproved(secret: String): Boolean
    suspend fun finishQuickConnect(serverUrl: String, secret: String)

    /** The identity provider the server offers sign-in with (Raven Companion), or null. */
    suspend fun ssoProvider(serverUrl: String): dev.raven.core.model.SsoProvider? = null

    /** Starts signing in with the identity provider. */
    suspend fun startSso(serverUrl: String): dev.raven.core.model.SsoRequest = unsupported()

    /** Checks a started sign-in; once it's [dev.raven.core.model.SsoStatus.Done] this device is signed in. */
    suspend fun pollSso(serverUrl: String, request: dev.raven.core.model.SsoRequest): dev.raven.core.model.SsoStatus = unsupported()
    /** Signs out of the current account and forgets it here (other saved accounts stay). */
    /** Leaves this device's key with the server (Companion `trusted`), to come back with if its sign-in is ever lost. */
    suspend fun trustThisDevice() = Unit

    /** Whether a sign-in can be passed between the user's devices here (Companion `handover`). */
    suspend fun canHandOver(): Boolean = false

    /** This device waits for a sign-in locked with [publicKey]. */
    suspend fun askForSignIn(publicKey: ByteArray): Unit = unsupported()

    /** What was sent to this device, once; null while there's nothing. */
    suspend fun sentSignIn(): ByteArray? = null

    suspend fun stopAskingForSignIn() = Unit

    /** The user's own devices waiting for one. */
    suspend fun signInAsks(): List<dev.raven.core.account.SignInAsk> = emptyList()

    /** Sends a [sealed] sign-in to one of them; false when it no longer waits. */
    suspend fun sendSignIn(deviceId: String, sealed: ByteArray): Boolean = unsupported()

    /** Called when the server answers a request of the open account's with 401: its sign-in may be gone. */
    var refusedListener: (() -> Unit)?
        get() = null
        set(_) = Unit

    /** One try at bringing back the saved account [key], whose sign-in the server refused; the open account isn't touched. */
    suspend fun comeBack(key: String): dev.raven.core.account.ComeBack = dev.raven.core.account.ComeBack.NOT_TRUSTED

    /** Every trusted device (administrators; empty without the Companion's `trusted`). */
    suspend fun trustedDevices(): List<dev.raven.core.account.TrustedDevice> = emptyList()

    /** Lets a device sign itself back in without asking, or no longer (administrators). */
    suspend fun setTrustedAuto(userId: String, deviceId: String, on: Boolean): Unit = unsupported()

    /** Approves a device asking to come back (administrators). */
    suspend fun approveTrusted(userId: String, deviceId: String): Unit = unsupported()

    /** Stops trusting a device and signs it out (administrators). */
    suspend fun removeTrusted(userId: String, deviceId: String): Unit = unsupported()

    suspend fun logout()

    // ---- Saved accounts ----
    /** Every server and user signed in on this device. */
    suspend fun savedAccounts(): List<SavedAccount> = emptyList()

    /**
     * Saves [text] on the server as a client log (Jellyfin keeps it with its own logs: Dashboard →
     * Logs) and returns the file name it was saved as.
     */
    suspend fun sendClientLog(text: String): String = unsupported()

    /** Every request made to the server, for the query analyzer; null where nothing is recorded. */
    val queryLog: dev.raven.core.diagnostics.QueryLog? get() = null

    /**
     * One of the app's own rows ([dev.raven.core.rows.AppRows]) for any page, narrowed to
     * [libraryId] where it can be; null when there's nothing in it.
     */
    suspend fun appRow(key: String, libraryId: String? = null): MediaRow? = null

    /** The server's own time for this app run's requests (tag → ms), from the Companion plugin (feature `querytimes`). */
    suspend fun serverQueryTimes(run: String): Map<String, Long> = emptyMap()

    // ---- Companion: what its database keeps (each empty or a no-op without the feature) ----

    /** Each request kind's server times by day, the last [days] (`querytimes`, admins). */
    suspend fun queryTrends(days: Int = 30): List<dev.raven.core.companion.QueryTrend> = emptyList()

    /** "That part of [itemId] was wrong" (`segmentfeedback`). */
    suspend fun segmentFeedback(itemId: String, part: dev.raven.core.companion.SegmentPart) {}

    /** The caller's own sittings in [fromMs, toMs) (`watching`). */
    suspend fun sittings(fromMs: Long, toMs: Long): List<dev.raven.core.companion.Sitting> = emptyList()

    /** This device had trouble with a title: [failed] it, else the server converted it (`problems`). */
    suspend fun reportProblem(itemId: String, failed: Boolean, reason: String?) {}

    /** Titles with trouble across the household (`problems`, admins). */
    suspend fun problemTitles(): List<dev.raven.core.companion.ProblemTitle> = emptyList()

    /** The caller's moments (in [itemId], else all) and those shared with their watch groups (`moments`, servers before `notes`). */
    suspend fun moments(itemId: String? = null): List<dev.raven.core.companion.Moment> = emptyList()

    /**
     * A title's group chat pinned to its timeline that the caller may read, and their watch groups
     * on it (`notes`; older servers' moments read as notes); null without either feature.
     */
    suspend fun titleNotes(itemId: String): dev.raven.core.companion.TitleNotes? = null

    /**
     * Pins a message or reaction at [positionMs], once (`notes`): for the caller's watch groups on
     * the title, or with [sessionId] (`livenotes`) in that live SyncPlay session, whose participants
     * get it at once through the session's chat and keep it. Throws [dev.raven.core.companion.ChatRejected].
     */
    suspend fun pinNote(itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String, sessionId: String? = null): dev.raven.core.companion.TimelineNote = unsupported()

    /**
     * The same, for only [groupIds] of the caller's watch groups on the title (the group the
     * playback counts for, the player's "Counts for"; `notegroups`); null: all of them. Servers
     * without `notegroups` write it for all of them.
     */
    suspend fun pinNote(itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String, sessionId: String?, groupIds: List<String>?): dev.raven.core.companion.TimelineNote =
        pinNote(itemId, positionMs, kind, text, sessionId)

    /** The same, answering [replyTo] (`notereplies`; servers without it get a plain message). */
    suspend fun pinNote(
        itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String, sessionId: String?, groupIds: List<String>?,
        replyTo: dev.raven.core.companion.TimelineNote?,
    ): dev.raven.core.companion.TimelineNote = pinNote(itemId, positionMs, kind, text, sessionId, groupIds)

    /**
     * A part's conversations for the caller (Companion `threads`): their watch groups on it, each
     * group's threads on its title (the current one first), and the current threads' messages they
     * may read; null on servers without threads.
     */
    suspend fun titleThreads(itemId: String): dev.raven.core.companion.TitleThreads? = null

    /**
     * A watch group's whole conversation on one of its titles (Companion `groupconversation`): the
     * current thread, or an older one of the group's ([threadId]), with every message in it the
     * caller may read; null on servers without it.
     */
    suspend fun groupConversation(groupId: String, titleId: String, threadId: String? = null): dev.raven.core.companion.GroupConversation? = null

    /**
     * Writes a message between parts on watch group [groupId]'s page, on its title [titleId] (never
     * popping up in a playback); [dev.raven.core.companion.ChatForbidden] when not in the group.
     */
    suspend fun writeToGroup(
        groupId: String, titleId: String, kind: dev.raven.core.companion.ChatKind, text: String, replyTo: dev.raven.core.companion.TimelineNote? = null,
    ): dev.raven.core.companion.TimelineNote = unsupported()

    /**
     * Adds ([on]) or takes back the caller's [emoji] on a message they may read (Companion
     * `notereactions`): the message after; [dev.raven.core.companion.ChatRejected] for too many of theirs.
     */
    suspend fun react(note: dev.raven.core.companion.TimelineNote, emoji: String, on: Boolean): dev.raven.core.companion.TimelineNote = unsupported()

    /** Notes how far the caller has read their group's current conversation on [titleId] (never moving back). */
    suspend fun markConversationRead(groupId: String, titleId: String, upToMs: Long) {}

    /** One of the caller's groups' threads on a part, to replay an older one: its messages they may read (empty when it isn't theirs). */
    suspend fun threadNotes(itemId: String, threadId: String): List<dev.raven.core.companion.TimelineNote> = emptyList()

    /**
     * Starts a new thread for watch group [groupId] on the title holding [itemId] (its creator only,
     * else [dev.raven.core.companion.ChatForbidden]): what's written from now goes into it.
     */
    suspend fun startThread(itemId: String, groupId: String): Unit = unsupported()

    /** Makes one of the caller's groups' threads a favourite of theirs, or not: the server's time rules never delete a favourite. */
    suspend fun favouriteThread(itemId: String, threadId: String, favourite: Boolean): Unit = unsupported()

    /**
     * Individual chat (`solothreads`): writes a message into the caller's current Individual thread on
     * the title holding [itemId] (made when there's none), read by them alone until they share it.
     * Throws [dev.raven.core.companion.ChatRejected].
     */
    suspend fun pinSoloNote(itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String): dev.raven.core.companion.TimelineNote = unsupported()

    /** Starts a new Individual thread for the caller on the title holding [itemId] (a rewatch): what they write from now goes into it. */
    suspend fun startSoloThread(itemId: String): Unit = unsupported()

    /** Who the caller can share their Individual thread [threadId] with: their groups on its title and the people they can see (never private accounts). */
    suspend fun shareChoices(threadId: String): dev.raven.core.companion.ShareChoices = unsupported()

    /**
     * Shares the caller's Individual thread [threadId] (a live link: what they write later shows too)
     * with groups, people, or people by typed name; the answer never says whether a typed name is an
     * account. Throws [dev.raven.core.companion.ChatForbidden] when it isn't the caller's.
     */
    suspend fun shareThread(threadId: String, groupIds: List<String>, userIds: List<String>, userNames: List<String>): Unit = unsupported()

    /** Stops sharing the caller's Individual thread with these groups and people (both null: with everyone), at once. */
    suspend fun unshareThread(threadId: String, groupIds: List<String>?, userIds: List<String>?): Unit = unsupported()

    /** Deletes the caller's Individual thread [threadId] (gone for everyone it was shared with). */
    suspend fun deleteThread(threadId: String): Unit = unsupported()

    /**
     * Replays an older thread for everyone in the live session [sessionId] on [itemId] (`threads`;
     * null stops it). Throws [dev.raven.core.companion.ChatForbidden] outside the session or for a thread that isn't the caller's.
     */
    suspend fun playAlong(sessionId: String, itemId: String, chatId: String?): Unit = unsupported()

    /** The live session's conversation on [itemId] (`threads`): the thread written there and the older one replayed for everyone, with its messages; null when not in it. */
    suspend fun sessionChat(sessionId: String, itemId: String): dev.raven.core.companion.SessionChat? = null

    /** Removes one of the caller's own notes (or older moments) on a title. */
    suspend fun deleteNote(itemId: String, id: String) {}


    /** Every person's requests of the last two hours by kind (Companion `querytimes`, admins only); empty otherwise. */
    suspend fun householdQueries(): List<dev.raven.core.diagnostics.HouseholdQuery> = emptyList()

    /** Lets go of answers kept to share between pages (a page refreshed by hand asks afresh). */
    suspend fun forgetAnswers() {}

    /**
     * Times typical requests to the server from this device (round trip, a signed-in call, the
     * library list, a library search, a full Home load, download speed, and reading a large
     * answer here), calling [onStep] as each finishes.
     */
    suspend fun speedCheck(onStep: (dev.raven.core.diagnostics.SpeedStep) -> Unit = {}): List<dev.raven.core.diagnostics.SpeedStep> = unsupported()

    /** Every server signed in to here, the primary first. */
    suspend fun servers(): List<SavedServer> = emptyList()

    /** Saves a server's local, VPN and remote addresses (blank = none); reconnects if it's the current one. */
    suspend fun saveServerAddresses(serverUrl: String, local: String?, vpn: String?, remote: String?): SessionState = unsupported()

    /** Makes [serverUrl] the server opened at start. */
    suspend fun setPrimaryServer(serverUrl: String): Unit = unsupported()

    /**
     * Whether a Jellyfin server answers at [input] (with or without scheme and port), and how fast;
     * with [serverUrl], also whether it's that saved server.
     */
    suspend fun testAddress(input: String, serverUrl: String? = null): AddressCheck = AddressCheck.Failed(dev.raven.core.words.words("address_not_supported"))

    /**
     * Moves to whichever saved address answers (the local one first) and checks the sign-in; for
     * when the network changes, such as leaving home.
     */
    suspend fun reconnect(): SessionState = checkSession()

    /** The current account's [SavedAccount.key]. */
    val currentAccountKey: String? get() = null

    /** Makes a saved account current; EXPIRED means it needs signing in again. */
    suspend fun switchAccount(key: String): SessionState = unsupported()

    /** Forgets a saved account that isn't current (its token is revoked when the server answers). */
    suspend fun forgetAccount(key: String): Unit = unsupported()

    // ---- Per-user storage on the server (display preferences) ----
    /** [fresh]: read from the server now, never an answer kept from a moment ago (before writing back what's built on it). */
    suspend fun loadCustomPrefs(prefsId: String = DEFAULT_PREFS, fresh: Boolean = false): Map<String, String>
    suspend fun saveCustomPrefs(prefs: Map<String, String>, prefsId: String = DEFAULT_PREFS)

    // ---- Browsing ----
    suspend fun views(): List<MediaItem>
    /** Home's rows, Continue Watching and Next Up as one (core `rows/ContinueAndNext`). */
    suspend fun homeRows(): List<MediaRow>
    suspend fun libraryRows(library: MediaItem): List<MediaRow>

    /** Home's rows as each arrives, so the page needn't wait for its slowest row; rows keyed in [skip] (hidden) aren't loaded. */
    fun homeRowsProgress(skip: Set<String> = emptySet()): kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress> =
        kotlinx.coroutines.flow.flow { val (skipped, rows) = homeRows().partition { it.key in skip }; emit(dev.raven.core.rows.RowsProgress(rows, complete = true, skipped.associate { it.key to it.title })) }

    /**
     * Only what's being watched, for things that read Home's rows in the background (the TV's
     * screensaver and home-screen channels, the phone's widgets): Continue Watching and Next Up as two
     * lists (`home/continue_watching`, `home/next_up`: a widget shows either), and
     * each library's "Latest in…" when [latest]; never the costly ones such as "Because you watched".
     */
    suspend fun watchingRows(latest: Boolean = false): List<MediaRow>

    /** A library's overview rows as each arrives; rows keyed in [skip] (hidden) aren't loaded. */
    fun libraryRowsProgress(library: MediaItem, skip: Set<String> = emptySet()): kotlinx.coroutines.flow.Flow<dev.raven.core.rows.RowsProgress> =
        kotlinx.coroutines.flow.flow { val (skipped, rows) = libraryRows(library).partition { it.key in skip }; emit(dev.raven.core.rows.RowsProgress(rows, complete = true, skipped.associate { it.key to it.title })) }

    /** The next [limit] items of a row from [startIndex] (what [MediaRow.more] describes); empty at its end. */
    suspend fun moreOfRow(more: dev.raven.core.rows.RowMore, startIndex: Int, limit: Int): List<MediaItem> = emptyList()

    /** How to continue a row made by [queryItems] with [query]; null when it can't be. */
    fun moreOfQuery(query: dev.raven.core.pages.ItemQuery): dev.raven.core.rows.RowMore? = null

    /**
     * One page of a library for grids. Returns the items and the total count: counted on the first
     * page only; a later page gives where the list ends when it's short, else -1 (keep the total had).
     */
    suspend fun libraryPage(library: MediaItem, sort: LibrarySort, startIndex: Int, limit: Int, includeTags: Boolean = false): Pair<List<MediaItem>, Int>
    suspend fun getItem(id: String): MediaItem

    /** [id] and its first file (null when it can't be had), for starting to play it: one request where the server's answer holds both. */
    suspend fun itemToPlay(id: String): Pair<MediaItem, MediaSource?> =
        getItem(id) to runCatching { mediaSource(id) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrNull()

    suspend fun seasons(seriesId: String): List<MediaItem>
    suspend fun episodes(seriesId: String, seasonId: String): List<MediaItem>

    /** Every episode the library has, specials included, without placeholder "missing" items. */
    suspend fun allEpisodes(seriesId: String): List<MediaItem>

    /**
     * [allEpisodes] for a play being started: what plays, the check for missed episodes and Catch up
     * each need the list within moments, so one asking serves them all.
     */
    suspend fun episodesForPlay(seriesId: String): List<MediaItem> = allEpisodes(seriesId)
    suspend fun nextUpFor(seriesId: String): MediaItem?

    /** A show's next episode still to air (the earliest unaired one the server knows of), for its page's airing line. */
    suspend fun nextAiring(seriesId: String): MediaItem? = null

    /** The episodes airing on [from] (days since 1 January 1970; null: today) and in the [days] - 1 days after it, as far as the server knows of them, and whether the user follows each show. */
    suspend fun comingUp(days: Int, from: Long? = null): List<dev.raven.core.comingup.UpcomingEpisode> = emptyList()

    /**
     * Who is in each of a show's episodes (episode id → its people), for "Cast so far" with spoilers
     * hidden. One request, asked only then.
     */
    suspend fun episodePeople(seriesId: String): Map<String, List<dev.raven.core.model.Person>> = emptyMap()
    suspend fun similar(itemId: String): List<MediaItem>
    suspend fun playlistItems(playlistId: String): List<MediaItem>

    /** A playlist's first [limit] titles, for a row (the rest through [moreOfPlaylist]). */
    suspend fun playlistRow(playlistId: String, limit: Int): List<MediaItem> = playlistItems(playlistId).take(limit)

    /** How a playlist's row reads more of it, or null when it can't. */
    fun moreOfPlaylist(playlistId: String): dev.raven.core.rows.RowMore? = null
    suspend fun setPlayed(itemId: String, played: Boolean)

    /**
     * [setPlayed], with what the user had before ([before]: shown changed at once, before the server
     * answers; null: shown once it has). True when the server has saved it; false when it's been taken
     * to be saved a moment later (the Companion's queue): the marks shown are then the expected ones.
     */
    suspend fun setPlayed(itemId: String, played: Boolean, before: dev.raven.core.model.UserState?): Boolean {
        setPlayed(itemId, played)
        return true
    }

    /**
     * [setPlayed] for a show or a season ([itemId]), with the parts inside it as the page has them
     * ([inside]: id to state before): they're shown changed at once too, and once the server has the
     * mark every season and episode inside is read back from it (not only those the page had), so
     * kept answers and every page show what the server now has.
     */
    suspend fun setPlayed(itemId: String, played: Boolean, before: dev.raven.core.model.UserState?, inside: Map<String, dev.raven.core.model.UserState>): Boolean =
        setPlayed(itemId, played, before)
    suspend fun setFavorite(itemId: String, favorite: Boolean)

    // ---- Images ----
    fun imageUrl(item: MediaItem, kind: ImageKind = ImageKind.PRIMARY, maxHeight: Int = 480): String?
    fun backdropUrl(item: MediaItem): String?

    /** The backdrop no wider than [maxWidth]: cards don't need full-screen art. */
    fun backdropUrl(item: MediaItem, maxWidth: Int): String? = backdropUrl(item)

    /** Every backdrop for the item (or its series), for artwork rotation. */
    fun backdropUrls(item: MediaItem): List<String>
    fun logoUrl(item: MediaItem): String?

    /** Another account's picture by its id (nothing there without one: draw their initial underneath). [fresh] changes when it should be read again. */
    fun userImageUrl(userId: String, fresh: String): String? = null

    /** The title's ClearArt (or its show's), a cutout on a clear ground that title themes stand on the page; null: it has none. */
    fun clearArtUrl(item: MediaItem): String? = null
    fun personImageUrl(person: Person): String?

    // ---- Playback ----
    /** Authorization header for requests made outside the client (the video player). */
    fun authorizationHeader(): String

    /** The item's own file, as stored on the server (a book's CBZ...); fetched with [authorizationHeader]. */
    fun fileUrl(itemId: String): String = unsupported()

    /**
     * A book's pages as the Companion plugin serves them (feature `comics`): null when it can't
     * (no plugin, or a file it doesn't read), so the app takes the whole file instead.
     */
    suspend fun comicListing(itemId: String): dev.raven.core.comics.ComicListing? = null

    /** Books half read, and the next issue of series read lately ([libraryId] null: every library). */
    suspend fun continueReading(libraryId: String?): List<MediaItem> = emptyList()

    /** The issues of [book]'s series in reading order ([dev.raven.core.comics.ComicSeries]); just [book] when it has none. */
    suspend fun seriesIssues(book: MediaItem): List<MediaItem> = listOf(book)

    /** Changes a CBZ book's ComicInfo.xml (admins, Companion feature `comics`): each field set, or removed when null. The new XML. */
    suspend fun saveComicInfo(itemId: String, changes: Map<String, String?>): String = unsupported()

    /** Page [index] of a book the plugin serves page by page; fetched with [authorizationHeader]. */
    fun comicPageUrl(itemId: String, index: Int): String = unsupported()

    /** The comic catalogs (OPDS, CLU) the server's admin set up in the Companion plugin (feature `catalogs`); empty without any. */
    suspend fun comicCatalogs(): List<dev.raven.core.catalogs.ComicCatalog> = emptyList()

    /** How [catalog] is reached through the server: browsing, pictures, books and reading positions. */
    fun catalogLink(catalog: dev.raven.core.catalogs.ComicCatalog): dev.raven.core.catalogs.CatalogLink = unsupported()

    /**
     * Asks the server how to play [itemId] on this device. [forceTranscode] after a local decoder
     * failure; [audioIndex]/[subtitleIndex] pick streams (null lets the server choose, subtitle -1 is off).
     * [deviceCaps] asks for another player than the device's usual one (iOS: mpv instead of Apple's).
     * [convert]: sound formats (codec ids, "opus") this device should have converted, though it
     * lists them: left out of the profile, so the server converts just the sound and passes the
     * picture through untouched (direct stream) rather than converting both.
     */
    suspend fun resolvePlayback(
        itemId: String,
        isAudio: Boolean,
        startMs: Long,
        forceTranscode: Boolean = false,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        mediaSourceId: String? = null,
        deviceCaps: dev.raven.core.playback.DeviceCapabilities? = null,
        convert: Set<String> = emptySet(),
        /** The quality limit for this playback (away, mobile data, lowered); null: the home limit from the settings. */
        maxBitrate: Int? = null,
        /** The tallest picture when the server converts it, at the rate [maxBitrate] allows (a size chosen in the player); null: the screen's. */
        maxHeight: Int? = null,
        /**
         * Repackaged on the server rather than played as it is (direct play off): the same picture
         * and sound in a stream players can skip through, for a file without an index to seek with.
         */
        repackage: Boolean = false,
    ): PlaybackPlan

    /** Whether the server sees this device on its own network (Jellyfin's System/Endpoint); null when it can't say. */
    suspend fun inServerNetwork(): Boolean? = null

    /** How fast [itemId]'s file sends its data, as the Companion measured it overnight; null when unknown or without the Companion. */
    suspend fun bitratePeaks(itemId: String): dev.raven.core.playback.BitratePeaks? = null

    /** [itemId]'s subtitle readings (Companion feature `tracks`): what each subtitle track holds; null without them. [read]: the title's file is being used (playing, downloading, making a track), so the server may read it now if it hasn't; otherwise asking never wakes the server's disk. */
    suspend fun trackFacts(itemId: String, read: Boolean = false): dev.raven.core.playback.TrackFacts? = null

    /** Several titles' subtitle readings (only those read), for the library check. */
    suspend fun trackFacts(itemIds: List<String>): List<dev.raven.core.playback.TrackFacts> = emptyList()

    /** Sets [itemId]'s tracks' default and forced tags in its MKV file (Companion `trackfixes`, admins); throws [dev.raven.core.diagnostics.TrackFixRefused] with the reason. */
    suspend fun fixTags(itemId: String, changes: List<dev.raven.core.diagnostics.TagChange>): dev.raven.core.diagnostics.TrackFix = throw UnsupportedOperationException()

    /**
     * Makes a forced track beside [itemId]'s video from its subtitle track [sourceIndex], for the
     * audio [audioIndex] (null: the audio in the subtitles' language): from [previewId]'s lines when
     * given (see [previewTrack]), less those at the places [leaveOut] names in the preview's list.
     */
    suspend fun makeTrack(itemId: String, kind: String, sourceIndex: Int, previewId: String? = null, audioIndex: Int? = null, leaveOut: List<Int> = emptyList()): dev.raven.core.diagnostics.TrackFix = throw UnsupportedOperationException()

    /**
     * What the Companion knows about [itemId]'s text subtitle track [index] for smart subtitle styling
     * (feature `smartlines`): the stretches spoken in another language or with writing low in the
     * picture, and each sign line's place on its sign. Asking starts the picture's reading when it
     * hasn't been read ([dev.raven.core.playback.SmartLines.pictureRead]).
     */
    suspend fun smartLines(itemId: String, index: Int): dev.raven.core.playback.SmartLines = dev.raven.core.playback.SmartLines.NONE

    /** The household's subtitle look for show (or film) [showId] (Companion `smartlines`); null without it. */
    suspend fun householdLook(showId: String): dev.raven.core.playback.HouseholdLook? = null

    /** Sends this person's own looks and colours per show ([looks]: id to look and ARGB colour), for the household's. */
    suspend fun setMyLooks(looks: Map<String, Pair<dev.raven.core.playback.SubtitleLook?, Long?>>) {}

    /** Saves a smart-styled [script] beside [itemId]'s video as a new subtitle track (admins; Save as a track). */
    suspend fun saveStyledTrack(itemId: String, sourceIndex: Int, script: String): dev.raven.core.diagnostics.TrackFix = throw UnsupportedOperationException()

    /** The lines such a track would have, nothing written yet; throws [dev.raven.core.diagnostics.TrackFixRefused] when there are none. */
    suspend fun previewTrack(itemId: String, kind: String, sourceIndex: Int, audioIndex: Int? = null): dev.raven.core.diagnostics.TrackPreview = throw UnsupportedOperationException()

    /** Every change made to files through the track fixes, newest first. */
    suspend fun trackFixes(): List<dev.raven.core.diagnostics.TrackFix> = emptyList()

    /** Undoes a track fix: the tags put back, or the made track removed. */
    suspend fun undoTrackFix(id: String): dev.raven.core.diagnostics.TrackFix = throw UnsupportedOperationException()

    /** Starts making a [kind] track for each of [itemIds] on the Companion (`trackbatch`, admins), from its full text track in [language]. */
    suspend fun startTrackBatch(itemIds: List<String>, kind: String, language: String?): dev.raven.core.diagnostics.TrackBatch = throw UnsupportedOperationException()

    /** How the last batch is going, or null when none was started. */
    suspend fun trackBatch(): dev.raven.core.diagnostics.TrackBatch? = null

    /** The account's language settings (Jellyfin's profile → Playback and Subtitles). */
    suspend fun accountLanguages(): dev.raven.core.playback.AccountLanguages = dev.raven.core.playback.AccountLanguages()

    /** The download speed from the server now (bps), timed over a short test download; null when it failed. */
    suspend fun measureBitrate(): Long? = null
    suspend fun reportStart(plan: PlaybackPlan, positionMs: Long)
    suspend fun reportProgress(plan: PlaybackPlan, positionMs: Long, isPaused: Boolean)

    /**
     * Fire-and-forget: the server also stops any transcode tied to this play session. Once it's in,
     * the title's watch state as the server now has it comes through [watchChanges]. [goesOn]: only this
     * stream stops, and the same title plays on in another (a track change, a conversion): what the
     * playback is for (a group's, a playlist's) holds until the stop that ends it.
     */
    fun reportStopped(plan: PlaybackPlan, positionMs: Long, goesOn: Boolean = false)

    /**
     * Waits (a few seconds at most) for "stopped" reports still on their way, and their watch state,
     * so a page reloading as the player closes reads what the playback did rather than what was true
     * before it.
     */
    suspend fun stopsSettled() {}

    /** Files titled "Raven Test …" (or "Nitrate Test …") for the audio channel test, always as the original file. */
    suspend fun channelTestClips(): List<ChannelClip>

    // ---- Administration (server admins) ----
    /** The signed-in account, including whether it's a server admin. */
    suspend fun account(): AccountInfo = unsupported()
    suspend fun metadata(itemId: String): ItemMetadata = unsupported()
    suspend fun saveMetadata(metadata: ItemMetadata): Unit = unsupported()

    /** Possible online-database matches for "Identify". */
    suspend fun remoteSearch(item: MediaItem, name: String, year: Int?): List<RemoteMatch> = remoteSearch(item, name, year, emptyMap())

    /** Identify by ID: with [providerIds] (e.g. Tmdb → 603) the providers look the title up by them. */
    suspend fun remoteSearch(item: MediaItem, name: String, year: Int?, providerIds: Map<String, String>): List<RemoteMatch> = unsupported()

    /**
     * What the Raven Metadata DB plugin would fill for this title, to mark which of its values are
     * the database's ([dev.raven.core.admin.DatabaseValues.NONE] without the plugin, or when the
     * title matches no entry).
     */
    suspend fun databaseValues(itemId: String): dev.raven.core.admin.DatabaseValues = dev.raven.core.admin.DatabaseValues.NONE

    /**
     * The versions of a show the Raven Metadata DB has, by its entry ([dev.raven.core.admin.DatabaseValues.entryId]);
     * none without the plugin, or for anyone but an admin.
     */
    suspend fun episodeVersions(entryId: String): List<dev.raven.core.admin.EpisodeVersion> = emptyList()

    /** The IDs the server's providers accept for this title (Jellyfin's ExternalIdInfos). */
    suspend fun externalIdFields(itemId: String): List<dev.raven.core.admin.ExternalIdField> = emptyList()
    suspend fun applyMatch(itemId: String, match: RemoteMatch, replaceImages: Boolean): Unit = unsupported()
    suspend fun refreshItem(itemId: String, mode: RefreshMode, replaceImages: Boolean, regenerateTrickplay: Boolean): Unit = unsupported()

    /** Makes separate copies of one title versions of a single title (admins). */
    suspend fun mergeVersions(itemIds: List<String>): Unit = unsupported()

    /**
     * Reads what the library health check needs from one library (null: all): each movie and
     * show with its artwork, description, matches and files' streams, and episodes known missing.
     */
    /** [letter]: only titles filed under it (`Browse.letterRange`; a show's episodes go by the show's name), null for all. */
    suspend fun healthScan(libraryId: String?, letter: String? = null): dev.raven.core.diagnostics.HealthScan = unsupported()

    /**
     * Every film and episode the user can see (in [libraryId], or all) with its file's details, for the
     * playback overview: read a page at a time, [onProgress] (read so far, total) after each.
     */
    /** [letter]: only films and shows filed under it (`Browse.letterRange`; a show's episodes go by the show's name), null for all. */
    suspend fun playbackSources(libraryId: String?, onProgress: (Int, Int) -> Unit = { _, _ -> }, letter: String? = null): List<Pair<MediaItem, dev.raven.core.model.MediaSource>> = unsupported()
    suspend fun itemImages(itemId: String): List<ItemImage> = unsupported()
    suspend fun remoteImages(itemId: String, type: ImageType): List<RemoteImage> = remoteImages(itemId, type, null, allLanguages = true)

    /**
     * Images the providers have for this title: from [provider] only when given, and in the server's
     * metadata language (plus images with no language, like most backdrops) unless [allLanguages].
     */
    suspend fun remoteImages(itemId: String, type: ImageType, provider: String?, allLanguages: Boolean): List<RemoteImage> = unsupported()

    /** The image providers on the server and what they have for this title. */
    suspend fun imageProviders(itemId: String): List<dev.raven.core.admin.ImageProvider> = emptyList()

    /** Every library's metadata settings, as the dashboard's Manage library has them (admins). */
    suspend fun libraryMetadataSettings(): List<dev.raven.core.admin.LibraryMetadataSettings> = unsupported()

    /** Saves a library's metadata settings (only those parts of its options change). */
    suspend fun saveLibraryMetadataSettings(settings: dev.raven.core.admin.LibraryMetadataSettings): Unit = unsupported()

    /** The languages and countries the server offers for metadata. */
    suspend fun metadataLanguages(): List<dev.raven.core.admin.MetadataPlace> = emptyList()
    suspend fun metadataCountries(): List<dev.raven.core.admin.MetadataPlace> = emptyList()

    /**
     * The age ratings the server knows and the age each stands for (`/Localization/ParentalRatings`),
     * for putting ratings on one scale (core `family/RatingScale`). Empty where the server can't say.
     */
    suspend fun parentalRatings(): List<dev.raven.core.family.ParentalRatingInfo> = emptyList()

    // Children's screen time on the Companion (feature "family"): limits set by admins, minutes from every device. Never a PIN.

    /** [userId]'s children's profiles (null: the signed-in account's), display profile id → (name, limits). */
    suspend fun familyLimits(userId: String? = null): Map<String, Pair<String, dev.raven.core.family.ChildLimits>> = unsupported()
    /** Every account's children's profiles (admins). */
    suspend fun familyChildren(): List<dev.raven.core.family.FamilyChild> = unsupported()
    /** Makes [profileId] of [userId] a child's with [limits], or (null) not a child's any more (admins). */
    suspend fun saveFamilyLimits(userId: String, profileId: String, name: String, limits: dev.raven.core.family.ChildLimits?): Unit = unsupported()
    /** A child's [day] ("2026-12-04") so far, every device added up. */
    suspend fun familyDay(userId: String?, profileId: String, day: String): dev.raven.core.family.FamilyDay = unsupported()
    /** This device's total for a child's [day], and tonight's "One more" ([oneMoreMs] long) if taken here; answers the day's total. */
    suspend fun reportFamilyDay(profileId: String, day: String, deviceId: String, watchedMs: Long, usedOneMore: Boolean, oneMoreMs: Long): dev.raven.core.family.FamilyDay = unsupported()
    /** More time for a child's [day] ([minutes]; null: no limits until morning): the signed-in account's own, or [userId]'s for admins. */
    suspend fun giveFamilyTime(userId: String?, profileId: String, day: String, minutes: Int?): dev.raven.core.family.FamilyDay = unsupported()
    /** [userId]'s own display profiles, as their synced settings list them (admins). */
    suspend fun displayProfilesOf(userId: String): List<dev.raven.core.pages.DisplayProfile> = unsupported()

    /** Moves an image of a kind that has several (backdrops) to [newIndex]; 0 is the main one. */
    suspend fun moveImage(itemId: String, type: ImageType, index: Int, newIndex: Int): Unit = unsupported()
    suspend fun downloadRemoteImage(itemId: String, type: ImageType, url: String): Unit = unsupported()
    suspend fun deleteImage(itemId: String, type: ImageType, index: Int?): Unit = unsupported()
    suspend fun uploadImage(itemId: String, type: ImageType, bytes: ByteArray, mimeType: String): Unit = unsupported()
    suspend fun scanAllLibraries(): Unit = unsupported()
    suspend fun tasks(): List<ServerTask> = unsupported()
    /** Replaces the whole schedule of a task; empty: it only runs when started. */
    suspend fun setTaskTriggers(taskId: String, triggers: List<dev.raven.core.admin.TaskTrigger>): Unit = unsupported()
    suspend fun startTask(taskId: String): Unit = unsupported()
    suspend fun stopTask(taskId: String): Unit = unsupported()
    suspend fun activity(limit: Int = 50): List<ActivityEntry> = unsupported()
    suspend fun sessions(): List<ServerSession> = unsupported()
    suspend fun sendMessage(sessionId: String, header: String, text: String): Unit = unsupported()
    suspend fun sessionCommand(sessionId: String, command: SessionCommand): Unit = unsupported()
    suspend fun users(): List<UserAccount> = unsupported()
    suspend fun setPermissions(userId: String, permissions: UserPermissions): Unit = unsupported()
    suspend fun createUser(name: String, password: String): UserAccount = unsupported()
    suspend fun deleteUser(userId: String): Unit = unsupported()
    suspend fun setPassword(userId: String, newPassword: String): Unit = unsupported()

    // ---- Metadata editors (Companion feature `metadata`) ----
    /**
     * Whether the signed-in account may edit [itemId]'s metadata: admins always (nothing asked);
     * a metadata editor when the title's library is in their scope (asked, kept briefly); anyone
     * else, or without the Companion, never.
     */
    suspend fun canEditMetadata(itemId: String): Boolean = false

    /** The accounts with the metadata editor role (admins). */
    suspend fun metadataEditors(): List<dev.raven.core.admin.MetadataEditor> = unsupported()

    /** Gives [userId] the role in [scope]'s libraries, or takes it away (`isEditor = false`) (admins). */
    suspend fun setMetadataEditor(userId: String, scope: dev.raven.core.admin.MetadataEditorScope): Unit = unsupported()

    /** The log of editors' changes, newest first; [before] an entry's id for the page after it (admins). */
    suspend fun metadataEdits(limit: Int = 50, before: String? = null): List<dev.raven.core.admin.MetadataEdit> = unsupported()

    /** Puts a details edit back as it was; refused with the server's reason ([dev.raven.core.admin.MetadataEditRefused]). */
    suspend fun undoMetadataEdit(editId: String): Unit = unsupported()

    // ---- Subtitles from providers ----
    /** Subtitles the server can download for [itemId] in [language] (ISO 639-2, e.g. "eng"). */
    suspend fun searchSubtitles(itemId: String, language: String): List<RemoteSubtitle> = unsupported()
    suspend fun downloadSubtitle(itemId: String, subtitleId: String): Unit = unsupported()

    // ---- Remote control ----
    /** Tells the server this app can be controlled (play, pause, seek, messages) from elsewhere. */
    suspend fun reportCapabilities(): Unit = Unit

    /** Also say this device takes [commands] (the TV: arrows, OK, Back, Home from a phone). */
    fun acceptCommands(commands: List<String>) = Unit

    /** Starts [itemIds] on another client, from [startMs], with these tracks and version when given. */
    suspend fun playOn(
        sessionId: String, itemIds: List<String>, startMs: Long,
        audioIndex: Int? = null, subtitleIndex: Int? = null, mediaSourceId: String? = null,
    ): Unit = unsupported()
    suspend fun seekSession(sessionId: String, positionMs: Long): Unit = unsupported()
    suspend fun sendGeneralCommand(sessionId: String, command: GeneralCommand): Unit = unsupported()

    /** Opens [item] there: a library's page, else its details page (Jellyfin's DisplayContent). */
    suspend fun showOn(sessionId: String, item: MediaItem): Unit = unsupported()

    /** Types [text] into the text field in use there (Jellyfin's SendString). */
    suspend fun typeOn(sessionId: String, text: String): Unit = unsupported()

    /** The signed-in user's sessions on other devices that can be controlled from here (any account type). */
    suspend fun controllableSessions(): List<ServerSession> = unsupported()

    /** Sends this device's playback summary for the household's admin (Companion feature `devices`). */
    suspend fun sendDeviceSummary(summary: dev.raven.core.playback.DeviceSummary): Unit = unsupported()

    /** Every household device's latest summary (admins). */
    suspend fun householdDevices(): List<dev.raven.core.playback.HouseholdDevice> = unsupported()

    /**
     * How the account's other devices on this home network, playing through the HDMI device named
     * [receiver], send their sound (Companion feature `devices`; [dev.raven.core.playback.ReceiverFixes]):
     * this device's own summary left out.
     */
    suspend fun receiverChoices(receiver: String): List<dev.raven.core.playback.SoundChoices> = emptyList()

    /** The Library images overview (Companion feature `imagesurvey`, admins): one library (or all) by core `admin/ImageGuide`. */
    suspend fun imageOverview(ask: dev.raven.core.admin.ImageOverviewAsk): dev.raven.core.admin.ImageOverview = unsupported()

    /** The server's image providers looked at (Companion feature `imageproviders`, admins): sizes they shrink to, and whether each answers. */
    suspend fun imageProvidersCheck(): dev.raven.core.admin.ImageProvidersCheck = unsupported()

    /** Has the server's TMDb plugin fetch [kind] (`ShrunkKind.wire`) at full size from now on. */
    suspend fun fetchFullSize(kind: String): Unit = unsupported()

    /** Saved logos no bigger than TMDb's shrunken sizes, in one library or all. */
    suspend fun shrunkLogos(libraryId: String?): List<dev.raven.core.admin.ShrunkLogo> = unsupported()

    /** Replaces the title's shrunken logo with the original of the same picture; false when TMDb has none that matches. */
    suspend fun restoreLogo(itemId: String): Boolean = unsupported()

    /** What the whole server watched in the last [days] days (0: all of the record), as totals (Companion feature `serverstats`, admins). */
    suspend fun serverStats(days: Int): dev.raven.core.stats.ServerStats = unsupported()

    /** How much of the libraries gets watched, as totals (Companion feature `libraryuse`, admins). */
    suspend fun libraryUse(): dev.raven.core.stats.LibraryUse = unsupported()

    /** How plays of the last [days] days (0: all recorded) were sent and why the server converted, as totals (Companion feature `playbackstats`, admins). */
    suspend fun playbackStats(days: Int): dev.raven.core.stats.PlaybackStats = unsupported()

    /** Free up space (Companion feature `space`, admins): what nobody has watched for a long time and nobody is keeping, biggest first. */
    suspend fun spaceOverview(ask: dev.raven.core.admin.SpaceAsk): dev.raven.core.admin.SpaceOverview = unsupported()

    /**
     * Deletes a title of [spaceOverview] and its files for good, if it could still go by [age] (the
     * server checks again); else [dev.raven.core.admin.SpaceRefused].
     */
    suspend fun deleteForSpace(itemId: String, age: dev.raven.core.admin.SpaceAge): Unit = unsupported()

    /** Unwanted tracks (Companion feature `unwantedtracks`, admins): the rules for which tracks to keep. Tracks are removed only by the server's own scheduled task, never by a call here. */
    suspend fun trackRules(): dev.raven.core.admin.TrackRules = unsupported()

    suspend fun saveTrackRules(rules: dev.raven.core.admin.TrackRules): Unit = unsupported()

    /** What the rules would do to each file of a film, an episode or a season; a [dev.raven.core.words.WordsException] says why it can't be told. */
    suspend fun previewUnwantedTracks(itemId: String): List<dev.raven.core.admin.FilePlan> = unsupported()

    /** What the server's two tasks for unwanted tracks may do. */
    suspend fun trackTasks(): dev.raven.core.admin.TrackTasks = unsupported()

    suspend fun saveTrackTasks(tasks: dev.raven.core.admin.TrackTasks): Unit = unsupported()

    /** The check going or the last one, with [limit] of its files in [state] (null: any) from [start]; null when there never was one. */
    suspend fun trackDryRun(state: dev.raven.core.admin.PlanState? = null, start: Int = 0, limit: Int = dev.raven.core.admin.TrackDryRun.PAGE): dev.raven.core.admin.TrackDryRun? = unsupported()

    /** Removing tracks, going or last done, and the files changed. */
    suspend fun trackRemovals(): dev.raven.core.admin.TrackRemovals = unsupported()

    /** Saves how much room removing tracks may take. */
    suspend fun saveTrackSpace(space: dev.raven.core.admin.TrackSpace): dev.raven.core.admin.TrackRemovals = unsupported()

    /** Deletes the removed tracks kept for undoing. */
    suspend fun deleteRemovedTracks(): dev.raven.core.admin.TrackRemovals = unsupported()

    /** Starts putting a changed file's tracks back; [trackRemovals] says how far it is. */
    suspend fun undoTrackRemoval(id: String): dev.raven.core.admin.TrackRemovals = unsupported()

    /** Forgets one device's summary. */
    suspend fun forgetHouseholdDevice(userId: String, deviceId: String): Unit = unsupported()

    /** Asks one household device to run its checks (admins; Companion feature `devices`). */
    suspend fun askCheckup(userId: String, deviceId: String): Unit = unsupported()

    /** When an admin last asked this device to run its checks (ms), if ever. */
    suspend fun checkupAsked(): Long? = null

    /** Files a problem report for the household's admins (Companion feature `reports`): the number it's kept under. */
    suspend fun sendProblemReport(post: dev.raven.core.diagnostics.ProblemReportPost): String = unsupported()

    /** The kept problem reports, newest first (admins). */
    suspend fun problemReports(): List<dev.raven.core.diagnostics.ProblemReportSummary> = unsupported()

    /** One kept problem report whole, marked read (admins). */
    suspend fun problemReport(number: String): dev.raven.core.diagnostics.FiledReport = unsupported()

    /** Forgets one kept problem report (admins). */
    suspend fun forgetProblemReport(number: String): Unit = unsupported()

    /** The Companion plugin's TV and receiver check clips (empty without the plugin). */
    suspend fun checkClips(): List<dev.raven.core.playback.CheckClip> = emptyList()

    /** Where to stream a check clip (with [authorizationHeader]). */
    fun checkClipUrl(id: String): String? = null

    /**
     * The hardest file to decode in each of [codecs] that the user can see (Companion feature
     * `formats`; empty without it), for the device check's software-decoding test.
     */
    suspend fun heaviestFiles(codecs: Collection<String>): List<dev.raven.core.playback.HeaviestFile> = emptyList()

    /**
     * A file for each sound codec in [codecs] that the user can see, one they've watched first
     * (Companion feature `formats`; empty without it), for the sound timing check.
     */
    suspend fun soundFiles(codecs: Collection<String>): List<dev.raven.core.playback.SoundFile> = emptyList()

    /** A video file as it is (seekable, with [authorizationHeader]), for the device check to play a stretch of. */
    fun videoFileUrl(itemId: String): String? = null

    /** What the server does with this device's stream now; with the Companion, each part as it really is (for [playSessionId]). */
    suspend fun serverConversion(playSessionId: String? = null): dev.raven.core.playback.ServerConversion? = null

    /**
     * How the server converts (graphics chip or processor, what it may encode to, tone-mapping):
     * from the Companion ([withCompanion]) for anyone, else the server's own settings for an admin;
     * null when neither can say.
     */
    suspend fun serverEncoders(withCompanion: Boolean = false): dev.raven.core.playback.ServerEncoders? = null

    /** Switches the audio or subtitles (-1: off) playing on another device. */
    suspend fun setSessionTrack(sessionId: String, kind: dev.raven.core.model.StreamKind, index: Int): Unit = unsupported()

    /** A message telling Jellyfin's Chromecast receiver to play [play] (null: not signed in, or casting unsupported). */
    fun castPlay(play: dev.raven.core.cast.CastPlay): String? = null

    /** A control message for Jellyfin's Chromecast receiver; [value] is the seek position (ms) or volume (0–100). */
    fun castCommand(command: dev.raven.core.cast.CastCommand, value: Long? = null): String? = null

    /** What a message from the receiver says about playback, if anything. */
    fun castStatus(message: String): dev.raven.core.cast.CastStatus? = null

    /** This app's device id on the server, to leave it out of "play on" lists. */
    val deviceId: String? get() = null

    /** Live events from the server while signed in (remote control, library and watch changes). */
    fun events(): Flow<ServerEvent> = kotlinx.coroutines.flow.emptyFlow()

    /**
     * Watch-state changes as they come in over [events] (while the app is connected), for pages that
     * hold titles of their own (library grids) to put the marks right where they are.
     */
    fun watchChanges(): Flow<ServerEvent.UserDataChanged> = kotlinx.coroutines.flow.emptyFlow()

    /** The show and season each of [ids] is in (episodes; nothing for the rest), for the marks on their posters. */
    suspend fun parentIds(ids: List<String>): Map<String, List<String>> = emptyMap()

    // ---- Live TV ----
    /** Whether the server has Live TV set up for this user. */
    suspend fun liveTvAvailable(): Boolean = false

    /** Channels (playable items) with what's on now. */
    suspend fun liveChannels(): List<dev.raven.core.livetv.LiveChannel> = unsupported()

    /** Programmes on [channelIds] overlapping [fromMs, toMs). */
    suspend fun guide(channelIds: List<String>, fromMs: Long, toMs: Long): List<dev.raven.core.livetv.TvProgram> = unsupported()
    suspend fun recordings(): List<MediaItem> = unsupported()
    suspend fun record(programId: String): Unit = unsupported()
    suspend fun cancelRecording(timerId: String): Unit = unsupported()

    // ---- Music ----
    /** An album's tracks in disc and track order. */
    suspend fun albumTracks(albumId: String): List<MediaItem> = unsupported()

    /** An artist's albums, newest first. */
    suspend fun artistAlbums(artistId: String): List<MediaItem> = unsupported()

    /** A music library's album artists, by name, a page at a time, with the total. */
    suspend fun albumArtists(libraryId: String, startIndex: Int, limit: Int): Pair<List<MediaItem>, Int> = unsupported()

    /** Endless-radio style: tracks like a track, album or artist. */
    suspend fun instantMix(itemId: String): List<MediaItem> = unsupported()

    // ---- Collections and playlists ----
    /** Makes a collection (box set) of [itemIds]; returns its id. Needs collection permission. */
    suspend fun createCollection(name: String, itemIds: List<String>): String = unsupported()
    suspend fun addToCollection(collectionId: String, itemIds: List<String>): Unit = unsupported()
    suspend fun removeFromCollection(collectionId: String, itemIds: List<String>): Unit = unsupported()

    /** Makes a playlist of [itemIds] (audio or video); returns its id. */
    suspend fun createPlaylist(name: String, itemIds: List<String>, audio: Boolean = false): String = unsupported()
    /** Whether the server lets the user change [playlistId]: its maker, or someone it was shared with to edit (an admin only as one of those). */
    suspend fun canEditPlaylist(playlistId: String): Boolean = true
    suspend fun renamePlaylist(playlistId: String, name: String): Unit = unsupported()
    suspend fun addToPlaylist(playlistId: String, itemIds: List<String>): Unit = unsupported()

    /** Removes entries by [MediaItem.playlistEntryId] (one item can be in a playlist more than once). */
    suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>): Unit = unsupported()
    suspend fun movePlaylistItem(playlistId: String, entryId: String, newIndex: Int): Unit = unsupported()

    /** Deletes a playlist or collection (not media files). */
    suspend fun deleteList(itemId: String): Unit = unsupported()

    /** Episodes most recently added to the server, newest first, with [MediaItem.dateAddedMs]. */
    suspend fun recentEpisodes(limit: Int = 50): List<MediaItem> = unsupported()

    /** Series this user follows: favourites, and shows they're partway through (Next Up). */
    suspend fun followedSeries(): Set<String> = unsupported()

    /** The signed-in account's settings kept on the server (languages, permissions...), and the server's details. */
    suspend fun serverSettings(): dev.raven.core.account.ServerSettings = unsupported()

    /** Series this user has watched any of (an episode or more). */
    suspend fun watchedSeries(): Set<String> = unsupported()

    /** Signs in another device that shows a Quick Connect [code], as this user. */
    suspend fun authorizeQuickConnect(code: String): Unit = unsupported()

    // ---- SyncPlay (watch together) ----
    /** Groups this user can join. */
    // ---- Raven Companion (server plugin) ----

    /** People a script can be shared with; [name] finds one exactly (including hidden accounts). */
    suspend fun sharingUsers(name: String? = null): List<dev.raven.core.writing.UserRef> = unsupported()

    /** Scripts shared with or by this user. */
    suspend fun sharedScripts(): List<dev.raven.core.writing.SharedScriptInfo> = unsupported()

    /** Shares [text] as a new script owned by this user, with [members] invited. */
    suspend fun createSharedScript(text: String, members: List<String>, records: List<dev.raven.core.writing.story.RecordChange> = emptyList()): dev.raven.core.writing.SharedScriptDoc = unsupported()

    /** A shared script's text now; throws [dev.raven.core.writing.ScriptUnavailable] when it's not shared with this user. */
    suspend fun sharedScript(id: String): dev.raven.core.writing.SharedScriptDoc = unsupported()

    /** Sets who a script is shared with (its owner only). */
    suspend fun setScriptMembers(id: String, members: List<String>): dev.raven.core.writing.SharedScriptInfo = unsupported()

    /** Stops sharing a script with this user (they keep their own copy). */
    suspend fun leaveSharedScript(id: String): Unit = unsupported()

    /** Deletes a shared script for everyone (its owner only; everyone keeps their own copy). */
    suspend fun deleteSharedScript(id: String): Unit = unsupported()

    /** Sends a change made on [baseVersion]; taken only when that's still the latest version. */
    suspend fun sendScriptEdit(id: String, editId: String, baseVersion: Long, op: dev.raven.core.writing.TextOperation, cursor: Int?): dev.raven.core.writing.ScriptEditResult = unsupported()

    /**
     * Changes after [after] and who else is here, waiting up to [waitMs] when nothing has
     * happened since [seen]. Throws [dev.raven.core.writing.ScriptTooFarBehind] when those changes are gone.
     */
    suspend fun scriptEdits(id: String, after: Long, seen: Long?, waitMs: Int): dev.raven.core.writing.ScriptEditsPage = unsupported()

    /** Sends story data changes (they never wait on the version: each field takes the latest value). */
    suspend fun sendScriptRecords(id: String, editId: String, baseVersion: Long, records: List<dev.raven.core.writing.story.RecordChange>): dev.raven.core.writing.ScriptEditResult = unsupported()

    /** The full history of a shared script's changes from [from] on, oldest first. */
    suspend fun scriptLog(id: String, from: Long, limit: Int = 2_000): List<dev.raven.core.writing.ScriptEdit> = unsupported()

    /** A shared script as it was at [version] (text and story data). */
    suspend fun scriptAt(id: String, version: Long): dev.raven.core.writing.SharedScriptDoc = unsupported()

    /** Says where this user's cursor is in a shared script. */
    /** Where this user's cursor is in shared script [id], and what they share while [reading] it together (core `ReadingPresence`, never kept). */
    suspend fun sendScriptPresence(id: String, cursor: Int, version: Long, reading: String? = null): Unit = unsupported()

    /** The Raven Companion plugin on this server, or null when it isn't installed. */
    suspend fun companion(): dev.raven.core.companion.CompanionInfo? = null

    /** Whether the Companion is there with [feature], from what's known already where it was asked a few minutes ago at most. */
    suspend fun companionOffers(feature: String): Boolean = companion()?.features?.contains(feature) == true

    /** Where the Companion plugin's own updates stand (admins; feature `updates`). */
    suspend fun companionUpdates(): dev.raven.core.companion.CompanionUpdates = unsupported()

    /** Asks the Companion to look for a newer version of itself now and install it (admins). */
    suspend fun checkCompanionUpdates(): dev.raven.core.companion.CompanionUpdates = unsupported()

    /**
     * Restarts the server to finish the Companion's waiting update (admins). Fails with
     * [dev.raven.core.companion.RestartRefused] when nothing is waiting or something is playing.
     */
    suspend fun restartForCompanionUpdate(): Unit = unsupported()

    /** Whether this user is private (Companion feature "partners"). */
    /** How often the user finished [itemId] on their own, from their diary (Companion feature `diarywatches`); null without it. */
    suspend fun ownWatches(itemId: String): dev.raven.core.diary.OwnWatches? = null

    /** The user's watch diary between two moments (either open), newest first (Companion feature `diary`). */
    suspend fun diary(fromMs: Long? = null, toMs: Long? = null): List<dev.raven.core.diary.DiaryEntry> = unsupported()

    /** Adds a watch by hand. */
    suspend fun logWatch(itemId: String, watchedAtMs: Long? = null, rating: Int? = null, note: String? = null): dev.raven.core.diary.DiaryEntry = unsupported()

    /** Changes a diary entry: rating (null keeps, 0 clears), note (null keeps, "" clears), date (null keeps). */
    suspend fun editDiary(id: String, rating: Int? = null, note: String? = null, watchedAtMs: Long? = null): dev.raven.core.diary.DiaryEntry = unsupported()

    suspend fun deleteDiary(id: String): Unit = unsupported()

    /** Lines said in films and episodes the user can see (Companion feature `lines`). */
    suspend fun searchLines(query: String, limit: Int = 40): List<dev.raven.core.lines.SpokenLine> = emptyList()

    /** Everything said in [itemId], songs left out, in [language] where the Companion has it (feature `titlelines`); null without it. */
    suspend fun titleLines(itemId: String, language: String?): List<dev.raven.core.playback.Cue>? = null

    suspend fun privacy(): dev.raven.core.partners.Privacy = unsupported()

    /** Makes this user private, or not (an admin's choice still holds). */
    suspend fun setPrivacy(private: Boolean): dev.raven.core.partners.Privacy = unsupported()

    /** People this user can ask to be watch partners: not private, not themselves. */
    suspend fun partnerPeople(): List<dev.raven.core.writing.UserRef> = unsupported()

    /** The user's watch groups, invites to answer and invites waiting. */
    suspend fun partners(): dev.raven.core.partners.PartnersInfo = unsupported()

    /**
     * The user's groups whose schedule could ask about [itemId] as it plays, each with only the titles
     * that hold it, their parts in [dev.raven.core.partners.GroupTitle.order]: play waits for it, and
     * [partners] reads every title of every group. Null: this server can't say.
     */
    suspend fun partnersPlaying(itemId: String): List<dev.raven.core.partners.WatchGroup>? = null

    /**
     * Tells [listener] each time [partners] is read, by anyone (Home's Watching together row reads
     * it as it loads), so what a card tap checks against (an invite?) is never older than the row.
     */
    fun onPartnersLoaded(listener: (dev.raven.core.partners.PartnersInfo) -> Unit) {}

    /** Tells [listener] when this app changed the user's playlists (made one, added or removed titles). */
    fun onPlaylistsChanged(listener: () -> Unit) {}

    /**
     * Invites someone to watch together: a listed person by id, or anyone by exact user name;
     * into one of the user's groups ([groupId], which carries its titles) or a new one for
     * [titles] (else the one title [seriesId]). Always "sent".
     */
    suspend fun askPartner(
        toUserId: String?, toName: String?, seriesId: String, seriesName: String, groupId: String? = null,
        /** A new group's schedule (accepting agrees to it); ignored when inviting into a group. */
        schedule: dev.raven.core.partners.GroupSchedule? = null,
        /** A new group's titles (Companion feature `groupwatch`; older servers take [seriesId] alone). */
        titles: List<dev.raven.core.partners.GroupTitle>? = null,
        /** Invites sent together for one new group share it (Companion feature `invitebatch`): they all end up in one group. */
        batch: String? = null,
        /** What a new group is called to begin with (Companion feature `invitename`); null: it goes by its people. */
        name: String? = null,
    ): dev.raven.core.partners.OutgoingRequest = unsupported()

    /** Adds a title to one of the user's groups (Companion feature `groupwatch`; any member may). */
    suspend fun addGroupTitle(groupId: String, titleId: String, name: String): Unit = unsupported()

    /** Names one of the user's groups for everyone in it (Companion feature `groupnames`; any member may); empty takes its name away. */
    suspend fun renameGroup(groupId: String, name: String): Unit = unsupported()

    /** Removes a title from one of the user's groups (any member may; a group keeps at least one). */
    suspend fun removeGroupTitle(groupId: String, titleId: String): Unit = unsupported()

    /**
     * Marks [itemIds] watched (or, [watched] false, not) for the user in each of [groupIds]' own
     * records (Companion feature `groupwatch`): what a playback counted for
     * ([dev.raven.core.partners.WatchPartners.countingFor]), "All groups where it's next", or a
     * mark by hand. Never the user's own watched state nor anyone else's. Returns the groups marked.
     */
    suspend fun markForGroups(groupIds: List<String>, itemIds: List<String>, watched: Boolean = true): List<String> = unsupported()

    /**
     * Where the user stopped [itemId] watching it for group [groupId] (from the group's card; 0
     * clears it): the group's own resume point, apart from Jellyfin's (Companion feature `groupresume`).
     */
    suspend fun setGroupResume(groupId: String, itemId: String, positionMs: Long): Unit = unsupported()

    /** Passes the break after [afterId] in one of group [groupId]'s playlists for everyone in it, or brings it back (Companion feature `groupbreaks`). */
    suspend fun passGroupBreak(groupId: String, afterId: String, passed: Boolean): Unit = unsupported()

    /** Tells the server live (SyncPlay) session [sessionId] was started for group [groupId] ("Start a Live Group Session"), so what it plays counts for the group. */
    suspend fun sessionForGroup(groupId: String, sessionId: String): Unit = unsupported()

    // ---- Live Group Sessions (Companion feature `sessions`): every answer carries the server's clock ----

    /** The Live Group Sessions under way in the user's groups. */
    suspend fun watchSessions(): List<dev.raven.core.partners.GroupWatchSession> = emptyList()

    /** Asks to watch together the user should see: open ones in their groups, and their own lately (Companion feature `asks`). */
    suspend fun watchAsks(): List<dev.raven.core.partners.WatchAsk> = emptyList()

    /** Asks [groupId] to start a Live Group Session of [itemId], now (0) or 15, 30 or 60 minutes later. */
    suspend fun askToWatch(groupId: String, itemId: String, laterMinutes: Int): dev.raven.core.partners.WatchAsk = unsupported()

    /** "Start it" ([take]: the user hosts it; the first one wins) or Not now. */
    suspend fun answerAsk(askId: String, take: Boolean): dev.raven.core.partners.WatchAsk = unsupported()

    /** The asker calls it off. */
    suspend fun cancelAsk(askId: String): Unit = unsupported()

    // Movie nights (Companion feature `nights`, docs/features/partners.md "Movie night").
    /** The nights the user hosts, is in, or is asked to join. */
    suspend fun movieNights(): List<dev.raven.core.nights.ServerNight> = emptyList()

    /** Starts a night on this device (ending any other of the user's), with what guests may add. */
    suspend fun startNight(rules: dev.raven.core.nights.GuestRules?): dev.raven.core.nights.ServerNight = unsupported()

    suspend fun night(id: String): dev.raven.core.nights.ServerNight = unsupported()

    /** The host: who's here of the accounts signed in on this device (others are left out without a word). */
    suspend fun nightHere(id: String, userIds: List<String>): dev.raven.core.nights.ServerNight = unsupported()

    /** The host: asks people from their watch groups to join from their phones. */
    suspend fun nightAsk(id: String, userIds: List<String>): dev.raven.core.nights.ServerNight = unsupported()

    /** Someone asked: join (the night as they now see it) or not (null). */
    suspend fun answerNight(id: String, join: Boolean): dev.raven.core.nights.ServerNight? = unsupported()

    suspend fun leaveNight(id: String): Unit = unsupported()

    /** The host: [itemIds] narrowed for everyone in the night, the host included, by [watched] (and what anyone has yet to reach in a playlist or collection they are partway through). */
    suspend fun narrowNight(id: String, itemIds: List<String>, watched: dev.raven.core.nights.WatchedBefore): dev.raven.core.nights.NarrowedDeal = unsupported()

    /** The host: tonight's three (votes start again). */
    suspend fun setNightPicks(id: String, itemIds: List<String>): dev.raven.core.nights.ServerNight = unsupported()

    suspend fun voteInNight(id: String, itemId: String): dev.raven.core.nights.ServerNight = unsupported()

    suspend fun addToNight(id: String, itemId: String): dev.raven.core.nights.ServerNight = unsupported()

    suspend fun upInNight(id: String, itemId: String, up: Boolean): dev.raven.core.nights.ServerNight = unsupported()

    /** The host: takes [itemId] out of tonight's queue. */
    suspend fun removeFromNight(id: String, itemId: String): dev.raven.core.nights.ServerNight = unsupported()

    /** The host: removes a guest, with what they added and their votes. */
    suspend fun removeNightGuest(id: String, guestId: String): dev.raven.core.nights.ServerNight = unsupported()

    suspend fun setGuestRules(id: String, rules: dev.raven.core.nights.GuestRules): dev.raven.core.nights.ServerNight = unsupported()

    /** The host ends it for everyone. */
    suspend fun endNight(id: String): Unit = unsupported()

    /** The guests' page for [code] on this server (what the TV's QR code holds), or null without a server. */
    fun nightGuestUrl(code: String): String? = null

    /** Starts a Live Group Session of [groupId] on [itemId] (or joins the group's live one); the group's open apps are told at once. */
    suspend fun startWatchSession(groupId: String, itemId: String, startMs: Long = 0): dev.raven.core.partners.SessionJoin = unsupported()

    /** [startWatchSession], gathering for [gatherMinutes] before it starts by itself (started from a phone's remote). */
    suspend fun startWatchSession(groupId: String, itemId: String, startMs: Long, gatherMinutes: Int): dev.raven.core.partners.SessionJoin =
        startWatchSession(groupId, itemId, startMs)

    /** One Live Group Session as the user sees it. */
    suspend fun watchSession(sessionId: String): dev.raven.core.partners.GroupWatchSession = unsupported()

    /** Joins a Live Group Session (together while it gathers; later at where the group is, or from the beginning: [fromStart]). */
    suspend fun joinWatchSession(sessionId: String, fromStart: Boolean = false): dev.raven.core.partners.SessionJoin = unsupported()

    /** The starter's "Start now": the countdown starts without waiting for the rest. */
    suspend fun startWatchSessionNow(sessionId: String): dev.raven.core.partners.GroupWatchSession = unsupported()

    /** Where this player is (every 10 s, and at once with [event] "pause"/"play"/"seek"). */
    suspend fun reportWatchSession(sessionId: String, positionMs: Long, paused: Boolean, event: String? = null, program: Int = 0): dev.raven.core.partners.GroupWatchSession = unsupported()

    /** Tunes in to an ordinary channel live with a group, where it has got to (or joins the group's live session). */
    suspend fun startChannelSession(groupId: String, channelId: String): dev.raven.core.partners.SessionJoin = unsupported()

    /** This player finished [program] of a channel's session: on to the next with the group (not joined any more: nothing follows). */
    suspend fun nextInWatchSession(sessionId: String, program: Int): dev.raven.core.partners.SessionJoin = unsupported()

    /**
     * This player finished part [program] of session [sessionId], and the user chose that it goes on with
     * [runId] ([dev.raven.core.partners.GroupWatchSession.choosing]): the session on its next part (or
     * on what someone else chose first), with where to start.
     */
    suspend fun continueWatchSession(sessionId: String, program: Int, runId: String): dev.raven.core.partners.SessionJoin = unsupported()

    /** Leaves a Live Group Session (the last one out ends it). */
    suspend fun leaveWatchSession(sessionId: String): Unit = unsupported()

    /** The starter ends the Live Group Session for everyone. */
    suspend fun endWatchSession(sessionId: String): Unit = unsupported()

    /** Asks the group to change its schedule; it takes effect once more than half the group agrees (both, in a pair). */
    suspend fun proposeSchedule(groupId: String, schedule: dev.raven.core.partners.GroupSchedule): Unit = unsupported()

    /** A yes or no to the group's waiting schedule change. */
    suspend fun voteSchedule(groupId: String, changeId: String, yes: Boolean): Unit = unsupported()

    /** The group's next (or current) watch party (Companion feature `party`); null when it has no party time. One quick request. */
    suspend fun watchParty(groupId: String): dev.raven.core.partners.WatchParty? = null

    /** The next session of the group plays the title [groupId] names ([dev.raven.core.partners.GroupIds]), for that session only; any member may choose. */
    suspend fun partyTitle(groupId: String): dev.raven.core.partners.WatchParty? = unsupported()

    /** What the group's next session could play instead, watched already or not (Companion feature [dev.raven.core.partners.SessionTitles.PARTS]). */
    suspend fun partyChoices(groupId: String): List<dev.raven.core.partners.PartyOption> = unsupported()

    /** The group's next session plays [partId] of the title [runId] names, for that session only; any member may choose. */
    suspend fun partyPart(runId: String, partId: String): dev.raven.core.partners.WatchParty? = unsupported()

    /** Pushes tonight's watch party back: 15 minutes at once (once per person per night), 30 or 60 asks the group. Returns the party now. */
    suspend fun partyLater(groupId: String, minutes: Int): dev.raven.core.partners.WatchParty? = unsupported()

    /** Asks the group to skip tonight's watch party ("Not tonight"); if it doesn't pass, the user can't make it. */
    suspend fun partySkip(groupId: String): dev.raven.core.partners.WatchParty? = unsupported()

    /** The user can't make tonight's watch party ([cant] false: can after all). */
    suspend fun partyCantMake(groupId: String, cant: Boolean): dev.raven.core.partners.WatchParty? = unsupported()

    /** A yes or no to tonight's postponement or "Not tonight" request. */
    suspend fun partyVote(groupId: String, requestId: String, yes: Boolean): dev.raven.core.partners.WatchParty? = unsupported()

    /** Joins tonight's watch party: the first to join starts it ([dev.raven.core.partners.PartyJoin.start]). */
    suspend fun partyJoin(groupId: String): dev.raven.core.partners.PartyJoin = unsupported()

    /** The starter tells the others' apps which live (SyncPlay) group tonight's watch party is. */
    suspend fun partySession(groupId: String, sessionId: String): Unit = unsupported()

    suspend fun acceptPartner(requestId: String): dev.raven.core.partners.WatchGroup = unsupported()
    suspend fun declinePartner(requestId: String): Unit = unsupported()
    suspend fun cancelPartnerRequest(requestId: String): Unit = unsupported()

    /** Leaves a watch group (one left with a single person ends). */
    suspend fun leaveGroup(groupId: String): Unit = unsupported()

    /** A watch group's own numbers, for someone in it (Companion feature `groupstats`). */
    suspend fun groupStats(groupId: String): dev.raven.core.stats.GroupStats = unsupported()

    /** Where the other members of the user's groups on a show are (empty: none, or no Companion plugin). */
    /**
     * Scenes in [itemId]'s credits as the server found them (Companion feature `credits`, its
     * nightly "Find scenes in the credits"): empty = checked, none; null = not checked yet.
     */
    suspend fun serverCreditScenes(itemId: String): List<dev.raven.core.playback.CreditSkip>? = null

    /**
     * The black bars inside [itemId]'s video as the server measured them (Companion feature `bars`,
     * read with its nightly "Find scenes in the credits", or soon after a first play): 0 and 0 for
     * none; null when not measured yet, too dark to say, or no plugin.
     */
    suspend fun serverBars(itemId: String): dev.raven.core.playback.Letterbox? = null

    /**
     * How [itemId]'s dialogue sits in its mix, as the Companion measured it overnight (feature `mix`,
     * "Measure the dialogue mix"): null when not measured yet, or no plugin.
     */
    suspend fun mixReport(itemId: String): dev.raven.core.playback.MixReport? = null

    /**
     * The Companion's Credits check for [itemId] (feature `creditsreport`, admins): what its credits
     * reader decided and the features of every frame it read; `reading` while it reads the title.
     */
    suspend fun creditsReport(itemId: String): dev.raven.core.playback.CreditsReport = unsupported()

    /** The skip marks overview by library (Companion feature `skips`, admins). */
    suspend fun skipOverview(libraryId: String? = null): dev.raven.core.companion.SkipOverview = unsupported()

    /** The libraries the skip marks overview counts, nothing counted yet (Companion feature `skipslibraries`, admins). */
    suspend fun skipLibraries(): List<dev.raven.core.companion.SkipLibraryName> = unsupported()

    /** [libraryId]'s shows and films by name, nothing counted, filtered by [query] (Companion feature `skipslibraries`, admins). */
    suspend fun skipNames(libraryId: String, query: String?): List<dev.raven.core.companion.SkipTitleName> = unsupported()

    /** What each of [libraryId]'s shows and films has had found, only those with something (Companion feature `skipslibraries`, admins). */
    suspend fun skipFinds(libraryId: String): List<dev.raven.core.companion.SkipFinds> = unsupported()

    /**
     * Shows and films with their skip marks (feature `skips`, admins), in [libraryId] or all,
     * filtered by [query]; [gaps] puts those missing the most first.
     */
    suspend fun skipTitles(libraryId: String?, query: String?, gaps: Boolean): List<dev.raven.core.companion.SkipTitle> = unsupported()

    /** A show (also for one of its seasons or episodes) or film, episode by episode (feature `skips`, admins). */
    suspend fun skipDetail(itemId: String): dev.raven.core.companion.SkipDetail = unsupported()

    /** Why [seriesId]'s season [season] episodes have no intro: the closest shared sound (feature `skips`, admins). */
    suspend fun skipHints(seriesId: String, season: Int?): List<dev.raven.core.companion.SkipHint> = unsupported()

    /** Checks a show or film's skip marks again now, on the server, in the background (feature `skips`, admins). */
    suspend fun checkSkipsNow(itemId: String): Unit = unsupported()

    /** Files whose timing can put sound and picture out of step (Companion feature `timing`, admins; empty without it). */
    suspend fun fileTimingIssues(): List<dev.raven.core.diagnostics.FileTiming> = emptyList()

    /** Invites people (from [partnerPeople]) to join watch-together group [groupId] (Companion feature `together`); always "sent". */
    suspend fun inviteToWatch(groupId: String, userIds: List<String>, itemId: String?, itemName: String?): Unit = unsupported()

    /** The signed-in user's open watch-together invites, newest first. */
    suspend fun watchInvites(): List<dev.raven.core.partners.WatchInvite> = emptyList()

    /** Dismisses an invite (joined or turned down). */
    suspend fun dismissWatchInvite(id: String): Unit = unsupported()

    suspend fun partnerProgress(seriesId: String): List<dev.raven.core.partners.PartnerProgress> = emptyList()

    /** Counts an episode in the group's record for the user and the rest of the group (who watched it with them); returns who it counted for. */
    suspend fun watchedTogether(itemId: String, groupId: String): List<String> = unsupported()

    /**
     * "Watching in the same room" (Companion feature `grouprecord`): the user watched [itemIds] (parts
     * of group [groupId]'s title) with [present] (members of the group; the user counts as there).
     * They count in the group's own record for everyone there (nobody's own watched state
     * changes). The server refuses anyone who isn't in the group.
     * Returns who it counted for, the user included.
     */
    suspend fun watchedWithGroup(groupId: String, itemIds: List<String>, present: List<String>): List<String> = unsupported()

    /** The household's channels this user can watch (Companion feature "channels"); admins see all. */
    suspend fun houseChannels(): List<dev.raven.core.channels.HouseChannel> = unsupported()

    /** Every channel's programs between [fromMs] and [toMs], as the user would watch them alone or with [groupId]. */
    suspend fun channelGuide(fromMs: Long, toMs: Long, groupId: String? = null): List<dev.raven.core.channels.ChannelGuide> = unsupported()

    /**
     * Tuning in to a channel alone: the program on now, or at [fromMs], or the next one once [after] has ended; what it plays
     * is chosen for the user. In a show, a film series or a playlist it's never a title further on than they've got
     * to on this channel. One at a time, since what follows depends on what was watched to its end; null when there's nothing for them.
     */
    suspend fun tuneChannel(channelId: String, fromMs: Long? = null, after: dev.raven.core.channels.ChannelPlaying? = null): dev.raven.core.channels.ChannelProgram? = unsupported()

    /** What the user has a place in on their channels, alone or with [groupId]. */
    suspend fun channelPlaces(groupId: String? = null): List<dev.raven.core.channels.ChannelPlace> = emptyList()

    /** The show, film series or list [itemId] is in starts from its beginning again for the user on this channel, alone or with [groupId]; nowhere else. */
    suspend fun startChannelOver(channelId: String, itemId: String, groupId: String? = null): Unit = unsupported()

    /** Saves a channel (admins); a new one when its id is empty. [startOver]: every show from its beginning. */
    suspend fun saveChannel(channel: dev.raven.core.channels.HouseChannel, startOver: Boolean = false): dev.raven.core.channels.HouseChannel = unsupported()

    suspend fun deleteChannel(channelId: String): Unit = unsupported()

    /** Whether the Companion makes channels from the library; null where it can't. */
    suspend fun automaticChannels(): Boolean? = null

    /** Turns that on, making them at once (deleted ones too), or off, removing them (admins). */
    suspend fun setAutomaticChannels(on: Boolean): Unit = unsupported()

    /**
     * [itemId] is about to play on a channel: it moves the user's place there, kept by the Companion, and
     * their own state from before ([before]) is put back when it stops. Nothing without a Companion that does.
     */
    suspend fun keepChannelState(itemId: String, channelId: String, before: dev.raven.core.model.UserState) {}

    /**
     * The broadcast schedule of [titleId] (a playlist, collection or show) starting in [startYear], as far
     * as the user can watch it (Companion feature [dev.raven.core.playlists.BroadcastSchedule.FEATURE]; null without it).
     */
    suspend fun broadcastSchedule(titleId: String, startYear: Int): dev.raven.core.playlists.BroadcastSchedule? = null

    /**
     * Chat messages in a watch-together group after [after] (-1: the recent ones), waiting up to
     * [waitMs] for one when there are none (long polling). Throws [dev.raven.core.companion.ChatForbidden]
     * when this user isn't watching in the group.
     */
    suspend fun chatMessages(groupId: String, after: Long, waitMs: Int): dev.raven.core.companion.ChatPage = unsupported()

    /** Sends a message to a group's chat; throws [dev.raven.core.companion.ChatRejected] with the reason. */
    suspend fun sendChat(groupId: String, kind: dev.raven.core.companion.ChatKind, text: String, positionMs: Long?): dev.raven.core.companion.ChatMessage = unsupported()

    suspend fun syncPlayGroups(): List<dev.raven.core.syncplay.SyncPlayGroup> = unsupported()
    suspend fun syncPlayCreate(name: String): Unit = unsupported()
    suspend fun syncPlayJoin(groupId: String): Unit = unsupported()
    suspend fun syncPlayLeave(): Unit = unsupported()
    suspend fun syncPlay(request: dev.raven.core.syncplay.SyncPlayRequest): Unit = unsupported()

    /** The server's clock, for keeping a group in step. */
    suspend fun serverTime(): dev.raven.core.syncplay.ServerTimeSample = unsupported()

    // ---- Custom rows ----
    /** Items matching a saved search, for custom rows. */
    suspend fun queryItems(query: ItemQuery): List<MediaItem> = unsupported()

    /** One page of a query ([ItemQuery.limit] is ignored), with how many match in all (as [libraryPage]: -1 on a later full page). */
    suspend fun queryPage(query: ItemQuery, startIndex: Int, limit: Int): Pair<List<MediaItem>, Int> = unsupported()

    /** A collection's (box set's) items. */
    suspend fun collectionItems(collectionId: String): List<MediaItem> = unsupported()

    /**
     * Everything the user has finished (films, episodes, songs), most recent first, with when they
     * last played each and how often: for watching stats. At most [max] items.
     */
    suspend fun watchHistory(max: Int = 20_000): List<MediaItem> = emptyList()

    /** A song's lyrics (timed or plain), or null when it has none. */
    suspend fun lyrics(itemId: String): dev.raven.core.music.Lyrics? = null

    /**
     * A found image's width, height and whether it can be see-through, read from the start of its
     * file (Fanart.tv and some other providers give no size; none say whether a logo is a
     * transparent PNG), or null when it can't be read. Asked of the image's own address with
     * nothing of the user's or the server's sent; each address read once.
     */
    suspend fun remoteImageFacts(url: String): dev.raven.core.admin.ImageFacts? = null

    /** The directors and writers of [ids] (other credits left out), in one request: for Collage's lines. */
    suspend fun crewOf(ids: List<String>): Map<String, List<dev.raven.core.model.Person>> = emptyMap()

    /** The actors of [ids] (their people ids, in billing order), in one request: for Catch up's choice of titles. */
    suspend fun castOf(ids: List<String>): Map<String, List<String>> = emptyMap()

    /** The collections (box sets) [itemId] is in. */
    suspend fun collectionsOf(itemId: String): List<MediaItem> = emptyList()

    /**
     * The watch state of [ids] as the server has it now, in one light request (no pictures or other
     * fields, never a kept answer): for refreshing marks on a page coming back into view.
     */
    suspend fun userStates(ids: List<String>): Map<String, dev.raven.core.model.UserState> = emptyMap()

    /**
     * What each collection [filmId] is in holds, for the film's saga (`NextInCollection`). A franchise of
     * films and shows stands as the film series inside it that has the film.
     */
    suspend fun sagasOf(filmId: String): List<List<MediaItem>> = collectionsOf(filmId).take(5).map { set ->
        val titles = collectionItems(set.id)
        val series = if (titles.any { it.kind != dev.raven.core.model.ItemKind.MOVIE } || titles.size > dev.raven.core.playback.NextInCollection.MAX_SIZE)
            runCatching { collectionDetail(set.id) }.getOrNull()?.seriesOf(filmId)?.titles?.toSet() else null
        if (series == null) titles else titles.filter { it.id in series }
    }

    /** The film after [current] in its saga ("Next in collection"), if any. */
    suspend fun nextInCollection(current: MediaItem): MediaItem? {
        if (current.kind != dev.raven.core.model.ItemKind.MOVIE) return null
        return dev.raven.core.playback.NextInCollection.next(current, sagasOf(current.id))
    }

    /** Genres in a library (or all libraries), for building rows. */
    suspend fun genres(libraryId: String?): List<String> = unsupported()

    /** Studios with titles in a library (or all libraries), for a library's Studios tab. */
    suspend fun studios(libraryId: String?): List<String> = emptyList()

    /** All collections, for building rows. */
    suspend fun collections(): List<MediaItem> = unsupported()

    /** Every collection with what it holds and how far the user is in it (names and pictures only without the Companion). */
    suspend fun collectionShelf(): dev.raven.core.collections.CollectionShelf =
        dev.raven.core.collections.CollectionShelf(collections().map { dev.raven.core.collections.ShelfCollection(it) })

    /** What the Companion knows of a collection beyond its titles; null without it. */
    suspend fun collectionDetail(collectionId: String): dev.raven.core.collections.CollectionDetail? = null

    /** All playlists, for building rows. */
    suspend fun playlists(): List<MediaItem> = unsupported()

    // ---- Search ----
    /** Movies, shows, episodes, collections and people matching [query]. */
    /** The other files of a title split across several ("part 2", "part 3"...), in order. */
    suspend fun additionalParts(itemId: String): List<MediaItem> = emptyList()

    /** Theme songs for a title, or its series' when it has none of its own (played quietly on details pages). */
    suspend fun themeSongs(itemId: String): List<MediaItem> = emptyList()

    /**
     * The song a details page plays for a title (its series' when it has none of its own): the
     * Companion's kept copy, which never wakes the media's disk, else the theme file itself; null
     * when there's none, or its copy is still to be made.
     */
    suspend fun themeSong(itemId: String): dev.raven.core.model.ThemeSong? =
        themeSongs(itemId).firstOrNull()?.let { dev.raven.core.model.ThemeSong(it.id, audioStreamUrl(it.id)) }

    /** A title's theme music and whose it is (its own, or inherited from its series): for Manage → Details. */
    suspend fun themeMusicInfo(itemId: String): dev.raven.core.model.ThemeMusicInfo = dev.raven.core.model.ThemeMusicInfo(themeSongs(itemId), null)

    /** The address to stream an audio file as it is (with [authorizationHeader]). */
    fun audioStreamUrl(itemId: String): String = unsupported()

    /** A title's theme videos (its series' when it has none of its own), for the moving backdrop behind its details page. */
    suspend fun themeVideos(itemId: String): List<MediaItem> = emptyList()

    /** A theme video's file as it is (sent with the Authorization header); null where the server can't stream one. */
    fun themeVideoUrl(itemId: String): String? = null

    /**
     * A song for the listening player: the file as it is, or converted to AAC ([convert]); fetched
     * with [authorizationHeader]. [playSessionId] ties it to its reports.
     */
    fun listenUrl(itemId: String, convert: Boolean, playSessionId: String): String = unsupported()

    /** Tells the server a song started ([start]) or how it's going, so its history, Now Playing and resume work. */
    suspend fun reportListen(itemId: String, playSessionId: String, positionMs: Long, paused: Boolean, converted: Boolean, start: Boolean) {}

    /** Tells the server a song stopped (finished, skipped or the player closed) at [positionMs]. */
    fun reportListenStopped(itemId: String, playSessionId: String, positionMs: Long) {}

    /** Where the user stands in each show they watch with a group, by series id (Companion `partners`). */
    suspend fun groupStandings(): Map<String, dev.raven.core.partners.KeepUp> = emptyMap()

    /**
     * What the server would play before [itemId]: its intros (Jellyfin's intro providers, such as a
     * cinema-mode plugin's trailers and pre-rolls). Empty when the server has none.
     */
    suspend fun intros(itemId: String): List<MediaItem> = emptyList()

    /** Trailers (files on the server) then extras: behind the scenes, deleted scenes, featurettes... */
    suspend fun extras(itemId: String): List<MediaItem> = emptyList()


    /** A chapter's picture, or null if it has none. */
    fun chapterImageUrl(item: MediaItem, index: Int, maxWidth: Int = 480): String? = null

    /** The genres, years, ratings and tags a library actually has, for filter choices. */
    suspend fun libraryFilters(libraryId: String?, types: List<dev.raven.core.model.ItemKind> = emptyList()): dev.raven.core.model.LibraryFilters = dev.raven.core.model.LibraryFilters()

    /**
     * How many of a library's titles carry each tag, for offering the most used first
     * ([dev.raven.core.pages.TagChoices]): counted over up to [sample] titles (one request, only
     * the tags of each); empty when it can't say.
     */
    suspend fun tagCounts(libraryId: String?, types: List<dev.raven.core.model.ItemKind> = emptyList(), sample: Int = 1000): Map<String, Int> = emptyMap()

    /** Whether season lists include episodes the library doesn't have (your server account's setting). */
    suspend fun showsMissingEpisodes(): Boolean = false
    suspend fun setShowMissingEpisodes(show: Boolean): Unit = unsupported()

    /**
     * Quick matches for a search being typed: names, kinds and pictures only, from the server's
     * cheap lookup, so they show at once; [search] fills in the rest (watch state and more).
     */
    suspend fun searchHints(query: String): SearchResults = search(query)

    /**
     * What a title holds, in watching order, for watching it with others: a show's episodes, a
     * playlist's items, a collection's in release order (shows in either as their episodes), or a
     * film on its own.
     */
    suspend fun titleItems(titleId: String): List<MediaItem> {
        val title = getItem(titleId)
        // A show's episodes in viewing order, specials where they aired (core `episodes/UpNext.inOrder`).
        suspend fun expand(items: List<MediaItem>) = items.flatMap { if (it.kind == dev.raven.core.model.ItemKind.SERIES) dev.raven.core.episodes.UpNext.inOrder(allEpisodes(it.id)) else listOf(it) }
        return when (title.kind) {
            dev.raven.core.model.ItemKind.SERIES -> dev.raven.core.episodes.UpNext.inOrder(allEpisodes(titleId))
            dev.raven.core.model.ItemKind.PLAYLIST -> expand(playlistItems(titleId))
            dev.raven.core.model.ItemKind.BOX_SET -> expand(collectionItems(titleId).sortedWith(compareBy({ it.premiereDateMs ?: Long.MAX_VALUE }, { it.productionYear ?: Int.MAX_VALUE })))
            else -> listOf(title)
        }
    }

    /** What playlist or collection [title] lists, a show in it as itself: one question, where [titleItems] asks for every show's episodes too. */
    suspend fun titleEntries(title: MediaItem): List<MediaItem> =
        if (title.kind == dev.raven.core.model.ItemKind.PLAYLIST) playlistItems(title.id) else collectionItems(title.id)

    /** Titles of [kinds] whose name matches [term], from the whole library (not the quick hints, which mix in episodes). */
    suspend fun findTitles(term: String, kinds: List<dev.raven.core.model.ItemKind>, limit: Int = 40): List<MediaItem> =
        search(term).let { r -> (r.shows + r.movies + r.collections).filter { it.kind in kinds } }

    /**
     * What the user watched lately, most recent first: films, and shows by their episodes (Jellyfin
     * keeps no play date on a show itself), each once.
     */
    suspend fun recentlyWatched(limit: Int = 20): List<MediaItem> = emptyList()

    /**
     * The films and episodes played most recently (finished or part way), newest first, as lightly as
     * the server allows: ids, where they sit (show, season) and their watch state; no pictures or counts.
     */
    suspend fun recentlyPlayed(limit: Int = 40): List<MediaItem> = emptyList()

    /** Titles by id with what a card shows (in [ids]' order; any not found left out). */
    suspend fun cardsFor(ids: List<String>): List<MediaItem> = ids.mapNotNull { runCatching { getItem(it) }.getOrNull() }

    /**
     * The server's change counters (the Companion) and what changed since [since] (a token from an
     * earlier check): pages keep the rows nothing has changed for. Null when the server can't say, and
     * pages load everything as before.
     */
    suspend fun changeCheck(since: String?): dev.raven.core.rows.ChangeCheck? = null

    /**
     * [itemId] is being watched for [groupIds] (empty: the user's own after all); [before] is the user's
     * own state for it from before it played, which the server (the Companion) puts back when the
     * playback stops, so a group watch stays out of the user's own history. Nothing without it.
     */
    suspend fun groupPlay(itemId: String, groupIds: List<String>, before: dev.raven.core.model.UserState) {}

    /**
     * [groupPlay] for a playback on a device that isn't Raven (Jellyfin's own apps, a Chromecast), just sent there
     * from here for group [groupId]: the Companion also moves the group's record on as it stops (watched, for
     * [present] too, or its resume point), as no app of the group's is there to. False without one that can.
     */
    suspend fun groupPlayElsewhere(itemId: String, groupId: String, present: List<String>, before: dev.raven.core.model.UserState): Boolean = false

    /**
     * [itemId] is about to play as a sitting of [playlistId]: it counts for the playlist's own record, not
     * the user's, so their own state from before ([before]) is put back when its playback stops. With the
     * Companion (feature `playlistrecords`) the server does that and moves the playlist's record on, even
     * if the app is closed meanwhile (the stop is then told with [dev.raven.core.model.PlayStop.recordedByServer]);
     * without it, this app puts back their watched mark and resume point after its own stop report.
     *
     * An episode the user hasn't watched yet, played in a rewatch (`PlaylistRuns.isRewatch`), counts for both:
     * the record moves on and nothing is put back. Played from a watchlist it never does.
     */
    suspend fun keepOwnState(itemId: String, playlistId: String, before: dev.raven.core.model.UserState) {}

    /**
     * [keepOwnState] for a playback on a device that isn't Raven (Jellyfin's own apps, a Chromecast), just sent
     * there from here: only the Companion can count it for [playlistId], as it stops. False without one that can.
     */
    suspend fun sittingElsewhere(itemId: String, playlistId: String, before: dev.raven.core.model.UserState): Boolean = false

    /** Starts timing the admin's own Watched/Unwatched for [minutes] (Companion `watchtiming`). */
    suspend fun startWatchTiming(minutes: Int): dev.raven.core.diagnostics.WatchTimingReport = unsupported()

    /** The user's own watched marks log (Companion `watchlog`) of the last [days] days, oldest first: the newest [limit] lines. */
    suspend fun watchLog(days: Int, limit: Int): List<dev.raven.core.diagnostics.WatchLogEntry> = unsupported()

    /** Where the encrypted off-site backup stands (Companion `offsite`, admins; the calls below too, each answering with it). */
    suspend fun offsite(): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** Sets it up: a private GitHub repository, a token for it, and the passphrase backups are encrypted with. */
    suspend fun connectOffsite(repository: String, token: String, passphrase: String): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** Turns it off; the backups on GitHub stay. */
    suspend fun disconnectOffsite(): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** Has the server make a backup now. */
    suspend fun backUpOffsite(): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** The backups on GitHub, newest first. */
    suspend fun offsiteFiles(): List<dev.raven.core.admin.OffsiteFile> = unsupported()

    /** Has the server download, open and check the backup [id] ([dev.raven.core.admin.OffsiteStatus.opened] says when it's ready). */
    suspend fun openOffsite(id: Long, passphrase: String): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** Restores the opened backup as the server next restarts; with [settings], everyone's watchlists and settings now. */
    suspend fun restoreOffsite(settings: Boolean): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** Lets go of the opened backup, or of a restore waiting for the restart. */
    suspend fun discardOffsite(): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** Restarts the server for a restore waiting for it. */
    suspend fun restartForOffsite(): dev.raven.core.admin.OffsiteStatus = unsupported()

    /** The daily copies of the user's own marks (Companion `markscopies`), and how far the last look or restore is. */
    suspend fun marksCopies(): dev.raven.core.diagnostics.MarksCopies = unsupported()

    /** How far the last look at a copy, or its restoring, is; null: none since the server started. */
    suspend fun marksJob(): dev.raven.core.diagnostics.MarksJob? = null

    /** Has the server work out what restoring [copyId] would change ([marksJob] says it when it's ready). */
    suspend fun lookAtMarks(copyId: String): dev.raven.core.diagnostics.MarksJob = unsupported()

    /** Has the server restore [copyId], after copying the marks as they are ([marksJob] says how far it is). */
    suspend fun restoreMarks(copyId: String): dev.raven.core.diagnostics.MarksJob = unsupported()

    /** Gives the copies of [accountId], no longer on the server, to the account of the same name (admins). */
    suspend fun handOverMarks(accountId: String): dev.raven.core.diagnostics.MarksCopies = unsupported()

    /** The admin's last watch-change timing, as it stands (null: none). */
    suspend fun watchTimingReport(): dev.raven.core.diagnostics.WatchTimingReport? = null

    /** Stops timing (the results stay). */
    suspend fun stopWatchTiming() {}

    /** Whether the server keeps each playlist's own record (the Companion, feature `playlistrecords`). */
    suspend fun keepsPlaylistRecords(): Boolean = false

    /** Every one of the user's playlist records the server keeps (only when [keepsPlaylistRecords]). */
    suspend fun playlistRecords(): List<dev.raven.core.playlists.PlaylistRecord> = unsupported()

    /** Whether the server keeps rewatches' records too (the Companion, feature [dev.raven.core.playlists.Rewatches.FEATURE]). */
    suspend fun keepsRewatches(): Boolean = false

    /** Whether the server keeps the records of titles on watchlists (the Companion, feature [dev.raven.core.playlists.Watchlists.FEATURE]). */
    suspend fun keepsWatchlists(): Boolean = false

    /** Lets go of the record of [run], a rewatch or a title on a watchlist (`PlaylistRuns.isApart`; only when [keepsRewatches], [keepsWatchlists]). */
    suspend fun removeRecord(run: String) { unsupported() }

    /** The user's record of [playlistId] the server keeps; null: none yet (only when [keepsPlaylistRecords]). */
    suspend fun playlistRecord(playlistId: String): dev.raven.core.playlists.PlaylistRecord? = unsupported()

    /**
     * Keeps [record] on the server and gives back what's kept. Only when [keepsPlaylistRecords].
     */
    suspend fun putPlaylistRecord(record: dev.raven.core.playlists.PlaylistRecord): dev.raven.core.playlists.PlaylistRecord = unsupported()

    /** What the server says about the playlists it keeps in watch orders that the user can see (Recommended, breaks and, for admins, what's missing); none where nothing keeps any. */
    suspend fun playlistGuides(): List<dev.raven.core.playlists.PlaylistGuide> = emptyList()

    /** Every playback stop reported from this app, once it's been sent (for playlist records). */
    val playStops: kotlinx.coroutines.flow.Flow<dev.raven.core.model.PlayStop> get() = kotlinx.coroutines.flow.emptyFlow()

    /** [rows] with each card's watched marks and progress as the server has them now (one light request). */
    suspend fun withFreshMarks(rows: List<dev.raven.core.rows.MediaRow>): List<dev.raven.core.rows.MediaRow> = rows

    /**
     * Everything matching [query]: films, shows, episodes, collections, playlists and people, and from
     * [areas] (the user's music, books, other videos, live TV channels) only those asked for.
     */
    suspend fun search(query: String, areas: Set<dev.raven.core.search.SearchArea> = emptySet()): SearchResults = unsupported()

    /** Films, shows, collections and people whose names are close to [query] (Companion feature `closematches`); none without it. */
    suspend fun closeMatches(query: String): dev.raven.core.search.CloseMatches = dev.raven.core.search.CloseMatches()

    /** Movies and shows [personId] appears in, newest first. */
    suspend fun itemsWithPerson(personId: String): List<MediaItem> = unsupported()

    // ---- Player extras ----
    /** Intro, recap, credits... marked on the server (empty when none, or on older servers). */
    suspend fun mediaSegments(itemId: String): List<MediaSegment> = emptyList()

    /** Scrubbing thumbnails for the item, if the server has generated them. */
    suspend fun trickplay(itemId: String, mediaSourceId: String?): TrickplayInfo? = null

    /** One thumbnail sheet (needs [authorizationHeader]). */
    fun trickplaySheetUrl(itemId: String, info: TrickplayInfo, sheet: Int): String = unsupported()

    /** A sharp picture from the video near [atMs], taken by the Companion (feature `stills`; needs [authorizationHeader]); null without it. */
    suspend fun stillUrl(itemId: String, atMs: Long, width: Int): String? = null

    /** Where the Companion keeps pictures of [itemId] since the user last watched it (feature `keptstills`): [stillUrl] at exactly these wakes no disk. */
    suspend fun keptStills(itemId: String): List<Long> = emptyList()

    // ---- Downloads and offline watch state ----
    /** The item's first media source, with its streams and file size, for choosing a download. */
    suspend fun mediaSource(itemId: String): MediaSource = unsupported()

    /**
     * URL of the whole file to download: the original when [transcode] is null, else a single-file
     * MP4 transcode. [sessionId] must be new per download so the server doesn't reuse another
     * transcode. Requests need [authorizationHeader].
     */
    /** [burnInSubtitle]: a subtitle stream for the server to draw into the picture (converted downloads). */
    fun downloadUrl(itemId: String, source: MediaSource, transcode: TranscodeSpec?, audioIndex: Int?, sessionId: String, burnInSubtitle: Int? = null): String = unsupported()

    /** A subtitle stream (embedded or external) as a standalone file in [format]: srt, ass or vtt. */
    fun subtitleFileUrl(itemId: String, source: MediaSource, streamIndex: Int, format: String): String = unsupported()

    /** A subtitle stream's text as the server gives it in [format] ("srt", "ass"). */
    suspend fun subtitleText(itemId: String, source: MediaSource, streamIndex: Int, format: String): String = unsupported()

    /** A file carried inside the media file (a font, for styled subtitles). */
    fun attachmentUrl(itemId: String, source: MediaSource, index: Int): String = unsupported()

    /** Watched state and position as the server has it now. */
    suspend fun userData(itemId: String): RemoteUserData = unsupported()

    /** Sets watched state and position, e.g. from playback while offline, stamped [playedAtMs]. */
    suspend fun saveUserData(itemId: String, positionMs: Long, played: Boolean, playedAtMs: Long): Unit = unsupported()

    companion object {
        const val DEFAULT_PREFS = "raven"
    }
}

private fun unsupported(): Nothing = throw dev.raven.core.words.WordsException(dev.raven.core.words.words("server_unsupported"))

/**
 * The user's account can't open the item on this server: the server doesn't show it to them
 * (a library the account doesn't have, or above its parental rating), or it's gone. Its message
 * is what screens show in place of the server's 404.
 */
class ItemUnavailable(val itemId: String) : dev.raven.core.words.WordsException(dev.raven.core.words.words("item_unavailable"))
