package dev.raven.desktop

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput

/** Moves the mouse over the player, which brings its controls up: they are hidden as a title starts. */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.moveMouse() {
    onNodeWithTag("player").performMouseInput { moveTo(Offset(20f, 200f)) }
    onNodeWithTag("player").performMouseInput { moveTo(Offset(40f, 220f)) }
}
