package dev.nitrate.mobile

import dev.nitrate.android.files.File
import dev.nitrate.android.themes.OpeningClips
import dev.nitrate.core.MediaServer
import dev.nitrate.core.themes.ClipKind
import dev.nitrate.core.themes.OpeningClipAnswer
import dev.nitrate.core.themes.OpeningStatus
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

/** Opening clips are downloaded once per show, kept, replaced by a newer one and kept under a cap. */
class OpeningClipsTest {
    @get:Rule val temp = TemporaryFolder()

    private class Server(var answer: OpeningClipAnswer, val inner: MediaServer = FakeServer()) : MediaServer by inner {
        var asked = 0
        var downloads = 0
        var momentsAsked = 0
        val refused = mutableListOf<String>()
        override suspend fun openingClip(itemId: String): OpeningClipAnswer { asked++; return answer }
        override suspend fun momentClip(itemId: String, calmOnly: Boolean): OpeningClipAnswer { momentsAsked++; return answer }
        override suspend fun refuseClip(kind: ClipKind, itemId: String, clipId: String) { refused += "$kind/$itemId/$clipId" }
        override suspend fun openingClipBytes(url: String): ByteArray { downloads++; return ByteArray(100) { 1 } }
    }

    private fun ready(id: String) = OpeningClipAnswer(OpeningStatus.READY, id, "http://server/Nitrate/Openings/show-1/$id", 100)

    @Test
    fun aShowsClipIsDownloadedOnceAndPlayedFromTheDevice() = runBlocking {
        val folder = File(temp.root.absolutePath + "/openings")
        val server = Server(ready("aaa"))
        val clips = OpeningClips(server, folder)
        assertNull(clips.known("show-1"))

        val video = clips.get("show-1")
        assertNotNull(video)
        assertTrue(video!!.url.startsWith("file:///"))
        assertTrue(video.url.endsWith("/openings/show-1.aaa.mp4"))
        assertTrue(video.headers.isEmpty())
        assertEquals(video, clips.known("show-1"))

        clips.get("show-1")
        assertEquals(1, server.asked)
        assertEquals(1, server.downloads)

        // The next run: asked again, nothing downloaded while the clip is the same.
        val nextRun = OpeningClips(server, folder)
        assertEquals(video, nextRun.known("show-1"))
        assertEquals(video, nextRun.get("show-1"))
        assertEquals(1, server.downloads)

        // A new clip replaces the kept one.
        server.answer = ready("bbb")
        val third = OpeningClips(server, folder).get("show-1")!!
        assertTrue(third.url.endsWith("show-1.bbb.mp4"))
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
    }

    @Test
    fun aShowsLaterMomentShowsOnceReachedAndNeverAnotherProfilesFile() = runBlocking {
        val folder = File(temp.root.absolutePath + "/moments")
        var clock = 1_000_000L
        val server = Server(ready("first"))
        val moments = OpeningClips(server, folder, now = { clock }, kind = ClipKind.MOMENT)
        assertTrue(moments.get("show-1")!!.url.endsWith("show-1.first.mp4"))
        // Watched far enough for a later one: asked again after ten minutes, the later one shown.
        server.answer = ready("later")
        assertTrue(moments.get("show-1")!!.url.endsWith("show-1.first.mp4"))
        clock += OpeningClips.READY_RECHECK_MS + 1
        assertTrue(moments.get("show-1")!!.url.endsWith("show-1.later.mp4"))
        assertEquals("later", moments.keptId("show-1"))
        // Another user on this device, not as far along: the later file kept here is never shown to them.
        val other = OpeningClips(server, folder, now = { clock }, kind = ClipKind.MOMENT)
        assertNull(other.known("show-1"))
        server.answer = ready("first")
        assertTrue(other.get("show-1")!!.url.endsWith("show-1.first.mp4"))
        // Couldn't ask yet: nothing rather than a file the server didn't name.
        assertNull(OpeningClips(server, folder, now = { clock }, kind = ClipKind.MOMENT).known("show-1"))
    }

    @Test
    fun aMomentMadeAfterItsPageWasOpenedShows() = runBlocking {
        val folder = File(temp.root.absolutePath + "/moments")
        var clock = 1_000_000L
        val server = Server(OpeningClipAnswer(OpeningStatus.WAITING))
        val moments = OpeningClips(server, folder, now = { clock }, kind = ClipKind.MOMENT)
        // The page opened before the moment was made: nothing yet.
        assertNull(moments.get("film-1"))
        assertEquals(1, server.momentsAsked)
        // Made since (Make now): within the minute, the answer kept...
        server.answer = ready("mmm")
        assertNull(moments.get("film-1"))
        // ...unless Make now forgot it,
        moments.forget("film-1")
        assertNotNull(moments.get("film-1"))
        // and a "not made yet" is asked again after a minute anyway.
        val later = OpeningClips(server, File(temp.root.absolutePath + "/moments2"), now = { clock }, kind = ClipKind.MOMENT)
        server.answer = OpeningClipAnswer(OpeningStatus.WAITING)
        assertNull(later.get("film-1"))
        server.answer = ready("nnn")
        clock += OpeningClips.RECHECK_MS + 1
        assertNotNull(later.get("film-1"))
        // A ready moment's answer is kept for ten minutes (a later one may be reached since), then asked again.
        val asked = server.momentsAsked
        clock += OpeningClips.READY_RECHECK_MS - 1
        later.get("film-1")
        assertEquals(asked, server.momentsAsked)
        clock += 2
        later.get("film-1")
        assertEquals(asked + 1, server.momentsAsked)
    }

    @Test
    fun nothingWithoutTheCompanionOrWhenTheShowHasNoOpeningAndAClipThatWontPlayIsRemoved() = runBlocking {
        val folder = File(temp.root.absolutePath + "/openings")
        val server = Server(OpeningClipAnswer(OpeningStatus.OFF))
        assertNull(OpeningClips(server, folder).get("show-1"))
        assertEquals(0, server.downloads)

        server.answer = ready("aaa")
        val clips = OpeningClips(server, folder)
        val video = clips.get("show-1")!!
        clips.failed(video)
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
        assertNull(clips.known("show-1"))

        server.answer = ready("ccc")
        OpeningClips(server, folder).get("show-1")
        server.answer = OpeningClipAnswer(OpeningStatus.NONE)
        assertNull(OpeningClips(server, folder).get("show-1"))
        assertFalse(File(folder, "show-1.ccc.mp4").exists())
    }

    @Test
    fun pastTheCapTheClipsPlayedLongestAgoGo() = runBlocking {
        val folder = File(temp.root.absolutePath + "/openings")
        var clock = 1_000_000L
        val server = Server(ready("aaa"))
        val clips = OpeningClips(server, folder, maxBytes = 250, now = { clock })
        clips.get("show-1"); clock += 60_000
        clips.get("show-2"); clock += 60_000
        clips.get("show-3")
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
        assertTrue(File(folder, "show-2.aaa.mp4").exists())
        assertTrue(File(folder, "show-3.aaa.mp4").exists())
    }

    @Test
    fun momentsAskForMomentsAndAChildGetsOnlyCalmClips() = runBlocking {
        val folder = File(temp.root.absolutePath + "/moments")
        val server = Server(ready("aaa"))
        val moments = OpeningClips(server, folder, kind = ClipKind.MOMENT)
        assertNull(moments.get("film-1", calmOnly = true))
        assertEquals(0, server.asked)
        assertEquals(1, server.momentsAsked)
        assertNotNull(moments.get("film-1"))
        assertNull(moments.known("film-1", calmOnly = true))

        server.answer = ready("bbb").copy(calm = true)
        val calm = OpeningClips(server, folder, kind = ClipKind.MOMENT)
        assertTrue(calm.get("film-1", calmOnly = true)!!.url.endsWith("film-1.bbb.mp4"))
        assertNotNull(calm.known("film-1", calmOnly = true))
    }

    @Test
    fun notThisClipRemovesItHereAndTellsTheServer() = runBlocking {
        val folder = File(temp.root.absolutePath + "/openings")
        val server = Server(ready("aaa"))
        val clips = OpeningClips(server, folder)
        assertFalse(clips.refuse("show-1"))
        clips.get("show-1")
        assertEquals("aaa", clips.keptId("show-1"))
        assertTrue(clips.refuse("show-1"))
        assertEquals(listOf("OPENING/show-1/aaa"), server.refused)
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
        assertNull(clips.get("show-1"))
        assertEquals(1, server.downloads)
    }

    @Test
    fun aClipTheFilterKeptOutIsRemovedHere() = runBlocking {
        val folder = File(temp.root.absolutePath + "/openings")
        val server = Server(ready("aaa"))
        OpeningClips(server, folder).get("show-1")
        server.answer = OpeningClipAnswer(OpeningStatus.KEPT_OUT)
        assertNull(OpeningClips(server, folder).get("show-1"))
        assertFalse(File(folder, "show-1.aaa.mp4").exists())
    }

    @Test
    fun windowsPathsMakeFileAddressesToo() {
        assertEquals("file:///C:/Users/Joe/AppData/openings/a.b.mp4", OpeningClips.fileUrl("C:\\Users\\Joe\\AppData\\openings\\a.b.mp4"))
        assertEquals("file:///data/user/0/x/files/openings/a%20b.mp4", OpeningClips.fileUrl("/data/user/0/x/files/openings/a b.mp4"))
    }
}
