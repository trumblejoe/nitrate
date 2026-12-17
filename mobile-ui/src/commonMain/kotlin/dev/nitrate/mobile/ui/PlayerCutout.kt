package dev.nitrate.mobile.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.themes.TitleThemes
import dev.nitrate.core.themes.themeOwnerId

/**
 * [item]'s cutout (its ClearArt, or one the Companion made overnight: frames only from what the user
 * has watched) standing beside the player's menus, still, faded in once loaded; nothing while it's
 * off (core `TitleThemes.playerWanted`), or when the title has none. The same pose for the whole play.
 */
@Composable
internal fun PlayerCutout(actions: AppActions, item: MediaItem?, modifier: Modifier) {
    if (item == null || !TitleThemes.playerWanted(LocalDisplayPrefs.current, item)) return
    val owner = themeOwnerId(item)
    val cutout = dev.nitrate.showviews.look.rememberTitleCutout(actions.container.titleCutouts, owner, actions.server.clearArtUrl(item), item.id) ?: return
    // A frame's cutout stands in its own frame, blurred behind it (a depth still).
    dev.nitrate.showviews.look.TitleCutout(cutout, null, modifier, still = true, scene = actions.container.titleCutouts.sceneOf(cutout))
}
