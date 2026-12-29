package dev.nitrate.desktop

import dev.nitrate.android.update.UpdateState
import dev.nitrate.core.update.UpdateChannel
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Where the desktop app keeps things, and how it finds its updates. */
class DesktopPlatformTest {
    @Test
    fun `folders follow each system's conventions`() {
        val home = System.getProperty("user.home")
        val win = DesktopFolders.system(env = mapOf("APPDATA" to "C:\\Users\\a\\AppData\\Roaming", "LOCALAPPDATA" to "C:\\Users\\a\\AppData\\Local")::get, os = "Windows 11")
        assertEquals(File("C:\\Users\\a\\AppData\\Roaming", "Raven"), win.data)
        assertEquals(File("C:\\Users\\a\\AppData\\Local", "Raven\\cache"), win.cache)
        assertEquals(File(home, "Videos\\Raven"), win.downloads)
        val linux = DesktopFolders.system(env = mapOf("XDG_DATA_HOME" to "/x/data")::get, os = "Linux")
        assertEquals(File("/x/data", "raven"), linux.data)
        assertEquals(File("$home/.cache", "raven"), linux.cache)
        val mac = DesktopFolders.system(env = { null }, os = "Mac OS X")
        assertEquals(File(home, "Library/Application Support/Raven"), mac.data)
        val one = DesktopFolders.system(env = mapOf("NITRATE_HOME" to "/tmp/n")::get, os = "Windows 11")
        assertEquals(File("/tmp/n", "data"), one.data)
    }

    @Test
    fun `what was kept before the app was called Raven comes along`() {
        val home = kotlin.io.path.createTempDirectory("raven-home").toFile()
        val env = mapOf("APPDATA" to "$home/Roaming", "LOCALAPPDATA" to "$home/Local", "XDG_DATA_HOME" to "$home/data", "XDG_CACHE_HOME" to "$home/cache")::get
        fun put(path: String, text: String) = File(home, path).apply { parentFile.mkdirs(); writeText(text) }

        // macOS (its paths are plain on every system the tests run on).
        put("Library/Application Support/Nitrate/session.json", "signed in")
        put("Library/Caches/Nitrate/art.png", "art")
        put("Library/Logs/Nitrate/mpv.log", "log")
        put("Movies/Nitrate/user/film/video.mkv", "film")
        val mac = DesktopFolders.atStart(env, "Mac OS X", home)
        assertEquals("signed in", File(mac.data, "session.json").readText())
        assertEquals("film", File(mac.downloads, "user/film/video.mkv").readText())
        assertEquals("log", File(mac.logs, "mpv.log").readText())
        assertEquals(listOf(File(home, "Library/Application Support/Raven"), File(home, "Library/Caches/Raven"), File(home, "Movies/Raven")), listOf(mac.data, mac.cache, mac.downloads))
        assertTrue(home.walk().none { it.name == "Nitrate" })
        // The next start finds it all where it is.
        assertEquals("signed in", File(DesktopFolders.atStart(env, "Mac OS X", home).data, "session.json").readText())

        // Linux, whose logs are in the cache.
        put("data/nitrate/session.json", "signed in")
        put("cache/nitrate/logs/mpv.log", "log")
        val linux = DesktopFolders.atStart(env, "Linux", home)
        assertEquals("signed in", File(home, "data/raven/session.json").readText())
        assertEquals("log", File(linux.logs, "mpv.log").readText())
        assertEquals(File(home, "cache/raven/logs"), linux.logs)
        home.deleteRecursively()
    }

    @Test
    fun `a folder that can't be moved is used where it is, and one in use is never replaced`() {
        val home = kotlin.io.path.createTempDirectory("raven-home").toFile()
        val before = File(home, "Local/Nitrate/logs").apply { mkdirs() }
        File(before, "mpv.log").writeText("old")
        // A file where the new folder's parent should be: the move fails.
        File(home, "blocked").writeText("")
        assertEquals(before, DesktopFolders.moved(before, File(home, "blocked/logs")))
        assertEquals("old", File(before, "mpv.log").readText())

        val used = File(home, "Local/Raven/logs").apply { mkdirs() }
        File(used, "mpv.log").writeText("new")
        assertEquals(used, DesktopFolders.moved(before, used))
        assertEquals("new", File(used, "mpv.log").readText())
        assertEquals("old", File(before, "mpv.log").readText())

        // Moved to a folder there but empty; the Nitrate folder that held it goes too.
        used.deleteRecursively(); used.mkdirs()
        assertEquals(used, DesktopFolders.moved(before, used))
        assertEquals("old", File(used, "mpv.log").readText())
        assertTrue(!File(home, "Local/Nitrate").exists())
        home.deleteRecursively()
    }

    @Test
    fun `the updater offers the newest installer on its channel and never updates local builds`() {
        val dir = kotlin.io.path.createTempDirectory("nitrate-updates").toFile()
        val releases = """[{"tag_name":"dev-30","name":"Raven Dev","prerelease":true,"draft":false,"body":"- Windows app\n<!-- nitrate-version-code: 1030 -->",
            "assets":[{"name":"raven-desktop-0.0.0-dev.30.msi","browser_download_url":"https://example/d.msi"},{"name":"SHA256SUMS","browser_download_url":"https://example/SHA256SUMS"}]}]"""
        val updater = DesktopUpdater(DesktopVersion("0.0.0-dev.20", 1020, UpdateChannel.BETA), File(dir, "u.properties"), File(dir, "dl"), appDir = null, fetch = { releases })
        updater.check()
        val end = System.currentTimeMillis() + 5_000
        while (updater.state.value !is UpdateState.Available && System.currentTimeMillis() < end) Thread.sleep(20)
        val offered = (updater.state.value as UpdateState.Available).release
        assertEquals("raven-desktop-0.0.0-dev.30.msi", offered.apkName)
        assertEquals(listOf("Windows app"), offered.notes)

        val local = DesktopUpdater(DesktopVersion("0.1.0", 1, UpdateChannel.NONE), File(dir, "l.properties"), File(dir, "dl2"), appDir = null, fetch = { error("never asked") })
        local.check()
        assertTrue(local.state.value is UpdateState.Failed)
    }
}
