package dev.nitrate.devicecheck

import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The checks on a real TV (docs/features/device-tests.md), one after another as one test: they share
 * one open app, signed in as whoever uses it, and each writes its finding as it ends. Arguments: `app`
 * (Nitrate's id on this TV); for the emulator's fresh install also `server`, `user` and `password`.
 */
@RunWith(AndroidJUnit4::class)
class DeviceChecks {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val app = arg("app")
    private val folder = File(instrumentation.context.getExternalFilesDir(null), "run").apply { deleteRecursively(); mkdirs() }
    private val remote = Remote(app, instrumentation, folder)
    private val door = Door(app, remote::shell)
    private val playerLog = File(folder, "player.log")
    private lateinit var report: Report

    private fun arg(name: String) = args.getString(name) ?: error("The checks need the argument $name")

    @Test fun run() {
        val nitrate = Regex("versionName=(\\S+)").find(remote.shell("dumpsys package $app"))?.groupValues?.get(1) ?: "not installed"
        report = Report(folder, mapOf(
            "Nitrate" to nitrate, "Device" to "${Build.MANUFACTURER} ${Build.MODEL}", "Android" to "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})",
        ))
        var finished = false
        try {
            // Without these two there's nothing further to check.
            val started = check("Opens") { opens() } && check("Reaches Home") { reachesHome() }
            if (started) {
                val titles = door.ask("titles")
                fun title(what: String) = titles.optJSONObject(what)?.let { it.getString("id") to it.getString("name") }
                check("Home with the remote") { walk("Home", DOWN * 5 + RIGHT * 6 + UP * 5) }
                title("film")?.let { (id, name) -> check("Film page") { page(id, name) } }
                title("show")?.let { (id, name) -> check("Show page") { page(id, name) } }
                title("season")?.let { (id, name) -> check("Season page") { page(id, "$name season") } }
                titles.optJSONArray("libraries").objects().distinctBy { it.getString("kind") }.filter { it.getString("kind") in setOf("MOVIES", "TV_SHOWS", "MUSIC") }.forEach { l ->
                    val name = l.getString("name")
                    check("Library: $name") { fromMenu(name) ?: walk(name, DOWN * 4 + RIGHT * 4 + UP * 3) }
                }
                check("Settings") { fromMenu(ScreenWords.settings) ?: walk("Settings", DOWN * 8 + UP * 7) }
                title("film")?.let { (_, name) -> check("Search") { search(name) } }
                titles.optJSONArray("plays").objects().forEach { p -> check("Plays: ${p.getString("kind")}") { play(p) } }
                titles.optJSONArray("without").strings().takeIf { it.isNotEmpty() }?.let {
                    report.add(Finding("Kinds of file not tried", Outcome.SKIPPED, "The library has none (looking through its first few thousand titles): ${it.joinToString()}"))
                }
            }
            finished = true
        } catch (e: TvInUse) {
            report.add(Finding("The run", Outcome.SKIPPED, "Stopped: ${e.message}. Someone may be using the TV."))
        } catch (e: Exception) {
            report.add(Finding("The run", Outcome.FAILED, e.message ?: e.toString()))
            finished = true
        } finally {
            report.write(finished)
            say(report.summary)
        }
        // For Android Studio and CI; tools/device-tests reads the report.
        if (report.failed.isNotEmpty()) fail(report.markdown(finished))
    }

    /** Runs one check: its finding, or a failure with a picture; true when it didn't fail. Someone using the TV ends the run. */
    private fun check(name: String, body: () -> Finding): Boolean {
        say(name)
        val crashesBefore = crashes()
        val pid = remote.pid()
        val finding = try {
            body().copy(check = name)
        } catch (e: TvInUse) {
            throw e
        } catch (e: Exception) {
            val picture = runCatching { remote.picture("failed $name") }.getOrNull()
            runCatching { remote.screen((picture ?: "failed").removeSuffix(".png") + ".xml") }
            Finding(name, Outcome.FAILED, e.message ?: e.toString(), pictures = listOfNotNull(picture))
        }
        // A crash is the finding, whatever the check itself made of it.
        val crash = crashes().drop(crashesBefore.size)
        val now = remote.pid()
        val result = when {
            crash.isNotEmpty() -> finding.copy(outcome = Outcome.FAILED, detail = "Nitrate crashed: ${crash.first()}")
            pid.isNotEmpty() && now != pid -> finding.copy(outcome = Outcome.FAILED, detail = "Nitrate closed or was restarted. ${finding.detail}".trim())
            else -> finding
        }
        report.add(result)
        // Up again for the next check.
        if (now.isEmpty()) runCatching { remote.open(); atHome() }
        return result.outcome != Outcome.FAILED
    }

    /** Nitrate's crashes and "not responding"s in the device's log, one line each. */
    private fun crashes(): List<String> {
        val crash = remote.shell("logcat -d -b crash -v raw").lines()
        val java = crash.indices.filter { crash[it].startsWith("Process: $app,") }.map { crash.getOrNull(it + 1).orEmpty().ifEmpty { "no reason given" } }
        val native = crash.filter { it.startsWith("pid: ") && ">>> $app <<<" in it }.map { "in native code ($it)" }
        val anr = remote.shell("logcat -d -v raw -s ActivityManager:E").lines().filter { it.startsWith("ANR in $app") }.map { "it stopped responding" }
        return java + native + anr
    }

    private fun opens(): Finding {
        remote.shell("am force-stop $app")
        val from = System.currentTimeMillis()
        remote.open()
        if (!remote.waitFor(20_000) { remote.focus(0) != null || remote.shows(ScreenWords.connect) }) error("Nothing could be focused 20 seconds after it opened")
        return Finding("", Outcome.PASSED, "", mapOf("Ready after" to "${(System.currentTimeMillis() - from) / 1000.0} s"))
    }

    private fun reachesHome(): Finding {
        val fresh = remote.waitFor(4_000) { remote.shows(ScreenWords.connect) }
        // On the owner's TV Nitrate is signed in already; only the emulator's fresh install signs in here.
        if (fresh && args.getString("server") == null) error("Nitrate isn't signed in on this TV. Sign in there, then start the checks again")
        if (fresh) {
            remote.type(ScreenWords.address, arg("server"))
            submitted(ScreenWords.connectButton, ScreenWords.connect)
            if (!remote.waitFor(30_000) { remote.shows(ScreenWords.username) }) error("The sign-in page didn't appear for ${arg("server")}")
            remote.type(ScreenWords.username, arg("user"))
            remote.type(ScreenWords.password, arg("password"))
            submitted(ScreenWords.signIn, ScreenWords.password)
        } else if (remote.shows(ScreenWords.whosWatching)) error("Nitrate asks who's watching. Choose on the TV, or turn that question off, then start the checks again")
        atHome()
        if (!door.ask("about").getBoolean("signedIn")) error("Nitrate opened without anyone signed in")
        return Finding("", Outcome.PASSED, if (fresh) "Signed in afresh" else "", pictures = listOf(remote.picture("home")))
    }

    /** The keyboard's Enter sends a page off by itself; where [page] is still there after it, its [button] is pressed. */
    private fun submitted(button: String, page: String) {
        if (!remote.waitFor(8_000) { !remote.shows(page) }) remote.choose(button)
    }

    /** Waits for Home, past the first-run setup (the emulator's; on the owner's TV its questions are theirs to answer). */
    private fun atHome() {
        val before = listOf(ScreenWords.connect, ScreenWords.username, ScreenWords.gettingReady)
        fun setup() = listOf(ScreenWords.skipRest, ScreenWords.later, ScreenWords.startWatching).firstOrNull(remote::shows)
            .takeIf { it == ScreenWords.skipRest || remote.shows(ScreenWords.yourSetup) }
        var asking = false
        // The setup opens a moment after signing in, over Home, with its last page after "Skip the rest" or alone.
        val settled = remote.waitFor(90_000) {
            setup()?.let { way ->
                if (args.getString("server") == null) asking = true else { remote.choose(way); Thread.sleep(1_500) }
            }
            val here = { before.none(remote::shows) && setup() == null && remote.focus(0) != null }
            asking || here() && run { Thread.sleep(4_000); here() }
        }
        if (asking) error("Nitrate's setup is open on the TV. Finish it there, then start the checks again")
        if (!settled) error("Home didn't appear within a minute and a half")
    }

    private fun page(id: String, name: String): Finding {
        remote.open("nitrate://item/$id")
        // A page may show the title as its logo, so its name isn't waited for: focus landing is.
        Thread.sleep(3_000)
        // Back out however it went, so the next check doesn't start here.
        return try { walk(name, DOWN * 7 + UP * 7) } finally { runCatching { remote.back() } }
    }

    /**
     * Opens a page from the menu: up its list, down it, then in More; null once it's open. Menus can be
     * arranged in many ways, so not finding it on the owner's TV is something to look at, not a failure.
     */
    private fun fromMenu(label: String, again: Boolean = true): Finding? {
        val page = remote.focus()
        remote.menu()
        remote.waitFor(6_000) { remote.focus(0).let { it != null && it != page } }
        // Presses [step] until [stop], or until it no longer moves anything.
        fun along(step: () -> Unit, times: Int, stop: () -> Boolean): Boolean {
            var still = 0
            repeat(times) {
                if (stop()) return true
                val before = remote.focus()
                step()
                still = if (remote.focus() == before) still + 1 else 0
                if (still == 2) return stop()
            }
            return stop()
        }
        // The menu may open on a page's section, beside its line: over to the list.
        along(remote::left, 4) { false }
        fun found() = remote.focus()?.let { it == label || it.startsWith("$label ") || it.startsWith("$label,") } == true
        fun along(step: () -> Unit, times: Int) = along(step, times, ::found)
        if (!along(remote::up, 14) && !along(remote::down, 22)) {
            // Settings is in the account panel where the menu has one: the button beside Search, at the top. (OK only
            // there, and in the panel only on Settings: Sign out is in it too.)
            val inAccount = label == ScreenWords.settings && along(remote::up, 22) { remote.focus() == ScreenWords.search } && run {
                remote.right()
                remote.focus() != ScreenWords.search && run { remote.ok(); Thread.sleep(1_500); remote.reach(label) }
            }
            // Else focus is at the foot of the list, where More is.
            val inMore = !inAccount && remote.focus()?.startsWith(ScreenWords.more) == true && run { remote.ok(); along(remote::right, 3) || along(remote::down, 3) || along(remote::left, 3) }
            if (!inAccount && !inMore) {
                val picture = remote.picture("menu for $label")
                val at = remote.focus()
                remote.back()
                // Moving up off a page opens the menu, and the Menu key then closed it: from the page this time.
                if (again) return fromMenu(label, again = false)
                val expected = args.getString("server") != null // A fresh install has the menu as it comes.
                return Finding("", if (expected) Outcome.FAILED else Outcome.WARNING, "It couldn't be found in the menu with the arrows (focus ended on \"$at\")", pictures = listOf(picture))
            }
        }
        remote.ok()
        Thread.sleep(3_000)
        return null
    }

    /** Presses [keys] on the page showing; after every one something must have focus. */
    private fun walk(page: String, keys: List<Int>): Finding {
        remote.shell("dumpsys gfxinfo $app reset")
        if (remote.focus(20_000) == null) error("Nothing on the page took focus within 20 seconds")
        val picture = remote.picture(page)
        val nameless = mutableListOf<Int>()
        val seen = mutableSetOf<String>()
        keys.forEachIndexed { i, key ->
            remote.press(key)
            val focus = remote.focus() ?: error("Focus was lost after ${NAMES[key]}, press ${i + 1} of ${keys.size}")
            if (focus.isBlank()) nameless += i + 1
            seen += focus
        }
        // Whatever took the keys, it wasn't a page that works.
        if (seen.size == 1) error("The arrows moved nothing: focus stayed on \"${seen.first()}\"")
        val frames = remote.shell("dumpsys gfxinfo $app")
        fun figure(name: String) = Regex("(?m)^\\s*${Regex.escape(name)}: (.+)$").find(frames)?.groupValues?.get(1)?.trim()
        // With hardly a frame drawn, Android's percentiles are made up.
        val worst = figure("99th percentile").takeIf { (figure("Total frames rendered")?.toIntOrNull() ?: 0) >= 20 }
        val facts = listOf("Slow frames" to figure("Janky frames"), "Slowest 1 in 100 frames" to worst).mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        val slow = (worst?.removeSuffix("ms")?.toIntOrNull() ?: 0) >= FROZEN_MS
        return when {
            nameless.isNotEmpty() -> Finding("", Outcome.WARNING, "Something with no name had focus after press ${nameless.joinToString()}", facts, listOf(picture))
            slow -> Finding("", Outcome.WARNING, "The screen froze for a moment while moving", facts, listOf(picture))
            else -> Finding("", Outcome.PASSED, "", facts, listOf(picture))
        }
    }

    private fun search(title: String): Finding {
        // One plain word, as `am start` takes it.
        val word = title.split(Regex("[^A-Za-z0-9]+")).maxByOrNull { it.length }.orEmpty()
        if (word.length < 3) return Finding("", Outcome.SKIPPED, "The first film's name has no plain word to search for")
        remote.searchFor(word)
        val found = remote.waitFor(20_000) { remote.shows(title) }
        val picture = remote.picture("search")
        remote.back()
        if (!found) error("A search for \"$word\" didn't show \"$title\"")
        return Finding("", Outcome.PASSED, "", pictures = listOf(picture))
    }

    /**
     * A test play of one title (the playback overview's: half a minute from a few minutes in, with a jump
     * ahead, never reported to the server), then what Nitrate found: played as predicted, or what differed.
     */
    private fun play(title: JSONObject): Finding {
        val id = title.getString("id")
        door.ask("play", id)
        val from = System.currentTimeMillis()
        var log = emptyList<String>()
        var result: JSONObject? = null
        var picture: String? = null
        while (result == null && System.currentTimeMillis() - from < PLAY_LIMIT_MS) {
            Thread.sleep(2_000)
            remote.stillOurs()
            val now = door.ask("played", id)
            now.optJSONArray("log").strings().takeIf { it.isNotEmpty() }?.let { log = it }
            // Well after the first pictures, before the jump ahead settles.
            if (picture == null && log.any { "State ready" in it } && System.currentTimeMillis() - from > 15_000) picture = remote.picture("playing ${title.getString("kind")}")
            result = now.optJSONObject("result")
        }
        playerLog.appendText("\n== ${title.getString("kind")}: ${title.getString("name")}\n" + log.joinToString("\n", transform = ::clean) + "\n" + result?.optString("trail").orEmpty().let(::clean))
        // The player closes itself after a test play; Back where it hasn't.
        if (!remote.waitFor(4_000) { !door.ask("played", id).getBoolean("open") }) {
            repeat(3) { if (door.ask("played", id).getBoolean("open")) { remote.back(); Thread.sleep(1_000) } }
        }
        fun last(what: String) = log.lastOrNull { what in it }?.substringAfter(what)?.let(::clean)
        val facts = linkedMapOf("Title" to title.getString("name"), "File" to title.getString("file"))
        last("Video decoder: ")?.let { facts["Picture decoder"] = it }
        last("Audio decoder: ")?.let { facts["Sound decoder"] = it }
        last("Audio out: ")?.let { facts["Sound out"] = it }
        val r = result ?: return Finding("", Outcome.FAILED, "The test play never ended", facts, listOfNotNull(picture))
        facts["Dropped frames"] = "${r.getInt("dropped")} in ${r.getLong("playedMs") / 1000} s"
        r.optJSONArray("differences").strings().forEachIndexed { i, d -> facts["Not as predicted ${i + 1}"] = d }
        val outcome = when {
            r.getBoolean("failed") -> Outcome.FAILED
            r.getBoolean("ok") -> Outcome.PASSED
            else -> Outcome.WARNING
        }
        return Finding("", outcome, if (outcome == Outcome.PASSED) "" else r.getString("summary"), facts, listOfNotNull(picture))
    }

    /** Progress, for whoever watches the run (`am instrument` prints it) and the device's log. */
    private fun say(what: String) {
        Log.i("NitrateChecks", what)
        instrumentation.sendStatus(0, Bundle().apply { putString("check", what) })
    }

    private operator fun List<Int>.times(n: Int) = List(n) { this }.flatten()

    private companion object {
        val DOWN = listOf(KeyEvent.KEYCODE_DPAD_DOWN)
        val UP = listOf(KeyEvent.KEYCODE_DPAD_UP)
        val RIGHT = listOf(KeyEvent.KEYCODE_DPAD_RIGHT)
        val NAMES = mapOf(
            KeyEvent.KEYCODE_DPAD_DOWN to "Down", KeyEvent.KEYCODE_DPAD_UP to "Up", KeyEvent.KEYCODE_DPAD_RIGHT to "Right", KeyEvent.KEYCODE_DPAD_LEFT to "Left",
        )

        /** Android's own line for a frozen frame. */
        const val FROZEN_MS = 700

        /** A test play gives up by itself after a little over two and a half minutes. */
        const val PLAY_LIMIT_MS = 200_000L
    }
}
