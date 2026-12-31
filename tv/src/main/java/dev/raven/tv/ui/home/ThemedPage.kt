package dev.raven.tv.ui.home

import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.focusable
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import dev.raven.core.pages.TvMenuStyle
import dev.raven.core.pages.MenuStops
import dev.raven.core.pages.CustomPage
import dev.raven.core.pages.DisplayPrefs
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import dev.raven.core.pages.MenuGroups
import dev.raven.core.pages.MenuLayout
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import dev.raven.core.model.CollectionKind
import dev.raven.core.model.MediaItem
import dev.raven.core.themes.besidePageTheme

/**
 * What's behind and in front of a page, kept for as long as the page frame shows (so switching tabs
 * never restarts it): the page's backdrop (the focused title's picture, reported by the page with
 * `PageBackdropSlot`, or the colour or gradient chosen for [pageKey]), then the back and middle of
 * its theme and the day's occasion (clear of [insets], where a menu sits; never in the player), the
 * page, and the theme's front over it. Menu pages get it from `MainMenu`; others (More from…) use it
 * directly.
 */
@Composable
fun ThemedPage(pageKey: String?, insets: MenuInsets = MenuInsets(), host: dev.raven.tv.ui.pages.CustomizeHost? = null, content: @Composable () -> Unit) {
    // The page's own layout (core PageLooks): everything inside reads it as the display prefs.
    val stored = dev.raven.tv.ui.components.LocalDisplayPrefs.current
    // The page's own layout, and the Customize panel held here so it outlives the page's
    // redraws (a row's new style, rows ↔ full-screen artwork).
    val customize = host ?: remember { dev.raven.tv.ui.pages.CustomizeHost() }
    customize.preview.Settle(stored)
    // With a choice in focus in Customize, the page shows it before it's chosen.
    val prefs = dev.raven.core.pages.PageLooks.forPage(customize.preview.on(stored), pageKey)
    val theme = pageKey?.let { dev.raven.core.pages.Atmosphere.theme(prefs, it) }
    val occasion = dev.raven.tv.ui.effects.rememberOccasion(prefs.effects, pageKey)
    val themed = !prefs.easyMode
    val cornerRoom = LocalCornerRoom.current
    val clear = Modifier.padding(start = insets.start, top = insets.top, end = insets.end, bottom = insets.bottom)
    val behind = remember { dev.raven.tv.ui.effects.ThemeBehind() }
    val scene = themed && prefs.effects.on && occasion?.group == dev.raven.core.effects.OccasionGroup.DUDEISM
    androidx.compose.runtime.SideEffect { behind.scene = scene }
    val chosenBackdrop = pageKey?.let { dev.raven.core.pages.Atmosphere.backdrop(prefs, it) }
    val backdrop = chosenBackdrop ?: dev.raven.core.effects.PageBackdrop.ARTWORK
    // Drench takes the focused title's colour (only read in Drench: the picture's colour costs a small download).
    if (dev.raven.core.look.Drench.moves(prefs.appTheme)) dev.raven.showviews.look.DrenchFrom(dev.raven.tv.ui.effects.rememberArtColor(behind.artwork))
    if (pageKey != null) dev.raven.tv.ui.pages.CustomizeLayer(customize, pageKey)
    // The page in the theme being tried, if one is (the panel, the menu and everything else stay in the one in use).
    val trying = prefs.appTheme != stored.appTheme || prefs.trueBlack != stored.trueBlack
    androidx.compose.runtime.CompositionLocalProvider(dev.raven.tv.ui.effects.LocalThemeBehind provides behind, dev.raven.tv.ui.components.LocalDisplayPrefs provides prefs) { dev.raven.tv.ui.theme.RavenTheme {
        // A menu's page is made smaller with its menu ([MainMenu]).
        dev.raven.tv.ui.pages.BesideCustomize(host == null && customize.request != null) { androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().then(if (trying) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)) {
            if (behind.plain && chosenBackdrop == null) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(dev.raven.tv.ui.library.plainGround()))
            else if (behind.titles > 0 || !backdrop.followsTitle) dev.raven.tv.ui.effects.PageBackground(backdrop, behind.artwork, clean = behind.clean, steadyEnd = behind.steadyEnd)
            // Title theme: the focused title's ClearArt between the theme's far layer and its middle one
            // (snow falls in front of it); the title theme's own embers give way to a theme or occasion.
            val settled = rememberSettledCutout(behind).takeIf { pageKey != null && dev.raven.core.themes.TitleThemes.on(prefs, dev.raven.core.pages.PageLooks.ownerOf(pageKey)) }
            // Its ClearArt; nothing for a title without one.
            val cutout = settled?.let { (art, owner) -> art?.let { it to owner } }
            if (themed) dev.raven.tv.ui.effects.EffectsLayer(theme, occasion, prefs.effects, clear, shelf = behind.shelf, depths = if (cutout != null) setOf(dev.raven.tv.ui.effects.Depth.BACK) else dev.raven.tv.ui.effects.BEHIND)
            if (cutout != null) {
                val pageThemeShowing = themed && prefs.effects.on && (theme != null && theme != dev.raven.core.effects.PageTheme.NONE || occasion != null)
                CutoutLayer(cutout, behind, pageThemeShowing, dev.raven.core.themes.TitleThemes.still(prefs), clear)
                if (themed) dev.raven.tv.ui.effects.EffectsLayer(theme, occasion, prefs.effects, clear, shelf = behind.shelf, depths = setOf(dev.raven.tv.ui.effects.Depth.MID))
            }
            androidx.compose.runtime.CompositionLocalProvider(
                dev.raven.tv.ui.pages.LocalLayoutPage provides pageKey,
                dev.raven.tv.ui.pages.LocalCustomizeHost provides customize.takeIf { pageKey != null },
                // The clock and the menu's profile corner (Search, the avatar) both keep the top end clear.
                dev.raven.tv.ui.components.LocalClockRoom provides (if (prefs.tvClock) dev.raven.tv.ui.components.ClockRoom else 0.dp) + cornerRoom,
            ) { content() }
            // The clock, top end, clear of the menu; the page keeps that corner free (LocalClockRoom).
            if (prefs.tvClock) dev.raven.tv.ui.components.PageClock(Modifier.align(androidx.compose.ui.Alignment.TopEnd).then(clear).padding(top = 20.dp, end = 28.dp + cornerRoom))
            if (themed) dev.raven.tv.ui.effects.EffectsLayer(theme, occasion, prefs.effects, clear, shelf = behind.shelf, depths = dev.raven.tv.ui.effects.INFRONT)
        } }
    } }
}

/** The focused title's ClearArt (if any) and owner once focus has rested on it a moment (so pressing along a row doesn't flash every title's). */
@Composable
private fun rememberSettledCutout(behind: dev.raven.tv.ui.effects.ThemeBehind): Pair<String?, String>? {
    var settled by remember { androidx.compose.runtime.mutableStateOf<Pair<String?, String>?>(null) }
    val now = behind.cutoutOwner?.let { behind.cutout to it }
    androidx.compose.runtime.LaunchedEffect(now) {
        if (now != null) kotlinx.coroutines.delay(CutoutSettleMs)
        settled = now
    }
    return settled
}

/** The cutout, on the side the page leaves free, a new treatment for each title (core `themes/TitleThemeVisits`). */
@Composable
private fun CutoutLayer(cutout: Pair<String, String>, behind: dev.raven.tv.ui.effects.ThemeBehind, pageThemeShowing: Boolean, still: Boolean, clear: Modifier) {
    val (url, owner) = cutout
    val treatment = dev.raven.showviews.look.rememberTitleTreatment(dev.raven.tv.ui.pages.LocalTvContainer.current?.titleThemes, owner, url).besidePageTheme(pageThemeShowing)
    val tint = dev.raven.tv.ui.effects.rememberArtColor(behind.artwork)
    val start = behind.cutoutAtStart
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().then(clear)) {
        androidx.compose.runtime.key(url) {
            dev.raven.showviews.look.TitleCutout(
                url, tint,
                Modifier.align(if (start) androidx.compose.ui.Alignment.TopStart else androidx.compose.ui.Alignment.TopEnd)
                    .padding(start = if (start) 72.dp else 0.dp, end = if (start) 0.dp else 72.dp)
                    .fillMaxWidth(0.46f).height(maxHeight * behind.cutoutBottom),
                treatment = treatment,
                alignment = if (start) androidx.compose.ui.Alignment.BottomStart else androidx.compose.ui.Alignment.BottomEnd,
                still = still,
            )
        }
    }
}

private const val CutoutSettleMs = 450L
