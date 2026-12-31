package dev.raven.mobile

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.mobile.platform.VideoSurface
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** The top row follows the player's controls: it has to hear of them however the title starts. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w891dp-h411dp-land-night-xxhdpi", application = android.app.Application::class)
class PlayerControlsStartTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    /** Already playing as its view is made, as the next episode can be: no word that it began. */
    @OptIn(UnstableApi::class)
    private class Playing(player: Player) : ForwardingPlayer(player) {
        override fun getPlaybackState() = Player.STATE_READY
        override fun getPlayWhenReady() = true
        override fun isPlaying() = true
    }

    private fun tenSeconds() = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)) }

    /** Nothing over the black or the picture until a tap, which brings them up for a few seconds. */
    private fun hiddenUntilAskedFor(player: Player) {
        val said = mutableListOf<Boolean>()
        compose.setContent { VideoSurface(player, onControlsVisible = { said += it }, modifier = Modifier.fillMaxSize()) }
        compose.waitForIdle()
        tenSeconds()
        assertEquals("Not by themselves: $said", false, true in said)
        compose.runOnIdle { playerView(compose.activity.window.decorView)!!.showController() }
        compose.waitForIdle()
        assertEquals("Asked for: $said", true, said.last())
    }

    private fun playerView(v: View): PlayerView? =
        v as? PlayerView ?: (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { playerView(g.getChildAt(it)) } }

    @Test
    fun controlsOfATitleStillLoadingStayHidden() = hiddenUntilAskedFor(ExoPlayer.Builder(compose.activity).build())

    @Test
    fun controlsOfATitleAlreadyPlayingStayHiddenAndHideAgain() {
        hiddenUntilAskedFor(Playing(ExoPlayer.Builder(compose.activity).build()))
        tenSeconds()
        assertEquals("Hidden again by themselves", false, playerView(compose.activity.window.decorView)!!.isControllerFullyVisible)
    }

    @Test
    fun controlsComeUpWhenATitleCouldNotStart() {
        val said = mutableListOf<Boolean>()
        val failed = mutableStateOf(false)
        val player = ExoPlayer.Builder(compose.activity).build()
        compose.setContent { VideoSurface(player, onControlsVisible = { said += it }, modifier = Modifier.fillMaxSize(), couldNotStart = failed.value) }
        compose.waitForIdle()
        assertEquals(false, true in said)
        failed.value = true
        compose.waitForIdle()
        tenSeconds()
        assertEquals("Up, and staying: $said", true, said.lastOrNull())
    }
}
