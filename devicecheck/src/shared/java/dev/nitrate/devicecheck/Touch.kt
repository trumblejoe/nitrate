package dev.nitrate.devicecheck

import android.app.Instrumentation
import android.graphics.Point
import android.graphics.Rect
import android.hardware.input.InputManager
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.InputEvent
import android.view.MotionEvent
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import java.io.File

/** Nitrate on a phone ([app], its id) worked by touch, as a person would. */
class Touch(app: String, instrumentation: Instrumentation, folder: File) : Screen(app, instrumentation, folder) {
    override fun open() = start("-a android.intent.action.MAIN -c android.intent.category.LAUNCHER")

    /** A title's page, as from a tapped notification. */
    fun openTitle(id: String) = start("-f $SAME_WINDOW --es dev.nitrate.OPEN_ITEM $id")

    /** A title playing, as from a home-screen widget. */
    fun play(id: String) = start("-f $SAME_WINDOW --es dev.nitrate.mobile.PLAY_ITEM $id")

    private fun start(how: String) { shell("am start -W -n $app/dev.nitrate.mobile.MainActivity $how") }

    fun exactly(words: String) = place(words) != null

    /** Where what says exactly [words] is, waited for up to [ms]; null when it didn't show. */
    fun find(words: String, ms: Long): Point? {
        var at: Point? = null
        waitFor(ms) { place(words)?.also { at = it } != null }
        return at
    }

    /** Taps what says [words] (or more than that, as a card with its year), moving down the page to find it where [scroll]. */
    fun tap(words: String, patience: Long = 15_000, scroll: Boolean = true) {
        var at: Point? = null
        fun look() = (place(words) ?: place(words, exactly = false))?.also { at = it } != null
        if (!waitFor(patience, ::look) && scroll) (1..5).firstOrNull { swipe(on = true); look() }
        val point = at ?: lost("\"$words\"")
        Log.i("NitrateChecks", "Tap: $words")
        tapAt(point.x, point.y)
        Thread.sleep(1_500)
    }

    fun tapAt(x: Int, y: Int) = touches(x, y, 60, SystemClock.uptimeMillis() - 60)

    /** Two taps close enough together to count as a double tap. */
    fun doubleTap(x: Int, y: Int) = (SystemClock.uptimeMillis() - 90).let { touches(x, y, 20, it, it + 70) }

    /**
     * Taps given to Android's input itself, at once, each touch stamped with its own moment just past ([downs]) and held
     * for [held] ms. Not by [androidx.test.uiautomator.UiDevice.click]: UiAutomation's injectInputEvent waits for the
     * screen to settle before every press and every lift, half a second on a slow emulator, and a tap held that long is
     * a long press (which the player leaves alone), two of them no double tap.
     */
    private fun touches(x: Int, y: Int, held: Long, vararg downs: Long) {
        val input = instrumentation.context.getSystemService(InputManager::class.java)
        // Hidden, but open to apps by reflection; only the shell may use it.
        val inject = InputManager::class.java.getMethod("injectInputEvent", InputEvent::class.java, Int::class.javaPrimitiveType)
        val automation = instrumentation.uiAutomation
        automation.adoptShellPermissionIdentity("android.permission.INJECT_EVENTS")
        try {
            for (down in downs) for ((action, at) in listOf(MotionEvent.ACTION_DOWN to down, MotionEvent.ACTION_UP to down + held)) {
                val event = MotionEvent.obtain(down, at, action, x.toFloat(), y.toFloat(), 0).apply { source = InputDevice.SOURCE_TOUCHSCREEN }
                if (inject.invoke(input, event, 0) != true) error("Android didn't take a touch")
                event.recycle()
            }
        } finally {
            automation.dropShellPermissionIdentity()
        }
    }

    val width get() = device.displayWidth
    val height get() = device.displayHeight

    /** Where the first thing of [kind] (its class, as Android's accessibility names it) is on screen. */
    fun boundsOf(kind: String): Rect? {
        fresh()
        return try { device.findObject(By.pkg(app).clazz(kind))?.visibleBounds } catch (_: StaleObjectException) { null }
    }

    fun back() { device.pressBack(); Thread.sleep(1_500) }
    fun leave() { device.pressHome(); Thread.sleep(2_000) }

    /** The phone held sideways, or upright again. */
    fun turn(sideways: Boolean) {
        if (sideways) device.setOrientationLeft() else { device.setOrientationNatural(); device.unfreezeRotation() }
        Thread.sleep(2_000)
    }

    /** One swipe up the middle of the screen, [on] down the page or back. */
    fun swipe(on: Boolean) {
        val x = width / 2
        val (low, high) = height * 3 / 4 to height / 4
        if (on) device.swipe(x, low, x, high, 12) else device.swipe(x, high, x, low, 12)
        Thread.sleep(900)
    }

    /** Types into the field showing [hint] and sends the page off with Enter. */
    fun type(hint: String, text: String) {
        tap(hint)
        typeHere(text)
        device.pressEnter()
        Thread.sleep(1_000)
    }

    /**
     * Types into the field already open, and sees that it's there: a slow emulator can have the field open before its
     * keyboard is, and what is typed then is lost. Three times at most.
     */
    fun typeHere(text: String) {
        await("a field open for typing") { field() != null }
        repeat(3) { round ->
            if (round > 0) { Log.i("NitrateChecks", "Typing again"); field()?.clear() }
            Thread.sleep(1_000) // The on-screen keyboard coming up.
            shell("input text $text")
            // A password reads as as many dots.
            if (waitFor(5_000) { field()?.text.orEmpty().let { it == text || it == "\u2022".repeat(text.length) } }) return Thread.sleep(700)
        }
        lost("what was typed in its field")
    }

    private fun field() = run { fresh(); device.findObject(By.pkg(app).focused(true).clazz("android.widget.EditText")) }

    fun await(what: String, ms: Long = 60_000, ready: () -> Boolean) { if (!waitFor(ms, ready)) lost(what) }

    /** The middle of what says [words] (as text, or as what a screen reader says), or null. */
    private fun place(words: String, exactly: Boolean = true): Point? {
        fresh()
        val found = if (exactly) device.findObject(By.pkg(app).text(words)) ?: device.findObject(By.pkg(app).desc(words))
        else device.findObject(By.pkg(app).textContains(words)) ?: device.findObject(By.pkg(app).descContains(words))
        return try { found?.visibleCenter } catch (_: StaleObjectException) { null }
    }

    private fun lost(what: String): Nothing {
        if (pid().isEmpty()) throw AppGone()
        fresh()
        val words = device.findObjects(By.pkg(app)).mapNotNull { o ->
            try { listOfNotNull(o.text, o.contentDescription).firstOrNull { it.isNotBlank() } } catch (_: StaleObjectException) { null }
        }.distinct().take(60)
        error("Couldn't reach $what. On screen in ${device.currentPackageName}: ${words.joinToString(" | ")}")
    }

    private companion object {
        /** New task, clear top, single top: the open Nitrate takes it, as its own notifications ask. */
        const val SAME_WINDOW = "0x34000000"
    }
}
