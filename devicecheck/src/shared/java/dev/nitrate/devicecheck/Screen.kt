package dev.nitrate.devicecheck

import android.app.Instrumentation
import android.os.Build
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.UiDevice
import java.io.File

/** Nitrate isn't running any more. */
class AppGone : Exception("Nitrate closed")

/** Nitrate ([app], its id) looked at from outside, on a TV ([Remote]) or a phone ([Touch]). */
abstract class Screen(protected val app: String, protected val instrumentation: Instrumentation, private val folder: File) {
    protected val device = UiDevice.getInstance(instrumentation)
    private var pictures = 0

    init {
        // Artwork that drifts and a player's clock never let the screen go idle: read it as it is.
        Configurator.getInstance().waitForIdleTimeout = 0
        Configurator.getInstance().waitForSelectorTimeout = 0
    }

    fun shell(command: String): String = device.executeShellCommand(command)

    fun pid(): String = shell("pidof $app").trim()

    /** Nitrate in front, opened as from its icon. */
    abstract fun open()

    fun shows(words: String): Boolean {
        fresh()
        return device.hasObject(By.pkg(app).textContains(words)) || device.hasObject(By.pkg(app).descContains(words))
    }

    /** Android answers from a saved copy of the screen that can be a key press behind: this has it look again. */
    protected fun fresh() {
        val automation = instrumentation.uiAutomation
        // Before Android 14, setting the service's own details again is what empties the copy.
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache() else automation.serviceInfo = automation.serviceInfo
    }

    /** What's on screen, as a file: for working out why a check failed. */
    fun screen(name: String) = device.dumpWindowHierarchy(File(folder, name))

    fun picture(name: String): String {
        val file = "%02d-%s.png".format(++pictures, name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-'))
        device.takeScreenshot(File(folder, file), 0.5f, 80)
        return file
    }

    fun waitFor(ms: Long, ready: () -> Boolean): Boolean {
        val until = System.currentTimeMillis() + ms
        while (true) {
            if (runCatching(ready).getOrDefault(false)) return true
            if (System.currentTimeMillis() > until) return false
            Thread.sleep(200)
        }
    }
}
