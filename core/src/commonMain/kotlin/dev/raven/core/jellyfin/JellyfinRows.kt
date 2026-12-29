package dev.raven.core.jellyfin

import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.jellyfin.JellyfinClient.Companion.BECAUSE_TTL_MS

import dev.raven.core.jellyfin.JellyfinClient.SavedRows

import dev.raven.core.jellyfin.JellyfinClient.Companion.LATEST_JOB

import dev.raven.core.jellyfin.JellyfinClient.Companion.ROW_FIELDS

import dev.raven.core.jellyfin.JellyfinClient.Companion.WIDE_DEFAULT



import dev.raven.core.LibrarySort
import dev.raven.core.MediaServer
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.DiscoveredServer
import dev.raven.core.model.ExternalSubtitle
import dev.raven.core.model.ImageKind
import dev.raven.core.model.ItemImages
import dev.raven.core.model.InvalidCredentialsException
import dev.raven.core.model.MediaItem
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.MediaSource
import dev.raven.core.model.Person
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.VersionOption
import dev.raven.core.model.QuickConnectRequest
import dev.raven.core.model.SavedAccount
import dev.raven.core.model.RemoteUserData
import dev.raven.core.model.SearchResults
import dev.raven.core.model.SegmentKind
import dev.raven.core.model.TrickplayInfo
import dev.raven.core.model.ItemKind
import dev.raven.core.model.ServerAddress
import dev.raven.core.model.ServerUser
import dev.raven.core.model.SessionState
import dev.raven.core.model.SavedServer
import dev.raven.core.pages.Codecs
import dev.raven.core.pages.StreamInfo
import dev.raven.core.pages.VideoStreamInfo
import kotlinx.coroutines.sync.withLock
import dev.raven.core.model.AddressCheck
import dev.raven.core.model.StreamKind
import dev.raven.core.model.SubtitleDelivery
import dev.raven.core.model.subtitleMimeType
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
import dev.raven.core.pages.QuerySort
import dev.raven.core.pages.ResolutionFilter
import dev.raven.core.pages.WatchFilter
import dev.raven.core.playback.ChannelClip
import dev.raven.core.playback.ChannelTest
import dev.raven.core.playback.DeviceCapabilities
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowStyle
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.ClientRequestException
import io.ktor.client.plugins.HttpTimeout
import dev.raven.core.syncplay.ServerTimeSample
import dev.raven.core.syncplay.SyncPlayGroup
import dev.raven.core.syncplay.SyncPlayRequest
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.onEach
import io.ktor.client.call.save
import io.ktor.client.plugins.plugin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * "Because you watched" from the plugin's facts (made overnight: what was played lately and the
 * server's similar titles for the films and shows of it), the rows made here by the app's own rules
 * (core `BecauseYouWatched`), each seed's similar titles read as cards with today's watch state in one
 * request. Null without the plugin (or if it fails); empty while it's still making them after a start.
 */
internal suspend fun JellyfinClient.companionBecause(): List<MediaRow>? {
    if (!companionHas("becausefacts")) return null
    val facts = runCatching { get("Raven", "Because", "Facts").decode<BecauseFactsDto>() }.getOrNull() ?: return null
    val recent = facts.recent.map { r ->
        MediaItem(
            normalizeId(r.id), r.name.orEmpty(), itemKind(r.kind),
            seriesId = r.seriesId?.let(::normalizeId), seriesName = r.seriesName,
            user = dev.raven.core.model.UserState(played = true),
        )
    }
    val similar = facts.similar.associate { normalizeId(it.titleId) to it.itemIds.map(::normalizeId) }
    return runCatching {
        dev.raven.core.rows.BecauseYouWatched.rows(recent, similar = { seed -> cardsFor(similar[seed].orEmpty()) })
    }.getOrNull()
}

/**
 * Home's heaviest rows in one request to the plugin, kept as the answers Home's own requests
 * would get, so its row jobs (and app rows on other pages) find them already there. Nothing
 * happens without the plugin; a failure just leaves the jobs to ask as usual.
 */
internal suspend fun JellyfinClient.homeBundle(skip: Set<String>, combine: Boolean) {
    if (!companionHas("home")) return
    // The one row, or the two: hidden, or kept because nothing changed, its titles aren't asked for.
    val wantsResume = (if (combine) dev.raven.core.rows.ContinueAndNext.KEY else "home/continue_watching") !in skip
    val wantsNextUp = (if (combine) dev.raven.core.rows.ContinueAndNext.KEY else "home/next_up") !in skip
    // Continue Reading and Listening come along (each a second's sort by date played when asked alone).
    val books = ("home/continue_reading" !in skip || "home/continue_listening" !in skip) && mayHoldBooks()
    val wantsReading = books && "home/continue_reading" !in skip
    val wantsListening = books && "home/continue_listening" !in skip
    val libraries = lastViews().orEmpty().filter { "home/latest/${it.id}" !in skip }.mapNotNull { v ->
        when (v.collection) {
            CollectionKind.MOVIES -> v to "Movie"
            CollectionKind.TV_SHOWS -> v to "Series"
            else -> null
        }
    }
    if (!wantsResume && !wantsNextUp && !wantsReading && !wantsListening && libraries.isEmpty()) return
    val since = answers.changesNow()
    runCatching {
        val bundle = withQueryOriginHere("Home in one request") {
            get(
                "Raven", "Home",
                query = mapOf(
                    "resume" to wantsResume, "nextUp" to wantsNextUp, "because" to false, "limit" to rowLimit,
                    "reading" to wantsReading.takeIf { it }, "listening" to wantsListening.takeIf { it },
                    "latest" to libraries.joinToString(",") { (v, kind) -> "${dashless(listOf(v.id))}:$kind" }.ifEmpty { null },
                ),
            ).decode<HomeBundleDto>()
        }
        bundle.resume?.let { keepList(arrayOf("UserItems", "Resume"), resumeQuery(null, null), it.map { d -> d.toMediaItem() }, since) }
        bundle.nextUp?.let { keepList(arrayOf("Shows", "NextUp"), nextUpQuery(), it.map { d -> d.toMediaItem() }, since) }
        bundle.latest.forEach { l ->
            val id = normalizeId(l.libraryId)
            val (view, kind) = libraries.firstOrNull { it.first.id == id } ?: return@forEach
            keepList(arrayOf("Items"), queryParams(view.id, kind, if (kind == "Movie") "DateCreated" else "DateLastContentAdded", "Descending", null, null), l.items.map { d -> d.toMediaItem() }, since)
        }
        // An older Companion leaves these out: the rows then ask as usual.
        bundle.reading?.let { keepList(arrayOf("Items"), booksQuery(null, "IsResumable", rowLimit), it.map { d -> d.toMediaItem() }, since) }
        bundle.readingDone?.let { keepList(arrayOf("Items"), booksQuery(null, "IsPlayed", 10), it.map { d -> d.toMediaItem() }, since) }
        bundle.listening?.let { keepList(arrayOf("UserItems", "Resume"), listeningQuery(), it.map { d -> d.toMediaItem() }, since) }
    }
}

internal fun JellyfinClient.becauseKey() = "because|${accountKey ?: "$baseUrl|$userId"}"

/** What a row asked the server, so the row can be continued ([moreOfRow]). */
internal fun JellyfinClient.rowMore(vararg segments: String, query: Map<String, Any?>): dev.raven.core.rows.RowMore =
    dev.raven.core.rows.RowMore(segments.toList(), query.filterValues { it != null }.mapValues { it.value.toString() })

internal fun JellyfinClient.viewsKey() = "views/${accountKey ?: "$baseUrl|$userId"}"

/** The library list as last read (this run or a previous one), or null. */
internal suspend fun JellyfinClient.lastViews(): List<MediaItem>? {
    val key = viewsKey()
    knownViews?.takeIf { it.first == key }?.let { return it.second }
    return textCache?.get(key)?.let { runCatching { JellyfinJson.decodeFromString(ListSerializer(MediaItem.serializer()), it) }.getOrNull() }
}

/**
 * Home's rows as independent jobs, all started at once: Continue Watching, Next Up, "Latest
 * in…" each library and "Because you watched". The libraries themselves aren't a Home row:
 * each app lists them already (the phone's Libraries tab, the TV menu).
 */
internal fun JellyfinClient.homeJobs(fresh: Boolean = false, skip: Set<String> = emptySet(), combine: Boolean = false): List<dev.raven.core.rows.RowJob> {
    // With the Companion plugin, Home's heaviest rows come in one request first; each job then
    // finds its answer kept (or asks as usual when the plugin isn't there or didn't answer).
    val bundle = kotlinx.coroutines.sync.Mutex()
    var bundled = false
    val first: suspend () -> Unit = { bundle.withLock { if (!bundled) { bundled = true; homeBundle(skip, combine) } } }
    // The groups' row and "Because you watched" find nothing in it: they start at once beside it.
    val apart = dev.raven.core.rows.BecauseYouWatched.slots().keys + dev.raven.core.partners.TogetherRow.KEY
    return homeJobList(fresh, skip, combine).map { job -> if (job.keys.isNotEmpty() && job.keys.keys.all { it in apart }) job else job.after(first) }
}

/**
 * Whether any of the user's libraries could hold books or audiobooks (a Books library, or one of
 * mixed or unknown kind). Continue Reading and Continue Listening ask the server to sort the whole
 * library by date played (over a second each on a large one), so with none they ask nothing. The
 * library list as last read serves (it's asked for Home anyway); unknown yet: assume they could.
 */
internal suspend fun JellyfinClient.mayHoldBooks(): Boolean {
    val views = lastViews() ?: runCatching { views() }.getOrNull() ?: return true
    return views.any { it.collection == null || it.collection == CollectionKind.BOOKS || it.collection == CollectionKind.MIXED }
}

/** How long an empty Continue Reading or Listening is taken as still empty, unless watch state changes first. */
internal const val QUIET_ROW_MS = 10 * 60_000L

private fun JellyfinClient.quietKey(row: String) = "${accountKey ?: "$baseUrl|$userId"}|$row"

internal suspend fun JellyfinClient.stillQuiet(row: String): Boolean = quietLock.withLock { (quietRows[quietKey(row)] ?: 0L) > nowEpochMs() }

internal suspend fun JellyfinClient.keepQuiet(row: String) = quietLock.withLock { quietRows[quietKey(row)] = nowEpochMs() + QUIET_ROW_MS }

internal fun JellyfinClient.homeJobList(fresh: Boolean, skip: Set<String>, combine: Boolean): List<dev.raven.core.rows.RowJob> {
    suspend fun nextUp() = items("Shows", "NextUp", query = nextUpQuery())
    // What's half-watched with a group lives on the group's card when Watching together is shown, never twice.
    suspend fun ownResume(): List<MediaItem> {
        val items = resumeItems(parentId = null, types = null)
        if (items.isEmpty()) return items
        val (features, info) = runCatching { featuresAndPartners() }.getOrNull() ?: return items
        if (dev.raven.core.partners.WatchPartners.RESUME_FEATURE !in features || info == null) return items
        return dev.raven.core.partners.WatchPartners.continueWatching(items, info.groups, togetherShown = dev.raven.core.partners.TogetherRow.KEY !in skip)
    }
    // Continue Watching and Next Up as one row, or the two rows: the user's own (what's watched with groups has its own row).
    val watching = if (combine) listOf(
        dev.raven.core.rows.RowJob(dev.raven.core.rows.ContinueAndNext.TITLE, dev.raven.core.rows.ContinueAndNext.KEY) {
            coroutineScope {
                val resume = async { ownResume() }
                val next = async { nextUp() }
                dev.raven.core.rows.ContinueAndNext.merge(resume.await(), next.await()).let {
                    if (it.isEmpty()) emptyList() else listOf(MediaRow(dev.raven.core.rows.ContinueAndNext.KEY, dev.raven.core.rows.ContinueAndNext.TITLE, it, WIDE_DEFAULT, mixesNext = true))
                }
            }
        },
    ) else listOf(
        dev.raven.core.rows.RowJob(words("row_continue_watching"), "home/continue_watching") {
            ownResume().let { if (it.isEmpty()) emptyList() else listOf(MediaRow("home/continue_watching", words("row_continue_watching"), it, WIDE_DEFAULT, resumeMore(null, null))) }
        },
        dev.raven.core.rows.RowJob(words("row_next_up"), "home/next_up") {
            nextUp().let { if (it.isEmpty()) emptyList() else listOf(MediaRow("home/next_up", words("row_next_up"), it, WIDE_DEFAULT, rowMore("Shows", "NextUp", query = mapOf("limit" to rowLimit, "fields" to ROW_FIELDS)))) }
        },
    )
    return watching + listOf(
        // The groups' progress, right below the user's own.
        dev.raven.core.rows.RowJob(dev.raven.core.partners.TogetherRow.TITLE, dev.raven.core.partners.TogetherRow.KEY) {
            watchingTogether().let { if (it.isEmpty()) emptyList() else listOf(MediaRow(dev.raven.core.partners.TogetherRow.KEY, dev.raven.core.partners.TogetherRow.TITLE, it, WIDE_DEFAULT)) }
        },
        dev.raven.core.rows.RowJob(words("row_continue_listening"), "home/continue_listening") {
            if (!mayHoldBooks() || stillQuiet("home/continue_listening")) return@RowJob emptyList()
            items("UserItems", "Resume", query = listeningQuery()).also { if (it.isEmpty()) keepQuiet("home/continue_listening") }.let { if (it.isEmpty()) emptyList() else listOf(MediaRow("home/continue_listening", words("row_continue_listening"), it, RowDisplay())) }
        },
        dev.raven.core.rows.RowJob(words("row_continue_reading"), "home/continue_reading") {
            if (!mayHoldBooks() || stillQuiet("home/continue_reading")) return@RowJob emptyList()
            continueReading(null).also { if (it.isEmpty()) keepQuiet("home/continue_reading") }.let { if (it.isEmpty()) emptyList() else listOf(MediaRow("home/continue_reading", words("row_continue_reading"), it, RowDisplay())) }
        },
        dev.raven.core.rows.RowJob(dev.raven.core.rows.UnwatchedFavourites.TITLE, dev.raven.core.rows.UnwatchedFavourites.KEY) {
            coroutineScope {
                // The rows above ask for the same lists, and the answers are shared; a hidden one's is never asked for.
                val resume = async { if (hiddenWatching(skip, combine, "home/continue_watching")) emptyList() else runCatching { ownResume() }.getOrDefault(emptyList()) }
                val next = async { if (hiddenWatching(skip, combine, "home/next_up")) emptyList() else runCatching { nextUp() }.getOrDefault(emptyList()) }
                val favourites = items("Items", query = unwatchedFavouritesQuery(null))
                dev.raven.core.rows.UnwatchedFavourites.notUnderWay(favourites, resume.await() + next.await()).let {
                    if (it.isEmpty()) emptyList() else listOf(MediaRow(dev.raven.core.rows.UnwatchedFavourites.KEY, dev.raven.core.rows.UnwatchedFavourites.TITLE, it, RowDisplay()))
                }
            }
        },
        dev.raven.core.rows.RowJob.showing(LATEST_JOB) { show ->
            coroutineScope {
                // A library's "Latest in…" row the page hides is never asked for.
                fun wanted(view: MediaItem) = view.collection in setOf(CollectionKind.MOVIES, CollectionKind.TV_SHOWS, CollectionKind.HOME_VIDEOS, null) &&
                    "home/latest/${view.id}" !in skip
                // Some servers take seconds to list libraries: show the rows for the list from
                // last time straight away, then add (or drop) whatever the fresh list changes.
                val started = mutableMapOf<String, kotlinx.coroutines.Deferred<List<MediaItem>>>()
                fun start(view: MediaItem) = started.getOrPut(view.id) { async { latestIn(view) } }
                suspend fun rowsFor(list: List<MediaItem>) = list.mapNotNull { view ->
                    start(view).await().takeIf { it.isNotEmpty() }?.let { MediaRow("home/latest/${view.id}", words("row_latest_in", view.name), it, RowDisplay(), latestMore(view)) }
                }
                val known = lastViews()?.filter(::wanted)
                known?.forEach { start(it) }
                // Read lately (and no library changed since): the kept list serves, nothing asked.
                if (known != null && viewsRecent()) return@coroutineScope rowsFor(known)
                val fresh = async { try { views() } catch (e: Exception) { if (e is CancellationException || known == null) throw e; known } }
                if (known != null && !fresh.isCompleted) runCatching { show(rowsFor(known)) }
                val list = fresh.await().filter(::wanted)
                val ids = list.map { it.id }.toSet()
                started.filterKeys { it !in ids }.values.forEach { it.cancel() }
                rowsFor(list)
            }
        },
        dev.raven.core.rows.RowJob.making(words("row_because_you_watched"), dev.raven.core.rows.BecauseYouWatched.slots()) { becauseYouWatched(fresh) },
    )
}

/**
 * "Because you watched" rows. They're the slowest thing on Home for a large library (sorting
 * everything played by date, then asking for similar titles several times) and barely change
 * hour to hour, so they're remembered for [BECAUSE_TTL_MS], on the device, unless [fresh].
 */
/**
 * "Because you watched", worked out once however many pages show it at the same moment. Rows
 * kept from earlier get their cards' watched marks and progress read afresh (one small request,
 * itself shared and let go when watch state changes), so a day-old row never shows old ticks.
 */
internal suspend fun JellyfinClient.becauseYouWatched(fresh: Boolean): List<MediaRow> {
    val (rows, saved) = if (fresh) becauseYouWatchedNow(true)
    else answers.get(becauseKey(), dev.raven.core.cache.AnswerKind.SIMILAR) { becauseYouWatchedNow(false) }.first
    // None yet (the plugin is still making them after a restart): asked again next time, not kept.
    if (rows.isEmpty()) answers.forget { key, _ -> key == becauseKey() }
    return if (saved) runCatching { withFreshUserData(rows) }.getOrDefault(rows) else rows
}

/** [rows] with each card's watch state as the server has it now (nothing else asked for). */
internal suspend fun JellyfinClient.withFreshUserData(rows: List<MediaRow>): List<MediaRow> {
    val ids = rows.flatMap { r -> r.items.map { it.id } }.distinct()
    if (ids.isEmpty()) return rows
    val now = items(
        "Items",
        query = mapOf(
            "ids" to dashless(ids), "userId" to userId, "enableImages" to false,
            "enableTotalRecordCount" to false, "fields" to null,
        ),
    ).associateBy { it.id }
    return rows.map { r -> r.copy(items = r.items.map { item -> now[item.id]?.let { item.copy(user = it.user) } ?: item }) }
}

/** The rows, and whether they were kept from earlier (true) rather than just made. */
@OptIn(ExperimentalTime::class)
internal suspend fun JellyfinClient.becauseYouWatchedNow(fresh: Boolean): Pair<List<MediaRow>, Boolean> {
    // From the plugin's overnight facts, with today's watch state: nothing costly asked here.
    companionBecause()?.let { return it to false }
    val key = "because/${accountKey ?: "$baseUrl|$userId"}"
    val now = Clock.System.now().toEpochMilliseconds()
    if (!fresh) {
        val known = savedBecause?.takeIf { savedBecauseKey == key }
            ?: textCache?.get(key)
                ?.let { runCatching { JellyfinJson.decodeFromString(SavedRows.serializer(), it) }.getOrNull() }
                ?.also { savedBecause = it; savedBecauseKey = key }
        if (known != null && now - known.savedAtMs in 0 until BECAUSE_TTL_MS) return known.rows to true
    }
    val rows = dev.raven.core.rows.BecauseYouWatched.rows(lastWatchedSeeds(), ::similar)
    val saved = SavedRows(now, rows)
    savedBecause = saved
    savedBecauseKey = key
    runCatching { textCache?.put(key, JellyfinJson.encodeToString(SavedRows.serializer(), saved)) }
    return rows to false
}

/**
 * What "Because you watched" grows from: the few films and episodes finished most recently, asked
 * for as lightly as the server allows (no count of everything played, no pictures, no extra fields).
 */
internal suspend fun JellyfinClient.lastWatchedSeeds(): List<MediaItem> = items(
    "Items",
    query = mapOf(
        "userId" to userId,
        "includeItemTypes" to "Movie,Episode",
        "recursive" to true,
        "filters" to "IsPlayed",
        "sortBy" to "DatePlayed",
        "sortOrder" to "Descending",
        "limit" to 8,
        "enableTotalRecordCount" to false,
        "enableImages" to false,
    ),
)

/**
 * What's new in a library, as a plain sorted lookup where possible: films by when they were
 * added, shows by when they last got an episode. Jellyfin's own "latest" groups new episodes
 * into their shows across the whole library, which is slow on large libraries.
 */
internal suspend fun JellyfinClient.latestIn(view: MediaItem): List<MediaItem> = when (view.collection) {
    CollectionKind.MOVIES -> query(view.id, "Movie", "DateCreated")
    CollectionKind.TV_SHOWS -> query(view.id, "Series", "DateLastContentAdded")
    else -> latest(view.id)
}

/** How to continue a library's "Latest in…" row (Jellyfin's own grouped latest can't be). */
internal fun JellyfinClient.latestMore(view: MediaItem): dev.raven.core.rows.RowMore? = when (view.collection) {
    CollectionKind.MOVIES -> queryMore(view.id, "Movie", "DateCreated")
    CollectionKind.TV_SHOWS -> queryMore(view.id, "Series", "DateLastContentAdded")
    else -> null
}

internal suspend fun JellyfinClient.latest(parentId: String): List<MediaItem> =
    get("Items", "Latest", query = mapOf("parentId" to parentId, "fields" to ROW_FIELDS, "limit" to rowLimit))
        .decode<List<ItemDto>>().map { it.toMediaItem() }

/** A library's overview rows as independent jobs, all started at once. */
@OptIn(ExperimentalTime::class)
internal fun JellyfinClient.libraryJobs(library: MediaItem): List<dev.raven.core.rows.RowJob> {
    val id = library.id
    val prefix = "library/$id"
    val now = Clock.System.now().toString()
    val jobs = mutableListOf<dev.raven.core.rows.RowJob>()
    fun add(key: String, title: Words, display: RowDisplay = RowDisplay(), more: dev.raven.core.rows.RowMore? = null, load: suspend () -> List<MediaItem>) {
        jobs += dev.raven.core.rows.RowJob(title, "$prefix/$key") { load().let { if (it.isEmpty()) emptyList() else listOf(MediaRow("$prefix/$key", title, it, display, more)) } }
    }

    when (library.collection) {
        CollectionKind.BOOKS -> {
            add("continue_reading", words("row_continue_reading")) { continueReading(id) }
            // Audiobooks live in Books libraries too: carried on in the listening player.
            add("continue_listening", words("row_continue_listening")) {
                items("UserItems", "Resume", query = mapOf("parentId" to id, "limit" to rowLimit, "fields" to ROW_FIELDS, "mediaTypes" to "Audio", "includeItemTypes" to "AudioBook"))
            }
            add("recently_added", words("row_recently_added"), more = queryMore(id, "Book,AudioBook", "DateCreated")) { query(id, "Book,AudioBook", "DateCreated") }
            add("unread", words("row_not_read_yet")) { query(id, "Book,AudioBook", "Random", filters = "IsUnplayed") }
            add("favorites", words("row_favorites"), more = queryMore(id, "Book,AudioBook", "SortName", "Ascending", filters = "IsFavorite")) { query(id, "Book,AudioBook", "SortName", "Ascending", filters = "IsFavorite") }
        }
        CollectionKind.TV_SHOWS -> {
            add("continue_watching", words("row_continue_watching"), WIDE_DEFAULT, more = resumeMore(id, "Episode")) { resumeItems(id, "Episode") }
            add("next_up", words("row_next_up"), WIDE_DEFAULT, more = rowMore("Shows", "NextUp", query = mapOf("parentId" to id, "limit" to rowLimit, "fields" to ROW_FIELDS))) { items("Shows", "NextUp", query = mapOf("parentId" to id, "limit" to rowLimit, "fields" to ROW_FIELDS)) }
            add("recently_added", words("row_recently_added"), more = queryMore(id, "Series", "DateLastContentAdded")) { query(id, "Series", "DateLastContentAdded") }
            add("recently_released", words("row_recently_aired"), WIDE_DEFAULT, more = queryMore(id, "Episode", "PremiereDate", maxPremiere = now)) { query(id, "Episode", "PremiereDate", maxPremiere = now) }
            add("top_unwatched", words("row_top_unwatched"), more = queryMore(id, "Series", "CommunityRating", filters = "IsUnplayed")) { query(id, "Series", "CommunityRating", filters = "IsUnplayed") }
            add("favorites", words("row_favorites"), more = queryMore(id, "Series", "SortName", "Ascending", filters = "IsFavorite")) { query(id, "Series", "SortName", "Ascending", filters = "IsFavorite") }
        }
        else -> {
            val types = if (library.collection == CollectionKind.MOVIES) "Movie" else null
            add("continue_watching", words("row_continue_watching"), WIDE_DEFAULT, more = resumeMore(id, types)) { resumeItems(id, types) }
            add("recently_released", words("row_recently_released"), more = queryMore(id, types, "PremiereDate", maxPremiere = now)) { query(id, types, "PremiereDate", maxPremiere = now) }
            add("recently_added", words("row_recently_added"), more = queryMore(id, types, "DateCreated")) { query(id, types, "DateCreated") }
            add("top_unwatched", words("row_top_unwatched"), more = queryMore(id, types, "CommunityRating", filters = "IsUnplayed")) { query(id, types, "CommunityRating", filters = "IsUnplayed") }
            add("favorites", words("row_favorites"), more = queryMore(id, types, "SortName", "Ascending", filters = "IsFavorite")) { query(id, types, "SortName", "Ascending", filters = "IsFavorite") }
        }
    }
    return jobs
}

internal suspend fun JellyfinClient.books(parentId: String?, filters: String, limit: Int) = items("Items", query = booksQuery(parentId, filters, limit))

internal fun JellyfinClient.booksQuery(parentId: String?, filters: String, limit: Int) = mapOf(
    "userId" to userId, "parentId" to parentId, "includeItemTypes" to "Book", "recursive" to true,
    "filters" to filters, "sortBy" to "DatePlayed", "sortOrder" to "Descending", "limit" to limit, "fields" to ROW_FIELDS,
)

/** Whether Home leaves out the row holding [own]'s titles: that row, or the one row it shares when they're combined. */
private fun hiddenWatching(skip: Set<String>, combine: Boolean, own: String): Boolean =
    (if (combine) dev.raven.core.rows.ContinueAndNext.KEY else own) in skip

/** Favourite films and shows with something left to watch, in one library or all, newest added first. */
internal fun JellyfinClient.unwatchedFavouritesQuery(libraryId: String?): Map<String, Any?> =
    queryParams(libraryId, "Movie,Series", "DateCreated", "Descending", "IsUnplayed,IsFavorite", null)

/** Continue Listening's request: audiobooks under way. */
internal fun JellyfinClient.listeningQuery(): Map<String, Any?> = mapOf("limit" to rowLimit, "fields" to ROW_FIELDS, "mediaTypes" to "Audio", "includeItemTypes" to "AudioBook")

internal fun JellyfinClient.resumeQuery(parentId: String?, types: String?) =
    mapOf("parentId" to parentId, "limit" to rowLimit, "fields" to ROW_FIELDS, "mediaTypes" to "Video", "includeItemTypes" to types)

internal suspend fun JellyfinClient.resumeItems(parentId: String?, types: String?) = items("UserItems", "Resume", query = resumeQuery(parentId, types))

internal fun JellyfinClient.resumeMore(parentId: String?, types: String?) = rowMore("UserItems", "Resume", query = resumeQuery(parentId, types))

internal suspend fun JellyfinClient.query(
    parentId: String,
    types: String?,
    sortBy: String,
    order: String = "Descending",
    filters: String? = null,
    maxPremiere: String? = null,
) = items("Items", query = queryParams(parentId, types, sortBy, order, filters, maxPremiere))

/** A sorted lookup's request, for rows that can be continued. */
internal fun JellyfinClient.queryMore(
    parentId: String,
    types: String?,
    sortBy: String,
    order: String = "Descending",
    filters: String? = null,
    maxPremiere: String? = null,
) = rowMore("Items", query = queryParams(parentId, types, sortBy, order, filters, maxPremiere))

internal fun JellyfinClient.queryParams(
    parentId: String?,
    types: String?,
    sortBy: String,
    order: String,
    filters: String?,
    maxPremiere: String?,
) = mapOf(
        "parentId" to parentId,
        "includeItemTypes" to types,
        "recursive" to true,
        "sortBy" to "$sortBy,SortName",
        "sortOrder" to "$order,Ascending",
        "filters" to filters,
        "maxPremiereDate" to maxPremiere,
        "limit" to rowLimit,
        "fields" to ROW_FIELDS,
        "enableTotalRecordCount" to false,
    )

/**
 * Home's "Watching together" row ([dev.raven.core.partners.TogetherRow]): invites waiting, then
 * one card per group and title (each carrying its group, `MediaItem.watchGroupId`), then the
 * start card. Nothing without the Companion plugin's partners.
 */
internal suspend fun JellyfinClient.watchingTogether(): List<MediaItem> = togetherCards().items

/** The Watching together row's invites and cards, one per group and title. Empty without the Companion plugin's partners. */
internal suspend fun JellyfinClient.togetherCards(): dev.raven.core.partners.TogetherCards = coroutineScope {
    val (features, known) = featuresAndPartners()
    val info = known ?: return@coroutineScope dev.raven.core.partners.TogetherCards(available = false)
    // Each title once (a title can be in several groups), its cards one per group holding it.
    val titles = info.groups.flatMap { g -> g.titles }.distinctBy { it.id }
    // Breaks in a group's playlists: only asked about where a group could have one.
    val guides = async {
        if (GROUP_BREAKS !in features || titles.isEmpty()) emptyMap()
        else runCatching { playlistGuides() }.getOrDefault(emptyList()).filter { it.breaks.isNotEmpty() }.associateBy { it.playlistId }
    }
    val asked = if (titles.isEmpty() && info.incoming.isEmpty()) null else groupTitles()
    val (invites, shared) = if (asked != null) cardsAtOnce(asked, info, titles, guides.await()) else cardsByTitle(info, titles, guides)
    val cards = dev.raven.core.partners.TogetherRow.cards(invites, shared)
    // Each card's progress is the group's own (where the user left it with that group), never their solo resume point.
    if (dev.raven.core.partners.WatchPartners.RESUME_FEATURE !in features) return@coroutineScope cards
    val byId = info.groups.associateBy { it.id }
    val resumed = cards.copy(cards = cards.cards.map { c -> c.copy(item = dev.raven.core.partners.WatchPartners.withGroupResume(c.item, byId[c.groupId])) })
    dev.raven.core.partners.TogetherTabs.inOrder(resumed, info, shared.associate { it.keepUp.seriesId to it.keepUp })
}

/** What the row's cards are made from: the titles invited to, and the shared ones. */
private typealias RowTitles = Pair<List<MediaItem>, List<dev.raven.core.partners.SharedShow>>

private fun unnamed(id: String, name: String) = MediaItem(id, name, ItemKind.SERIES)

/** Where the groups holding title [id] are on one of its breaks now ([items]: its parts). */
private fun resting(guide: dev.raven.core.playlists.PlaylistGuide?, id: String, items: List<MediaItem>, holding: List<dev.raven.core.partners.WatchGroup>): Set<String> =
    if (guide == null) emptySet() else holding.filter { !it.followsBroadcast(id) && onBreak(guide, items, it) }.map { it.id }.toSet()

/** The row's titles from the Companion's one answer ([all]). */
private suspend fun JellyfinClient.cardsAtOnce(
    all: dev.raven.core.partners.GroupTitles,
    info: dev.raven.core.partners.PartnersInfo,
    titles: List<dev.raven.core.partners.GroupTitle>,
    guides: Map<String, dev.raven.core.playlists.PlaylistGuide>,
): RowTitles = coroutineScope {
    val known = all.titles.associateBy { it.id }
    val shown = titles.mapNotNull { known[it.id] }
    // Only a playlist with breaks needs its entries themselves: a break goes by the show or season it follows.
    val breaks = shown.filter { it.id in guides }.map { t ->
        async { t.id to runCatching { resting(guides[t.id], t.id, titleItems(t.id), info.on(t.id)) }.getOrDefault(emptySet()) }
    }.associate { it.await() }
    val keepUps = shown.associate { it.id to it.keepUp(info.groups) }
    // What a card shows that didn't come along (the groups changed in between, or a break's playlist): asked for together.
    val wanted = info.incoming.map { it.seriesId } + shown.flatMap { t ->
        val nexts = info.on(t.id).map { keepUps.getValue(t.id).nextIn(it.id) }
        nexts.filterNotNull() + if (null in nexts || breaks[t.id].orEmpty().isNotEmpty()) listOf(t.id) else emptyList()
    }
    val had = all.cards.associateBy { it.id }
    val cards = had + runCatching { cardsFor(wanted.distinct().filter { it !in had }) }.getOrDefault(emptyList()).associateBy { it.id }
    val names = titles.associate { it.id to it.name }
    RowTitles(
        info.incoming.distinctBy { it.seriesId }.map { cards[it.seriesId] ?: unnamed(it.seriesId, it.seriesName) },
        shown.map { t ->
            dev.raven.core.partners.SharedShow(cards[t.id] ?: unnamed(t.id, names[t.id].orEmpty()), t.order.mapNotNull { cards[it] }, keepUps.getValue(t.id), info.on(t.id).map { it.id }, breaks[t.id].orEmpty())
        },
    )
}

/** The row's titles one by one: each one's parts, then where everyone is in it (a Companion without `standings`). */
private suspend fun JellyfinClient.cardsByTitle(
    info: dev.raven.core.partners.PartnersInfo,
    titles: List<dev.raven.core.partners.GroupTitle>,
    guides: kotlinx.coroutines.Deferred<Map<String, dev.raven.core.playlists.PlaylistGuide>>,
): RowTitles = coroutineScope {
    suspend fun title(id: String, name: String) = runCatching { getItem(id) }.getOrElse { unnamed(id, name) }
    val invites = info.incoming.distinctBy { it.seriesId }.map { r -> async { title(r.seriesId, r.seriesName) } }
    val shows = titles.map { t ->
        async {
            runCatching {
                val items = titleItems(t.id)
                val k = dev.raven.core.partners.KeepUp.of(t.id, items, partnerProgress(t.id), info.groups)
                // The title itself only for a card with nothing of the user's left (waiting on the others), in any of their groups on it.
                val holding = info.on(t.id)
                val resting = resting(guides.await()[t.id], t.id, items, holding)
                val needsTitle = resting.isNotEmpty() || dev.raven.core.partners.TogetherRow.needsTitle(items, k)
                dev.raven.core.partners.SharedShow(if (needsTitle) title(t.id, t.name) else null, items, k, holding.map { it.id }, resting)
            }.getOrNull()
        }
    }
    RowTitles(invites.map { it.await() }, shows.mapNotNull { it.await() })
}

/** The Companion says when everyone in a group finished a part, and which breaks it passed. */
private const val GROUP_BREAKS = "groupbreaks"

/** Whether [group] is on one of [guide]'s breaks now. */
private fun onBreak(guide: dev.raven.core.playlists.PlaylistGuide, items: List<MediaItem>, group: dev.raven.core.partners.WatchGroup): Boolean =
    dev.raven.core.playlists.PlaylistBreaks.now(guide, dev.raven.core.partners.GroupMarks.playlistAsGroupSees(group, items), emptySet(), Clock.System.now().toEpochMilliseconds(), group) != null
