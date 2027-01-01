package dev.raven.core.jellyfin

import dev.raven.core.words.WordsException
import dev.raven.core.words.Words
import dev.raven.core.words.words
import dev.raven.core.words.plural
import dev.raven.core.LibrarySort
import dev.raven.core.MediaServer
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.DiscoveredServer
import dev.raven.core.model.ExternalSubtitle
import dev.raven.core.model.isDrawnPictureSubtitle
import dev.raven.core.model.pictureSubtitleMime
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
import dev.raven.core.playback.PlayerEngine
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
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.utils.io.readAvailable
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.onEach
import io.ktor.client.call.save
import io.ktor.client.plugins.plugin
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * [MediaServer] for Jellyfin, in common Kotlin over Ktor: the same code serves Android (OkHttp
 * engine) and iOS (Darwin engine). Only the endpoints Raven uses are implemented; they're
 * checked against Jellyfin's OpenAPI description in the contract tests.
 */
class JellyfinClient(
    engine: HttpClientEngine,
    private val identity: ClientIdentity,
    private val sessionStorage: SessionStorage,
    private val capabilities: () -> DeviceCapabilities,
    private val playbackSettings: PlaybackSettingsRepository,
    /** Keeps slow-to-make rows ("Because you watched") between app runs. */
    internal val textCache: dev.raven.core.cache.TextCache? = null,
    /** Every request made, for the query analyzer. */
    override val queryLog: dev.raven.core.diagnostics.QueryLog = dev.raven.core.diagnostics.QueryLog(),
    /** This device's own keys, for coming back after losing its sign-in; null where the platform keeps none. */
    deviceKeys: dev.raven.core.account.DeviceKeys? = null,
) : MediaServer {
    /** The device's time zone, ms east of UTC (set by the app): which day is today, for what's coming up. */
    var utcOffsetMs: () -> Long = { 0L }

    /** Titles per row (`MediaServer.rowLimit`): every row request reads it as it's made. */
    @kotlin.concurrent.Volatile
    override var rowLimit: Int = dev.raven.core.rows.RowTitles.DEFAULT
        set(value) { field = dev.raven.core.rows.RowTitles.of(value) }

    /** Home's Next Up request (the plugin's bundle is kept under it too). */
    internal fun nextUpQuery(): Map<String, Any?> = mapOf("limit" to rowLimit, "fields" to ROW_FIELDS)

    internal val http = HttpClient(engine) {
        expectSuccess = true
        install(ContentNegotiation) { json(JellyfinJson) }
        install(WebSockets)
        // Pin the casing: a request with no Accept header gets camelCase from newer servers.
        defaultRequest { header(HttpHeaders.Accept, "application/json; profile=PascalCase") }
        install(HttpTimeout) {
            connectTimeoutMillis = 8_000
            requestTimeoutMillis = 60_000
        }
    }

    /**
     * For addresses outside the server (image providers' files): no Authorization, no tags, no
     * Accept pinning; nothing that says who's asking.
     */
    private val outside by lazy {
        HttpClient(engine) {
            expectSuccess = true
            install(HttpTimeout) { connectTimeoutMillis = 6_000; requestTimeoutMillis = 15_000 }
        }
    }
    private val remoteSizes = mutableMapOf<String, dev.raven.core.admin.ImageFacts?>()
    private val remoteSizesLock = kotlinx.coroutines.sync.Mutex()

    override suspend fun remoteImageFacts(url: String): dev.raven.core.admin.ImageFacts? {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null
        remoteSizesLock.withLock { if (url in remoteSizes) return remoteSizes[url] }
        val size = runCatching {
            outside.prepareGet(url) {
                // Only the start of the file: its header says the size.
                header(HttpHeaders.Range, "bytes=0-${dev.raven.core.comics.ImageSize.READ_BYTES - 1}")
                header(HttpHeaders.Accept, "image/*")
            }.execute { response ->
                val channel = response.bodyAsChannel()
                val buf = ByteArray(dev.raven.core.comics.ImageSize.READ_BYTES)
                var n = 0
                var size: Pair<Int, Int>? = null
                var clear: Boolean? = null
                // Until both the size and see-through-or-not are known (a PNG's tRNS can come a few KB in).
                while (n < buf.size) {
                    val got = channel.readAvailable(buf, n, buf.size - n)
                    if (got <= 0) break
                    n += got
                    val head = buf.copyOf(n)
                    if (size == null) size = dev.raven.core.comics.ImageSize.of(head)
                    if (clear == null) clear = dev.raven.core.comics.ImageSize.transparent(head)
                    if (size != null && clear != null) break
                }
                val head = buf.copyOf(n)
                if (clear == null) clear = dev.raven.core.comics.ImageSize.transparent(head)
                val known = size?.takeIf { it.first > 0 && it.second > 0 }
                if (known == null && clear == null) null else dev.raven.core.admin.ImageFacts(known?.first, known?.second, clear)
            }
        }.getOrNull()
        remoteSizesLock.withLock { remoteSizes[url] = size }
        return size
    }

    init {
        // Every request is timed and put down to where it came from (the query analyzer), and
        // tagged so the Companion plugin can time it on the server too. Anything sent that
        // changes the server lets go of kept answers showing watch state.
        http.plugin(io.ktor.client.plugins.HttpSend).intercept { request ->
            val protocol = request.url.protocol.name
            if (protocol == "ws" || protocol == "wss") return@intercept execute(request)
            val (id, tag) = queryLog.nextTag()
            request.headers.append(QUERY_TAG_HEADER, tag)
            val origin = dev.raven.core.diagnostics.QueryLog.originHere()
            val started = kotlin.time.TimeSource.Monotonic.markNow()
            val method = request.method.value
            val path = request.url.pathSegments.filter { it.isNotEmpty() }.let { segs ->
                // A server at an address with a path (/jellyfin) is named from its own root.
                val base = baseUrl?.let { b -> runCatching { io.ktor.http.Url(b).segments.filter { it.isNotEmpty() } }.getOrNull() }.orEmpty()
                if (base.isNotEmpty() && segs.take(base.size) == base) segs.drop(base.size) else segs
            }.joinToString("/")
            val params = request.url.parameters.build().entries().associate { it.key to it.value.joinToString(",") }
            // Long polls wait on purpose: not costs.
            val sentAuth = request.headers[HttpHeaders.Authorization]
            val counted = params.keys.none { it.equals("waitMs", ignoreCase = true) }
            fun record(outcome: dev.raven.core.diagnostics.QueryOutcome, status: Int?, bytes: Long?, error: String? = null) {
                if (!counted) return
                val ms = started.elapsedNow().inWholeMilliseconds
                val endpoint = dev.raven.core.diagnostics.QueryLog.endpointOf(path)
                queryLog.add(
                    dev.raven.core.diagnostics.QueryRecord(
                        id = id, tag = tag, atMs = nowEpochMs(), method = method, endpoint = endpoint,
                        shape = (if (method == "GET") "" else "$method ") + dev.raven.core.diagnostics.QueryLog.shapeOf(endpoint, params),
                        origin = origin, ms = ms, outcome = outcome, status = status, bytes = bytes,
                        hints = dev.raven.core.diagnostics.QueryHints.of(endpoint, params, ms, bytes),
                        error = error,
                        request = requestOf(path, params),
                    ),
                )
            }
            val call = try {
                execute(request).let { if (counted) it.save() else it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Refused: the server's status (the response check throws before it's returned here); else why nothing came back.
                val refused = (e as? io.ktor.client.plugins.ResponseException)?.response?.status?.value
                if (refused == 401) noticeRefused(sentAuth)
                record(dev.raven.core.diagnostics.QueryOutcome.FAILED, refused, null, if (refused == null) (e::class.simpleName ?: "error") + (e.message?.let { ": " + it.take(80) } ?: "") else null)
                throw e
            }
            val status = call.response.status.value
            val bytes = if (counted) runCatching { call.response.readRawBytes().size.toLong() }.getOrNull() else null
            record(if (status < 400) dev.raven.core.diagnostics.QueryOutcome.FETCHED else dev.raven.core.diagnostics.QueryOutcome.FAILED, status, bytes)
            if (status == 401) noticeRefused(sentAuth)
            // Something sent: lists whose titles depend on watch state go now; the server's
            // UserDataChanged then fixes the marks in the rest.
            if (method != "GET" && status < 400) {
                answers.forget { key, kind -> dependsOnWatchState(key, kind) || kind == dev.raven.core.cache.AnswerKind.COMPANION }
                // Anything sent may change the groups (marks, resume points, invites): the rows read them afresh.
                forgetPartners()
                // A playlist made, added to or removed: whoever keeps the list of them hears it.
                if ("/Playlists" in call.request.url.encodedPath) listsListener?.invoke()
            }
            call
        }
    }

    @OptIn(ExperimentalTime::class)
    internal fun nowEpochMs() = Clock.System.now().toEpochMilliseconds()

    /** Answers kept a little while and shared between pages and rows ([items]). */
    /** The clock kept answers are timed by (a test can move it on). */
    internal var clock: () -> Long = { nowEpochMs() }
    internal val answers = dev.raven.core.cache.AnswerCache({ clock() })

    /**
     * Watch state changed (here or on another device). Lists whose titles depend on it (what's
     * part way, what's next, unwatched or favourites only, by date played) go; every other kept
     * list keeps its titles with each changed one's marks and progress put right in place, so
     * nothing is asked again. Without the states (an older server), every list showing marks goes.
     */
    internal suspend fun watchStateChanged(states: Map<String, dev.raven.core.model.UserState>) {
        quietLock.withLock { quietRows.clear() }
        if (states.isEmpty()) { answers.userDataChanged(); return }
        answers.forget { key, kind -> dependsOnWatchState(key, kind) }
        answers.patch { value -> patchUserData(value, states) }
    }

    /** Let [value] (a kept list of titles) show [states]; the same object when nothing in it changed. */
    @Suppress("UNCHECKED_CAST")
    private fun patchUserData(value: Any, states: Map<String, dev.raven.core.model.UserState>): Any {
        if (value is dev.raven.core.partners.GroupTitles) return value.with(states)
        val list = value as? List<*> ?: return value
        if (list.none { it is MediaItem && it.id in states }) return value
        return (list as List<Any?>).map { if (it is MediaItem) states[it.id]?.let { s -> it.copy(user = s) } ?: it else it }
    }

    /** Whether a kept answer's titles (not just their marks) follow watch state. */
    private fun dependsOnWatchState(key: String, kind: dev.raven.core.cache.AnswerKind): Boolean =
        kind == dev.raven.core.cache.AnswerKind.WATCHING || WATCH_STATE_FILTERS.any { key.contains(it, ignoreCase = true) }

    /** Lets go of every kept answer, for a page refreshed by hand. */
    override suspend fun forgetAnswers() = answers.clear()

    /** Outlives screens, for fire-and-forget reports such as playback stopped. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal var baseUrl: String? = null
    internal var token: String? = null

    override var userId: String? = null
        private set
    override val serverUrl: String? get() = baseUrl

    private fun base() = baseUrl ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("signin_no_server"))

    internal fun url(vararg segments: String, query: Map<String, Any?> = emptyMap()): String =
        URLBuilder(base()).apply {
            appendPathSegments(*segments)
            query.forEach { (k, v) -> if (v != null) parameters.append(k, v.toString()) }
        }.buildString()

    internal fun HttpRequestBuilder.auth() {
        header("Authorization", authorizationHeader())
    }

    internal suspend fun get(vararg segments: String, query: Map<String, Any?> = emptyMap()): HttpResponse =
        http.get(url(*segments, query = query)) { auth() }

    private suspend inline fun <reified T> post(vararg segments: String, body: Any? = null, query: Map<String, Any?> = emptyMap()): HttpResponse =
        http.post(url(*segments, query = query)) {
            auth()
            if (body != null) {
                contentType(ContentType.Application.Json)
                setBody(body as T)
            }
        }

    internal suspend inline fun <reified T> HttpResponse.decode(): T = unpacked()

    // ---- Session ----

    override suspend fun restoreSession(): SessionState {
        var session = sessionStorage.load() ?: return SessionState.NONE
        // Start on the primary server (last account used there) if one is set.
        val primary = sessionStorage.all().firstOrNull { it.primary }
        if (primary != null && !session.sameServer(primary)) session = sessionStorage.select(primary.key) ?: session
        use(session)
        return reconnect()
    }

    // ---- Casting through Jellyfin's receiver ----

    private fun castSignIn(): CastSignIn? {
        val user = userId ?: return null
        val t = token ?: return null
        val base = baseUrl ?: return null
        return CastSignIn(user, identity.deviceId, t, base, serverId ?: current?.serverId)
    }

    override fun castPlay(play: dev.raven.core.cast.CastPlay): String? =
        if (play.items.isEmpty()) null else castSignIn()?.let { JellyfinCast.play(it, play) }

    override fun castCommand(command: dev.raven.core.cast.CastCommand, value: Long?): String? = castSignIn()?.let { JellyfinCast.command(it, command, value) }

    override fun castStatus(message: String): dev.raven.core.cast.CastStatus? = JellyfinCast.status(message)

    /** The signed-in account as stored, for its addresses. */
    private var current: StoredSession? = null

    /** The server's id once seen, so an address leading to a different server is never used. */
    private var serverId: String? = null

    private fun use(session: StoredSession) {
        if (current?.key != session.key) serverId = null
        current = session
        baseUrl = session.serverUrl
        token = session.accessToken
        userId = session.userId
        accountKey = session.key
    }

    internal var accountKey: String? = null
    override val currentAccountKey: String? get() = accountKey

    override suspend fun savedAccounts(): List<SavedAccount> = sessionStorage.all().map { s ->
        SavedAccount(
            key = s.key,
            serverUrl = s.serverUrl,
            serverName = s.serverName.ifBlank { s.serverUrl.substringAfter("://") },
            userId = s.userId,
            userName = s.userName,
            imageUrl = s.imageTag?.let { tag ->
                URLBuilder(s.serverUrl).apply {
                    appendPathSegments("UserImage")
                    parameters.append("userId", s.userId.replace("-", ""))
                    parameters.append("tag", tag)
                }.buildString()
            },
        )
    }

    override suspend fun switchAccount(key: String): SessionState {
        val session = sessionStorage.select(key) ?: return SessionState.NONE
        use(session)
        return reconnect()
    }

    // ---- Addresses (home and away) ----

    override suspend fun sendClientLog(text: String): String {
        val response = http.post(url("ClientLog", "Document")) {
            auth()
            contentType(ContentType.Text.Plain)
            setBody(text)
        }
        return response.decode<ClientLogDocumentResponseDto>().fileName ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("report_log_not_saved"))
    }

    override suspend fun servers(): List<SavedServer> {
        val accounts = savedAccounts()
        return sessionStorage.all().groupBy { it.serverUrl.trimEnd('/') }.map { (url, sessions) ->
            // Every account on a server keeps the same addresses.
            val s = sessions.first()
            SavedServer(
                url = url,
                name = s.serverName.ifBlank { url.substringAfter("://") },
                local = s.localUrl, vpn = s.vpnUrl, remote = s.remoteUrl,
                primary = sessions.any { it.primary },
                accounts = accounts.filter { it.serverUrl.trimEnd('/') == url },
                active = baseUrl.takeIf { current?.serverUrl?.trimEnd('/') == url },
            )
        }.sortedByDescending { it.primary }
    }

    /** Applies [change] to every saved account on [serverUrl]'s server, keeping the current one current. */
    private suspend fun updateServer(serverUrl: String, change: (StoredSession) -> StoredSession) {
        sessionStorage.all().filter { it.serverUrl.trimEnd('/') == serverUrl.trimEnd('/') }.forEach { sessionStorage.update(change(it)) }
        current = current?.let { c -> sessionStorage.all().firstOrNull { it.key == c.key } ?: c }
    }

    override suspend fun saveServerAddresses(serverUrl: String, local: String?, vpn: String?, remote: String?): SessionState {
        fun clean(typed: String) = addressCandidates(typed).firstOrNull { it.startsWith("http") }
        // Keep the form that answers as this server; otherwise what was typed, with a scheme.
        suspend fun resolve(input: String?): String? {
            val typed = input?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return null
            return (testAddress(typed, serverUrl) as? AddressCheck.Reached)?.takeIf { it.sameServer }?.url ?: clean(typed)
        }
        val l = resolve(local)
        val v = resolve(vpn)
        val r = resolve(remote)
        updateServer(serverUrl) { it.copy(localUrl = l, vpnUrl = v, remoteUrl = r) }
        val isCurrent = current?.serverUrl?.trimEnd('/') == serverUrl.trimEnd('/')
        return if (isCurrent) reconnect() else SessionState.VALID
    }

    override suspend fun setPrimaryServer(serverUrl: String) {
        sessionStorage.all().forEach { s -> sessionStorage.update(s.copy(primary = s.serverUrl.trimEnd('/') == serverUrl.trimEnd('/'))) }
        current = current?.let { c -> sessionStorage.all().firstOrNull { it.key == c.key } ?: c }
    }

    override suspend fun testAddress(input: String, serverUrl: String?): AddressCheck {
        val start = kotlin.time.TimeSource.Monotonic.markNow()
        val found = probe(input, PROBE_TIMEOUT_MS) ?: return AddressCheck.Failed(dev.raven.core.words.words("address_no_server", input.trim()))
        val millis = start.elapsedNow().inWholeMilliseconds
        val expected = when {
            serverUrl == null || serverUrl.trimEnd('/') == current?.serverUrl?.trimEnd('/') -> serverId ?: current?.serverId
            else -> sessionStorage.all().firstOrNull { it.serverUrl.trimEnd('/') == serverUrl.trimEnd('/') }?.serverId
        }
        return AddressCheck.Reached(found.url, found.name, millis, sameServer = expected == null || found.id == expected)
    }

    override suspend fun reconnect(): SessionState {
        val s = current ?: return checkSession()
        if (serverId == null) serverId = s.serverId
        pickAddress(s.addresses)?.let { baseUrl = it }
        val state = checkSession()
        // Learn which server this is, so other addresses are only ever used for the same one.
        if (state == SessionState.VALID && serverId == null) {
            serverId = runCatching { JellyfinJson.decodeFromString<PublicSystemInfoDto>(http.get(url("System", "Info", "Public")).bodyAsText()).id }.getOrNull()
        }
        if (serverId != null && s.serverId != serverId) {
            val id = serverId
            runCatching { updateServer(s.serverUrl) { it.copy(serverId = id) } }
        }
        return state
    }

    private data class Probed(val url: String, val name: String, val id: String?)

    /** The first of [input]'s forms (scheme, port) where a Jellyfin server answers. */
    private suspend fun probe(input: String, timeoutMs: Long): Probed? = coroutineScope {
        val probes = addressCandidates(input).map { candidate ->
            async {
                withTimeoutOrNull(timeoutMs) {
                    runCatching {
                        val info = http.get("$candidate/System/Info/Public").bodyAsText().let { JellyfinJson.decodeFromString<PublicSystemInfoDto>(it) }
                        if (info.id != null) Probed(candidate, info.serverName ?: candidate, info.id) else null
                    }.getOrNull()
                }
            }
        }
        probes.awaitAll().firstNotNullOfOrNull { it }
    }

    /**
     * Tries every address at once and takes the first in order (local before remote) that answers
     * as this account's server. The local one gets a short wait: away from home it never answers.
     */
    private suspend fun pickAddress(addresses: List<String>): String? = coroutineScope {
        if (addresses.size < 2) return@coroutineScope null
        val tries = addresses.mapIndexed { i, url ->
            async {
                withTimeoutOrNull(if (i == 0) LOCAL_PROBE_TIMEOUT_MS else PROBE_TIMEOUT_MS) {
                    runCatching {
                        val info = http.get("$url/System/Info/Public").bodyAsText().let { JellyfinJson.decodeFromString<PublicSystemInfoDto>(it) }
                        info.takeIf { it.id != null && (serverId == null || it.id == serverId) }
                    }.getOrNull()
                }
            }
        }
        for ((i, t) in tries.withIndex()) {
            val info = t.await() ?: continue
            tries.drop(i + 1).forEach { it.cancel() }
            serverId = info.id
            return@coroutineScope addresses[i]
        }
        null
    }

    override suspend fun forgetAccount(key: String) {
        require(key != accountKey) { "Sign out of the current account instead" }
        val session = sessionStorage.all().firstOrNull { it.key == key } ?: return
        sessionStorage.remove(key)
        forgetRemembered(key)
        trusted?.forget(session, session.serverUrl)
        // Revoke its token so the server's device list stays tidy; fine if the server is away.
        runCatching {
            http.post("${session.serverUrl.trimEnd('/')}/Sessions/Logout") {
                header("Authorization", authHeader(session.accessToken))
            }
        }
    }

    override suspend fun checkSession(): SessionState = try {
        get("Users", "Me")
        SessionState.VALID
    } catch (e: ClientRequestException) {
        // The server answered: the token was revoked or the user removed. Only a 401 says so: a 403 comes
        // with a good sign-in (an access schedule, no remote access, a proxy in between), and passes.
        if (e.response.status.value == 401) SessionState.EXPIRED else SessionState.UNREACHABLE
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        SessionState.UNREACHABLE
    }

    override suspend fun findServer(input: String): ServerAddress = coroutineScope {
        // Probe every candidate at once; take the first that answers, in preference order.
        val probes = addressCandidates(input).map { candidate ->
            async {
                withTimeoutOrNull(PROBE_TIMEOUT_MS) {
                    runCatching {
                        val info = http.get("$candidate/System/Info/Public").bodyAsText().let { JellyfinJson.decodeFromString<PublicSystemInfoDto>(it) }
                        if (info.id != null) ServerAddress(candidate, info.serverName ?: candidate) else null
                    }.getOrNull()
                }
            }
        }
        probes.awaitAll().firstNotNullOfOrNull { it } ?: error("No Jellyfin server found at \"$input\"")
    }

    override fun discoverServers(): Flow<DiscoveredServer> = ServerSearch { address ->
        probe(address, LOCAL_PROBE_TIMEOUT_MS)?.let { DiscoveredServer(it.id.orEmpty(), it.name, it.url) }
    }.servers()

    override suspend fun publicUsers(serverUrl: String): List<ServerUser> = runCatching {
        selectServer(serverUrl)
        get("Users", "Public").decode<List<UserDto>>().map { u ->
            ServerUser(
                id = normalizeId(u.id),
                name = u.name.orEmpty(),
                hasPassword = u.hasPassword,
                imageUrl = u.primaryImageTag?.let { url("UserImage", query = mapOf("userId" to u.id, "tag" to it)) },
            )
        }
    }.getOrDefault(emptyList())

    private fun selectServer(serverUrl: String) {
        baseUrl = serverUrl.trimEnd('/')
        token = null
        accountKey = null
    }

    override suspend fun login(serverUrl: String, username: String, password: String) {
        selectServer(serverUrl)
        val result = try {
            post<AuthenticateByNameDto>("Users", "AuthenticateByName", body = AuthenticateByNameDto(username, password)).decode<AuthenticationResultDto>()
        } catch (e: ClientRequestException) {
            if (e.response.status.value == 401) throw InvalidCredentialsException() else throw e
        }
        finishLogin(result)
    }

    override suspend fun quickConnectEnabled(serverUrl: String): Boolean = runCatching {
        selectServer(serverUrl)
        get("QuickConnect", "Enabled").bodyAsText().trim() == "true"
    }.getOrDefault(false)

    override suspend fun startQuickConnect(serverUrl: String): QuickConnectRequest {
        selectServer(serverUrl)
        val result = post<Unit>("QuickConnect", "Initiate").decode<QuickConnectResultDto>()
        return QuickConnectRequest(result.code, result.secret)
    }

    override suspend fun quickConnectApproved(secret: String): Boolean =
        get("QuickConnect", "Connect", query = mapOf("secret" to secret)).decode<QuickConnectResultDto>().authenticated

    // ---- Single sign-on (Raven Companion) ----

    override suspend fun ssoProvider(serverUrl: String): dev.raven.core.model.SsoProvider? = runCatching {
        selectServer(serverUrl)
        get("Raven", "Sso").decode<SsoInfoDto>().takeIf { it.enabled }?.let { dev.raven.core.model.SsoProvider(it.name) }
    }.getOrNull()

    override suspend fun startSso(serverUrl: String): dev.raven.core.model.SsoRequest {
        selectServer(serverUrl)
        val started = try {
            post<SsoStartDto>("Raven", "Sso", "Start", body = SsoStartDto(identity.deviceId, identity.deviceName, identity.clientName, identity.version)).decode<SsoStartedDto>()
        } catch (e: io.ktor.client.plugins.ResponseException) {
            throw WordsException(runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull() ?: words("sso_unavailable"))
        }
        return dev.raven.core.model.SsoRequest(started.code, started.secret, started.url, started.expiresInMs)
    }

    override suspend fun pollSso(serverUrl: String, request: dev.raven.core.model.SsoRequest): dev.raven.core.model.SsoStatus {
        selectServer(serverUrl)
        val poll = post<SsoPollPostDto>("Raven", "Sso", "Poll", body = SsoPollPostDto(request.code, request.secret)).decode<SsoPollDto>()
        return when (poll.state) {
            "Waiting" -> dev.raven.core.model.SsoStatus.Waiting
            "Done" -> {
                val token = (poll.accessToken ?: throw WordsException(words("signin_no_token")))
                // Read the account with its new token, as a password sign-in returns it.
                token(token)
                val me = get("Users", "Me").decode<UserDto>()
                finishLogin(AuthenticationResultDto(me, token))
                dev.raven.core.model.SsoStatus.Done
            }
            "Expired" -> dev.raven.core.model.SsoStatus.Failed(dev.raven.core.companion.CompanionSaid.of(poll.code, poll.args, poll.message) ?: words("sso_expired"), expired = true)
            else -> dev.raven.core.model.SsoStatus.Failed(dev.raven.core.companion.CompanionSaid.of(poll.code, poll.args, poll.message) ?: words("sso_refused"))
        }
    }

    private fun token(value: String) {
        token = value
    }

    // ---- Trusted devices (Raven Companion) ----

    private val trusted = deviceKeys?.let { JellyfinTrusted(this, identity, sessionStorage, it) }
    // An administrator's own device may keep no keys.
    private val trustedAdmin by lazy { trusted ?: JellyfinTrusted(this, identity, sessionStorage, NoDeviceKeys) }

    override var refusedListener: (() -> Unit)? = null

    /** A request answered with 401: news only when it was sent with the open account's own sign-in. */
    private fun noticeRefused(sentAuth: String?) {
        if (token != null && sentAuth == authHeader(token)) refusedListener?.invoke()
    }

    override suspend fun trustThisDevice() { trusted?.trust() }

    private val handover by lazy { JellyfinHandover(this, identity) }
    override suspend fun canHandOver() = companionHas(dev.raven.core.account.SignInAsk.FEATURE)
    override suspend fun askForSignIn(publicKey: ByteArray) = handover.ask(publicKey)
    override suspend fun sentSignIn() = handover.sent()
    override suspend fun stopAskingForSignIn() = handover.stop()
    override suspend fun signInAsks() = handover.asks()
    override suspend fun sendSignIn(deviceId: String, sealed: ByteArray) = handover.send(deviceId, sealed)
    override suspend fun comeBack(key: String) = trustedAdmin.comeBack(key)
    override suspend fun trustedDevices() = if (companionHas(dev.raven.core.account.TrustedDevice.FEATURE)) trustedAdmin.all() else emptyList()
    override suspend fun setTrustedAuto(userId: String, deviceId: String, on: Boolean) = trustedAdmin.setAuto(userId, deviceId, on)
    override suspend fun approveTrusted(userId: String, deviceId: String) = trustedAdmin.approve(userId, deviceId)
    override suspend fun removeTrusted(userId: String, deviceId: String) = trustedAdmin.remove(userId, deviceId)

    // ---- Live TV ----

    private val liveTv = JellyfinLiveTv(this)
    override suspend fun liveTvAvailable() = liveTv.available()
    override suspend fun liveChannels() = liveTv.channels()
    override suspend fun guide(channelIds: List<String>, fromMs: Long, toMs: Long) = liveTv.guide(channelIds, fromMs, toMs)
    override suspend fun recordings() = liveTv.recordings()
    override suspend fun record(programId: String) = liveTv.record(programId)
    override suspend fun cancelRecording(timerId: String) = liveTv.cancelRecording(timerId)

    // ---- Music ----

    override suspend fun albumTracks(albumId: String): List<MediaItem> = items(
        "Items",
        query = mapOf("userId" to userId, "parentId" to albumId, "includeItemTypes" to "Audio", "recursive" to true, "sortBy" to "ParentIndexNumber,IndexNumber,SortName", "fields" to "MediaSources"),
    )

    override suspend fun artistAlbums(artistId: String): List<MediaItem> = items(
        "Items",
        query = mapOf("userId" to userId, "albumArtistIds" to artistId, "includeItemTypes" to "MusicAlbum", "recursive" to true, "sortBy" to "ProductionYear,SortName", "sortOrder" to "Descending,Ascending"),
    )

    override suspend fun albumArtists(libraryId: String, startIndex: Int, limit: Int): Pair<List<MediaItem>, Int> {
        val result = get("Artists", "AlbumArtists", query = mapOf("userId" to userId, "parentId" to libraryId, "startIndex" to startIndex, "limit" to limit, "sortBy" to "SortName", "enableTotalRecordCount" to true))
            .decode<QueryResultDto<ItemDto>>()
        return result.items.map { it.toMediaItem() } to result.totalRecordCount
    }

    override suspend fun instantMix(itemId: String): List<MediaItem> =
        items("Items", itemId, "InstantMix", query = mapOf("userId" to userId, "limit" to 100))

    // ---- Collections and playlists ----

    internal fun dashless(ids: List<String>) = ids.joinToString(",") { it.replace("-", "") }

    override suspend fun createCollection(name: String, itemIds: List<String>): String =
        normalizeId(post<Unit>("Collections", query = mapOf("name" to name, "ids" to dashless(itemIds).ifEmpty { null })).decode<CreationResultDto>().id)
            .also { listChanged(it, itemIds) }

    override suspend fun addToCollection(collectionId: String, itemIds: List<String>) {
        post<Unit>("Collections", collectionId, "Items", query = mapOf("ids" to dashless(itemIds)))
        listChanged(collectionId, itemIds)
    }

    override suspend fun removeFromCollection(collectionId: String, itemIds: List<String>) {
        http.delete(url("Collections", collectionId, "Items", query = mapOf("ids" to dashless(itemIds)))) { auth() }
        listChanged(collectionId, itemIds)
    }

    override suspend fun createPlaylist(name: String, itemIds: List<String>, audio: Boolean): String =
        normalizeId(post<CreatePlaylistDto>("Playlists", body = CreatePlaylistDto(name, itemIds, userId, if (audio) "Audio" else "Video")).decode<CreationResultDto>().id)
            .also { listChanged(it) }

    override suspend fun canEditPlaylist(playlistId: String): Boolean = try {
        get("Playlists", playlistId, "Users", userId ?: return false).decode<PlaylistUserDto>().canEdit
    } catch (e: ClientRequestException) {
        // Shared with everyone, or not theirs: no permission of their own is a 403 or 404.
        if (e.response.status != HttpStatusCode.NotFound && e.response.status != HttpStatusCode.Forbidden) throw e
        false
    }

    override suspend fun renamePlaylist(playlistId: String, name: String) {
        // Jellyfin rewrites the playlist's file after every change; a rename that lands while the
        // last change's write is still running fails to save there and keeps the old name for good
        // (12.4: "the file is being used by another process"). Checked, and sent once more if so.
        repeat(RENAME_TRIES) { attempt ->
            if (attempt > 0) kotlinx.coroutines.delay(RENAME_RETRY_MS)
            post<UpdatePlaylistDto>("Playlists", playlistId, body = UpdatePlaylistDto(name))
            listChanged(playlistId)
            val now = runCatching { getItem(playlistId).name }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (now == null || now == name) return
        }
    }

    override suspend fun addToPlaylist(playlistId: String, itemIds: List<String>) {
        post<Unit>("Playlists", playlistId, "Items", query = mapOf("ids" to dashless(itemIds), "userId" to userId))
        listChanged(playlistId)
    }

    override suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>) {
        http.delete(url("Playlists", playlistId, "Items", query = mapOf("entryIds" to entryIds.joinToString(",")))) { auth() }
        listChanged(playlistId)
    }

    override suspend fun movePlaylistItem(playlistId: String, entryId: String, newIndex: Int) {
        post<Unit>("Playlists", playlistId, "Items", entryId, "Move", newIndex.toString())
        listChanged(playlistId)
    }

    override suspend fun deleteList(itemId: String) {
        http.delete(url("Items", itemId)) { auth() }
        listChanged(itemId)
    }

    /**
     * A playlist or collection was changed here: kept answers about it (its entries, its own
     * details), about the titles moved in or out (the collections they're in), and the lists of
     * playlists and collections are dropped, so the next look asks the server instead of showing
     * what it held before.
     */
    private suspend fun listChanged(listId: String, itemIds: List<String> = emptyList()) {
        val ids = (listOf(listId) + itemIds).flatMap { listOf(it, it.replace("-", "")) }.toSet()
        answers.forget { key, _ ->
            ids.any { key.contains(it, ignoreCase = true) } ||
                key.contains("includeItemTypes=Playlist", ignoreCase = true) || key.contains("includeItemTypes=BoxSet", ignoreCase = true)
        }
    }

    override suspend fun recentEpisodes(limit: Int): List<MediaItem> = items(
        "Items",
        query = mapOf(
            "userId" to userId,
            "includeItemTypes" to "Episode",
            "recursive" to true,
            "sortBy" to "DateCreated",
            "sortOrder" to "Descending",
            "limit" to limit,
            "fields" to "DateCreated,$ROW_FIELDS",
        ),
    )

    override suspend fun followedSeries(): Set<String> = coroutineScope {
        val favourites = async {
            items("Items", query = mapOf("userId" to userId, "includeItemTypes" to "Series", "recursive" to true, "isFavorite" to true)).map { it.id }
        }
        val watching = async { items("Shows", "NextUp", query = mapOf("userId" to userId, "limit" to 200)).mapNotNull { it.seriesId } }
        (favourites.await() + watching.await()).toSet()
    }

    override suspend fun serverSettings(): dev.raven.core.account.ServerSettings = coroutineScope {
        val me = async { get("Users", "Me").decode<JsonObject>() }
        val info = async { runCatching { get("System", "Info", "Public").decode<JsonObject>() }.getOrNull() }
        // Hidden ones too: a library left out of My Media is missing from the usual list.
        val libraries = async { runCatching { items("UserViews", query = mapOf("includeHidden" to true)).associate { it.id to it.name } }.getOrDefault(emptyMap()) }
        val companion = async { runCatching { companionApi.info() } }
        val indexed = async { runCatching { diaryApi.linesStatus() }.getOrNull() }
        val user = me.await()
        // How the server converts (admins only: everyone else is refused it).
        val admin = ((user["Policy"] as? JsonObject)?.get("IsAdministrator") as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        val encoding = if (admin) runCatching { get("System", "Configuration", "encoding").decode<JsonObject>() }.getOrNull() else null
        val settings = JellyfinServerSettings.from(user, info.await(), libraries.await())
        settings.copy(groups = settings.groups + listOfNotNull(encoding?.let(JellyfinServerSettings::converting)) + dev.raven.core.account.CompanionStatus.group(companion.await(), indexed.await()))
    }

    override suspend fun serverEncoders(withCompanion: Boolean): dev.raven.core.playback.ServerEncoders? {
        if (withCompanion) runCatching { companionApi.encoders() }.getOrNull()?.let { return it }
        // Without the Companion only an admin may read the server's settings; anyone else is refused.
        val encoding = runCatching { get("System", "Configuration", "encoding").decode<JsonObject>() }.getOrNull() ?: return null
        return dev.raven.core.playback.ServerEncoders.of(encoding)
    }

    override suspend fun serverConversion(playSessionId: String?): dev.raven.core.playback.ServerConversion? {
        val sessions = get("Sessions", query = mapOf("deviceId" to identity.deviceId, "activeWithinSeconds" to 120)).decode<kotlinx.serialization.json.JsonArray>()
        val info = sessions.firstNotNullOfOrNull { (it as? JsonObject)?.get("TranscodingInfo") as? JsonObject } ?: return null
        fun str(k: String) = (info[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        fun prim(k: String) = info[k] as? kotlinx.serialization.json.JsonPrimitive
        return dev.raven.core.playback.ServerConversion(
            videoDirect = prim("IsVideoDirect")?.content?.toBooleanStrictOrNull(),
            audioDirect = prim("IsAudioDirect")?.content?.toBooleanStrictOrNull(),
            videoCodec = str("VideoCodec"),
            audioCodec = str("AudioCodec"),
            container = str("Container"),
            width = prim("Width")?.content?.toIntOrNull(),
            height = prim("Height")?.content?.toIntOrNull(),
            audioChannels = prim("AudioChannels")?.content?.toIntOrNull(),
            bitrate = prim("Bitrate")?.content?.toIntOrNull(),
            hardware = str("HardwareAccelerationType"),
            fps = prim("Framerate")?.content?.toFloatOrNull(),
            completion = prim("CompletionPercentage")?.content?.toDoubleOrNull(),
            reasons = (info["TranscodeReasons"] as? kotlinx.serialization.json.JsonArray)?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty(),
            // The Companion reads what the conversion really does with each part (Jellyfin's hardware is only its setting).
            parts = playSessionId?.takeIf { companionHas("conversion") }?.let { runCatching { companionApi.conversion(it) }.getOrNull() },
        )
    }

    override suspend fun watchedSeries(): Set<String> =
        // A show's user data counts its watched episodes, so one light list covers every show.
        get("Items", query = mapOf("userId" to userId, "includeItemTypes" to "Series", "recursive" to true, "enableImages" to false))
            .decode<QueryResultDto<ItemDto>>().items
            .filter { it.userData?.let { u -> u.played || (u.playedPercentage ?: 0.0) > 0 } == true }
            .map { normalizeId(it.id) }.toSet()

    override suspend fun authorizeQuickConnect(code: String) {
        val ok = try {
            post<Unit>("QuickConnect", "Authorize", query = mapOf("code" to code.trim())).bodyAsText().trim()
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            when (e.response.status.value) {
                404 -> throw dev.raven.core.words.WordsException(dev.raven.core.words.words("qc_no_device"))
                401, 403 -> throw dev.raven.core.words.WordsException(dev.raven.core.words.words("qc_switched_off"))
                else -> throw e
            }
        }
        if (ok == "false") throw dev.raven.core.words.WordsException(dev.raven.core.words.words("qc_not_accepted"))
    }

    override suspend fun finishQuickConnect(serverUrl: String, secret: String) {
        finishLogin(post<QuickConnectDto>("Users", "AuthenticateWithQuickConnect", body = QuickConnectDto(secret)).decode())
    }

    private suspend fun finishLogin(result: AuthenticationResultDto) {
        val accessToken = (result.accessToken ?: throw WordsException(words("signin_no_token")))
        val user = (result.user ?: throw WordsException(words("signin_no_user")))
        val serverName = runCatching { get("System", "Info", "Public").decode<PublicSystemInfoDto>().serverName }.getOrNull().orEmpty()
        val fresh = StoredSession(base(), accessToken, normalizeId(user.id), user.name.orEmpty(), serverName, user.primaryImageTag)
        // Signing in again (or as someone else on the same server) keeps the server's addresses: home, VPN and away.
        val known = sessionStorage.all().let { all -> all.firstOrNull { it.key == fresh.key } ?: all.firstOrNull { it.sameServer(fresh) } }
        val session = if (known == null) fresh else fresh.copy(localUrl = known.localUrl, vpnUrl = known.vpnUrl, remoteUrl = known.remoteUrl, serverId = known.serverId, primary = known.primary)
        use(session)
        sessionStorage.save(session)
    }

    /** Lets go of what this client remembered on the device for [key] (its library list, "Because you watched"). */
    private suspend fun forgetRemembered(key: String) {
        runCatching { textCache?.remove("views/$key") }
        runCatching { textCache?.remove("views-at/$key") }
        runCatching { textCache?.remove("because/$key") }
        answers.clear()
    }

    override suspend fun logout() {
        accountKey?.let { forgetRemembered(it) }
        current?.takeIf { it.key == accountKey }?.let { trusted?.forget(it, baseUrl ?: it.serverUrl) }
        runCatching { post<Unit>("Sessions", "Logout") }
        sessionStorage.clear()
        token = null
        accountKey = null
    }

    // ---- Per-user storage ----

    // Stored preferences read lately (account|id → when, what): sign-in, backups and setup each read
    // the device index within the same minute; one read serves them. A save here replaces it at once.
    private val prefsKept = mutableMapOf<String, Pair<kotlin.time.TimeMark, Map<String, String>>>()
    private val prefsLock = kotlinx.coroutines.sync.Mutex()

    override suspend fun loadCustomPrefs(prefsId: String, fresh: Boolean): Map<String, String> {
        val key = "${accountKey ?: baseUrl}|$prefsId"
        if (!fresh) prefsLock.withLock { prefsKept[key]?.takeIf { it.first.elapsedNow().inWholeMilliseconds < PREFS_KEPT_MS }?.let { return it.second } }
        val prefs = get("DisplayPreferences", prefsId, query = mapOf("client" to PREFS_CLIENT)).decode<JsonObject>()
        val custom = prefs["CustomPrefs"] as? JsonObject ?: return emptyMap<String, String>().also { keepPrefs(key, it) }
        return custom.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.takeIf { it.isString }?.let { k to it.content } }.toMap().also { keepPrefs(key, it) }
    }

    private suspend fun keepPrefs(key: String, prefs: Map<String, String>) = prefsLock.withLock {
        prefsKept[key] = kotlin.time.TimeSource.Monotonic.markNow() to prefs
    }

    override suspend fun saveCustomPrefs(prefs: Map<String, String>, prefsId: String) {
        // Round-trip the whole object so fields Raven doesn't know about are preserved (read fresh:
        // another device may have just written it).
        val current = get("DisplayPreferences", prefsId, query = mapOf("client" to PREFS_CLIENT)).decode<JsonObject>()
        val updated = JsonObject(current + ("CustomPrefs" to JsonObject(prefs.mapValues { JsonPrimitive(it.value) })))
        post<JsonObject>("DisplayPreferences", prefsId, body = updated, query = mapOf("client" to PREFS_CLIENT))
        keepPrefs("${accountKey ?: baseUrl}|$prefsId", prefs)
    }

    // ---- Browsing ----

    /**
     * A list of titles, from the shared answers when another page or row asked the same lately
     * (or is asking right now), else from the server. Shared answers are put down in the query
     * log too, so the analyzer can show what sharing saved.
     */
    /**
     * Titles this device hides (its lock on grown-up titles, set by the app: `FamilyLock.shown`),
     * taken out of every list after the shared answers, so unlocking shows them at the next look.
     */
    var hidden: (suspend (List<MediaItem>) -> List<MediaItem>)? = null

    private suspend fun List<MediaItem>.shown(): List<MediaItem> = hidden?.invoke(this) ?: this

    internal suspend fun items(vararg segments: String, query: Map<String, Any?>, kind: dev.raven.core.cache.AnswerKind? = null): List<MediaItem> {
        // A list read here never shows a total, so the server needn't count every match (a
        // second query over the whole filter); only where Jellyfin takes the switch.
        @Suppress("NAME_SHADOWING")
        val query = listQuery(segments, query)
        return shared(kind ?: answerKind(segments), segments, query) {
            val answer = get(*segments, query = query)
            withContext(Dispatchers.Default) { answer.decode<QueryResultDto<ItemDto>>().items.withoutCopies(query).map { it.toMediaItem() } }
        }.shown()
    }

    /**
     * Any GET answer through the shared answers ([dev.raven.core.cache.AnswerCache]): asked once,
     * joined by whoever asks meanwhile and kept for [kind]'s time, put down in the query log as
     * shared when it didn't go to the server. [load] makes the request itself.
     */
    internal suspend fun <T : Any> shared(kind: dev.raven.core.cache.AnswerKind, segments: Array<out String>, query: Map<String, Any?> = emptyMap(), load: suspend () -> T): T {
        val started = kotlin.time.TimeSource.Monotonic.markNow()
        val (value, source) = answers.get(answerKey(segments, query), kind, load)
        if (source != dev.raven.core.cache.AnswerSource.FETCHED) {
            val (id, tag) = queryLog.nextTag()
            val path = segments.joinToString("/")
            val endpoint = dev.raven.core.diagnostics.QueryLog.endpointOf(path)
            val params = query.filterValues { it != null }.mapValues { it.value.toString() }
            queryLog.add(
                dev.raven.core.diagnostics.QueryRecord(
                    id = id, tag = tag, atMs = nowEpochMs(), method = "GET", endpoint = endpoint,
                    shape = dev.raven.core.diagnostics.QueryLog.shapeOf(endpoint, params),
                    origin = dev.raven.core.diagnostics.QueryLog.originHere(),
                    ms = started.elapsedNow().inWholeMilliseconds,
                    outcome = if (source == dev.raven.core.cache.AnswerSource.JOINED) dev.raven.core.diagnostics.QueryOutcome.JOINED else dev.raven.core.diagnostics.QueryOutcome.KEPT,
                    request = requestOf(path, params),
                ),
            )
        }
        return value
    }

    /** A request as the query log tells repeats apart: path and sorted parameters, paging included. */
    private fun requestOf(path: String, params: Map<String, String>) =
        path + params.entries.sortedBy { it.key.lowercase() }.joinToString("&", prefix = "?") { "${it.key.lowercase()}=${it.value}" }

    private fun listQuery(segments: Array<out String>, query: Map<String, Any?>): Map<String, Any?> =
        withCustomRating(
            if (segments.joinToString("/") in COUNTING_LISTS && query.keys.none { it.equals("enableTotalRecordCount", true) })
                query + ("enableTotalRecordCount" to false) else query,
        ).let(::tellingCopies)

    /** A list playlists can come in asks for their marks, so a watch group's own copies stay out of it ([withoutCopies]). */
    private fun tellingCopies(query: Map<String, Any?>): Map<String, Any?> =
        if ("ids" in query || "Playlist" !in query["includeItemTypes"]?.toString().orEmpty().split(',')) query
        else query + ("fields" to listOfNotNull(query["fields"]?.toString()?.takeIf { it.isNotEmpty() }, "ProviderIds").joinToString(","))

    /**
     * Without the watch groups' own copies of playlists: the members have a playlist of their own beside
     * it, and the group's is reached from the group. Asked for by id, it's what was asked for.
     */
    private fun List<ItemDto>.withoutCopies(query: Map<String, Any?>): List<ItemDto> =
        if ("ids" in query) this else filterNot { it.providerIds?.get(GROUP_COPY) != null }

    /** What a list of titles is kept under: the account and the whole request. */
    private fun answerKey(segments: Array<out String>, query: Map<String, Any?>): String =
        (accountKey ?: "$baseUrl|$userId") + "|" + url(*segments, query = listQuery(segments, query))

    /** Keeps [items] as the answer to that list request, as if just asked (from the Companion's bundle). */
    internal suspend fun keepList(segments: Array<out String>, query: Map<String, Any?>, items: List<MediaItem>, since: Long? = null) =
        answers.put(answerKey(segments, query), answerKind(segments), items, since)

    // ---- The Companion plugin's lighter ways (each falls back to the usual requests) ----

    private var companionFeatures: Pair<String, Set<String>>? = null
    private var companionFeaturesAt = kotlin.time.TimeSource.Monotonic.markNow()

    /** Whether the Companion plugin offers [feature], asked at most every few minutes per account. */
    internal suspend fun companionHas(feature: String): Boolean {
        val account = accountKey ?: "$baseUrl|$userId"
        val known = companionFeatures?.takeIf { it.first == account && companionFeaturesAt.elapsedNow().inWholeMilliseconds < COMPANION_FEATURES_MS }
        // A failed ask isn't kept: the next one tries again (a server without the Companion is kept).
        val features = known?.second ?: runCatching { companionApi.info()?.features.orEmpty() }.onSuccess {
            companionFeatures = account to it
            companionFeaturesAt = kotlin.time.TimeSource.Monotonic.markNow()
        }.getOrDefault(emptySet())
        return feature in features
    }

    internal suspend fun <T> withQueryOriginHere(part: String, block: suspend () -> T): T = dev.raven.core.diagnostics.withQueryOrigin(part, block)

    override suspend fun queryTrends(days: Int): List<dev.raven.core.companion.QueryTrend> =
        if (!companionHas("querytimes")) emptyList()
        else runCatching {
            get("Raven", "QueryTimes", "Trends", query = mapOf("days" to days)).decode<List<QueryTrendDto>>()
                .map { t -> dev.raven.core.companion.QueryTrend(t.shape, t.days.map { dev.raven.core.companion.QueryTrendDay(it.day, it.count, it.medianMs, it.slowMs) }) }
        }.getOrDefault(emptyList())

    override suspend fun segmentFeedback(itemId: String, part: dev.raven.core.companion.SegmentPart) {
        if (!companionHas("segmentfeedback")) return
        val name = part.name.lowercase().replaceFirstChar { it.uppercase() }
        runCatching { post<SegmentFeedbackDto>("Raven", "Segments", "Feedback", body = SegmentFeedbackDto(dashless(listOf(itemId)), name)) }
    }

    override suspend fun sittings(fromMs: Long, toMs: Long): List<dev.raven.core.companion.Sitting> =
        if (!companionHas("watching")) emptyList()
        else runCatching {
            get("Raven", "Watching", query = mapOf("from" to fromMs, "to" to toMs)).decode<List<SittingDto>>()
                .map { dev.raven.core.companion.Sitting(normalizeId(it.itemId), it.kind, it.name, it.seriesName, it.startedAt, it.endedAt, it.watchedMs) }
        }.getOrDefault(emptyList())

    /** Titles already reported from this device this run, so each is sent once. */
    private val reportedProblems = mutableSetOf<String>()

    override suspend fun reportProblem(itemId: String, failed: Boolean, reason: String?) {
        val kind = if (failed) "Failed" else "Converted"
        if (!reportedProblems.add("$itemId|$kind") || !companionHas("problems")) return
        runCatching {
            post<ProblemPostDto>("Raven", "Problems", body = ProblemPostDto(dashless(listOf(itemId)), identity.deviceId, identity.deviceName, kind, reason?.take(200)))
        }
    }

    override suspend fun problemTitles(): List<dev.raven.core.companion.ProblemTitle> =
        if (!companionHas("problems")) emptyList()
        else runCatching {
            get("Raven", "Problems").decode<List<ProblemTitleDto>>()
                .map { dev.raven.core.companion.ProblemTitle(normalizeId(it.itemId), it.name, it.devices, it.failed, it.converted, it.reasons, it.deviceNames, it.lastAt) }
        }.getOrDefault(emptyList())

    private fun MomentDto.toMoment() = dev.raven.core.companion.Moment(normalizeId(id), normalizeId(userId), userName, normalizeId(itemId), positionMs, note, groupId?.let(::normalizeId), at)

    override suspend fun moments(itemId: String?): List<dev.raven.core.companion.Moment> =
        if (!companionHas("moments")) emptyList()
        else runCatching {
            get("Raven", "Moments", query = mapOf("itemId" to itemId?.let { dashless(listOf(it)) })).decode<List<MomentDto>>().map { it.toMoment() }
        }.getOrDefault(emptyList())

    private fun NoteDto.toNote() = dev.raven.core.companion.TimelineNote(
        normalizeId(id), normalizeId(userId), userName, normalizeId(itemId), positionMs,
        if (kind == "Reaction") dev.raven.core.companion.ChatKind.REACTION else dev.raven.core.companion.ChatKind.TEXT,
        text, groupIds.map(::normalizeId), at, moment, brought = brought, chatId = chatId?.let(::normalizeId),
        reactions = reactions.map { dev.raven.core.companion.NoteReaction(normalizeId(it.userId), it.userName, it.emoji, it.at) },
        replyTo = replyTo?.let(::normalizeId),
    )

    override suspend fun titleNotes(itemId: String): dev.raven.core.companion.TitleNotes? = when {
        companionHas("notes") ->
            get("Raven", "Notes", query = mapOf("itemId" to dashless(listOf(itemId)))).decode<NotesPageDto>().let { page ->
                dev.raven.core.companion.TitleNotes(page.groups.map { dev.raven.core.companion.NoteGroup(normalizeId(it.id), it.title) }, page.notes.map { it.toNote() })
            }
        // Before notes: the moments, read as notes (nothing can be written).
        companionHas("moments") -> dev.raven.core.companion.TitleNotes(emptyList(), moments(itemId).map {
            dev.raven.core.companion.TimelineNote(it.id, it.userId, it.userName, it.itemId, it.positionMs, dev.raven.core.companion.ChatKind.TEXT, it.note.orEmpty(), listOfNotNull(it.groupId), it.atMs, moment = true)
        })
        else -> null
    }

    override suspend fun pinNote(itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String, sessionId: String?): dev.raven.core.companion.TimelineNote =
        pinNote(itemId, positionMs, kind, text, sessionId, null)

    override suspend fun pinNote(itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String, sessionId: String?, groupIds: List<String>?): dev.raven.core.companion.TimelineNote =
        pinNote(itemId, positionMs, kind, text, sessionId, groupIds, null)

    override suspend fun pinNote(
        itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String, sessionId: String?, groupIds: List<String>?,
        replyTo: dev.raven.core.companion.TimelineNote?,
    ): dev.raven.core.companion.TimelineNote {
        val answering = replyTo?.takeIf { companionHas("notereplies") }
        return companionApi.pinNote(
            NotePostDto(
                dashless(listOf(itemId)), positionMs, text, if (kind == dev.raven.core.companion.ChatKind.REACTION) "Reaction" else "Text", sessionId,
                groupIds = groupIds?.takeIf { companionHas("notegroups") }?.map { dashless(listOf(wholeGroup(it))) }?.distinct(),
                replyTo = answering?.let { dashless(listOf(it.id)) }, replyItemId = answering?.let { dashless(listOf(it.itemId)) },
            ),
        ).toNote()
    }

    override suspend fun titleThreads(itemId: String): dev.raven.core.companion.TitleThreads? =
        if (!companionHas("threads")) null
        else get("Raven", "Threads", query = mapOf("itemId" to dashless(listOf(itemId)))).decode<ThreadsPageDto>().let { page ->
            dev.raven.core.companion.TitleThreads(
                page.groups.map { dev.raven.core.companion.NoteGroup(normalizeId(it.id), it.title) },
                page.threads.map { g ->
                    dev.raven.core.companion.ThreadGroup(
                        normalizeId(g.groupId), g.title, normalizeId(g.titleId), g.canStart,
                        g.threads.map { it.toThread() },
                    )
                },
                page.notes.map { it.toNote() },
                solo = page.individual.map { it.toThread() },
                soloOn = companionHas("solothreads"),
                quick = page.quick?.let { dev.raven.core.companion.TitleReplies(it.names, it.emojis, it.kinds) },
            )
        }

    private fun ThreadViewDto.toThread() = dev.raven.core.companion.ChatThread(
        normalizeId(id), started, count, current, favourite,
        owner = owner?.let(::normalizeId), sharedBy = sharedBy, sharedAtMs = sharedAt ?: 0,
        sharedWith = sharedWith.orEmpty().map { s ->
            dev.raven.core.companion.ThreadShare(s.groupId?.let(::normalizeId), s.userId?.let(::normalizeId), s.name, s.at)
        },
    )

    override suspend fun pinSoloNote(itemId: String, positionMs: Long, kind: dev.raven.core.companion.ChatKind, text: String): dev.raven.core.companion.TimelineNote {
        if (!companionHas("solothreads")) throw WordsException(words("server_unsupported"))
        return companionApi.pinNote(
            NotePostDto(dashless(listOf(itemId)), positionMs, text, if (kind == dev.raven.core.companion.ChatKind.REACTION) "Reaction" else "Text", solo = true),
        ).toNote()
    }

    override suspend fun startSoloThread(itemId: String) {
        if (!companionHas("solothreads")) throw WordsException(words("server_unsupported"))
        soloCall { http.post(url("Raven", "Threads", "Solo", dashless(listOf(itemId)))) { auth() } }
    }

    override suspend fun shareChoices(threadId: String): dev.raven.core.companion.ShareChoices {
        if (!companionHas("solothreads")) throw WordsException(words("server_unsupported"))
        val c = soloCall { get("Raven", "Threads", dashless(listOf(threadId)), "ShareChoices").decode<ShareChoicesDto>() }
        return dev.raven.core.companion.ShareChoices(
            c.groups.map { dev.raven.core.companion.NoteGroup(normalizeId(it.id), it.title) },
            c.people.map { dev.raven.core.companion.SharePerson(normalizeId(it.id), it.name) },
        )
    }

    override suspend fun shareThread(threadId: String, groupIds: List<String>, userIds: List<String>, userNames: List<String>) {
        if (!companionHas("solothreads")) throw WordsException(words("server_unsupported"))
        soloCall {
            http.put(url("Raven", "Threads", dashless(listOf(threadId)), "Share")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(SharePostDto(groupIds.map { dashless(listOf(wholeGroup(it))) }, userIds.map { dashless(listOf(it)) }, userNames))
            }
        }
    }

    override suspend fun unshareThread(threadId: String, groupIds: List<String>?, userIds: List<String>?) {
        if (!companionHas("solothreads")) throw WordsException(words("server_unsupported"))
        val all = groupIds == null && userIds == null
        soloCall {
            http.delete(url("Raven", "Threads", dashless(listOf(threadId)), "Share")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(SharePostDto(groupIds?.map { dashless(listOf(wholeGroup(it))) }, userIds?.map { dashless(listOf(it)) }, all = all))
            }
        }
    }

    override suspend fun deleteThread(threadId: String) {
        if (!companionHas("solothreads")) throw WordsException(words("server_unsupported"))
        soloCall { http.delete(url("Raven", "Threads", dashless(listOf(threadId)))) { auth() } }
    }

    /** An Individual thread's call: one that isn't the caller's reads as not there (404), told as [dev.raven.core.companion.ChatForbidden]. */
    private suspend fun <T> soloCall(block: suspend () -> T): T = try {
        block()
    } catch (e: io.ktor.client.plugins.ClientRequestException) {
        if (e.response.status == HttpStatusCode.Forbidden || e.response.status == HttpStatusCode.NotFound) throw dev.raven.core.companion.ChatForbidden()
        throw e
    }

    override suspend fun threadNotes(itemId: String, threadId: String): List<dev.raven.core.companion.TimelineNote> =
        if (!companionHas("threads")) emptyList()
        else try {
            get("Raven", "Threads", dashless(listOf(threadId)), "Notes", query = mapOf("itemId" to dashless(listOf(itemId)))).decode<List<NoteDto>>().map { it.toNote() }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            if (e.response.status == HttpStatusCode.NotFound || e.response.status == HttpStatusCode.Forbidden) emptyList() else throw e
        }

    override suspend fun groupConversation(groupId: String, titleId: String, threadId: String?): dev.raven.core.companion.GroupConversation? {
        if (!companionHas("groupconversation")) return null
        val page = try {
            get(
                "Raven", "Groups", dashless(listOf(wholeGroup(groupId))), "Conversation",
                query = listOfNotNull("titleId" to dashless(listOf(titleId)), threadId?.let { "threadId" to dashless(listOf(it)) }).toMap(),
            ).decode<ConversationPageDto>()
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            if (e.response.status == HttpStatusCode.Forbidden || e.response.status == HttpStatusCode.NotFound) throw dev.raven.core.companion.ChatForbidden()
            throw e
        }
        return dev.raven.core.companion.GroupConversation(
            page.threadId?.let(::normalizeId), page.started, page.canStart, page.threads.map { it.toThread() }, page.notes.map { it.toNote() }, page.readUpTo,
        )
    }

    override suspend fun writeToGroup(
        groupId: String, titleId: String, kind: dev.raven.core.companion.ChatKind, text: String, replyTo: dev.raven.core.companion.TimelineNote?,
    ): dev.raven.core.companion.TimelineNote {
        if (!companionHas("groupconversation")) throw WordsException(words("server_unsupported"))
        val answering = replyTo?.takeIf { companionHas("notereplies") }
        return companionApi.pinNote(
            NotePostDto(
                dashless(listOf(titleId)), -1, text, if (kind == dev.raven.core.companion.ChatKind.REACTION) "Reaction" else "Text",
                groupIds = listOf(dashless(listOf(wholeGroup(groupId)))), between = true,
                replyTo = answering?.let { dashless(listOf(it.id)) }, replyItemId = answering?.let { dashless(listOf(it.itemId)) },
            ),
        ).toNote()
    }

    override suspend fun react(note: dev.raven.core.companion.TimelineNote, emoji: String, on: Boolean): dev.raven.core.companion.TimelineNote {
        if (!companionHas("notereactions")) throw WordsException(words("server_unsupported"))
        val answer = try {
            http.put(url("Raven", "Notes", dashless(listOf(note.id)), "Reactions")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(ReactionPostDto(dashless(listOf(note.itemId)), emoji, on))
            }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            when (e.response.status) {
                HttpStatusCode.Forbidden, HttpStatusCode.NotFound -> throw dev.raven.core.companion.ChatForbidden()
                HttpStatusCode.BadRequest -> throw dev.raven.core.companion.ChatRejected(dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) ?: words("chat_not_accepted"), false)
                else -> throw e
            }
        }
        return answer.decode<NoteDto>().toNote()
    }

    override suspend fun markConversationRead(groupId: String, titleId: String, upToMs: Long) {
        if (!companionHas("groupconversation") || upToMs <= 0) return
        runCatching {
            http.put(url("Raven", "Groups", dashless(listOf(wholeGroup(groupId))), "Conversation", "Read")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(ConversationReadPostDto(dashless(listOf(titleId)), upToMs))
            }
        }
    }

    /** What's the whole group's goes by its own id ([dev.raven.core.partners.GroupIds]). */
    private fun wholeGroup(groupId: String) = dev.raven.core.partners.GroupIds.whole(groupId)

    override suspend fun startThread(itemId: String, groupId: String) {
        if (!companionHas("threads")) throw WordsException(words("server_unsupported"))
        try {
            http.post(url("Raven", "Threads", "New")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(ThreadPostDto(dashless(listOf(itemId)), dashless(listOf(wholeGroup(groupId)))))
            }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            if (e.response.status == HttpStatusCode.Forbidden || e.response.status == HttpStatusCode.NotFound) throw dev.raven.core.companion.ChatForbidden()
            throw e
        }
    }

    override suspend fun favouriteThread(itemId: String, threadId: String, favourite: Boolean) {
        if (!companionHas("threads")) throw WordsException(words("server_unsupported"))
        try {
            http.put(url("Raven", "Threads", dashless(listOf(threadId)), "Favourite")) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(FavouritePostDto(dashless(listOf(itemId)), favourite))
            }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            if (e.response.status == HttpStatusCode.Forbidden || e.response.status == HttpStatusCode.NotFound) throw dev.raven.core.companion.ChatForbidden()
            throw e
        }
    }

    override suspend fun playAlong(sessionId: String, itemId: String, chatId: String?) {
        if (!companionHas("threads")) throw WordsException(words("server_unsupported"))
        try {
            http.put(url("Raven", "Chats", "Session", sessionId)) {
                auth()
                contentType(ContentType.Application.Json)
                setBody(AlongPostDto(dashless(listOf(itemId)), chatId?.let { dashless(listOf(it)) }))
            }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            if (e.response.status == HttpStatusCode.Forbidden || e.response.status == HttpStatusCode.NotFound) throw dev.raven.core.companion.ChatForbidden()
            throw e
        }
    }

    override suspend fun sessionChat(sessionId: String, itemId: String): dev.raven.core.companion.SessionChat? =
        if (!companionHas("threads")) null
        else runCatching {
            get("Raven", "Chats", "Session", sessionId, query = mapOf("itemId" to dashless(listOf(itemId)))).decode<SessionChatDto>().let { page ->
                val by = page.by?.let(::normalizeId)
                dev.raven.core.companion.SessionChat(
                    page.chatId?.let(::normalizeId), page.along?.let(::normalizeId), by,
                    page.notes.map { n -> n.toNote().let { if (it.brought) it.copy(broughtBy = by) else it } },
                )
            }
        }.getOrNull()

    override suspend fun deleteNote(itemId: String, id: String) {
        http.delete(url("Raven", "Notes", dashless(listOf(id)))) {
            auth()
            url { parameters.append("itemId", dashless(listOf(itemId))) }
        }
    }

    /** Every person's requests by kind (Companion, admins only); empty without it. */
    override suspend fun householdQueries(): List<dev.raven.core.diagnostics.HouseholdQuery> =
        if (!companionHas("querytimes")) emptyList()
        else runCatching {
            get("Raven", "QueryTimes", "Household").decode<List<HouseholdQueryDto>>()
                .map { dev.raven.core.diagnostics.HouseholdQuery(it.shape, it.count, it.people, it.totalMs, it.medianMs, it.slowMs, it.maxMs) }
        }.getOrDefault(emptyList())

    private fun answerKind(segments: Array<out String>): dev.raven.core.cache.AnswerKind = when (segments.lastOrNull()) {
        "Similar" -> dev.raven.core.cache.AnswerKind.SIMILAR
        "UserViews" -> dev.raven.core.cache.AnswerKind.VIEWS
        "Latest" -> dev.raven.core.cache.AnswerKind.LATEST
        "NextUp", "Resume" -> dev.raven.core.cache.AnswerKind.WATCHING
        // A show's seasons and a season's episodes, the collections a title is in.
        "Seasons", "Episodes", "Collections" -> dev.raven.core.cache.AnswerKind.STRUCTURE
        else -> dev.raven.core.cache.AnswerKind.ITEMS
    }

    override suspend fun moreOfRow(more: dev.raven.core.rows.RowMore, startIndex: Int, limit: Int): List<MediaItem> =
        items(*more.path.toTypedArray(), query = more.params + mapOf("startIndex" to startIndex, "limit" to limit))

    override suspend fun views(): List<MediaItem> = items("UserViews", query = emptyMap()).also { v ->
        knownViews = viewsKey() to v
        runCatching { textCache?.put(viewsKey(), JellyfinJson.encodeToString(ListSerializer(MediaItem.serializer()), v)) }
        val at = nowEpochMs()
        viewsReadAt = viewsKey() to at
        runCatching { textCache?.put("views-at/${viewsKey().removePrefix("views/")}", at.toString()) }
    }

    /** When the library list was last read from the server (this account), this run or kept from an earlier one. */
    internal var viewsReadAt: Pair<String, Long>? = null

    /**
     * Whether the library list kept on the device is recent enough to use without asking: read within
     * [VIEWS_KEEP_MS], with no library change heard since. Libraries are added or renamed rarely, and
     * asking costs seconds on a busy server.
     */
    internal suspend fun viewsRecent(): Boolean {
        val key = viewsKey()
        val at = viewsReadAt?.takeIf { it.first == key }?.second
            ?: textCache?.get("views-at/${key.removePrefix("views/")}")?.toLongOrNull()?.also { viewsReadAt = key to it }
            ?: return false
        return nowEpochMs() - at in 0 until VIEWS_KEEP_MS
    }

    /** A library changed: the kept library list is read again next time it's needed. */
    private suspend fun viewsStale() {
        val key = viewsKey()
        viewsReadAt = key to 0L
        runCatching { textCache?.put("views-at/${key.removePrefix("views/")}", "0") }
    }

    internal var knownViews: Pair<String, List<MediaItem>>? = null

    /**
     * Rows that came back empty and are costly to ask (Continue Reading and Listening sort the whole
     * library by date played): "account|row key" → until when they're taken as still empty. Any change in
     * watch state (reading or listening progress included, from any app) lets them all go.
     */
    internal val quietRows = HashMap<String, Long>()
    internal val quietLock = kotlinx.coroutines.sync.Mutex()

    @kotlinx.serialization.Serializable
    internal data class SavedRows(val savedAtMs: Long, val rows: List<MediaRow>)

    internal var savedBecause: SavedRows? = null

    internal var savedBecauseKey: String? = null

    /**
     * One of the app's own rows for any page ([dev.raven.core.rows.AppRows]), through the same
     * requests as Home's, so a page showing it alongside Home shares Home's answers.
     */
    override suspend fun appRow(key: String, libraryId: String?): MediaRow? {
        val rows = dev.raven.core.rows.AppRows
        fun row(items: List<MediaItem>, title: Words, display: RowDisplay = WIDE_DEFAULT, more: dev.raven.core.rows.RowMore? = null) =
            if (items.isEmpty()) null else MediaRow("app/$key", title, items, display, more)
        val nextUpQuery = mapOf("limit" to rowLimit, "fields" to ROW_FIELDS, "parentId" to libraryId)
        return when (key) {
            rows.CONTINUE_AND_NEXT -> coroutineScope {
                val resume = async { resumeItems(libraryId, null) }
                val next = async { items("Shows", "NextUp", query = nextUpQuery) }
                row(dev.raven.core.rows.ContinueAndNext.merge(resume.await(), next.await()), dev.raven.core.rows.ContinueAndNext.TITLE)?.copy(mixesNext = true)
            }
            rows.BECAUSE_1, rows.BECAUSE_2 -> {
                val slot = if (key == rows.BECAUSE_1) 0 else 1
                val key0 = dev.raven.core.rows.BecauseYouWatched.slots().keys.toList().getOrNull(slot)
                becauseYouWatched(false).firstOrNull { it.key == key0 }
            }
            rows.LATEST -> {
                val id = libraryId ?: return null
                val view = (lastViews() ?: views()).firstOrNull { it.id == id } ?: views().firstOrNull { it.id == id } ?: return null
                row(latestIn(view), words("row_latest_in", view.name), RowDisplay(), latestMore(view))
            }
            rows.CONTINUE_LISTENING -> row(
                items("UserItems", "Resume", query = mapOf("limit" to rowLimit, "fields" to ROW_FIELDS, "mediaTypes" to "Audio", "includeItemTypes" to "AudioBook")),
                words("row_continue_listening"), RowDisplay(),
            )
            rows.CONTINUE_READING -> row(continueReading(libraryId), words("row_continue_reading"), RowDisplay())
            rows.UNWATCHED_FAVORITES -> unwatchedFavouritesQuery(libraryId).let { q ->
                row(items("Items", query = q), dev.raven.core.rows.UnwatchedFavourites.TITLE, RowDisplay(), rowMore("Items", query = q))
            }
            rows.WATCHING_TOGETHER -> row(watchingTogether(), dev.raven.core.partners.TogetherRow.TITLE)
            else -> null
        }
    }

    override fun homeRowsProgress(skip: Set<String>): Flow<dev.raven.core.rows.RowsProgress> = dev.raven.core.rows.ProgressiveRows.run(homeJobs(skip = skip), skip)

    override suspend fun homeRows(): List<MediaRow> = homeRowsProgress().last().rows

    override suspend fun watchingRows(latest: Boolean): List<MediaRow> {
        // Only these rows' own jobs: Continue Watching, Next Up and (when asked) each "Latest in…".
        val wanted = homeJobs(jobs = watchingJobs() + if (latest) homeJobList(fresh = false, skip = emptySet()).filter { it.name == LATEST_JOB } else emptyList())
        return dev.raven.core.rows.ProgressiveRows.run(wanted).last().rows
    }

    /** Movies and episodes finished most recently. */
    private suspend fun recentlyWatched(): List<MediaItem> = items(
        "Items",
        query = mapOf(
            "userId" to userId,
            "includeItemTypes" to "Movie,Episode",
            "recursive" to true,
            "filters" to "IsPlayed",
            "sortBy" to "DatePlayed",
            "sortOrder" to "Descending",
            "limit" to 20,
        ),
    )

    override fun libraryRowsProgress(library: MediaItem, skip: Set<String>): Flow<dev.raven.core.rows.RowsProgress> = dev.raven.core.rows.ProgressiveRows.run(libraryJobs(library), skip)

    override suspend fun libraryRows(library: MediaItem): List<MediaRow> = libraryRowsProgress(library).last().rows

    override suspend fun continueReading(libraryId: String?): List<MediaItem> = coroutineScope {
        val reading = async { books(libraryId, "IsResumable", rowLimit) }
        val finished = async { books(libraryId, "IsPlayed", 10) }
        dev.raven.core.comics.ComicSeries.continueReading(reading.await(), finished.await(), issuesOf = ::seriesIssues)
    }

    override suspend fun seriesIssues(book: MediaItem): List<MediaItem> {
        val parent = book.parentId ?: return listOf(book)
        val siblings = items(
            "Items",
            query = mapOf("userId" to userId, "parentId" to parent, "includeItemTypes" to "Book", "sortBy" to "SortName", "fields" to ROW_FIELDS, "limit" to 1000),
        )
        return dev.raven.core.comics.ComicSeries.of(book, siblings.ifEmpty { listOf(book) })
    }

    override suspend fun libraryPage(library: MediaItem, sort: LibrarySort, startIndex: Int, limit: Int, includeTags: Boolean): Pair<List<MediaItem>, Int> = coroutineScope {
        val types = when (library.collection) {
            CollectionKind.MOVIES -> "Movie"
            CollectionKind.TV_SHOWS -> "Series"
            CollectionKind.BOX_SETS -> "BoxSet"
            CollectionKind.PLAYLISTS -> "Playlist"
            else -> null
        }
        val (field, order) = when (sort) {
            LibrarySort.NAME -> "SortName" to "Ascending"
            LibrarySort.DATE_ADDED -> "DateCreated" to "Descending"
            LibrarySort.RELEASE_DATE -> "PremiereDate" to "Descending"
            LibrarySort.RATING -> "CommunityRating" to "Descending"
            LibrarySort.RANDOM -> "Random" to "Ascending"
        }
        // Playlists: no watch data, for which the server counts what's watched among everything in every one
        // (whole shows' episodes too), and which Raven shows from each playlist's own record. Only the
        // favourites are asked for, beside. With each one's etag, so its kept contents are read again only once it changes.
        val lists = library.collection == CollectionKind.PLAYLISTS
        val favourites = if (lists) async { runCatching { favouritePlaylists() }.getOrDefault(emptySet()) } else null
        val result = get(
            "Items",
            query = tellingCopies(mapOf(
                "parentId" to library.id,
                "includeItemTypes" to types,
                "recursive" to (types != null),
                "enableUserData" to if (lists) false else null,
                "sortBy" to "$field,SortName",
                "sortOrder" to "$order,Ascending",
                "startIndex" to startIndex,
                "limit" to limit,
                "fields" to listOfNotNull(ROW_FIELDS, "Tags".takeIf { includeTags }, "Etag".takeIf { lists }).joinToString(","),
                // Only the first page counts every match; later pages know the total already.
                "enableTotalRecordCount" to (startIndex == 0),
            )),
        ).decode<QueryResultDto<ItemDto>>()
        val loved = favourites?.await().orEmpty()
        val items = result.items.withoutCopies(emptyMap()).map { it.toMediaItem() }.shown().map { if (it.id in loved) it.copy(user = it.user.copy(isFavorite = true)) else it }
        items to pageTotal(startIndex, limit, result.items.size, result.totalRecordCount)
    }

    private suspend fun favouritePlaylists(): Set<String> = items(
        "Items",
        query = mapOf("includeItemTypes" to "Playlist", "recursive" to true, "isFavorite" to true, "enableUserData" to false, "enableImages" to false),
    ).mapTo(HashSet()) { it.id }

    override suspend fun getItem(id: String): MediaItem {
        if (refused("item", id)) return itemById(id) ?: throw dev.raven.core.ItemUnavailable(id)
        return try {
            get("Items", id).decode<ItemDto>().toMediaItem()
        } catch (e: ClientRequestException) {
            // Jellyfin answers 404 for a playlist someone shared with the user (it checks only the
            // owner there), though lists and the playlist's own items show it: found by id instead.
            if (e.response.status != HttpStatusCode.NotFound) throw e
            refuse("item", id)
            itemById(id) ?: throw dev.raven.core.ItemUnavailable(id)
        }
    }

    // The title's own answer lists its files: asked for once, not again for the file.
    override suspend fun itemToPlay(id: String): Pair<MediaItem, MediaSource?> {
        if (refused("item", id)) return super.itemToPlay(id)
        val dto = try {
            get("Items", id).decode<ItemDto>()
        } catch (e: ClientRequestException) {
            // A shared playlist, or a title that's gone: as [getItem] has it.
            if (e.response.status != HttpStatusCode.NotFound) throw e
            return super.itemToPlay(id)
        }
        return dto.toMediaItem() to dto.mediaSources?.firstOrNull()?.toMediaSource()
    }

    // Lookups the server answered 404 to, for this account (kind:id → when), so each page load
    // doesn't ask again: a shared playlist's single lookup and its items (Jellyfin checks only the
    // owner there), or a title that's gone. Forgotten after [REFUSED_MS].
    private val refusals = mutableMapOf<String, Long>()
    private val refusalLock = kotlinx.coroutines.sync.Mutex()

    private fun refusalKey(kind: String, id: String) = "${accountKey ?: baseUrl}|$kind|$id"

    private suspend fun refused(kind: String, id: String): Boolean = refusalLock.withLock {
        val key = refusalKey(kind, id)
        val at = refusals[key] ?: return@withLock false
        if (nowEpochMs() - at < REFUSED_MS) true else { refusals.remove(key); false }
    }

    private suspend fun refuse(kind: String, id: String) = refusalLock.withLock {
        if (refusals.size > 500) refusals.clear()
        refusals[refusalKey(kind, id)] = nowEpochMs()
    }

    /** One item through the list lookup (which goes by what the user can see, shares included), or null. */
    internal suspend fun itemById(id: String): MediaItem? =
        get("Items", query = mapOf("ids" to dashless(listOf(id)), "fields" to BY_ID_FIELDS, "enableTotalRecordCount" to false))
            .decode<QueryResultDto<ItemDto>>().items.firstOrNull()?.toMediaItem()

    override suspend fun seasons(seriesId: String) = items("Shows", seriesId, "Seasons", query = mapOf("fields" to "Overview,ChildCount"))

    override suspend fun episodes(seriesId: String, seasonId: String) =
        items("Shows", seriesId, "Episodes", query = mapOf("seasonId" to seasonId, "fields" to "Overview,PrimaryImageAspectRatio,SpecialEpisodeNumbers"))

    override suspend fun allEpisodes(seriesId: String): List<MediaItem> = kotlinx.coroutines.coroutineScope {
        val path = arrayOf("Shows", seriesId, "Episodes")
        // Some servers list season 0 only when asked for it directly: asked alongside.
        val specials = async {
            runCatching { get(*path, query = ALL_EPISODES + ("season" to 0)).decode<QueryResultDto<ItemDto>>().items }.getOrDefault(emptyList())
        }
        val all = get(*path, query = ALL_EPISODES).decode<QueryResultDto<ItemDto>>().items
        // Placeholder "missing" episodes are excluded even if the server creates them.
        val both = all + specials.await()
        withContext(Dispatchers.Default) { both.distinctBy { it.id }.filter { it.locationType != "Virtual" }.map { it.toMediaItem() } }
    }

    // Kept half a minute at most, and let go as soon as anything watched changes.
    override suspend fun episodesForPlay(seriesId: String): List<MediaItem> =
        shared(dev.raven.core.cache.AnswerKind.WATCHING, arrayOf("Shows", seriesId, "Episodes"), ALL_EPISODES) { allEpisodes(seriesId) }

    override suspend fun nextAiring(seriesId: String): MediaItem? =
        items("Items", query = mapOf(
            "parentId" to seriesId, "recursive" to true, "includeItemTypes" to "Episode", "isUnaired" to true,
            "sortBy" to "PremiereDate", "sortOrder" to "Ascending", "limit" to 1, "enableImages" to false, "enableUserData" to false,
        )).firstOrNull()

    @OptIn(ExperimentalTime::class)
    override suspend fun comingUp(days: Int, from: Long?): List<dev.raven.core.comingup.UpcomingEpisode> {
        val from = (from ?: dev.raven.core.comingup.ComingUp.today(nowEpochMs(), utcOffsetMs())) * 86_400_000L
        fun iso(ms: Long) = Instant.fromEpochMilliseconds(ms).toString()
        // Whole days, so the same question all day (and its answer shared).
        val episodes = items(
            "Items",
            query = mapOf(
                "userId" to userId, "recursive" to true, "includeItemTypes" to "Episode",
                "minPremiereDate" to iso(from), "maxPremiereDate" to iso(from + days * 86_400_000L - 1_000),
                "sortBy" to "PremiereDate", "sortOrder" to "Ascending", "limit" to COMING_UP_LIMIT, "fields" to ROW_FIELDS,
            ),
        )
        if (episodes.isEmpty()) return emptyList()
        // Only these shows' own marks are asked for, never every show's.
        val shows = episodes.mapNotNull { it.seriesId }.distinct().chunked(100).flatMap { ids ->
            items("Items", query = mapOf("ids" to dashless(ids), "userId" to userId, "enableImages" to false, "fields" to "AirTime"))
        }
        val groupTitles = runCatching { featuresAndPartners().second }.getOrNull()?.groups.orEmpty().flatMap { g -> g.titles.map { it.id } }.toSet()
        val followed = shows.filter { dev.raven.core.comingup.ComingUp.follows(it, groupTitles) }.map { it.id }.toSet()
        val airs = shows.associate { it.id to it.airing?.clock }
        return episodes.map { dev.raven.core.comingup.UpcomingEpisode(it, it.seriesId in followed, airs[it.seriesId]) }
    }

    override suspend fun episodePeople(seriesId: String): Map<String, List<dev.raven.core.model.Person>> =
        get("Shows", seriesId, "Episodes", query = mapOf("fields" to "People", "enableImages" to false, "enableUserData" to false))
            .decode<QueryResultDto<ItemDto>>().items.map { it.toMediaItem() }.associate { it.id to it.people }

    override suspend fun nextUpFor(seriesId: String): MediaItem? =
        items("Shows", "NextUp", query = mapOf("seriesId" to seriesId, "limit" to 1, "enableResumable" to true)).firstOrNull()

    override suspend fun similar(itemId: String) = items("Items", itemId, "Similar", query = mapOf("limit" to 16, "fields" to "PrimaryImageAspectRatio"))

    override suspend fun playlistItems(playlistId: String): List<MediaItem> = playlistEntries(playlistId, "Overview,PrimaryImageAspectRatio,Genres,Tags")

    /**
     * A title's episodes or entries for working out where people are in it (group standings,
     * Watching together): a playlist's entries without their descriptions, genres and tags, which
     * a big one makes most of the answer.
     */
    override suspend fun titleItems(titleId: String): List<MediaItem> {
        val title = getItem(titleId)
        if (title.kind != ItemKind.PLAYLIST) return super.titleItems(titleId)
        return playlistEntries(titleId, "PrimaryImageAspectRatio").flatMap { if (it.kind == ItemKind.SERIES) dev.raven.core.episodes.UpNext.inOrder(allEpisodes(it.id)) else listOf(it) }
    }

    /** The same request [titleItems] makes, so its answer is shared. */
    override suspend fun titleEntries(title: MediaItem): List<MediaItem> =
        if (title.kind == ItemKind.PLAYLIST) playlistEntries(title.id, "PrimaryImageAspectRatio") else super.titleEntries(title)

    private suspend fun playlistEntries(playlistId: String, fields: String): List<MediaItem> {
        if (refused("playlist", playlistId)) throw dev.raven.core.ItemUnavailable(playlistId)
        return try {
            items("Playlists", playlistId, "Items", query = mapOf("fields" to fields))
        } catch (e: ClientRequestException) {
            if (e.response.status == HttpStatusCode.NotFound) { refuse("playlist", playlistId); throw dev.raven.core.ItemUnavailable(playlistId) }
            throw e
        }
    }

    override suspend fun cardsFor(ids: List<String>): List<MediaItem> {
        if (ids.isEmpty()) return emptyList()
        val found = items(
            "Items",
            query = mapOf("ids" to dashless(ids), "userId" to userId, "fields" to ROW_FIELDS, "enableTotalRecordCount" to false),
        ).associateBy { it.id }
        return ids.mapNotNull { found[it] }
    }

    override suspend fun groupPlay(itemId: String, groupIds: List<String>, givenBefore: dev.raven.core.model.UserState) {
        if (!companionHas("groupplay")) return
        val before = ownBefore(itemId, givenBefore)
        val body = GroupPlayDto(
            dashless(listOf(itemId)), groupIds.map { dashless(listOf(it)) },
            OwnStateDto(before.played, before.positionMs, before.playCount, before.lastPlayedMs),
        )
        // The user's own after all: nothing of theirs is put back.
        if (groupIds.isEmpty()) groupPlays.update { it - itemId } else groupPlays.update { it + (itemId to before) }
        sayApart(itemId) { post<GroupPlayDto>("Raven", "Partners", "GroupPlay", body = body) }
    }

    override suspend fun groupPlayElsewhere(itemId: String, groupId: String, present: List<String>, before: dev.raven.core.model.UserState): Boolean {
        if (!companionHas("groupplayrecord")) return false
        post<GroupPlayDto>("Raven", "Partners", "GroupPlay", body = GroupPlayDto(
            dashless(listOf(itemId)), listOf(dashless(listOf(groupId))), OwnStateDto(before.played, before.positionMs, before.playCount, before.lastPlayedMs),
            record = true, present = present.map { dashless(listOf(it)) },
        ))
        return true
    }

    override suspend fun changeCheck(since: String?): dev.raven.core.rows.ChangeCheck? {
        if (!companionHas("changes")) return null
        return runCatching {
            // Never shared or kept: the point is what's true this moment.
            val c = get("Raven", "Changes").decode<ChangesDto>()
            val token = dev.raven.core.rows.RowChanges.token(c.epoch, c.library, c.views, c.playlists, c.watch, c.because)
            dev.raven.core.rows.ChangeCheck(token, dev.raven.core.rows.RowChanges.compare(since, token))
        }.getOrNull()
    }

    override suspend fun withFreshMarks(rows: List<MediaRow>): List<MediaRow> = runCatching { withFreshUserData(rows) }.getOrDefault(rows)

    override suspend fun playlistRow(playlistId: String, limit: Int): List<MediaItem> {
        if (refused("playlist", playlistId)) throw dev.raven.core.ItemUnavailable(playlistId)
        return items("Playlists", playlistId, "Items", query = mapOf("fields" to ROW_FIELDS, "startIndex" to 0, "limit" to limit))
    }

    override fun moreOfPlaylist(playlistId: String): dev.raven.core.rows.RowMore =
        rowMore("Playlists", playlistId, "Items", query = mapOf("fields" to ROW_FIELDS))

    override suspend fun recentlyPlayed(limit: Int): List<MediaItem> = items(
        "Items",
        query = mapOf(
            "userId" to userId,
            "includeItemTypes" to "Movie,Episode",
            "recursive" to true,
            "sortBy" to "DatePlayed",
            "sortOrder" to "Descending",
            "limit" to limit,
            "enableTotalRecordCount" to false,
            "enableImages" to false,
        ),
    ).filter { it.user.lastPlayedMs != null }

    override suspend fun setPlayed(itemId: String, played: Boolean) {
        setPlayed(itemId, played, null)
    }

    override suspend fun setPlayed(itemId: String, played: Boolean, before: dev.raven.core.model.UserState?): Boolean =
        setPlayed(itemId, played, before, emptyMap())

    override suspend fun setPlayed(itemId: String, played: Boolean, before: dev.raven.core.model.UserState?, inside: Map<String, dev.raven.core.model.UserState>): Boolean {
        // Shown at once, before the server answers (it may take a moment on a busy server); a show's or
        // season's parts with it.
        if (before != null) say(mapOf(itemId to before.marked(played, clock())) + inside.mapValues { it.value.marked(played, clock()) }, saved = false)
        // A show or season: once the server has the mark, what it now has for every part inside.
        val container = inside.isNotEmpty()
        pressed.update { it + (itemId to (played to clock())) }
        // Sent whether or not the page it was pressed on is still open.
        return appScope.async(currentCoroutineContext().minusKey(kotlinx.coroutines.Job)) { sendPlayed(itemId, played, before, container) }.await()
    }

    /** [setPlayed]'s sending: true once Jellyfin has saved it, false when the Companion saves it a moment later. */
    private suspend fun sendPlayed(itemId: String, played: Boolean, before: dev.raven.core.model.UserState?, container: Boolean): Boolean {
        // A press, with the Companion: kept there at once and saved to Jellyfin a moment later.
        if (before != null && companionHas(WATCHED_QUEUE)) {
            val queued = try {
                post<WatchedPostDto>("Raven", "Watched", body = WatchedPostDto(listOf(dashless(listOf(itemId))), played)).decode<WatchedAnswerDto>()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                null // Not there just now: Jellyfin's own, below.
            }
            if (queued != null) {
                if (queued.notFound.isEmpty()) {
                    // Saved a moment later: if the server doesn't say so soon, what it has is read and shown.
                    appScope.launch {
                        for ((i, wait) in PRESS_LOOKS_MS.withIndex()) {
                            if (kotlinx.coroutines.withTimeoutOrNull(wait) { pushed.first { itemId in it.itemIds } } != null) break
                            val now = runCatching { userStates(listOf(itemId)) }.getOrNull().orEmpty()
                            if (now[itemId]?.played == played || i == PRESS_LOOKS_MS.lastIndex) { if (now.isNotEmpty()) say(now); break }
                        }
                        if (container) partsFromServer(itemId)
                    }
                    return false
                }
                watchStateFromServer(listOf(itemId))
                throw WordsException(words("server_said", 404, "Not Found"))
            }
        }
        val answer = try {
            saying { if (played) post<Unit>("UserPlayedItems", itemId) else http.delete(url("UserPlayedItems", itemId)) { auth() } }
        } catch (e: Exception) {
            // Not done: what the server has, back on screen.
            if (before != null && e !is kotlinx.coroutines.CancellationException) watchStateFromServer(listOf(itemId))
            throw e
        }
        // The answer is the marks as saved: no second request to read them.
        val saved = runCatching { answer.decode<UserDataDto>() }.getOrNull()
        if (saved != null) say(mapOf(itemId to saved.toUserState())) else watchStateFromServer(listOf(itemId))
        if (container) partsFromServer(itemId)
        return true
    }

    /**
     * Every season and episode inside [parentId] (a show or season) read from the server and said as a
     * change: after a show is marked, its episodes' kept answers and every page follow it.
     */
    private suspend fun partsFromServer(parentId: String) {
        val states = runCatching {
            get(
                "Items",
                query = mapOf(
                    "parentId" to dashless(listOf(parentId)), "userId" to userId, "recursive" to true,
                    "includeItemTypes" to "Season,Episode", "enableImages" to false, "enableTotalRecordCount" to false,
                ),
            ).decode<QueryResultDto<ItemDto>>().items.map { it.toMediaItem() }.associate { it.id to it.user }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        say(states)
    }

    override suspend fun setFavorite(itemId: String, favorite: Boolean) {
        saying { if (favorite) post<Unit>("UserFavoriteItems", itemId) else http.delete(url("UserFavoriteItems", itemId)) { auth() } }
    }

    /** [block], a refusal said in words: "the server said 403 Forbidden: <its reason>" (for a page to show). */
    private suspend fun <T> saying(block: suspend () -> T): T {
        try {
            return block()
        } catch (e: io.ktor.client.plugins.ResponseException) {
            val why = runCatching { dev.raven.core.companion.CompanionSaid.said(e.response.bodyAsText()) }.getOrNull()
            throw WordsException(why?.let { words("server_said_why", e.response.status.value, e.response.status.description, it) } ?: words("server_said", e.response.status.value, e.response.status.description))
        }
    }

    // ---- Images (public on Jellyfin; tags make them cache-safe) ----

    internal fun image(itemId: String, type: String, tag: String, index: Int? = null, maxWidth: Int? = null, maxHeight: Int? = null): String =
        url(*listOfNotNull("Items", itemId, "Images", type, index?.toString()).toTypedArray(), query = mapOf("maxWidth" to maxWidth, "maxHeight" to maxHeight, "tag" to tag))

    override fun imageUrl(item: MediaItem, kind: ImageKind, maxHeight: Int): String? {
        if (kind == ImageKind.BACKDROP) return backdropUrl(item)
        if (kind == ImageKind.LOGO) return logoUrl(item)
        val type = if (kind == ImageKind.THUMB) "Thumb" else "Primary"
        val tag = if (kind == ImageKind.THUMB) item.images.thumb else item.images.primary
        val series = item.seriesId
        return when {
            tag != null -> image(item.id, type, tag, maxHeight = maxHeight)
            // Episodes without art of their own fall back to the series poster.
            kind == ImageKind.PRIMARY && series != null && item.images.seriesPrimary != null -> image(series, type, item.images.seriesPrimary, maxHeight = maxHeight)
            // Tracks without art of their own show their album's cover.
            kind == ImageKind.PRIMARY && item.albumId != null && item.images.albumPrimary != null -> image(item.albumId, type, item.images.albumPrimary, maxHeight = maxHeight)
            else -> null
        }
    }

    override fun backdropUrls(item: MediaItem): List<String> {
        if (item.images.backdrops.isNotEmpty()) return item.images.backdrops.mapIndexed { i, tag -> image(item.id, "Backdrop", tag, i, maxWidth = 1920) }
        val parent = item.images.parentBackdropItemId ?: return emptyList()
        return item.images.parentBackdrops.mapIndexed { i, tag -> image(parent, "Backdrop", tag, i, maxWidth = 1920) }
    }

    override fun backdropUrl(item: MediaItem): String? = backdropUrl(item, 1920)

    override fun backdropUrl(item: MediaItem, maxWidth: Int): String? {
        item.images.backdrops.firstOrNull()?.let { return image(item.id, "Backdrop", it, maxWidth = maxWidth) }
        val parent = item.images.parentBackdropItemId ?: return null
        return item.images.parentBackdrops.firstOrNull()?.let { image(parent, "Backdrop", it, maxWidth = maxWidth) }
    }

    override fun logoUrl(item: MediaItem): String? {
        item.images.logo?.let { return image(item.id, "Logo", it, maxWidth = 800) }
        val parent = item.images.parentLogoItemId ?: return null
        return item.images.parentLogo?.let { image(parent, "Logo", it, maxWidth = 800) }
    }

    override fun clearArtUrl(item: MediaItem): String? {
        item.images.art?.let { return image(item.id, "Art", it, maxWidth = 1000) }
        val parent = item.images.parentArtItemId ?: return null
        return item.images.parentArt?.let { image(parent, "Art", it, maxWidth = 1000) }
    }

    override fun personImageUrl(person: Person): String? = person.imageTag?.let { image(person.id, "Primary", it, maxHeight = 300) }

    // ---- Playback ----

    override fun authorizationHeader(): String = authHeader(token)

    override fun fileUrl(itemId: String): String = url("Items", itemId, "Download")

    internal fun authHeader(token: String?): String = buildString {
        fun param(name: String, value: String) = append(name).append("=\"").append(value.encodeURLParameter()).append('"')
        append("MediaBrowser ")
        param("Client", identity.clientName); append(", ")
        param("Device", identity.deviceName); append(", ")
        param("DeviceId", identity.deviceId); append(", ")
        param("Version", identity.version)
        token?.let { append(", "); param("Token", it) }
    }

    override suspend fun channelTestClips(): List<ChannelClip> {
        val items = ChannelTest.SERVER_TAGS.flatMap { tag ->
            get(
                "Items",
                query = mapOf(
                    "searchTerm" to tag,
                    "recursive" to true,
                    "includeItemTypes" to "Movie,Video,Episode,Audio,MusicVideo",
                    "fields" to "MediaSources,MediaStreams",
                    "limit" to 50,
                ),
            ).decode<QueryResultDto<ItemDto>>().items.filter { it.name?.contains(tag, ignoreCase = true) == true }
        }
        return items.distinctBy { it.id }.map { item ->
            val source = item.mediaSources?.firstOrNull()
            val streams = source?.mediaStreams.orEmpty()
            val audio = streams.firstOrNull { it.index == source?.defaultAudioStreamIndex } ?: streams.firstOrNull { it.type == "Audio" }
            // Always the original file: the point is to send the real bitstream to the receiver.
            val url = streamUrl(normalizeId(item.id), item.type == "Audio", source?.id, null, null)
            ChannelTest.fromServer(normalizeId(item.id), item.name.orEmpty(), url, audio?.channels, audio?.displayTitle ?: audio?.codec?.uppercase().orEmpty())
        }
    }

    private fun streamUrl(itemId: String, isAudio: Boolean, mediaSourceId: String?, playSessionId: String?, tag: String?) =
        url(if (isAudio) "Audio" else "Videos", itemId, "stream", query = mapOf("static" to true, "mediaSourceId" to mediaSourceId, "playSessionId" to playSessionId, "tag" to tag))

    override suspend fun resolvePlayback(
        itemId: String,
        isAudio: Boolean,
        startMs: Long,
        forceTranscode: Boolean,
        audioIndex: Int?,
        subtitleIndex: Int?,
        mediaSourceId: String?,
        deviceCaps: DeviceCapabilities?,
        convert: Set<String>,
        maxBitrate: Int?,
        maxHeight: Int?,
        repackage: Boolean,
    ): PlaybackPlan {
        val settings = playbackSettings.current().let { s -> maxBitrate?.let { s.copy(maxBitrate = it) } ?: s }
        var directPlay = !forceTranscode && !repackage && settings.allowDirectPlay
        val directStream = !forceTranscode && settings.allowDirectStream
        val caps = deviceCaps ?: capabilities()
        suspend fun ask(subtitle: Int?) = try { post<PlaybackInfoRequestDto>(
            "Items", itemId, "PlaybackInfo",
            body = PlaybackInfoRequestDto(
                deviceProfile = JellyfinDeviceProfile.create(caps, settings, convert),
                maxStreamingBitrate = settings.maxBitrate,
                startTimeTicks = startMs.msToTicks(),
                audioStreamIndex = audioIndex,
                subtitleStreamIndex = subtitle,
                mediaSourceId = mediaSourceId,
                enableDirectPlay = directPlay,
                enableDirectStream = directStream,
                enableTranscoding = true,
                allowVideoStreamCopy = directStream,
                allowAudioStreamCopy = directStream,
                autoOpenLiveStream = true,
            ),
        ).decode<PlaybackInfoResponseDto>() } catch (e: ClientRequestException) {
            // Said in words by the player, not as the server's 404.
            throw if (e.response.status == HttpStatusCode.NotFound) dev.raven.core.ItemUnavailable(itemId) else e
        }
        var info = ask(subtitleIndex)
        info.errorCode?.let { error("The server cannot play this item: $it") }
        // A format to convert for this play (a decoder that failed, "Convert this time") is in the
        // file, yet the server offers it as it is: Jellyfin 12.4 can leave the sound unchecked. Never
        // played as it is then: asked again with direct play off, so the server repackages it and
        // converts that part.
        if (directPlay && convert.isNotEmpty()) {
            val offered = (if (mediaSourceId != null) info.mediaSources.firstOrNull { it.id == mediaSourceId } else null)
                ?: info.mediaSources.firstOrNull { it.supportsDirectPlay }
            val source = offered?.takeIf { it.supportsDirectPlay }?.toMediaSource()
            val sound = source?.streams?.let { s -> s.firstOrNull { it.kind == StreamKind.AUDIO && it.index == audioIndex } ?: s.firstOrNull { it.kind == StreamKind.AUDIO && it.isDefault } ?: s.firstOrNull { it.kind == StreamKind.AUDIO } }
            val picture = source?.streams?.firstOrNull { it.kind == StreamKind.VIDEO }
            if (listOfNotNull(sound?.codec, picture?.codec).any { it.lowercase() in convert }) {
                directPlay = false
                info = ask(subtitleIndex)
                info.errorCode?.let { error("The server cannot play this item: $it") }
            }
        }
        // DVD/DVB picture subtitles the server would burn into the picture (it can't hand them out
        // as a file): with the Companion, Media3 draws them itself from the Companion's copy of the
        // track, so the server is asked again without them (no re-encode for their sake).
        val burnt = subtitleIndex?.takeIf { it >= 0 && caps.engine == PlayerEngine.MEDIA3 }?.let { index ->
            val first = (if (mediaSourceId != null) info.mediaSources.firstOrNull { it.id == mediaSourceId } else null) ?: info.mediaSources.firstOrNull()
            first?.toMediaSource()?.streams?.firstOrNull { it.kind == StreamKind.SUBTITLE && it.index == index }
                ?.takeIf { it.delivery == SubtitleDelivery.ENCODE && isDrawnPictureSubtitle(it.codec) }
        }?.takeIf { companionHas("picturesubs") }
        if (burnt != null) {
            info = ask(-1)
            info.errorCode?.let { error("The server cannot play this item: $it") }
        }
        // With several versions and none chosen, the one this device plays best: one it can play
        // as it is, then one it only needs repackaged, then the first.
        val dto = (if (mediaSourceId != null) info.mediaSources.firstOrNull { it.id == mediaSourceId } else null)
            ?: info.mediaSources.firstOrNull { it.supportsDirectPlay && directPlay }
            ?: info.mediaSources.firstOrNull { it.supportsDirectStream && directStream && it.transcodingUrl != null }
            ?: info.mediaSources.firstOrNull() ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("play_no_media"))
        val source = dto.toMediaSource()

        val streams = source.streams
        val chosenAudio = audioIndex ?: dto.defaultAudioStreamIndex ?: streams.firstOrNull { it.kind == StreamKind.AUDIO }?.index
        val chosenSubtitle = burnt?.index ?: subtitleIndex ?: dto.defaultSubtitleStreamIndex ?: -1
        val external = streams
            .filter { it.kind == StreamKind.SUBTITLE && it.delivery == SubtitleDelivery.EXTERNAL && it.deliveryUrl != null }
            .mapNotNull { s ->
                val mime = subtitleMimeType(s.codec) ?: return@mapNotNull null
                ExternalSubtitle(s.index, absoluteUrl(s.deliveryUrl!!), mime, s.language, s.title ?: s.language)
            }

        // PGS inside the video, with the Companion: sent from where the film is playing as it's read. Jellyfin's
        // own file is there only once it has read the whole film, minutes for a large one.
        val livePgs = streams.any { it.kind == StreamKind.SUBTITLE && !it.isExternal && it.delivery == SubtitleDelivery.EXTERNAL && dev.raven.core.diagnostics.TrackFixes.isPgs(it.codec) } && companionHas("livepgs")
        // Another version of the title is an item of its own, under its source's id.
        val fileItem = source.id?.takeIf { it.replace("-", "").length == 32 } ?: itemId
        // PGS handed out as a .sup file (while the video is converted): not for Media3's side-loading, drawn by the player's layer.
        val pictures = streams
            .filter { it.kind == StreamKind.SUBTITLE && it.delivery == SubtitleDelivery.EXTERNAL && it.deliveryUrl != null && it.codec?.lowercase() in setOf("pgssub", "pgs", "hdmv_pgs_subtitle", "sup") }
            .map { s -> ExternalSubtitle(s.index, absoluteUrl(s.deliveryUrl!!), "application/pgs", s.language, s.title ?: s.language,
                    liveUrl = url("Raven", "Subtitles", fileItem, s.index.toString(), "Pgs").takeIf { livePgs && !s.isExternal }) } +
            listOfNotNull(
                burnt?.let { s ->
                    ExternalSubtitle(
                        s.index,
                        url("Raven", "Subtitles", itemId, s.index.toString(), "Pictures"),
                        pictureSubtitleMime(s.codec)!!,
                        s.language,
                        s.title ?: s.language,
                    )
                },
            )

        val transcodingUrl = dto.transcodingUrl
        val (url, method) = when {
            dto.supportsDirectPlay && directPlay -> streamUrl(itemId, isAudio, dto.id, info.playSessionId, dto.eTag) to PlayMethod.DIRECT_PLAY
            transcodingUrl != null -> {
                val how = if (dto.supportsDirectStream && directStream) PlayMethod.DIRECT_STREAM else PlayMethod.TRANSCODE
                // A re-encoded picture made no bigger than the screen (or the size chosen) shows: the server's work and the stream shrink with it.
                val video = streams.firstOrNull { it.kind == StreamKind.VIDEO }
                val burnIn = streams.any { it.kind == StreamKind.SUBTITLE && it.index == chosenSubtitle && it.delivery == SubtitleDelivery.ENCODE }
                val reencoded = !isAudio && how == PlayMethod.TRANSCODE &&
                    dev.raven.core.playback.ConversionSize.reencoded(transcodeReasons(transcodingUrl), forceTranscode || !directStream, burnIn)
                val box = dev.raven.core.playback.ConversionSize.box(caps.displayWidth, caps.displayHeight, settings.convertSize, maxHeight)
                val kept = dev.raven.core.playback.ConversionSize.keepPicture(absoluteUrl(transcodingUrl), video?.bitrate, source.bitrate, settings.maxBitrate, reencoded || video == null)
                val address = dev.raven.core.playback.ConversionSize.neverCopied(kept, video?.rangeType, reencoded)
                dev.raven.core.playback.ConversionSize.fit(address, video?.width, video?.height, source.bitrate?.toLong(), box, reencoded, keepRate = maxHeight != null) to how
            }
            else -> throw dev.raven.core.words.WordsException(dev.raven.core.words.words("play_no_way"))
        }

        return PlaybackPlan(
            itemId = itemId,
            url = url,
            method = method,
            playSessionId = info.playSessionId,
            source = source,
            isHls = method != PlayMethod.DIRECT_PLAY && dto.transcodingSubProtocol.equals("hls", ignoreCase = true),
            audioIndex = chosenAudio,
            subtitleIndex = chosenSubtitle,
            externalSubtitles = external,
            pictureSubtitles = pictures,
            transcodeReasons = transcodingUrl?.let(::transcodeReasons).orEmpty(),
            versions = info.mediaSources.mapNotNull { m ->
                VersionOption(m.id ?: return@mapNotNull null, m.name, m.supportsDirectPlay && directPlay, m.supportsDirectStream && directStream, m.bitrate)
            },
        )
    }

    // ---- Administration (implemented in JellyfinAdmin.kt) ----

    override suspend fun account(): AccountInfo = admin.account()
    override suspend fun metadata(itemId: String): ItemMetadata = admin.metadata(itemId)
    override suspend fun saveMetadata(metadata: ItemMetadata) = admin.saveMetadata(metadata)
    override suspend fun remoteSearch(item: MediaItem, name: String, year: Int?, providerIds: Map<String, String>): List<RemoteMatch> = admin.remoteSearch(item, name, year, providerIds)
    override suspend fun externalIdFields(itemId: String) = admin.externalIdFields(itemId)
    override suspend fun databaseValues(itemId: String) = admin.databaseValues(itemId)
    override suspend fun episodeVersions(entryId: String) = admin.episodeVersions(entryId)
    override suspend fun libraryMetadataSettings() = admin.libraryMetadataSettings()
    override suspend fun saveLibraryMetadataSettings(settings: dev.raven.core.admin.LibraryMetadataSettings) = admin.saveLibraryMetadataSettings(settings)
    override suspend fun metadataLanguages() = admin.metadataLanguages()
    override suspend fun metadataCountries() = admin.metadataCountries()
    override suspend fun parentalRatings(): List<dev.raven.core.family.ParentalRatingInfo> =
        parentalRatingsOf(get("Localization", "ParentalRatings").bodyAsText())

    private val familyApi = JellyfinFamily(this)
    override suspend fun familyLimits(userId: String?) = familyApi.limits(userId)
    override suspend fun familyChildren() = familyApi.children()
    override suspend fun saveFamilyLimits(userId: String, profileId: String, name: String, limits: dev.raven.core.family.ChildLimits?) = familyApi.save(userId, profileId, name, limits)
    override suspend fun familyDay(userId: String?, profileId: String, day: String) = familyApi.day(userId, profileId, day)
    override suspend fun reportFamilyDay(profileId: String, day: String, deviceId: String, watchedMs: Long, usedOneMore: Boolean, oneMoreMs: Long) =
        familyApi.report(profileId, day, deviceId, watchedMs, usedOneMore, oneMoreMs)
    override suspend fun giveFamilyTime(userId: String?, profileId: String, day: String, minutes: Int?) = familyApi.give(userId, profileId, day, minutes)
    override suspend fun displayProfilesOf(userId: String): List<dev.raven.core.pages.DisplayProfile> {
        val prefs = get("DisplayPreferences", "raven-display", query = mapOf("client" to PREFS_CLIENT, "userId" to userId.replace("-", ""))).decode<JsonObject>()
        val custom = prefs["CustomPrefs"] as? JsonObject ?: return emptyList()
        val list = (custom[dev.raven.core.pages.DisplayProfiles.PROFILES] as? JsonPrimitive)?.content ?: return emptyList()
        return dev.raven.core.pages.DisplayProfiles.profilesOf(mapOf(dev.raven.core.pages.DisplayProfiles.PROFILES to list))
    }
    override suspend fun imageProviders(itemId: String) = admin.imageProviders(itemId)
    override suspend fun moveImage(itemId: String, type: ImageType, index: Int, newIndex: Int) = admin.moveImage(itemId, type, index, newIndex)
    override suspend fun applyMatch(itemId: String, match: RemoteMatch, replaceImages: Boolean) = admin.applyMatch(itemId, match, replaceImages)
    override suspend fun refreshItem(itemId: String, mode: RefreshMode, replaceImages: Boolean, regenerateTrickplay: Boolean) =
        admin.refreshItem(itemId, mode, replaceImages, regenerateTrickplay)
    override suspend fun itemImages(itemId: String): List<ItemImage> = admin.itemImages(itemId)
    override suspend fun remoteImages(itemId: String, type: ImageType, provider: String?, allLanguages: Boolean): List<RemoteImage> = admin.remoteImages(itemId, type, provider, allLanguages)
    override suspend fun downloadRemoteImage(itemId: String, type: ImageType, url: String) = admin.downloadRemoteImage(itemId, type, url)
    override suspend fun deleteImage(itemId: String, type: ImageType, index: Int?) = admin.deleteImage(itemId, type, index)
    override suspend fun uploadImage(itemId: String, type: ImageType, bytes: ByteArray, mimeType: String) = admin.uploadImage(itemId, type, bytes, mimeType)
    override suspend fun scanAllLibraries() = admin.scanAll()
    override suspend fun tasks(): List<ServerTask> = admin.tasks()
    override suspend fun setTaskTriggers(taskId: String, triggers: List<dev.raven.core.admin.TaskTrigger>) = admin.setTaskTriggers(taskId, triggers)
    override suspend fun startTask(taskId: String) = admin.startTask(taskId)
    override suspend fun stopTask(taskId: String) = admin.stopTask(taskId)
    override suspend fun activity(limit: Int): List<ActivityEntry> = admin.activity(limit)
    override suspend fun sessions(): List<ServerSession> = admin.sessions()
    override suspend fun sendMessage(sessionId: String, header: String, text: String) = admin.sendMessage(sessionId, header, text)
    override suspend fun sessionCommand(sessionId: String, command: SessionCommand) = admin.sessionCommand(sessionId, command)
    override suspend fun users(): List<UserAccount> = admin.users()
    override suspend fun setPermissions(userId: String, permissions: UserPermissions) = admin.setPermissions(userId, permissions)
    override suspend fun createUser(name: String, password: String): UserAccount = admin.createUser(name, password)
    override suspend fun deleteUser(userId: String) = admin.deleteUser(userId)
    override suspend fun setPassword(userId: String, newPassword: String) = admin.setPassword(userId, newPassword)
    override suspend fun canEditMetadata(itemId: String): Boolean = admin.canEditMetadata(itemId)
    override suspend fun metadataEditors() = admin.metadataEditors()
    override suspend fun setMetadataEditor(userId: String, scope: dev.raven.core.admin.MetadataEditorScope) = admin.setMetadataEditor(userId, scope)
    override suspend fun metadataEdits(limit: Int, before: String?) = admin.metadataEdits(limit, before)
    override suspend fun undoMetadataEdit(editId: String) = admin.undoMetadataEdit(editId)

    private val admin = JellyfinAdmin(this)

    // ---- Subtitles from providers ----

    override suspend fun searchSubtitles(itemId: String, language: String): List<RemoteSubtitle> =
        get("Items", itemId, "RemoteSearch", "Subtitles", language).decode<List<RemoteSubtitleDto>>().map {
            RemoteSubtitle(it.id, it.name ?: it.id, it.threeLetterISOLanguageName, it.providerName, it.format, it.downloadCount, it.communityRating,
                it.isHashMatch == true, it.forced == true, it.hearingImpaired == true, it.machineTranslated == true || it.aiTranslated == true)
        }.sortedWith(compareByDescending<RemoteSubtitle> { it.hashMatch }.thenByDescending { it.downloads ?: 0 })

    override suspend fun downloadSubtitle(itemId: String, subtitleId: String) {
        post<Unit>("Items", itemId, "RemoteSearch", "Subtitles", subtitleId)
    }

    // ---- Remote control ----

    override val deviceId: String get() = identity.deviceId

    private var extraCommands: List<String> = emptyList()

    override fun acceptCommands(commands: List<String>) { extraCommands = commands }

    override suspend fun reportCapabilities() {
        runCatching {
            post<CapabilitiesDto>(
                "Sessions", "Capabilities", "Full",
                body = CapabilitiesDto(
                    playableMediaTypes = listOf("Video", "Audio"),
                    supportedCommands = listOf("DisplayMessage", "VolumeUp", "VolumeDown", "ToggleMute", "SetAudioStreamIndex", "SetSubtitleStreamIndex", "PlayState", "Play") + extraCommands,
                    supportsMediaControl = true,
                ),
            )
        }
    }

    override suspend fun playOn(sessionId: String, itemIds: List<String>, startMs: Long, audioIndex: Int?, subtitleIndex: Int?, mediaSourceId: String?) {
        post<Unit>(
            "Sessions", sessionId, "Playing",
            query = mapOf(
                "playCommand" to "PlayNow", "itemIds" to dashless(itemIds), "startPositionTicks" to startMs.msToTicks(),
                "audioStreamIndex" to audioIndex, "subtitleStreamIndex" to subtitleIndex, "mediaSourceId" to mediaSourceId,
            ),
        )
    }

    override suspend fun controllableSessions(): List<ServerSession> = admin.sessions(controllableBy = userId?.replace("-", ""))

    override suspend fun setSessionTrack(sessionId: String, kind: dev.raven.core.model.StreamKind, index: Int) {
        val name = if (kind == dev.raven.core.model.StreamKind.AUDIO) "SetAudioStreamIndex" else "SetSubtitleStreamIndex"
        post<GeneralCommandDto>("Sessions", sessionId, "Command", body = GeneralCommandDto(name, mapOf("Index" to index.toString())))
    }

    override suspend fun seekSession(sessionId: String, positionMs: Long) {
        post<Unit>("Sessions", sessionId, "Playing", "Seek", query = mapOf("seekPositionTicks" to positionMs.msToTicks()))
    }

    override suspend fun sendGeneralCommand(sessionId: String, command: GeneralCommand) {
        post<Unit>("Sessions", sessionId, "Command", command.wire)
    }

    override suspend fun showOn(sessionId: String, item: MediaItem) {
        val type = when (item.kind) {
            ItemKind.LIBRARY -> "CollectionFolder"
            ItemKind.SEASON -> "Season"
            else -> itemTypeName(item.kind) ?: "Folder"
        }
        post<GeneralCommandDto>("Sessions", sessionId, "Command", body = GeneralCommandDto(
            GeneralCommand.DISPLAY_CONTENT, mapOf("ItemId" to item.id.replace("-", ""), "ItemType" to type, "ItemName" to item.name),
        ))
    }

    override suspend fun typeOn(sessionId: String, text: String) {
        post<GeneralCommandDto>("Sessions", sessionId, "Command", body = GeneralCommandDto(GeneralCommand.SEND_STRING, mapOf("String" to text)))
    }

    override fun events(): Flow<ServerEvent> = socketEvents { token != null }.onEach {
        when (it) {
            is ServerEvent.LibraryChanged -> { answers.clear(); viewsStale() }
            is ServerEvent.UserDataChanged -> {
                pushed.tryEmit(it)
                withoutRestoring(it)?.let { e ->
                    watchStateChanged(e.states)
                    when (repeats(e)) {
                        Repeat.ALL -> Unit
                        Repeat.WITH_HOLDERS -> watchFlow.tryEmit(e.copy(reload = false))
                        Repeat.NO -> watchFlow.tryEmit(e)
                    }
                }
            }
            else -> Unit
        }
    }

    private val watchFlow = kotlinx.coroutines.flow.MutableSharedFlow<ServerEvent.UserDataChanged>(extraBufferCapacity = 16)

    override fun watchChanges(): Flow<ServerEvent.UserDataChanged> = watchFlow

    override suspend fun parentIds(ids: List<String>): Map<String, List<String>> {
        if (ids.isEmpty()) return emptyMap()
        // Asked straight: which show a just-watched episode is in, not worth keeping.
        return get(
            "Items",
            query = mapOf("ids" to dashless(ids.distinct()), "userId" to userId, "enableImages" to false, "enableUserData" to false, "enableTotalRecordCount" to false),
        ).decode<QueryResultDto<ItemDto>>().items.map { it.toMediaItem() }
            .associate { it.id to listOfNotNull(it.seriesId, it.seasonId) }.filterValues { it.isNotEmpty() }
    }

    // ---- Raven Companion (implemented in JellyfinCompanion.kt) ----

    private val companionApi = JellyfinCompanion(this)
    private val channelsApi = JellyfinChannels(this)
    private val partnersApi = JellyfinPartners(this)
    private val diaryApi = JellyfinDiary(this)
    private val collectionsApi = JellyfinCollections(this)

    override suspend fun diary(fromMs: Long?, toMs: Long?) = diaryApi.diary(fromMs, toMs)
    override suspend fun ownWatches(itemId: String) = if (companionHas(dev.raven.core.diary.Diary.WATCHES)) diaryApi.watches(itemId) else null
    override suspend fun logWatch(itemId: String, watchedAtMs: Long?, rating: Int?, note: String?) = diaryApi.log(itemId, watchedAtMs, rating, note)
    override suspend fun editDiary(id: String, rating: Int?, note: String?, watchedAtMs: Long?) = diaryApi.edit(id, rating, note, watchedAtMs)
    override suspend fun deleteDiary(id: String) = diaryApi.delete(id)
    override suspend fun titleLines(itemId: String, language: String?): List<dev.raven.core.playback.Cue>? =
        if (companionHas("titlelines")) diaryApi.titleLines(itemId, language) else null
    override suspend fun searchLines(query: String, limit: Int): List<dev.raven.core.lines.SpokenLine> {
        val term = query.trim()
        return shared(dev.raven.core.cache.AnswerKind.SEARCH, arrayOf("Raven", "Lines"), mapOf("query" to term, "limit" to limit)) { diaryApi.searchLines(term, limit) }
    }

    override suspend fun privacy() = partnersApi.privacy()
    override suspend fun setPrivacy(private: Boolean) = partnersApi.setPrivacy(private)
    override suspend fun partnerPeople() = partnersApi.people()
    override suspend fun partnersPlaying(itemId: String) =
        if (companionHas(dev.raven.core.partners.WatchPartners.PLAYING_FEATURE)) partnersApi.playing(itemId) else null

    override suspend fun partners() = partnersApi.list().also { info ->
        // The groups changed (someone joined, left, or moved on): each show's group progress is asked afresh.
        if (lastPartners?.let { it.first == accountKey && it.second == info } != true) {
            if (lastPartners != null) answers.forget { key, kind -> kind == dev.raven.core.cache.AnswerKind.COMPANION && ("Partners/Progress" in key || "Home/Together" in key) }
            // Joining a group shares its playlists with the user (the Companion does it as the groups
            // are read): what was refused before (a playlist that wasn't theirs yet) is asked again now.
            refusalLock.withLock { refusals.clear() }
            lastPartners = accountKey to info
        }
        partnersListener?.invoke(info)
        // The rows read it too (featuresAndPartners): a fresh read serves them.
        togetherLock.withLock { togetherKept = Triple(kotlin.time.TimeSource.Monotonic.markNow(), accountKey, cachedFeatures() to info) }
    }

    private var lastPartners: Pair<String?, dev.raven.core.partners.PartnersInfo>? = null

    /** The Companion's features as [companionHas] keeps them (asked at most every few minutes). */
    private suspend fun cachedFeatures(): Set<String> {
        companionHas("")
        return companionFeatures?.second.orEmpty()
    }

    private var partnersListener: ((dev.raven.core.partners.PartnersInfo) -> Unit)? = null

    private val togetherLock = kotlinx.coroutines.sync.Mutex()
    private val groupsRead = kotlinx.coroutines.sync.Mutex()
    private var togetherKept: Triple<kotlin.time.TimeMark, String?, Pair<Set<String>, dev.raven.core.partners.PartnersInfo?>>? = null

    /**
     * The Companion's features (kept a few minutes, [companionHas]) and the user's groups, for the
     * rows: the latest read serves for [TOGETHER_KEPT_MS] (Home and Watch groups asked again within
     * the minute). Any change the app sends lets it go, and every read of the groups (after a
     * change or the Companion's news, `refreshPartners`) replaces it, so it's never older than that.
     */
    internal suspend fun featuresAndPartners(): Pair<Set<String>, dev.raven.core.partners.PartnersInfo?> {
        togetherLock.withLock {
            togetherKept?.takeIf { it.second == accountKey && it.first.elapsedNow().inWholeMilliseconds < TOGETHER_KEPT_MS }?.let { return it.third }
        }
        // Rows asking together wait for one read.
        return groupsRead.withLock {
            togetherLock.withLock { togetherKept?.takeIf { it.second == accountKey && it.first.elapsedNow().inWholeMilliseconds < TOGETHER_KEPT_MS } }?.let { return@withLock it.third }
            val features = cachedFeatures()
            features to if (dev.raven.core.partners.WatchPartners.FEATURE in features) partners() else null
        }
    }

    /** Lets go of the rows' groups (a change was sent). */
    internal fun forgetPartners() { togetherKept = null }

    override fun onPartnersLoaded(listener: (dev.raven.core.partners.PartnersInfo) -> Unit) { partnersListener = listener }

    private var listsListener: (() -> Unit)? = null
    override fun onPlaylistsChanged(listener: () -> Unit) { listsListener = listener }
    override suspend fun askPartner(toUserId: String?, toName: String?, seriesId: String, seriesName: String, groupId: String?, schedule: dev.raven.core.partners.GroupSchedule?, titles: List<dev.raven.core.partners.GroupTitle>?, batch: String?, name: String?) =
        partnersApi.ask(toUserId, toName, seriesId, seriesName, groupId, schedule, titles, batch, name)
    override suspend fun addGroupTitle(groupId: String, titleId: String, name: String) = partnersApi.addTitle(groupId, titleId, name)
    override suspend fun renameGroup(groupId: String, name: String) = partnersApi.rename(groupId, name)
    override suspend fun removeGroupTitle(groupId: String, titleId: String) = partnersApi.removeTitle(groupId, titleId)
    override suspend fun markForGroups(groupIds: List<String>, itemIds: List<String>, watched: Boolean) = partnersApi.mark(groupIds, itemIds, watched)
    override suspend fun sessionForGroup(groupId: String, sessionId: String) = partnersApi.sessionFor(groupId, sessionId)
    override suspend fun passGroupBreak(groupId: String, afterId: String, passed: Boolean) = partnersApi.passBreak(groupId, afterId, passed)
    override suspend fun setGroupResume(groupId: String, itemId: String, positionMs: Long) = partnersApi.resume(groupId, itemId, positionMs)
    private val sessionsApi = JellyfinSessions(this)
    override suspend fun watchSessions() = sessionsApi.mine()
    override suspend fun watchAsks() = sessionsApi.asks()
    override suspend fun askToWatch(groupId: String, itemId: String, laterMinutes: Int) = sessionsApi.ask(groupId, itemId, laterMinutes)
    override suspend fun answerAsk(askId: String, take: Boolean) = sessionsApi.answerAsk(askId, take)
    override suspend fun cancelAsk(askId: String) = sessionsApi.cancelAsk(askId)

    private val nightsApi = JellyfinNights(this)
    override suspend fun movieNights() = nightsApi.mine()
    override suspend fun startNight(rules: dev.raven.core.nights.GuestRules?) = nightsApi.start(rules)
    override suspend fun night(id: String) = nightsApi.get(id)
    override suspend fun nightHere(id: String, userIds: List<String>) = nightsApi.here(id, userIds)
    override suspend fun nightAsk(id: String, userIds: List<String>) = nightsApi.ask(id, userIds)
    override suspend fun answerNight(id: String, join: Boolean) = nightsApi.answer(id, join)
    override suspend fun leaveNight(id: String) = nightsApi.leave(id)
    override suspend fun narrowNight(id: String, itemIds: List<String>, watched: dev.raven.core.nights.WatchedBefore) = nightsApi.narrow(id, itemIds, watched)
    override suspend fun setNightPicks(id: String, itemIds: List<String>) = nightsApi.picks(id, itemIds)
    override suspend fun voteInNight(id: String, itemId: String) = nightsApi.vote(id, itemId)
    override suspend fun addToNight(id: String, itemId: String) = nightsApi.add(id, itemId)
    override suspend fun upInNight(id: String, itemId: String, up: Boolean) = nightsApi.up(id, itemId, up)
    override suspend fun removeFromNight(id: String, itemId: String) = nightsApi.removeQueued(id, itemId)
    override suspend fun removeNightGuest(id: String, guestId: String) = nightsApi.removeGuest(id, guestId)
    override suspend fun setGuestRules(id: String, rules: dev.raven.core.nights.GuestRules) = nightsApi.rules(id, rules)
    override suspend fun endNight(id: String) = nightsApi.end(id)
    override fun nightGuestUrl(code: String): String? = runCatching { nightsApi.guestUrl(code) }.getOrNull()
    override suspend fun startWatchSession(groupId: String, itemId: String, startMs: Long) = sessionsApi.start(groupId, itemId, startMs)
    override suspend fun startWatchSession(groupId: String, itemId: String, startMs: Long, gatherMinutes: Int) = sessionsApi.start(groupId, itemId, startMs, gatherMinutes)
    override suspend fun watchSession(sessionId: String) = sessionsApi.get(sessionId)
    override suspend fun joinWatchSession(sessionId: String, fromStart: Boolean) = sessionsApi.join(sessionId, fromStart)
    override suspend fun startWatchSessionNow(sessionId: String) = sessionsApi.startNow(sessionId)
    override suspend fun reportWatchSession(sessionId: String, positionMs: Long, paused: Boolean, event: String?, program: Int) = sessionsApi.report(sessionId, positionMs, paused, event, program)
    override suspend fun startChannelSession(groupId: String, channelId: String) = sessionsApi.startChannel(groupId, channelId)
    override suspend fun nextInWatchSession(sessionId: String, program: Int) = sessionsApi.next(sessionId, program)
    override suspend fun continueWatchSession(sessionId: String, program: Int, runId: String) = sessionsApi.continueWith(sessionId, program, runId)
    override suspend fun leaveWatchSession(sessionId: String) = sessionsApi.leave(sessionId)
    override suspend fun endWatchSession(sessionId: String) = sessionsApi.end(sessionId)
    override suspend fun proposeSchedule(groupId: String, schedule: dev.raven.core.partners.GroupSchedule) = partnersApi.proposeSchedule(groupId, schedule)
    override suspend fun voteSchedule(groupId: String, changeId: String, yes: Boolean) = partnersApi.voteSchedule(groupId, changeId, yes)
    override suspend fun partyTitle(groupId: String) = partnersApi.partyTitle(groupId)
    override suspend fun partyChoices(groupId: String) = partnersApi.partyChoices(groupId)
    override suspend fun partyPart(runId: String, partId: String) = partnersApi.partyPart(runId, partId)
    override suspend fun watchParty(groupId: String) = partnersApi.party(groupId)
    override suspend fun partyLater(groupId: String, minutes: Int) = partnersApi.partyLater(groupId, minutes)
    override suspend fun partySkip(groupId: String) = partnersApi.partySkip(groupId)
    override suspend fun partyCantMake(groupId: String, cant: Boolean) = partnersApi.partyCantMake(groupId, cant)
    override suspend fun partyVote(groupId: String, requestId: String, yes: Boolean) = partnersApi.partyVote(groupId, requestId, yes)
    override suspend fun partyJoin(groupId: String) = partnersApi.partyJoin(groupId)
    override suspend fun partySession(groupId: String, sessionId: String) = partnersApi.partySession(groupId, sessionId)
    override suspend fun acceptPartner(requestId: String) = partnersApi.accept(requestId)
    override suspend fun declinePartner(requestId: String) = partnersApi.decline(requestId)
    override suspend fun cancelPartnerRequest(requestId: String) = partnersApi.cancel(requestId)
    override suspend fun leaveGroup(groupId: String) = partnersApi.leave(groupId)

    override suspend fun groupStats(groupId: String) = partnersApi.stats(groupId, utcOffsetMs(), userId)
    override suspend fun partnerProgress(seriesId: String) =
        shared(dev.raven.core.cache.AnswerKind.COMPANION, arrayOf("Raven", "Partners", "Progress"), mapOf("seriesId" to seriesId)) { partnersApi.progress(seriesId) }

    /** Where everyone is in all the user's group titles, shared by Home's row and the standings; null where the Companion doesn't answer for them at once. */
    internal suspend fun groupTitles(): dev.raven.core.partners.GroupTitles? =
        if (!companionHas(dev.raven.core.partners.WatchPartners.STANDINGS_FEATURE)) null
        else shared(dev.raven.core.cache.AnswerKind.COMPANION, arrayOf("Raven", "Home", "Together")) { partnersApi.standings() }

    override suspend fun watchedTogether(itemId: String, groupId: String) = partnersApi.together(itemId, groupId)
    override suspend fun watchedWithGroup(groupId: String, itemIds: List<String>, present: List<String>) = partnersApi.watchedWith(groupId, itemIds, present)
    override suspend fun inviteToWatch(groupId: String, userIds: List<String>, itemId: String?, itemName: String?) = partnersApi.invite(groupId, userIds, itemId, itemName)
    // Not kept: looking every couple of minutes is how a new one is found.
    override suspend fun watchInvites() = partnersApi.invites()
    override suspend fun dismissWatchInvite(id: String) = partnersApi.dismissInvite(id)

    override suspend fun groupStandings(): Map<String, dev.raven.core.partners.KeepUp> = coroutineScope {
        if (companion()?.features?.contains(dev.raven.core.partners.WatchPartners.FEATURE) != true) return@coroutineScope emptyMap()
        val groups = partners().groups
        // One answer for all of them, Home's row's own; without it, each title's parts and progress asked for.
        if (groups.isEmpty()) return@coroutineScope emptyMap()
        groupTitles()?.let { all -> return@coroutineScope all.titles.associate { it.id to it.keepUp(groups) } }
        groups.flatMap { g -> g.titles.map { it.id } }.distinct().map { id ->
            // Each group's own record is the user's place in it (KeepUp.own).
            async { runCatching { dev.raven.core.partners.KeepUp.of(id, titleItems(id), partnerProgress(id), groups) }.getOrNull() }
        }.mapNotNull { it.await() }.associateBy { it.seriesId }
    }

    override suspend fun houseChannels() = channelsApi.list()
    override suspend fun channelGuide(fromMs: Long, toMs: Long, groupId: String?) = channelsApi.guide(fromMs, toMs, groupId)
    override suspend fun tuneChannel(channelId: String, fromMs: Long?, after: dev.raven.core.channels.ChannelPlaying?) = channelsApi.tune(channelId, fromMs, after)
    override suspend fun channelPlaces(groupId: String?) = channelsApi.places(groupId)
    override suspend fun startChannelOver(channelId: String, itemId: String, groupId: String?) = channelsApi.startOver(channelId, itemId, groupId)
    override suspend fun automaticChannels(): Boolean? = if (companionHas(dev.raven.core.channels.ChannelsPlugin.AUTOMATIC)) channelsApi.automatic() else null
    override suspend fun setAutomaticChannels(on: Boolean) = channelsApi.setAutomatic(on)
    override suspend fun saveChannel(channel: dev.raven.core.channels.HouseChannel, startOver: Boolean) = channelsApi.save(channel, startOver)
    override suspend fun deleteChannel(channelId: String) = channelsApi.delete(channelId)
    override suspend fun companion() = companionApi.info()
    override suspend fun companionOffers(feature: String) = companionHas(feature)
    override suspend fun companionUpdates() =
        shared(dev.raven.core.cache.AnswerKind.COMPANION, arrayOf("Raven", "Updates")) { companionApi.updates() }
    override suspend fun checkCompanionUpdates() = companionApi.checkUpdates()
    override suspend fun restartForCompanionUpdate() = companionApi.restartForUpdate()

    /** The Companion plugin's own times for this run's requests (tag → ms), the caller's only. */
    override suspend fun serverQueryTimes(run: String): Map<String, Long> =
        get("Raven", "QueryTimes", query = mapOf("run" to run)).decode<List<QueryTimeDto>>().associate { it.tag to it.ms }

    override suspend fun comicListing(itemId: String) =
        if (companion()?.features?.contains(dev.raven.core.comics.ComicListing.FEATURE) == true) companionApi.comicListing(itemId) else null

    override fun comicPageUrl(itemId: String, index: Int) = companionApi.comicPageUrl(itemId, index)

    private val catalogsApi = JellyfinCatalogs(this)

    override suspend fun comicCatalogs() =
        if (companion()?.features?.contains(dev.raven.core.catalogs.ComicCatalog.FEATURE) == true) catalogsApi.list() else emptyList()

    override fun catalogLink(catalog: dev.raven.core.catalogs.ComicCatalog) = catalogsApi.link(catalog)

    override suspend fun saveComicInfo(itemId: String, changes: Map<String, String?>) = companionApi.saveComicInfo(itemId, changes)
    override suspend fun checkClips() = companionApi.checkClips()
    override suspend fun serverCreditScenes(itemId: String) = companionApi.creditScenes(itemId)
    override suspend fun serverBars(itemId: String) = companionApi.bars(itemId)

    override suspend fun mixReport(itemId: String): dev.raven.core.playback.MixReport? =
        if (!companionHas("mix")) null else companionApi.mix(itemId)
    override suspend fun creditsReport(itemId: String) = companionApi.creditsReport(itemId)
    override suspend fun skipOverview(libraryId: String?) = companionApi.skipOverview(libraryId)
    override suspend fun skipLibraries() = companionApi.skipLibraries()
    override suspend fun skipNames(libraryId: String, query: String?) = companionApi.skipNames(libraryId, query)
    override suspend fun skipFinds(libraryId: String) = companionApi.skipFinds(libraryId)
    override suspend fun skipTitles(libraryId: String?, query: String?, gaps: Boolean) = companionApi.skipTitles(libraryId, query, gaps)
    override suspend fun skipDetail(itemId: String) = companionApi.skipDetail(itemId)
    override suspend fun skipHints(seriesId: String, season: Int?) = companionApi.skipHints(seriesId, season)

    override suspend fun bitratePeaks(itemId: String): dev.raven.core.playback.BitratePeaks? =
        if (companionHas("peaks")) runCatching { companionApi.bitratePeaks(itemId) }.getOrNull() else null
    override suspend fun trackFacts(itemId: String, read: Boolean): dev.raven.core.playback.TrackFacts? =
        if (companionHas("tracks")) runCatching { companionApi.trackFacts(itemId, read) }.getOrNull() else null
    override suspend fun trackFacts(itemIds: List<String>): List<dev.raven.core.playback.TrackFacts> =
        if (companionHas("tracks") && itemIds.isNotEmpty()) companionApi.trackFacts(itemIds) else emptyList()
    override suspend fun fixTags(itemId: String, changes: List<dev.raven.core.diagnostics.TagChange>) = companionApi.fixTags(itemId, changes)
    override suspend fun makeTrack(itemId: String, kind: String, sourceIndex: Int, previewId: String?, audioIndex: Int?, leaveOut: List<Int>) = companionApi.makeTrack(itemId, kind, sourceIndex, previewId, audioIndex, leaveOut)
    override suspend fun previewTrack(itemId: String, kind: String, sourceIndex: Int, audioIndex: Int?) = companionApi.previewTrack(itemId, kind, sourceIndex, audioIndex)
    override suspend fun smartLines(itemId: String, index: Int) =
        if (companionHas("smartlines")) companionApi.smartLines(itemId, index) else dev.raven.core.playback.SmartLines.NONE
    override suspend fun householdLook(showId: String): dev.raven.core.playback.HouseholdLook? =
        if (companionHas("smartlines")) runCatching { companionApi.householdLook(showId) }.getOrNull() else null
    override suspend fun setMyLooks(looks: Map<String, Pair<dev.raven.core.playback.SubtitleLook?, Long?>>) {
        if (companionHas("smartlines")) companionApi.setMyLooks(looks)
    }
    override suspend fun saveStyledTrack(itemId: String, sourceIndex: Int, script: String) = companionApi.saveStyledTrack(itemId, sourceIndex, script)
    override suspend fun trackFixes(): List<dev.raven.core.diagnostics.TrackFix> =
        if (companionHas(dev.raven.core.diagnostics.TrackFixes.FEATURE)) companionApi.trackFixes() else emptyList()
    override suspend fun undoTrackFix(id: String) = companionApi.undoTrackFix(id)
    override suspend fun startTrackBatch(itemIds: List<String>, kind: String, language: String?) = companionApi.startTrackBatch(itemIds, kind, language)
    override suspend fun trackBatch() = if (companionHas(dev.raven.core.diagnostics.TrackFixes.BATCH_FEATURE)) runCatching { companionApi.trackBatch() }.getOrNull() else null
    override suspend fun accountLanguages(): dev.raven.core.playback.AccountLanguages {
        val config = get("Users", "Me").decode<JsonObject>()["Configuration"] as? JsonObject ?: return dev.raven.core.playback.AccountLanguages()
        fun text(key: String) = (config[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
        return dev.raven.core.playback.AccountLanguages(
            text("AudioLanguagePreference"), text("SubtitleLanguagePreference"),
            subtitleMode = dev.raven.core.playback.SubtitleMode.of(text("SubtitleMode")),
            playDefaultAudio = text("PlayDefaultAudioTrack")?.toBooleanStrictOrNull() ?: true,
        )
    }
    override suspend fun checkSkipsNow(itemId: String) = companionApi.checkSkipsNow(itemId)
    override suspend fun fileTimingIssues() = companionApi.fileTiming()
    override suspend fun sendDeviceSummary(summary: dev.raven.core.playback.DeviceSummary) = companionApi.sendDeviceSummary(identity.deviceId, identity.deviceName, summary)
    override suspend fun householdDevices() = companionApi.householdDevices()
    override suspend fun sendProblemReport(post: dev.raven.core.diagnostics.ProblemReportPost) = companionApi.sendProblemReport(post)
    override suspend fun problemReports() = companionApi.problemReports()
    override suspend fun problemReport(number: String) = companionApi.problemReport(number)
    override suspend fun forgetProblemReport(number: String) = companionApi.forgetProblemReport(number)
    override suspend fun receiverChoices(receiver: String) = companionApi.receiverChoices(receiver, identity.deviceId)
    override suspend fun imageProvidersCheck() = companionApi.imageProvidersCheck()
    override suspend fun fetchFullSize(kind: String) = companionApi.fetchFullSize(kind)
    override suspend fun shrunkLogos(libraryId: String?) = companionApi.shrunkLogos(libraryId)
    override suspend fun restoreLogo(itemId: String) = companionApi.restoreLogo(itemId)
    override suspend fun imageOverview(ask: dev.raven.core.admin.ImageOverviewAsk) = companionApi.imageOverview(ask)

    override suspend fun serverStats(days: Int) = companionApi.serverStats(days, utcOffsetMs())

    override suspend fun libraryUse() = companionApi.libraryUse()

    override suspend fun playbackStats(days: Int) = companionApi.playbackStats(days, utcOffsetMs())

    override suspend fun trackRules() = companionApi.trackRules()

    override suspend fun saveTrackRules(rules: dev.raven.core.admin.TrackRules) = companionApi.saveTrackRules(rules)

    override suspend fun previewUnwantedTracks(itemId: String) = companionApi.previewUnwantedTracks(itemId)

    override suspend fun trackTasks() = companionApi.trackTasks()

    override suspend fun saveTrackTasks(tasks: dev.raven.core.admin.TrackTasks) = companionApi.saveTrackTasks(tasks)

    override suspend fun trackDryRun(state: dev.raven.core.admin.PlanState?, start: Int, limit: Int) = companionApi.trackDryRun(state, start, limit)

    override suspend fun trackRemovals() = companionApi.trackRemovals()
    override suspend fun saveTrackSpace(space: dev.raven.core.admin.TrackSpace) = companionApi.saveTrackSpace(space)
    override suspend fun deleteRemovedTracks() = companionApi.deleteRemovedTracks()
    override suspend fun undoTrackRemoval(id: String) = companionApi.undoTrackRemoval(id)

    override suspend fun offsite() = companionApi.offsite()
    override suspend fun connectOffsite(repository: String, token: String, passphrase: String) = companionApi.connectOffsite(repository, token, passphrase)
    override suspend fun disconnectOffsite() = companionApi.changeOffsite("Disconnect")
    override suspend fun backUpOffsite() = companionApi.changeOffsite("BackUp")
    override suspend fun offsiteFiles() = companionApi.offsiteFiles()
    override suspend fun openOffsite(id: Long, passphrase: String) = companionApi.openOffsite(id, passphrase)
    override suspend fun restoreOffsite(settings: Boolean) = companionApi.restoreOffsite(settings)
    override suspend fun discardOffsite() = companionApi.changeOffsite("Discard")
    override suspend fun restartForOffsite() = companionApi.changeOffsite("Restart")
    override suspend fun spaceOverview(ask: dev.raven.core.admin.SpaceAsk) = companionApi.spaceOverview(ask)

    override suspend fun deleteForSpace(itemId: String, age: dev.raven.core.admin.SpaceAge) {
        companionApi.deleteForSpace(itemId, age)
        // It could be in any list kept.
        answers.clear()
    }
    override suspend fun forgetHouseholdDevice(userId: String, deviceId: String) = companionApi.forgetHouseholdDevice(userId, deviceId)
    override suspend fun askCheckup(userId: String, deviceId: String) = companionApi.askCheckup(userId, deviceId)
    override suspend fun checkupAsked(): Long? = companionApi.checkupAsked(identity.deviceId)
    override fun checkClipUrl(id: String): String = url("Raven", "TestClips", id)
    override suspend fun heaviestFiles(codecs: Collection<String>): List<dev.raven.core.playback.HeaviestFile> {
        if (codecs.isEmpty() || !companionHas("formats")) return emptyList()
        return get("Raven", "Formats", "Heaviest", query = mapOf("codecs" to codecs.sorted().joinToString(","))).decode<List<HeaviestFileDto>>().map {
            dev.raven.core.playback.HeaviestFile(
                Codecs.normalize(it.codec) ?: it.codec, normalizeId(it.itemId), it.width, it.height, it.frameRate, it.bitRate, it.bitDepth, it.interlaced, it.runTimeMs, it.files,
            )
        }
    }
    override suspend fun soundFiles(codecs: Collection<String>): List<dev.raven.core.playback.SoundFile> {
        if (codecs.isEmpty() || !companionHas("formats")) return emptyList()
        return get("Raven", "Formats", "Sound", query = mapOf("codecs" to codecs.sorted().joinToString(","))).decode<List<SoundFileDto>>().map {
            dev.raven.core.playback.SoundFile(Codecs.normalize(it.codec) ?: it.codec, normalizeId(it.itemId), it.profile, it.channels, it.runTimeMs, it.watched)
        }
    }
    override fun videoFileUrl(itemId: String): String = streamUrl(itemId, isAudio = false, mediaSourceId = null, playSessionId = null, tag = null)
    override suspend fun chatMessages(groupId: String, after: Long, waitMs: Int) = companionApi.messages(groupId, after, waitMs)
    override suspend fun sendChat(groupId: String, kind: dev.raven.core.companion.ChatKind, text: String, positionMs: Long?) =
        companionApi.send(groupId, kind, text, positionMs)
    override suspend fun sharingUsers(name: String?) = companionApi.sharingUsers(name)
    override suspend fun sharedScripts() = companionApi.sharedScripts()
    override suspend fun createSharedScript(text: String, members: List<String>, records: List<dev.raven.core.writing.story.RecordChange>) =
        companionApi.createSharedScript(text, members, records)
    override suspend fun sendScriptRecords(id: String, editId: String, baseVersion: Long, records: List<dev.raven.core.writing.story.RecordChange>) =
        companionApi.sendScriptRecords(id, editId, baseVersion, records)
    override suspend fun scriptLog(id: String, from: Long, limit: Int) = companionApi.scriptLog(id, from, limit)
    override suspend fun scriptAt(id: String, version: Long) = companionApi.scriptAt(id, version)
    override suspend fun sharedScript(id: String) = companionApi.sharedScript(id)
    override suspend fun setScriptMembers(id: String, members: List<String>) = companionApi.setScriptMembers(id, members)
    override suspend fun leaveSharedScript(id: String) = companionApi.leaveSharedScript(id)
    override suspend fun deleteSharedScript(id: String) = companionApi.deleteSharedScript(id)
    override suspend fun sendScriptEdit(id: String, editId: String, baseVersion: Long, op: dev.raven.core.writing.TextOperation, cursor: Int?) =
        companionApi.sendScriptEdit(id, editId, baseVersion, op, cursor)
    override suspend fun scriptEdits(id: String, after: Long, seen: Long?, waitMs: Int) = companionApi.scriptEdits(id, after, seen, waitMs)
    override suspend fun sendScriptPresence(id: String, cursor: Int, version: Long, reading: String?) = companionApi.sendScriptPresence(id, cursor, version, reading)

    // ---- SyncPlay ----

    override suspend fun syncPlayGroups(): List<SyncPlayGroup> =
        get("SyncPlay", "List").decode<kotlinx.serialization.json.JsonArray>().mapNotNull { (it as? kotlinx.serialization.json.JsonObject)?.let(::parseGroupInfo) }

    override suspend fun syncPlayCreate(name: String) {
        post<NewGroupRequestDto>("SyncPlay", "New", body = NewGroupRequestDto(name))
    }

    override suspend fun syncPlayJoin(groupId: String) {
        post<JoinGroupRequestDto>("SyncPlay", "Join", body = JoinGroupRequestDto(groupId))
    }

    override suspend fun syncPlayLeave() {
        post<Unit>("SyncPlay", "Leave")
    }

    @OptIn(kotlin.time.ExperimentalTime::class)
    override suspend fun syncPlay(request: SyncPlayRequest) {
        fun iso(ms: Long) = kotlin.time.Instant.fromEpochMilliseconds(ms).toString()
        when (request) {
            is SyncPlayRequest.SetQueue -> post<PlayRequestDto>("SyncPlay", "SetNewQueue", body = PlayRequestDto(request.itemIds, request.index, request.startMs.msToTicks()))
            SyncPlayRequest.Pause -> post<Unit>("SyncPlay", "Pause")
            SyncPlayRequest.Unpause -> post<Unit>("SyncPlay", "Unpause")
            SyncPlayRequest.Stop -> post<Unit>("SyncPlay", "Stop")
            is SyncPlayRequest.Seek -> post<SeekRequestDto>("SyncPlay", "Seek", body = SeekRequestDto(request.positionMs.msToTicks()))
            is SyncPlayRequest.Status -> post<ReadyRequestDto>(
                "SyncPlay", if (request.buffering) "Buffering" else "Ready",
                body = ReadyRequestDto(iso(request.whenMs), request.positionMs.msToTicks(), request.isPlaying, request.playlistItemId),
            )
            is SyncPlayRequest.NextItem -> post<NextItemRequestDto>("SyncPlay", "NextItem", body = NextItemRequestDto(request.playlistItemId))
            is SyncPlayRequest.Ping -> post<PingRequestDto>("SyncPlay", "Ping", body = PingRequestDto(request.roundTripMs))
        }
    }

    @OptIn(kotlin.time.ExperimentalTime::class)
    override suspend fun serverTime(): ServerTimeSample {
        val dto = get("GetUtcTime").decode<UtcTimeResponseDto>()
        return ServerTimeSample(
            kotlin.time.Instant.parse(dto.requestReceptionTime).toEpochMilliseconds(),
            kotlin.time.Instant.parse(dto.responseTransmissionTime).toEpochMilliseconds(),
        )
    }

    // ---- Custom rows ----

    override suspend fun queryItems(query: ItemQuery): List<MediaItem> = items("Items", query = itemQueryParams(query))

    // Codec filters are applied here, not by the server, so such a row can't simply be continued.
    override fun moreOfQuery(query: ItemQuery): dev.raven.core.rows.RowMore? =
        if (query.filtersCodecs) null else rowMore("Items", query = itemQueryParams(query))

    override suspend fun queryPage(query: ItemQuery, startIndex: Int, limit: Int): Pair<List<MediaItem>, Int> {
        if (query.filtersCodecs) return codecFilteredPage(query, startIndex, limit)
        val params = tellingCopies(itemQueryParams(query) + mapOf("startIndex" to startIndex, "limit" to limit, "enableTotalRecordCount" to (startIndex == 0), "userId" to userId))
        val result = get("Items", query = params).decode<QueryResultDto<ItemDto>>()
        // Locked titles left out here as in every other list (the total is still the server's).
        return result.items.withoutCopies(params).map { it.toMediaItem() }.shown() to pageTotal(startIndex, limit, result.items.size, result.totalRecordCount)
    }

    /**
     * The total a page reports: the server's count on the first page; on later pages (not counted:
     * the server would go over every match again) where the list ends when this page is short, else
     * -1, "as before" ([dev.raven.core.MediaServer.queryPage]).
     */
    private fun pageTotal(startIndex: Int, limit: Int, got: Int, counted: Int) = when {
        startIndex == 0 -> counted
        got < limit -> startIndex + got
        else -> -1
    }

    // ---- Codec filters (Jellyfin has none: Raven reads the streams and filters) ----

    /** Video streams and audio codecs per item id; shows carry their episodes'. */
    internal class CodecIndex(val streams: Map<String, StreamInfo>, val builtMs: Long)

    internal val codecIndexes = mutableMapOf<String, CodecIndex>()
    internal val codecIndexLock = kotlinx.coroutines.sync.Mutex()

    override suspend fun watchHistory(max: Int): List<MediaItem> {
        val page = 1_000
        val out = mutableListOf<MediaItem>()
        while (out.size < max) {
            val got = items(
                "Items",
                query = mapOf(
                    "recursive" to true, "includeItemTypes" to "Movie,Episode,Audio", "filters" to "IsPlayed",
                    "sortBy" to "DatePlayed", "sortOrder" to "Descending", "fields" to "Genres",
                    "startIndex" to out.size, "limit" to page, "enableImages" to false, "enableTotalRecordCount" to false,
                ),
            )
            out += got
            if (got.size < page) break
        }
        return out.take(max)
    }

    override suspend fun lyrics(itemId: String): dev.raven.core.music.Lyrics? {
        // No lyrics: the server answers 404.
        val response = try {
            get("Audio", itemId.replace("-", ""), "Lyrics")
        } catch (e: ClientRequestException) {
            if (e.response.status.value == 404) return null else throw e
        }
        val dto = response.decode<LyricsDto>()
        val lines = dto.lyrics.map { dev.raven.core.music.LyricLine(it.text.orEmpty(), it.start?.ticksToMs()) }
        // Timed when the lines carry their times (12.4 often leaves IsSynced out), unless the server says otherwise.
        val synced = dto.metadata?.isSynced != false && lines.filter { it.text.isNotBlank() }.let { l -> l.isNotEmpty() && l.all { it.startMs != null } }
        return dev.raven.core.music.Lyrics(lines, synced).takeIf { !it.isEmpty }
    }

    override suspend fun crewOf(ids: List<String>): Map<String, List<dev.raven.core.model.Person>> {
        if (ids.isEmpty()) return emptyMap()
        return items(
            "Items",
            query = mapOf("ids" to dashless(ids), "userId" to userId, "fields" to "People", "enableImages" to false, "enableTotalRecordCount" to false),
            kind = dev.raven.core.cache.AnswerKind.STRUCTURE,
        ).associate { it.id to it.people.filter { p -> p.type == "Director" || p.type == "Writer" } }
    }

    override suspend fun castOf(ids: List<String>): Map<String, List<String>> = ids.distinct().chunked(100).flatMap { part ->
        items(
            "Items",
            query = mapOf("ids" to dashless(part), "userId" to userId, "fields" to "People", "enableImages" to false, "enableTotalRecordCount" to false),
            kind = dev.raven.core.cache.AnswerKind.STRUCTURE,
        )
    }.associate { it.id to it.people.filter { p -> p.type == "Actor" }.map { p -> p.id } }

    override suspend fun collectionsOf(itemId: String): List<MediaItem> = items("Items", itemId.replace("-", ""), "Collections", query = mapOf("fields" to ROW_FIELDS))

    override suspend fun collectionItems(collectionId: String): List<MediaItem> = items(
        "Items",
        query = mapOf("parentId" to collectionId, "sortBy" to "ProductionYear,SortName", "sortOrder" to "Ascending,Ascending", "fields" to ROW_FIELDS, "limit" to 500),
        kind = dev.raven.core.cache.AnswerKind.STRUCTURE,
    )

    override suspend fun userStates(ids: List<String>): Map<String, dev.raven.core.model.UserState> {
        if (ids.isEmpty()) return emptyMap()
        // Asked straight (never a kept answer): this is for marks that may have just changed. A long
        // show's episodes go in parts, so no address grows too long.
        return ids.distinct().chunked(150).flatMap { part ->
            get(
                "Items",
                query = mapOf(
                    "ids" to dashless(part), "userId" to userId, "enableImages" to false,
                    "enableTotalRecordCount" to false,
                ),
            ).decode<QueryResultDto<ItemDto>>().items.map { it.toMediaItem() }
        }.associate { it.id to it.user }
    }

    override suspend fun genres(libraryId: String?): List<String> =
        get("Genres", query = mapOf("parentId" to libraryId, "sortBy" to "SortName", "sortOrder" to "Ascending", "enableTotalRecordCount" to false))
            .decode<QueryResultDto<ItemDto>>().items.mapNotNull { it.name }

    override suspend fun studios(libraryId: String?): List<String> =
        get("Studios", query = mapOf("parentId" to libraryId, "userId" to userId, "enableImages" to false, "enableTotalRecordCount" to false))
            .decode<QueryResultDto<ItemDto>>().items.mapNotNull { it.name }

    override suspend fun collections(): List<MediaItem> = listOfType("BoxSet")

    override suspend fun collectionShelf(): dev.raven.core.collections.CollectionShelf = coroutineScope {
        val sets = async { listOfType("BoxSet", "PrimaryImageAspectRatio,SortName,Overview", images = "Primary,Backdrop,Logo") }
        val shelf = if (companionHas(JellyfinCollections.FEATURE)) runCatching { collectionsApi.shelf() }.getOrElse { e -> if (e is kotlinx.coroutines.CancellationException) throw e else null } else null
        shelf?.on(sets.await()) ?: dev.raven.core.collections.CollectionShelf(sets.await().map { dev.raven.core.collections.ShelfCollection(it) })
    }

    override suspend fun collectionDetail(collectionId: String) = if (companionHas(JellyfinCollections.FEATURE)) collectionsApi.detail(collectionId) else null

    // With each one's etag (made from when it was last saved): its contents kept on the device stay good until it changes.
    override suspend fun playlists(): List<MediaItem> = listOfType("Playlist", "PrimaryImageAspectRatio,Etag")

    private suspend fun listOfType(type: String, fields: String = "PrimaryImageAspectRatio", images: String = "Primary"): List<MediaItem> {
        // Names and pictures only: no total count and no watch data, which the server would
        // otherwise work out for every list.
        suspend fun page(from: Int) = items(
            "Items",
            query = mapOf(
                "includeItemTypes" to type, "recursive" to true, "sortBy" to "SortName", "sortOrder" to "Ascending",
                "fields" to fields, "startIndex" to from.takeIf { it > 0 }, "limit" to LIST_PAGE,
                "enableTotalRecordCount" to false, "enableUserData" to false, "imageTypeLimit" to 1, "enableImageTypes" to images,
            ),
        )
        // All of them, a part at a time.
        val all = page(0).toMutableList()
        while (all.isNotEmpty() && all.size % LIST_PAGE == 0) all += page(all.size).ifEmpty { break }
        return all.distinctBy { it.id }
    }

    // ---- Speed check ----

    override suspend fun speedCheck(onStep: (dev.raven.core.diagnostics.SpeedStep) -> Unit): List<dev.raven.core.diagnostics.SpeedStep> {
        val clock = kotlin.time.TimeSource.Monotonic
        val steps = mutableListOf<dev.raven.core.diagnostics.SpeedStep>()
        suspend fun step(id: String, label: dev.raven.core.words.Words, detail: dev.raven.core.words.Words, times: Int, extra: () -> dev.raven.core.words.Words? = { null }, block: suspend () -> Unit): dev.raven.core.diagnostics.SpeedStep {
            val samples = mutableListOf<Long>()
            val result = try {
                repeat(times) {
                    val mark = clock.markNow()
                    block()
                    samples += mark.elapsedNow().inWholeMilliseconds
                }
                dev.raven.core.diagnostics.SpeedStep(id, label, detail, samples, extra())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                dev.raven.core.diagnostics.SpeedStep(id, label, detail, samples, error = e.message ?: e::class.simpleName)
            }
            steps += result
            onStep(result)
            return result
        }
        val S = dev.raven.core.diagnostics.SpeedCheck

        step(S.PING, words("speed_step_ping"), words("speed_step_ping_detail"), 5) { http.get(url("System", "Ping")).bodyAsText() }
        step(S.SIGNED_IN, words("speed_step_signed_in"), words("speed_step_signed_in_detail"), 3) { get("Users", "Me").bodyAsText() }
        step(S.LIBRARIES, words("speed_step_libraries"), words("speed_step_libraries_detail"), 3) { get("UserViews").bodyAsText() }
        // The same list without plugin channels, which the server asks live: tells whether they're what's slow.
        step(S.LIBRARIES_NO_CHANNELS, words("speed_step_libraries_local"), words("speed_step_libraries_local_detail"), 3) {
            get("UserViews", query = mapOf("includeExternalContent" to false)).bodyAsText()
        }

        var biggest = ""
        var total: Int? = null
        step(S.SEARCH, words("speed_step_search"), words("speed_step_search_detail"), 3, { total?.let { plural("speed_items_in_library", it, it) } }) {
            biggest = get(
                "Items",
                query = mapOf(
                    "userId" to userId, "recursive" to true, "includeItemTypes" to "Movie,Series,Episode",
                    "sortBy" to "SortName", "limit" to 100, "fields" to ROW_FIELDS,
                ),
            ).bodyAsText()
            total = runCatching { JellyfinJson.decodeFromString<QueryResultDto<ItemDto>>(biggest).totalRecordCount }.getOrNull()
        }
        var rowCount = 0
        val parts = mutableListOf<dev.raven.core.rows.RowTiming>()
        val home = step(S.HOME, words("speed_step_home"), words("speed_step_home_detail"), 2, { plural("speed_rows", rowCount, rowCount) }) {
            parts.clear()
            rowCount = dev.raven.core.rows.ProgressiveRows.run(homeJobs(fresh = true)) { t -> parts += t }.last().rows.size
        }
        if (parts.isNotEmpty()) {
            val withParts = home.copy(parts = parts.sortedByDescending { it.ms }.map { it.name to it.ms })
            steps[steps.indexOf(home)] = withParts
            onStep(withParts)
        }
        val bytes = 2_000_000
        var mbps: Double? = null
        val dl = step(S.DOWNLOAD, words("speed_step_download"), words("speed_step_download_detail"), 2) {
            val mark = clock.markNow()
            val got = http.get(url("Playback", "BitrateTest", query = mapOf("size" to bytes))) { auth() }.readRawBytes().size
            val secs = mark.elapsedNow().inWholeMilliseconds.coerceAtLeast(1) / 1000.0
            val now = got * 8 / secs / 1_000_000
            mbps = maxOf(mbps ?: 0.0, now)
        }
        if (dl.error == null) {
            val withSpeed = dl.copy(mbps = mbps)
            steps[steps.lastIndex] = withSpeed
            onStep(withSpeed)
        }
        step(S.PARSE, words("speed_step_parse"), words("speed_step_parse_detail", biggest.length / 1024), 3) {
            if (biggest.isEmpty()) error("no answer to read")
            JellyfinJson.decodeFromString<QueryResultDto<ItemDto>>(biggest).items.map { it.toMediaItem() }
        }
        return steps
    }

    override suspend fun inServerNetwork(): Boolean? =
        runCatching { get("System", "Endpoint").decode<EndPointInfoDto>().isInNetwork }.getOrNull()

    /**
     * Times a test download from the server (Jellyfin's own speed test, Playback/BitrateTest): 1 MB,
     * then 6 MB when that took under 0.6 s (a fast line needs more to measure); the faster of the two.
     * At most a few seconds; null when it failed.
     */
    override suspend fun measureBitrate(): Long? = runCatching {
        kotlinx.coroutines.withTimeout(8_000) {
            suspend fun timed(bytes: Int): Pair<Long, Long> {
                val mark = kotlin.time.TimeSource.Monotonic.markNow()
                val got = http.get(url("Playback", "BitrateTest", query = mapOf("size" to bytes))) { auth() }.readRawBytes().size
                val ms = mark.elapsedNow().inWholeMilliseconds.coerceAtLeast(1)
                return got.toLong() * 8 * 1000 / ms to ms
            }
            val (first, ms) = timed(1_000_000)
            if (ms < 600) maxOf(first, timed(6_000_000).first) else first
        }
    }.getOrNull()

    // ---- Search ----

    override suspend fun additionalParts(itemId: String): List<MediaItem> =
        items("Videos", itemId, "AdditionalParts", query = mapOf("userId" to userId))

    override suspend fun extras(itemId: String): List<MediaItem> = coroutineScope {
        val trailers = async { runCatching { get("Items", itemId, "LocalTrailers", query = mapOf("userId" to userId)).decode<List<ItemDto>>().map { it.toMediaItem().copy(extraType = it.extraType?.let(::extraLabel) ?: "Trailer") } }.getOrDefault(emptyList()) }
        val features = async { runCatching { get("Items", itemId, "SpecialFeatures", query = mapOf("userId" to userId)).decode<List<ItemDto>>().map { it.toMediaItem() } }.getOrDefault(emptyList()) }
        (trailers.await() + features.await()).distinctBy { it.id }
    }

    override suspend fun mergeVersions(itemIds: List<String>) {
        post<Unit>("Videos", "MergeVersions", query = mapOf("ids" to itemIds.joinToString(",")))
    }

    override suspend fun healthScan(libraryId: String?, letter: String?): dev.raven.core.diagnostics.HealthScan = coroutineScope {
        fun tracksOf(s: List<MediaStreamDto>?) = s.orEmpty().filter { it.type == "Audio" || it.type == "Subtitle" }.map { it.toMediaStream() }
        fun streams(s: List<MediaStreamDto>?) = StreamInfo(
            s.orEmpty().filter { it.type == "Video" }.map { VideoStreamInfo(Codecs.normalize(it.codec), it.bitDepth, Codecs.rangeTags(it.videoRangeType, it.dvProfile)) }.toSet(),
            s.orEmpty().filter { it.type == "Audio" }.mapNotNull { Codecs.normalize(it.codec) }.toSet(),
        )
        suspend fun all(types: String, fields: String?, extra: Map<String, Any?> = emptyMap(), parent: String? = libraryId): List<ItemDto> {
            val out = mutableListOf<ItemDto>()
            var start = 0
            while (true) {
                val page = get(
                    "Items",
                    query = mapOf(
                        "userId" to userId, "parentId" to parent, "recursive" to true, "includeItemTypes" to types,
                        "fields" to fields, "startIndex" to start, "limit" to HEALTH_PAGE, "enableUserData" to false,
                        "sortBy" to "SortName", "sortOrder" to "Ascending",
                    ) + extra,
                ).decode<QueryResultDto<ItemDto>>().items
                out += page
                if (page.size < HEALTH_PAGE) break
                start += page.size
            }
            return out
        }
        val (from, before) = dev.raven.core.pages.Browse.letterRange(letter)
        val range = mapOf("nameStartsWithOrGreater" to from, "nameLessThan" to before)
        val titles = async { all("Movie,Series", "Overview,ProviderIds,MediaStreams", mapOf("enableImageTypes" to "Primary,Backdrop", "imageTypeLimit" to 1) + range) }
        // One letter: the episodes of that letter's shows only (the server can't filter episodes by their show's name).
        suspend fun episodesOf(missingOnes: Boolean, fields: String?): List<ItemDto> {
            val extra = mapOf("enableImages" to false, "isMissing" to missingOnes)
            if (letter == null) return all("Episode", fields, extra)
            val shows = titles.await().filter { it.type == "Series" }
            return shows.chunked(4).flatMap { group -> group.map { show -> async { all("Episode", fields, extra, parent = show.id) } }.awaitAll().flatten() }
        }
        val episodes = async { episodesOf(false, "MediaStreams") }
        val missing = async { runCatching { episodesOf(true, null) }.getOrDefault(emptyList()) }
        val bySeries = episodes.await().filter { it.seriesId != null && !it.mediaStreams.isNullOrEmpty() }.groupBy { normalizeId(it.seriesId!!) }
        dev.raven.core.diagnostics.HealthScan(
            titles = titles.await().map { dto ->
                val item = dto.toMediaItem()
                dev.raven.core.diagnostics.HealthTitle(
                    item = item,
                    hasOverview = !dto.overview.isNullOrBlank(),
                    matched = dto.providerIds.orEmpty().any { (k, v) -> !v.isNullOrBlank() && k.lowercase() in MATCH_PROVIDERS },
                    files = if (item.kind == ItemKind.SERIES) bySeries[item.id].orEmpty().map { it.toMediaItem() to streams(it.mediaStreams) }
                    else listOfNotNull(dto.mediaStreams?.takeIf { it.isNotEmpty() }?.let { item to streams(it) }),
                    // Audio and subtitle tracks with their tags, for the tracks checks (episodes carry the show's name and numbers, never shown by name).
                    tracks = if (item.kind == ItemKind.SERIES) bySeries[item.id].orEmpty().map { e -> e.toMediaItem().copy(seriesName = e.seriesName ?: item.name) to tracksOf(e.mediaStreams) }
                    else listOfNotNull(dto.mediaStreams?.takeIf { it.isNotEmpty() }?.let { item to tracksOf(it) }),
                )
            },
            missingEpisodes = missing.await().map { it.toMediaItem() },
        )
    }

    override suspend fun playbackSources(libraryId: String?, onProgress: (Int, Int) -> Unit, letter: String?): List<Pair<MediaItem, MediaSource>> {
        if (letter != null) return playbackSourcesFor(libraryId, letter, onProgress)
        val out = mutableListOf<Pair<MediaItem, MediaSource>>()
        var start = 0
        while (true) {
            val page = get(
                "Items",
                query = mapOf(
                    "userId" to userId, "parentId" to libraryId, "recursive" to true, "includeItemTypes" to "Movie,Episode",
                    "fields" to "MediaSources", "startIndex" to start, "limit" to OVERVIEW_PAGE, "enableUserData" to false,
                    "enableImages" to false, "isMissing" to false,
                    "sortBy" to "SeriesSortName,ParentIndexNumber,IndexNumber,SortName", "sortOrder" to "Ascending",
                ),
            ).decode<QueryResultDto<ItemDto>>()
            page.items.forEach { dto -> dto.mediaSources?.firstOrNull()?.let { out += dto.toMediaItem() to it.toMediaSource() } }
            start += page.items.size
            onProgress(start, page.totalRecordCount)
            if (page.items.size < OVERVIEW_PAGE || start >= page.totalRecordCount) break
        }
        return out
    }

    /**
     * [playbackSources] for one letter: the films filed under it, then each of its shows' episodes
     * (the server can't filter episodes by their show's name), titles in name order.
     */
    private suspend fun playbackSourcesFor(libraryId: String?, letter: String, onProgress: (Int, Int) -> Unit): List<Pair<MediaItem, MediaSource>> = coroutineScope {
        val (from, before) = dev.raven.core.pages.Browse.letterRange(letter)
        suspend fun pages(parent: String?, types: String, sortBy: String, extra: Map<String, Any?>): List<ItemDto> {
            val out = mutableListOf<ItemDto>()
            var start = 0
            while (true) {
                val page = get(
                    "Items",
                    query = mapOf(
                        "userId" to userId, "parentId" to parent, "recursive" to true, "includeItemTypes" to types,
                        "startIndex" to start, "limit" to OVERVIEW_PAGE, "enableUserData" to false, "enableImages" to false,
                        "sortBy" to sortBy, "sortOrder" to "Ascending",
                    ) + extra,
                ).decode<QueryResultDto<ItemDto>>()
                out += page.items
                start += page.items.size
                if (page.items.size < OVERVIEW_PAGE || start >= page.totalRecordCount) break
            }
            return out
        }
        val range = mapOf("nameStartsWithOrGreater" to from, "nameLessThan" to before)
        val titles = pages(libraryId, "Movie,Series", "SortName", range + mapOf("fields" to "MediaSources"))
        val shows = titles.filter { it.type == "Series" }
        var done = titles.size - shows.size
        onProgress(done, titles.size)
        val episodes = shows.chunked(4).flatMap { group ->
            group.map { show ->
                async { show.id to pages(show.id, "Episode", "ParentIndexNumber,IndexNumber,SortName", mapOf("fields" to "MediaSources", "isMissing" to false)) }
            }.awaitAll().also { done += it.size; onProgress(done, titles.size) }
        }.toMap()
        titles.flatMap { dto ->
            if (dto.type == "Series") episodes[dto.id].orEmpty().mapNotNull { e -> e.mediaSources?.firstOrNull()?.let { e.toMediaItem() to it.toMediaSource() } }
            else listOfNotNull(dto.mediaSources?.firstOrNull()?.let { dto.toMediaItem() to it.toMediaSource() })
        }
    }

    override suspend fun themeSongs(itemId: String): List<MediaItem> =
        items("Items", itemId, "ThemeSongs", query = mapOf("userId" to userId, "inheritFromParent" to true))

    override suspend fun themeSong(itemId: String): dev.raven.core.model.ThemeSong? {
        val kept = if (companionHas("themes")) runCatching { companionApi.theme(itemId) }.getOrNull() else null
        return when (kept?.state) {
            "kept" -> dev.raven.core.model.ThemeSong("kept/" + kept.ownerId, url("Raven", "Themes", kept.ownerId, "Song"), kept.playFromMs)
            // Copied tonight (the theme file itself would wake its disk), or there is none.
            "pending", "none" -> null
            else -> super.themeSong(itemId)
        }
    }

    override suspend fun themeMusicInfo(itemId: String): dev.raven.core.model.ThemeMusicInfo {
        val dto = get("Items", itemId, "ThemeSongs", query = mapOf("userId" to userId, "inheritFromParent" to true)).decode<ThemeMediaDto>()
        return dev.raven.core.model.ThemeMusicInfo(dto.items.map { it.toMediaItem() }, dto.ownerId?.let(::normalizeId))
    }

    override suspend fun themeVideos(itemId: String): List<MediaItem> =
        items("Items", itemId, "ThemeVideos", query = mapOf("userId" to userId, "inheritFromParent" to true))

    override fun themeVideoUrl(itemId: String): String = url("Videos", itemId, "stream", query = mapOf("static" to true))

    override suspend fun intros(itemId: String): List<MediaItem> =
        items("Items", itemId, "Intros", query = mapOf("userId" to userId))

    override fun audioStreamUrl(itemId: String): String = url("Audio", itemId, "stream", query = mapOf("static" to true))

    override fun listenUrl(itemId: String, convert: Boolean, playSessionId: String): String = url(
        "Audio", itemId, "stream",
        query = if (!convert) mapOf("static" to true, "playSessionId" to playSessionId, "deviceId" to identity.deviceId, "mediaSourceId" to itemId.replace("-", ""))
        else mapOf(
            "container" to dev.raven.core.music.ListenStream.CONVERT_CODEC, "audioCodec" to dev.raven.core.music.ListenStream.CONVERT_CODEC,
            "audioBitRate" to dev.raven.core.music.ListenStream.CONVERT_BITRATE, "playSessionId" to playSessionId, "deviceId" to identity.deviceId,
            "mediaSourceId" to itemId.replace("-", ""),
        ),
    )

    override suspend fun reportListen(itemId: String, playSessionId: String, positionMs: Long, paused: Boolean, converted: Boolean, start: Boolean) {
        val body = PlaybackStartDto(
            itemId, playSessionId, itemId.replace("-", ""), positionMs.msToTicks(), isPaused = paused,
            playMethod = (if (converted) PlayMethod.TRANSCODE else PlayMethod.DIRECT_PLAY).wire(),
        )
        runCatching { if (start) post<PlaybackStartDto>("Sessions", "Playing", body = body) else post<PlaybackStartDto>("Sessions", "Playing", "Progress", body = body) }
    }

    override fun reportListenStopped(itemId: String, playSessionId: String, positionMs: Long) {
        appScope.launch {
            runCatching { post<PlaybackStopDto>("Sessions", "Playing", "Stopped", body = PlaybackStopDto(itemId, playSessionId, itemId.replace("-", ""), positionMs.msToTicks())) }
        }
    }

    override fun chapterImageUrl(item: MediaItem, index: Int, maxWidth: Int): String? {
        val tag = item.chapters.getOrNull(index)?.imageTag ?: return null
        return url("Items", item.id, "Images", "Chapter", index.toString(), query = mapOf("tag" to tag, "maxWidth" to maxWidth, "quality" to 80))
    }

    override suspend fun libraryFilters(libraryId: String?, types: List<ItemKind>): dev.raven.core.model.LibraryFilters {
        val f = get(
            "Items", "Filters",
            query = mapOf("userId" to userId, "parentId" to libraryId, "includeItemTypes" to types.mapNotNull(::itemTypeName).joinToString(",").ifEmpty { null }),
        ).decode<QueryFiltersLegacyDto>()
        return dev.raven.core.model.LibraryFilters(
            genres = f.genres.orEmpty().sortedBy { it.lowercase() },
            years = f.years.orEmpty().sortedDescending(),
            officialRatings = f.officialRatings.orEmpty(),
            tags = f.tags.orEmpty().sortedBy { it.lowercase() },
        )
    }

    override suspend fun tagCounts(libraryId: String?, types: List<ItemKind>, sample: Int): Map<String, Int> = items(
        "Items",
        kind = dev.raven.core.cache.AnswerKind.SEARCH,
        query = mapOf(
            "userId" to userId, "parentId" to libraryId, "recursive" to true,
            "includeItemTypes" to types.mapNotNull(::itemTypeName).joinToString(",").ifEmpty { null },
            "fields" to "Tags", "limit" to sample,
            "enableImages" to false, "enableUserData" to false, "enableTotalRecordCount" to false,
        ),
    ).flatMap { it.tags.distinct() }.groupingBy { it }.eachCount()

    override suspend fun showsMissingEpisodes(): Boolean =
        runCatching { (get("Users", "Me").decode<JsonObject>()["Configuration"] as? JsonObject)?.get("DisplayMissingEpisodes")?.let { (it as JsonPrimitive).content == "true" } }.getOrNull() ?: false

    override suspend fun setShowMissingEpisodes(show: Boolean) {
        // Round-trip the account's own settings, changing only this one.
        val config = get("Users", "Me").decode<JsonObject>()["Configuration"] as? JsonObject ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("account_settings_missing"))
        post<JsonObject>("Users", "Configuration", body = JsonObject(config + ("DisplayMissingEpisodes" to JsonPrimitive(show))), query = mapOf("userId" to userId))
    }

    override suspend fun searchHints(query: String): SearchResults {
        val term = query.trim()
        if (term.isEmpty()) return SearchResults()
        val hintQuery = mapOf(
            "searchTerm" to term, "userId" to userId, "limit" to 40,
            "includeItemTypes" to "Movie,Series,Episode,BoxSet,Playlist,Person",
            "includePeople" to true, "includeMedia" to true,
        )
        val hints = shared(dev.raven.core.cache.AnswerKind.SEARCH, arrayOf("Search", "Hints"), hintQuery) {
            get("Search", "Hints", query = hintQuery).decode<SearchHintResultDto>().searchHints
        }
        val hinted = hints.filter { it.type != "Person" }.mapNotNull { h ->
            val id = h.id ?: h.itemId ?: return@mapNotNull null
            MediaItem(
                id = normalizeId(id),
                name = h.name.orEmpty(),
                kind = itemKind(h.type),
                productionYear = h.productionYear,
                seriesName = h.series,
                seasonNumber = h.parentIndexNumber,
                indexNumber = h.indexNumber,
                images = ItemImages(primary = h.primaryImageTag, thumb = h.thumbImageTag, backdrops = listOfNotNull(h.backdropImageTag?.takeIf { h.backdropImageItemId == null })),
            )
        }
        // Hints say nothing of a playlist's marks: the few there are, looked up.
        val lists = hinted.filter { it.kind == ItemKind.PLAYLIST }.map { it.id }
        val copies = if (lists.isEmpty()) emptySet() else runCatching {
            get("Items", query = mapOf("ids" to dashless(lists), "fields" to "ProviderIds", "enableUserData" to false, "enableImages" to false, "enableTotalRecordCount" to false))
                .decode<QueryResultDto<ItemDto>>().items.filter { it.providerIds?.get(GROUP_COPY) != null }.map { normalizeId(it.id) }.toSet()
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault(emptySet())
        // Hints carry no age rating: with titles hidden here, only those the full lookup still shows.
        val items = (if (hidden == null || hinted.isEmpty()) hinted else {
            val kept = cardsFor(hinted.map { it.id }).map { it.id }.toSet()
            hinted.filter { it.id in kept || it.kind == ItemKind.PLAYLIST }
        }).filter { it.id !in copies }
        val people = hints.filter { it.type == "Person" }.mapNotNull { h -> (h.id ?: h.itemId)?.let { Person(normalizeId(it), h.name.orEmpty(), null, h.primaryImageTag) } }
        return SearchResults(
            movies = items.filter { it.kind == ItemKind.MOVIE },
            shows = items.filter { it.kind == ItemKind.SERIES },
            episodes = items.filter { it.kind == ItemKind.EPISODE },
            collections = items.filter { it.kind == ItemKind.BOX_SET },
            playlists = items.filter { it.kind == ItemKind.PLAYLIST },
            people = people,
        )
    }

    override suspend fun findTitles(term: String, kinds: List<ItemKind>, limit: Int): List<MediaItem> {
        val t = term.trim()
        val types = kinds.mapNotNull(::itemTypeName)
        if (t.isEmpty() || types.isEmpty()) return emptyList()
        return items(
            "Items",
            query = mapOf(
                "searchTerm" to t, "recursive" to true, "includeItemTypes" to types.joinToString(","),
                "limit" to limit, "fields" to "PrimaryImageAspectRatio", "enableTotalRecordCount" to false,
            ),
        )
    }

    override suspend fun recentlyWatched(limit: Int): List<MediaItem> {
        val played = items(
            "Items",
            query = mapOf(
                "recursive" to true, "includeItemTypes" to "Episode,Movie",
                "sortBy" to "DatePlayed", "sortOrder" to "Descending",
                "limit" to limit * 5, "enableTotalRecordCount" to false,
            ),
        ).filter { it.user.lastPlayedMs != null }
        // Each show once, where its latest episode puts it.
        val order = played.mapNotNull { if (it.kind == ItemKind.EPISODE) it.seriesId else it.id }.distinct().take(limit)
        val films = played.filter { it.kind == ItemKind.MOVIE }.associateBy { it.id }
        val showIds = order.filter { it !in films }
        val shows = if (showIds.isEmpty()) emptyMap() else items(
            "Items",
            query = mapOf("ids" to showIds.joinToString(",") { it.replace("-", "") }, "enableTotalRecordCount" to false),
        ).associateBy { it.id }
        return order.mapNotNull { films[it] ?: shows[it] }
    }

    override suspend fun search(query: String, areas: Set<dev.raven.core.search.SearchArea>): SearchResults = coroutineScope {
        val term = query.trim()
        if (term.isEmpty()) return@coroutineScope SearchResults()
        fun find(types: String, limit: Int) = async {
            items(
                "Items",
                kind = dev.raven.core.cache.AnswerKind.SEARCH,
                query = mapOf(
                    "searchTerm" to term,
                    "recursive" to true,
                    "includeItemTypes" to types,
                    "limit" to limit,
                    "fields" to "PrimaryImageAspectRatio",
                    "enableTotalRecordCount" to false,
                ),
            )
        }
        val items = find("Movie,Series,Episode,BoxSet,Playlist", 60)
        // The user's other libraries, each kind in its own request so a common word's many songs
        // don't push out the albums: asked only for the areas the user has.
        val other = areas.flatMap { it.kinds }.mapNotNull(::itemTypeName)
        val others = if (other.isEmpty()) null else find(other.joinToString(","), 60)
        val songs = if (dev.raven.core.search.SearchArea.MUSIC in areas) find("Audio", 50) else null
        // People come with the quick matches (asked first, and kept): no search of its own.
        val people = async { runCatching { searchHints(term).people }.getOrDefault(emptyList()) }
        val found = items.await()
        val more = others?.let { runCatching { it.await() }.getOrDefault(emptyList()) }.orEmpty()
        SearchResults(
            movies = found.filter { it.kind == ItemKind.MOVIE },
            shows = found.filter { it.kind == ItemKind.SERIES },
            episodes = found.filter { it.kind == ItemKind.EPISODE },
            collections = found.filter { it.kind == ItemKind.BOX_SET },
            playlists = found.filter { it.kind == ItemKind.PLAYLIST },
            people = people.await(),
            artists = more.filter { it.kind == ItemKind.MUSIC_ARTIST },
            albums = more.filter { it.kind == ItemKind.MUSIC_ALBUM },
            audiobooks = more.filter { it.kind == ItemKind.AUDIOBOOK },
            books = more.filter { it.kind == ItemKind.BOOK },
            videos = more.filter { it.kind == ItemKind.VIDEO || it.kind == ItemKind.MUSIC_VIDEO },
            channels = more.filter { it.kind == ItemKind.TV_CHANNEL },
            songs = songs?.let { runCatching { it.await() }.getOrDefault(emptyList()) }.orEmpty().filter { it.kind == ItemKind.AUDIO },
        )
    }

    override suspend fun closeMatches(query: String): dev.raven.core.search.CloseMatches {
        val term = query.trim()
        if (term.length < dev.raven.core.search.CloseMatches.MIN_QUERY || !companionHas(dev.raven.core.search.CloseMatches.FEATURE)) return dev.raven.core.search.CloseMatches()
        val asked = mapOf("query" to term)
        val close = shared(dev.raven.core.cache.AnswerKind.SEARCH, arrayOf("Raven", "Search", "Close"), asked) {
            get("Raven", "Search", "Close", query = asked).decode<CloseMatchesDto>()
        }
        return dev.raven.core.search.CloseMatches(
            // As cards: what's hidden here (a child's limits, locked titles) is left out as everywhere.
            cardsFor(close.titles.map(::normalizeId)),
            close.people.map { Person(normalizeId(it.id), it.name, null, it.imageTag) },
        )
    }

    override suspend fun itemsWithPerson(personId: String): List<MediaItem> = items(
        "Items",
        query = mapOf(
            "personIds" to personId,
            "recursive" to true,
            "includeItemTypes" to "Movie,Series",
            "sortBy" to "PremiereDate,SortName",
            "sortOrder" to "Descending,Ascending",
            "fields" to ROW_FIELDS,
            "limit" to 100,
        ),
    )

    // ---- Player extras ----

    override suspend fun mediaSegments(itemId: String): List<MediaSegment> = runCatching {
        get("MediaSegments", itemId).decode<QueryResultDto<MediaSegmentDto>>().items.map { s ->
            val kind = when (s.type) {
                "Intro" -> SegmentKind.INTRO
                "Outro" -> SegmentKind.OUTRO
                "Recap" -> SegmentKind.RECAP
                "Preview" -> SegmentKind.PREVIEW
                "Commercial" -> SegmentKind.COMMERCIAL
                else -> SegmentKind.UNKNOWN
            }
            MediaSegment(kind, s.startTicks.ticksToMs(), s.endTicks.ticksToMs())
        }.sortedBy { it.startMs }
    }.getOrDefault(emptyList())

    override suspend fun trickplay(itemId: String, mediaSourceId: String?): TrickplayInfo? = runCatching {
        val bySource = get("Items", itemId).decode<ItemDto>().trickplay ?: return null
        val wanted = mediaSourceId?.replace("-", "")
        val (sourceId, sizes) = bySource.entries.firstOrNull { it.key.replace("-", "").equals(wanted, ignoreCase = true) }?.toPair()
            ?: bySource.entries.firstOrNull()?.toPair() ?: return null
        // The smallest size that still looks sharp in a phone's scrubbing preview.
        val info = sizes.values.filter { it.width >= TRICKPLAY_MIN_WIDTH }.minByOrNull { it.width } ?: sizes.values.maxByOrNull { it.width } ?: return null
        TrickplayInfo(info.width, info.height, info.tileWidth, info.tileHeight, info.thumbnailCount, info.interval.toLong(), sourceId)
    }.getOrNull()

    override fun userImageUrl(userId: String, fresh: String): String =
        url("UserImage", query = mapOf("userId" to userId, "tag" to fresh))

    override fun trickplaySheetUrl(itemId: String, info: TrickplayInfo, sheet: Int): String =
        url("Videos", itemId, "Trickplay", info.width.toString(), "$sheet.jpg", query = mapOf("mediaSourceId" to info.mediaSourceId))

    override suspend fun stillUrl(itemId: String, atMs: Long, width: Int): String? =
        if (companionHas("stills")) url("Raven", "Stills", itemId, query = mapOf("at" to atMs, "width" to width)) else null

    override suspend fun keptStills(itemId: String): List<Long> =
        if (companionHas("keptstills")) get("Raven", "Stills", itemId, "Kept").decode() else emptyList()

    // ---- Downloads ----

    override suspend fun mediaSource(itemId: String): MediaSource =
        get("Items", itemId).decode<ItemDto>().mediaSources?.firstOrNull()?.toMediaSource() ?: throw dev.raven.core.words.WordsException(dev.raven.core.words.words("play_no_media"))

    override fun downloadUrl(itemId: String, source: MediaSource, transcode: TranscodeSpec?, audioIndex: Int?, sessionId: String, burnInSubtitle: Int?): String {
        // The original file, with range support so interrupted downloads resume. Honours the
        // user's "allow media downloading" permission on the server.
        if (transcode == null) return url("Items", itemId, "Download")
        return url(
            "Videos", itemId, "stream.mp4",
            query = mapOf(
                "static" to false,
                "mediaSourceId" to source.id,
                "playSessionId" to sessionId,
                "deviceId" to identity.deviceId,
                "videoCodec" to transcode.videoCodec,
                "audioCodec" to "aac",
                "videoBitRate" to transcode.videoBitrate,
                "audioBitRate" to transcode.audioBitrate,
                "audioChannels" to transcode.audioChannels,
                "maxWidth" to transcode.maxWidth,
                "maxHeight" to transcode.maxHeight,
                "audioStreamIndex" to audioIndex,
                // Drawn into the picture by the server (libass for ASS: fonts and effects kept).
                "subtitleStreamIndex" to burnInSubtitle,
                "subtitleMethod" to burnInSubtitle?.let { "Encode" },
            ),
        )
    }

    override fun attachmentUrl(itemId: String, source: MediaSource, index: Int): String =
        url("Videos", itemId, source.id ?: itemId, "Attachments", index.toString())

    override fun subtitleFileUrl(itemId: String, source: MediaSource, streamIndex: Int, format: String): String =
        url("Videos", itemId, source.id ?: itemId, "Subtitles", streamIndex.toString(), "Stream.$format")

    override suspend fun subtitleText(itemId: String, source: MediaSource, streamIndex: Int, format: String): String =
        http.get(subtitleFileUrl(itemId, source, streamIndex, format)) { auth() }.bodyAsText()

    @OptIn(ExperimentalTime::class)
    override suspend fun userData(itemId: String): RemoteUserData {
        val data = get("UserItems", itemId, "UserData").decode<UserDataDto>()
        return RemoteUserData(
            played = data.played,
            positionMs = data.playbackPositionTicks.ticksToMs(),
            lastPlayedMs = data.lastPlayedDate?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() },
            playCount = data.playCount ?: 0,
        )
    }

    @OptIn(ExperimentalTime::class)
    override suspend fun saveUserData(itemId: String, positionMs: Long, played: Boolean, playedAtMs: Long) {
        post<UpdateUserDataDto>(
            "UserItems", itemId, "UserData",
            body = UpdateUserDataDto(positionMs.msToTicks(), played, Instant.fromEpochMilliseconds(playedAtMs).toString()),
        )
    }

    private fun absoluteUrl(path: String) = if (path.startsWith("http")) path else base().trimEnd('/') + path

    private fun transcodeReasons(url: String): List<String> =
        Regex("[?&]TranscodeReasons=([^&]+)", RegexOption.IGNORE_CASE).find(url)?.groupValues?.get(1)
            ?.replace("%2C", ",", ignoreCase = true)
            ?.split(',')?.filter(String::isNotBlank).orEmpty()

    private fun startInfo(plan: PlaybackPlan, positionMs: Long, isPaused: Boolean) =
        PlaybackStartDto(
            plan.itemId, plan.playSessionId, plan.mediaSourceId, positionMs.msToTicks(), isPaused = isPaused, playMethod = plan.method.wire(),
            audioStreamIndex = plan.audioIndex, subtitleStreamIndex = plan.subtitleIndex,
        )

    override suspend fun reportStart(plan: PlaybackPlan, positionMs: Long) {
        sayApartAgain(plan.itemId)
        runCatching { post<PlaybackStartDto>("Sessions", "Playing", body = startInfo(plan, positionMs, false)) }
    }

    override suspend fun reportProgress(plan: PlaybackPlan, positionMs: Long, isPaused: Boolean) {
        sayApartAgain(plan.itemId)
        runCatching { post<PlaybackStartDto>("Sessions", "Playing", "Progress", body = startInfo(plan, positionMs, isPaused)) }
    }

    override suspend fun keepOwnState(itemId: String, playlistId: String, givenBefore: dev.raven.core.model.UserState) {
        val before = ownBefore(itemId, givenBefore)
        // The Companion puts it back (and moves the record on) when the server says it stopped, even
        // with this app closed; else this app does, after its own stop report.
        val rewatch = dev.raven.core.playlists.PlaylistRuns.isRewatch(playlistId)
        // Seen for the first time, in a rewatch: the user's own too, so there's nothing to put back.
        val counts = rewatch && !before.played
        val byServer = countsSittings(playlistId) && runCatching {
            val body = sittingBody(itemId, playlistId, before)
            sayApart(itemId) { post<PlaylistSittingDto>("Raven", "Playlists", "Sitting", body = body) }
        }.isSuccess
        countsForBoth.update { if (byServer && counts) it + itemId else it - itemId }
        if (counts) {
            serverKept.update { it - itemId }
            ownKept.update { it - itemId }
        } else if (byServer) {
            serverKept.update { it + (itemId to before) }
            ownKept.update { it - itemId }
        } else {
            ownKept.update { it + (itemId to before) }
        }
    }

    /** Whether the Companion counts sittings of [run] itself. */
    private suspend fun countsSittings(run: String) =
        companionHas(
            when {
                dev.raven.core.playlists.PlaylistRuns.isListed(run) -> dev.raven.core.playlists.Watchlists.FEATURE
                dev.raven.core.playlists.PlaylistRuns.isRewatch(run) -> dev.raven.core.playlists.Rewatches.FEATURE
                else -> PLAYLIST_RECORDS
            },
        )

    private fun sittingBody(itemId: String, run: String, before: dev.raven.core.model.UserState) = PlaylistSittingDto(
        dashless(listOf(itemId)), dashless(listOf(dev.raven.core.playlists.PlaylistRuns.playlist(run))),
        OwnStateDto(before.played, before.positionMs, before.playCount, before.lastPlayedMs),
        dev.raven.core.playlists.PlaylistRuns.isBroadcast(run), dev.raven.core.playlists.PlaylistRuns.isRewatch(run),
        dev.raven.core.playlists.PlaylistRuns.listKey(run),
    )

    override suspend fun sittingElsewhere(itemId: String, playlistId: String, before: dev.raven.core.model.UserState): Boolean {
        if (!countsSittings(playlistId)) return false
        post<PlaylistSittingDto>("Raven", "Playlists", "Sitting", body = sittingBody(itemId, playlistId, before))
        return true
    }

    override suspend fun keepChannelState(itemId: String, channelId: String, givenBefore: dev.raven.core.model.UserState) {
        if (!companionHas(dev.raven.core.channels.ChannelsPlugin.AUTOMATIC)) return
        val before = ownBefore(itemId, givenBefore)
        runCatching {
            val body = ChannelSittingDto(dashless(listOf(itemId)), channelId, OwnStateDto(before.played, before.positionMs, before.playCount, before.lastPlayedMs))
            sayApart(itemId) { post<ChannelSittingDto>("Raven", "Channels", "Sitting", body = body) }
        }.onSuccess {
            serverKept.update { it + (itemId to before) }
            ownKept.update { it - itemId }
        }
    }

    override suspend fun startWatchTiming(minutes: Int): dev.raven.core.diagnostics.WatchTimingReport =
        post<Unit>("Raven", "WatchTiming", "Start", query = mapOf("minutes" to minutes)).decode<WatchTimingDto>().toReport()

    override suspend fun watchLog(days: Int, limit: Int): List<dev.raven.core.diagnostics.WatchLogEntry> =
        get("Raven", "WatchLog", query = mapOf("days" to days, "limit" to limit)).decode<List<WatchLogLineDto>>().map { it.toEntry() }

    override suspend fun marksCopies(): dev.raven.core.diagnostics.MarksCopies = get("Raven", "Marks").decode<MarksDto>().toModel()

    override suspend fun marksJob(): dev.raven.core.diagnostics.MarksJob? =
        get("Raven", "Marks", "Job").bodyAsText().takeIf { it.isNotBlank() }?.let { JellyfinJson.decodeFromString<MarksJobDto>(it).toModel() }

    override suspend fun lookAtMarks(copyId: String): dev.raven.core.diagnostics.MarksJob =
        post<Unit>("Raven", "Marks", copyId, "Look").decode<MarksJobDto>().toModel()

    override suspend fun restoreMarks(copyId: String): dev.raven.core.diagnostics.MarksJob =
        post<Unit>("Raven", "Marks", copyId, "Restore").decode<MarksJobDto>().toModel()

    override suspend fun handOverMarks(accountId: String): dev.raven.core.diagnostics.MarksCopies =
        post<Unit>("Raven", "Marks", "Left", accountId.replace("-", ""), "HandOver").decode<MarksDto>().toModel()

    override suspend fun watchTimingReport(): dev.raven.core.diagnostics.WatchTimingReport? = try {
        if (!companionHas(dev.raven.core.diagnostics.WatchTiming.FEATURE)) null
        else get("Raven", "WatchTiming").decode<WatchTimingDto>().toReport()
    } catch (e: io.ktor.client.plugins.ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound || e.response.status == HttpStatusCode.Forbidden) null else throw e
    }

    override suspend fun stopWatchTiming() {
        runCatching { post<Unit>("Raven", "WatchTiming", "Stop") }
    }

    override suspend fun keepsPlaylistRecords(): Boolean = companionHas(PLAYLIST_RECORDS)

    override suspend fun keepsRewatches(): Boolean = companionHas(PLAYLIST_RECORDS) && companionHas(dev.raven.core.playlists.Rewatches.FEATURE)

    override suspend fun keepsWatchlists(): Boolean = companionHas(PLAYLIST_RECORDS) && companionHas(dev.raven.core.playlists.Watchlists.FEATURE)

    override suspend fun removeRecord(run: String) {
        try {
            http.delete(url("Raven", "Playlists", "Records", dashless(listOf(dev.raven.core.playlists.PlaylistRuns.playlist(run))), query = runOf(run))) { auth() }
        } catch (e: ClientRequestException) {
            // Gone already (stopped, or taken off the list, on another device).
            if (e.response.status != HttpStatusCode.NotFound) throw e
        }
    }

    /** Which of the user's records of one title is meant. */
    private fun runOf(run: String): Map<String, Any?> = mapOf(
        "broadcast" to dev.raven.core.playlists.PlaylistRuns.isBroadcast(run),
        "rewatch" to dev.raven.core.playlists.PlaylistRuns.isRewatch(run).takeIf { it },
        "list" to dev.raven.core.playlists.PlaylistRuns.listKey(run),
    )

    override suspend fun playlistRecords(): List<dev.raven.core.playlists.PlaylistRecord> =
        get("Raven", "Playlists", "Records").decode<List<PlaylistRecordDto>>().map { it.toRecord() }

    override suspend fun playlistRecord(playlistId: String): dev.raven.core.playlists.PlaylistRecord? = try {
        get("Raven", "Playlists", "Records", dashless(listOf(dev.raven.core.playlists.PlaylistRuns.playlist(playlistId))), query = runOf(playlistId)).decode<PlaylistRecordDto>().toRecord(playlistId)
    } catch (e: io.ktor.client.plugins.ClientRequestException) {
        if (e.response.status == HttpStatusCode.NotFound) null else throw e
    }

    override suspend fun putPlaylistRecord(record: dev.raven.core.playlists.PlaylistRecord): dev.raven.core.playlists.PlaylistRecord =
        http.put(url("Raven", "Playlists", "Records", dashless(listOf(dev.raven.core.playlists.PlaylistRuns.playlist(record.playlistId))), query = runOf(record.playlistId))) {
            auth()
            contentType(ContentType.Application.Json)
            setBody(
                PlaylistRecordDto(
                    watched = record.watched.map { dashless(listOf(it)) },
                    resume = record.resume.mapKeys { dashless(listOf(it.key)) },
                    lastId = record.lastId?.let { dashless(listOf(it)) },
                    lastAtMs = record.lastAtMs,
                    startYear = record.startYear,
                ),
            )
        }.decode<PlaylistRecordDto>().toRecord(record.playlistId)

    override suspend fun broadcastSchedule(titleId: String, startYear: Int): dev.raven.core.playlists.BroadcastSchedule? {
        if (!companionHas(dev.raven.core.playlists.BroadcastSchedule.FEATURE)) return null
        val s = get("Raven", "Playlists", dashless(listOf(dev.raven.core.playlists.PlaylistRuns.playlist(titleId))), "Broadcast", query = mapOf("year" to startYear)).decode<BroadcastDto>()
        return dev.raven.core.playlists.BroadcastSchedule(
            titleId, startYear, s.parts.map { dev.raven.core.playlists.BroadcastPart(normalizeId(it.id), it.day, it.aired) }, s.suits,
        )
    }

    /** Until when the Watch Order Playlists plugin isn't asked again, by account: it answered that it isn't there. */
    private var noGuidesUntil: Pair<String?, kotlin.time.TimeMark>? = null

    override suspend fun playlistGuides(): List<dev.raven.core.playlists.PlaylistGuide> {
        val account = accountKey
        // The Companion keeps the watch orders itself, unless the plugin that used to is still installed.
        if (companionHas(dev.raven.core.playlists.PlaylistGuide.FEATURE)) return get("Raven", "WatchOrders", "Guides").decode<List<PlaylistGuideDto>>().map { it.toGuide() }
        if (noGuidesUntil?.let { it.first == account && !it.second.hasPassedNow() } == true) return emptyList()
        return try {
            get("WatchOrder", "Guides").decode<List<PlaylistGuideDto>>().map { it.toGuide() }
        } catch (e: io.ktor.client.plugins.ClientRequestException) {
            if (e.response.status != HttpStatusCode.NotFound) throw e
            noGuidesUntil = account to (kotlin.time.TimeSource.Monotonic.markNow() + kotlin.time.Duration.parse("10m"))
            emptyList()
        }
    }

    private val orders by lazy { JellyfinWatchOrders(this) }

    override suspend fun watchOrders(collectionId: String?) = orders.watchOrders(collectionId)
    override suspend fun followOrder(id: String, on: Boolean) = orders.followOrder(id, on)
    override suspend fun ordersStartAtNext() = orders.ordersStartAtNext()
    override suspend fun setOrdersStartAtNext(on: Boolean) = orders.setOrdersStartAtNext(on)
    override suspend fun watchOrderAdmin() = orders.watchOrderAdmin()
    override suspend fun setWatchOrdersOn(on: Boolean) = orders.setWatchOrdersOn(on)
    override suspend fun markOrder(id: String, recommended: Boolean?, showMissing: Boolean?) = orders.markOrder(id, recommended, showMissing)
    override suspend fun watchOrderDetail(id: String) = orders.watchOrderDetail(id)
    override suspend fun nameListedShow(listed: String, here: String?) = orders.nameListedShow(listed, here)
    override suspend fun ownList(id: String) = orders.ownList(id)
    override suspend fun saveOwnList(list: dev.raven.core.playlists.OwnList) = orders.saveOwnList(list)
    override suspend fun deleteOwnList(id: String) = orders.deleteOwnList(id)
    override suspend fun listTitles(term: String) = orders.listTitles(term)
    override suspend fun listFromPlaylist(playlistId: String) = orders.listFromPlaylist(playlistId)

    /** The Companion made, changed or deleted playlists of the user's ([id]: only that one). */
    internal suspend fun playlistsChanged(id: String?) {
        listChanged(id ?: "includeItemTypes=Playlist")
        if (id == null) answers.forget { key, _ -> key.contains("Playlists", ignoreCase = true) }
        listsListener?.invoke()
    }

    /** What the Companion offers may have changed: asked again. */
    internal fun companionChanged() { companionFeatures = null }

    override val playStops: kotlinx.coroutines.flow.Flow<dev.raven.core.model.PlayStop> get() = stopped

    private val stopped = kotlinx.coroutines.flow.MutableSharedFlow<dev.raven.core.model.PlayStop>(extraBufferCapacity = 16)

    /** Watched/Unwatched pressed here lately (played, when), for a playback counted apart starting meanwhile. */
    private val pressed = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Pair<Boolean, Long>>>(emptyMap())

    /** The user's own state to put back after a playback counted apart, [given] being what the player was handed. */
    private fun ownBefore(itemId: String, given: dev.raven.core.model.UserState): dev.raven.core.model.UserState {
        val now = clock()
        putBack.update { m -> m.filterValues { now - it.second < PRESS_KEPT_MS } }
        // Left and started again: [given] may have been read before the user's own state was back, and hold
        // where the group had got to. What was put back is the user's own.
        return withRecentPress(itemId, groupPlays.value[itemId] ?: putBack.value[itemId]?.first ?: given)
    }

    /** The user's own state put back for titles whose playback counted apart has just stopped, and when. */
    private val putBack = kotlinx.coroutines.flow.MutableStateFlow<Map<String, Pair<dev.raven.core.model.UserState, Long>>>(emptyMap())

    /** The last stop still on its way for each title. */
    private val stopping = kotlinx.coroutines.flow.MutableStateFlow<Map<String, kotlinx.coroutines.Job>>(emptyMap())

    /**
     * [before] for a playback counted apart (a group's, a playlist's), with a Watched/Unwatched pressed
     * here in the last minute laid over it: the state read before the press reached the server would
     * otherwise be put back when that playback stops, undoing the press.
     */
    private fun withRecentPress(itemId: String, before: dev.raven.core.model.UserState): dev.raven.core.model.UserState {
        val now = clock()
        pressed.update { m -> m.filterValues { now - it.second < PRESS_KEPT_MS } }
        val (played, _) = pressed.value[itemId] ?: return before
        return if (before.played == played && before.positionMs == 0L) before else before.marked(played, now)
    }

    /** Titles playing as a playlist sitting the Companion keeps, with the user's own state from before (it puts it back as they stop). */
    private val serverKept = kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.raven.core.model.UserState>>(emptyMap())

    /** Titles playing in a rewatch that the user hadn't watched: the Companion moves the rewatch on, and Jellyfin keeps the user's own. */
    private val countsForBoth = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

    /** Titles playing as a playlist sitting, with the user's own state from before (put back here when they stop). */
    private val ownKept = kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.raven.core.model.UserState>>(emptyMap())

    /** What was said to the Companion for a playback counted apart (a group's, a playlist's, a channel's), to be said again when it may have been lost. */
    private class SaidApart(val at: Long, val lost: Boolean, val say: suspend () -> Unit)

    /** The playbacks counted apart, by title, with when the server last heard of each. */
    private val saidApart = kotlinx.coroutines.flow.MutableStateFlow<Map<String, SaidApart>>(emptyMap())

    /** [say]s who a playback of [itemId] is for; one that couldn't be sent is sent again with the next progress report. */
    private suspend fun sayApart(itemId: String, say: suspend () -> Unit) {
        saidApart.update { it + (itemId to SaidApart(clock(), lost = true, say)) }
        try {
            // Left and started again at once: the first playback's stop is dealt with before the second is said,
            // else that stop is taken for the second's and its real end counts as the user's own.
            kotlinx.coroutines.withTimeoutOrNull(STOP_WAIT_MS) { stopping.value[itemId]?.join() }
            say()
        } catch (e: ClientRequestException) {
            // Refused: saying it again changes nothing.
            saidApart.update { it - itemId }
            throw e
        }
        saidApart.update { m -> if (m[itemId]?.say === say) m + (itemId to SaidApart(clock(), lost = false, say)) else m }
    }

    /**
     * Before a report of [itemId] playing: who it's for is said again when it never arrived, or when the
     * server hasn't heard from this playback for a while. Jellyfin ends a paused playback it hears nothing
     * of for five minutes (the device asleep), and the Companion lets go of it with that; carried on
     * from there, its end would be the user's own.
     */
    private suspend fun sayApartAgain(itemId: String) {
        val said = saidApart.value[itemId] ?: return
        if (clock() - said.at >= (if (said.lost) SAY_AGAIN_MS else SILENT_MS)) runCatching { sayApart(itemId, said.say) }
        else saidApart.update { m -> if (m[itemId] === said) m + (itemId to SaidApart(clock(), lost = false, said.say)) else m }
    }

    override fun reportStopped(plan: PlaybackPlan, positionMs: Long, goesOn: Boolean) {
        val id = plan.itemId
        val group = groupPlays.value[id]
        // A playlist sitting (never a group's): the Companion puts the user's own state back, else this app does after the stop.
        val served = serverKept.value[id]?.takeIf { group == null }
        val kept = ownKept.value[id]?.takeIf { group == null && served == null }
        val both = group == null && served == null && kept == null && id in countsForBoth.value
        val held = group != null || served != null || kept != null
        val said = saidApart.value[id]
        val earlier = stopping.value[id]
        // Let go of here and now, not once the stop is in: the title may be started again before then.
        if (!goesOn) {
            val own = group ?: served ?: kept
            putBack.update { if (own != null) it + (id to (own to clock())) else it - id }
            groupPlays.update { it - id }
            serverKept.update { it - id }
            ownKept.update { it - id }
            countsForBoth.update { it - id }
            saidApart.update { it - id }
        }
        val job = appScope.launch {
            // One stop of a title at a time, in order.
            earlier?.join()
            // A group play's or a kept sitting's own state is put back by the Companion just after the
            // server has marked it: listen for that before saying the stop is done.
            // Meanwhile the server's pushes for it (watched, then put back) aren't passed on.
            if (held) restoring.update { it + id }
            try {
                val restored = (group ?: served)?.let { before ->
                    async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        kotlinx.coroutines.withTimeoutOrNull(GROUP_RESTORE_WAIT_MS) {
                            pushed.first { e -> e.states[id]?.let { it.played == before.played && it.positionMs == before.positionMs } == true }
                        }
                    }
                }
                if (said != null && (said.lost || clock() - said.at >= SILENT_MS)) runCatching { said.say() }
                // Said first, so the Companion doesn't take this stop for the playback's end.
                if (goesOn && companionHas("groupplay")) runCatching { post<GoesOnDto>("Raven", "Partners", "GroupPlay", "GoesOn", body = GoesOnDto(dashless(listOf(id)))) }
                val sent = runCatching {
                    post<PlaybackStopDto>("Sessions", "Playing", "Stopped", body = PlaybackStopDto(id, plan.playSessionId, plan.mediaSourceId, positionMs.msToTicks()))
                }.isSuccess
                if (!sent) { restored?.cancel(); return@launch }
                restored?.await()
                if (kept != null) {
                    runCatching {
                        post<UpdateUserDataDto>(
                            "UserItems", id, "UserData",
                            body = UpdateUserDataDto(kept.positionMs.msToTicks(), kept.played, kept.lastPlayedMs?.let { Instant.fromEpochMilliseconds(it).toString() }),
                        )
                    }
                }
                if (!goesOn) stopped.tryEmit(dev.raven.core.model.PlayStop(id, positionMs, forGroup = group != null, recordedByServer = served != null || both))
            } finally {
                if (held) restoring.update { it - id }
            }
            watchStateFromServer(listOf(id))
        }
        stops.update { it + job }
        stopping.update { it + (id to job) }
        job.invokeOnCompletion {
            stops.update { s -> s - job }
            stopping.update { m -> if (m[id] === job) m - id else m }
        }
    }

    override suspend fun stopsSettled() {
        kotlinx.coroutines.withTimeoutOrNull(STOPS_SETTLE_MS) { stops.value.forEach { it.join() } }
    }

    /** Every watch-state push from the server, as it came (a group play's stop listens for its state put back). */
    private val pushed = kotlinx.coroutines.flow.MutableSharedFlow<ServerEvent.UserDataChanged>(extraBufferCapacity = 16)

    /** Titles whose group play just stopped, their own state not yet put back: the server's pushes for them wait. */
    private val restoring = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())

    /** [e] without the titles whose own state is being put back; null when nothing's left of it. */
    private fun withoutRestoring(e: ServerEvent.UserDataChanged): ServerEvent.UserDataChanged? {
        val held = restoring.value
        if (held.isEmpty() || e.itemIds.none { it in held }) return e
        val ids = e.itemIds.filterNot { it in held }
        return if (ids.isEmpty()) null else ServerEvent.UserDataChanged(ids, e.states - held)
    }

    /** "Stopped" reports on their way. */
    private val stops = kotlinx.coroutines.flow.MutableStateFlow<Set<kotlinx.coroutines.Job>>(emptySet())

    /** Titles playing for a group, with the user's own state from before (put back when they stop). */
    private val groupPlays = kotlinx.coroutines.flow.MutableStateFlow<Map<String, dev.raven.core.model.UserState>>(emptyMap())

    /** Watch states said here from the server's own answer, and when: the server's push repeating one isn't said twice. */
    private val saidStates = mutableMapOf<String, Pair<dev.raven.core.model.UserState, Long>>()
    private enum class Repeat { ALL, WITH_HOLDERS, NO }
    private val saidLock = kotlinx.coroutines.sync.Mutex()

    /**
     * [ids]' watch state read from the server and said as a change, at once (its push comes a
     * moment later): marks and rows follow what the server now has, never what the app expects.
     */
    private suspend fun watchStateFromServer(ids: List<String>) {
        val states = runCatching { userStates(ids) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return
        say(states)
    }

    /**
     * [states] said as a change here at once (kept answers put right, pages told), and not again when the
     * server's push repeats them. Not [saved] yet (a press just made): only the marks show, and pages load
     * again when the server says it's saved.
     */
    private suspend fun say(states: Map<String, dev.raven.core.model.UserState>, saved: Boolean = true) {
        saidLock.withLock { val now = clock(); states.forEach { (k, v) -> if (saved) saidStates[k] = v to now else saidStates -= k } }
        watchStateChanged(states)
        watchFlow.emit(ServerEvent.UserDataChanged(states.keys.toList(), states, reload = saved))
    }

    /**
     * Whether the server's push [e] only repeats what was said here a moment ago: all of it, or with the
     * season, show or folder the title is in (the server sends those too; they carry a count of what's unwatched).
     */
    private suspend fun repeats(e: ServerEvent.UserDataChanged): Repeat = saidLock.withLock {
        val now = clock()
        saidStates.entries.removeAll { now - it.value.second > SAID_KEPT_MS }
        fun said(id: String) = saidStates[id]?.first?.let { s -> e.states[id]?.let { sameMarks(it, s) } } == true
        val rest = e.itemIds.filterNot(::said)
        when {
            e.itemIds.isEmpty() || rest.size == e.itemIds.size -> Repeat.NO
            rest.isEmpty() -> Repeat.ALL
            rest.all { e.states[it]?.unplayedCount != null } -> Repeat.WITH_HOLDERS
            else -> Repeat.NO
        }
    }

    private fun sameMarks(a: dev.raven.core.model.UserState, b: dev.raven.core.model.UserState) =
        a.played == b.played && a.positionMs == b.positionMs && a.isFavorite == b.isFavorite && a.unplayedCount == b.unplayedCount

    internal companion object {
        /** A playlist rename is sent at most this many times (see [renamePlaylist]), this far apart. */
        const val RENAME_TRIES = 2
        const val RENAME_RETRY_MS = 1_500L

        const val PREFS_CLIENT = "raven"
        /** Request parts that make a list's titles follow watch state. */
        val WATCH_STATE_FILTERS = listOf("IsPlayed", "IsUnplayed", "IsResumable", "IsFavorite", "DatePlayed", "isPlayed=", "isFavorite=")

        /** The longest a page reloading waits for "stopped" reports on their way (`stopsSettled`). */
        const val STOPS_SETTLE_MS = 3_000L

        /** How long a group play's stop waits for the Companion to put the user's own state back. */
        /** This long without a report (Jellyfin ends a paused playback after five minutes), who a playback is for is said again. */
        private const val SILENT_MS = 4 * 60_000L

        /** One that hasn't arrived after this long is said again with the next report. */
        private const val SAY_AGAIN_MS = 10_000L

        /** The longest a playback waits for the same title's last stop before it's said who it's for. */
        private const val STOP_WAIT_MS = 10_000L
        const val GROUP_RESTORE_WAIT_MS = 2_500L
        /** The Companion keeps playlists' own records and sittings (POST /Raven/Playlists/Sitting). */
        const val PLAYLIST_RECORDS = "playlistrecords"
        /** Recommended and breaks, set by admins (GET/PUT /Raven/Playlists/Guides). */
        /** The Companion answers Watched/Unwatched at once and saves them a moment later (POST /Raven/Watched). */
        const val WATCHED_QUEUE = "watchedqueue"
        /** How long a press is laid over the state kept for a playback counted apart. */
        const val PRESS_KEPT_MS = 60_000L
        /**
         * How long the server's word that a press was saved is waited for before looking for it, each time:
         * its push normally comes within a second; without a live connection the first look finds it.
         */
        val PRESS_LOOKS_MS = listOf(3_000L, 7_000L, 20_000L)

        /** How long a state said here stops the server's push of the same one being said again. */
        const val SAID_KEPT_MS = 5_000L

        /** The most episodes the calendar reads at once. */
        const val COMING_UP_LIMIT = 500

        /** How long the rows reuse the latest read of the user's groups (`featuresAndPartners`). */
        const val TOGETHER_KEPT_MS = 30_000L

        /** How long stored preferences read are shared (`loadCustomPrefs`). */
        const val PREFS_KEPT_MS = 60_000L

        /** How long a lookup the server answered 404 to isn't asked again (`refused`). */
        const val REFUSED_MS = 30 * 60_000L

        /** How long the Companion plugin's feature list is trusted. */
        const val COMPANION_FEATURES_MS = 5 * 60_000L

        /** Specials' "airs before/after" come only when asked for (SpecialEpisodeNumbers): viewing order needs them. */
        val ALL_EPISODES = mapOf("enableUserData" to true, "fields" to "SpecialEpisodeNumbers")

        /** Lists that count every match unless told not to. */
        val COUNTING_LISTS = setOf("Items", "UserItems/Resume", "Shows/NextUp")

        /** Each request's tag, so the Companion plugin can time it under the app's own name. */
        const val QUERY_TAG_HEADER = "X-Raven-Query"
        const val LIST_PAGE = 500
        const val ROW_FIELDS = "Overview,PrimaryImageAspectRatio,Genres"
        const val PROBE_TIMEOUT_MS = 5_000L
        /** How long "Because you watched" is reused before it's worked out again. */
        /** "Because you watched" is kept a day: it barely changes, and finding it is costly for the server. */
        const val BECAUSE_TTL_MS = 24 * 60 * 60 * 1000L

        /** How long the library list kept on the device is used without asking (unless a library change is heard). */
        const val VIEWS_KEEP_MS = 30 * 60_000L

        /** The job that makes every library's "Latest in…" row on Home. */
        internal val LATEST_JOB = words("row_latest_job")
        /** A home server answers in well under a second; away from home this is what startup waits for it. */
        const val LOCAL_PROBE_TIMEOUT_MS = 1_200L

        /** How long a library's codec index is reused before it's read again. */
        const val CODEC_INDEX_TTL_MS = 15 * 60_000L
        const val HEALTH_PAGE = 500
        /** Items read per page for the playback overview (each carries its file's streams). */
        const val OVERVIEW_PAGE = 300
        /** Online databases a title counts as identified by. */
        val MATCH_PROVIDERS = setOf("tmdb", "imdb", "tvdb", "tvmaze", "tmdbcollection")
        const val CODEC_INDEX_PAGE = 1000
        const val TRICKPLAY_MIN_WIDTH = 240
        val WIDE_DEFAULT = RowDisplay(style = RowStyle.WIDE, showTitles = true)
    }
}

/** Jellyfin's type name for a kind Raven queries by. */
internal fun itemTypeName(kind: ItemKind): String? = when (kind) {
    ItemKind.MOVIE -> "Movie"
    ItemKind.SERIES -> "Series"
    ItemKind.EPISODE -> "Episode"
    ItemKind.BOX_SET -> "BoxSet"
    ItemKind.PLAYLIST -> "Playlist"
    ItemKind.BOOK -> "Book"
    ItemKind.AUDIOBOOK -> "AudioBook"
    ItemKind.VIDEO -> "Video"
    ItemKind.MUSIC_VIDEO -> "MusicVideo"
    ItemKind.MUSIC_ALBUM -> "MusicAlbum"
    ItemKind.AUDIO -> "Audio"
    ItemKind.MUSIC_ARTIST -> "MusicArtist"
    ItemKind.TV_CHANNEL -> "TvChannel"
    else -> null
}

/** Jellyfin /Items parameters for a saved search. */
/**
 * A list that asks for fields also asks for an admin's Custom rating, which the lock on grown-up
 * titles goes by first (`TitleLock.ownRating`): a few bytes, only for titles that have one.
 */
internal fun withCustomRating(query: Map<String, Any?>): Map<String, Any?> {
    val fields = query["fields"]?.toString() ?: return query
    return if (fields.split(',').any { it == "CustomRating" }) query else query + ("fields" to "$fields,CustomRating")
}

internal fun itemQueryParams(q: ItemQuery): Map<String, Any?> {
    val types = q.types.mapNotNull(::itemTypeName).ifEmpty { if (q.libraryId == null) listOf("Movie", "Series") else emptyList() }
    val sort = when (q.sort) {
        QuerySort.DATE_ADDED -> "DateCreated"
        QuerySort.RELEASE_DATE -> "PremiereDate"
        QuerySort.NAME -> "SortName"
        QuerySort.RATING -> "CommunityRating"
        QuerySort.CRITIC_RATING -> "CriticRating"
        QuerySort.RUNTIME -> "Runtime"
        QuerySort.DATE_PLAYED -> "DatePlayed"
        QuerySort.RANDOM -> "Random"
    }
    val filters = listOfNotNull(
        when (q.watched) {
            WatchFilter.UNWATCHED -> "IsUnplayed"
            WatchFilter.WATCHED -> "IsPlayed"
            WatchFilter.IN_PROGRESS -> "IsResumable"
            WatchFilter.ANY -> null
        },
        "IsFavorite".takeIf { q.favoritesOnly },
    )
    val years = if (q.yearFrom != null && q.yearTo != null && q.yearTo >= q.yearFrom && q.yearTo - q.yearFrom <= 200) (q.yearFrom..q.yearTo).joinToString(",") else null
    return mapOf(
        "parentId" to q.libraryId,
        "recursive" to true,
        "includeItemTypes" to types.joinToString(",").ifEmpty { null },
        // Jellyfin takes several genres, tags and studios separated by "|".
        "genres" to q.genres.joinToString("|").ifEmpty { null },
        "tags" to q.tags.joinToString("|").ifEmpty { null },
        "studios" to q.studios.joinToString("|").ifEmpty { null },
        "officialRatings" to q.officialRatings.joinToString("|").ifEmpty { null },
        "personIds" to q.personId,
        "nameStartsWithOrGreater" to q.nameFrom,
        "nameLessThan" to q.nameBefore,
        "years" to years,
        "minPremiereDate" to (if (years == null) q.yearFrom?.let { "$it-01-01T00:00:00Z" } else null),
        "maxPremiereDate" to (if (years == null) q.yearTo?.let { "$it-12-31T23:59:59Z" } else null),
        "minCommunityRating" to q.minRating,
        "filters" to filters.joinToString(",").ifEmpty { null },
        "isHd" to (if (q.resolution == ResolutionFilter.HD) true else null),
        "is4K" to (if (q.resolution == ResolutionFilter.UHD) true else null),
        // One order per sort field: Jellyfin 12.4 answers 400 when there are more orders than fields (a
        // random order has no SortName after it), which left every Random row and the movie night's deal empty.
        "sortBy" to if (q.sort == QuerySort.RANDOM) sort else "$sort,SortName",
        "sortOrder" to when {
            q.sort == QuerySort.RANDOM -> if (q.descending) "Descending" else "Ascending"
            q.descending -> "Descending,Ascending"
            else -> "Ascending,Ascending"
        },
        "limit" to q.limit,
        // SortName lets A–Z jumps check where each letter really starts.
        "fields" to "Overview,PrimaryImageAspectRatio,Genres,SortName,DateCreated,CustomRating",
        "enableTotalRecordCount" to false,
    )
}

/** What [JellyfinClient.itemById] asks for: what a details page shows (the single lookup gives everything). */
/** The Companion's mark on a watch group's own copy of a playlist (`JellyfinGroupCopies.GroupKey`). */
private const val GROUP_COPY = "RavenGroup"
private const val BY_ID_FIELDS = "Overview,Genres,Tags,ChildCount,PrimaryImageAspectRatio,People,Studios,ProviderIds"

/** System/Endpoint: whether the request came from the server's own network. */
@kotlinx.serialization.Serializable
internal data class EndPointInfoDto(val isLocal: Boolean = false, val isInNetwork: Boolean = false)
