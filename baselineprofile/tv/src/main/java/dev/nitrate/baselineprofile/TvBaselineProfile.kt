package dev.nitrate.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.nitrate.devicecheck.Door
import dev.nitrate.devicecheck.PlayerKeys
import dev.nitrate.devicecheck.Remote
import dev.nitrate.devicecheck.ScreenWords
import dev.nitrate.devicecheck.Ways
import dev.nitrate.devicecheck.objects
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The TV app's baseline profile, recorded with the remote's keys on tools/live-server.sh's Jellyfin
 * (.github/workflows/baseline-profiles.yml passes `server`, `user` and `password`): [startup] is opening
 * the app to Home, [pages] moving through Home, the libraries and the details pages, [player] a title playing with its
 * controls, lists, Info and More opened. The way there is the
 * device checks' own (devicecheck/src/shared). A page that can't be reached fails the run: stopping
 * quietly there once left a profile of the sign-in page alone, and nobody noticed for weeks.
 */
@RunWith(AndroidJUnit4::class)
class TvBaselineProfile {
    @get:Rule val rule = BaselineProfileRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private fun arg(name: String) = args.getString(name) ?: error("The profile needs the argument $name")

    /** Only this goes into the start-up profile too, which decides what is laid out first in the app's file. */
    @Test
    fun startup() = rule.collect(packageName = APP, maxIterations = 6, includeInStartupProfile = true) { openHome() }

    @Test
    fun pages() = rule.collect(packageName = APP, maxIterations = 5, includeInStartupProfile = false) {
        val (remote, ways) = openHome()
        val titles = Door(APP, remote::shell).ask("titles")
        walk(remote, down = 5, right = 6)
        val libraries = titles.optJSONArray("libraries").objects().filter { it.getString("kind") in setOf("MOVIES", "TV_SHOWS") }
        check(libraries.isNotEmpty()) { "The server has no film or show library" }
        libraries.forEach { library ->
            val name = library.getString("name")
            ways.fromMenu(name)?.let { error("$name couldn't be found in the menu (focus ended on \"$it\")") }
            // It opens on its recommended rows; the full list is the section beside them.
            remote.focus(20_000) ?: error("Nothing in $name took focus within 20 seconds")
            repeat(2) { remote.down() }
            repeat(2) { remote.right() }
            ways.allTitles(name)
            walk(remote, down = 3, right = 3)
        }
        listOf("film", "show", "season").forEach { kind ->
            val title = titles.optJSONObject(kind) ?: error("The server has no $kind")
            remote.open("nitrate://item/${title.getString("id")}")
            Thread.sleep(3_000)
            walk(remote, down = 6, right = 2)
            remote.back()
        }
    }

    @Test
    fun player() = rule.collect(packageName = APP, maxIterations = 3, includeInStartupProfile = false) {
        val (remote, _) = openHome()
        val door = Door(APP, remote::shell)
        val episode = door.ask("titles").optJSONObject("start") ?: error("The server has no show to play")
        val keys = PlayerKeys(remote, door)
        try {
            keys.starts(episode.getString("id"))
            keys.pausesAndSkips()
            keys.playsOn()
            keys.infoAndMore()
            keys.backs()
        } finally {
            runCatching { keys.close() }
        }
    }

    /** The app opened, signed in the first time (it keeps its session between passes), and Home settled. */
    private fun MacrobenchmarkScope.openHome(): Pair<Remote, Ways> {
        pressHome()
        // A TV app: only a TV launcher entry (LEANBACK_LAUNCHER), so its launch intent is that one.
        startActivityAndWait(instrumentation.context.packageManager.getLeanbackLaunchIntentForPackage(packageName)!!)
        val remote = Remote(packageName, instrumentation, File(instrumentation.context.cacheDir, "profile").apply { mkdirs() })
        val ways = Ways(remote)
        if (remote.waitFor(5_000) { remote.shows(ScreenWords.connect) }) ways.signIn(arg("server"), arg("user"), arg("password"))
        ways.home(answerSetup = true)
        return remote to ways
    }

    /** Down the page, along what's there, and back up, as someone browsing would. */
    private fun walk(remote: Remote, down: Int, right: Int) {
        remote.focus(20_000) ?: error("Nothing on the page took focus within 20 seconds")
        repeat(down) { remote.down() }
        repeat(right) { remote.right() }
        repeat(down) { remote.up() }
    }

    private companion object {
        const val APP = "dev.nitrate.tv"
    }
}
