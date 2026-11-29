package dev.nitrate.baselineprofile

import android.util.Log
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The tv app's baseline profile: start-up, then (when CI passes a server) signing in to
 * tools/live-server.sh's Jellyfin and moving through Home, a library and a details page.
 * Every step waits for what it needs on screen and stops the journey when it isn't there, so a
 * changed screen still leaves a start-up profile and the log says where it stopped.
 * Run by .github/workflows/baseline-profiles.yml (server, user and password as instrumentation
 * arguments: `server`, `user`, `password`).
 */
@RunWith(AndroidJUnit4::class)
class TvBaselineProfile {
    @get:Rule val rule = BaselineProfileRule()

    private val args = InstrumentationRegistry.getArguments()
    private val server: String? = args.getString("server")

    @Test
    fun generate() = rule.collect(packageName = "dev.nitrate.tv", includeInStartupProfile = true) {
        pressHome()
        // A TV app: only a TV launcher entry (LEANBACK_LAUNCHER), so its launch intent is that one.
        val context = InstrumentationRegistry.getInstrumentation().context
        startActivityAndWait(context.packageManager.getLeanbackLaunchIntentForPackage(packageName)!!)
        val d = device
        if (server == null) return@collect
        // Signed in already (the profile runs several times; the app keeps its session)?
        if (!d.has("Connect to your Jellyfin server", 5_000)) { browse(d); return@collect }
        if (!d.typeInto("e.g. 192.168.1.20:8096 or jellyfin.example.com", server)) return@collect
        d.pressEnter()
        if (!d.has("Sign in", 20_000)) return@collect stop("sign-in page")
        if (!d.typeInto("Username", args.getString("user") ?: "nitrate")) return@collect
        if (!d.typeInto("Password", args.getString("password") ?: "")) return@collect
        d.pressEnter()
        // First run asks a few things; skip them.
        if (d.has("Skip the rest", 20_000)) d.findObject(By.text("Skip the rest"))?.click()
        browse(d)
    }

    /** Home's rows, a library and a details page. */
    private fun browse(d: UiDevice) {
        if (!d.atHome(30_000)) return stop("Home")
        // Down the rows and along them, as a remote would.
        repeat(4) { d.pressDPadDown(); d.waitForIdle() }
        repeat(6) { d.pressDPadRight(); d.waitForIdle() }
        d.pressDPadCenter()
        if (!d.has("Play", 15_000)) return stop("details page")
        repeat(3) { d.pressDPadDown(); d.waitForIdle() }
        d.pressBack(); d.waitForIdle()
        repeat(4) { d.pressDPadUp(); d.waitForIdle() }
    }

    /** Home is up once the sign-in and setup screens have gone and the page has settled. */
    private fun UiDevice.atHome(ms: Long): Boolean {
        val gone = listOf("Connect to your Jellyfin server", "Sign in", "Skip the rest", "Getting ready")
        val until = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < until) {
            if (gone.none { hasObject(By.textContains(it)) }) { waitForIdle(); Thread.sleep(3_000); return true }
            Thread.sleep(500)
        }
        return false
    }

    private fun stop(where: String) { Log.w("BaselineProfile", "Journey stopped at: $where") }

    private fun UiDevice.has(text: String, ms: Long): Boolean = wait(Until.hasObject(By.textContains(text)), ms) == true

    /** Types into the field showing [hint]: a tap (or OK on a TV) to edit it, then the shell's input. */
    private fun UiDevice.typeInto(hint: String, text: String): Boolean {
        val field = wait(Until.findObject(By.text(hint)), 10_000) ?: return false.also { stop("field $hint") }
        field.click()
        waitForIdle()
        if (findObject(By.focused(true).clazz("android.widget.EditText")) == null) pressDPadCenter()
        waitForIdle()
        executeShellCommand("input text " + text.replace(" ", "%s"))
        waitForIdle()
        return true
    }
}
