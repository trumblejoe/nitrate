package dev.raven.android.playlists

import dev.raven.android.storage.DataCache
import dev.raven.core.MediaServer
import dev.raven.core.model.MediaItem
import dev.raven.core.playlists.BroadcastPace
import dev.raven.core.playlists.BroadcastSchedule
import dev.raven.core.partners.withId
import dev.raven.core.playlists.PlaylistPlaces
import dev.raven.core.playlists.PlaylistRuns
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer

/** A playlist being watched through, as the player sees it: which one (and its name), and what comes after this. */
data class PlaylistContext(val playlistId: String, val index: Int, val total: Int, val next: MediaItem?, val name: String? = null)

/**
 * Video playlists played in their own order: everything in each (whole shows and seasons as their
 * episodes). Each playlist keeps its own record (what was watched in it, resume points, where it was
 * left), moved on only by its own sittings: plays started from it (its page, its
 * card on Home, a title opened from it, the next one rolling on). Watching a title on its own never
 * touches a playlist. From the records: what comes next in the player, the playlists in Home's Continue
 * Watching and Next Up and each playlist page's Continue. A playlist's contents are kept [STRUCTURE_MS], in
 * memory and on disk, and read again after this app changes a playlist.
 *
 * What's on the user's watchlists is played the same way, each title with a record of its own on each list.
 *
 * One person can watch a playlist both at their own pace and on its broadcast schedule: an id here names
 * which (core [PlaylistRuns]), each with its own record, order and card.
 */
class PlaylistPlaying(
    private val server: MediaServer,
    private val cache: DataCache?,
    private val nowMs: () -> Long,
    /** Each playlist's own record (watched entries, resume points, where it's at), apart from the user's own. */
    private val records: PlaylistRecordStore = PlaylistRecordStore.InMemory(),
    /** The user's watch groups as last read, for what a group plays from a playlist. */
    private val groups: () -> List<dev.raven.core.partners.WatchGroup> = { emptyList() },
    /** The user marked something in a playlist (or reset it): Home's rows are made again. */
    private val onMarked: () -> Unit = {},
    /** How far east of UTC the user is: a broadcast schedule goes by their day. */
    private val utcOffsetMs: () -> Long = { 0L },
    /** A collection's titles in the order the user has it in. */
    private val collectionInOrder: suspend (String) -> List<MediaItem> = { server.collectionItems(it) },
) {
    // ---- Each playlist's own record ----

    /** Records read or written this run, by account and playlist (for answers that can't wait: resume points, spoilers). */
    private val known = kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.raven.core.playlists.PlaylistRecord>>(emptyMap())

    /** The records as they change, for pages to follow; read one with [watchedIn]. */
    val recordsNow: kotlinx.coroutines.flow.StateFlow<Map<String, dev.raven.core.playlists.PlaylistRecord>> get() = known

    /** What's marked watched in [playlistId]'s own record (its breaks too), as known this run. */
    fun watchedIn(playlistId: String): Set<String> = known.value[knownKey(playlistId)]?.watched.orEmpty()

    // ---- What the Watch Order Playlists plugin says about playlists: Recommended and breaks ----

    private val guidesKept = kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.raven.core.playlists.PlaylistGuide>>(emptyMap())
    private val guidesLock = Mutex()
    private var guidesFor: String? = null
    private var guidesAtMs = 0L

    /** By playlist id: only playlists something was said about. */
    val guides: kotlinx.coroutines.flow.StateFlow<Map<String, dev.raven.core.playlists.PlaylistGuide>> get() = guidesKept

    /** Whether [guides] were read for this account: only then is a playlist missing from them known not to be the plugin's. */
    val guidesKnown: Boolean get() = guidesAtMs > 0 && guidesFor == server.currentAccountKey

    /** Reads [guides] when not read lately (or [fresh]); kept as they were when the server can't be asked. */
    suspend fun loadGuides(fresh: Boolean = false): Map<String, dev.raven.core.playlists.PlaylistGuide> = guidesLock.withLock {
        val account = server.currentAccountKey
        if (guidesFor != account) {
            guidesKept.value = emptyMap()
            guidesFor = account
            guidesAtMs = 0L
        }
        if (fresh || nowMs() - guidesAtMs >= GUIDES_MS) {
            try {
                guidesKept.value = server.playlistGuides().associateBy { it.playlistId }
                guidesAtMs = nowMs()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline: as last read.
            }
        }
        guidesKept.value
    }

    // ---- Broadcast schedules: the user's own (each playlist's record says its start year) and their groups' ----

    private val schedulesKept = kotlinx.coroutines.flow.MutableStateFlow<Map<String, BroadcastSchedule>>(emptyMap())
    private val schedulesLock = Mutex()
    private var schedulesFor: String? = null
    private val schedulesAtMs = HashMap<String, Long>()

    /** The broadcast schedules read so far, for pages to follow ([scheduleOf] finds one). */
    val schedules: kotlinx.coroutines.flow.StateFlow<Map<String, BroadcastSchedule>> get() = schedulesKept

    private fun scheduleKey(playlistId: String, year: Int) = "${PlaylistRuns.playlist(playlistId)}|$year"

    /** The year [playlistId]'s broadcast schedule starts in for [group], else for the user; null: that's not how it's followed ([playlistId] or [group] at its own pace). */
    fun startYearOf(playlistId: String, group: dev.raven.core.partners.WatchGroup? = null): Int? = when {
        group != null -> group.titles.firstOrNull { it.id == PlaylistRuns.playlist(playlistId) }?.broadcastYear
        PlaylistRuns.isBroadcast(playlistId) -> known.value[knownKey(playlistId)]?.startYear
        else -> null
    }

    /** The year [group], else the user, follows [playlistId]'s broadcast schedule from, whichever way is being looked at; null: they don't. */
    fun followedFrom(playlistId: String, group: dev.raven.core.partners.WatchGroup? = null): Int? =
        if (group != null) group.schedule?.broadcasts?.get(PlaylistRuns.playlist(playlistId)) else startYearOf(PlaylistRuns.broadcast(playlistId))

    /**
     * The way of watching [playlistId] to show where nothing says which: the one watched last, the broadcast
     * schedule while it's followed and neither has been.
     */
    fun currentRun(playlistId: String): String {
        val own = PlaylistRuns.playlist(playlistId)
        val broadcast = PlaylistRuns.broadcast(own)
        val theirs = known.value[knownKey(broadcast)]?.takeIf { it.startYear != null } ?: return own
        return if ((known.value[knownKey(own)]?.lastAtMs ?: 0L) > theirs.lastAtMs) own else broadcast
    }

    /** Whether starting [playlistId]'s broadcast schedule has something to carry over: something was watched in it at the user's own pace. */
    suspend fun canCarryOver(playlistId: String): Boolean =
        recordFor(PlaylistRuns.playlist(playlistId), emptyList())?.let { it.watched.isNotEmpty() || it.resume.isNotEmpty() } == true

    /** The broadcast schedule [group] (else the user) follows [playlistId] on, as last read; null: none, or not read yet. */
    fun scheduleOf(playlistId: String, group: dev.raven.core.partners.WatchGroup? = null): BroadcastSchedule? =
        startYearOf(playlistId, group)?.let { schedulesKept.value[scheduleKey(playlistId, it)] }?.takeIf { it.parts.isNotEmpty() }

    /** [scheduleOf], read when it isn't there yet (kept as it was when the server can't be asked). */
    private suspend fun schedule(playlistId: String, group: dev.raven.core.partners.WatchGroup? = null): BroadcastSchedule? {
        startYearOf(playlistId, group)?.let { read(listOf(playlistId to it)) }
        return scheduleOf(playlistId, group)
    }

    /** Reads every broadcast schedule the user or one of their groups follows, where it wasn't read lately (or [fresh]). */
    suspend fun loadSchedules(fresh: Boolean = false) {
        val account = server.currentAccountKey.orEmpty() + "|"
        val own = known.value.filterKeys { it.startsWith(account) }.values.mapNotNull { r -> r.startYear?.let { PlaylistRuns.playlist(r.playlistId) to it } }
        read((own + groups().flatMap { it.schedule?.broadcasts.orEmpty().toList() }).distinct(), fresh)
    }

    private suspend fun read(wanted: List<Pair<String, Int>>, fresh: Boolean = false) = schedulesLock.withLock {
        val account = server.currentAccountKey
        if (schedulesFor != account) {
            schedulesKept.value = emptyMap()
            schedulesAtMs.clear()
            schedulesFor = account
        }
        for ((id, year) in wanted) {
            val key = scheduleKey(id, year)
            if (!fresh && nowMs() - (schedulesAtMs[key] ?: 0L) < GUIDES_MS && maxOf(changedAtMs, 1L) <= (schedulesAtMs[key] ?: 0L)) continue
            try {
                val s = server.broadcastSchedule(id, year) ?: continue
                schedulesKept.update { it + (key to s) }
                schedulesAtMs[key] = nowMs()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // Offline: as last read.
            }
        }
    }

    /** Which of [titleIds] have a broadcast schedule to follow (titles in release order, with their dates). */
    suspend fun suited(titleIds: List<String>): Set<String> {
        val year = dev.raven.core.effects.Day.fromEpochDay(today()).year
        read(titleIds.map { it to year })
        return titleIds.filter { schedulesKept.value[scheduleKey(it, year)]?.suits == true }.toSet()
    }

    /** Where [group] ([entries] by its record), else the user, is with [playlistId]'s broadcast schedule today; null when it isn't followed. */
    fun paceOf(playlistId: String, entries: List<MediaItem>, group: dev.raven.core.partners.WatchGroup? = null): BroadcastPace? =
        scheduleOf(playlistId, group)?.let { BroadcastPace(it, entries, today()) }

    /**
     * Follows [playlistId] on its broadcast schedule from [year] on, beside the user's own pace, or (null)
     * not any more. Starting it, it has what was watched at their own pace so far ([carry]) or nothing;
     * another year for one already followed keeps what was watched on it. Their own pace is never touched,
     * except that stopping hands it what was watched on the schedule when it has nothing of its own.
     * Throws when it can't be saved, changing nothing.
     */
    suspend fun follow(playlistId: String, year: Int?, carry: Boolean = false) {
        val run = PlaylistRuns.broadcast(playlistId)
        val before = recordFor(run, emptyList(), fresh = true) ?: return
        if (year == null && !canCarryOver(playlistId) && (before.watched.isNotEmpty() || before.resume.isNotEmpty())) {
            val own = records.put(before.copy(playlistId = PlaylistRuns.playlist(playlistId), startYear = null))
            known.update { it + (knownKey(own.playlistId) to own) }
        }
        val start = when {
            year == null || before.startYear != null -> before
            carry -> recordFor(PlaylistRuns.playlist(playlistId), emptyList(), fresh = true)?.copy(playlistId = run) ?: before
            else -> dev.raven.core.playlists.PlaylistRecord(run)
        }
        val now = records.put(start.copy(startYear = year))
        known.update { it + (knownKey(run) to now) }
        if (year != null) schedule(run)
        onMarked()
    }

    private fun day(atMs: Long) = dev.raven.core.comingup.ComingUp.today(atMs, utcOffsetMs())

    /** Today where the user is, as [paceOf] reads it (days since 1 January 1970). */
    fun today() = day(nowMs())

    /** What the plugin says of [playlistId]'s breaks, for [group] or the user: none on a broadcast schedule, whose dates have the gaps. */
    private fun guideOf(playlistId: String, group: dev.raven.core.partners.WatchGroup?) = guidesKept.value[PlaylistRuns.playlist(playlistId)].takeIf { startYearOf(playlistId, group) == null }

    /** [playlistId]'s breaks as they stand now ([entries] by its own record, or by [group]'s on a page watched in it). */
    fun pausesOf(playlistId: String, entries: List<MediaItem>, group: dev.raven.core.partners.WatchGroup? = null): dev.raven.core.playlists.PlaylistPauses =
        dev.raven.core.playlists.PlaylistPauses(guideOf(playlistId, group), entries, watchedIn(playlistId), nowMs(), group)

    /** Marks a break watched in the playlist's own record, so what follows is next; or not. */
    suspend fun markBreak(playlistId: String, breakId: String, watched: Boolean) {
        val raw = rawEntries(playlistId, fresherThanMs = STRUCTURE_MS)
        val record = recordFor(playlistId, raw, fresh = true) ?: return
        save(record.copy(watched = if (watched) record.watched + breakId else record.watched - breakId))
        onMarked()
    }

    private fun knownKey(playlistId: String) = "${server.currentAccountKey.orEmpty()}|$playlistId"

    /**
     * [playlistId]'s own record: kept, else stored, else (none yet, [raw] given) an empty one: nothing
     * watched in it. A playlist starts at its beginning and moves on only by its own sittings; the
     * user's own watching never seeds it. The empty record is stored with its first sitting.
     */
    private suspend fun recordFor(playlistId: String, raw: List<MediaItem>?, fresh: Boolean = false): dev.raven.core.playlists.PlaylistRecord? {
        if (!fresh) known.value[knownKey(playlistId)]?.let { return it }
        val stored = runCatching { records.get(playlistId) }.getOrNull()
            // A rewatch, or a title on a watchlist, is there only once it's started, and gone once it's stopped or taken off.
            ?: raw?.takeUnless { PlaylistRuns.isApart(playlistId) }?.let { dev.raven.core.playlists.PlaylistRecord(playlistId) }
            ?: return null
        known.update { it + (knownKey(playlistId) to stored) }
        return stored
    }

    private suspend fun save(record: dev.raven.core.playlists.PlaylistRecord) {
        known.update { it + (knownKey(record.playlistId) to record) }
        runCatching { records.put(record) }
    }

    /** Every record of the signed-in user's, read into memory (at sign-in: spoilers and resume points need them at once). */
    suspend fun loadRecords(): List<dev.raven.core.playlists.PlaylistRecord> {
        val before = known.value.keys
        val all = try { records.all() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { return emptyList() }
        // A rewatch stopped (a title taken off its watchlist) on another device is gone here too (not one started here since this was asked).
        val there = all.map { knownKey(it.playlistId) }.toSet()
        val account = knownKey("")
        known.update { k -> k.filterKeys { it !in before || !it.startsWith(account) || !PlaylistRuns.isApart(it) || it in there } + all.associateBy { knownKey(it.playlistId) } }
        return all
    }

    /** Where [itemId] left off in [playlistId] (0: from the start), from its own record. */
    fun resumeIn(playlistId: String, itemId: String): Long = known.value[knownKey(playlistId)]?.resume?.get(itemId) ?: 0L

    /** Whether [itemId] was watched in any of the user's playlists (it isn't a spoiler then). */
    fun seenInPlaylists(itemId: String): Boolean {
        val account = server.currentAccountKey.orEmpty() + "|"
        return known.value.any { (k, r) -> k.startsWith(account) && itemId in r.watched }
    }

    private class Kept(val atMs: Long, val entries: List<MediaItem>, val version: String? = null)

    @kotlinx.serialization.Serializable
    private data class OnDisk(
        val atMs: Long,
        val entries: List<MediaItem>,
        /** The playlist's version when they were read (`MediaItem.version`); null: not known, or it holds whole shows, which gain episodes without it changing. */
        val version: String? = null,
    )

    private val lock = Mutex()
    private val kept = HashMap<String, Kept>()

    // When this app last changed a playlist: contents kept from before then are read again.
    @kotlin.concurrent.Volatile private var changedAtMs = 0L

    /** What was shown last time (this device), for opening at once while it's fetched again; with the playlist's own record laid over it. */
    suspend fun cached(playlistId: String): List<MediaItem>? {
        val raw = lock.withLock { kept[PlaylistRuns.playlist(playlistId)]?.entries } ?: fromDisk(PlaylistRuns.playlist(playlistId))?.entries ?: return null
        val record = recordFor(playlistId, null) ?: return raw
        return dev.raven.core.playlists.PlaylistRecords.apply(raw, record)
    }

    private suspend fun fromDisk(playlistId: String): OnDisk? {
        val account = server.currentAccountKey ?: return null
        return runCatching { cache?.read(account, cacheKey(playlistId), OnDisk.serializer()) }.getOrNull()
    }

    /**
     * Everything in [playlistId] in its order, fresh within [fresherThanMs], each one watched, part
     * watched or not by the playlist's own record (not the user's own marks).
     */
    suspend fun entries(playlistId: String, fresherThanMs: Long = KEEP_MS, version: String? = null): List<MediaItem> {
        val raw = rawEntries(playlistId, fresherThanMs, version)
        val record = recordFor(playlistId, raw) ?: return raw
        return dev.raven.core.playlists.PlaylistRecords.apply(raw, record)
    }

    /** [inOrder] with the user's own marks in place of the playlist's record. */
    suspend fun inOrderOwn(playlistId: String): List<MediaItem> {
        val raw = rawEntries(playlistId, STRUCTURE_MS)
        return schedule(playlistId)?.arrange(raw) ?: raw
    }

    /** [entries] in the order the user watches them: as they come round on its broadcast schedule where they follow one, else the playlist's own. */
    suspend fun inOrder(playlistId: String, fresherThanMs: Long = KEEP_MS): List<MediaItem> {
        val entries = entries(playlistId, fresherThanMs)
        return schedule(playlistId)?.arrange(entries) ?: entries
    }

    /**
     * The playlist's entries with the user's own marks, as the server gives them. Where its [version] now is
     * known, those kept from the same one are trusted for [UNCHANGED_MS].
     */
    private suspend fun rawEntries(run: String, fresherThanMs: Long = KEEP_MS, version: String? = null): List<MediaItem> {
        val playlistId = PlaylistRuns.playlist(run)
        fun fresh(atMs: Long, of: String?) =
            nowMs() - atMs < (if (version != null && of == version) maxOf(fresherThanMs, UNCHANGED_MS) else fresherThanMs) && atMs >= changedAtMs
        lock.withLock { kept[playlistId]?.takeIf { fresh(it.atMs, it.version) }?.let { return it.entries } }
        // Kept on disk from an earlier run, still fresh enough.
        fromDisk(playlistId)?.takeIf { fresh(it.atMs, it.version) }?.let { disk ->
            lock.withLock { kept[playlistId] = Kept(disk.atMs, disk.entries, disk.version) }
            return disk.entries
        }
        val (entries, whole) = load(run)
        val at = nowMs()
        val from = version.takeIf { !whole }
        lock.withLock { kept[playlistId] = Kept(at, entries, from) }
        server.currentAccountKey?.let { account -> runCatching { cache?.write(account, cacheKey(playlistId), OnDisk(at, entries, from), OnDisk.serializer()) } }
        return entries
    }

    private fun cacheKey(playlistId: String) = "playlist-kept/$playlistId"

    /** What's in it, and whether whole shows or seasons are. */
    private suspend fun load(run: String): Pair<List<MediaItem>, Boolean> = coroutineScope {
        // A show watched again: its episodes in watch order.
        if (PlaylistRuns.isRewatch(run)) return@coroutineScope dev.raven.core.episodes.UpNext.inOrder(server.allEpisodes(PlaylistRuns.playlist(run))) to true
        val playlistId = PlaylistRuns.playlist(run)
        // A show or film on a watchlist: the show's episodes the same way, or the film alone.
        if (PlaylistRuns.isTitle(run)) {
            val title = server.getItem(playlistId)
            return@coroutineScope if (title.kind == dev.raven.core.model.ItemKind.SERIES) dev.raven.core.episodes.UpNext.inOrder(server.allEpisodes(playlistId)) to true else listOf(title) to true
        }
        val items = if (PlaylistRuns.isCollection(run)) collectionInOrder(playlistId).filterNot { it.isMissing } else server.playlistItems(playlistId)
        val shows = PlaylistPlaces.wholeShows(items).map { id -> async { id to runCatching { server.allEpisodes(id) }.getOrDefault(emptyList()) } }
        val seasons = PlaylistPlaces.wholeSeasons(items).map { s -> async { s.id to runCatching { server.episodes(s.seriesId ?: s.parentId.orEmpty(), s.id) }.getOrDefault(emptyList()) } }
        PlaylistPlaces.entries(items, (shows + seasons).awaitAll().toMap()) to (shows.isNotEmpty() || seasons.isNotEmpty() || PlaylistRuns.isCollection(run))
    }

    private fun arranged(playlistId: String, entries: List<MediaItem>) = scheduleOf(playlistId)?.arrange(entries) ?: entries

    /** This app changed the user's playlists: the contents kept are read again next time. */
    fun playlistsChanged() { changedAtMs = nowMs(); changesNow.value += 1 }

    private val changesNow = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** How many times this app changed the user's playlists: the Playlists page reads its list again when it has. */
    val changes: kotlinx.coroutines.flow.StateFlow<Int> get() = changesNow

    /** Lets go of what's kept (watched marks changed): the next ask fetches again. */
    suspend fun forget(playlistId: String? = null) = lock.withLock {
        if (playlistId == null) kept.clear() else kept.remove(PlaylistRuns.playlist(playlistId))
    }

    /**
     * What's in each of [playlistIds], for the Playlists page's stacks (core `PlaylistStacks`): as kept from last
     * time at once, then, a few at a time, read again where that's older than [STRUCTURE_MS] and the playlist
     * changed since (its [versions] now, by id: `MediaItem.version`; not known: always). Said whole,
     * so the page doesn't rearrange itself as each arrives, then again when a playlist's own record moves on
     * (the player's stop can arrive after the page is back). One that can't be read is left out; one
     * holding no video is empty. One watched both ways is as in the one watched last ([currentRun]).
     */
    fun contentsOf(playlistIds: List<String>, versions: Map<String, String> = emptyMap()): kotlinx.coroutines.flow.Flow<Map<String, List<MediaItem>>> = kotlinx.coroutines.flow.flow {
        val before = playlistIds.mapNotNull { id -> cached(currentRun(id))?.let { id to arranged(currentRun(id), it) } }.toMap()
        if (before.isNotEmpty()) emit(before)
        val few = kotlinx.coroutines.sync.Semaphore(AT_ONCE)
        val now = coroutineScope {
            playlistIds.map { id ->
                async {
                    few.acquire()
                    try {
                        id to entries(id, fresherThanMs = STRUCTURE_MS, version = versions[id])
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        id to before[id]
                    } finally {
                        few.release()
                    }
                }
            }.awaitAll()
        }
        loadSchedules()
        val found = now.mapNotNull { (id, entries) -> entries?.let { id to it } }.toMap()
        known.collect { records ->
            emit(found.mapValues { (id, entries) -> records[knownKey(currentRun(id))]?.let { arranged(currentRun(id), dev.raven.core.playlists.PlaylistRecords.apply(entries, it)) } ?: entries })
        }
    }

    // Titles about to play as a sitting of a playlist (title id → playlist id): said where the play
    // starts (the playlist's page, its card on Home, a title opened from a playlist, the
    // next one rolling on in it). Nothing else is a playlist sitting: no guessing from what was played.
    private val started = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    // Sittings playing now (title id → playlist id): their stop goes to the playlist's own record.
    private val sittings = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    /** [itemId] is being started from [playlistId]: a sitting of that playlist, and what follows comes from it. */
    fun startedFrom(playlistId: String, itemId: String) = started.update { m ->
        val next = (m - itemId) + (itemId to playlistId)
        if (next.size > MAX_STARTED) next.entries.drop(next.size - MAX_STARTED).associate { it.key to it.value } else next
    }

    /** The playlist [itemId] is being started from, if any, left as it is. */
    fun startingFrom(itemId: String): String? = started.value[itemId]

    /** The playlist [itemId] is being started from, if any (a download's play counts for it), taken once. */
    fun startedPlaylist(itemId: String): String? {
        val from = started.value[itemId] ?: return null
        started.update { it - itemId }
        return from
    }

    /** [itemId] plays on its own after all (started elsewhere since): not a playlist sitting. */
    fun playsOnItsOwn(itemId: String) {
        started.update { it - itemId }
        sat.update { it - itemId }
        startedInGroup.update { it - itemId }
        onChannel.update { it - itemId }
    }

    // What's about to play on a channel (title id → channel id): it moves the user's place there, not their own marks.
    private val onChannel = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    /** [playing] is about to play on its channel, the user watching alone. */
    fun startedOnChannel(playing: dev.raven.core.channels.ChannelPlaying) {
        playsOnItsOwn(playing.itemId)
        onChannel.value = mapOf(playing.itemId to playing.channelId)
    }

    /**
     * What the channel goes on with now that [playing] has played to its end, about to play; null when there's nothing more
     * for the user. Asked only then, never queued ahead: what follows depends on what was watched to its end.
     */
    suspend fun nextOnChannel(playing: dev.raven.core.channels.ChannelPlaying): dev.raven.core.channels.ChannelPlaying? =
        runCatching { server.tuneChannel(playing.channelId, after = playing) }.getOrNull()
            ?.let { dev.raven.core.channels.ChannelPlaying(playing.channelId, it.startMs, it.itemId) }?.also(::startedOnChannel)

    /** Says [item] plays on a channel, once, if it does: the Companion puts the user's own state back when it stops. */
    private suspend fun saidOnChannel(item: MediaItem): Boolean {
        val channel = onChannel.value[item.id] ?: return false
        onChannel.update { it - item.id }
        server.keepChannelState(item.id, channel, ownState(item))
        return true
    }

    /** The user's own state for [item] as the server has it now. */
    private suspend fun ownState(item: MediaItem): dev.raven.core.model.UserState =
        runCatching { server.userData(item.id) }.getOrNull()
            ?.let { dev.raven.core.model.UserState(played = it.played, positionMs = it.positionMs, lastPlayedMs = it.lastPlayedMs, playCount = it.playCount) } ?: item.user

    // Titles about to play for a watch group from one of its playlists (title id → playlist and group): the
    // playlist's order says what follows, but the play is the group's, never a sitting in the user's own record.
    private val startedInGroup = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Pair<String, String>>>(emptyMap())

    /** [itemId] is being started for group [groupId], from its playlist [playlistId]. */
    fun startedForGroup(playlistId: String, itemId: String, groupId: String) {
        playsOnItsOwn(itemId)
        startedInGroup.update { m -> if (m.size >= MAX_STARTED) mapOf(itemId to (playlistId to groupId)) else m + (itemId to (playlistId to groupId)) }
    }

    /**
     * The playlist [item] is a sitting of, if any, and what follows it there: only when it was started
     * from a playlist (its page, its card, the one before it in it), never guessed from what was played.
     * Said as the player starts (queues too): a sitting's own state for the user is kept, to be put back
     * when it stops, and its stop counts in the playlist's own record.
     */
    suspend fun contextOf(item: MediaItem): PlaylistContext? {
        if (saidOnChannel(item)) return null
        startedInGroup.value[item.id]?.let { (playlistId, groupId) ->
            val listed = runCatching { entries(playlistId, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return null
            val entries = groups().withId(groupId)?.let { schedule(playlistId, it) }?.arrange(listed) ?: listed
            val at = entries.indexOfFirst { it.id == item.id }.takeIf { it >= 0 } ?: return null
            return remember(playlistId, entries, at, groupId)
        }
        val from = started.value[item.id] ?: return null
        // The rewatch was stopped (or the title taken off its watchlist) meanwhile: the user's own play.
        if (PlaylistRuns.isApart(from) && recordFor(from, null) == null) return null
        val entries = runCatching { inOrder(from, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return null
        // A special with no place in the show's order can still be part of its rewatch: nothing follows it.
        val at = PlaylistPlaces.placeIndex(entries, item.id).takeIf { it >= 0 || PlaylistRuns.isTitle(from) } ?: return null
        val id = entries.getOrNull(at)?.id ?: item.id
        // Left and started again: the first sitting is over, and the user's own state back, before this one is said.
        server.stopsSettled()
        if (sittings.value[id] == null) {
            val own = runCatching { server.userData(id) }.getOrNull()
            server.keepOwnState(id, from, own?.let { dev.raven.core.model.UserState(played = it.played, positionMs = it.positionMs, lastPlayedMs = it.lastPlayedMs, playCount = it.playCount) } ?: item.user)
            sittings.update { it + (id to from) }
        }
        sat.update { m -> (m - id + (id to from)).let { if (it.size > MAX_SAT) it.entries.drop(it.size - MAX_SAT).associate { e -> e.key to e.value } else it } }
        if (at < 0) return null
        return remember(from, entries, at)
    }

    private suspend fun remember(playlistId: String, entries: List<MediaItem>, at: Int, groupId: String? = null): PlaylistContext {
        // A break comes next: playback stops there, and the playlist's page says how long it is.
        val group = groups().withId(groupId)
        if (dev.raven.core.playlists.PlaylistBreaks.stopsAfter(loadGuides()[PlaylistRuns.playlist(playlistId)]?.takeIf { startYearOf(playlistId, group) == null }, entries, at, if (groupId == null) watchedIn(playlistId) else emptySet(), group)) return PlaylistContext(playlistId, at, entries.size, null, nameOf(playlistId))
        // On a broadcast schedule it stops at a title whose day hasn't come.
        if (entries.getOrNull(at + 1)?.let { next -> schedule(playlistId, group)?.dayOf(next.id) }?.let { it > today() } == true) return PlaylistContext(playlistId, at, entries.size, null, nameOf(playlistId))
        // Entries from the Companion's facts are ids and watch state only: the next one is read whole.
        // A rewatch or a watchlist goes past what's marked watched in it.
        val following = if (PlaylistRuns.isApart(playlistId)) entries.drop(at + 1).firstOrNull { !it.user.played } else entries.getOrNull(at + 1)
        val next = following?.let { n -> if (n.name.isNotEmpty()) n else runCatching { server.getItem(n.id) }.getOrDefault(n) }
            ?.copy(playlistId = playlistId, watchGroupId = groupId)
        // The next one rolls on as a sitting of this playlist too (a group's is said as it starts, `playStartMs`).
        if (next != null && groupId == null) startedFrom(playlistId, next.id)
        return PlaylistContext(playlistId, at, entries.size, next, nameOf(playlistId))
    }

    private val names = HashMap<String, String>()

    /** A playlist's name, for "Next in …" (from the list kept, else asked once); none for a show or film of its own (a rewatch, one on a watchlist), which goes on episode by episode. */
    private suspend fun nameOf(run: String): String? {
        if (PlaylistRuns.isTitle(run)) return null
        val playlistId = PlaylistRuns.playlist(run)
        lock.withLock { names[playlistId] }?.let { return it }
        val name = runCatching { server.getItem(playlistId).name }.getOrNull() ?: return null
        lock.withLock { names[playlistId] = name }
        return name
    }

    /**
     * Follows every playback stop (for as long as it runs): a playlist sitting's stop goes to that
     * playlist's own record (watched, or where it left off; where the playlist carries on from).
     */
    suspend fun followStops() {
        server.playStops.collect { stop ->
            if (stop.forGroup) return@collect
            val from = sittings.value[stop.itemId] ?: return@collect
            sittings.update { it - stop.itemId }
            if (stop.recordedByServer) {
                // The Companion moved the record on as the server heard the stop: read it as it is now.
                runCatching { records.get(from) }.getOrNull()?.let { r -> known.update { it + (knownKey(from) to r) } }
                endIfOver(from)
                return@collect
            }
            val raw = runCatching { rawEntries(from, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return@collect
            val record = recordFor(from, raw) ?: return@collect
            val runtime = raw.firstOrNull { it.id == stop.itemId }?.runtimeMs
            save(dev.raven.core.playlists.PlaylistRecords.stopped(record, stop.itemId, stop.positionMs, runtime, ended = false, atMs = nowMs()))
            endIfOver(from)
        }
    }

    // What was played as a sitting lately (title id → playlist or rewatch), for putting back what played on by itself.
    private val sat = kotlinx.coroutines.flow.MutableStateFlow<Map<String, String>>(emptyMap())

    /**
     * "Still watching?" went unanswered ([rewind]) and what was playing were sittings: their own record goes back to
     * where the last press was, the user's own marks being back already. Says which it was; null: the user's own plays.
     */
    suspend fun rewound(rewind: dev.raven.core.playback.StillWatching.Rewind): String? {
        val run = sat.value[rewind.back.itemId] ?: return null
        val record = recordFor(run, null, fresh = true) ?: return run
        val again = rewind.rolled.toSet() + rewind.back.itemId
        save(record.copy(
            watched = record.watched - again,
            resume = record.resume - again + (rewind.back.itemId to rewind.back.positionMs),
            lastId = rewind.back.itemId, lastAtMs = nowMs(),
        ))
        onMarked()
        return run
    }

    /** What's playing here now as sittings, by item. */
    val sittingsNow: kotlinx.coroutines.flow.StateFlow<Map<String, String>> get() = sittings

    /** What [itemId], playing here now, is a sitting of; null: the user's own play (or a group's). */
    fun sittingNow(itemId: String): String? = sittings.value[itemId]

    /** Whether [item] belongs to [run]: an episode of the show (or the film itself), or a title of the playlist. */
    suspend fun inRun(run: String, item: MediaItem): Boolean =
        if (PlaylistRuns.isTitle(run)) dev.raven.core.playlists.Rewatches.holds(run, item)
        else runCatching { rawEntries(run, fresherThanMs = STRUCTURE_MS) }.getOrNull().orEmpty().any { it.id == item.id }

    /** What [itemId] was last played as a sitting of, this run. */
    fun satIn(itemId: String): String? = sat.value[itemId]

    // ---- Rewatches: a show watched again, beside the user's own Watched marks (core Rewatches) ----

    /** [showId]'s rewatch while there is one, as known this run. */
    fun rewatchOf(showId: String?): dev.raven.core.playlists.PlaylistRecord? = showId?.let { known.value[knownKey(PlaylistRuns.rewatch(it))] }

    /** [rewatchOf] in [records] ([recordsNow] as a page follows it). */
    fun rewatchIn(records: Map<String, dev.raven.core.playlists.PlaylistRecord>, showId: String?): dev.raven.core.playlists.PlaylistRecord? =
        showId?.let { records[knownKey(PlaylistRuns.rewatch(it))] }

    // How a show's page was last looked at, where the user chose (show id → as its rewatch).
    private val shownAs = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Boolean>>(emptyMap())

    /** The page of show [showId] was switched to its rewatch ([rewatch]), or away from it. */
    fun showAs(showId: String, rewatch: Boolean) = shownAs.update { it + (knownKey(showId) to rewatch) }

    /** The rewatch a show's page opens on where nothing says which way: the one under way, unless the user last looked at their own marks. */
    fun rewatchToShow(showId: String): String? = rewatchOf(showId)?.playlistId?.takeIf { shownAs.value[knownKey(showId)] != false }

    /**
     * How a details page opens (what its pill switches): the [group], rewatch or watchlist it was opened from ([playlist]), a
     * show's as its rewatch while one is under way ([rewatchToShow]); null: Individual. A group's id, or a rewatch's or a watchlist's run.
     */
    fun viewingOf(itemId: String, group: String?, playlist: String?): String? =
        group ?: playlist?.takeIf(PlaylistRuns::isApart) ?: if (playlist == null) rewatchToShow(itemId) else null

    /** The rewatch's or watchlist's record a page viewed as [viewing] ([viewingOf]) shows, by [records]; null: a group's, Individual, a rewatch that's over or a title taken off its list. */
    fun shownApart(records: Map<String, dev.raven.core.playlists.PlaylistRecord>, viewing: String?): dev.raven.core.playlists.PlaylistRecord? =
        viewing?.takeIf(PlaylistRuns::isApart)?.let { records[knownKey(it)] }

    /**
     * Starts watching [showId] again, from [fromId] on (an episode, or a season's id; null: the beginning), or over
     * again from there where a rewatch is under way. The user's own marks stay as they are. Throws when it can't
     * be saved, changing nothing. False: the show has nothing to watch.
     */
    suspend fun startRewatch(showId: String, fromId: String? = null): Boolean {
        val run = PlaylistRuns.rewatch(showId)
        val started = dev.raven.core.playlists.Rewatches.start(showId, rawEntries(run), fromId, nowMs()) ?: return false
        val now = records.put(started)
        showAs(showId, true)
        known.update { it + (knownKey(run) to now) }
        onMarked()
        return true
    }

    /** Ends [showId]'s rewatch and its progress; the user's own marks were never touched. Throws when it can't be saved, changing nothing. */
    suspend fun stopRewatch(showId: String) {
        val run = PlaylistRuns.rewatch(showId)
        records.remove(run)
        known.update { it - knownKey(run) }
        shownAs.update { it - knownKey(showId) }
        onMarked()
    }

    /**
     * [item] (an episode, a season or the show) marked [watched] in [run] (a rewatch, or a title on a watchlist), or not: the user's own
     * marks stay as they are. Marked to its end, a rewatch is over. Throws when it can't be saved, changing nothing.
     */
    suspend fun markIn(run: String, item: MediaItem, watched: Boolean) {
        val entries = rawEntries(run, fresherThanMs = STRUCTURE_MS)
        // Read as kept now (a sitting elsewhere may have moved it on since).
        val record = recordFor(run, null, fresh = true) ?: return
        val ids = entries.filter { it.id == item.id || it.seasonId == item.id || it.seriesId == item.id }.map { it.id }.toSet().ifEmpty { setOf(item.id) }
        val now = records.put(dev.raven.core.playlists.Rewatches.mark(record, entries, ids, watched, nowMs()))
        known.update { it + (knownKey(run) to now) }
        endIfOver(run)
        onMarked()
    }

    /** What Play on show [showId]'s card plays while it's being watched again and nothing in it is new to the user: the rewatch's next episode. */
    suspend fun nextInRewatch(showId: String): MediaItem? {
        val record = rewatchOf(showId) ?: return null
        val entries = runCatching { entries(record.playlistId) }.getOrNull() ?: return null
        return dev.raven.core.playlists.Rewatches.next(record, entries)?.copy(playlistId = record.playlistId)
    }

    /** A rewatch watched to its last episode ends by itself (nothing for a playlist). Its episodes are read afresh first: one may have been added. */
    private suspend fun endIfOver(run: String) {
        if (!PlaylistRuns.isRewatch(run)) return
        val record = known.value[knownKey(run)] ?: return
        fun over(entries: List<MediaItem>?) = entries != null && dev.raven.core.playlists.Rewatches.over(record, entries)
        if (!over(runCatching { rawEntries(run, STRUCTURE_MS) }.getOrNull()) || !over(runCatching { rawEntries(run, 0) }.getOrNull())) return
        runCatching { stopRewatch(PlaylistRuns.playlist(run)) }
    }

    // ---- Watchlists: each title's own place on each of them (core Watchlists) ----

    /** What's in [title], in order, with the user's own marks (a playlist's: its own record's): what tells where they are in it. */
    suspend fun ownEntries(title: dev.raven.core.playlists.WatchlistTitle, fresh: Boolean = false): List<MediaItem> {
        if (fresh) server.stopsSettled()
        val within = if (fresh) 0L else KEEP_MS
        if (title.kind == dev.raven.core.model.ItemKind.PLAYLIST) return entries(title.id, fresherThanMs = within)
        return rawEntries(PlaylistRuns.listed(title.id, title.kind, ""), fresherThanMs = within)
    }

    /** The user's place in [run] on its watchlist, as kept now; null when it has none. Throws when it can't be asked. */
    suspend fun placeNow(run: String): dev.raven.core.playlists.PlaylistRecord? {
        server.stopsSettled()
        return records.get(run)
    }

    /** [record] becomes the place in its title on its watchlist (moved there). Throws when it can't be saved, changing nothing. */
    suspend fun putOnList(record: dev.raven.core.playlists.PlaylistRecord) {
        val now = records.put(record)
        known.update { it + (knownKey(record.playlistId) to now) }
        onMarked()
    }

    /** When [title] was last watched on the user's own ([entries]: with their own marks), as far as anything tells; 0: never. */
    suspend fun ownLastMs(title: dev.raven.core.playlists.WatchlistTitle, entries: List<MediaItem>): Long = when (title.kind) {
        dev.raven.core.model.ItemKind.PLAYLIST -> records.get(title.id)?.lastAtMs ?: 0L
        dev.raven.core.model.ItemKind.SERIES -> maxOf(
            showsPlayed()[title.id] ?: 0L, entries.maxOfOrNull { it.user.lastPlayedMs ?: 0L } ?: 0L,
            entries.filter { !it.user.played && it.user.positionMs > 0 }.maxOfOrNull { e -> server.userData(e.id).lastPlayedMs ?: 0L } ?: 0L,
        )
        else -> entries.maxOfOrNull { e -> server.userData(e.id).lastPlayedMs ?: 0L } ?: 0L
    }

    /**
     * The user's own progress in [title] becomes [place] (its record on a watchlist): only what differs from their own marks in
     * [entries] is marked, unmarked or resumed elsewhere; a playlist's own record takes it whole. Throws when something
     * can't be saved: asked again, it does what's left.
     */
    suspend fun takeOver(title: dev.raven.core.playlists.WatchlistTitle, entries: List<MediaItem>, place: dev.raven.core.playlists.PlaylistRecord) {
        if (title.kind == dev.raven.core.model.ItemKind.PLAYLIST) {
            val own = records.get(title.id) ?: dev.raven.core.playlists.PlaylistRecord(title.id)
            save(own.copy(watched = place.watched, resume = place.resume, lastId = place.lastId, lastAtMs = nowMs()))
        } else {
            val own = dev.raven.core.playlists.Watchlists.ownPlace(place.playlistId, entries, 0)
            val differ = entries.withIndex().filter { dev.raven.core.playlists.Watchlists.changed(it.value, own, place) }
            val few = kotlinx.coroutines.sync.Semaphore(AT_ONCE)
            coroutineScope {
                differ.map { (i, e) ->
                    async {
                        few.acquire()
                        try {
                            // Dated as watched on the list, in order, so what follows is after the last of them.
                            val at = place.lastAtMs.takeIf { it > 0 } ?: nowMs()
                            val resume = place.resume[e.id] ?: 0L
                            if (e.id in place.watched) server.saveUserData(e.id, 0, true, at - (entries.size - i) * 1_000L)
                            else {
                                if (e.user.played || resume == 0L) server.setPlayed(e.id, false)
                                if (resume > 0) server.saveUserData(e.id, resume, false, at)
                            }
                        } finally { few.release() }
                    }
                }.awaitAll()
            }
        }
        forget(title.id)
        onMarked()
    }

    /**
     * [run] (a title on a watchlist) from [fromId] on (an episode or title in it, or a season's id; null: the beginning),
     * [resumeMs] into it: when it's put on the list, or started again there. The user's own marks stay as they are.
     * Throws when it can't be saved, changing nothing.
     */
    suspend fun startOnList(run: String, fromId: String? = null, resumeMs: Long = 0) {
        val now = records.put(dev.raven.core.playlists.Watchlists.start(run, rawEntries(run, fresherThanMs = STRUCTURE_MS), fromId, nowMs(), resumeMs))
        known.update { it + (knownKey(run) to now) }
        onMarked()
    }

    /** [run]'s place on its watchlist goes with it: it was taken off, or the list deleted. Throws when it can't be saved, changing nothing. */
    suspend fun takenOff(run: String) {
        records.remove(run)
        known.update { it - knownKey(run) }
        onMarked()
    }

    /** [run]'s record on its watchlist; made when the server has none (the lists were made before it kept them), null when it can't be asked. */
    private suspend fun onList(run: String): dev.raven.core.playlists.PlaylistRecord? {
        known.value[knownKey(run)]?.let { return it }
        return try {
            (records.get(run) ?: records.put(dev.raven.core.playlists.PlaylistRecord(run))).also { r -> known.update { it + (knownKey(run) to r) } }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * What each of [lists] carries on with, for Home's names (core `WatchlistTabs`): every title on it with something left,
     * played or not, in `Watchlists.inOrder`. Each card stands for
     * its title on that list, so playing it counts there alone. One finished stays on its list, off Home.
     */
    suspend fun listCards(lists: List<dev.raven.core.playlists.Watchlist>): List<MediaItem> = coroutineScope {
        if (lists.all { it.titles.isEmpty() }) return@coroutineScope emptyList()
        loadRecords()
        val few = kotlinx.coroutines.sync.Semaphore(AT_ONCE)
        lists.flatMap { list ->
            list.titles.map { title ->
                async {
                    few.acquire()
                    try { cardOn(list, title) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } finally { few.release() }
                }
            }.awaitAll().filterNotNull().let { on -> dev.raven.core.playlists.Watchlists.inOrder(on, { dev.raven.core.rows.ContinueAndNext.started(it.first) }, { it.second }, { it.third }) }.map { it.first }
        }
    }

    private suspend fun cardOn(list: dev.raven.core.playlists.Watchlist, title: dev.raven.core.playlists.WatchlistTitle): Triple<MediaItem, dev.raven.core.playlists.WatchlistTitle, dev.raven.core.playlists.PlaylistRecord>? {
        val run = list.run(title)
        val record = onList(run) ?: return null
        val entries = dev.raven.core.playlists.PlaylistRecords.apply(rawEntries(run, fresherThanMs = STRUCTURE_MS), record)
        val next = dev.raven.core.playlists.Watchlists.next(record, entries) ?: return null
        val named = if (next.name.isNotEmpty()) next else server.getItem(next.id).copy(user = next.user)
        val one = PlaylistRuns.isTitle(run)
        val card = named.copy(
            playlistId = run, playlistCard = true, playlistName = title.name.takeUnless { one },
            playlistPlace = if (one) null else dev.raven.core.model.PlaylistPlaceNote(entries.indexOfFirst { it.id == next.id } + 1, entries.size),
        )
        return Triple(card, title, record)
    }

    /** What comes next on its watchlist in [within] (a show or season in [run]); all of it watched: its first. Null when it isn't in it. */
    suspend fun nextOnList(run: String, within: MediaItem): MediaItem? {
        val record = onList(run) ?: return null
        val entries = runCatching { rawEntries(run, fresherThanMs = STRUCTURE_MS) }.getOrNull().orEmpty().filter { it.seriesId == within.id || it.seasonId == within.id }
        return (dev.raven.core.playlists.Watchlists.next(record, entries) ?: entries.firstOrNull())?.let { n -> if (n.name.isNotEmpty()) n else runCatching { server.getItem(n.id) }.getOrDefault(n) }?.copy(playlistId = run)
    }

    /** Where the user is in [run] on its watchlist, in a few words; null when it can't be read. */
    suspend fun placeOnList(run: String): dev.raven.core.words.Words? {
        val record = onList(run) ?: return null
        val raw = runCatching { rawEntries(run, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return null
        return dev.raven.core.playlists.Watchlists.place(record, dev.raven.core.playlists.PlaylistRecords.apply(raw, record))
    }

    /** Playlists (and what's on the watchlists) sat in since [sinceMs] (their own records), the most recent first: what "Shows you're watching" follows. */
    suspend fun satInSince(sinceMs: Long): List<dev.raven.core.playlists.PlaylistRecord> =
        loadRecords().filter { it.lastAtMs >= sinceMs && it.lastId != null }
            // Only put on a watchlist so far: not being watched yet.
            .filterNot { PlaylistRuns.isListed(it.playlistId) && it.watched.isEmpty() && it.resume.isEmpty() }.sortedByDescending { it.lastAtMs }

    /** A playlist's name, for the Downloads page; a rewatch's is its show's. */
    suspend fun name(playlistId: String): String? = nameOf(PlaylistRuns.playlist(playlistId))

    /**
     * A sitting played on this device without a connection, sent now: into the playlist's own
     * record as any sitting's stop is. Throws when the record can't be saved (it's sent again later).
     */
    suspend fun stoppedOffline(playlistId: String, itemId: String, positionMs: Long, runtimeMs: Long?, played: Boolean) {
        val raw = rawEntries(playlistId, fresherThanMs = STRUCTURE_MS)
        // A rewatch stopped (or a title taken off its watchlist) meanwhile: nothing to count it in.
        val record = recordFor(playlistId, raw, fresh = true) ?: if (PlaylistRuns.isApart(playlistId)) return else error("No record for $playlistId")
        val next = dev.raven.core.playlists.PlaylistRecords.stopped(record, itemId, positionMs, runtimeMs, ended = played, atMs = nowMs())
        records.put(next)
        known.update { it + (knownKey(playlistId) to next) }
        if (PlaylistRuns.isRewatch(playlistId)) {
            // Seen for the first time: the user's own too.
            val own = server.userData(itemId)
            if (!own.played) server.saveUserData(itemId, if (played) 0 else positionMs, played, nowMs())
            endIfOver(playlistId)
        }
    }

    /** What's left to watch in [playlistId] from where it was left (by its own record), for packing a trip. */
    suspend fun remaining(playlistId: String): List<MediaItem> {
        val entries = inOrder(playlistId, fresherThanMs = STRUCTURE_MS)
        val from = PlaylistPlaces.lastPlayed(entries) ?: 0
        return entries.drop(from).filterNot { it.user.played }
    }

    /**
     * The playlists the user is watching, for Home's Continue Watching and Next Up (core
     * `ContinueAndNext.withPlaylists`): each one sat in lately (its own record), with what carries on from
     * where it was left; finished ones drop out. Each card stands for its playlist ([MediaItem.playlistId]):
     * playing it is a sitting of that playlist. One on its broadcast schedule is there while something is
     * due; when the next one is, is in Coming up and on its page. Reads only the records and the playlists'
     * kept contents and names.
     */
    suspend fun underWayOnHome(max: Int = 12): dev.raven.core.rows.PlaylistsUnderWay {
        val now = nowMs()
        val since = now - PlaylistPlaces.ACTIVE_MS
        if (loadRecords().none { !PlaylistRuns.isListed(it.playlistId) && (it.lastId != null || it.startYear != null) }) return dev.raven.core.rows.PlaylistsUnderWay()
        val (active, guides) = activeRecords(since)
        // Good until the user's day turns (something comes round), or a break ends before that.
        var until = (today() + 1) * DAY_MS - utcOffsetMs()
        val due = dueOnSchedules().map { on -> dev.raven.core.rows.PlaylistPlace(scheduleCard(on), known.value[knownKey(on.first)]?.lastAtMs ?: 0L, due = true) }
        // One finished while the app was closed goes now.
        active.forEach { endIfOver(it.playlistId) }
        val places = due + active.mapNotNull { r ->
            val entries = runCatching { entries(r.playlistId, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return@mapNotNull null
            val place = entries.indexOfFirst { it.id == r.lastId }.takeIf { it >= 0 } ?: return@mapNotNull null
            // On a break: back on Home when it's over (the Playlists page keeps it meanwhile, with how long is left).
            val guide = guides[r.playlistId]
            dev.raven.core.playlists.PlaylistBreaks.now(guide, entries, r.watched, now)?.endsAtMs?.let { until = minOf(until, it) }
            if (rested(r, guide, entries, place, since)) return@mapNotNull null
            // Opening the card opens the playlist at this entry; playing it is a sitting of it.
            PlaylistPlaces.continueFrom(entries, place)?.let { dev.raven.core.rows.PlaylistPlace(it.copy(playlistId = r.playlistId, playlistCard = true), r.lastAtMs) }
        }
        val shown = places.distinctBy { it.card.cardId }.take(max)
        val names = namesOf(shown.mapNotNull { it.card.playlistId }.filterNot(PlaylistRuns::isRewatch))
        return dev.raven.core.rows.PlaylistsUnderWay(shown.map { p -> p.copy(card = p.card.copy(playlistName = names[PlaylistRuns.playlist(p.card.playlistId!!)])) }, until)
    }

    /**
     * When each show was last watched on its own, by id, from the last [SHOWS_LOOKED_AT] films and episodes: for a
     * playlist's place among Next Up's shows. Empty when it can't be read.
     */
    suspend fun showsPlayed(): Map<String, Long> =
        runCatching { server.recentlyPlayed(SHOWS_LOOKED_AT) }.getOrDefault(emptyList())
            .mapNotNull { e -> e.seriesId?.let { s -> e.user.lastPlayedMs?.let { s to it } } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.max() }

    /** The names of [runs]' playlists, by playlist: as kept on the device, those missing or old read in one request. */
    private suspend fun namesOf(runs: List<String>): Map<String, String> {
        val ids = runs.map(PlaylistRuns::playlist).distinct()
        if (ids.isEmpty()) return emptyMap()
        val account = server.currentAccountKey
        val kept = namesKept?.takeIf { it.account == account.orEmpty() }
            ?: account?.let { a -> runCatching { cache?.read(a, NAMES_KEY, NamesKept.serializer()) }.getOrNull() }
        val fresh = kept != null && nowMs() - kept.atMs < STRUCTURE_MS && kept.atMs >= changedAtMs
        if (fresh && ids.all { it in kept!!.names }) { namesKept = kept; return kept!!.names }
        val read = runCatching { server.cardsFor(ids) }.getOrNull()?.filter { it.name.isNotEmpty() }?.associate { it.id to it.name } ?: return kept?.names.orEmpty()
        val now = NamesKept(account.orEmpty(), nowMs(), kept?.names.orEmpty().filterKeys { it in ids } + read)
        namesKept = now
        account?.let { a -> runCatching { cache?.write(a, NAMES_KEY, now, NamesKept.serializer()) } }
        return now.names
    }

    @kotlinx.serialization.Serializable
    private data class NamesKept(val account: String, val atMs: Long, val names: Map<String, String>)

    @kotlin.concurrent.Volatile
    private var namesKept: NamesKept? = null

    /** A playlist's card on its broadcast schedule: its next title, due or not, saying which. */
    private fun scheduleCard(on: Pair<String, BroadcastPace>): MediaItem =
        on.second.next!!.copy(playlistId = on.first, playlistCard = true, onSchedule = on.second.cardNote)

    /** The playlists followed on their broadcast schedule with something due, the latest due first. */
    private suspend fun dueOnSchedules(): List<Pair<String, BroadcastPace>> = onSchedules().filter { it.second.isDue }

    /** The playlists followed on their broadcast schedule that belong on Home: those with something due, the latest due first, then those with only days to come, the nearest first. */
    private suspend fun onSchedules(): List<Pair<String, BroadcastPace>> {
        val today = today()
        val all = loadRecords().filter { it.startYear != null }.mapNotNull { r ->
            val schedule = schedule(r.playlistId) ?: return@mapNotNull null
            val entries = runCatching { entries(r.playlistId, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return@mapNotNull null
            BroadcastPace(schedule, entries, today).takeIf { it.onHome(r.lastAtMs.takeIf { _ -> r.lastId != null }?.let(::day)) }?.let { r.playlistId to it }
        }
        val (due, waiting) = all.partition { it.second.isDue }
        return due.sortedByDescending { it.second.nextDay } + waiting.sortedBy { it.second.nextDay }
    }

    /**
     * What comes round in the next [days] days on the broadcast schedules the user and their groups follow,
     * for the Coming up page: the user's own and each group's apart.
     */
    suspend fun comingRound(from: Long, days: Int): List<dev.raven.core.comingup.ScheduledPlaylist> {
        loadRecords()
        loadSchedules()
        val account = server.currentAccountKey.orEmpty() + "|"
        val own = known.value.filterKeys { it.startsWith(account) }.values.filter { it.startYear != null }.map { it.playlistId to null as dev.raven.core.partners.WatchGroup? }
        val theirs = groups().flatMap { g -> g.titles.filter { g.followsBroadcast(it.id) }.map { it.id to g } }
        return (own + theirs).mapNotNull { (id, group) ->
            val inside = scheduleOf(id, group)?.parts.orEmpty().filter { it.day in from until from + days }
            if (inside.isEmpty()) return@mapNotNull null
            val byId = runCatching { server.titleItems(PlaylistRuns.playlist(id)) }.getOrNull()?.associateBy { it.id } ?: return@mapNotNull null
            val name = group?.titles?.firstOrNull { it.id == id }?.name ?: nameOf(id) ?: return@mapNotNull null
            dev.raven.core.comingup.ScheduledPlaylist(id, name, group, inside.mapNotNull { p -> byId[p.itemId]?.let { p.day to it } })
        }
    }

    /** The records sat in since [since], the latest first (with a break after it, counted from when that ends), and what the plugin says. */
    private suspend fun activeRecords(since: Long): Pair<List<dev.raven.core.playlists.PlaylistRecord>, Map<String, dev.raven.core.playlists.PlaylistGuide>> {
        // One followed on its broadcast schedule goes by its dates ([dueOnSchedules]), not by when it was last watched.
        // What's on a watchlist is under that list's name ([listCards]).
        val all = loadRecords().filter { it.lastId != null && !PlaylistRuns.isBroadcast(it.playlistId) && !PlaylistRuns.isListed(it.playlistId) }
        val guides = if (all.isEmpty()) emptyMap() else loadGuides()
        fun longest(id: String) = guides[PlaylistRuns.playlist(id)]?.breaks.orEmpty().maxOfOrNull { it.lengthMs } ?: 0L
        return all.filter { it.lastAtMs + longest(it.playlistId) >= since }.sortedByDescending { it.lastAtMs }.take(LOOK_IN) to guides
    }

    /** Whether [r]'s playlist is left out for now: on a break, or left (or its break over) before [since]. */
    private fun rested(r: dev.raven.core.playlists.PlaylistRecord, guide: dev.raven.core.playlists.PlaylistGuide?, entries: List<MediaItem>, place: Int, since: Long): Boolean =
        r.lastAtMs + dev.raven.core.playlists.PlaylistBreaks.restMs(guide, entries, place) < since ||
            dev.raven.core.playlists.PlaylistBreaks.now(guide, entries, r.watched, nowMs()) != null

    /**
     * The playlists sat in lately and not finished (their own records), for a movie night's deal: each one's
     * name, the entry it carries on with (carrying the playlist, so playing it is a sitting) and the entries
     * after that not watched in it yet.
     */
    suspend fun underWay(): List<dev.raven.core.nights.PlaylistUnderWay> {
        val since = nowMs() - PlaylistPlaces.ACTIVE_MS
        val (active, guides) = activeRecords(since)
        val due = dueOnSchedules().mapNotNull { (id, pace) ->
            val next = pace.next!!.copy(playlistId = id)
            dev.raven.core.nights.PlaylistUnderWay(nameOf(id) ?: return@mapNotNull null, next, pace.ahead)
        }
        // A rewatch is the user's own, not something for the evening.
        return due + active.filterNot { PlaylistRuns.isRewatch(it.playlistId) }.mapNotNull { r ->
            val entries = runCatching { entries(r.playlistId, fresherThanMs = STRUCTURE_MS) }.getOrNull() ?: return@mapNotNull null
            val place = entries.indexOfFirst { it.id == r.lastId }.takeIf { it >= 0 } ?: return@mapNotNull null
            if (rested(r, guides[r.playlistId], entries, place, since)) return@mapNotNull null
            val next = PlaylistPlaces.continueFrom(entries, place) ?: return@mapNotNull null
            val at = entries.indexOfFirst { it.id == next.id }
            val ahead = entries.drop(at + 1).filterNot { it.user.played }.map { it.id }.toSet()
            dev.raven.core.nights.PlaylistUnderWay(nameOf(r.playlistId) ?: return@mapNotNull null, next.copy(playlistId = r.playlistId), ahead)
        }
    }

    /**
     * Marks everything in [playlistId] up to and including [itemId] watched in the playlist (or,
     * [watched] false, from it on not), in its own record: the user's own marks stay as they are.
     * [itemId] may be a whole show or season in the playlist: all its episodes count.
     */
    suspend fun markUpTo(playlistId: String, itemId: String, watched: Boolean) {
        val raw = rawEntries(playlistId, fresherThanMs = 0)
        // Read as kept now (a sitting elsewhere may have moved it on since).
        val record = recordFor(playlistId, raw, fresh = true) ?: return
        val marked = dev.raven.core.playlists.PlaylistRecords.markUpTo(record, schedule(playlistId)?.arrange(raw) ?: raw, itemId, watched)
        // Watched from here again: its breaks too.
        val again = if (watched) emptySet() else dev.raven.core.playlists.PlaylistBreaks.from(loadGuides()[PlaylistRuns.playlist(playlistId)], raw, itemId)
        save(marked.copy(watched = marked.watched - again))
        onMarked()
    }

    /**
     * [playlistId] from the beginning again: its own record emptied (what was watched in it, resume points,
     * breaks passed and where it was left; the broadcast schedule it follows stays), so it also leaves Home until it's played
     * from again. The user's own marks stay as they are. Throws when it can't be saved, changing nothing.
     */
    suspend fun reset(playlistId: String) {
        val empty = records.put(dev.raven.core.playlists.PlaylistRecord(playlistId, startYear = known.value[knownKey(playlistId)]?.startYear))
        known.update { it + (knownKey(playlistId) to empty) }
        onMarked()
    }

    companion object {
        private const val NAMES_KEY = "playlist-names"
        /** How many of the films and episodes watched last say when each show was. */
        const val SHOWS_LOOKED_AT = 60
        const val KEEP_MS = 60_000L
        private const val DAY_MS = 86_400_000L
        /** How long what a playlist holds is trusted before it's read again (watch state comes fresh regardless). */
        const val STRUCTURE_MS = 6 * 60 * 60_000L
        /** How long it's trusted while the playlist itself hasn't changed: Jellyfin answers for one playlist by going through them all. */
        const val UNCHANGED_MS = 7 * 24 * 60 * 60_000L
        /** How many video playlists are looked through for one being watched. */
        const val LOOK_IN = 20
        /** How long what the plugin says about playlists is kept before it's read again (a playlist's page always reads it). */
        const val GUIDES_MS = 10 * 60_000L
        /** How many playlists' contents are asked for at once for the Playlists page. */
        const val AT_ONCE = 3
        /** Titles remembered as about to play from a playlist (a queue started from one can be long). */
        const val MAX_STARTED = 1000
        /** Sittings remembered for "Still watching?". */
        const val MAX_SAT = 50
    }
}
