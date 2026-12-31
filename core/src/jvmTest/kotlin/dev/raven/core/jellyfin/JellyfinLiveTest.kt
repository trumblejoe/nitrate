package dev.raven.core.jellyfin

import dev.raven.core.words.english
import dev.raven.core.downloads.DownloadManager
import dev.raven.core.downloads.DownloadQuality
import dev.raven.core.downloads.MemoryDownloadStore
import dev.raven.core.downloads.QueueResult
import dev.raven.core.model.ImageKind
import dev.raven.core.model.ItemKind
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.SessionState
import dev.raven.core.playback.PlaybackSettings
import dev.raven.core.playback.PlaybackSettingsRepository
import dev.raven.core.playback.caps
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout
import dev.raven.core.writing.SharedScriptSession
import dev.raven.core.writing.ScriptUnavailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import dev.raven.core.model.summary
import dev.raven.core.model.ok
import org.junit.Test

/**
 * Runs [JellyfinClient] against a real server. Skipped unless JELLYFIN_URL is set:
 *
 *     JELLYFIN_URL=http://127.0.0.1:8096 JELLYFIN_USER=raven JELLYFIN_PASSWORD=... ./gradlew :core:jvmTest --tests '*LiveTest*'
 *
 * Needs at least one movie or episode. Only changes state it restores (a favourite toggle) and a
 * scratch display-preferences entry.
 */
class JellyfinLiveTest {
    private val url = System.getenv("JELLYFIN_URL")

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {
            settings.value = transform(settings.value)
        }
    }

    private val storage = object : SessionStorage {
        var session: StoredSession? = null
        override suspend fun load() = session
        override suspend fun save(session: StoredSession) {
            this.session = session
        }
        override suspend fun clear() {
            session = null
        }
    }

    @Test
    fun `client works against a live server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        val raw = HttpClient(OkHttp)

        val address = client.findServer(url!!.removePrefix("http://").removePrefix("https://"))
        println("Found ${address.name} at ${address.address}")
        client.login(url, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assertEquals(SessionState.VALID, client.checkSession())

        // A second client restores the saved session.
        val restored = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        assertEquals(SessionState.VALID, restored.restoreSession())

        val views = client.views()
        assertTrue("No libraries", views.isNotEmpty())
        val rows = client.homeRows()
        println("Home rows: ${rows.map { "${it.key} (${it.items.size})" }}")
        for (view in views) println("${view.name}: ${client.libraryRows(view).map { it.key }}, ${client.libraryPage(view, dev.raven.core.LibrarySort.NAME, 0, 20, true).second} items")

        val all = views.flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }
        all.firstOrNull { it.kind == ItemKind.SERIES }?.let { series ->
            val seasons = client.seasons(series.id)
            val episodes = client.allEpisodes(series.id)
            println("${series.name}: ${seasons.map { it.name }}, episodes ${episodes.map { "S${it.seasonNumber}E${it.indexNumber}" }}")
            assertTrue(episodes.isNotEmpty())
            assertEquals(seasons.first().id, client.episodes(series.id, seasons.first().id).first().seasonId)
            client.nextUpFor(series.id)
        }

        val playable = all.firstOrNull { it.kind == ItemKind.MOVIE }
            ?: all.firstOrNull { it.kind == ItemKind.SERIES }?.let { client.allEpisodes(it.id).first() }
        assertNotNull("No movie or episode to play", playable)
        val item = client.getItem(playable!!.id)
        assertEquals(playable.id, item.id)
        client.similar(item.id)

        val found = client.search("test")
        println("Search: ${found.movies.map { it.name }} ${found.shows.map { it.name }} ${found.episodes.size} episodes, ${found.people.size} people")
        assertTrue(!found.isEmpty)
        println("Segments: ${client.mediaSegments(item.id)}")
        client.trickplay(item.id, null)?.let { info ->
            println("Trickplay: $info")
            val sheet = raw.get(client.trickplaySheetUrl(item.id, info, 0)) { header("Authorization", client.authorizationHeader()) }
            assertEquals(200, sheet.status.value)
            assertEquals("image/jpeg", sheet.headers["Content-Type"])
        }

        client.imageUrl(item, ImageKind.PRIMARY, 300)?.let { assertEquals(200, raw.get(it).status.value) }

        val direct = client.resolvePlayback(item.id, isAudio = false, startMs = 0, forceTranscode = false, audioIndex = null, subtitleIndex = null, mediaSourceId = null)
        println("Direct: ${direct.method} ${direct.url}")
        assertEquals(PlayMethod.DIRECT_PLAY, direct.method)
        // Every version, with how it would play, for the playback fixer.
        assertTrue(direct.versions.any { it.id == direct.mediaSourceId && it.directPlay })
        assertEquals(dev.raven.core.playback.PlaybackQuality.ORIGINAL,
            dev.raven.core.playback.PlaybackDoctor.diagnose(direct, dev.raven.core.playback.caps(), dev.raven.core.playback.PlaybackSettings()).quality)
        assertEquals(200, raw.get(direct.url) { header("Range", "bytes=0-1023") }.status.value.let { if (it == 206) 200 else it })
        direct.externalSubtitles.forEach { assertTrue(raw.get(it.url).bodyAsText().isNotBlank()) }

        val transcode = client.resolvePlayback(item.id, isAudio = false, startMs = 2000, forceTranscode = true, audioIndex = null, subtitleIndex = null, mediaSourceId = null)
        println("Transcode: ${transcode.method} hls=${transcode.isHls} reasons=${transcode.transcodeReasons}")
        assertEquals(PlayMethod.TRANSCODE, transcode.method)
        assertTrue(transcode.isHls)
        assertTrue(raw.get(transcode.url) { header("Authorization", client.authorizationHeader()) }.bodyAsText().startsWith("#EXTM3U"))

        client.reportStart(direct, 0)
        client.reportProgress(direct, 5_000, isPaused = false)
        client.reportStopped(direct, 6_000)

        val wasFavorite = item.user.isFavorite
        client.setFavorite(item.id, !wasFavorite)
        assertEquals(!wasFavorite, client.getItem(item.id).user.isFavorite)
        client.setFavorite(item.id, wasFavorite)

        client.saveCustomPrefs(mapOf("live-test" to "1"), "raven-live-test")
        assertEquals("1", client.loadCustomPrefs("raven-live-test")["live-test"])

        client.logout()
        assertEquals(null, storage.session)
    }

    /**
     * A 4K box's profile, with every kind of rule it can carry (decoder levels above 1080p, reference
     * frames by size, frame rates by size, software decoding below 1080p, a format chosen to convert),
     * is taken by the real server: one comparison Jellyfin doesn't know refuses the whole request
     * (dev.126 sent "GreaterThan" and every play on a Fire TV failed).
     */
    @Test
    fun `a 4K box's full profile is taken by the server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val box = dev.raven.core.playback.caps(video = listOf(
            dev.raven.core.playback.video("h264").copy(maxLevel = 41),
            dev.raven.core.playback.video("hevc").copy(maxLevel = 153, fps4k = 30f, fps1080 = 60f),
            dev.raven.core.playback.video("av1").copy(maxLevel = 13, softwareFallback = true, fps4k = 30f),
            dev.raven.core.playback.video("vp9").copy(fps4k = 60f, fps1080 = 120f),
        ))
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test-4k", "Live test 4K box"), storage, { box }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val views = client.views()
        val all = views.flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }
        val playable = all.firstOrNull { it.kind == ItemKind.MOVIE }
            ?: all.firstOrNull { it.kind == ItemKind.SERIES }?.let { client.allEpisodes(it.id).first() }
        assertNotNull("Nothing to play", playable)
        // Any answer is fine (direct, remux or convert): a 400 here means the profile itself was refused.
        val plan = client.resolvePlayback(playable!!.id, isAudio = false, startMs = 0, forceTranscode = false, audioIndex = null, subtitleIndex = null, mediaSourceId = null)
        println("4K box: ${plan.method}")
        val converted = client.resolvePlayback(playable.id, isAudio = false, startMs = 0, forceTranscode = false, audioIndex = null, subtitleIndex = null, mediaSourceId = null, convert = setOf("aac", "eac3"))
        println("4K box, converting sound: ${converted.method}")
    }

    @Test
    fun `new browsing calls work against a live server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val hints = client.searchHints("a")
        val full = client.search("a")
        println("hints ${hints.movies.size + hints.shows.size + hints.episodes.size} vs full ${full.movies.size + full.shows.size + full.episodes.size}")
        val movies = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
        val filters = client.libraryFilters(movies.id, listOf(dev.raven.core.model.ItemKind.MOVIE))
        println("filters: $filters")
        assertTrue(filters.genres.isNotEmpty() || filters.years.isNotEmpty())
        val film = client.queryItems(dev.raven.core.pages.ItemQuery(libraryId = movies.id, types = listOf(dev.raven.core.model.ItemKind.MOVIE), limit = 1)).first()
        val full1 = client.getItem(film.id)
        println("item: versions=${full1.versions.size} parts=${full1.partCount} chapters=${full1.chapters.size} trailers=${full1.localTrailerCount} extras=${full1.specialFeatureCount} studios=${full1.studios}")
        client.extras(film.id)
        client.additionalParts(film.id)
        full1.productionYear?.let { y -> assertTrue(client.queryItems(dev.raven.core.pages.Browse.byYear(y)).any { it.id == film.id }) }
        val before = client.showsMissingEpisodes()
        client.setShowMissingEpisodes(!before)
        kotlin.test.assertEquals(!before, client.showsMissingEpisodes())
        client.setShowMissingEpisodes(before)
        kotlin.test.assertEquals(before, client.showsMissingEpisodes())
        assertTrue(client.homeRows().isNotEmpty())
    }

    @Test
    fun `speed check runs against a live server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val steps = client.speedCheck()
        val report = dev.raven.core.diagnostics.SpeedReport("Raven", "Live test", url, "now", steps)
        val text = kotlinx.coroutines.runBlocking { report.render { it.english() } }
        println(text)
        assertTrue(text, steps.all { it.error == null })
        assertTrue(steps.first { it.id == dev.raven.core.diagnostics.SpeedCheck.DOWNLOAD }.mbps!! > 0)
    }

    @Test
    fun `downloads work against a live server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val root = java.nio.file.Files.createTempDirectory("raven-live-dl").toFile()
        val manager = DownloadManager(client, MemoryDownloadStore(), OkHttp.create(), kotlinx.io.files.Path(root.path), object : dev.raven.core.downloads.DownloadScheduler {
            override fun schedule(wifiOnly: Boolean) {}
        })

        val all = client.views().flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }
        val movie = all.first { it.kind == ItemKind.MOVIE }
        val episode = all.first { it.kind == ItemKind.SERIES }.let { client.allEpisodes(it.id).first { e -> (e.seasonNumber ?: 0) > 0 } }
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        manager.enqueue(listOf(episode), DownloadQuality.LOW, hevc = false)
        assertEquals(QueueResult.DONE, manager.runQueue())

        val records = manager.downloads.first()
        for (r in records) {
            val file = java.io.File(manager.videoPath(r) ?: error("${r.item.name}: ${r.state} ${r.error}"))
            println("${r.item.name} (${r.quality}): ${file.length()} bytes, subtitles ${r.subtitles.map { it.file }}, source ${r.source?.streams?.map { "${it.kind}:${it.codec}" }}")
            assertTrue(file.length() > 10_000)
            assertNotNull(r.posterFile)
        }
        val original = records.first { it.itemId == movie.id }
        // The original is byte-for-byte the server's file size.
        assertEquals(client.mediaSource(movie.id).size, original.totalBytes)
        assertEquals(1, original.subtitles.size)

        // Offline progress reaches the server.
        val runtime = episode.runtimeMs ?: 20_000
        manager.recordPlayback(episode.id, runtime / 2, runtime, ended = false)
        assertEquals(1, manager.syncWatchState())
        assertEquals(runtime / 2 / 1000, client.userData(episode.id).positionMs / 1000)
        client.saveUserData(episode.id, 0, false, System.currentTimeMillis())
        root.deleteRecursively()
        Unit
    }

    @Test
    fun `administration works against a live server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assertTrue("The live test account must be an admin", client.account().isAdmin)

        val movie = client.views().flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }.first { it.kind == ItemKind.MOVIE }
        val before = client.metadata(movie.id)
        println("Metadata: ${before.name} ${before.productionYear} genres=${before.genres} providerIds=${before.providerIds}")
        client.saveMetadata(before.copy(tagline = "Live test tagline", genres = before.genres + "Raven Test", lockedFields = listOf("Genres")))
        val after = client.metadata(movie.id)
        assertEquals("Live test tagline", after.tagline)
        assertTrue("Raven Test" in after.genres)
        assertEquals(listOf("Genres"), after.lockedFields)
        assertEquals("Live test tagline", client.getItem(movie.id).tagline)
        client.saveMetadata(before)
        assertEquals(before.genres, client.metadata(movie.id).genres)

        println("Images: ${client.itemImages(movie.id).map { "${it.type} ${it.width}x${it.height}" }}")
        println("Remote posters: ${runCatching { client.remoteImages(movie.id, dev.raven.core.admin.ImageType.PRIMARY).size }.getOrElse { "failed: ${it.message}" }}")
        println("Identify: ${runCatching { client.remoteSearch(movie, before.name, before.productionYear).map { "${it.name} (${it.year}) ${it.providerName}" } }.getOrElse { "failed: ${it.message}" }}")
        client.refreshItem(movie.id, dev.raven.core.admin.RefreshMode.NEW_FILES, replaceImages = false, regenerateTrickplay = false)

        val tasks = client.tasks()
        println("Tasks: ${tasks.size}, e.g. ${tasks.take(4).map { "${it.name} (${it.state}, last ${it.lastResult})" }}")
        val clean = tasks.first { it.name.contains("Clean", ignoreCase = true) || it.name.contains("Log", ignoreCase = true) }
        client.startTask(clean.id)
        client.stopTask(clean.id)
        println("Activity: ${client.activity(5).map { it.name }}")
        val sessions = client.sessions()
        println("Sessions: ${sessions.map { "${it.userName} on ${it.client} / ${it.deviceName}" }}")
        assertTrue(sessions.any { it.deviceId == "raven-live-test" })

        val temp = client.createUser("raven-temp-user", "pw-123")
        try {
            client.setPermissions(temp.id, temp.permissions.copy(enableContentDownloading = false, enableRemoteAccess = false))
            val reread = client.users().first { it.id == temp.id }
            assertEquals(false, reread.permissions.enableContentDownloading)
            assertEquals(false, reread.permissions.enableRemoteAccess)
            client.setPassword(temp.id, "pw-456")
        } finally {
            client.deleteUser(temp.id)
        }
        assertTrue(client.users().none { it.id == temp.id })
    }

    @Test
    fun `live events reach a controllable client`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val pw = System.getenv("JELLYFIN_PASSWORD").orEmpty()
        val tv = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-tv", "Live TV"), storage, { caps() }, settings)
        tv.login(url!!, user, pw)
        val phone = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-phone", "Live phone"), object : SessionStorage {
            override suspend fun load(): StoredSession? = null
            override suspend fun save(session: StoredSession) {}
            override suspend fun clear() {}
        }, { caps() }, settings)
        phone.login(url, user, pw)

        val received = java.util.concurrent.CopyOnWriteArrayList<dev.raven.core.events.ServerEvent>()
        val listening = launch { tv.events().collect { received += it } }
        kotlinx.coroutines.withTimeout(10_000) { while (received.none { it is dev.raven.core.events.ServerEvent.Connected }) kotlinx.coroutines.delay(100) }
        tv.reportCapabilities()

        val target = phone.sessions().first { it.deviceId == "raven-live-tv" }
        assertTrue("The TV must look controllable", target.supportsRemoteControl)
        phone.sessionCommand(target.id, dev.raven.core.admin.SessionCommand.PAUSE)
        phone.sendMessage(target.id, "Hello", "From the phone")
        kotlinx.coroutines.withTimeout(10_000) {
            while (received.none { it is dev.raven.core.events.ServerEvent.General && it.name == "DisplayMessage" }) kotlinx.coroutines.delay(100)
        }
        println("Events: $received")
        assertTrue(received.any { it == dev.raven.core.events.ServerEvent.Playstate("Pause", null) })
        // "Play on…" from the phone: only the user's own controllable devices, and the TV gets
        // the item with the phone's audio and subtitle picks.
        val mine = phone.controllableSessions()
        assertTrue("The TV is one of this user's controllable devices", mine.any { it.deviceId == "raven-live-tv" })
        val film = phone.views().flatMap { phone.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 5, false).first }.first { it.kind == ItemKind.MOVIE }
        phone.playOn(target.id, listOf(film.id), 12_000, audioIndex = 1, subtitleIndex = -1)
        kotlinx.coroutines.withTimeout(10_000) { while (received.none { it is dev.raven.core.events.ServerEvent.Play }) kotlinx.coroutines.delay(100) }
        val play = received.filterIsInstance<dev.raven.core.events.ServerEvent.Play>().last()
        assertEquals(listOf(film.id), play.itemIds)
        assertEquals(12_000L, play.startMs)
        assertEquals(1, play.audioIndex)
        assertEquals(-1, play.subtitleIndex)
        // And the remote switches the subtitles there.
        phone.setSessionTrack(target.id, dev.raven.core.model.StreamKind.SUBTITLE, 3)
        kotlinx.coroutines.withTimeout(10_000) {
            while (received.none { it is dev.raven.core.events.ServerEvent.General && it.name == "SetSubtitleStreamIndex" }) kotlinx.coroutines.delay(100)
        }
        assertEquals("3", received.filterIsInstance<dev.raven.core.events.ServerEvent.General>().last { it.name == "SetSubtitleStreamIndex" }.arguments["Index"])
        // Watch state changed elsewhere reaches this device (pages reload on it).
        val someItem = phone.views().flatMap { phone.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 5, false).first }.first { it.kind == ItemKind.MOVIE || it.kind == ItemKind.EPISODE }
        phone.setFavorite(someItem.id, true)
        phone.setFavorite(someItem.id, false)
        kotlinx.coroutines.withTimeout(15_000) {
            while (received.none { it is dev.raven.core.events.ServerEvent.UserDataChanged && someItem.id in it.itemIds }) kotlinx.coroutines.delay(100)
        }
        println("Subtitles: ${runCatching { tv.searchSubtitles(phone.views().first().id, "eng").size }.getOrElse { "search failed (expected without providers): ${it.message}" }}")
        listening.cancel()
    }

    /** A player that just keeps time, for SyncPlay. */
    private class ClockPlayer : dev.raven.core.syncplay.SyncPlayer {
        @Volatile override var itemId: String? = null
        @Volatile private var base = 0L
        @Volatile private var since = 0L
        @Volatile override var isPlaying = false
        @Volatile override var isReady = false
        val log = java.util.concurrent.CopyOnWriteArrayList<String>()
        override val positionMs get() = if (isPlaying) base + (System.currentTimeMillis() - since) else base
        override fun load(itemId: String, startMs: Long) { this.itemId = itemId; base = startMs; isPlaying = false; isReady = true; log += "load $startMs" }
        override fun play() { base = positionMs; since = System.currentTimeMillis(); isPlaying = true; log += "play" }
        override fun pause() { base = positionMs; isPlaying = false; log += "pause" }
        override fun seek(positionMs: Long) { base = positionMs; since = System.currentTimeMillis(); log += "seek $positionMs" }
        override fun setRate(rate: Float) {}
        override fun stop() { log += "stop" }
    }

    @Test
    fun `two devices watch together`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val pw = System.getenv("JELLYFIN_PASSWORD").orEmpty()
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), object : SessionStorage {
            override suspend fun load(): StoredSession? = null
            override suspend fun save(session: StoredSession) {}
            override suspend fun clear() {}
        }, { caps() }, settings)
        val a = device("raven-sync-a").also { it.login(url!!, user, pw) }
        val b = device("raven-sync-b").also { it.login(url!!, user, pw) }
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default + kotlinx.coroutines.SupervisorJob())
        val ca = dev.raven.core.syncplay.SyncPlayController(a, scope)
        val cb = dev.raven.core.syncplay.SyncPlayController(b, scope)
        val log = java.util.concurrent.CopyOnWriteArrayList<String>()
        for ((name, client, c) in listOf(Triple("A", a, ca), Triple("B", b, cb))) {
            scope.launch {
                client.events().collect {
                    if (it is dev.raven.core.events.ServerEvent.SyncPlayCommand || it is dev.raven.core.events.ServerEvent.SyncPlayGroupUpdate) log += "$name $it"
                    c.handle(it)
                }
            }
            scope.launch { c.notices.collect { log += "$name notice: $it" } }
        }
        delay(1_500)
        suspend fun waitFor(what: String, check: () -> Boolean) =
            kotlinx.coroutines.withTimeoutOrNull(15_000) { while (!check()) delay(100) } ?: error("Timed out waiting for $what\n${log.joinToString("\n")}")

        ca.create("Raven live test")
        waitFor("A in a group") { ca.group.value != null }
        val group = cb.groups().first { it.id == ca.group.value!!.id }
        cb.join(group.id)
        waitFor("B in the group") { cb.group.value != null }
        println("Clock offsets: A ${ca.clockOffsetMs} ms, B ${cb.clockOffsetMs} ms")

        val movie = a.views().flatMap { a.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }.first { it.kind == ItemKind.MOVIE || it.kind == ItemKind.EPISODE }
        val pa = ClockPlayer()
        val pb = ClockPlayer()
        val opened = scope.launch { cb.openRequests.collect { q -> cb.attach(pb, q.currentItemId!!, q.startMs) } }
        ca.attach(pa, movie.id, 5_000)
        waitFor("both loaded") { pa.itemId == movie.id && pb.itemId == movie.id }
        // Loads are instant here, so both say ready and the group starts.
        waitFor("both playing") { pa.isPlaying && pb.isPlaying }
        delay(1_000)
        println("Positions: A ${pa.positionMs}, B ${pb.positionMs}")
        assertTrue("In step", kotlin.math.abs(pa.positionMs - pb.positionMs) < 300)

        cb.requestPause()
        waitFor("both paused") { !pa.isPlaying && !pb.isPlaying }
        cb.requestSeek(15_000)
        waitFor("both at 0:15") { pa.positionMs in 14_500..15_500 && pb.positionMs in 14_500..15_500 }
        ca.requestPlay()
        waitFor("playing again") { pa.isPlaying && pb.isPlaying }

        cb.leave()
        ca.leave()
        println(log.joinToString("\n"))
        println("A: ${pa.log}\nB: ${pb.log}")
        opened.cancel()
        scope.cancel()
    }

    @Test
    fun `a phone approves a TV's Quick Connect code`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val pw = System.getenv("JELLYFIN_PASSWORD").orEmpty()
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), object : SessionStorage {
            override suspend fun load(): StoredSession? = null
            override suspend fun save(session: StoredSession) {}
            override suspend fun clear() {}
        }, { caps() }, settings)
        val tv = device("raven-qc-tv")
        assumeTrue("Quick Connect is off on this server", tv.quickConnectEnabled(url!!))
        val request = tv.startQuickConnect(url)
        assertTrue(!tv.quickConnectApproved(request.secret))
        val phone = device("raven-qc-phone").also { it.login(url, user, pw) }
        phone.authorizeQuickConnect(request.code)
        assertTrue(tv.quickConnectApproved(request.secret))
        tv.finishQuickConnect(url, request.secret)
        assertEquals(phone.userId, tv.userId)
        val wrong = runCatching { phone.authorizeQuickConnect("000000") }
        println("Wrong code: ${wrong.exceptionOrNull()?.message}")
        assertTrue(wrong.isFailure)
    }

    /**
     * Needs the Companion plugin set up with an identity provider that signs the browser straight
     * in as JELLYFIN_USER (a test provider); skipped otherwise.
     */
    @Test
    fun `signs in with the identity provider`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val tv = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-sso-tv", "SSO TV"), object : SessionStorage {
            override suspend fun load(): StoredSession? = null
            override suspend fun save(session: StoredSession) {}
            override suspend fun clear() {}
        }, { caps() }, settings)
        val provider = tv.ssoProvider(url!!)
        assumeTrue("No single sign-on on this server", provider != null)
        val request = tv.startSso(url)
        assertEquals(dev.raven.core.model.SsoStatus.Waiting, tv.pollSso(url, request))
        // The person, in a browser: the confirmation page, then on to the provider and back.
        val browser = java.net.http.HttpClient.newBuilder().followRedirects(java.net.http.HttpClient.Redirect.ALWAYS).build()
        fun open(address: String) = browser.send(java.net.http.HttpRequest.newBuilder(java.net.URI(address)).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body()
        val page = open(request.url)
        assertTrue(page, page.contains(request.code))
        val go = Regex("href=\"([^\"]+/Go/[^\"]+)\"").find(page)!!.groupValues[1]
        val back = open(go)
        assertTrue(back, back.contains("Signed in"))
        assertEquals(dev.raven.core.model.SsoStatus.Done, tv.pollSso(url, request))
        assertEquals(user, tv.account().name)
        // Collected once.
        assertTrue(tv.pollSso(url, request) is dev.raven.core.model.SsoStatus.Failed)
    }

    @Test
    fun `makes a channel and tunes in`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("No Companion channels on this server", client.companion()?.features?.contains("channels") == true)
        val show = client.queryItems(dev.raven.core.pages.ItemQuery(types = listOf(dev.raven.core.model.ItemKind.SERIES))).firstOrNull()
        assumeTrue("Needs a show", show != null)
        val made = client.saveChannel(
            dev.raven.core.channels.HouseChannel(
                name = "Live test channel", number = 99,
                sources = listOf(dev.raven.core.channels.ChannelSource(dev.raven.core.channels.SourceKind.SERIES, show!!.id, show.name)),
                alignMinutes = 15,
                blocks = listOf(dev.raven.core.channels.ChannelBlock("Late", (0..6).toList(), 23 * 60, 60, listOf(dev.raven.core.channels.ChannelSource(dev.raven.core.channels.SourceKind.SERIES, show.id, show.name, shuffle = true)))),
            ),
        )
        try {
            assertTrue(made.id.isNotEmpty())
            assertEquals("Late", made.blocks.single().name)
            assertTrue(client.houseChannels().any { it.id == made.id })
            val now = System.currentTimeMillis()
            val guide = client.channelGuide(now, now + 6 * 3_600_000L).single { it.channel.id == made.id }
            assertTrue(guide.programs.isNotEmpty())
            val tuned = client.tuneChannel(made.id)!!
            // The guide names the show, never an episode; tuning in gives one.
            assertTrue(guide.programs.all { it.itemId == show.id && it.title == show.name && it.subtitle == null })
            assertEquals(show.id, client.getItem(tuned.itemId).seriesId)
            // Finished: another program follows, and nothing's been watched there yet.
            assertTrue(client.tuneChannel(made.id, after = dev.raven.core.channels.ChannelPlaying(made.id, tuned.startMs, tuned.itemId)) != null)
            assertTrue(client.channelPlaces().none { it.channelId == made.id })
            client.startChannelOver(made.id, tuned.itemId)
            val renamed = client.saveChannel(made.copy(name = "Renamed"), startOver = true)
            assertEquals("Renamed", renamed.name)
            val bad = runCatching { client.saveChannel(made.copy(alignMinutes = 7)) }
            // The Companion refuses with a code, worded by the apps (srv_…).
            val refused = (bad.exceptionOrNull() as? dev.raven.core.words.WordsException)?.words?.english().orEmpty()
            println("Refused: $refused")
            assertTrue(refused, refused.contains("minute"))
        } finally {
            client.deleteChannel(made.id)
        }
        assertTrue(client.houseChannels().none { it.id == made.id })
    }

    @Test
    fun `watch partners keep a private account private until it accepts`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), object : SessionStorage {
            override suspend fun load(): StoredSession? = null
            override suspend fun save(session: StoredSession) {}
            override suspend fun clear() {}
        }, { caps() }, settings)
        val me = device("raven-partners-a").also { it.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty()) }
        assumeTrue("No Companion partners on this server", me.companion()?.features?.contains("partners") == true)
        val show = me.queryItems(dev.raven.core.pages.ItemQuery(types = listOf(dev.raven.core.model.ItemKind.SERIES))).firstOrNull()
        assumeTrue("Needs a show", show != null)
        val episode = me.allEpisodes(show!!.id).first { (it.seasonNumber ?: 0) > 0 }
        val name = "raven-quiet-${System.currentTimeMillis() % 100000}"
        val quietUser = me.createUser(name, "pw-q")
        try {
            val quiet = device("raven-partners-b").also { it.login(url!!, name, "pw-q") }
            assertTrue(me.partnerPeople().any { it.name == name })
            assertTrue(quiet.setPrivacy(true).isPrivate)
            // Private: not listed, not found by name for sharing either.
            assertTrue(me.partnerPeople().none { it.name == name })
            assertTrue(me.sharingUsers(name).isEmpty())
            // A request by name reads the same as one to nobody.
            val toQuiet = me.askPartner(null, name, show.id, show.name)
            val toNobody = me.askPartner(null, "nobody-${System.nanoTime()}", show.id, show.name)
            assertEquals(name, toQuiet.to)
            assertEquals(2, me.partners().outgoing.size)
            // Only the real person sees it, and accepts.
            val incoming = quiet.partners().incoming.single()
            assertEquals(show.name, incoming.seriesName)
            assertEquals(listOf(me.userId ?: ""), listOf(incoming.fromId))
            quiet.acceptPartner(incoming.id)
            val group = me.partners().groups.single { g -> g.others.any { it.name == name } }
            assertEquals(show.id, group.seriesId)
            me.cancelPartnerRequest(toNobody.id)
            // Their progress, then an episode watched together counts for them in the group's own
            // record, never in their own Watched (docs/features/partners.md).
            assertTrue(me.partnerProgress(show.id).single().watched.isEmpty())
            assertEquals(listOf(quietUser.id), me.watchedTogether(episode.id, group.id))
            org.junit.Assert.assertFalse(quiet.getItem(episode.id).user.played)
            assertEquals(setOf(episode.id), me.partnerProgress(show.id).single().watched)
            me.leaveGroup(group.id)
            assertTrue(me.partners().groups.none { it.id == group.id })
            assertTrue(quiet.partners().groups.isEmpty())
        } finally {
            me.deleteUser(quietUser.id)
        }
    }

    @Test
    fun `a recap after a break uses what was watched`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val show = client.queryItems(dev.raven.core.pages.ItemQuery(types = listOf(dev.raven.core.model.ItemKind.SERIES))).firstOrNull()
        assumeTrue("Needs a show", show != null)
        val episodes = client.allEpisodes(show!!.id).filter { (it.seasonNumber ?: 0) > 0 }
        assumeTrue("Needs two episodes", episodes.size >= 2)
        val (first, second) = episodes
        val was = episodes.take(2).map { it.user.played }
        try {
            client.setPlayed(first.id, true)
            client.setPlayed(second.id, false)
            val seen = client.allEpisodes(show.id).first { it.id == first.id }
            assertTrue(seen.user.lastPlayedMs != null)
            val catchUp = dev.raven.core.recap.CatchUps.before(client, second)
            assertEquals(listOf(first.id), catchUp?.titles?.map { it.item.id })
            assertEquals(second.id, catchUp?.next?.id)
            val reel = dev.raven.core.recap.CatchUps.reel(client, catchUp!!.titles.first()).toList().lastOrNull()
            println("Catch up: ${reel?.moments?.size} pictures, ${reel?.moments?.count { it.line != null }} with lines, previews ${reel?.trickplay}")
            assertTrue(client.castOf(listOf(show.id)).containsKey(show.id))
        } finally {
            client.setPlayed(first.id, was[0])
            client.setPlayed(second.id, was[1])
        }
    }

    @Test
    fun `switches between saved accounts`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val pw = System.getenv("JELLYFIN_PASSWORD").orEmpty()
        val sessions = MemorySessionStorage()
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-accounts", "Accounts"), sessions, { caps() }, settings)
        client.login(url!!, user, pw)
        val admin = client.currentAccountKey!!
        // A second user to switch to.
        val name = "raven-switch-${System.currentTimeMillis() % 100000}"
        val second = client.createUser(name, "pw-2")
        client.login(url, name, "pw-2")
        val accounts = client.savedAccounts()
        println("Accounts: $accounts")
        assertEquals(2, accounts.size)
        assertTrue(accounts.all { it.serverName.isNotBlank() })
        assertEquals(second.id, client.userId)

        assertEquals(SessionState.VALID, client.switchAccount(admin))
        assertEquals(user, client.account().name)
        val secondKey = accounts.first { it.userName == name }.key
        assertEquals(SessionState.VALID, client.switchAccount(secondKey))
        assertEquals(name, client.account().name)

        assertEquals(SessionState.VALID, client.switchAccount(admin))
        client.forgetAccount(secondKey)
        assertEquals(listOf(admin), client.savedAccounts().map { it.key })
        client.deleteUser(second.id)
    }

    @Test
    fun `finds new episodes of followed shows`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-new", "New"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val recent = client.recentEpisodes()
        println("Recent episodes: ${recent.map { "${it.seriesName} ${it.episodeLabel} added ${it.dateAddedMs}" }}")
        assumeTrue("No episodes on this server", recent.isNotEmpty())
        assertTrue(recent.all { it.dateAddedMs != null && it.isEpisode })
        val series = recent.first().seriesId!!
        client.setFavorite(series, true)
        try {
            assertTrue(series in client.followedSeries())
            val alerts = dev.raven.core.notifications.NewEpisodes.alerts(recent, client.followedSeries(), sinceMs = 0)
            println("Alerts: ${alerts.map { it.title.english() + ": " + it.text.english() }}")
            assertTrue(alerts.any { it.seriesId == series })
        } finally {
            client.setFavorite(series, false)
        }
        // Watching one episode makes the show one "watched before", for new-season alerts.
        val episode = recent.first { it.seriesId == series && !it.user.played }
        assertTrue(series !in client.watchedSeries())
        client.setPlayed(episode.id, true)
        try {
            assertTrue(series in client.watchedSeries())
            val seasons = dev.raven.core.notifications.NewSeasons.alerts(recent, client.watchedSeries(), sinceMs = 0)
            println("Season alerts: ${seasons.map { it.title.english() + ": " + it.text.english() }}")
        } finally {
            client.setPlayed(episode.id, false)
        }
    }

    @Test
    fun `server-side settings read the account's languages and permissions`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-settings", "Settings"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val text = client.serverSettings().render { it.english() }
        println(text)
        assertTrue(text.contains("Preferred audio language: "))
        assertTrue(text.contains("Subtitle mode: "))
        assertTrue(text.contains("Jellyfin version: "))
    }

    @Test
    fun `the tracks played are reported and the server keeps them for the title`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-tracks", "Tracks"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        // A title with more than one audio track and a subtitle.
        val title = client.recentEpisodes(100).firstOrNull { e ->
            val s = client.mediaSource(e.id).streams
            s.count { it.kind == dev.raven.core.model.StreamKind.AUDIO } > 1 && s.any { it.kind == dev.raven.core.model.StreamKind.SUBTITLE }
        }
        assumeTrue("No episode with several tracks on this server", title != null)
        val streams = client.mediaSource(title!!.id).streams
        val before = client.resolvePlayback(title.id, false, 0, false, null, null, null)
        val audio = streams.first { it.kind == dev.raven.core.model.StreamKind.AUDIO && it.index != before.audioIndex }.index
        val subtitle = streams.first { it.kind == dev.raven.core.model.StreamKind.SUBTITLE && it.index != before.subtitleIndex }.index
        val plan = client.resolvePlayback(title.id, false, 0, false, audio, subtitle, null)
        client.reportStart(plan, 0)
        client.reportProgress(plan, 5_000, isPaused = false)
        client.reportStopped(plan, 5_000)
        kotlinx.coroutines.delay(1_500)
        // With Remember selections on (the test account has it), the server now offers them for this title.
        val after = client.resolvePlayback(title.id, false, 0, false, null, null, null)
        println("Before ${before.audioIndex}/${before.subtitleIndex}, played $audio/$subtitle, after ${after.audioIndex}/${after.subtitleIndex}")
        assertEquals(audio to subtitle, after.audioIndex to after.subtitleIndex)
    }

    /**
     * What Jellyfin really sends when it converts HDR10 for something other than HDR (here the
     * picture's size), read from the video itself: 8-bit SDR, though 10-bit HEVC and HDR10 are asked
     * for (and its playlist says Main 10). `PlaybackPredictor` says so before playing: when this
     * fails because the server keeps 10-bit or HDR, the prediction must change with it.
     */
    @Test
    fun `a conversion comes out as 8-bit SDR even for an HDR screen`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        // A decoder that takes HEVC only up to 240 lines: the 360-line fixture is converted for its size, not its HDR.
        fun box(hdr: Set<String>) = dev.raven.core.playback.caps(video = listOf(dev.raven.core.playback.video("h264"), dev.raven.core.playback.video("hevc", maxHeight = 240)), hdr = hdr)
        suspend fun converted(hdr: Set<String>): dev.raven.core.model.PlaybackPlan? {
            val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-hdr-${hdr.size}", "HDR ${hdr.size}"), MemorySessionStorage(), { box(hdr) }, settings)
            client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
            val film = client.search("Zenith HDR").movies.firstOrNull() ?: return null
            return client.resolvePlayback(film.id, false, 0)
        }
        val hdr = converted(setOf("HDR10", "HLG"))
        if (System.getenv("JELLYFIN_FIXTURE") == null) assumeTrue("No HDR10 film on this server", hdr != null)
        assertNotNull("The fixture's HDR10 film (tools/live-library.sh; needs ffmpeg with libx265)", hdr)
        val sdr = converted(emptySet())!!
        fun ranges(p: dev.raven.core.model.PlaybackPlan) = Regex("(?i)hevc-(?:video)?rangetype=([^&]*)").find(p.url)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }
        println("HDR screen: ${hdr!!.method} ${hdr.transcodeReasons} ranges=${ranges(hdr)} url=${hdr.url.substringAfter("?").take(400)}")
        println("SDR screen: ${sdr.method} ${sdr.transcodeReasons} ranges=${ranges(sdr)}")
        assertEquals(dev.raven.core.model.PlayMethod.TRANSCODE, hdr.method)
        assertTrue("Converted to HEVC: ${hdr.url}", Regex("(?i)VideoCodec=hevc").containsMatchIn(hdr.url))
        assertTrue("HDR10 asked for from an HDR screen: ${ranges(hdr)}", ranges(hdr)?.contains("HDR10") == true)
        assertTrue("No HDR10 asked for from a screen without HDR: ${ranges(sdr)}", ranges(sdr)?.contains("HDR10") != true)
        // The converted video itself, on the test server only, with its tone mapping on, then off: on the
        // processor Jellyfin tone-maps either way (`ServerEncoders` says so; on a graphics chip the setting counts).
        if (System.getenv("JELLYFIN_FIXTURE") == null) return@runBlocking
        val client = signedIn("hdr-video", box(setOf("HDR10", "HLG")))
        val source = brightness(http(client, client.resolvePlayback(client.search("Zenith HDR").movies.first().id, false, 0, deviceCaps = caps()).url))
        for (toneMapping in listOf(true, false)) withEncoding(client, "AllowHevcEncoding" to true, "EnableTonemapping" to toneMapping) {
            val received = received(client, converted(setOf("HDR10", "HLG"))!!)
            println("HDR10 converted, tone mapping $toneMapping: $received (the file's brightness $source)")
            assertEquals("HEVC: $received", "hevc", received.video["codec_name"])
            assertEquals("8-bit: $received", "yuv420p", received.video["pix_fmt"])
            assertEquals("SDR: $received", "bt709", received.video["color_transfer"])
            assertTrue("The picture itself was tone-mapped, not only labelled SDR: $source -> ${received.brightness}", kotlin.math.abs(received.brightness - source) > 5)
        }
    }

    /**
     * Only the sound converted: the picture must come through as it is in the file, 10-bit HDR10 included,
     * on a screen smaller than it too. The fixture's picture has no bitrate Jellyfin knows, which made it
     * re-encode the picture as well (`ConversionSize.keepPicture`).
     */
    @Test
    fun `converting only the sound leaves a 10-bit HDR10 picture as it is`() = runBlocking {
        assumeTrue("Needs the test server's library", url != null && System.getenv("JELLYFIN_FIXTURE") != null)
        val client = signedIn("sound-only", caps())
        val film = client.search("Zenith HDR").movies.first()
        for (screen in listOf(caps(), caps().copy(displayWidth = 320, displayHeight = 180))) {
            val plan = client.resolvePlayback(film.id, false, 0, convert = setOf("aac"), deviceCaps = screen)
            val received = received(client, plan)
            println("Sound converted, ${screen.displayWidth}-wide screen: ${plan.method} ${plan.transcodeReasons} $received")
            assertTrue("The sound was converted: $received", received.audio["codec_name"] !in setOf(null, "aac"))
            assertEquals("$received", "hevc", received.video["codec_name"])
            assertEquals("$received", "Main 10", received.video["profile"])
            assertEquals("$received", "yuv420p10le", received.video["pix_fmt"])
            assertEquals("$received", "smpte2084", received.video["color_transfer"])
            assertEquals("$received", "640x360", received.size)
        }
    }

    /**
     * 10-bit H.264 for hardware that decodes only 8-bit H.264 (a Fire TV): what comes back is 8-bit, in
     * a profile that hardware takes, as H.264 and, where the server may encode it, as HEVC. HEVC comes as
     * 8-bit Main though Main 10 is asked for first (jellyfin#18923): when that's fixed, this says so.
     */
    @Test
    fun `10-bit H264 is converted to what the hardware takes`() = runBlocking {
        assumeTrue("Needs the test server's library", url != null && System.getenv("JELLYFIN_FIXTURE") != null)
        val box = caps(video = listOf(dev.raven.core.playback.video("h264", tenBit = false), dev.raven.core.playback.video("hevc")))
        val client = signedIn("ten-bit", box)
        val film = client.search("Zenith Ten").movies.first()
        for (hevc in listOf(false, true)) withEncoding(client, "AllowHevcEncoding" to hevc) {
            val plan = client.resolvePlayback(film.id, false, 0)
            val received = received(client, plan)
            println("10-bit H.264, HEVC encoding $hevc: ${plan.method} ${plan.transcodeReasons} $received")
            assertEquals(dev.raven.core.model.PlayMethod.TRANSCODE, plan.method)
            assertEquals("$received", if (hevc) "hevc" else "h264", received.video["codec_name"])
            assertEquals("$received", if (hevc) "Main" else "High", received.video["profile"])
            assertEquals("$received", "yuv420p", received.video["pix_fmt"])
        }
    }

    private suspend fun signedIn(device: String, caps: dev.raven.core.playback.DeviceCapabilities): JellyfinClient =
        JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-$device", device), MemorySessionStorage(), { caps }, settings)
            .also { it.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty()) }

    /** [block] with the server's conversion settings changed (yes or no ones), then put back. */
    private suspend fun withEncoding(client: JellyfinClient, vararg changes: Pair<String, Boolean>, block: suspend () -> Unit) {
        val address = "$url/System/Configuration/encoding"
        val before = http(client, address).decodeToString()
        val changed = changes.fold(before) { json, (name, on) ->
            val setting = Regex("\"$name\":(true|false)")
            assertTrue("The server's $name setting: $before", setting.containsMatchIn(json))
            setting.replace(json, "\"$name\":$on")
        }
        try {
            http(client, address, changed)
            block()
        } finally {
            http(client, address, before)
        }
    }

    /** [address] read as [client], or [body] posted to it. */
    private fun http(client: JellyfinClient, address: String, body: String? = null): ByteArray =
        (java.net.URL(address).openConnection() as java.net.HttpURLConnection).run {
            connectTimeout = 10_000; readTimeout = 60_000
            setRequestProperty("Authorization", client.authorizationHeader())
            if (body != null) {
                requestMethod = "POST"; doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.encodeToByteArray()) }
            }
            inputStream.use { it.readBytes() }
        }

    /** What a conversion really sent, read from the video itself: its playlist can claim something else. */
    private data class Received(val video: Map<String, String>, val audio: Map<String, String>, val brightness: Double) {
        val size get() = "${video["width"]}x${video["height"]}"
    }

    /** The first piece of what [plan]'s conversion sends, as ffprobe reads it. */
    private fun received(client: JellyfinClient, plan: dev.raven.core.model.PlaybackPlan): Received {
        fun lines(playlist: String) = http(client, playlist).decodeToString().lines()
        fun first(playlist: String) = java.net.URI(playlist).resolve(lines(playlist).first { it.isNotBlank() && !it.startsWith("#") }).toString()
        val media = first(plan.url)
        // Fragmented MP4 pieces need the header their playlist names; MPEG-TS ones stand alone.
        val header = lines(media).firstNotNullOfOrNull { Regex("#EXT-X-MAP:URI=\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
            ?.let { http(client, java.net.URI(media).resolve(it).toString()) } ?: ByteArray(0)
        val bytes = header + http(client, first(media))
        fun stream(kind: String) = ffprobe(bytes) { listOf("-select_streams", "$kind:0", "-show_entries", "stream=codec_name,profile,pix_fmt,color_transfer,width,height", "-of", "default=nw=1", it) }
            .filter { "=" in it }.associate { it.substringBefore("=") to it.substringAfter("=") }
        return Received(stream("v"), stream("a"), brightness(bytes))
    }

    /** The first picture's average brightness on the 8-bit scale, whatever its depth. */
    private fun brightness(video: ByteArray): Double =
        ffprobe(video) { listOf("-f", "lavfi", "-i", "movie=$it,format=yuv420p,signalstats", "-read_intervals", "%+#1", "-show_entries", "frame_tags=lavfi.signalstats.YAVG", "-of", "csv=p=0") }.first().trim(',').toDouble()

    private fun ffprobe(video: ByteArray, arguments: (String) -> List<String>): List<String> {
        val file = java.io.File.createTempFile("received", ".video")
        try {
            file.writeBytes(video)
            val probe = ProcessBuilder(listOf("ffprobe", "-v", "error") + arguments(file.path)).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            return probe.inputStream.bufferedReader().readLines().filter { it.isNotBlank() }
        } finally {
            file.delete()
        }
    }

    @Test
    fun `picture subtitles travel beside a conversion as their own file`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-pgs", "PGS"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        // The fixture's third film carries a PGS track (tools/live-library.sh).
        val film = client.search("Third Film").movies.firstOrNull()
        val pgs = film?.let { f -> client.mediaSource(f.id).streams.firstOrNull { it.kind == dev.raven.core.model.StreamKind.SUBTITLE && it.codec?.lowercase() in setOf("pgssub", "hdmv_pgs_subtitle") } }
        if (System.getenv("JELLYFIN_FIXTURE") == null) assumeTrue("No film with a PGS subtitle on this server", pgs != null)
        assertNotNull("The fixture's third film has a PGS subtitle", pgs)
        // Played as it is, the subtitle stays inside the file (this device draws it).
        val direct = client.resolvePlayback(film!!.id, false, 0, subtitleIndex = pgs!!.index)
        assertEquals(dev.raven.core.model.PlayMethod.DIRECT_PLAY, direct.method)
        assertTrue(direct.pictureSubtitles.isEmpty())
        // Its sound converted (as for a format this device can't play): the subtitle comes as a .sup file beside the stream, never burned in.
        // The sound track named, as the player names it when it asks for a conversion (without it,
        // Jellyfin can leave the sound unchecked and play the file as it is).
        val track = client.mediaSource(film.id).streams.first { it.kind == dev.raven.core.model.StreamKind.AUDIO }
        val sound = track.codec!!.lowercase()
        val plan = client.resolvePlayback(film.id, false, 0, audioIndex = track.index, subtitleIndex = pgs.index, convert = setOf(sound))
        // The server's own answer, word for word, for when this disagrees.
        val profile = JellyfinDeviceProfile.create(caps(), settings.current(), setOf(sound))
        val asked = JellyfinJson.encodeToString(
            PlaybackInfoRequestDto.serializer(),
            PlaybackInfoRequestDto(
                deviceProfile = profile, maxStreamingBitrate = settings.current().maxBitrate, startTimeTicks = 0, audioStreamIndex = track.index,
                subtitleStreamIndex = pgs.index, enableDirectPlay = true, enableDirectStream = true, enableTranscoding = true,
                allowVideoStreamCopy = true, allowAudioStreamCopy = true, autoOpenLiveStream = true,
            ),
        )
        val answer = (java.net.URL("$url/Items/${film.id}/PlaybackInfo").openConnection() as java.net.HttpURLConnection).run {
            requestMethod = "POST"; doOutput = true
            setRequestProperty("Authorization", client.authorizationHeader()); setRequestProperty("Content-Type", "application/json")
            outputStream.use { it.write(asked.encodeToByteArray()) }
            inputStream.use { it.readBytes().decodeToString() }
        }
        println("Sound $sound (track ${track.index}); profile audio ${profile.directPlayProfiles.map { it.audioCodec }}")
        println("Server: " + Regex("\"(SupportsDirectPlay|SupportsDirectStream|SupportsTranscoding|TranscodingUrl|Codec|Index|Type)\":(\"[^\"]*\"|[a-z0-9]+)").findAll(answer).joinToString(" ") { it.value }.take(3000))
        println("PGS while converting: ${plan.method} ${plan.transcodeReasons} url=${plan.url.substringAfter("?").take(300)} files=${plan.pictureSubtitles.map { it.url }}")
        assertEquals(dev.raven.core.model.PlayMethod.TRANSCODE, plan.method)
        assertTrue("Not burned in: ${plan.url}", !plan.url.contains("SubtitleMethod=Encode", ignoreCase = true))
        val file = plan.pictureSubtitles.singleOrNull()
        assertNotNull("The PGS track comes as its own file", file)
        // The Companion's way (when it's there), asked first: before Jellyfin has made its copy, so it's read from the video as it's sent.
        val sent = file!!.liveUrl?.let { live ->
            (java.net.URL("$live?startMs=0").openConnection() as java.net.HttpURLConnection).run {
                setRequestProperty("Authorization", client.authorizationHeader())
                inputStream.use { it.readBytes() }.also { println("PGS from the Companion: ${it.size} bytes, ${getHeaderField("Raven-Subtitles") ?: "a copy"}") }
            }
        }
        val bytes = java.net.URL(file.url).openConnection().run {
            setRequestProperty("Authorization", client.authorizationHeader())
            getInputStream().use { it.readBytes() }
        }
        val parsed = dev.raven.core.playback.SupFile.parse(bytes)
        println("PGS file: ${bytes.size} bytes, display sets at ${parsed.sets.map { it.startMs }}")
        assertEquals(4, parsed.sets.size)
        if (sent != null) assertEquals(parsed.sets.map { it.startMs }, dev.raven.core.playback.SupFile.Reader().add(sent).map { it.startMs })
    }

    @Test
    fun `a re-encoded picture is made no bigger than the screen`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-size", "Size"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val film = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
            .let { client.queryPage(dev.raven.core.pages.BrowseOptions().query(it.id, it.collection), 0, 10).first.first() }
        // The fixture's films are 640x360: on a 320x180 "screen", a forced conversion is asked for that size.
        val small = caps().copy(displayWidth = 320, displayHeight = 180)
        val plan = client.resolvePlayback(film.id, false, 0, forceTranscode = true, deviceCaps = small)
        println("Sized conversion: ${plan.method} url=${plan.url.substringAfter("?").take(400)}")
        assertEquals(dev.raven.core.model.PlayMethod.TRANSCODE, plan.method)
        assertTrue(plan.url, Regex("[?&]MaxWidth=320(&|$)", RegexOption.IGNORE_CASE).containsMatchIn(plan.url))
        assertTrue(plan.url, Regex("[?&]MaxHeight=180(&|$)", RegexOption.IGNORE_CASE).containsMatchIn(plan.url))
        // The server's own playlist says the size it makes.
        val playlist = java.net.URL(plan.url).openConnection().run {
            setRequestProperty("Authorization", client.authorizationHeader())
            getInputStream().use { it.readBytes().decodeToString() }
        }
        println("Master playlist: ${playlist.lines().filter { "RESOLUTION" in it }}")
        val resolution = Regex("RESOLUTION=(\\d+)x(\\d+)").find(playlist)
        if (resolution != null) assertTrue(playlist, resolution.groupValues[1].toInt() <= 320 && resolution.groupValues[2].toInt() <= 180)
        // And the video itself is that size.
        if (System.getenv("JELLYFIN_FIXTURE") != null) received(client, plan).let {
            println("Sized video: $it")
            assertEquals("$it", "320x180", it.size)
        }
        // A film that already fits the screen is left as the server sizes it.
        val same = client.resolvePlayback(film.id, false, 0, forceTranscode = true, deviceCaps = caps().copy(displayWidth = 1920, displayHeight = 1080))
        assertTrue(same.url, !Regex("[?&]MaxWidth=320(&|$)", RegexOption.IGNORE_CASE).containsMatchIn(same.url))
    }

    /**
     * A box whose hardware decodes only 8-bit H.264 without 4:2:2 (Raven's software decoder adds
     * those, for direct play only): a conversion asks the server for 8-bit H.264 in a profile the
     * hardware takes, never the source's own (a Fire TV was sent 10-bit 4:2:2 H.264 and failed).
     */
    @Test
    fun `a conversion is made for the hardware decoder`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-hw", "Hardware"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val film = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
            .let { client.queryPage(dev.raven.core.pages.BrowseOptions().query(it.id, it.collection), 0, 10).first }
            // The fixture's 10-bit film: for one in a profile the hardware takes, the server names just that one.
            .let { films -> films.firstOrNull { it.name == "Zenith Ten" } ?: films.first() }
        val h264 = dev.raven.core.playback.video("h264", tenBit = false)
            .copy(softwareTenBit = true, softwareProfiles = true, missingProfiles = setOf("high 4:2:2", "high 4:4:4 predictive"))
        val box = caps(video = listOf(h264, dev.raven.core.playback.video("hevc").copy(missingProfiles = setOf("rext"))))
        val plan = client.resolvePlayback(film.id, false, 0, forceTranscode = true, deviceCaps = box)
        val query = plan.url.substringAfter("?")
        println("Conversion for the hardware: ${plan.method} $query")
        assertEquals(dev.raven.core.model.PlayMethod.TRANSCODE, plan.method)
        assertTrue(query, Regex("[?&]h264-videobitdepth=8(&|$)", RegexOption.IGNORE_CASE).containsMatchIn(plan.url))
        val profile = Regex("[?&]h264-profile=([^&]*)", RegexOption.IGNORE_CASE).find(plan.url)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }.orEmpty()
        assertTrue(query, "high" in profile.split(',') && "4:2:2" !in profile)
        // HEVC (hardware 10-bit): Main 10 first, as the encoder makes the first profile listed.
        val hevcProfile = Regex("[?&]hevc-profile=([^&]*)", RegexOption.IGNORE_CASE).find(plan.url)?.groupValues?.get(1)?.let { java.net.URLDecoder.decode(it, "UTF-8") }.orEmpty()
        assertEquals(query, "main10", hevcProfile.split(',').first())
    }

    @Test
    fun `browses a library with filters and A to Z`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-browse", "Browse"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val library = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
        val options = dev.raven.core.pages.BrowseOptions()
        val query = options.query(library.id, library.collection)
        val (all, total) = client.queryPage(query, 0, 100)
        println("Movies: $total ${all.map { it.name }}")
        // A file's details carry the server's audio and subtitle picks for this user (for downloads).
        val details = client.mediaSource(all.first().id)
        assertTrue(details.defaultsKnown)
        assertTrue(details.defaultAudioIndex == null || details.streams.any { it.index == details.defaultAudioIndex })
        assertEquals(all.size, total)
        assertTrue("sort names come back for A–Z jumps", all.all { !it.sortName.isNullOrBlank() })
        // Sorted by name without leading articles ("The Brave..." under B), as the A–Z bar shows it.
        val letters = all.map { dev.raven.core.pages.Browse.letterOf(it.name) }
        assertEquals(letters, letters.sortedBy { if (it == "#") "" else it })
        val (page2, total2) = client.queryPage(query, 1, 1)
        // A full page doesn't ask for the count (server load): -1, "not counted".
        if (total2 >= 0) assertEquals(total, total2)
        if (total > 1) assertEquals(all[1].id, page2.single().id)
        // Where each letter starts matches the full list.
        for (letter in all.map { dev.raven.core.pages.Browse.letterOf(it.name) }.distinct().filter { it != "#" }) {
            val start = client.queryPage(dev.raven.core.pages.Browse.before(query, letter)!!, 0, 0).second
            println("$letter starts at $start")
            assertEquals(dev.raven.core.pages.Browse.letterOf(all[start].name), letter)
            assertEquals(start, dev.raven.core.pages.Browse.firstOfLetter(all, letter, start, descending = false))
        }
        val unwatched = client.queryPage(options.copy(watched = dev.raven.core.pages.WatchFilter.WATCHED).query(library.id, library.collection), 0, 100).second
        println("Watched: $unwatched of $total")
        assertTrue(unwatched <= total)
    }

    /**
     * A group on two playlists only their owner can see: the person who joins can read both at once.
     * Jellyfin's own way of sharing one fails for exactly the people who need it, which no fake shows.
     */
    @Test
    fun `private playlists of a group open for the person who joins`() = runBlocking<Unit> {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        assumeTrue("Needs the Companion", System.getenv("RAVEN_COMPANION") != null)
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), MemorySessionStorage(), { caps() }, settings)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val admin = device("raven-live-joins")
        admin.login(url!!, user, System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val owner = admin.createUser("raven-live-owner", "pw-123")
        try {
            val theirs = device("raven-live-owner")
            theirs.login(url!!, "raven-live-owner", "pw-123")
            val library = theirs.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
            val films = theirs.queryPage(dev.raven.core.pages.BrowseOptions().query(library.id, library.collection), 0, 2).first.map { it.id }
            // Private ones, as other clients and plugins make them (Raven's own are open to everyone, Jellyfin's default).
            val lists = listOf("Release order", "Chronological").map { name ->
                val body = """{"Name":"$name","Ids":[${films.joinToString(",") { "\"$it\"" }}],"UserId":"${theirs.userId}","MediaType":"Video","IsPublic":false}"""
                val id = Regex("\"Id\":\"([^\"]+)\"").find(http(theirs, "${url!!}/Playlists", body).decodeToString())!!.groupValues[1]
                dev.raven.core.partners.GroupTitle(normalizeId(id), name)
            }
            // Jellyfin reads a new playlist's details in the background and writes it again as it finishes.
            kotlinx.coroutines.delay(5_000)
            // The owner's alone until someone joins.
            lists.forEach { assertTrue(it.name, runCatching { admin.playlistItems(it.id) }.isFailure) }
            theirs.askPartner(null, user, lists[0].id, lists[0].name, titles = lists)
            admin.acceptPartner(admin.partners()!!.incoming.first { r -> r.titles.any { it.id == lists[0].id } }.id)
            val groups = admin.partners()!!.groups.filter { g -> lists.any { g.holds(it.id) } }
            assertEquals("the group, once for each title", 2, groups.size)
            lists.forEach { assertEquals(it.name, films, admin.playlistItems(it.id).map { film -> film.id }) }
            admin.leaveGroup(groups.first().wholeId)
            admin.partners()
        } finally {
            admin.deleteUser(owner.id)
        }
    }

    /**
     * Home's row of what's watched with groups in the Companion's one answer (`/Raven/Home/Together`), against
     * the same titles asked for one by one: a show, a film, a playlist holding the show, and a collection list
     * the same parts in the same order, with the user's own marks, each group's next and where everyone is.
     */
    @Test
    fun `the groups' row in one answer says what each title says on its own`() = runBlocking<Unit> {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        assumeTrue("Needs the Companion", System.getenv("RAVEN_COMPANION") != null)
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), MemorySessionStorage(), { caps() }, settings)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val me = device("raven-live-row").also { it.login(url!!, user, System.getenv("JELLYFIN_PASSWORD").orEmpty()) }
        assertTrue(me.companion()!!.features.contains(dev.raven.core.partners.WatchPartners.STANDINGS_FEATURE))
        fun titles(kind: dev.raven.core.model.ItemKind) = dev.raven.core.pages.ItemQuery(types = listOf(kind))
        val shows = me.queryItems(titles(dev.raven.core.model.ItemKind.SERIES))
        val show = shows.first { it.name == "Test Show" }
        val films = me.queryItems(titles(dev.raven.core.model.ItemKind.MOVIE))
        val episodes = me.titleItems(show.id)
        assertTrue("a placed special and two seasons", episodes.any { it.seasonNumber == 0 } && episodes.size >= 3)
        val list = me.createPlaylist("Raven groups list", listOf(films[1].id) + shows.map { it.id } + films[0].id)
        val set = me.createCollection("Raven groups set", films.take(2).map { it.id })
        val other = me.createUser("raven-live-row-other", "pw-123")
        // The user's own mark on the second part: never taken for the group's.
        val mine = episodes[1]
        try {
            me.setPlayed(mine.id, true)
            val theirs = device("raven-live-row-other").also { it.login(url!!, "raven-live-row-other", "pw-123") }
            val shared = listOf(show.id to show.name, films[2].id to films[2].name, list to "Raven groups list", set to "Raven groups set")
                .map { (id, name) -> dev.raven.core.partners.GroupTitle(id, name) }
            me.askPartner(other.id, null, show.id, show.name, titles = shared)
            theirs.acceptPartner(theirs.partners().incoming.single().id)
            fun List<dev.raven.core.partners.WatchGroup>.of(title: String) = single { g -> g.others.any { it.id == other.id } && g.holds(title) }.id
            val groups = me.partners().groups
            // The user is one part into the show with the group, the other person two; the film is seen by the user alone.
            me.markForGroups(listOf(groups.of(show.id)), listOf(episodes[0].id))
            theirs.markForGroups(listOf(groups.of(show.id)), episodes.take(2).map { it.id })
            me.markForGroups(listOf(groups.of(films[2].id)), listOf(films[2].id))
            // Everything afresh, the server having saved the user's own mark (it keeps a press a moment first).
            kotlinx.coroutines.withTimeout(30_000) {
                while (!me.getItem(mine.id).user.played) { kotlinx.coroutines.delay(500); me.forgetAnswers() }
            }
            me.forgetAnswers()

            val answer = me.groupTitles()!!
            val standings = me.groupStandings()
            for (t in shared) {
                val alone = dev.raven.core.partners.KeepUp.of(t.id, me.titleItems(t.id), me.partnerProgress(t.id), me.partners().groups)
                println("${t.name}: ${standings[t.id]}")
                assertTrue(t.name, alone.order.isNotEmpty())
                assertEquals(t.name, alone, standings[t.id])
            }
            assertEquals(setOf(mine.id), standings.getValue(show.id).mine)

            val cards = me.togetherCards().cards.filter { c -> shared.any { it.id == c.titleId } }.associate { it.titleId to it }
            println("Cards: ${cards.mapValues { it.value.item.name to it.value.turn }}")
            assertEquals("the show's next with the group", episodes[1].id, cards.getValue(show.id).item.id)
            assertEquals(dev.raven.core.partners.Turn.CATCH_UP, cards.getValue(show.id).turn)
            assertEquals("the film, waiting on the other person", films[2].id, cards.getValue(films[2].id).item.id)
            assertEquals(dev.raven.core.partners.Turn.WAITING, cards.getValue(films[2].id).turn)
            assertEquals("the playlist's first", films[1].id, cards.getValue(list).item.id)
            // What the cards show came along, with its picture's details, as asked for itself.
            val came = answer.cards.associateBy { it.id }
            cards.values.forEach { c -> assertTrue("${c.item.name} came along", c.item.id in came) }
            assertEquals(me.cardsFor(listOf(episodes[1].id)).single().let { it.name to it.images }, came.getValue(episodes[1].id).let { it.name to it.images })

            // As one of them is about to play: only the titles holding it, held back as the whole list says.
            assertEquals("nothing to ask without a schedule", emptyList<dev.raven.core.partners.WatchGroup>(), me.partnersPlaying(episodes[2].id))
            me.proposeSchedule(groups.of(show.id), dev.raven.core.partners.GroupSchedule(together = true))
            theirs.partners().groups.of(show.id).let { id -> theirs.voteSchedule(id, theirs.partners().groups.first { it.id == id }.pending!!.id, true) }
            val whole = me.partners().groups.filter { it.others.any { o -> o.id == other.id } }.flatMap { it.titles }.associateBy { it.id }
            for ((plays, holding) in listOf(episodes[2].id to setOf(show.id, list), films[0].id to setOf(list, set), films[2].id to setOf(films[2].id))) {
                val told = me.partnersPlaying(plays)!!.flatMap { it.titles }.associateBy { it.id }
                assertEquals(holding, told.keys)
                for ((id, title) in told) {
                    assertEquals(standings.getValue(id).order, title.order)
                    assertEquals(whole.getValue(id).togetherFromId, title.togetherFromId)
                }
            }
        } finally {
            me.setPlayed(mine.id, false)
            runCatching { me.partners().groups.filter { g -> g.others.any { it.id == other.id } }.map { it.wholeId }.distinct().forEach { me.leaveGroup(it) } }
            me.deleteUser(other.id)
            me.deleteList(list)
            me.deleteList(set)
        }
    }

    @Test
    fun `makes and edits playlists and collections`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-lists", "Lists"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val library = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
        val movies = client.queryPage(dev.raven.core.pages.BrowseOptions().query(library.id, library.collection), 0, 3).first
        assumeTrue("Needs three movies", movies.size == 3)

        val playlist = client.createPlaylist("Raven test list", movies.take(2).map { it.id })
        try {
            // Each step's order on its own, so a failure says whether making or adding moved things.
            val made = client.playlistItems(playlist).map { it.name }
            println("Made with ${movies.take(2).map { it.name }}: $made")
            assertEquals("made in the order given", movies.take(2).map { it.name }, made)
            client.addToPlaylist(playlist, listOf(movies[2].id))
            // Read straight back: the edit drops the client's kept answer for this playlist.
            var items = client.playlistItems(playlist)
            println("After adding ${movies[2].name}: ${items.map { it.name }}")
            assertEquals("added at the end", movies.map { it.name }, items.map { it.name })
            assertTrue(items.all { it.playlistEntryId != null })
            client.movePlaylistItem(playlist, items[2].playlistEntryId!!, 0)
            items = client.playlistItems(playlist)
            assertEquals(listOf(movies[2].id, movies[0].id, movies[1].id), items.map { it.id })
            client.removeFromPlaylist(playlist, listOf(items[1].playlistEntryId!!))
            assertEquals(listOf(movies[2].id, movies[1].id), client.playlistItems(playlist).map { it.id })
            client.renamePlaylist(playlist, "Renamed list")
            assertEquals("Renamed list", client.getItem(playlist).name)
        } finally {
            client.deleteList(playlist)
        }
        assertTrue(client.playlists().none { it.id == playlist })

        assertTrue(client.account().canManageCollections)
        val collection = client.createCollection("Raven test set", listOf(movies[0].id))
        try {
            client.addToCollection(collection, listOf(movies[1].id))
            assertEquals(setOf(movies[0].id, movies[1].id), client.collectionItems(collection).map { it.id }.toSet())
            client.removeFromCollection(collection, listOf(movies[0].id))
            assertEquals(listOf(movies[1].id), client.collectionItems(collection).map { it.id })
        } finally {
            client.deleteList(collection)
        }
    }

    @Test
    fun `browses and plays music`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-music", "Music"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val library = client.views().firstOrNull { it.collection == dev.raven.core.model.CollectionKind.MUSIC }
        assumeTrue("No music library", library != null)
        val (albums, total) = client.queryPage(dev.raven.core.pages.BrowseOptions().query(library!!.id, library.collection), 0, 50)
        println("Albums ($total): ${albums.map { "${it.name} by ${it.albumArtist}" }}")
        assertTrue(albums.isNotEmpty() && albums.all { it.kind == ItemKind.MUSIC_ALBUM })
        val album = albums.maxBy { client.albumTracks(it.id).size }
        val tracks = client.albumTracks(album.id)
        println("Tracks of ${album.name}: ${tracks.map { "${it.indexNumber}. ${it.name} (${it.album}, ${it.artists})" }}")
        assertEquals(tracks.sortedBy { it.indexNumber }, tracks)
        assertTrue(tracks.all { it.kind == ItemKind.AUDIO && it.albumId == album.id })
        val (artists, artistCount) = client.albumArtists(library.id, 0, 50)
        println("Artists ($artistCount): ${artists.map { it.name + " " + it.kind }}")
        assertTrue(artists.all { it.kind == ItemKind.MUSIC_ARTIST })
        val artist = artists.first()
        println("Albums by ${artist.name}: ${client.artistAlbums(artist.id).map { it.name }}")
        assertTrue(client.artistAlbums(artist.id).isNotEmpty())
        println("Instant mix: ${client.instantMix(tracks.first().id).size} tracks")
        val plan = client.resolvePlayback(tracks.first().id, isAudio = true, startMs = 0, forceTranscode = false, audioIndex = null, subtitleIndex = null)
        println("Plays as ${plan.method}: ${plan.url.substringBefore('?')}")
    }

    @Test
    fun `watches and records live TV`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        assumeTrue("Needs a tuner; tools/live-library.sh's server has none", System.getenv("JELLYFIN_FIXTURE") == null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-tv-guide", "Live TV"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Live TV isn't set up", client.liveTvAvailable())
        val channels = client.liveChannels()
        println("Channels: ${channels.map { "${it.number} ${it.name}: ${it.now?.title}" }}")
        assertTrue(channels.isNotEmpty() && channels.all { it.item.kind == ItemKind.TV_CHANNEL && it.item.isPlayable })
        val now = System.currentTimeMillis()
        val guide = client.guide(channels.map { it.id }, now, now + 6 * 3_600_000)
        println("Guide: ${guide.size} programmes, e.g. ${guide.take(3).map { "${it.title} ${it.channelId.take(8)} ${java.time.Instant.ofEpochMilli(it.startMs)}" }}")
        assertTrue(guide.isNotEmpty() && guide.all { p -> channels.any { it.id == p.channelId } })
        assertTrue(guide.any { it.isAiring(now) })

        val plan = client.resolvePlayback(channels.first().id, isAudio = false, startMs = 0, forceTranscode = false, audioIndex = null, subtitleIndex = null)
        println("Channel plays as ${plan.method}: ${plan.url.substringBefore('?')}")

        val later = guide.first { it.startMs > now }
        client.record(later.id)
        val scheduled = client.guide(listOf(later.channelId), later.startMs, later.endMs).first { it.id == later.id }
        println("Scheduled: ${scheduled.title} timer ${scheduled.timerId}")
        assertNotNull(scheduled.timerId)
        client.cancelRecording(scheduled.timerId!!)
        assertEquals(null, client.guide(listOf(later.channelId), later.startMs, later.endMs).first { it.id == later.id }.timerId)
        println("Recordings: ${client.recordings().size}")
    }

    /** Local and remote addresses against the real server: 127.0.0.1 as "local", localhost as "remote". */
    @Test
    fun `addresses at home and away`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-addresses", "Addresses"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val port = io.ktor.http.Url(url).port
        val check = client.testAddress("127.0.0.1:$port")
        println("Test 127.0.0.1:$port -> ${check.summary().english()}")
        assertTrue(check.ok)
        // A local address that answers nowhere: the remote one is used.
        assertEquals(SessionState.VALID, client.saveServerAddresses(url, local = "http://10.255.255.1:$port", vpn = null, remote = "http://127.0.0.1:$port"))
        assertEquals("http://127.0.0.1:$port", client.serverUrl)
        assertTrue(client.views().isNotEmpty())
        // Both answer: local wins.
        assertEquals(SessionState.VALID, client.saveServerAddresses(url, local = "http://127.0.0.1:$port", vpn = "http://10.255.255.1:$port", remote = "http://localhost:$port"))
        assertEquals("http://127.0.0.1:$port", client.serverUrl)
    }

    /** Codec filters against the real server: the codecs its films use find them; others find none. */
    @Test
    fun `codec filters`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-codecs", "Codecs"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val movies = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }
        val all = client.queryPage(dev.raven.core.pages.BrowseOptions().query(movies.id, movies.collection), 0, 100)
        val h264 = client.queryPage(dev.raven.core.pages.BrowseOptions(videoCodecs = listOf("h264")).query(movies.id, movies.collection), 0, 100)
        val vc1 = client.queryPage(dev.raven.core.pages.BrowseOptions(videoCodecs = listOf("vc1")).query(movies.id, movies.collection), 0, 100)
        println("Movies: ${all.second}; H.264: ${h264.second} ${h264.first.map { it.name }}; VC-1: ${vc1.second}")
        assertTrue(h264.second > 0)
        assertEquals(h264.first.size, h264.second)
        assertEquals(0, vc1.second)
        val eightSdr = client.queryPage(dev.raven.core.pages.BrowseOptions(videoCodecs = listOf("h264"), bitDepths = listOf(8), videoRanges = listOf("sdr")).query(movies.id, movies.collection), 0, 100)
        val tenBit = client.queryPage(dev.raven.core.pages.BrowseOptions(bitDepths = listOf(10)).query(movies.id, movies.collection), 0, 100)
        println("H.264 8-bit SDR: ${eightSdr.second}; 10-bit: ${tenBit.second}")
        val shows = client.views().firstOrNull { it.collection == dev.raven.core.model.CollectionKind.TV_SHOWS }
        if (shows != null) {
            val showsH264 = client.queryPage(dev.raven.core.pages.BrowseOptions(videoCodecs = listOf("h264")).query(shows.id, shows.collection), 0, 100)
            println("Shows with H.264 episodes: ${showsH264.first.map { it.name }}")
        }
    }

    /** A playback report saved on the real server as a client log. */
    @Test
    fun `client log`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-log", "Log"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val name = client.sendClientLog(dev.raven.core.playback.PlaybackReport("Raven", "test", "now", caps(), dev.raven.core.playback.PlaybackSettings()).render { it.english() })
        println("Client log saved as $name")
        assertTrue(name.isNotBlank())
    }

    @Test
    fun `chats in a watch-together group through the companion plugin`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), MemorySessionStorage(), { caps() }, settings)
        val tv = device("raven-live-chat-tv")
        tv.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val info = tv.companion()
        assumeTrue("The Raven Companion plugin isn't installed", info?.chat == true)
        // The phone signs in as the same user but doesn't join: it chats for the TV.
        val phone = device("raven-live-chat-phone")
        phone.login(url, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())

        tv.syncPlayCreate("Raven chat test")
        try {
            val group = tv.syncPlayGroups().first { it.name == "Raven chat test" }
            assertTrue(tv.chatMessages(group.id, -1, 0).messages.isEmpty())
            val waiting = async(Dispatchers.IO) { phone.chatMessages(group.id, 0, 10_000) }
            delay(500)
            val sent = tv.sendChat(group.id, dev.raven.core.companion.ChatKind.TEXT, "hello from the couch", 61_000)
            val page = waiting.await()
            assertEquals(listOf("hello from the couch"), page.messages.map { it.text })
            assertEquals(61_000L, page.messages.single().positionMs)
            assertEquals(tv.userId, sent.userId)
            assertTrue(sent.sentAtMs > 0)

            val reaction = phone.sendChat(group.id, dev.raven.core.companion.ChatKind.REACTION, "😂", null)
            assertEquals(dev.raven.core.companion.ChatKind.REACTION, reaction.kind)
            val rejected = runCatching { phone.sendChat(group.id, dev.raven.core.companion.ChatKind.REACTION, "not an emoji", null) }.exceptionOrNull()
            assertTrue("$rejected", rejected is dev.raven.core.companion.ChatRejected)
        } finally {
            tv.syncPlayLeave()
        }
        val gone = runCatching { phone.chatMessages(tv.syncPlayGroups().firstOrNull()?.id ?: "00000000-0000-0000-0000-000000000000", -1, 0) }.exceptionOrNull()
        assertTrue("$gone", gone is dev.raven.core.companion.ChatForbidden)
    }

    @Test
    fun `two people write in a shared script at once`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), MemorySessionStorage(), { caps() }, settings)
        val owner = device("raven-live-script-owner")
        owner.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("The Raven Companion plugin with shared scripts isn't installed", owner.companion()?.features?.contains("scripts") == true)
        assumeTrue("Needs an admin to make a second user", owner.account().isAdmin)
        // A second writer, made once on this test server.
        val writerName = "raven-writer"
        val writerUser = owner.users().firstOrNull { it.name == writerName } ?: owner.createUser(writerName, "writer-pw")
        val writer = device("raven-live-script-writer")
        writer.login(url, writerName, "writer-pw")

        assertTrue(owner.sharingUsers().any { it.id == writerUser.id })
        val doc = owner.createSharedScript("Title: Night Shift\n\nINT. DINER - NIGHT\n\nSam waits.", listOf(writerUser.id))
        val id = doc.info.id
        try {
            assertEquals("Night Shift", doc.info.title)
            assertTrue(writer.sharedScripts().any { it.id == id })
            fun session(client: JellyfinClient, who: String) = SharedScriptSession(client, this, id, SharedScriptSession.fresh(doc), {}, {}, newEditId = { "$who-" + java.util.UUID.randomUUID() })
            val a = session(owner, "owner").also { it.start() }
            val b = session(writer, "writer").also { it.start() }
            delay(500)
            a.edit(a.text.value + " Rain on the glass.", a.text.value.length + 19)
            b.edit(b.text.value.replace("NIGHT", "LATE NIGHT"), 20)
            val expected = "Title: Night Shift\n\nINT. DINER - LATE NIGHT\n\nSam waits. Rain on the glass."
            withTimeout(15_000) {
                while (a.text.value != expected || b.text.value != expected || a.pending.value || b.pending.value) delay(100)
            }
            assertEquals(expected, writer.sharedScript(id).text)

            // Story data: a bio written by one shows up for the other, credited and stamped.
            val sam = dev.raven.core.writing.story.Story.detectedId("characters", "SAM")
            a.changeStory(listOf(dev.raven.core.writing.story.Story.setEntry(sam, "characters", "SAM", "Night cook")))
            withTimeout(15_000) { while (b.story.value.entry(sam)?.notes != "Night cook" || a.pending.value) delay(100) }
            val record = writer.sharedScript(id).records.single { it.id == sam }
            assertEquals(owner.userId, record.updatedBy)
            assertTrue(record.updatedAt > 0)
            // The whole history, and the script as it was before anyone typed.
            val log = owner.scriptLog(id, 1)
            assertEquals(3, log.size)
            assertEquals(1, log.count { it.records.isNotEmpty() })
            assertEquals(setOf(owner.userId, writer.userId), log.map { it.userId }.toSet())
            assertEquals(doc.text, owner.scriptAt(id, 0).text)
            assertTrue(owner.scriptAt(id, 0).records.isEmpty())
            a.close(); b.close()

            // Someone who wasn't invited can't open it; once removed, the writer can't either.
            owner.setScriptMembers(id, emptyList())
            assertTrue(runCatching { writer.sharedScript(id) }.exceptionOrNull() is ScriptUnavailable)
            assertTrue(runCatching { writer.deleteSharedScript(id) }.exceptionOrNull() is ScriptUnavailable)
        } finally {
            owner.deleteSharedScript(id)
        }
        assertTrue(owner.sharedScripts().none { it.id == id })
    }

    @Test
    fun `library health reads the server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-health", "Health"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val scan = client.healthScan(null)
        assertTrue(scan.titles.isNotEmpty())
        // Every movie's file was read; shows carry their episodes'.
        assertTrue(scan.titles.filter { it.item.kind == dev.raven.core.model.ItemKind.MOVIE }.all { it.files.isNotEmpty() })
        val found = dev.raven.core.diagnostics.LibraryHealth.findings(scan, caps(), dev.raven.core.playback.PlaybackSettings())
        println("Health: ${scan.titles.size} titles, ${scan.missingEpisodes.size} missing episodes; " + found.entries.joinToString { "${it.key}=${it.value.size}" })
        // Each library on its own reads a part of the whole.
        val libraries = client.views().filter { it.collection == dev.raven.core.model.CollectionKind.MOVIES || it.collection == dev.raven.core.model.CollectionKind.TV_SHOWS }
        assertTrue(libraries.sumOf { client.healthScan(it.id).titles.size } <= scan.titles.size + 1)
    }

    @Test
    fun `bulk edit and field locks round-trip on the server`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-bulk", "Bulk"), MemorySessionStorage(), { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Needs an admin", client.account().isAdmin)
        val movies = client.healthScan(null).titles.map { it.item }.filter { it.kind == dev.raven.core.model.ItemKind.MOVIE }.take(2)
        assumeTrue("Needs two movies", movies.size == 2)
        val before = movies.map { client.metadata(it.id) }
        try {
            val edit = dev.raven.core.admin.BulkEdit(
                addTags = setOf("raven-bulk-test"), officialRating = "PG-13",
                lock = setOf(dev.raven.core.admin.LockableField.OVERVIEW, dev.raven.core.admin.LockableField.TAGS),
            )
            val result = edit.run(client, movies)
            assertEquals(2, result.changed)
            assertTrue(result.failed.isEmpty())
            movies.forEach { m ->
                val now = client.metadata(m.id)
                assertTrue("raven-bulk-test" in now.tags)
                assertEquals("PG-13", now.officialRating)
                assertEquals(setOf("Overview", "Tags"), now.lockedFields.toSet())
            }
            // Nothing to do the second time.
            assertEquals(2, edit.run(client, movies).unchanged)
        } finally {
            before.forEach { client.saveMetadata(it) }
        }
        assertEquals(before.map { it.tags }, movies.map { client.metadata(it.id).tags })
        // Theme music: the test library has none.
        assertTrue(client.themeMusicInfo(movies.first().id).songs.isEmpty())
    }

    @Test
    fun `next in collection follows a saga in release order`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val saga = client.collections().firstOrNull { client.collectionItems(it.id).size >= 2 }
        assumeTrue("Needs a collection of two or more films", saga != null)
        val films = client.collectionItems(saga!!.id)
        val first = films.minBy { it.productionYear ?: 0 }
        assertTrue("The film knows its collection", client.collectionsOf(first.id).any { it.id == saga.id })
        val next = client.nextInCollection(first)
        println("After ${first.name} (${first.productionYear}) in ${saga.name}: ${next?.name} (${next?.productionYear})")
        assertTrue(next != null && (next.productionYear ?: 0) >= (first.productionYear ?: 0))
    }

    @Test
    fun `lyrics come timed or plain, and none is null`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val music = client.views().filter { it.collection == dev.raven.core.model.CollectionKind.MUSIC }
        val songs = music.flatMap { lib -> client.albumArtists(lib.id, 0, 20).first }.flatMap { a -> client.artistAlbums(a.id) }.flatMap { client.albumTracks(it.id) }
        assumeTrue("Needs songs", songs.isNotEmpty())
        val found = songs.associate { it.name to runCatching { client.lyrics(it.id) } }
        println("Lyrics: " + found.mapValues { (_, r) -> r.fold({ l -> l?.let { "${if (it.synced) "timed" else "plain"} ${it.lines.size}" } ?: "none" }, { "error ${it.message}" }) })
        assertTrue("No request fails", found.values.all { it.isSuccess })
        val timed = found.values.mapNotNull { it.getOrNull() }.firstOrNull { it.synced }
        assumeTrue("Needs a song with an .lrc beside it", timed != null)
        assertEquals(1_000L, timed!!.lines.first().startMs)
        assertEquals(1, timed.currentIndex(5_000))
    }

    @Test
    fun `watching stats from what's been finished`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        // Something finished just now, so there's a history to count.
        val film = client.views().flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 5, false).first }.first { it.kind == ItemKind.MOVIE }
        client.setPlayed(film.id, true)
        val history = client.watchHistory()
        println("History: ${history.size} items, first ${history.firstOrNull()?.name} plays=${history.firstOrNull()?.user?.playCount} last=${history.firstOrNull()?.user?.lastPlayedMs}")
        assertTrue(history.any { it.id == film.id && it.user.lastPlayedMs != null })
        val stats = dev.raven.core.stats.WatchStatsBuilder.build(history, null)
        println("All time: ${stats.films} films, ${stats.episodes} episodes, ${stats.songs} songs, ${dev.raven.core.stats.WatchStatsBuilder.duration(stats.watchMinutes)}")
        assertTrue(stats.films >= 1)
    }

    @Test
    fun `credit scenes are found in the scrub thumbnails`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        // A film with thumbnails, credits from 6:00 to 7:30 and a scene after them, tagged as TMDb would.
        val found = client.search("Night Lantern").movies.firstOrNull()
        assumeTrue("Needs the credits test film", found != null)
        val film = client.getItem(found!!.id)
        assertTrue(dev.raven.core.playback.CreditScenes.TAG_AFTER in film.tags)
        val info = client.trickplay(film.id, null)
        assumeTrue("Needs its thumbnails", info != null)
        val perSheet = info!!.tileColumns * info.tileRows
        val frames = (0 until info.thumbnailCount).map { i ->
            val sheet = javax.imageio.ImageIO.read(java.net.URI(client.trickplaySheetUrl(film.id, info, i / perSheet)).toURL().openConnection().apply {
                setRequestProperty("Authorization", client.authorizationHeader())
            }.getInputStream())
            val x0 = (i % perSheet % info.tileColumns) * info.width
            val y0 = (i % perSheet / info.tileColumns) * info.height
            val w = info.width
            val h = info.height
            val luma = IntArray(w * h)
            val sat = IntArray(w * h)
            for (k in 0 until w * h) {
                val p = sheet.getRGB(x0 + k % w, y0 + k / w)
                val r = (p shr 16) and 0xFF; val g = (p shr 8) and 0xFF; val b = p and 0xFF
                luma[k] = dev.raven.core.playback.CreditFeatureReader.lumaOf(r, g, b)
                sat[k] = dev.raven.core.playback.CreditFeatureReader.saturationOf(r, g, b)
            }
            dev.raven.core.playback.FrameLuma(w, h, luma, sat)
        }
        val scenes = dev.raven.core.playback.CreditScenes.info(film.runtimeMs!!, film.tags, client.mediaSegments(film.id), film.chapters, frames, info.intervalMs)
        println("Credit scenes: ${scenes.skips} ${scenes.certainty}; credits frames: " + String(dev.raven.core.playback.CreditScenes.verdicts(dev.raven.core.playback.CreditScenes.features(frames), info.intervalMs)))
        assertEquals(dev.raven.core.playback.CreditCertainty.CONFIRMED, scenes.certainty)
        val skip = scenes.skips.single()
        assertEquals(360_000L, skip.creditsStartMs)
        assertEquals(450_000L, skip.sceneStartMs)
    }

    @Test
    fun `a second subtitle comes as SRT and reads into lines`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val films = client.views().flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }.filter { it.kind == ItemKind.MOVIE || it.kind == ItemKind.SERIES }
        val withSubs = films.filter { it.kind == ItemKind.MOVIE }.map { client.mediaSource(it.id) to it }
            .firstOrNull { (source, _) -> dev.raven.core.playback.SecondSubtitles.choices(source, null).isNotEmpty() }
        assumeTrue("Needs a film with a text subtitle", withSubs != null)
        val (source, film) = withSubs!!
        val choice = dev.raven.core.playback.SecondSubtitles.choices(source, null).first()
        val text = java.net.URI(client.subtitleFileUrl(film.id, source, choice.index, "srt")).toURL().openConnection().apply {
            setRequestProperty("Authorization", client.authorizationHeader())
        }.getInputStream().readBytes().decodeToString()
        val cues = dev.raven.core.playback.SecondSubtitles.parse(text)
        println("${film.name} · ${choice.title}: ${cues.size} lines, first ${cues.firstOrNull()}")
        assertTrue(cues.isNotEmpty())
        assertTrue(dev.raven.core.playback.SecondSubtitles.at(cues, cues.first().startMs + 1) != null)
    }

    @Test
    fun `the diary and spoken lines from the Companion plugin`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val features = client.companion()?.features.orEmpty()
        assumeTrue("Needs the Companion plugin with the diary and lines", "diary" in features && "lines" in features)
        val film = client.views().flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 5, false).first }.first { it.kind == ItemKind.MOVIE }
        val logged = client.logWatch(film.id, 1_700_000_000_000, rating = 7, note = "Live test")
        assertEquals(film.id, logged.itemId)
        assertTrue(logged.logged)
        val edited = client.editDiary(logged.id, rating = 0, note = "")
        assertEquals(null, edited.rating)
        assertTrue(client.diary(1_699_000_000_000, 1_701_000_000_000).any { it.id == logged.id })
        client.deleteDiary(logged.id)
        assertTrue(client.diary().none { it.id == logged.id })
        val lines = client.searchLines("need a bigger")
        println("Lines: " + lines.map { "${it.title} ${it.startMs}: ${it.text}" })
        assumeTrue("Needs a film whose subtitles say it", lines.isNotEmpty())
        assertTrue(lines.first().text.contains("bigger", ignoreCase = true))
    }

    /**
     * With RAVEN_COMPANION set (CI's live check installs the plugin built from the same commit),
     * the Companion must load in Jellyfin and answer with the features it offers out of the box, so
     * a plugin that doesn't load fails here instead of every Companion test above quietly skipping.
     */
    @Test
    fun `the Companion plugin loads in Jellyfin and answers`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        assumeTrue("Set RAVEN_COMPANION when the plugin is installed", System.getenv("RAVEN_COMPANION") != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val info = client.companion()
        assertNotNull("GET /Raven/Companion didn't answer", info)
        info!!
        println("Companion ${info.version}: ${info.features.sorted()}")
        val expected = setOf("chat", "partners", "scripts", "metadata", "home", "changes", "formats", "watchedqueue", "playlistrecords", "diary", "lines", "comics")
        assertTrue("Missing: ${expected - info.features}", info.features.containsAll(expected))
        val group = client.serverSettings().groups.first { it.title.english() == "Raven Companion" }
        assertEquals("Installed and answering", group.settings.first { it.label.english() == "Plugin" }.value.english())
    }

    /**
     * The admins' skip marks overview from a real Companion: every library with films or episodes,
     * each show's seasons episode by episode with a state for its intro and credits, why a season
     * has none, and Check now answering (the reads themselves are the nightly tasks').
     */
    @Test
    fun `peak bitrate measured by the Companion's timing check`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Needs the Companion plugin with peaks", client.companion()?.features?.contains("peaks") == true)
        // Runs the nightly "Check file timing" now and waits for it.
        val task = client.tasks().firstOrNull { it.name == "Check file timing" }
        assertNotNull("The Companion's timing task is listed", task)
        client.startTask(task!!.id)
        val deadline = System.currentTimeMillis() + 120_000
        kotlinx.coroutines.delay(1_000)
        while (System.currentTimeMillis() < deadline && client.tasks().first { it.id == task.id }.state != dev.raven.core.admin.TaskState.IDLE) kotlinx.coroutines.delay(1_000)
        // The fixture's films are 30-second Matroska files: measured from their clusters.
        val film = client.search("Third Film").movies.first()
        val peaks = client.bitratePeaks(film.id)
        println("Peaks of ${film.name}: $peaks")
        assertNotNull("Measured", peaks)
        assertTrue(peaks!!.averageBps > 0)
        val ten = peaks.peaks.first { it.seconds == 10 }
        assertTrue("A 10 s peak at or above the average: $peaks", ten.bps >= peaks.averageBps * 9 / 10)
    }

    /** The off-site backup answers, and refuses what it can't use in words, before anything is asked of GitHub. */
    @Test
    fun `the off-site backup refuses what it cannot use`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        assumeTrue("Only on the test library", System.getenv("JELLYFIN_FIXTURE") != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Needs the Companion plugin with the off-site backup", client.companion()?.features?.contains(dev.raven.core.admin.OffsiteStatus.FEATURE) == true)
        assertEquals(dev.raven.core.admin.OffsiteStatus(), client.offsite())
        suspend fun refused(what: suspend () -> Unit) = (runCatching { what() }.exceptionOrNull() as dev.raven.core.words.WordsException).words.key
        assertEquals("srv_offsite_short", refused { client.connectOffsite("sam/backup", "token", "short") })
        assertEquals("srv_offsite_repository_name", refused { client.connectOffsite("backup", "token", "correct horse battery") })
        assertEquals("srv_offsite_not_set_up", refused { client.offsiteFiles() })
        assertEquals("srv_offsite_open_first", refused { client.restoreOffsite(false) })
        assertEquals("srv_offsite_open_first", refused { client.restartForOffsite() })
        assertEquals(dev.raven.core.admin.OffsiteStatus(), client.discardOffsite())
    }

    /** Copies of the user's own marks, and restoring one. Only on the test library: it changes every mark the account has. */
    @Test
    fun `marks go back to a copy and forward again`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        assumeTrue("Only on the test library", System.getenv("JELLYFIN_FIXTURE") != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Needs the Companion plugin with marks copies", client.companion()?.features?.contains(dev.raven.core.diagnostics.MarksCopies.FEATURE) == true)
        suspend fun settled(): dev.raven.core.diagnostics.MarksJob {
            repeat(60) {
                client.marksJob()?.takeIf { !it.working }?.let { return it }
                kotlinx.coroutines.delay(500)
            }
            error("The job never ended: ${client.marksJob()}")
        }
        suspend fun restore(copy: String): dev.raven.core.diagnostics.MarksJob {
            client.restoreMarks(copy)
            return settled().also { assertEquals("$it", listOf(dev.raven.core.diagnostics.MarksJob.Stage.DONE, 0, it.total), listOf(it.stage, it.failed, it.done)) }
        }
        val film = client.search("Third Film").movies.first().id
        suspend fun played(): Boolean { client.forgetAnswers(); return client.getItem(film).user.played }
        // Something to copy, if the server hasn't already.
        client.setFavorite(film, true)
        val copy = client.marksCopies().copies.last()
        restore(copy.id)
        val then = played()
        client.setPlayed(film, !then)
        assertEquals(!then, played())
        client.lookAtMarks(copy.id)
        val look = settled()
        println("Restoring would change: $look")
        assertEquals(dev.raven.core.diagnostics.MarksJob.Stage.READY, look.stage)
        assertEquals(1, look.changes!!.let { if (then) it.watched else it.unwatched })
        assertEquals("only looked", !then, played())
        restore(copy.id)
        assertEquals("back as it was copied", then, played())
        // And undone, by the copy made just before.
        val before = client.marksCopies().copies.first()
        assertTrue("$before", before.beforeRestore)
        restore(before.id)
        assertEquals(!then, played())
        restore(copy.id)
        assertTrue("a favourite added since stays", client.getItem(film).user.isFavorite)
        client.lookAtMarks(copy.id)
        assertEquals("nothing left to change", 0, settled().total)
        client.setFavorite(film, false)
    }

    @Test
    fun `skip marks overview from the Companion plugin`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Needs the Companion plugin with skip marks", client.companion()?.features?.contains(dev.raven.core.companion.SkipMarks.FEATURE) == true)
        val overview = client.skipOverview()
        println("Skip marks: " + overview.libraries.map { "${it.name}: intros ${it.intros?.summary()}, credits ${it.credits.summary()}" })
        assertTrue(overview.libraries.isNotEmpty())
        val titles = client.skipTitles(null, null, gaps = true)
        assertTrue(titles.isNotEmpty())
        val show = titles.firstOrNull { it.show }
        assumeTrue("Needs a show", show != null)
        val detail = client.skipDetail(show!!.id)
        assertTrue(detail.show && detail.seasons.isNotEmpty())
        val episode = detail.seasons.first().episodes.first()
        assertNotNull(episode.intro)
        assertTrue(episode.credits.state in setOf("found", "none", "rejected", "notYet", "missing", "unreadable", "alone", "short"))
        println("${detail.name}: " + detail.seasons.map { "${it.name}: intros ${it.intros.summary()}" })
        client.skipHints(detail.id, detail.seasons.first().number)
        client.checkSkipsNow(detail.id)
        // Found by name.
        assertTrue(client.skipTitles(null, show.name.take(4), gaps = false).any { it.id == show.id })
    }

    @Test
    fun `unwanted tracks are checked by the server's task without changing a file`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        assumeTrue("Needs the Companion plugin with unwanted tracks", client.companion()?.features?.contains(dev.raven.core.admin.TrackDryRun.FEATURE) == true)
        suspend fun task(key: String) = client.tasks().first { it.key == key }
        suspend fun ran(key: String): dev.raven.core.admin.ServerTask {
            val before = task(key).lastRunEnded
            client.startTask(task(key).id)
            repeat(120) { kotlinx.coroutines.delay(500); task(key).let { t -> if (t.state == dev.raven.core.admin.TaskState.IDLE && t.lastRunEnded != before) return t } }
            error("$key did not finish")
        }
        val (rules, tasks) = client.trackRules() to client.trackTasks()
        val check = dev.raven.core.admin.TrackTasks.CHECK
        val schedule = task(check).triggers
        try {
            client.saveTrackRules(dev.raven.core.admin.TrackRules(audio = listOf("en"), subtitles = listOf("eng")))
            assertEquals(listOf("eng"), client.trackRules().audio)
            assertEquals("The server's own language is always kept", listOf("eng"), client.trackRules().always)
            val films = client.views().first { it.collection == dev.raven.core.model.CollectionKind.MOVIES }.id
            val chosen = dev.raven.core.admin.TrackTasks(allowed = false, libraries = listOf(films), newest = 3)
            client.saveTrackTasks(chosen)
            assertEquals(chosen, client.trackTasks())
            assertEquals("Completed", ran(check).lastResult)
            val run = client.trackDryRun()!!
            println("Unwanted tracks: ${run.done} of ${run.total}, ${run.counts}: " + run.files.map { "${it.title.english()}: ${it.detail.english()}" })
            assertTrue("Finished", !run.running && !run.stopped && !run.rulesChanged && run.total == 3 && run.done == 3)
            assertEquals("Every file could be read: ${run.files}", 0, run.counts.failed)
            val changed = client.trackRemovals().changed
            assertEquals("Completed", ran(dev.raven.core.admin.TrackTasks.REMOVE).lastResult)
            assertEquals("Not allowed: nothing is changed", changed, client.trackRemovals().changed)
            val film = client.search("a").movies.firstOrNull()
            if (film != null) assertTrue(client.previewUnwantedTracks(film.id).single().let { it.itemId == film.id && it.tracks.isNotEmpty() })
            // A schedule is kept as it was set.
            val lines = dev.raven.core.admin.TriggerKind.entries.map { dev.raven.core.admin.TaskTrigger(it, minuteOfDay = if (it.wire in setOf("DailyTrigger", "WeeklyTrigger")) 1_245 else 0, day = if (it.wire == "WeeklyTrigger") 5 else 0, everyMinutes = if (it.wire == "IntervalTrigger") 360 else 1) }
            client.setTaskTriggers(task(check).id, lines)
            assertEquals(lines, task(check).triggers)
        } finally {
            client.saveTrackRules(rules)
            client.saveTrackTasks(tasks)
            client.setTaskTriggers(task(check).id, schedule)
        }
    }

    @Test
    fun `server-side settings say whether the Companion plugin works`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val group = client.serverSettings().groups.first { it.title.english() == "Raven Companion" }
        println(dev.raven.core.account.ServerSettings(listOf(group)).render { it.english() })
        assertTrue(group.settings.first { it.label.english() == "Plugin" }.value.english() in setOf("Installed and answering", "Not installed"))
    }

    /**
     * What the details pages and viewing order read from a real server: a special's "airs before"
     * placement (only sent when asked for), the next episode still to air, each episode's people, a
     * show's airing, and an item's file facts. Against tools/live-library.sh's library
     * (JELLYFIN_FIXTURE set) every one must be there; on another library what's found is printed.
     */
    @Test
    fun `details parts and viewing order read real answers`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val strict = System.getenv("JELLYFIN_FIXTURE") != null
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        val shows = client.views().flatMap { client.libraryPage(it, dev.raven.core.LibrarySort.NAME, 0, 50, false).first }.filter { it.kind == ItemKind.SERIES }
        assumeTrue("Needs a show", shows.isNotEmpty())
        val show = shows.firstOrNull { it.name == "Test Show" } ?: shows.first()
        val full = client.getItem(show.id)
        println("Airing: ${full.airing} studios=${full.studios} people=${full.people.map { "${it.name}/${it.type}" }}")
        val all = client.allEpisodes(show.id)
        val specials = all.filter { it.seasonNumber == 0 }
        println("Specials: " + specials.map { "${it.name} before=${it.airsBeforeSeason}/${it.airsBeforeEpisode} after=${it.airsAfterSeason}" })
        val order = dev.raven.core.episodes.UpNext.inOrder(all)
        println("Viewing order: " + order.map { dev.raven.core.details.DetailsFacts.label(it).english() })
        val next = client.nextAiring(show.id)
        println("Next to air: ${next?.let { dev.raven.core.details.DetailsFacts.nextAiringLine(it) }}")
        val people = client.episodePeople(show.id)
        println("Episode people: " + people.mapValues { (_, p) -> p.map { it.name } })
        val episode = order.firstOrNull { !it.isMissing && it.seasonNumber != 0 }
        val facts = episode?.let { client.getItem(it.id).facts }
        println("File: ${facts?.let(dev.raven.core.details.DetailsFacts::technical)}")
        if (!strict) return@runBlocking
        // The fixture: S01E01, S01E02, the special before S2:E1, S2:E1, then S2:E2 dated 2030.
        assertEquals("Continuing", full.airing?.status)
        assertEquals(listOf("Sunday"), full.airing?.days)
        assertTrue("the network", "Raven Pictures" in full.studios)
        assertEquals("the special's placement arrives", 2, specials.single().airsBeforeSeason)
        assertEquals(listOf("S1:E1", "S1:E2", "Special 1", "S2:E1", "S2:E2"), order.map { dev.raven.core.details.DetailsFacts.label(it).english() })
        assertEquals("S2:E2 is the next to air", order.last().id, next?.id)
        assertTrue("each episode's people", people.values.any { list -> list.any { it.name == "Maya Ortiz" } })
        assertNotNull("an episode's file", facts?.video)
        assertTrue("its sound", facts!!.audio.isNotEmpty())
        assertTrue("its chapters", client.getItem(episode!!.id).chapters.size >= 2)
    }

    /**
     * Receivers on the Companion: one device's summary names its receiver and how it sends sound;
     * another device on it hears those choices (never its own); an admin finds the summary in the
     * household's devices.
     */
    @Test
    fun `receivers on the Companion`(): Unit = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        fun device(id: String) = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", id, id), object : SessionStorage {
            override suspend fun load(): StoredSession? = null
            override suspend fun save(session: StoredSession) {}
            override suspend fun clear() {}
        }, { caps() }, settings)
        val user = System.getenv("JELLYFIN_USER") ?: "raven"
        val password = System.getenv("JELLYFIN_PASSWORD").orEmpty()
        val a = device("raven-rx-living-room").also { it.login(url!!, user, password) }
        val b = device("raven-rx-den").also { it.login(url!!, user, password) }
        assumeTrue("No Companion devices on this server", a.companion()?.features?.contains("devices") == true)
        val receiver = "RAVEN-TEST-AVR-${System.currentTimeMillis() % 100000}"
        val summary = dev.raven.core.playback.DeviceSummary(
            "raven-rx-living-room", "AFTKRT", "Raven live", 0,
            output = dev.raven.core.playback.OutputFacts(receiver, "HDMI", 8, listOf("dts", "dtshd"), model = "AVR-S540BT"),
            sound = dev.raven.core.playback.SoundChoices(listOf("dts")),
            picture = dev.raven.core.playback.PictureFacts(hdr = listOf("HDR10"), rates = listOf("23.976", "60"), choices = dev.raven.core.playback.PictureChoices(eightBitOnly = listOf("hevc"))),
        )
        a.sendDeviceSummary(summary)
        try {
            // Fixes follow the receiver: the den hears the living room's choice, by any spelling of the name. Asked
            // over loopback (CI's server) the Companion can't tell which home it is, and offers nothing.
            val loopback = java.net.InetAddress.getByName(java.net.URI(url!!).host).isLoopbackAddress
            assertEquals(if (loopback) emptyList() else listOf(listOf("dts")), b.receiverChoices(receiver.lowercase()).map { it.decodeHere })
            assertTrue("a device never hears its own choices back", a.receiverChoices(receiver).isEmpty())
            // The conversion reader answers for the caller's own plays only: nothing running is "no content".
            if (a.companion()?.features?.contains("conversion") == true) {
                assertEquals(204, a.get("Raven", "Playback", "Conversion", query = mapOf("playSessionId" to "raven-live-none")).status.value)
            }
            // Admins (others are refused): the summary as it was sent, model and picture facts included.
            runCatching { a.householdDevices() }.getOrNull()?.let { devices ->
                val kept = devices.singleOrNull { it.deviceId == "raven-rx-living-room" }?.summary
                assertEquals(receiver, kept?.output?.name)
                assertEquals("AVR-S540BT", kept?.output?.model)
                assertEquals(listOf("hevc"), kept?.picture?.choices?.eightBitOnly)
            }
        } finally {
            runCatching { a.forgetHouseholdDevice(a.userId!!, "raven-rx-living-room") }
        }
    }

    /**
     * Tonight on a real server: the deal finds titles (a Random query once sent two sort
     * orders for one field, which 12.4 refuses, so every deal came back empty) and, with the Companion,
     * a night takes the picks, narrows (no one else here keeps everything) and counts a vote.
     */
    @Test
    fun `a movie night deals from a real library`() = runBlocking {
        assumeTrue("Set JELLYFIN_URL to run", url != null)
        val client = JellyfinClient(OkHttp.create(), ClientIdentity("Raven", "test", "raven-live-test", "Live test"), storage, { caps() }, settings)
        client.login(url!!, System.getenv("JELLYFIN_USER") ?: "raven", System.getenv("JELLYFIN_PASSWORD").orEmpty())
        // The fixture's films are unwatched; its episodes may have been played by other live tests.
        val candidates = dev.raven.core.nights.NightCandidates.gather(client, null, emptyMap(), setOf(client.userId!!))
        assertTrue("candidates from the library", candidates.isNotEmpty())
        val picks = dev.raven.core.nights.Deal.deal(candidates, dev.raven.core.nights.NightTime.ALL_NIGHT, dev.raven.core.nights.Mood.ANYTHING)
        assertTrue("dealt: $picks", picks.isNotEmpty())
        // The age limit goes by each title's own rating (lists carry it): under 13+, only rated titles up to 13 (the fixture's "Third Film" is PG-13).
        val scale = dev.raven.core.family.RatingScale.of(client.parentalRatings())
        val teen = dev.raven.core.nights.Deal.deal(candidates, dev.raven.core.nights.NightTime.ALL_NIGHT, dev.raven.core.nights.Mood.ANYTHING,
            age = dev.raven.core.nights.AgeLimit.THIRTEEN, scale = scale)
        assertTrue("13+: $teen", teen.all { (scale.ageOf(it.item.officialRating) ?: 99) <= 13 })
        if (System.getenv("JELLYFIN_FIXTURE") != null) assertTrue("the fixture's PG-13 film is dealt under 13+: $teen", teen.any { it.item.officialRating == "PG-13" })
        if (System.getenv("RAVEN_COMPANION") == null) return@runBlocking
        val night = client.startNight(dev.raven.core.nights.GuestRules())
        try {
            assertTrue("the host has the guests' code", night.code != null && client.nightGuestUrl(night.code!!)!!.endsWith("/Raven/Night/${night.code}"))
            // The host alone: Rewatches welcome keeps every candidate, and those the host hasn't watched are the fresh ones.
            val ids = candidates.map { it.first.id }
            val narrowed = client.narrowNight(night.id, ids, dev.raven.core.nights.WatchedBefore.REWATCHES)
            assertEquals(ids.distinct(), narrowed.keep)
            assertEquals(candidates.filter { !it.first.user.played }.map { it.first.id }.toSet(), narrowed.fresh)
            val withPicks = client.setNightPicks(night.id, picks.map { it.id })
            assertEquals(picks.map { it.id }, withPicks.picks.map { it.itemId })
            assertEquals(1, client.voteInNight(night.id, picks.first().id).tally[picks.first().id])
            assertTrue(client.movieNights().any { it.id == night.id && it.isHost })
        } finally {
            client.endNight(night.id)
        }
    }
}
