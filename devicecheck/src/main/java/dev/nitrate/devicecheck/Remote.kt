package dev.nitrate.devicecheck

import android.view.KeyEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.io.File

/** Someone is using the TV: the checks stop at once and leave it to them. */
class TvInUse(app: String) : Exception("Another app came to the front ($app)")

/** Nitrate isn't running any more. */
class AppGone : Exception("Nitrate closed")

/** Nitrate's test build worked from outside, as a person with the remote would. */
class Remote(private val device: UiDevice, private val folder: File) {
    private var pictures = 0

    init {
        // Artwork that drifts and a player's clock never let the screen go idle: read it as it is.
        Configurator.getInstance().waitForIdleTimeout = 0
        Configurator.getInstance().waitForSelectorTimeout = 0
    }

    fun shell(command: String): String = device.executeShellCommand(command)

    fun pid(): String = shell("pidof $APP").trim()

    fun open(link: String? = null) {
        shell("am start -W -n $APP/dev.nitrate.tv.MainActivity" + if (link == null) " -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER" else " -a android.intent.action.VIEW -d $link")
        waitFor(10_000) { openActivity() == APP }
    }

    fun searchFor(word: String) {
        shell("am start -W -n $APP/dev.nitrate.tv.MainActivity -a android.intent.action.SEARCH --es query $word")
    }

    /** Presses a key, first making sure it's Nitrate that gets it. */
    fun press(key: Int, wait: Long = 350) {
        stillOurs()
        device.pressKeyCode(key)
        Thread.sleep(wait)
    }

    fun down() = press(KeyEvent.KEYCODE_DPAD_DOWN)
    fun up() = press(KeyEvent.KEYCODE_DPAD_UP)
    fun left() = press(KeyEvent.KEYCODE_DPAD_LEFT)
    fun right() = press(KeyEvent.KEYCODE_DPAD_RIGHT)
    fun ok() = press(KeyEvent.KEYCODE_DPAD_CENTER, 700)
    fun back() = press(KeyEvent.KEYCODE_BACK, 900)
    fun menu() = press(KeyEvent.KEYCODE_MENU, 900)

    fun stillOurs() {
        if (pid().isEmpty()) throw AppGone()
        // A moment's system message isn't someone using the TV.
        // (The on-screen keyboard can be the last window heard of long after it closed, so the open activity decides.)
        if (waitFor(4_000) { device.currentPackageName == APP || openActivity().let { it == null || it == APP || it in SYSTEM } }) return
        throw TvInUse(openActivity() ?: "unknown")
    }

    /** The app whose activity is open in front, or null when the device doesn't say. */
    private fun openActivity(): String? =
        Regex("ResumedActivity[:=].*? ([A-Za-z0-9_.]+)/").find(shell("dumpsys activity activities"))?.groupValues?.get(1)

    fun shows(words: String): Boolean = device.hasObject(By.pkg(APP).textContains(words)) || device.hasObject(By.pkg(APP).descContains(words))

    /** What has focus, in its own words ("" when it has none), or null when nothing does. */
    fun focus(ms: Long = 2_500): String? {
        var found: String? = null
        waitFor(ms) {
            found = try { device.findObjects(By.pkg(APP).focused(true)).lastOrNull()?.let(::wordsOf) } catch (_: StaleObjectException) { null }
            found != null
        }
        return found
    }

    /** The field showing [hint], typed into: OK opens it, then the letters come as from a keyboard. */
    fun type(hint: String, text: String) {
        val field = waitForObject(15_000) { device.findObject(By.pkg(APP).text(hint)) } ?: error("No field \"$hint\" on screen")
        field.click()
        Thread.sleep(800)
        if (device.findObject(By.pkg(APP).focused(true).clazz("android.widget.EditText")) == null) device.pressDPadCenter()
        Thread.sleep(1_200)
        shell("input text $text")
        Thread.sleep(500)
        device.pressEnter()
        Thread.sleep(800)
    }

    fun tap(words: String): Boolean {
        val o = device.findObject(By.pkg(APP).text(words)) ?: return false
        return try { o.click(); true } catch (_: StaleObjectException) { false }
    }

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

    private fun waitForObject(ms: Long, find: () -> UiObject2?): UiObject2? {
        var o: UiObject2? = null
        waitFor(ms) { o = find(); o != null }
        return o
    }

    private fun wordsOf(o: UiObject2): String = listOfNotNull(o.contentDescription, o.text).firstOrNull { it.isNotBlank() }
        ?: o.children.asSequence().map(::wordsOf).filter { it.isNotEmpty() }.take(3).joinToString(" ")

    companion object {
        const val APP = "dev.nitrate.tv.check"
        private val SYSTEM = setOf("android", "com.android.systemui")
    }
}
