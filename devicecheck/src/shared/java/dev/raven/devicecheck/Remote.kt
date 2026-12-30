package dev.raven.devicecheck

import android.app.Instrumentation
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiObject2
import java.io.File
import kotlin.math.abs

/** Someone is using the TV: the checks stop at once and leave it to them. */
class TvInUse(other: String) : Exception("Another app came to the front ($other)")

/** Raven ([app], its id) worked from outside, as a person with the remote would. */
class Remote(app: String, instrumentation: Instrumentation, folder: File) : Screen(app, instrumentation, folder) {
    override fun open() = open(null)

    fun open(link: String?) {
        shell("am start -W -n $app/dev.raven.tv.MainActivity" + if (link == null) " -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER" else " -a android.intent.action.VIEW -d $link")
        waitFor(10_000) { openActivity() == app }
    }

    fun searchFor(word: String) {
        shell("am start -W -n $app/dev.raven.tv.MainActivity -a android.intent.action.SEARCH --es query $word")
    }

    private var lastPress = 0L

    /** How long after the key before it the last key was pressed, in ms. */
    var gap = 0L
        private set

    /** Presses a key, first making sure it's Raven that gets it. */
    fun press(key: Int, wait: Long = 350) {
        stillOurs()
        Log.i("RavenChecks", "Press: ${KeyEvent.keyCodeToString(key)}")
        SystemClock.uptimeMillis().let { gap = it - lastPress; lastPress = it }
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
     * Back, to close a menu. Where the menu had closed already, Back on Home closes Raven: that was the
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

    /** What has focus, in its own words ("" when it has none), or null when nothing does. */
    fun focus(ms: Long = 2_500): String? {
        var found: String? = null
        waitFor(ms) {
            fresh()
            found = try { device.findObjects(By.pkg(app).focused(true)).lastOrNull()?.let(::wordsOf) } catch (_: StaleObjectException) { null }
            found != null
        }
        Log.i("RavenChecks", "Focus: ${found?.let { "\"$it\"" } ?: "nowhere"}")
        return found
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
        // The TV's own keyboard types into the field with focus; Raven's has a line of its own, focus being on its keys.
        // (A field not opened is a button, never an EditText.)
        fun field(): UiObject2? { fresh(); return device.findObject(By.pkg(app).clazz("android.widget.EditText")) }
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
            Log.i("RavenChecks", "\"$hint\" holds $there characters, not ${text.length}")
            if (attempt == 3) error("The field \"$hint\" didn't take what was typed")
            device.pressKeyCode(KeyEvent.KEYCODE_MOVE_END)
            repeat(there) { device.pressKeyCode(KeyEvent.KEYCODE_DEL) }
            Thread.sleep(300)
        }
        device.pressEnter()
        Thread.sleep(800)
        // (Enter from a keyboard finishes in Raven's, as the last key typed was from one too.)
        // Where Enter went to the on-screen keyboard instead, Back puts it away.
        if (open()) back()
    }

    private fun wordsOf(o: UiObject2): String = listOfNotNull(o.contentDescription, o.text).firstOrNull { it.isNotBlank() }
        ?: o.children.asSequence().map(::wordsOf).filter { it.isNotEmpty() }.take(3).joinToString(" ")

    companion object {
        private val SYSTEM = setOf("android", "com.android.systemui")
    }
}
