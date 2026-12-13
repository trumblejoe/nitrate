package dev.nitrate.tv.ui.components

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/** The page's background fade: a second change mid-fade carries on from what's on screen, never jumping. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = android.app.Application::class)
class HeldCrossfadeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val colours = mapOf("a" to Color.Red, "b" to Color.Green, "c" to Color.Blue)
    private var url by mutableStateOf<String?>("a")

    private fun middle(): Color = compose.onRoot().captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }

    /** Frame by frame, as a screen runs (one long jump runs the picture's loading and its fade as one step). */
    private fun frames(ms: Long) = repeat((ms / 16).toInt().coerceAtLeast(1)) { compose.mainClock.advanceTimeBy(16); compose.waitForIdle() }

    private fun close(a: Color, b: Color, within: Float) =
        abs(a.red - b.red) <= within && abs(a.green - b.green) <= within && abs(a.blue - b.blue) <= within

    @Test fun aSecondChangeMidFadeLeavesThePictureAsItIs() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.size(100.dp).background(Color.Black)) {
                HeldCrossfade(url, Modifier.fillMaxSize()) { u, loaded, layer ->
                    Box(layer.fillMaxSize().background(colours.getValue(u)))
                    LaunchedEffect(u) { loaded() }
                }
            }
        }
        frames(200)
        assertTrue("starts on the first picture", close(middle(), Color.Red, 0.02f))

        compose.runOnIdle { url = "b" }
        // Halfway through its fade (which starts once the picture is ready, a few frames on).
        frames(200)
        val midway = middle()
        assertTrue("part way between the first two: $midway", midway.red > 0.1f && midway.green > 0.1f)

        // The second press: what's on screen stays as it was, the third picture only starting over it.
        compose.runOnIdle { url = "c" }
        frames(32)
        val after = middle()
        assertTrue("no jump at the second change: $midway → $after", close(midway, after, 0.15f))

        frames(1_000)
        assertTrue("ends on the third picture", close(middle(), Color.Blue, 0.02f))
    }
}
