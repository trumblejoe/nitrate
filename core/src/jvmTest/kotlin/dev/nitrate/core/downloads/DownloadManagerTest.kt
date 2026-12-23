package dev.nitrate.core.downloads

import dev.nitrate.core.words.english
import dev.nitrate.core.jellyfin.ClientIdentity
import dev.nitrate.core.jellyfin.JellyfinClient
import dev.nitrate.core.jellyfin.SessionStorage
import dev.nitrate.core.jellyfin.StoredSession
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.SubtitleDelivery
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.PlaybackSettingsRepository
import dev.nitrate.core.playback.caps
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class DownloadManagerTest {
    private val root = Files.createTempDirectory("nitrate-downloads").toFile()
    private val video = ByteArray(10_000) { (it % 251).toByte() }
    private val transcoded = ByteArray(3_000) { (it % 7).toByte() }
    private val requests = mutableListOf<HttpRequestData>()
    private val posted = mutableListOf<String>()
    private val groupCalls = mutableListOf<String>()

    /** Swaps in a failure for download requests. */
    private var failDownloads: (MockRequestHandleScope.() -> HttpResponseData)? = null
    private var showEpisodes = episodesJson(watched = setOf(1))
    private var itemJson = ITEM
    private var remoteUserData = """{"Played":false,"PlaybackPositionTicks":0}"""

    private val engine = MockEngine { request ->
        requests += request
        val path = request.url.encodedPath
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        when {
            path.endsWith("/Users/AuthenticateByName") -> respond("""{"User":{"Id":"$USER","Name":"joe"},"AccessToken":"tok"}""", headers = json)
            path.endsWith("/Download") || path.contains("/stream.mp4") -> failDownloads?.invoke(this) ?: if (path.endsWith("/Download")) {
                val from = request.headers[HttpHeaders.Range]?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                if (from != null) {
                    respond(ByteReadChannel(video.copyOfRange(from, video.size)), HttpStatusCode.PartialContent, headersOf(HttpHeaders.ContentLength, (video.size - from).toString()))
                } else {
                    respond(ByteReadChannel(video), HttpStatusCode.OK, headersOf(HttpHeaders.ContentLength, video.size.toString()))
                }
            } else {
                respond(ByteReadChannel(transcoded), HttpStatusCode.OK)
            }
            path.contains("/Subtitles/") && path.endsWith(".ass") -> respond("[Script Info]\nScriptType: v4.00+\n")
            path.contains("/Subtitles/") -> respond("1\n00:00:01,000 --> 00:00:02,000\nHi\n")
            path.contains("/Attachments/") -> respond(ByteReadChannel(byteArrayOf(0, 1, 0, 0)))
            path.contains("/Images/") -> respond(ByteReadChannel(byteArrayOf(1, 2, 3)))
            path.endsWith("/UserData") && request.method.value == "POST" -> {
                posted += (request.body as OutgoingContent.ByteArrayContent).bytes().decodeToString()
                respond("{}", headers = json)
            }
            path.endsWith("/UserData") -> respond(remoteUserData, headers = json)
            path.contains("/Nitrate/Partners/") -> {
                groupCalls += "${request.method.value} $path " + ((request.body as? OutgoingContent.ByteArrayContent)?.bytes()?.decodeToString() ?: "")
                respond("{}", headers = json)
            }
            path.contains("/Shows/") -> respond(showEpisodes, headers = json)
            path.contains("/Items/") -> respond(itemJson, headers = json)
            else -> respond("", HttpStatusCode.NotFound)
        }
    }

    private val settings = object : PlaybackSettingsRepository {
        override val settings = MutableStateFlow(PlaybackSettings())
        override suspend fun current() = settings.value
        override suspend fun update(transform: (PlaybackSettings) -> PlaybackSettings) {}
    }

    private val sessions = object : SessionStorage {
        override suspend fun load(): StoredSession? = null
        override suspend fun save(session: StoredSession) {}
        override suspend fun clear() {}
    }

    private val server = JellyfinClient(engine, ClientIdentity("Nitrate", "1", "dev", "Test"), sessions, { caps() }, settings)
    private val store = MemoryDownloadStore()
    private var scheduled = 0
    private var clock = 1_000_000L
    private val manager = DownloadManager(server, store, engine, Path(root.path), object : DownloadScheduler {
        override fun schedule(wifiOnly: Boolean) { scheduled++ }
    }, now = { clock })

    private val movie = MediaItem(id = ITEM_ID, name = "Movie", kind = ItemKind.MOVIE, runtimeMs = 60_000)

    private fun signIn() = runBlocking { server.login("http://jf", "joe", "pw") }

    private fun record() = runBlocking { manager.downloads.first().single() }

    @Test
    fun `an episode keeps its show's age rating for the lock offline`() = runBlocking {
        signIn()
        val show = USER_DASHED.replace("0123", "5555")
        itemJson = """{"Id":"${show.replace("-", "")}","Name":"Show","Type":"Series","OfficialRating":"TV-MA"}"""
        manager.enqueue(listOf(movie.copy(kind = ItemKind.EPISODE, seriesId = show)), DownloadQuality.ORIGINAL, hevc = false)
        assertEquals("TV-MA", record().item.officialRating)
    }

    @Test
    fun `original download keeps embedded subtitles and saves external ones beside it`() = runBlocking {
        signIn()
        assertEquals(1, manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false))
        assertEquals(0, manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false))
        assertEquals(1, scheduled)
        assertEquals(QueueResult.DONE, manager.runQueue())

        val r = record()
        assertEquals(DownloadState.COMPLETED, r.state)
        assertEquals(video.size.toLong(), r.totalBytes)
        val path = manager.videoPath(r)!!
        assertTrue(path.endsWith("video.mkv"))
        assertTrue(File(path).readBytes().contentEquals(video))
        assertTrue(requests.any { it.url.encodedPath.endsWith("/Items/$ITEM_ID/Download") })

        // Only the external text subtitle is fetched; embedded ones are in the file.
        assertEquals(listOf(2), r.subtitles.map { it.streamIndex })
        val plan = manager.playbackPlan(r)!!
        assertEquals(path, plan.url)
        assertEquals(1, plan.externalSubtitles.size)
        assertTrue(File(plan.externalSubtitles.single().url).readText().contains("Hi"))
        val subs = r.source!!.streams.filter { it.kind == StreamKind.SUBTITLE }
        assertEquals(listOf(2 to SubtitleDelivery.EXTERNAL, 3 to SubtitleDelivery.EMBED, 4 to SubtitleDelivery.EMBED), subs.map { it.index to it.delivery }.sortedBy { it.first })
        assertNotNull(manager.imagePath(r, poster = true))
    }

    @Test
    fun `styled subtitles are saved whole with the file's fonts so libass can draw them offline`() = runBlocking {
        signIn()
        itemJson = STYLED_ITEM
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        assertEquals(QueueResult.DONE, manager.runQueue())
        val r = record()
        // The embedded ASS track is fetched as a whole script; the plain one isn't.
        assertEquals(mapOf(3 to "ass-3.ass"), r.assFiles)
        // Fonts kept under their own (made safe) names; the cover picture isn't a font.
        assertEquals(listOf("fonts/Fancy Font.ttf", "fonts/font-6.ttf"), r.fontFiles)
        val plan = manager.playbackPlan(r)!!
        assertTrue(File(plan.assScripts.getValue(3)).readText().startsWith("[Script Info]"))
        assertEquals(2, plan.fontFiles.count { File(it).exists() })
        assertTrue(manager.bytesUsed() > video.size)

        // Removing it removes the fonts folder too.
        manager.remove(r.itemId)
        assertFalse(File(plan.fontFiles.first()).parentFile.exists())
    }

    @Test
    fun `a converted download keeps the picked tracks and can burn in a subtitle`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.LOW, hevc = false, TrackRequest(audioIndex = 1, subtitleIndex = 3, burnIn = true))
        assertEquals(QueueResult.DONE, manager.runQueue())
        val stream = requests.first { it.url.encodedPath.contains("/stream.mp4") }.url.parameters
        assertEquals("1", stream["audioStreamIndex"])
        assertEquals("3", stream["subtitleStreamIndex"])
        assertEquals("Encode", stream["subtitleMethod"])
        val r = record()
        assertEquals(3, r.burnedSubtitle)
        // The burned-in track isn't also saved as a file; the others are.
        assertFalse(r.subtitles.any { it.streamIndex == 3 })
        // It plays with that subtitle "on" (drawn in the picture, nothing for the player to show).
        val plan = manager.playbackPlan(r)!!
        assertEquals(3, plan.subtitleIndex)
        assertEquals(SubtitleDelivery.ENCODE, plan.source.streams.single { it.index == 3 }.delivery)
    }

    @Test
    fun `a download asked for without picking follows the show's or title's remembered choice`() = runBlocking {
        signIn()
        val memory = object : dev.nitrate.core.playback.TrackMemoryStore {
            val saved = mutableMapOf<String, dev.nitrate.core.playback.LanguageChoice>(
                ITEM_ID to dev.nitrate.core.playback.LanguageChoice(subtitleLanguage = "spa", version = dev.nitrate.core.playback.TrackMemory.VERSION),
            )
            override suspend fun get(seriesId: String) = saved[seriesId]
            override suspend fun set(seriesId: String, choice: dev.nitrate.core.playback.LanguageChoice) { saved[seriesId] = choice }
        }
        val remembering = DownloadManager(server, MemoryDownloadStore(), engine, Path(root.path, "remembering"), object : DownloadScheduler {
            override fun schedule(wifiOnly: Boolean) {}
        }, now = { clock }, trackMemory = memory)
        remembering.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        assertEquals(QueueResult.DONE, remembering.runQueue())
        val r = remembering.downloads.first().single()
        // Spanish subtitles on, as remembered for this title; no subtitle burned into an original.
        assertEquals(3, remembering.playbackPlan(r)!!.subtitleIndex)
        assertNull(r.burnedSubtitle)
    }

    @Test
    fun `an interrupted original resumes with a range request`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        var calls = 0
        failDownloads = { if (calls++ == 0) throw IOException("connection reset") else error("unused") }
        assertEquals(QueueResult.RETRY, manager.runQueue())
        assertEquals(DownloadState.QUEUED, record().state)
        assertEquals("Waiting for connection", record().error?.english())

        // Half the file made it to disk before the connection dropped.
        File(File(root, USER_DASHED), ITEM_ID).also { it.mkdirs() }.resolve("video.mkv").writeBytes(video.copyOf(4_000))
        failDownloads = null
        assertEquals(QueueResult.DONE, manager.runQueue())
        assertEquals("bytes=4000-", requests.last { it.url.encodedPath.endsWith("/Download") }.headers[HttpHeaders.Range])
        assertTrue(File(manager.videoPath(record())!!).readBytes().contentEquals(video))
    }

    @Test
    fun `transcoded download asks the server for a small MP4 and saves every text subtitle`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.LOW, hevc = true)
        manager.runQueue()
        val r = record()
        assertEquals(DownloadState.COMPLETED, r.state)
        val url = requests.single { it.url.encodedPath.contains("/stream.mp4") }.url
        assertEquals("hevc", url.parameters["videoCodec"])
        assertEquals("aac", url.parameters["audioCodec"])
        assertEquals("900000", url.parameters["videoBitRate"])
        assertEquals("854", url.parameters["maxWidth"])
        assertEquals("false", url.parameters["static"])
        assertEquals(32, url.parameters["playSessionId"]!!.length)
        assertTrue(File(manager.videoPath(r)!!).readBytes().contentEquals(transcoded))
        assertTrue(manager.videoPath(r)!!.endsWith(".mp4"))

        // Embedded text subtitles are lost in a transcode, so both text ones are saved; PGS can't be.
        assertEquals(listOf(2, 3), r.subtitles.map { it.streamIndex }.sorted())
        val source = r.source!!
        assertEquals("mp4", source.container)
        assertEquals(listOf("hevc", "aac"), source.streams.filter { it.kind != StreamKind.SUBTITLE }.map { it.codec })
        // What the server's scaler produces for 1920x1080 into 854x480.
        assertEquals(852 to 480, source.streams.first { it.kind == StreamKind.VIDEO }.let { it.width to it.height })
        assertTrue(source.streams.filter { it.kind == StreamKind.SUBTITLE }.all { it.delivery == SubtitleDelivery.EXTERNAL })
    }

    @Test
    fun `server refusal fails the download with a reason`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        failDownloads = { respond("", HttpStatusCode.Forbidden) }
        assertEquals(QueueResult.DONE, manager.runQueue())
        assertEquals(DownloadState.FAILED, record().state)
        assertEquals("Your account is not allowed to download from this server", record().error?.english())
        failDownloads = null
        manager.resume(ITEM_ID)
        manager.runQueue()
        assertEquals(DownloadState.COMPLETED, record().state)
    }

    @Test
    fun `remove deletes the files`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        manager.runQueue()
        val path = manager.videoPath(record())!!
        manager.remove(ITEM_ID)
        assertFalse(File(path).exists())
        assertTrue(manager.downloads.first().isEmpty())
    }

    @Test
    fun `offline watch state is sent when this device played it last`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        manager.runQueue()

        clock = 2_000_000L
        manager.recordPlayback(ITEM_ID, positionMs = 30_000, durationMs = 60_000, ended = false)
        assertTrue(record().pendingSync)
        assertEquals(30_000, record().item.user.positionMs)
        assertEquals(30_000, manager.resumePositionMs(record()))

        remoteUserData = """{"Played":false,"PlaybackPositionTicks":0,"LastPlayedDate":"1970-01-01T00:16:40Z"}""" // 1,000,000 ms: older
        assertEquals(1, manager.syncWatchState())
        val body = Json.parseToJsonElement(posted.single()).jsonObject
        assertEquals(300_000_000L, body["PlaybackPositionTicks"]!!.jsonPrimitive.content.toLong())
        assertEquals("false", body["Played"]!!.jsonPrimitive.content)
        assertEquals("1970-01-01T00:33:20Z", body["LastPlayedDate"]!!.jsonPrimitive.content)
        assertFalse(record().pendingSync)
    }

    @Test
    fun `a group's download counts for the group and leaves the user's own state alone`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie.copy(watchGroupId = "g1")), DownloadQuality.ORIGINAL, hevc = false)
        manager.runQueue()
        assertEquals("g1", record().watchGroupId)

        // Left part-way: the group's resume point, the user's own untouched.
        manager.recordPlayback(ITEM_ID, positionMs = 30_000, durationMs = 60_000, ended = false)
        assertEquals(0, record().item.user.positionMs)
        assertFalse(record().item.user.played)
        assertEquals(30_000, manager.resumePositionMs(record()))
        assertEquals(1, manager.syncWatchState())
        assertTrue(groupCalls.single(), groupCalls.single().startsWith("PUT") && "/Groups/g1/Resume" in groupCalls.single())
        assertTrue(posted.isEmpty())

        // Watched: counted in the group's record, still not the user's own.
        manager.recordPlayback(ITEM_ID, positionMs = 60_000, durationMs = 60_000, ended = true)
        assertFalse(record().item.user.played)
        assertEquals(0, manager.resumePositionMs(record()))
        assertEquals(1, manager.syncWatchState())
        assertEquals(2, groupCalls.size)
        assertTrue(groupCalls[1], "g1" in groupCalls[1])
        assertTrue(posted.isEmpty())
        assertNull(record().groupPendingId)
        assertFalse(record().pendingSync)
    }

    @Test
    fun `a play counts for whatever it was started for, not where the download came from`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        manager.runQueue()
        assertNull(record().watchGroupId)

        // The user's own download, played from a group's card: the group's resume point, the user's untouched.
        manager.recordPlayback(ITEM_ID, positionMs = 30_000, durationMs = 60_000, ended = false, counts = PlayCounts.Group("g2"))
        assertEquals("g2", record().groupPendingId)
        assertFalse(record().pendingSync)
        assertEquals(30_000, manager.resumePositionMs(record(), PlayCounts.Group("g2")))
        // A sitting of a playlist: its own record, sent through the app's playlist records.
        val stops = mutableListOf<String>()
        manager.playlistStop = { playlist, item, at, _, played -> stops += "$playlist $item $at $played" }
        manager.recordPlayback(ITEM_ID, positionMs = 60_000, durationMs = 60_000, ended = true, counts = PlayCounts.Playlist("p1"))
        assertEquals(0, manager.resumePositionMs(record(), PlayCounts.Playlist("p1")))
        assertEquals(2, manager.syncWatchState())
        assertEquals(listOf("p1 $ITEM_ID 0 true"), stops)
        assertTrue(groupCalls.single(), "/Groups/g2/Resume" in groupCalls.single())
        assertTrue(posted.isEmpty())
        assertNull(record().groupPendingId)
        assertNull(record().listPendingId)
    }

    @Test
    fun `watching elsewhere more recently wins over offline progress`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        manager.runQueue()
        manager.recordPlayback(ITEM_ID, positionMs = 59_000, durationMs = 60_000, ended = false)
        assertTrue(record().item.user.played)
        assertEquals(0, record().item.user.positionMs)

        remoteUserData = """{"Played":false,"PlaybackPositionTicks":120000000,"LastPlayedDate":"2100-01-01T00:00:00.0000000Z"}"""
        assertEquals(1, manager.syncWatchState())
        assertTrue(posted.isEmpty())
        assertFalse(record().item.user.played)
        assertEquals(12_000, record().item.user.positionMs)
    }

    @Test
    fun `short watches don't count and the end marks watched`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie), DownloadQuality.ORIGINAL, hevc = false)
        manager.recordPlayback(ITEM_ID, positionMs = 2_000, durationMs = 60_000, ended = false)
        assertEquals(0, record().item.user.positionMs)
        assertFalse(record().item.user.played)
        assertNull(record().finishedAtMs)
        clock = 3_000_000L
        manager.recordPlayback(ITEM_ID, positionMs = 10_000, durationMs = 60_000, ended = true)
        assertTrue(record().item.user.played)
        assertEquals(3_000_000L, record().finishedAtMs)
        remoteUserData = """{"Played":false,"PlaybackPositionTicks":0}"""
        assertEquals(1, manager.syncWatchState())
        // Opened again and stopped at once: still watched, but not another finish for the diary.
        clock = 9_000_000L
        manager.recordPlayback(ITEM_ID, positionMs = 1_000, durationMs = 60_000, ended = false)
        assertTrue(record().item.user.played)
        assertNull(record().finishedAtMs)
    }

    @Test
    fun `an audiobook keeps its place early on and is read only at its very end`() = runBlocking {
        signIn()
        manager.enqueue(listOf(movie.copy(kind = dev.nitrate.core.model.ItemKind.AUDIOBOOK)), DownloadQuality.ORIGINAL, hevc = false)
        val tenHours = 36_000_000L
        // Twenty minutes into ten hours (under 5%): still kept, unlike a film.
        manager.recordPlayback(ITEM_ID, positionMs = 1_200_000, durationMs = tenHours, ended = false)
        assertEquals(1_200_000, record().item.user.positionMs)
        // Nine and a half hours in (95%): not finished yet.
        manager.recordPlayback(ITEM_ID, positionMs = 34_200_000, durationMs = tenHours, ended = false)
        assertFalse(record().item.user.played)
        assertEquals(34_200_000, record().item.user.positionMs)
        manager.recordPlayback(ITEM_ID, positionMs = tenHours - 60_000, durationMs = tenHours, ended = false)
        assertTrue(record().item.user.played)
    }

    @Test
    fun `sizes and which presets are worth offering`() {
        val source = MediaSource("s", "mkv", 10_000_000, listOf(MediaStream(0, StreamKind.VIDEO, width = 1280, height = 720)), size = 4_500_000_000)
        val options = DownloadSizing.options(source, runtimeMs = 3_600_000, hevc = false).associateBy { it.quality }
        assertEquals(4_500_000_000, options[DownloadQuality.ORIGINAL]!!.estimatedBytes)
        // 1080p would upscale a 720p file.
        assertFalse(options[DownloadQuality.HIGH]!!.worthwhile)
        assertTrue(options[DownloadQuality.MEDIUM]!!.worthwhile)
        assertEquals((4_000_000L + 160_000) * 3_600 / 8, options[DownloadQuality.MEDIUM]!!.estimatedBytes)
        // A low-bitrate source gains nothing from a 720p transcode.
        val small = DownloadSizing.options(source.copy(bitrate = 3_000_000), 3_600_000, hevc = false).associateBy { it.quality }
        assertFalse(small[DownloadQuality.MEDIUM]!!.worthwhile)
        assertTrue(small[DownloadQuality.LOW]!!.worthwhile)
        // Scope films count as 1080p by width.
        assertFalse(DownloadQuality.HIGH.largerThan(1920, 800))
        assertEquals("8.2 TB", DownloadSizing.formatBytes(8_200_000_000_000).english())
        assertEquals("4.5 GB", DownloadSizing.formatBytes(4_500_000_000).english())
        assertEquals("820 MB", DownloadSizing.formatBytes(820_000_000).english())
        assertNull(DownloadSizing.estimate(null, 1))
    }

    @Test
    fun `smart downloads keep the next episodes and drop watched ones they added`() = runBlocking {
        signIn()
        val show = MediaItem("show", "Show", ItemKind.SERIES)
        manager.setSmartRule(show, keep = 2, quality = DownloadQuality.LOW, hevc = false)
        assertEquals(listOf("2", "3"), ids())
        assertTrue(manager.downloads.first().all { it.auto })
        // A manual download of the same show is never deleted by the rule.
        manager.enqueue(listOf(movie.copy(id = episodeId(4), kind = ItemKind.EPISODE, seriesId = "show")), DownloadQuality.ORIGINAL, false)

        // 2 watched elsewhere: the rule drops its copy of 2, keeps 3; 4 (next too) is already here, the user's own.
        showEpisodes = episodesJson(watched = setOf(1, 2))
        manager.refreshSmart(force = true)
        assertEquals(listOf("3", "4"), ids())
        // 4 watched, 3 skipped: 3 is behind where the user is, so it goes too; manual 4 stays.
        showEpisodes = episodesJson(watched = setOf(1, 2, 4))
        manager.refreshSmart(force = true)
        assertEquals(listOf("4", "5"), ids())

        // Turned off: what it brought stays, as the user's own downloads.
        manager.removeSmartRule("show")
        assertEquals(0, manager.refreshSmart(force = true))
        assertEquals(listOf("4", "5"), ids())
        assertTrue(manager.downloads.first().none { it.auto || it.keptFor != null })
    }

    @Test
    fun `shows you're watching keeps what the app follows, within the room, and lets go once watched`() = runBlocking {
        signIn()
        val e = (1..5).map { n -> MediaItem(episodeId(n), "E$n", ItemKind.EPISODE, seriesId = "show", seriesName = "Show", runtimeMs = 600_000) }
        var wanted = listOf(e[1], e[2])
        manager.followed = { settings, _ -> listOf(KeepSource(Keeping.showKey("show"), KeepKind.SHOW, "Show", wanted.take(settings.followCount), DownloadQuality.LOW, false)) }
        // Off: nothing kept.
        assertEquals(0, manager.refreshSmart(force = true))
        // Asked again within minutes without a change: nothing asked of the server.
        assertEquals(0, manager.refreshSmart())
        manager.setFollow(true)
        assertEquals(listOf("2", "3"), ids())
        assertTrue(manager.downloads.first().all { it.keptFor == "show:show" })
        manager.runQueue()
        // 2 watched: it goes, 4 comes.
        wanted = listOf(e[2], e[3])
        manager.refreshSmart(force = true)
        assertEquals(listOf("3", "4"), ids())
        // The room set smaller than what's there: nothing new comes, what's there stays.
        manager.updateSettings { it.copy(keepLimitBytes = 1) }
        wanted = listOf(e[2], e[3], e[4])
        manager.updateSettings { it.copy(followCount = 3) }
        manager.refreshSmart(force = true)
        assertEquals(listOf("3", "4"), ids())
        assertEquals(1, manager.keepStatus.value!!.heldBack)
        // Turned off: they stay, as the user's own.
        manager.setFollow(false)
        assertTrue(manager.downloads.first().none { it.auto })
    }

    @Test
    fun `nothing is let go when the server can't say what's wanted`() = runBlocking {
        signIn()
        val e2 = MediaItem(episodeId(2), "E2", ItemKind.EPISODE, seriesId = "show", runtimeMs = 600_000)
        manager.followed = { _, _ -> listOf(KeepSource(Keeping.showKey("show"), KeepKind.SHOW, "Show", listOf(e2), DownloadQuality.LOW, false)) }
        manager.setFollow(true)
        assertEquals(listOf("2"), ids())
        manager.followed = { _, _ -> throw IOException("offline") }
        manager.refreshSmart(force = true)
        assertEquals(listOf("2"), ids())
    }

    private suspend fun ids() = manager.downloads.first().map { it.itemId.last().toString() }.sorted()

    private fun episodeId(n: Int) = "00000000-0000-0000-0000-00000000000$n"

    private fun episodesJson(watched: Set<Int>) = (1..5).joinToString(",", "{\"Items\":[", "]}") { n ->
        "{\"Id\":\"0000000000000000000000000000000$n\",\"Name\":\"E$n\",\"Type\":\"Episode\",\"SeriesId\":\"show\"," +
            "\"ParentIndexNumber\":1,\"IndexNumber\":$n,\"RunTimeTicks\":600000000,\"UserData\":{\"Played\":${n in watched}}}"
    }

    private companion object {
        const val USER = "0123456789abcdef0123456789abcdef"
        const val USER_DASHED = "01234567-89ab-cdef-0123-456789abcdef"
        const val ITEM_ID = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val ITEM = """{"Id":"aaaaaaaabbbbccccddddeeeeeeeeeeee","Name":"Movie","Type":"Movie","RunTimeTicks":600000000,
            |"ImageTags":{"Primary":"p"},"BackdropImageTags":["b"],
            |"MediaSources":[{"Id":"src","Container":"mkv","Size":10000,"Bitrate":8000000,"MediaStreams":[
            |{"Index":0,"Type":"Video","Codec":"h264","Width":1920,"Height":1080},
            |{"Index":1,"Type":"Audio","Codec":"eac3","Channels":6,"IsDefault":true,"Language":"eng"},
            |{"Index":2,"Type":"Subtitle","Codec":"srt","IsExternal":true,"DeliveryMethod":"External","DeliveryUrl":"/x"},
            |{"Index":3,"Type":"Subtitle","Codec":"subrip","Language":"spa"},
            |{"Index":4,"Type":"Subtitle","Codec":"PGSSUB"}]}]}""".trimMargin()

        val STYLED_ITEM = """{"Id":"aaaaaaaabbbbccccddddeeeeeeeeeeee","Name":"Movie","Type":"Movie","RunTimeTicks":600000000,
            |"MediaSources":[{"Id":"src","Container":"mkv","Size":10000,"MediaStreams":[
            |{"Index":0,"Type":"Video","Codec":"h264","Width":1920,"Height":1080},
            |{"Index":1,"Type":"Audio","Codec":"aac","Channels":2,"IsDefault":true},
            |{"Index":2,"Type":"Subtitle","Codec":"subrip","Language":"eng"},
            |{"Index":3,"Type":"Subtitle","Codec":"ass","Language":"eng","Title":"Signs"}],
            |"MediaAttachments":[{"Index":4,"FileName":"../Fancy Font.ttf","MimeType":"application/x-truetype-font"},
            |{"Index":5,"FileName":"cover.jpg","MimeType":"image/jpeg"},
            |{"Index":6,"MimeType":"font/otf"}]}]}""".trimMargin()
    }
}
