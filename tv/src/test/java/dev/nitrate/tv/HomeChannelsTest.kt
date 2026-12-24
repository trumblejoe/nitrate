package dev.nitrate.tv

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import dev.nitrate.tv.channels.HomeChannels
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class)
class HomeChannelsTest {
    /** Android refuses a channel without a logo, and then the TV's home screen has nothing of Nitrate. */
    @Test fun theChannelHasALogo() {
        val logo = HomeChannels.logo(ApplicationProvider.getApplicationContext())
        assertNotEquals(0, logo.getPixel(logo.width / 2, logo.height / 2))
    }
}
