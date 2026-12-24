package dev.nitrate.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.nitrate.devicecheck.PhoneWays
import dev.nitrate.devicecheck.PhoneWords
import dev.nitrate.devicecheck.Touch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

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

    private val touch = Touch(APP, instrumentation, File(instrumentation.context.cacheDir, "profile").apply { mkdirs() })
    private val ways = PhoneWays(touch)

    /** Only this goes into the start-up profile too, which decides what is laid out first in the app's file. */
    @Test
    fun startup() = rule.collect(packageName = APP, maxIterations = 6, includeInStartupProfile = true) { openHome() }

    @Test
    fun pages() = rule.collect(packageName = APP, maxIterations = 5, includeInStartupProfile = false) {
        openHome()
        look(3)
        for ((library, title) in listOf("Films" to "Test Film", "Shows" to "Test Show")) {
            ways.library(library)
            look(2)
            ways.allTitles(library)
            touch.await("$title in $library") { touch.shows(title) }
            look(2)
            touch.tap(title)
            touch.await("$title's page") { touch.exactly(PhoneWords.favourite) }
            look(3)
            ways.backToTabs()
        }
    }

    /** The app opened, signed in the first time (it keeps its session between passes), and Home settled. */
    private fun MacrobenchmarkScope.openHome() {
        pressHome()
        // Android 13+ asks about notifications on first start; answered here so the prompt never covers the app.
        device.executeShellCommand("pm grant $packageName android.permission.POST_NOTIFICATIONS")
        startActivityAndWait()
        ways.home(arg("server"), arg("user"), arg("password"))
    }

    /** Down the page and back up, as someone browsing would. */
    private fun look(swipes: Int) {
        repeat(swipes) { touch.swipe(on = true) }
        repeat(swipes) { touch.swipe(on = false) }
    }

    private companion object {
        const val APP = "dev.nitrate.app"
    }
}
