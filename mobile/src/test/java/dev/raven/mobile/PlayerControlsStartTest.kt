package dev.raven.mobile

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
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

    /** Already playing as its view is made, as the next episode can be: Media3 shows no controls by itself then. */
    @OptIn(UnstableApi::class)
    private class Playing(player: Player) : ForwardingPlayer(player) {
        override fun getPlaybackState() = Player.STATE_READY
        override fun getPlayWhenReady() = true
        override fun isPlaying() = true
    }

    @Test
    fun controlsOfATitleAlreadyPlayingShowAndThenHide() {
        val said = mutableListOf<Boolean>()
        compose.setContent {
            VideoSurface(Playing(ExoPlayer.Builder(compose.activity).build()), onControlsVisible = { said += it }, modifier = Modifier.fillMaxSize())
        }
        compose.waitForIdle()
        repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500)) }
        assertEquals("Shown at first, then hidden by themselves: $said", listOf(true, false), said.distinct())
    }
}
