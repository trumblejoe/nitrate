package dev.nitrate.devicecheck

import android.app.Instrumentation
import android.os.Build
import android.os.Bundle
import android.util.Log
import org.junit.Assert.fail
import java.io.File

/**
 * One run of checks on [app], the TV's or the phone's: each check's finding, with a crash or "not
 * responding" counted against the check it happened in. [reopen] gets Nitrate back up after one.
 */
class CheckRun(private val app: String, private val instrumentation: Instrumentation, private val folder: File, private val screen: Screen, private val reopen: () -> Unit) {
    val report = Report(folder, mapOf(
        "Nitrate" to (Regex("versionName=(\\S+)").find(screen.shell("dumpsys package $app"))?.groupValues?.get(1) ?: "not installed"),
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}", "Android" to "${Build.VERSION.RELEASE} (${Build.VERSION.SDK_INT})",
    ))

    /** All of [checks], then the report; fails (for Android Studio and CI) when one of them did. */
    fun all(checks: () -> Unit) {
        var finished = false
        try {
            checks()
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
        if (report.failed.isNotEmpty()) fail(report.markdown(finished))
    }

    /**
     * Runs one check: its finding, or a failure with a picture; true when it didn't fail. Someone using the TV ends
     * the run. [restarts] is for a check that closes Nitrate itself, which is then no failure.
     */
    fun check(name: String, restarts: Boolean = false, body: () -> Finding): Boolean {
        say(name)
        val crashesBefore = crashes()
        val pid = if (restarts) "" else screen.pid()
        val finding = try {
            body().copy(check = name)
        } catch (e: TvInUse) {
            throw e
        } catch (e: Exception) {
            val picture = runCatching { screen.picture("failed $name") }.getOrNull()
            runCatching { screen.screen((picture ?: "failed").removeSuffix(".png") + ".xml") }
            Finding(name, Outcome.FAILED, e.message ?: e.toString(), pictures = listOfNotNull(picture))
        }
        // A crash is the finding, whatever the check itself made of it.
        val crash = crashes().drop(crashesBefore.size)
        val now = screen.pid()
        val result = when {
            crash.isNotEmpty() -> finding.copy(outcome = Outcome.FAILED, detail = "Nitrate crashed: ${crash.first()}")
            pid.isNotEmpty() && now != pid -> finding.copy(outcome = Outcome.FAILED, detail = "Nitrate closed or was restarted. ${finding.detail}".trim())
            else -> finding
        }
        report.add(result)
        // Said at once: should the device die before the end, the failure is still known (rehearse-phone.sh reads this).
        if (result.outcome == Outcome.FAILED) say("FAILED: $name. ${result.detail}")
        // Up again for the next check.
        if (now.isEmpty()) runCatching { reopen() }
        return result.outcome != Outcome.FAILED
    }

    /** Nitrate's crashes and "not responding"s in the device's log, one line each. */
    private fun crashes(): List<String> {
        val crash = screen.shell("logcat -d -b crash -v raw").lines()
        val java = crash.indices.filter { crash[it].startsWith("Process: $app,") }.map { crash.getOrNull(it + 1).orEmpty().ifEmpty { "no reason given" } }
        val native = crash.filter { it.startsWith("pid: ") && ">>> $app <<<" in it }.map { "in native code ($it)" }
        val anr = screen.shell("logcat -d -v raw -s ActivityManager:E").lines().filter { it.startsWith("ANR in $app") }.map { "it stopped responding" }
        return java + native + anr
    }

    /** Progress, for whoever watches the run (`am instrument` prints it) and the device's log. */
    private fun say(what: String) {
        Log.i("NitrateChecks", what)
        instrumentation.sendStatus(0, Bundle().apply { putString("check", what) })
    }

    /** A clean count of frames from here, for [frames]. */
    fun countFrames() { screen.shell("dumpsys gfxinfo $app reset") }

    /** How smoothly it drew since [countFrames], and whether it froze for a moment (Android's own line for a frozen frame). */
    fun frames(): Pair<Map<String, String>, Boolean> {
        val said = screen.shell("dumpsys gfxinfo $app")
        fun figure(name: String) = Regex("(?m)^\\s*${Regex.escape(name)}: (.+)$").find(said)?.groupValues?.get(1)?.trim()
        // With hardly a frame drawn, Android's percentiles are made up.
        val worst = figure("99th percentile").takeIf { (figure("Total frames rendered")?.toIntOrNull() ?: 0) >= 20 }
        val facts = listOf("Slow frames" to figure("Janky frames"), "Slowest 1 in 100 frames" to worst).mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
        return facts to ((worst?.removeSuffix("ms")?.toIntOrNull() ?: 0) >= 700)
    }
}
