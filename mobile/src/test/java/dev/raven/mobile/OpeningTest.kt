package dev.raven.mobile

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ContextThemeWrapper
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.mobile.ui.Splash
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The app opens on its own pictures, and its first screen draws them where the system did, so nothing jumps. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class, qualifiers = "w411dp-h891dp-port-night-xhdpi")
class OpeningTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun theFirstScreenIsTheOpeningPicture() {
        val activity = compose.activity.packageManager.getActivityInfo(ComponentName(compose.activity, MainActivity::class.java), 0)
        assertEquals(R.style.Theme_Raven_Opening, activity.theme)

        compose.mainClock.autoAdvance = false
        compose.setContent { Splash() }
        compose.mainClock.advanceTimeBy(200)
        val screen = compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

        val themed = ContextThemeWrapper(compose.activity, activity.theme)
        val background = themed.obtainStyledAttributes(intArrayOf(android.R.attr.windowBackground)).getDrawable(0)!!
        val opening = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
        background.setBounds(0, 0, screen.width, screen.height)
        background.draw(Canvas(opening))

        System.getenv("RAVEN_OPENING_SHOTS")?.let { dir ->
            for ((name, b) in listOf("screen" to screen, "opening" to opening)) java.io.File(dir, "phone-$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }

        // Not a plain colour, and all but the edges of shapes the same.
        val points = (0 until screen.height step 3).flatMap { y -> (0 until screen.width step 3).map { x -> screen.getPixel(x, y) to opening.getPixel(x, y) } }
        assertTrue("the letters are there", points.count { (a, _) -> a.red() > 200 && a.blue() > 180 } > 100)
        val apart = points.count { (a, b) -> abs(a.red() - b.red()) > 40 || abs(a.blue() - b.blue()) > 40 }
        assertTrue("$apart of ${points.size} points differ", apart < points.size / 200)
    }

    private fun Int.red() = android.graphics.Color.red(this)
    private fun Int.blue() = android.graphics.Color.blue(this)
}
