package dev.nitrate.baselineprofile

import android.util.Log
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The mobile app's baseline profile: start-up, then (when CI passes a server) signing in to
 * tools/live-server.sh's Jellyfin and moving through Home, a library and a details page.
 * Every step waits for what it needs on screen and stops the journey when it isn't there, so a
 * changed screen still leaves a start-up profile and the log says where it stopped.
 * Run by .github/workflows/baseline-profiles.yml (server, user and password as instrumentation
 * arguments: `server`, `user`, `password`).
 */
@RunWith(AndroidJUnit4::class)
class MobileBaselineProfile {
    @get:Rule val rule = BaselineProfileRule()

    private val args = InstrumentationRegistry.getArguments()
    private val server: String? = args.getString("server")

    @Test
    fun generate() = rule.collect(packageName = "dev.nitrate.app", includeInStartupProfile = true) {
        pressHome()
        // Android 13+ asks about notifications on first start; answered here so the prompt never covers the app.
        device.executeShellCommand("pm grant $packageName android.permission.POST_NOTIFICATIONS")
        startActivityAndWait()
        val d = device
        if (server == null) return@collect
        // Signed in already (the profile runs several times; the app keeps its session)?
        if (!d.has("Connect to your Jellyfin server", 5_000)) { browse(d); return@collect }
        if (!d.typeInto("Server address", server)) return@collect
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
        if (!d.has("Shows", 30_000)) return stop("Home")
        d.waitForIdle()
        // Fling Home's rows, open a title and come back.
        val list = d.findObject(By.scrollable(true)) ?: return stop("Home's list")
        list.setGestureMargin(d.displayWidth / 5)
        repeat(2) { list.fling(Direction.DOWN); d.waitForIdle() }
        repeat(2) { list.fling(Direction.UP); d.waitForIdle() }
        // The Library tab (the bottom bar), then the shows library.
        d.findObject(By.text("Library"))?.click() ?: return stop("Library tab")
        if (!d.has("Shows", 15_000)) return stop("library list")
        d.findObject(By.text("Shows"))?.click() ?: return stop("Shows library")
        d.waitForIdle()
        d.findObject(By.scrollable(true))?.fling(Direction.DOWN)
        d.waitForIdle()
        d.pressBack(); d.waitForIdle()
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
