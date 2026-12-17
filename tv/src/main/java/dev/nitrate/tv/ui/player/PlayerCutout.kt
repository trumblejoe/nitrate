package dev.nitrate.tv.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.themes.TitleThemes
import dev.nitrate.core.themes.themeOwnerId
import dev.nitrate.tv.ui.components.LocalDisplayPrefs
import dev.nitrate.tv.ui.pages.LocalTvContainer

/**
 * [item]'s cutout (its ClearArt, or one the Companion made overnight: frames only from what the user
 * has watched) standing beside one of the player's menus, still, faded in once loaded; nothing while
 * it's off (core `TitleThemes.playerWanted`), or when the title has none. The same pose for the whole
 * play ([visit]), so opening More twice doesn't swap the figure.
 */
@Composable
internal fun PlayerCutout(item: MediaItem?, clearArt: String?, visit: Any, modifier: Modifier) {
    val prefs = LocalDisplayPrefs.current
    if (item == null || !TitleThemes.playerWanted(prefs, item)) return
    val owner = themeOwnerId(item)
    val cutout = dev.nitrate.showviews.look.rememberTitleCutout(LocalTvContainer.current?.titleCutouts, owner, clearArt, visit) ?: return
    // A frame's cutout stands in its own frame, blurred behind it (a depth still).
    dev.nitrate.showviews.look.TitleCutout(cutout, null, modifier, still = true, scene = LocalTvContainer.current?.titleCutouts?.sceneOf(cutout))
}
