package dev.nitrate.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.nitrate.core.pages.TvMenuStyle
import dev.nitrate.tv.ui.home.NavEntry
import dev.nitrate.tv.ui.home.TvMenu
import dev.nitrate.tv.ui.theme.NitrateTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The hidden menu's edge never keeps focus: a page that fills the screen and comes late still gets it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w960dp-h540dp-land-television-night-xhdpi", application = android.app.Application::class)
class MenuEdgeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun lateHome(style: TvMenuStyle) {
        var loaded by mutableStateOf(false)
        compose.setContent {
            NitrateTheme {
                TvMenu(style, stops = emptyList<NavEntry>(), dial = emptyList(), overlay = true) {
                    if (loaded) Box(Modifier.fillMaxSize().testTag("page").focusable())
                }
            }
        }
        val edge = compose.onNode(hasContentDescription("Menu"))
        edge.performSemanticsAction(SemanticsActions.RequestFocus)
        compose.mainClock.advanceTimeBy(1_000)
        edge.assertIsFocused()
        loaded = true
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        compose.onNodeWithTag("page").assertIsFocused()
    }

    @Test fun overlay() = lateHome(TvMenuStyle.OVERLAY)
    @Test fun dial() = lateHome(TvMenuStyle.RADIAL)
}
