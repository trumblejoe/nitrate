package dev.nitrate.desktop

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.rememberNavController
import dev.nitrate.android.AppContainer
import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.rows.MediaRow
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.core.rows.RowStyle
import dev.nitrate.core.update.UpdateChannel
import dev.nitrate.mobile.ui.AppActions
import dev.nitrate.mobile.ui.CinematicRow
import dev.nitrate.mobile.ui.RowStyleKeys
import dev.nitrate.mobile.ui.NitrateTheme
import androidx.compose.ui.test.runDesktopComposeUiTest
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A keyboard's [ ] over a row of a page step that row's look, as the TV's ⏪ ⏩ do; with no row under the mouse they're left alone. */
@OptIn(ExperimentalTestApi::class)
class RowStyleKeysTest {
    private fun key(k: androidx.compose.ui.input.key.Key) = RowStyleKeys.key(k, down = true)

    @Test
    fun `brackets over a row step its look`() = runDesktopComposeUiTest(1280, 800) {
        val home = kotlin.io.path.createTempDirectory("nitrate-rowkeys").toFile()
        val platform = DesktopPlatform(DesktopVersion("0.1.0", 1, UpdateChannel.NONE), DesktopFolders(File(home, "data"), File(home, "cache"), File(home, "downloads")))
        val c = AppContainer(platform, "test", "0", serverOverride = PlayingServer())
        val row = MediaRow("home/test", dev.nitrate.core.words.Words.plain("Films"), (1..6).map { MediaItem("m$it", "Film $it", ItemKind.MOVIE) }, RowDisplay(style = RowStyle.POSTER))
        var shown by mutableStateOf(RowDisplay(style = RowStyle.POSTER))
        setContent {
            NitrateTheme {
                val actions = AppActions(c, rememberNavController(), play = { _, _ -> })
                Column {
                    Spacer(Modifier.height(40.dp).testTag("above"))
                    Column(Modifier.testTag("row")) { CinematicRow(row, shown, actions, onDisplay = { shown = it }) }
                }
            }
        }
        waitForIdle()
        assertFalse(key(androidx.compose.ui.input.key.Key.RightBracket), "no row under the mouse: left alone")
        onNodeWithTag("row").performMouseInput { moveTo(Offset(300f, 120f)) }
        waitForIdle()
        assertTrue(key(androidx.compose.ui.input.key.Key.RightBracket))
        waitForIdle()
        assertEquals(RowDisplay(style = RowStyle.POSTER).stepped(1).style, shown.style)
        assertTrue(key(androidx.compose.ui.input.key.Key.LeftBracket))
        waitForIdle()
        assertEquals(RowStyle.POSTER, shown.style)
        onNodeWithTag("above").performMouseInput { moveTo(Offset(10f, 10f)) }
        waitForIdle()
        assertFalse(key(androidx.compose.ui.input.key.Key.RightBracket), "the mouse left the row")
    }
}
