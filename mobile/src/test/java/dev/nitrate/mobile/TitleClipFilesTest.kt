package dev.nitrate.mobile

import dev.nitrate.android.files.File
import dev.nitrate.android.themes.ShownClip
import dev.nitrate.android.themes.TitleClipFiles
import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.ClipKind
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.PlayingClip
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Titles' clips are downloaded once, kept, only the one the server names for this user is shown, and kept under a cap. */
class TitleClipFilesTest {
    @get:Rule val temp = TemporaryFolder()

    private class Server(var answer: PlayingClip, val inner: MediaServer = FakeServer()) : MediaServer by inner {
        var asked = 0
        var downloads = 0
        val removed = mutableListOf<String>()
        val hidden = mutableListOf<String>()
        var reachable = true
        override suspend fun playingClip(itemId: String, calmOnly: Boolean): PlayingClip { asked++; return answer }
        override suspend fun removeTitleClip(itemId: String, clipId: String) { check(reachable); removed += "$itemId/$clipId" }
        override suspend fun hideTitleClip(itemId: String, clipId: String) { check(reachable); hidden += "$itemId/$clipId" }
        override suspend fun titleClipBytes(url: String): ByteArray { downloads++; return ByteArray(100) { 1 } }
    }

    private fun ready(id: String, kind: ClipKind = ClipKind.OPENING) = PlayingClip(OpeningStatus.READY, kind, id, "http://server/Nitrate/TitleClips/show-1/Clip/$id", 100)

    @Test
    fun aClipIsDownloadedOnceAndPlayedFromTheDevice() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        val server = Server(ready("aaa"))
        val clips = TitleClipFiles(server, folder)
        assertNull(clips.known("show-1"))

        val video = clips.get("show-1")
        assertNotNull(video)
        assertTrue(video!!.url.startsWith("file:///"))
        assertTrue(video.url.endsWith("/clips/show-1.aaa.mp4"))
        assertTrue(video.headers.isEmpty())
        assertEquals(video, clips.known("show-1"))
        assertEquals(ShownClip("show-1", "aaa", ClipKind.OPENING), clips.shownFor("show-1"))

        clips.get("show-1")
        assertEquals(1, server.asked)
        assertEquals(1, server.downloads)

        // The next run: asked again, nothing downloaded while the clip is the same.
        val nextRun = TitleClipFiles(server, folder)
        assertEquals(video, nextRun.get("show-1"))
        assertEquals(1, server.downloads)
    }

    @Test
    fun aLaterMomentShowsOnceReachedAndNeverAnotherProfilesFile() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        var clock = 1_000_000L
        val server = Server(ready("opening"))
        val clips = TitleClipFiles(server, folder, now = { clock })
        assertTrue(clips.get("show-1")!!.url.endsWith("show-1.opening.mp4"))
        // Watched far enough for a later moment: asked again after ten minutes, the moment shown.
        server.answer = ready("later", ClipKind.MOMENT)
        assertTrue(clips.get("show-1")!!.url.endsWith("show-1.opening.mp4"))
        clock += TitleClipFiles.READY_RECHECK_MS + 1
        assertTrue(clips.get("show-1")!!.url.endsWith("show-1.later.mp4"))
        assertEquals(ClipKind.MOMENT, clips.shownFor("show-1")?.kind)
        // Another user on this device, not as far along: the later file kept here is never shown to them.
        val other = TitleClipFiles(server, folder, now = { clock })
        assertNull(other.known("show-1"))
        server.answer = ready("opening")
        assertTrue(other.get("show-1")!!.url.endsWith("show-1.opening.mp4"))
        // Couldn't ask yet: nothing rather than a file the server didn't name.
        assertNull(TitleClipFiles(server, folder, now = { clock }).known("show-1"))
    }

    @Test
    fun aClipMadeAfterItsPageWasOpenedShows() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        var clock = 1_000_000L
        val server = Server(PlayingClip(OpeningStatus.WAITING))
        val clips = TitleClipFiles(server, folder, now = { clock })
        assertNull(clips.get("film-1"))
        server.answer = ready("mmm", ClipKind.MOMENT)
        // Within the minute, the answer is kept...
        assertNull(clips.get("film-1"))
        // ...unless Make now forgot it,
        clips.forget("film-1")
        assertNotNull(clips.get("film-1"))
        // and a "not made yet" is asked again after a minute anyway.
        val later = TitleClipFiles(server, File(temp.root.absolutePath + "/clips2"), now = { clock })
        server.answer = PlayingClip(OpeningStatus.WAITING)
        assertNull(later.get("film-1"))
        server.answer = ready("nnn", ClipKind.MOMENT)
        clock += TitleClipFiles.RECHECK_MS + 1
        assertNotNull(later.get("film-1"))
    }

    @Test
    fun nothingWithoutTheCompanionAndAClipThatWontPlayIsRemoved() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        val server = Server(PlayingClip(OpeningStatus.OFF))
        assertNull(TitleClipFiles(server, folder).get("show-1"))
        assertEquals(0, server.downloads)

        server.answer = ready("aaa")
        val clips = TitleClipFiles(server, folder)
        val video = clips.get("show-1")!!
        clips.failed(video)
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
        assertNull(clips.known("show-1"))
    }

    @Test
    fun pastTheCapTheClipsPlayedLongestAgoGo() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        var clock = 1_000_000L
        val server = Server(ready("aaa"))
        val clips = TitleClipFiles(server, folder, maxBytes = 250, now = { clock })
        clips.get("show-1"); clock += 60_000
        clips.get("show-2"); clock += 60_000
        clips.get("show-3")
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
        assertTrue(File(folder, "show-2.aaa.mp4").exists())
        assertTrue(File(folder, "show-3.aaa.mp4").exists())
    }

    @Test
    fun aChildGetsOnlyCalmClips() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        val server = Server(ready("aaa", ClipKind.MOMENT))
        val clips = TitleClipFiles(server, folder)
        assertNull(clips.get("film-1", calmOnly = true))
        assertNotNull(clips.get("film-1"))
        assertNull(clips.known("film-1", calmOnly = true))

        server.answer = ready("bbb", ClipKind.MOMENT).copy(calm = true)
        val calm = TitleClipFiles(server, folder)
        assertTrue(calm.get("film-1", calmOnly = true)!!.url.endsWith("film-1.bbb.mp4"))
        assertNotNull(calm.known("film-1", calmOnly = true))
    }

    @Test
    fun removeTakesItForEveryoneAndHideOnlyForThisUser() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        val server = Server(ready("aaa"))
        val clips = TitleClipFiles(server, folder)
        clips.get("show-1")
        val shown = clips.shownFor("show-1")!!

        // Couldn't tell the server: nothing changes here.
        server.reachable = false
        assertFalse(clips.hide(shown))
        assertFalse(clips.remove(shown))
        assertTrue(File(folder, "show-1.aaa.mp4").exists())
        server.reachable = true

        // Hide for me: the server is told, the file stays for anyone else on this device, and the server is asked again.
        assertTrue(clips.hide(shown))
        assertEquals(listOf("show-1/aaa"), server.hidden)
        assertTrue(File(folder, "show-1.aaa.mp4").exists())
        assertNull(clips.shownFor("show-1"))
        server.answer = PlayingClip(OpeningStatus.READY, ClipKind.MOMENT, "bbb", "http://server/Nitrate/TitleClips/show-1/Clip/bbb", 100)
        assertTrue(clips.get("show-1")!!.url.endsWith("show-1.bbb.mp4"))

        // Remove: gone for everyone, and from this device.
        assertTrue(clips.remove(clips.shownFor("show-1")!!))
        assertEquals(listOf("show-1/bbb"), server.removed)
        assertFalse(File(folder, "show-1.bbb.mp4").exists())
    }

    @Test
    fun aFilmsMomentsTakeTurnsOneEachVisit() = runBlocking {
        val folder = File(temp.root.absolutePath + "/clips")
        val turns = listOf("m1", "m2", "m3").map { dev.nitrate.core.themes.ClipTurn(it, "http://server/Nitrate/TitleClips/film-1/Clip/$it", 100, calm = it != "m2") }
        val server = Server(PlayingClip(OpeningStatus.READY, ClipKind.MOMENT, "m1", turns[0].url, 100, calm = true, turns = turns))
        val clips = TitleClipFiles(server, folder, firstTurn = { 0 })
        // Each visit the next one, downloaded the first time its turn comes, then round again.
        assertTrue(clips.get("film-1")!!.url.endsWith("film-1.m1.mp4"))
        assertTrue(clips.get("film-1")!!.url.endsWith("film-1.m2.mp4"))
        assertEquals("m2", clips.shownFor("film-1")?.clipId)
        // What shows at once on the next visit is the one whose turn it is, once it's kept.
        assertNull(clips.known("film-1"))
        assertTrue(clips.get("film-1")!!.url.endsWith("film-1.m3.mp4"))
        assertTrue(clips.known("film-1")!!.url.endsWith("film-1.m1.mp4"))
        assertTrue(clips.get("film-1")!!.url.endsWith("film-1.m1.mp4"))
        assertEquals(3, server.downloads)
        assertEquals(1, server.asked)
        // A child's profile: only the calm ones take turns.
        val calm = TitleClipFiles(server, folder, firstTurn = { 0 })
        val seen = List(4) { calm.get("film-1", calmOnly = true)!!.url.substringAfterLast('/') }
        assertEquals(listOf("film-1.m1.mp4", "film-1.m3.mp4", "film-1.m1.mp4", "film-1.m3.mp4"), seen)
    }

    @Test
    fun eachClipCarriesWhereItsPeopleAreSoItsFramedOnThem() = runBlocking {
        val folder = File(temp.root.absolutePath + "/framed")
        val left = dev.nitrate.core.themes.ClipFocus(0.2f, 0.3f)
        val turns = listOf(
            dev.nitrate.core.themes.ClipTurn("a", "http://server/Nitrate/TitleClips/film-2/Clip/a", 100, focus = left),
            dev.nitrate.core.themes.ClipTurn("b", "http://server/Nitrate/TitleClips/film-2/Clip/b", 100),
        )
        val server = Server(PlayingClip(OpeningStatus.READY, ClipKind.MOMENT, "a", turns[0].url, 100, turns = turns, focus = left))
        val clips = TitleClipFiles(server, folder, firstTurn = { 0 })
        val first = clips.get("film-2")!!
        assertTrue(first.clip)
        assertEquals(left, first.focus)
        // One without a found focus is framed on its middle.
        assertNull(clips.get("film-2")!!.focus)
        assertEquals(left, clips.known("film-2")!!.focus)
    }

    @Test
    fun windowsPathsMakeFileAddressesToo() {
        assertEquals("file:///C:/Users/Joe/AppData/clips/a.b.mp4", TitleClipFiles.fileUrl("C:\\Users\\Joe\\AppData\\clips\\a.b.mp4"))
        assertEquals("file:///data/user/0/x/files/clips/a%20b.mp4", TitleClipFiles.fileUrl("/data/user/0/x/files/clips/a b.mp4"))
    }
}
