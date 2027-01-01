@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.raven.mobile.ui

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.cinematic_play
import dev.raven.mobile.ui.res.cinematic_play_title
import org.jetbrains.compose.resources.stringResource

// ---- Artwork tint ----

/** The colour taken from the artwork on screen; screens tint their background and accents with it. */
val LocalArtworkTint = compositionLocalOf<Color?> { null }

/** Fills the screen with a soft wash of [tint] fading into the background, animated as it changes. */
@Composable
fun TintedBackdrop(artworkTint: Color?, modifier: Modifier = Modifier, strength: Float = 0.38f, content: @Composable BoxScope.() -> Unit) {
    val bg = MaterialTheme.colorScheme.background
    val prefs = LocalDisplayPrefs.current
    // A fixed accent replaces the artwork colour everywhere.
    val tint = if (prefs.tintFromArtwork) artworkTint else prefs.fixedAccent
    val animated by animateColorAsState(tint ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), tween(900), label = "tint")
    Box(
        modifier.fillMaxSize().background(bg).background(
            Brush.verticalGradient(0f to animated.copy(alpha = strength), 0.55f to animated.copy(alpha = strength * 0.25f), 1f to Color.Transparent),
        ),
    ) {
        CompositionLocalProvider(LocalArtworkTint provides tint) { content() }
    }
}

/**
 * The page's own colour on Home and in the libraries: near-black under a dark theme (a hint of its colour left), so the
 * artwork is all that's bright; a light page stays as it is.
 */
@Composable
fun pageGround(): Color {
    val bg = MaterialTheme.colorScheme.background
    return if (bg.luminance() < 0.5f) androidx.compose.ui.graphics.lerp(bg, Color.Black, 0.5f) else bg
}

/**
 * Home's and the libraries' background: [pageGround], with no wash from the artwork ([artworkTint] still colours the
 * accents). Drench keeps its wash: the title's colour is what that theme is.
 */
@Composable
fun PlainBackdrop(artworkTint: Color?, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val prefs = LocalDisplayPrefs.current
    if (dev.raven.core.look.Drench.moves(prefs.appTheme)) return TintedBackdrop(artworkTint, modifier, content = content)
    val tint = if (prefs.tintFromArtwork) artworkTint else prefs.fixedAccent
    Box(modifier.fillMaxSize().background(pageGround())) {
        CompositionLocalProvider(LocalArtworkTint provides tint) { content() }
    }
}

/** Accent for buttons and highlights on a tinted screen: the artwork colour if there is one. */
@Composable
fun accentColor(): Color {
    val tint = LocalDisplayPrefs.current.fixedAccent ?: LocalArtworkTint.current ?: MaterialTheme.colorScheme.primary
    return animateColorAsState(tint, tween(700), label = "accent").value
}

/**
 * The accent for small words (labels, headings): the title's own colour, lightened on a dark page
 * (darkened on a light one) until it reads, so a deep purple or navy tint stays legible.
 */
@Composable
fun accentTextColor(): Color {
    val accent = accentColor()
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    return if (dark) {
        if (accent.luminance() >= 0.3f) accent else androidx.compose.ui.graphics.lerp(accent, Color.White, ((0.3f - accent.luminance()) / 0.7f + 0.25f).coerceIn(0f, 0.7f))
    } else {
        if (accent.luminance() <= 0.25f) accent else androidx.compose.ui.graphics.lerp(accent, Color.Black, ((accent.luminance() - 0.25f) / 0.75f + 0.2f).coerceIn(0f, 0.6f))
    }
}

/** Black or white, whichever reads on [color]. */
fun contentOn(color: Color): Color = if (color.red * 0.299f + color.green * 0.587f + color.blue * 0.114f > 0.6f) Color(0xFF111111) else Color.White

/**
 * Fades content out towards its bottom edge (from [from] down), so artwork melts into whatever
 * is behind it, tinted or not, with no visible seam.
 */
fun Modifier.fadeBottom(from: Float = 0.55f): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(from to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
    }

// ---- Shared element transitions (poster -> details) ----

val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalNavAnimatedScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Artwork that morphs between screens: a card and the page it opens share [key]. Does nothing
 * outside navigation (previews, screenshot tests).
 */
@Composable
fun Modifier.sharedArtwork(key: String?): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val anim = LocalNavAnimatedScope.current ?: return this
    if (key == null) return this
    return with(shared) {
        this@sharedArtwork.sharedBounds(rememberSharedContentState(key), anim, boundsTransform = { _, _ -> tween(450) })
    }
}

// ---- Touch feel ----

/** Shrinks slightly while pressed, then springs back; [onLongClick] (with a small buzz) when given. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressable(onClick: () -> Unit, role: Role = Role.Button, onLongClick: (() -> Unit)? = null): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else if (focused) 1.03f else 1f, label = "press")
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    // A keyboard: Page Up/Down and Home/End move focus through the page (`PageKeys`), before the
    // list around this takes them to scroll alone and leaves focus behind off screen.
    val scaled = this.graphicsLayer { scaleX = scale; scaleY = scale }.focusRing(source)
        .onKeyEvent { e -> PageKeys.isPageMove(e) && PageKeys.handle(e) }
    if (onLongClick == null) return scaled.clickable(source, indication = null, role = role, onClick = onClick)
    // A keyboard: Shift+F10 or the menu key shows what a right-click (or a long press) does.
    return scaled.onKeyEvent { e -> if (PageKeys.isMenu(e)) { onLongClick(); true } else false }.combinedClickable(
        interactionSource = source, indication = null, role = role, onClick = onClick,
        onLongClick = { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); onLongClick() },
    ).secondaryClick(onLongClick)
}

/**
 * A ring just inside what has focus from a keyboard or the phone's remote (the PC; a tablet's
 * keyboard), so it's clear where the arrows are. Touch never focuses these and a mouse click
 * doesn't either, so they never show it. Inside the edge, since many callers clip first.
 */
@Composable
fun Modifier.focusRing(source: androidx.compose.foundation.interaction.InteractionSource, corner: androidx.compose.ui.unit.Dp = 16.dp): Modifier {
    val focused by source.collectIsFocusedAsState()
    val ring = MaterialTheme.colorScheme.onBackground
    return drawWithContent {
        drawContent()
        if (focused) {
            val w = 3.dp.toPx()
            drawRoundRect(
                ring, topLeft = androidx.compose.ui.geometry.Offset(w / 2, w / 2),
                size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(w),
            )
        }
    }
}

/**
 * A mouse's right-click does what a long press does (a desktop's or a tablet's mouse); touch is
 * untouched. Inside the click handling, so the right button's press never counts as a tap.
 */
fun Modifier.secondaryClick(onClick: () -> Unit): Modifier = pointerInput(onClick) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent()
            if (event.type == androidx.compose.ui.input.pointer.PointerEventType.Press && event.buttons.isSecondaryPressed) {
                event.changes.forEach { it.consume() }
                onClick()
            }
        }
    }
}

/**
 * A round Play over a card's picture, shown while a mouse pointer is over the card ([hovered]);
 * never on touch, where a tap opens the card as before. Read out as "Play <title>".
 */
@Composable
fun HoverPlay(hovered: Boolean, item: dev.raven.core.model.MediaItem, onPlay: () -> Unit, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 52.dp) {
    androidx.compose.animation.AnimatedVisibility(
        hovered, modifier,
        enter = androidx.compose.animation.fadeIn(tween(120)) + androidx.compose.animation.scaleIn(tween(120), initialScale = 0.85f),
        exit = androidx.compose.animation.fadeOut(tween(120)),
    ) {
        val accent = accentColor()
        val playTitle = stringResource(Res.string.cinematic_play_title, item.spokenTitle)
        Box(
            Modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape).background(accent)
                .border(2.dp, Color.White.copy(alpha = 0.85f), androidx.compose.foundation.shape.CircleShape)
                .clickable(role = Role.Button, onClickLabel = stringResource(Res.string.cinematic_play)) { onPlay() }
                .semantics { contentDescription = playTitle },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Default.PlayArrow, null, tint = contentOn(accent), modifier = Modifier.size(size * 0.58f))
        }
    }
}

/** What holding a card of the user's own Continue Watching and Next Up offers, whichever style draws the row; null: another row. */
val LocalHoldOwn = androidx.compose.runtime.compositionLocalOf<((dev.raven.core.model.MediaItem) -> Unit)?> { null }

/** A card's press: [onClick], and holding it offers the "Watching together" choices when [actions] carries them, else [holdOwn]'s. */
@Composable
fun Modifier.cardPress(
    actions: AppActions, item: dev.raven.core.model.MediaItem, holdOwn: ((dev.raven.core.model.MediaItem) -> Unit)? = LocalHoldOwn.current, onClick: () -> Unit,
): Modifier =
    pressable(onClick, onLongClick = actions.cards?.takeIf { it.shares(item) }?.let { c -> { c.hold(item) } } ?: holdOwn?.let { h -> { h(item) } })

// ---- Floating glass navigation ----

data class NavTab(val label: String, val icon: ImageVector)

/**
 * A floating, translucent pill of tabs. The selected tab grows to show its label on an
 * artwork-coloured highlight.
 */
@Composable
fun GlassNavBar(tabs: List<NavTab>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier, focus: androidx.compose.ui.focus.FocusRequester? = null) {
    val accent = accentColor()
    Row(
        modifier
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(pillShape())
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.82f))
            .border(1.dp, pageWash(0.09f), pillShape())
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEachIndexed { i, tab ->
            val isSelected = i == selected
            val bg by animateColorAsState(if (isSelected) accent.copy(alpha = 0.22f) else Color.Transparent, label = "tabBg")
            val fg by animateColorAsState(if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant, label = "tabFg")
            val pad by animateDpAsState(if (isSelected) 16.dp else 12.dp, label = "tabPad")
            val source = remember { MutableInteractionSource() }
            Row(
                // A keyboard reaches it (M, the arrows) with a visible ring, as the rail's tabs.
                Modifier.clip(pillShape()).background(bg)
                    .then(if (isSelected && focus != null) Modifier.focusRequester(focus) else Modifier)
                    .focusRing(source, 22.dp)
                    .clickable(source, indication = androidx.compose.material3.ripple(), role = Role.Tab) { onSelect(i) }.padding(horizontal = pad, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(tab.icon, tab.label, tint = fg, modifier = Modifier.size(22.dp))
                if (isSelected) {
                    Spacer(Modifier.width(8.dp))
                    Text(tab.label, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

// ---- Titles and chips ----

/** A row title with a small artwork-coloured bar. */
@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = ScreenPadding, end = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(18.dp).clip(RoundedCornerShape(2.dp)).background(accentColor()))
        Spacer(Modifier.width(10.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** A row's title on Home, a library or your own page: plain words, with [trailing] (See all) at the end. */
@Composable
fun RowHeader(title: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(start = ScreenPadding, end = 6.dp, bottom = 8.dp).heightIn(min = 26.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp), fontWeight = FontWeight.Bold, color = onPage(), modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Small translucent label, e.g. "4K" or "TV-14" on the hero. */
@Composable
fun GlassChip(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = onPage(),
        modifier = modifier.clip(MaterialTheme.shapes.small).background(pageWash(0.14f))
            .border(1.dp, pageWash(0.12f), MaterialTheme.shapes.small).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

/**
 * A page's action as a pill with its icon and name inside it, the same height as Play's companions
 * (docs/design.md: one button style; names never hang under a button). [iconOnly] is for what everyone
 * knows by its mark (More): round, its name still spoken.
 */
@Composable
fun RoundAction(icon: ImageVector, label: String, onClick: () -> Unit, active: Boolean = false, iconOnly: Boolean = false, content: (@Composable () -> Unit)? = null) {
    val accent = accentColor()
    // Dark glass, never see-through, so the name reads over any artwork (docs/design.md); lit when on.
    val fill = if (active) androidx.compose.ui.graphics.lerp(dev.raven.showviews.look.LookColours.ButtonGlass, accent, 0.3f) else dev.raven.showviews.look.LookColours.ButtonGlass
    val edge = if (active) accent.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.12f)
    val tint = if (active) accentTextColor() else Color.White
    val mark: @Composable () -> Unit = { if (content != null) content() else Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp)) }
    if (iconOnly) Box(
        Modifier.size(44.dp).clip(CircleShape).background(fill).border(1.dp, edge, CircleShape).pressable(onClick)
            .semantics { contentDescription = label; selected = active },
        Alignment.Center,
    ) { mark() }
    else Row(
        Modifier.height(44.dp).clip(pillShape()).background(fill).border(1.dp, edge, pillShape()).pressable(onClick)
            .padding(start = 14.dp, end = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), Alignment.Center) { mark() }
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = tint, maxLines = 1)
    }
}

// ---- Copying text ----


/** Long-press copies [text] (with a small buzz); a tap still does [onClick]. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.copyOnLongPress(text: String, onClick: (() -> Unit)? = null): Modifier {
    val platformActions = dev.raven.mobile.platform.rememberPlatformActions()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    return this.combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = { onClick?.invoke() },
        onLongClick = {
            haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
            platformActions.copy(text, "Raven")
        },
    )
}
