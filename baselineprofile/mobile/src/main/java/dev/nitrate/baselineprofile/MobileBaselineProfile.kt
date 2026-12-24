package dev.nitrate.baselineprofile

import android.graphics.Point
import android.os.Build
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The phone app's baseline profile, recorded by touch on tools/live-server.sh's Jellyfin
 * (.github/workflows/baseline-profiles.yml passes `server`, `user` and `password`): [startup] is opening
 * the app to Home, [pages] moving through Home, the film and show libraries and a title's page in each.
 * A page that can't be reached fails the run, saying what was on screen instead: a profile missing half
 * the app looks like any other.
 */
@RunWith(AndroidJUnit4::class)
class MobileBaselineProfile {
    @get:Rule val rule = BaselineProfileRule()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private fun arg(name: String) = args.getString(name) ?: error("The profile needs the argument $name")

    init {
        // Artwork that drifts never lets the screen go idle: read it as it is.
        Configurator.getInstance().waitForIdleTimeout = 0
        Configurator.getInstance().waitForSelectorTimeout = 0
    }

    /** Only this goes into the start-up profile too, which decides what is laid out first in the app's file. */
    @Test
    fun startup() = rule.collect(packageName = APP, maxIterations = 6, includeInStartupProfile = true) { openHome() }

    @Test
    fun pages() = rule.collect(packageName = APP, maxIterations = 5, includeInStartupProfile = false) {
        openHome()
        repeat(3) { swipe(on = true) }
        repeat(3) { swipe(on = false) }
        tap("Library")
        for ((library, title) in listOf("Films" to "Test Film", "Shows" to "Test Show")) {
            tap(library)
            await("the $library library") { shows("Back") && !shows("Arrange") }
            repeat(2) { swipe(on = true) }
            repeat(2) { swipe(on = false) }
            // It opens on its recommended rows; the full list is a section of its own, chosen from the library's name.
            tap("$library, Recommended")
            tap("All")
            await("all of $library") { shows("$library, All") && shows(title, exactly = false) }
            repeat(2) { swipe(on = true) }
            repeat(2) { swipe(on = false) }
            tap(title)
            await("$title's page") { shows("Favourite") }
            repeat(3) { swipe(on = true) }
            repeat(3) { swipe(on = false) }
            // Back to the list of libraries, however many pages that is.
            repeat(5) { if (!shows("Arrange")) { device.pressBack(); Thread.sleep(1_500) } }
        }
    }

    /** The app opened, signed in the first time (it keeps its session between passes), and Home settled. */
    private fun MacrobenchmarkScope.openHome() {
        pressHome()
        // Android 13+ asks about notifications on first start; answered here so the prompt never covers the app.
        device.executeShellCommand("pm grant $packageName android.permission.POST_NOTIFICATIONS")
        startActivityAndWait()
        if (waitFor(5_000) { shows(CONNECT) }) {
            type("Server address", arg("server"))
            type("Username", arg("user"))
            type("Password", arg("password"))
        }
        await("Home") {
            // The first-run setup opens a moment after signing in, over Home; its way out may be below the screen.
            if (shows(SETUP, exactly = false)) { Thread.sleep(1_500); tap(SKIP, patience = 0) }
            val here = { BEFORE_HOME.none { shows(it, exactly = false) } && shows("Home") && shows("Library") }
            here() && run { Thread.sleep(4_000); here() }
        }
    }

    /** Types into the field showing [hint] and sends the page off with Enter. */
    private fun MacrobenchmarkScope.type(hint: String, text: String) {
        tap(hint)
        await("the field $hint open for typing") { fresh(); device.hasObject(By.pkg(packageName).focused(true).clazz("android.widget.EditText")) }
        Thread.sleep(1_000) // The on-screen keyboard coming up.
        device.executeShellCommand("input text $text")
        Thread.sleep(700)
        device.pressEnter()
        Thread.sleep(1_000)
    }

    /** Taps what says [words] (or more than that, as a card with its year), moving down the page to find it. */
    private fun MacrobenchmarkScope.tap(words: String, patience: Long = 15_000) {
        var at: Point? = null
        fun look() = (place(words) ?: place(words, exactly = false))?.also { at = it } != null
        if (!waitFor(patience, ::look)) (1..5).firstOrNull { swipe(on = true); look() }
        val point = at ?: lost("\"$words\"")
        device.click(point.x, point.y)
        Thread.sleep(1_500)
    }

    private fun MacrobenchmarkScope.shows(words: String, exactly: Boolean = true) = place(words, exactly) != null

    /** The middle of what says [words] (as text, or as what a screen reader says), or null. */
    private fun MacrobenchmarkScope.place(words: String, exactly: Boolean = true): Point? {
        fresh()
        val app = { By.pkg(packageName) }
        val found = if (exactly) device.findObject(app().text(words)) ?: device.findObject(app().desc(words))
        else device.findObject(app().textContains(words)) ?: device.findObject(app().descContains(words))
        return try { found?.visibleCenter } catch (_: StaleObjectException) { null }
    }

    /** One swipe up the middle of the screen, [on] down the page or back. */
    private fun MacrobenchmarkScope.swipe(on: Boolean) {
        val x = device.displayWidth / 2
        val (low, high) = device.displayHeight * 3 / 4 to device.displayHeight / 4
        if (on) device.swipe(x, low, x, high, 12) else device.swipe(x, high, x, low, 12)
        Thread.sleep(900)
    }

    /** Android answers from a saved copy of the screen that can be a moment behind: this has it look again. */
    private fun fresh() {
        val automation = instrumentation.uiAutomation
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache() else automation.serviceInfo = automation.serviceInfo
    }

    private fun MacrobenchmarkScope.await(what: String, ready: () -> Boolean) { if (!waitFor(60_000, ready)) lost(what) }

    private fun waitFor(ms: Long, ready: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + ms
        while (true) {
            if (ready()) return true
            if (System.currentTimeMillis() > until) return false
            Thread.sleep(300)
        }
    }

    private fun MacrobenchmarkScope.lost(what: String): Nothing {
        fresh()
        val words = device.findObjects(By.pkg(packageName)).mapNotNull { o ->
            try { listOfNotNull(o.text, o.contentDescription).firstOrNull { it.isNotBlank() } } catch (_: StaleObjectException) { null }
        }.distinct().take(60)
        error("Couldn't reach $what. On screen in ${device.currentPackageName}: ${words.joinToString(" | ")}")
    }

    private companion object {
        const val APP = "dev.nitrate.app"
        const val CONNECT = "Connect to your Jellyfin server"
        const val SKIP = "Skip the rest"
        const val SETUP = "Step 1 of"
        val BEFORE_HOME = listOf(CONNECT, "Username", SETUP, SKIP, "Getting ready")
    }
}
