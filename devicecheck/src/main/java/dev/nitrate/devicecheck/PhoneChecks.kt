package dev.nitrate.devicecheck

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The checks of the phone app, by touch, on an emulator (docs/features/device-tests.md). Arguments: `app`
 * (its id), and the test server's `server`, `user` and `password`. It plays for real, which counts as watched, so it's
 * never run on anyone's own phone or server.
 */
@RunWith(AndroidJUnit4::class)
class PhoneChecks {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val app = arg("app")
    private val folder = File(instrumentation.context.filesDir, "run").apply { deleteRecursively(); mkdirs() }
    private val touch = Touch(app, instrumentation, folder)
    private val ways = PhoneWays(touch)
    private val door = Door(app, touch::shell)
    private val run = CheckRun(app, instrumentation, folder, touch) { touch.open(); home() }

    private fun arg(name: String) = args.getString(name) ?: error("The checks need the argument $name")
    private fun home() = ways.home(arg("server"), arg("user"), arg("password"))

    @Test fun checks() = run.all {
        // Android's own questions, answered so they never cover the app: notifications, and "Viewing full screen".
        touch.shell("pm grant $app android.permission.POST_NOTIFICATIONS")
        touch.shell("settings put secure immersive_mode_confirmations confirmed")
        val started = run.check("Opens", restarts = true) { opens() } && run.check("Reaches Home") { reachesHome() }
        if (!started) return@all
        val titles = door.ask("titles")
        fun title(what: String) = titles.optJSONObject(what)?.let { it.getString("id") to it.getString("name") }
        run.check("Home") { look("Home") }
        run.check("Home held sideways") { sideways() }
        for ((what, name) in listOf("film" to "Film page", "show" to "Show page", "season" to "Season page")) {
            title(what)?.let { (id, called) -> run.check(name) { page(name, id, called) } }
        }
        titles.optJSONArray("libraries").objects().distinctBy { it.getString("kind") }.forEach { l ->
            val kind = l.getString("kind")
            if (kind in setOf("MOVIES", "TV_SHOWS", "MUSIC")) l.getString("name").let { name -> run.check("Library: $name") { library(name, lists = kind != "MUSIC") } }
        }
        run.check("Settings") { settings() }
        title("film")?.let { (_, name) -> run.check("Search") { search(name) } }
        run.check("Left and come back to") { comesBack() }
        title("start")?.let { (id, _) -> player(id) }
    }

    private fun opens(): Finding {
        touch.shell("am force-stop $app")
        val from = System.currentTimeMillis()
        touch.open()
        touch.await("the first page", 20_000) { touch.exactly(PhoneWords.connect) || ways.atTabs() }
        return Finding("", Outcome.PASSED, "", mapOf("Ready after" to "${(System.currentTimeMillis() - from) / 1000.0} s"))
    }

    private fun reachesHome(): Finding {
        val fresh = home()
        if (!door.ask("about").getBoolean("signedIn")) error("Nitrate opened without anyone signed in")
        return Finding("", Outcome.PASSED, if (fresh) "Signed in afresh" else "")
    }

    /** The page showing, moved down and back up. */
    private fun look(name: String): Finding {
        val picture = touch.picture(name)
        run.countFrames()
        repeat(3) { touch.swipe(on = true) }
        repeat(3) { touch.swipe(on = false) }
        val (facts, froze) = run.frames()
        return Finding("", if (froze) Outcome.WARNING else Outcome.PASSED, if (froze) "The screen froze for a moment while moving" else "", facts, listOf(picture))
    }

    private fun sideways(): Finding = try {
        touch.turn(sideways = true)
        touch.await("Home sideways", 10_000) { touch.width > touch.height && ways.atTabs() }
        Finding("", Outcome.PASSED, "", pictures = listOf(touch.picture("home sideways")))
    } finally {
        touch.turn(sideways = false)
        touch.await("Home upright again", 10_000) { touch.width < touch.height && ways.atTabs() }
    }

    private fun page(name: String, id: String, called: String): Finding {
        touch.openTitle(id)
        touch.await("the page of $called", 20_000) { touch.exactly(PhoneWords.favourite) }
        return try { look(name) } finally { ways.backToTabs() }
    }

    private fun library(name: String, lists: Boolean): Finding = try {
        ways.library(name)
        if (lists) ways.allTitles(name)
        look(name)
    } finally { ways.backToTabs() }

    private fun settings(): Finding = try {
        touch.tap(PhoneWords.settings)
        val found = look("settings")
        touch.tap(PhoneWords.pictureSound)
        touch.await("the page ${PhoneWords.pictureSound}", 10_000) { touch.exactly(PhoneWords.back) }
        found.copy(pictures = found.pictures + touch.picture("settings picture and sound"))
    } finally { ways.backToTabs() }

    private fun search(title: String): Finding = try {
        touch.tap(PhoneWords.library)
        touch.tap(PhoneWords.search)
        // One plain word, as `input text` takes it.
        val word = title.split(Regex("[^A-Za-z0-9]+")).maxByOrNull { it.length }.orEmpty()
        touch.typeHere(word)
        touch.await("\"$title\" in a search for \"$word\"", 20_000) { touch.shows(title) }
        Finding("", Outcome.PASSED, "", pictures = listOf(touch.picture("search")))
    } finally {
        // The first Back only puts the keyboard away. On to Home, where nothing opens it again.
        ways.backToTabs()
        touch.tap(PhoneWords.home)
    }

    private fun comesBack(): Finding {
        touch.leave()
        touch.open()
        touch.await("Nitrate as it was left", 10_000, ways::atTabs)
        return Finding("", Outcome.PASSED, "")
    }

    /** The player, from a show's first episode into its second. Each check goes on from the one before. */
    private fun player(first: String) {
        val player = PhonePlayer(touch, door)
        fun passed(picture: String) = Finding("", Outcome.PASSED, "", pictures = listOf(picture))
        try {
            run.check("Player: pause and skip") { player.starts(first); passed(player.pausesAndSkips()) } &&
                run.check("Player: Up Next") { passed(player.upNext()) } &&
                run.check("Player: audio and subtitles") { passed(player.tracks()) } &&
                run.check("Player: Back") { player.backs(); Finding("", Outcome.PASSED, "") }
        } finally {
            runCatching { player.close() }
        }
    }
}
