package dev.nitrate.devicecheck

import android.app.Instrumentation
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Configurator
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import java.io.File
import kotlin.math.abs

/** Someone is using the TV: the checks stop at once and leave it to them. */
class TvInUse(other: String) : Exception("Another app came to the front ($other)")

/** Nitrate isn't running any more. */
class AppGone : Exception("Nitrate closed")

/** Nitrate ([app], its id) worked from outside, as a person with the remote would. */
class Remote(private val app: String, private val instrumentation: Instrumentation, private val folder: File) {
    private val device = UiDevice.getInstance(instrumentation)
    private var pictures = 0

    init {
        // Artwork that drifts and a player's clock never let the screen go idle: read it as it is.
        Configurator.getInstance().waitForIdleTimeout = 0
        Configurator.getInstance().waitForSelectorTimeout = 0
    }

    fun shell(command: String): String = device.executeShellCommand(command)

    fun pid(): String = shell("pidof $app").trim()

    fun open(link: String? = null) {
        shell("am start -W -n $app/dev.nitrate.tv.MainActivity" + if (link == null) " -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER" else " -a android.intent.action.VIEW -d $link")
        waitFor(10_000) { openActivity() == app }
    }

    fun searchFor(word: String) {
        shell("am start -W -n $app/dev.nitrate.tv.MainActivity -a android.intent.action.SEARCH --es query $word")
    }

    /** Presses a key, first making sure it's Nitrate that gets it. */
    fun press(key: Int, wait: Long = 350) {
        stillOurs()
        Log.i("NitrateChecks", "Press: ${KeyEvent.keyCodeToString(key)}")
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

    /**
     * Back, to close a menu. Where the menu had closed already, Back on Home closes Nitrate: that was the
     * checks and not someone using the TV, so it's opened again.
     */
    fun closeMenu() {
        back()
        if (!waitFor(2_000) { openActivity().let { it == null || it == app } }) open()
    }

    /** Whether what has focus is on one line with the button described as [words], at the top of the screen. */
    fun onTopLineWith(words: String): Boolean = runCatching {
        fresh()
        val focused = device.findObjects(By.pkg(app).focused(true)).lastOrNull()?.visibleBounds
        val button = device.findObject(By.pkg(app).desc(words))?.visibleBounds
        focused != null && button != null && button.centerY() < device.displayHeight / 6 &&
            abs(focused.centerY() - button.centerY()) < button.height() / 2
    }.getOrDefault(false)

    fun stillOurs() {
        if (pid().isEmpty()) throw AppGone()
        // A moment's system message isn't someone using the TV.
        // (The on-screen keyboard can be the last window heard of long after it closed, so the open activity decides.)
        if (waitFor(4_000) { device.currentPackageName == app || openActivity().let { it == null || it == app || it in SYSTEM } }) return
        throw TvInUse(openActivity() ?: "unknown")
    }

    /** The app whose activity is open in front, or null when the device doesn't say. */
    private fun openActivity(): String? =
        Regex("ResumedActivity[:=].*? ([A-Za-z0-9_.]+)/").find(shell("dumpsys activity activities"))?.groupValues?.get(1)

    fun shows(words: String): Boolean {
        fresh()
        return device.hasObject(By.pkg(app).textContains(words)) || device.hasObject(By.pkg(app).descContains(words))
    }

    /** What has focus, in its own words ("" when it has none), or null when nothing does. */
    fun focus(ms: Long = 2_500): String? {
        var found: String? = null
        waitFor(ms) {
            fresh()
            found = try { device.findObjects(By.pkg(app).focused(true)).lastOrNull()?.let(::wordsOf) } catch (_: StaleObjectException) { null }
            found != null
        }
        Log.i("NitrateChecks", "Focus: ${found?.let { "\"$it\"" } ?: "nowhere"}")
        return found
    }

    /** Android answers from a saved copy of the screen that can be a key press behind: this has it look again. */
    private fun fresh() {
        val automation = instrumentation.uiAutomation
        // Before Android 14, setting the service's own details again is what empties the copy.
        if (Build.VERSION.SDK_INT >= 34) automation.clearCache() else automation.serviceInfo = automation.serviceInfo
    }

    /**
     * Moves focus with the arrows to what says [words]: down the page, along its last row, then back up.
     * (Never a tap: the TV's buttons answer only the remote.)
     */
    fun reach(words: String): Boolean {
        fun here() = focus(800)?.trim() == words
        // Twice, so a focus still moving is never taken for one that has arrived.
        fun there() = here() && run { Thread.sleep(300); here() }
        if (there()) return true
        for ((step, times) in listOf(::down to 12, ::right to 5, ::left to 6, ::up to 14)) {
            repeat(times) { step(); if (there()) return true }
        }
        return false
    }

    fun choose(words: String): Boolean = reach(words).also { if (it) ok() }

    /** The field showing [hint], typed into: OK opens it, then the letters come as from a keyboard, and its Enter. */
    fun type(hint: String, text: String) {
        if (!waitFor(15_000) { shows(hint) }) error("No field \"$hint\" on screen")
        fun field(): UiObject2? { fresh(); return device.findObject(By.pkg(app).focused(true).clazz("android.widget.EditText")) }
        fun open() = field() != null
        // On a busy device the field can be open well before it's seen to be: the keyboard being up says so too.
        // (Else the next arrow and OK would go to the keyboard, and type one of its letters.)
        fun keyboardUp() = "mInputShown=true" in shell("dumpsys input_method")
        // A page still settling can move focus away as OK is pressed.
        val opened = (1..3).any { reach(hint) && run { ok(); waitFor(4_000) { open() || keyboardUp() } } }
        if (!opened) error("The field \"$hint\" didn't open for typing (focus is on \"${focus()}\")")
        Thread.sleep(1_000) // The on-screen keyboard coming up.
        for (attempt in 1..3) {
            shell("input text $text")
            Thread.sleep(700)
            // Only its length: a password shows as dots. Where the field doesn't say, it's taken as typed.
            val there = runCatching { field()?.text?.length }.getOrNull() ?: break
            if (there == text.length) break
            Log.i("NitrateChecks", "\"$hint\" holds $there characters, not ${text.length}")
            if (attempt == 3) error("The field \"$hint\" didn't take what was typed")
            device.pressKeyCode(KeyEvent.KEYCODE_MOVE_END)
            repeat(there) { device.pressKeyCode(KeyEvent.KEYCODE_DEL) }
            Thread.sleep(300)
        }
        device.pressEnter()
        Thread.sleep(800)
        // Where Enter went to the on-screen keyboard instead, Back puts it away.
        if (open()) back()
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

    private fun wordsOf(o: UiObject2): String = listOfNotNull(o.contentDescription, o.text).firstOrNull { it.isNotBlank() }
        ?: o.children.asSequence().map(::wordsOf).filter { it.isNotEmpty() }.take(3).joinToString(" ")

    companion object {
        private val SYSTEM = setOf("android", "com.android.systemui")
    }
}
