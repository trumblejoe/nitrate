package dev.nitrate.desktop

import dev.nitrate.core.MediaServer
import dev.nitrate.core.model.ThemeSong
import dev.nitrate.desktop.mpv.FakeMpvApi
import dev.nitrate.desktop.mpv.JnaMpvApi
import dev.nitrate.desktop.mpv.LibMpvLoader
import dev.nitrate.testing.FakeServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assume.assumeTrue
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Theme music behind details pages on the desktop: what plays, from where, and when it goes. */
@OptIn(ExperimentalCoroutinesApi::class)
class DesktopThemeMusicTest {
    private class Songs(private val songs: Map<String, ThemeSong>) : MediaServer by FakeServer() {
        override suspend fun themeSong(itemId: String): ThemeSong? = songs[itemId]
        override fun authorizationHeader() = "MediaBrowser Client=\"Nitrate\", Token=\"secret\""
    }

    private val show = ThemeSong("kept/show", "http://server/song", playFromMs = 4_200)
    private val made = mutableListOf<FakeMpvApi>()

    private fun TestScope.music(windows: Boolean = true) = DesktopThemeMusic(
        Songs(mapOf("show" to show, "episode" to show, "film" to ThemeSong("kept/film", "http://server/film"))),
        mpv = { FakeMpvApi().also { made += it } }, windows = windows, dispatcher = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.pass(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test fun `a song plays quietly from after its logo, sound only`() = runTest {
        music().show("show")
        pass(2_000)
        val mpv = made.single()
        assertTrue(mpv.initialized)
        assertEquals("no", mpv.option("vid"))
        assertEquals("inf", mpv.option("loop-file"))
        assertEquals("wasapi", mpv.option("ao"))
        assertEquals("4.200", mpv.property("start"))
        assertEquals("4.200", mpv.property("ab-loop-a"))
        assertEquals("86400", mpv.property("ab-loop-b"))
        // One entry, commas and all, and never in the address.
        assertTrue(listOf("change-list", "http-header-fields", "append", "Authorization: MediaBrowser Client=\"Nitrate\", Token=\"secret\"") in mpv.commands)
        assertEquals(listOf("loadfile", "http://server/song", "replace"), mpv.commands.last())
        // 0.3 of the song's level on mpv's cubic scale.
        assertEquals("66.943", mpv.property("volume"))
    }

    @Test fun `going from a show to its episode keeps the song, and leaving lets go of mpv`() = runTest {
        val music = music()
        music.show("show")
        pass(2_000)
        music.hide("show")
        music.show("episode")
        pass(3_000)
        assertFalse(made.single().destroyed)
        music.hide("episode")
        pass(2_000)
        assertTrue(made.single().destroyed)
        assertEquals("0.000", made.single().property("volume"))
    }

    @Test fun `another title's song takes over, and one without a song is silent`() = runTest {
        val music = music()
        music.show("show")
        pass(2_000)
        music.show("film")
        pass(3_000)
        assertEquals(listOf(true, false), made.map { it.destroyed })
        // A theme from its very start.
        assertNull(made[1].property("start"))
        music.show("nothing")
        pass(2_000)
        assertTrue(made.all { it.destroyed })
        assertEquals(2, made.size)
    }

    @Test fun `minimised it is silent, and back it plays again unless something else stopped it`() = runTest {
        val music = music()
        music.show("show")
        pass(2_000)
        music.onAppHidden()
        pass(2_000)
        assertTrue(made.single().destroyed)
        music.onAppShown()
        pass(2_000)
        assertFalse(made[1].destroyed)
        // A player took over: coming back from minimised starts nothing.
        music.stop()
        pass(2_000)
        music.onAppHidden()
        music.onAppShown()
        pass(2_000)
        assertEquals(2, made.size)
        assertTrue(made.all { it.destroyed })
    }

    /** The real libmpv, where there is one (skipped on CI): the song comes round to after the logo, never to the logo. */
    @Test fun `mpv goes round from where the song is played from`() {
        val lib = LibMpvLoader.load()
        assumeTrue("no libmpv here", lib is LibMpvLoader.Result.Loaded)
        val clip = File(kotlin.io.path.createTempDirectory("nitrate-theme").toFile(), "song.m4a")
        val done = runCatching {
            ProcessBuilder("ffmpeg", "-loglevel", "error", "-f", "lavfi", "-i", "sine=frequency=440", "-t", "4", "-c:a", "aac", clip.path).inheritIO().start().waitFor() == 0
        }.getOrDefault(false)
        assumeTrue("no ffmpeg to make a clip", done)
        var api: JnaMpvApi? = null
        val music = DesktopThemeMusic(Songs(mapOf("show" to ThemeSong("k", clip.absolutePath, 2_500))), windows = false, mpv = {
            JnaMpvApi.create(lib as LibMpvLoader.Result.Loaded)!!.also { it.setOption("ao", "null"); api = it }
        })
        music.show("show")
        val seen = mutableListOf<Double>()
        val end = System.currentTimeMillis() + 6_000
        while (System.currentTimeMillis() < end) {
            api?.getDouble("time-pos")?.let { seen += it }
            Thread.sleep(20)
        }
        music.stop()
        Thread.sleep(1_200)
        val rounds = seen.zipWithNext().count { (a, b) -> b < a - 0.5 }
        assertTrue(rounds >= 2, "went round $rounds times: $seen")
        // The null output says it is up to 0.4 s behind; from the file's start would be below 0.
        assertTrue(seen.min() > 1.9, "played from ${seen.min()}")
        assertNull(api!!.getString("path"))
    }
}
