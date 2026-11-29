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
        if (!d.atHome(30_000)) return stop("Home")
        // Scroll Home's rows by screen position: the page redraws as rows arrive, so no element is held.
        repeat(2) { d.scrollPage(up = true) }
        repeat(2) { d.scrollPage(up = false) }
        // The Library tab (the bottom bar), then the shows library.
        // The bar may show only icons: its tabs are named for TalkBack either way.
        (d.findObject(By.text("Library")) ?: d.findObject(By.desc("Library")))?.click() ?: return stop("Library tab")
        if (!d.has("Shows", 15_000)) return stop("library list")
        d.findObject(By.text("Shows"))?.click() ?: return stop("Shows library")
        d.waitForIdle()
        d.scrollPage(up = true)
        d.pressBack(); d.waitForIdle()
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

    /** One swipe across the middle of the screen: up moves the page on (down the list). */
    private fun UiDevice.scrollPage(up: Boolean) {
        val x = displayWidth / 2
        val (from, to) = if (up) displayHeight * 3 / 4 to displayHeight / 4 else displayHeight / 4 to displayHeight * 3 / 4
        swipe(x, from, x, to, 12)
        waitForIdle()
    }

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
