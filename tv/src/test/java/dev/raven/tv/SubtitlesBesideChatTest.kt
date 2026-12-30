package dev.raven.tv

import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.raven.android.playback.applySubtitleStyle
import dev.raven.android.playback.assSubtitles
import dev.raven.core.playback.SubtitleStyle
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** With the whole chat over the picture's right side, subtitles keep to what's left of it, and go back once it closes. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], application = android.app.Application::class)
class SubtitlesBesideChatTest {
    @Test fun subtitlesKeepClear() {
        val view = PlayerView(ApplicationProvider.getApplicationContext())
        view.applySubtitleStyle(SubtitleStyle())
        view.measure(View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, 1920, 1080)

        view.applySubtitleStyle(SubtitleStyle(), asidePx = 480)
        // Text: the narrower space, at its own size. A script libass draws: smaller, towards the bottom left.
        assertEquals(480, view.subtitleView!!.paddingRight)
        assertEquals(1f, view.subtitleView!!.scaleX)
        assertEquals(0.75f, view.assSubtitles().scaleX)
        assertEquals(0f, view.assSubtitles().pivotX)

        view.applySubtitleStyle(SubtitleStyle())
        assertEquals(0, view.subtitleView!!.paddingRight)
        assertEquals(1f, view.assSubtitles().scaleX)
    }
}
