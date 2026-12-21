package dev.nitrate.devicecheck

import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The checks on a real TV (docs/features/device-tests.md), one after another as one test: they share
 * one signed-in app, and each writes its finding as it ends. Arguments: `server`, `user`, `password`
 * (the test account), `seconds` (how long each title plays).
 */
@RunWith(AndroidJUnit4::class)
class DeviceChecks {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val folder = File(instrumentation.context.getExternalFilesDir(null), "run").apply { deleteRecursively(); mkdirs() }
    private val remote = Remote(UiDevice.getInstance(instrumentation), folder)
    private val server = Jellyfin(arg("server"), arg("user"), arg("password"))
    private val seconds = args.getString("seconds")?.toInt() ?: 40
    private lateinit var report: Report

    private fun arg(name: String) = args.getString(name) ?: error("The checks need the argument $name")

    @Test fun run() {
        val nitrate = Regex("versionName=(\\S+)").find(remote.shell("dumpsys package ${Remote.APP}"))?.groupValues?.get(1) ?: "not installed"
        report = Report(folder, mapOf(
            "Nitrate" to nitrate, "Device" to "${Build.MANUFACTURER} ${Build.MODEL}", "Android" to "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})",
        ))
        var finished = false
        try {
            server.signIn()
            // Without these two there's nothing further to check.
            val started = check("Opens") { opens() } && check("Signs in and reaches Home") { signsIn() }
            if (started) {
                check("Home with the remote") { walk("Home", DOWN * 5 + RIGHT * 6 + UP * 5) }
                server.first("Movie")?.let { (id, name) -> check("Film page") { page(id, name) } }
                server.first("Series")?.let { (id, name) -> check("Show page") { page(id, name) } }
                server.first("Season")?.let { (id, name) -> check("Season page") { page(id, name) } }
                server.libraries().filter { it.second in setOf("movies", "tvshows", "music") }.distinctBy { it.second }.forEach { (name, _) ->
                    check("Library: $name") { fromMenu(name); walk(name, DOWN * 4 + RIGHT * 4 + UP * 4) }
                }
                check("Settings") { fromMenu(ScreenWords.settings); walk("Settings", DOWN * 8 + UP * 8) }
                server.first("Movie")?.let { (_, name) -> check("Search") { search(name) } }
                plays()
            }
            finished = true
        } catch (e: TvInUse) {
            report.add(Finding("The run", Outcome.SKIPPED, "Stopped: ${e.message}. Someone may be using the TV."))
        } catch (e: Exception) {
            report.add(Finding("The run", Outcome.FAILED, e.message ?: e.toString()))
            finished = true
        } finally {
            runCatching { server.signOut() }
            File(folder, "player.log").writeText(remote.shell("logcat -d -v time -s ${PlayerLog.TAG}:I").lines().joinToString("\n") { PlayerLog.clean(it) })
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
        val java = crash.indices.filter { crash[it].startsWith("Process: ${Remote.APP},") }.map { crash.getOrNull(it + 1).orEmpty().ifEmpty { "no reason given" } }
        val native = crash.filter { it.startsWith("pid: ") && ">>> ${Remote.APP} <<<" in it }.map { "in native code ($it)" }
        val anr = remote.shell("logcat -d -v raw -s ActivityManager:E").lines().filter { it.startsWith("ANR in ${Remote.APP}") }.map { "it stopped responding" }
        return java + native + anr
    }

    private fun opens(): Finding {
        remote.shell("am force-stop ${Remote.APP}")
        val from = System.currentTimeMillis()
        remote.open()
        if (!remote.waitFor(20_000) { remote.focus(0) != null || remote.shows(ScreenWords.connect) }) error("Nothing could be focused 20 seconds after it opened")
        return Finding("", Outcome.PASSED, "", mapOf("Ready after" to "${(System.currentTimeMillis() - from) / 1000.0} s"))
    }

    private fun signsIn(): Finding {
        val fresh = remote.waitFor(4_000) { remote.shows(ScreenWords.connect) }
        if (fresh) {
            remote.type(ScreenWords.address, arg("server"))
            if (!remote.waitFor(30_000) { remote.shows(ScreenWords.username) }) error("The sign-in page didn't appear for ${arg("server")}")
            remote.type(ScreenWords.username, arg("user"))
            remote.type(ScreenWords.password, arg("password"))
        }
        atHome()
        return Finding("", Outcome.PASSED, if (fresh) "Signed in afresh" else "Still signed in", pictures = listOf(remote.picture("home")))
    }

    /** Waits for Home, past the first-run setup. */
    private fun atHome() {
        val before = listOf(ScreenWords.connect, ScreenWords.username, ScreenWords.gettingReady)
        // The setup opens a moment after signing in, over Home, and once more if its first tap was missed.
        val settled = remote.waitFor(60_000) {
            if (remote.shows(ScreenWords.skipRest)) { remote.tap(ScreenWords.skipRest); Thread.sleep(1_500) }
            val here = { before.none(remote::shows) && !remote.shows(ScreenWords.skipRest) && remote.focus(0) != null }
            here() && run { Thread.sleep(4_000); here() }
        }
        if (!settled) error("Home didn't appear within a minute")
    }

    private fun page(id: String, name: String): Finding {
        remote.open("nitrate://item/${Jellyfin.dashed(id)}")
        // A page may show the title as its logo, so its name isn't waited for: focus landing is.
        Thread.sleep(3_000)
        return walk(name, DOWN * 7 + UP * 7).also { remote.back() }
    }

    /** Opens a page from the menu: down its list, then up it, then in More. */
    private fun fromMenu(label: String) {
        remote.menu()
        // The menu may open on a page's section, beside its line.
        remote.left()
        fun found() = remote.focus()?.let { it == label || it.startsWith("$label ") || it.startsWith("$label,") } == true
        fun along(step: () -> Unit, times: Int): Boolean {
            repeat(times) { if (found()) return true; step() }
            return found()
        }
        if (!along(remote::up, 14) && !along(remote::down, 22)) {
            // Focus is at the foot of the list, where More is.
            val inMore = remote.focus()?.startsWith(ScreenWords.more) == true && run { remote.ok(); along(remote::right, 3) || along(remote::down, 3) || along(remote::left, 3) }
            if (!inMore) error("$label couldn't be reached in the menu with the arrows (focus ended on \"${remote.focus()}\")")
        }
        remote.ok()
        Thread.sleep(3_000)
    }

    /** Presses [keys] on the page showing; after every one something must have focus. */
    private fun walk(page: String, keys: List<Int>): Finding {
        remote.shell("dumpsys gfxinfo ${Remote.APP} reset")
        if (remote.focus(20_000) == null) error("Nothing on the page took focus within 20 seconds")
        val picture = remote.picture(page)
        val nameless = mutableListOf<Int>()
        keys.forEachIndexed { i, key ->
            remote.press(key)
            val focus = remote.focus() ?: error("Focus was lost after ${NAMES[key]}, press ${i + 1} of ${keys.size}")
            if (focus.isBlank()) nameless += i + 1
        }
        val frames = remote.shell("dumpsys gfxinfo ${Remote.APP}")
        fun figure(name: String) = Regex("(?m)^\\s*${Regex.escape(name)}: (.+)$").find(frames)?.groupValues?.get(1)?.trim()
        val worst = figure("99th percentile")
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

    private fun plays() {
        val picks = server.picks()
        picks.forEachIndexed { i, pick -> check("Plays: ${pick.format}") { play(pick, controls = i == 0) } }
        val missing = Titles.formatNames - picks.map { it.format }.toSet()
        if (missing.isNotEmpty()) report.add(Finding("Formats not tried", Outcome.SKIPPED, "No title the test account can see has: ${missing.joinToString()}"))
    }

    /** Plays [pick] from a quarter in (past logos, where pictures move), and reads what the player and the server say. */
    private fun play(pick: Pick, controls: Boolean): Finding {
        val from = if (pick.runtimeMs > 10 * 60_000) pick.runtimeMs / 4 else 0L
        val id = Jellyfin.dashed(pick.id)
        server.startAt(pick.id, from)
        val before = playerLog().lines().count { it.trim().startsWith("Load $id ") }
        fun log() = playerLog().takeIf { t -> t.lines().count { it.trim().startsWith("Load $id ") } > before }?.let { PlayerLog.of(it, id) }
        try {
            remote.open("nitrate://play/$id")
            val began = remote.waitFor(60_000) { log()?.ready == true }
            if (!began) error("It didn't start within a minute (${pick.file}). ${log()?.errors.orEmpty().lastOrNull().orEmpty()}")
            var seen: Pair<Long, String>? = null
            val first = remote.waitFor(20_000) { seen = server.playing(pick.id); seen != null }.let { seen }
            val halfway = System.currentTimeMillis() + seconds * 500L
            while (System.currentTimeMillis() < halfway) { remote.stillOurs(); Thread.sleep(2_000) }
            val picture = remote.picture("playing ${pick.format}")
            if (controls) controls()
            while (System.currentTimeMillis() < halfway + seconds * 500L) { remote.stillOurs(); Thread.sleep(2_000) }
            val last = server.playing(pick.id)
            val log = log() ?: error("The player's log was lost")
            val facts = linkedMapOf("Title" to pick.name, "File" to pick.file)
            log.videoDecoder?.let { facts["Picture decoder"] = it }
            log.audioDecoder?.let { facts["Sound decoder"] = it }
            log.soundOut?.let { facts["Sound out"] = it }
            last?.second?.let { facts["How"] = it }
            facts["Dropped frames"] = "${log.dropped} in about $seconds s"
            if (log.errors.isNotEmpty()) facts["Errors on the way"] = log.errors.joinToString(" / ")
            val moved = if (first != null && last != null) last.first - first.first else null
            val (outcome, detail) = when {
                // The server hears where a play is every ten seconds or so.
                moved != null && moved < seconds * 1000L / 3 -> Outcome.FAILED to "It stood still: ${moved / 1000} s played in about $seconds s"
                last == null -> Outcome.FAILED to "It had stopped before the end of the check"
                log.convertedAfterFailure -> Outcome.WARNING to "It failed here and played only once the server converted it"
                log.offeredForStutter -> Outcome.WARNING to "It stuttered: ${log.dropped} frames dropped"
                log.dropped > seconds -> Outcome.WARNING to "${log.dropped} frames dropped in about $seconds s"
                else -> Outcome.PASSED to ""
            }
            return Finding("", outcome, detail, facts, listOf(picture))
        } finally {
            // Out of the player: Back closes the controls first, then the player.
            repeat(4) { if (remote.pid().isNotEmpty() && runCatching { server.playing(pick.id) != null }.getOrDefault(false)) { runCatching { remote.back() }; Thread.sleep(1_500) } }
            runCatching { server.startAt(pick.id, 0) }
        }
    }

    /** OK brings the player's controls with focus on them, the arrows move along them, Back puts them away. */
    private fun controls() {
        remote.ok()
        if (remote.focus(4_000) == null) error("OK brought no player controls with focus")
        listOf(KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP).forEach {
            remote.press(it)
            if (remote.focus() == null) error("Focus was lost among the player's controls after ${NAMES[it]}")
        }
        // OK may have paused it, by the button in focus: playing on is what's being checked.
        remote.press(KeyEvent.KEYCODE_BACK)
        remote.press(KeyEvent.KEYCODE_MEDIA_PLAY)
    }

    private fun playerLog() = remote.shell("logcat -d -v raw -s ${PlayerLog.TAG}:I")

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
    }
}
