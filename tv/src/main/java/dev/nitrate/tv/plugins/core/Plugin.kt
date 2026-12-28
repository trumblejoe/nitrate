package dev.nitrate.tv.plugins.core

import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import dev.nitrate.android.AppContainer
import dev.nitrate.core.plugins.PlaybackControls
import dev.nitrate.core.plugins.PluginStorage

/** What a plugin's TV screens get to work with. */
class PluginContext(
    val container: AppContainer,
    /** Plays a title from a moment, through the guards (TV `PlaybackGate`). */
    val playFrom: ((dev.nitrate.core.model.MediaItem, Long) -> Unit)? = null,
) {
    val server get() = container.server
    val store: PluginStorage get() = container.plugins.host.store
}

/**
 * The TV screens for a plugin whose logic lives in :core (matched by [pluginId]). A plugin can
 * have a settings page, a panel beside the video, and a full page reachable from Home.
 */
interface TvPluginUi {
    val pluginId: String

    /** Optional settings, shown under the plugin in Plugins. */
    val settings: (@Composable (PluginContext) -> Unit)? get() = null
}

/**
 * A panel that takes the player's screen, the picture playing on small in its top right corner
 * ([PanelPicture]); opened from the controls or with Ctrl + [shortcut]. The panel leaves the
 * picture's place clear and takes focus as it opens.
 */
interface PlayerPanel : TvPluginUi {
    /** The panel's name in the player (a strings-file entry). */
    @get:androidx.annotation.StringRes val panelLabel: Int
    val shortcut: Key

    @Composable
    fun Panel(context: PluginContext, playback: PlaybackControls, modifier: Modifier)
}

/** A full-screen page reachable from Home. */
interface ScreenPlugin : TvPluginUi {
    /** The page's name where it's offered (a strings-file entry). */
    @get:androidx.annotation.StringRes val screenLabel: Int

    @Composable
    fun Screen(context: PluginContext)
}

/** Where the player's picture is while a [PlayerPanel] is open, for the player and the panel alike. */
object PanelPicture {
    val WIDTH = 264.dp
    val HEIGHT = 148.5.dp
    val TOP = 24.dp
    val END = 32.dp
}

/**
 * The ways between a [PlayerPanel] and the small picture, which focus doesn't find by itself (it looks
 * inside the panel first, and the panel lies under the picture): the panel sends focus to [picture]
 * from what's [beside] and [below] it (`Modifier.focusProperties`), and marks those two so the player can send it back.
 */
class PanelPictureFocus {
    val picture = androidx.compose.ui.focus.FocusRequester()
    val beside = androidx.compose.ui.focus.FocusRequester()
    val below = androidx.compose.ui.focus.FocusRequester()

    /** The panel's main thing (the script), where focus goes back to when a prompt over the picture goes. */
    val main = androidx.compose.ui.focus.FocusRequester()

    /** Closes the panel. */
    var close: () -> Unit = {}

    /** The panel is using its own [PlayerPanel.shortcut] for something else just now, so it doesn't close it. */
    var keepsShortcut = false
}

val LocalPanelPicture = androidx.compose.runtime.staticCompositionLocalOf<PanelPictureFocus?> { null }
