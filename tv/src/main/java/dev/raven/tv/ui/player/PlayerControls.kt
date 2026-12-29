package dev.raven.tv.ui.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.network.httpHeaders
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import coil3.toBitmap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import dev.raven.tv.ui.theme.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.core.model.MediaItem
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.showviews.look.LookColours
import dev.raven.tv.R

internal const val SEEK_BACK_MS = 10_000L
internal const val SEEK_FORWARD_MS = 30_000L

/**
 * Where focus is in the player's controls: each button has a requester by its label, and the last
 * one focused is remembered, so closing a pop-up puts focus back on the button that opened it.
 */
@Stable
internal class ControlFocus {
    private val requesters = mutableMapOf<String, FocusRequester>()
    var last: String? = null
    /** Where each button sits in the window, kept out of Compose state so moving buttons rebuild nothing: a list opened from one opens beside it. */
    val bounds = mutableMapOf<String, androidx.compose.ui.geometry.Rect>()

    fun of(key: String): FocusRequester = requesters.getOrPut(key) { FocusRequester() }

    fun playPause() {
        runCatching { of(PLAY_PAUSE).requestFocus() }
    }

    /** Back to the button focused last (it may have gone, e.g. "Why converting?"): else play/pause. */
    fun restore() {
        val key = last ?: return playPause()
        if (!runCatching { of(key).requestFocus() }.getOrDefault(false)) playPause()
    }

    companion object {
        const val PLAY_PAUSE = "play-pause"
    }
}

/**
 * The bar at the bottom of the player: title, seek bar and one row of buttons. Every button looks
 * the same until focused, and the focused one is unmistakable (bright, larger, ringed), so it's
 * always clear which one OK will press, play/pause included.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PlayerControls(
    item: MediaItem?,
    plan: PlaybackPlan?,
    /** The clock, read only by the seek bar (the rest of the controls aren't redrawn as it ticks). */
    position: () -> Long,
    duration: () -> Long,
    playing: Boolean,
    focus: ControlFocus,
    onPlayPause: () -> Unit,
    onSeek: (Long) -> Unit,
    buttons: List<PlayerAction>,
    /** The server's small pictures along the title: with them a spot is picked on the seek bar by its picture, and OK plays from it ([onSeekTo]). Null: each press skips at once. */
    preview: SeekPreview? = null,
    onSeekTo: (Long) -> Unit = {},
    /** Down from the buttons: opens the More panel. */
    onDown: () -> Unit = {},
    /** Said beside the buttons, not pressed (easy mode's "With Will · on your own"). */
    note: String? = null,
    /** Where the row of buttons is (in the root), so a pop-up can dock at its right end when there's room. */
    onButtonsPlaced: (androidx.compose.ui.geometry.Rect) -> Unit = {},
) {
    val edge = with(LocalDensity.current) { EDGE.toPx() }
    // The buttons' row runs to the screen's edges, so a focused button grows without being cut; scrolled, it still stops short of them.
    val clearOfTheEdge = remember(edge) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                offset < edge -> offset - edge
                offset + size > containerSize - edge -> minOf(offset + size - containerSize + edge, offset - edge)
                else -> 0f
            }
        }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, dev.raven.tv.ui.theme.scrim(0.9f))))
            .padding(top = 80.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item?.let {
            Text(it.displayTitle, style = MaterialTheme.typography.headlineSmall, color = Color.White, modifier = Modifier.padding(horizontal = EDGE))
            it.episodeLabel?.let { label -> Text(label, style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f), modifier = Modifier.padding(horizontal = EDGE)) }
        }
        Box(Modifier.padding(horizontal = EDGE)) { SeekBar(position, duration, onSeek, preview, onSeekTo) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides clearOfTheEdge) { Row(
            // Down from the buttons opens the More panel (episodes, chapters, cast, extras, settings).
            Modifier.onPreviewKeyEvent { e ->
                if (e.key == Key.DirectionDown && e.type == KeyEventType.KeyDown) { onDown(); true } else false
            }.onGloballyPositioned { row -> onButtonsPlaced(row.boundsInRoot().let { it.copy(left = it.left + edge, right = it.right - edge) }) }
                // More buttons than fit (a panel beside the video takes 42% of the width): they keep
                // their size and the row scrolls to the focused one, rather than squeezing the last ones.
                .horizontalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(horizontal = EDGE),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayPauseButton(playing, onPlayPause, Modifier.remembered(focus, ControlFocus.PLAY_PAUSE))
            for (b in buttons) {
                PlayerButton(b.label, b.onClick, Modifier.remembered(focus, b.key), enabled = b.enabled, mark = b.mark, markWords = b.markWords, icon = b.icon)
            }
            note?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(start = 12.dp))
            }
            plan?.takeIf { it.method != PlayMethod.DIRECT_PLAY }?.let {
                Text(
                    if (it.method == PlayMethod.TRANSCODE) stringResource(R.string.player_controls_transcoding) else stringResource(R.string.player_controls_direct_stream),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.padding(start = 12.dp),
                )
            }
        } }
    }
}

/** How far what's in the controls keeps from the screen's sides. */
private val EDGE = 48.dp

/** A row of titles in the More panel: extras, the season's episodes, the rest of a collection. */
internal class TitleStrip(val label: String, val cards: List<TitleCard>, val start: Int = 0, val onClick: (MediaItem) -> Unit)

/** One title in a [TitleStrip]: [now] marks the one playing. */
internal class TitleCard(val item: MediaItem, val title: String, val subtitle: String?, val imageUrl: String?, val now: Boolean = false)

/**
 * A title in a strip: its picture (blurred when it would spoil, as on every page; a placeholder with
 * its name when there's none), progress and watched mark as the user shows them, name and a line.
 */
@Composable
internal fun TitleCardView(card: TitleCard, onClick: () -> Unit, modifier: Modifier) {
    val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
    val user = card.item.user
    // An episode not seen yet goes by "Episode 5" (core Spoilers), blurred.
    val safe = dev.raven.tv.ui.partners.spoilerSafe(card.item)
    val title = if (safe.spoiler) safe.name else card.title
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(CHAPTER_WIDTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.tv.material3.Surface(
            onClick = onClick,
            modifier = modifier.width(CHAPTER_WIDTH).height(CHAPTER_WIDTH * 9 / 16).onFocusChanged { focused = it.isFocused },
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.small),
            scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border = androidx.tv.material3.ClickableSurfaceDefaults.border(
                border = if (card.now) Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary)) else Border.None,
                focusedBorder = Border(BorderStroke(3.dp, Color.White), inset = (-3).dp),
            ),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant, focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier.matchParentSize().background(Brush.linearGradient(listOf(androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant, androidx.tv.material3.MaterialTheme.colorScheme.surface))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(title, style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.45f), maxLines = 2, modifier = Modifier.padding(8.dp))
                }
                if (card.imageUrl != null) {
                    val blur = dev.raven.tv.ui.partners.spoilerStill(card.item)
                    coil3.compose.AsyncImage(
                        card.imageUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.matchParentSize().then(if (blur) Modifier.blur(dev.raven.core.partners.Spoilers.BLUR_DP.dp) else Modifier),
                    )
                }
                if (card.now) {
                    Text(
                        stringResource(R.string.player_controls_now_badge), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                } else if (user.played && prefs.watchedMarks) {
                    Text(
                        "✓", style = MaterialTheme.typography.labelMedium, color = Color.Black,
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).background(Color.White.copy(alpha = 0.9f), CircleShape).padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
                val runtime = card.item.runtimeMs ?: 0
                if (!card.now && prefs.progressBars && !user.played && user.positionMs > 0 && runtime > 0) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.5f))) {
                        Box(Modifier.fillMaxWidth((user.positionMs.toFloat() / runtime).coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary))
                    }
                }
            }
        }
        Text(title, style = MaterialTheme.typography.labelLarge, color = if (focused) Color.White else Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        card.subtitle?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
    }
}

/** Someone in the cast: photo (or initials), name and the part they play. */
@Composable
internal fun CastCard(person: dev.raven.core.model.Person, imageUrl: String?, onClick: () -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(CAST_WIDTH), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        androidx.tv.material3.Surface(
            onClick = onClick,
            modifier = modifier.width(CAST_WIDTH).height(CAST_WIDTH * 4 / 3).onFocusChanged { focused = it.isFocused },
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.small),
            scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border = androidx.tv.material3.ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), inset = (-3).dp)),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant, focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
                Text(initials(person.name), style = MaterialTheme.typography.headlineSmall, color = Color.White.copy(alpha = 0.45f))
                if (imageUrl != null) {
                    coil3.compose.AsyncImage(imageUrl, person.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
            }
        }
        Text(person.name, style = MaterialTheme.typography.labelLarge, color = if (focused) Color.White else Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        person.role?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
    }
}

internal fun initials(name: String) = name.split(" ").mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("")

private val CAST_WIDTH = 104.dp

@Composable
internal fun ChapterCard(index: Int, chapter: dev.raven.core.model.Chapter, title: String, imageUrl: String?, playing: Boolean, onClick: () -> Unit, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(CHAPTER_WIDTH), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.tv.material3.Surface(
            onClick = onClick,
            modifier = modifier.width(CHAPTER_WIDTH).height(CHAPTER_WIDTH * 9 / 16).onFocusChanged { focused = it.isFocused },
            shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(androidx.tv.material3.MaterialTheme.shapes.small),
            scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
            border = androidx.tv.material3.ClickableSurfaceDefaults.border(
                border = if (playing) Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary)) else Border.None,
                focusedBorder = Border(BorderStroke(3.dp, Color.White), inset = (-3).dp),
            ),
            colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant, focusedContainerColor = androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(Modifier.matchParentSize()) {
                // Under the picture, so it shows when there's none or it doesn't load.
                ChapterPlaceholder(index)
                if (imageUrl != null) {
                    coil3.compose.AsyncImage(imageUrl, null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
                if (playing) {
                    Text(
                        stringResource(R.string.player_controls_now_badge), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        Text(title, style = MaterialTheme.typography.labelLarge, color = if (focused) Color.White else Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(dev.raven.core.model.formatClock(chapter.startMs), style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
    }
}

/** A chapter with no picture: its number on a quiet gradient. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ChapterPlaceholder(index: Int) {
    Box(
        Modifier.matchParentSize().background(Brush.linearGradient(listOf(androidx.tv.material3.MaterialTheme.colorScheme.surfaceVariant, androidx.tv.material3.MaterialTheme.colorScheme.surface))),
        contentAlignment = Alignment.Center,
    ) {
        Text("${index + 1}", style = MaterialTheme.typography.headlineMedium, color = Color.White.copy(alpha = 0.45f))
    }
}

private val CHAPTER_WIDTH = 176.dp

/** How far up overlays sit above the controls. */
internal val CONTROLS_HEIGHT = 220.dp

/** One button in the player's row. */
/** A button under the seek bar; [key] keeps its place for focus when its label changes ("Group chat: On"/"Off"). */
/** A button in the controls; [mark]: a small dot after its words (something new, e.g. the chat), said as [markWords]. */
internal class PlayerAction(
    val label: String,
    val enabled: Boolean = true,
    val key: String = label,
    val mark: Boolean = false,
    val markWords: String? = null,
    /** A mark before the words: the viewing pill's people mark or check. */
    val icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    val onClick: () -> Unit,
)

private fun Modifier.remembered(focus: ControlFocus, key: String) =
    focusRequester(focus.of(key)).onFocusChanged { if (it.isFocused) focus.last = key }
        .onGloballyPositioned { focus.bounds[key] = it.boundsInWindow() }

/**
 * A player button's edge, in the theme's shape: the faint hairline of the dark-glass buttons at rest (Poster
 * board keeps its line), and a ring standing off it in the theme's focused colour. Said for buttons not ready too, so focus is always plain.
 */
@Composable
private fun playerEdge(): androidx.tv.material3.ButtonBorder {
    val mark = dev.raven.showviews.look.cardMark(dev.raven.showviews.look.LocalThemeTokens.current)
    val shape = dev.raven.tv.ui.theme.pillShape()
    val rest = if (mark.restFrameWidth > 0.dp) Border(BorderStroke(2.dp, MaterialTheme.colorScheme.border), shape = shape)
        else Border(BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)), shape = shape)
    val focused = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.9f)), inset = (-4).dp, shape = shape)
    return ButtonDefaults.border(border = rest, focusedBorder = focused, pressedBorder = focused, disabledBorder = rest, focusedDisabledBorder = focused)
}

/** Dark glass at rest, as on the details pages, so the names read over any picture; focused, the theme's own colours (its ink, or its focus colour where it fills). */
@Composable
private fun playerButtonColors() = ButtonDefaults.colors(
    containerColor = LookColours.ButtonGlass,
    contentColor = Color.White,
    focusedContainerColor = MaterialTheme.colorScheme.inverseSurface,
    focusedContentColor = MaterialTheme.colorScheme.inverseOnSurface,
    pressedContainerColor = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.8f),
    pressedContentColor = MaterialTheme.colorScheme.inverseOnSurface,
    disabledContainerColor = LookColours.ButtonGlass,
    disabledContentColor = Color.White.copy(alpha = 0.55f),
)

/** A player button: quiet until focused, then bright in the theme's colours with a ring and a little larger. */
@Composable
internal fun PlayerButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, mark: Boolean = false, markWords: String? = null, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = if (mark && markWords != null) modifier.semantics { stateDescription = markWords } else modifier,
        colors = playerButtonColors(),
        // Not ready yet (still loading) still shows plainly where focus is: outlined and larger.
        scale = ButtonDefaults.scale(focusedScale = 1.12f, focusedDisabledScale = 1.12f),
        border = playerEdge(),
    ) {
        icon?.let { androidx.tv.material3.Icon(it, null, Modifier.padding(end = 8.dp).size(20.dp)) }
        Text(label)
        // Something new: a small dot in the accent colour after the words.
        if (mark) Box(Modifier.padding(start = 8.dp).size(9.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

/** Play/pause as a round button with its symbol, so it reads as the main control. */
@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val spoken = if (playing) stringResource(R.string.player_controls_pause) else stringResource(R.string.player_controls_play)
    Button(
        onClick = onClick,
        modifier = modifier.semantics { contentDescription = spoken },
        shape = ButtonDefaults.shape(dev.raven.tv.ui.theme.pillShape()),
        contentPadding = PaddingValues(12.dp),
        colors = playerButtonColors(),
        scale = ButtonDefaults.scale(focusedScale = 1.15f),
        border = playerEdge(),
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            if (playing) PauseSymbol() else Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(28.dp))
        }
    }
}

/** Two bars, in the button's content colour (the core icon set has no pause). */
@Composable
internal fun PauseSymbol() {
    val color = androidx.tv.material3.LocalContentColor.current
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(2) { Box(Modifier.width(7.dp).height(22.dp).background(color, RoundedCornerShape(2.dp))) }
    }
}

/** The server's pictures along the title ([info]), for choosing where to go on the seek bar. */
internal class SeekPreview(val info: dev.raven.core.model.TrickplayInfo, val authorization: String, val sheetUrl: (Int) -> String)

/** How far one step along the bar goes after [heldMs] with the key down: further the longer it's held, so a whole film is crossed in seconds. */
internal fun seekStep(forward: Boolean, heldMs: Long): Long =
    (if (forward) SEEK_FORWARD_MS else -SEEK_BACK_MS) * (if (heldMs < 1_500) 1 else if (heldMs < 4_000) 2 else 4)

/** The least time between two steps while the key is held. */
private const val HELD_STEP_MS = 90L

/**
 * Focusable progress bar. With the server's pictures ([preview]), Left and Right pick a spot, shown
 * by its picture, while the title plays on: OK plays from it, Back or leaving the bar stays put.
 * Without them, Left and Right skip at once. Focused, it thickens, gets a knob, an outline and a hint.
 */
@Composable
private fun SeekBar(readPosition: () -> Long, readDuration: () -> Long, onSeek: (Long) -> Unit, preview: SeekPreview?, onSeekTo: (Long) -> Unit) {
    val position = readPosition()
    val duration = readDuration()
    var focused by remember { mutableStateOf(false) }
    var widthPx by remember { mutableStateOf(0) }
    // The spot being picked (null: none).
    var picked by remember { mutableStateOf<Long?>(null) }
    val lastStep = remember { longArrayOf(0L) }
    val at = picked ?: position
    val accent = MaterialTheme.colorScheme.primary
    val bright = MaterialTheme.colorScheme.inverseSurface
    val shape = dev.raven.tv.ui.theme.pillShape()
    fun along(ms: Long) = if (duration > 0) (ms.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val barHeight = if (focused) 12.dp else 6.dp
    val positionWords = stringResource(R.string.player_controls_position)
    val positionState = stringResource(R.string.player_controls_position_state, formatTime(at), formatTime(duration))
    Column {
        Box(
            Modifier
                .fillMaxWidth()
                .height(28.dp)
                .onSizeChanged { widthPx = it.width }
                .onFocusChanged { focused = it.isFocused; if (!it.isFocused) picked = null }
                // Spoken as where you are, e.g. "Position: 12:04 of 1:58:30".
                .semantics {
                    contentDescription = positionWords
                    stateDescription = positionState
                }
                .onKeyEvent { event ->
                    val spot = picked
                    // Back lets go of the spot only (both halves of the press, or the release would hide the controls).
                    if (spot != null && (event.key == Key.Back || event.key == Key.Escape)) {
                        if (event.type == KeyEventType.KeyUp) picked = null
                        return@onKeyEvent true
                    }
                    if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val forward = event.key == Key.DirectionRight
                            if (preview == null || duration <= 0) onSeek(if (forward) SEEK_FORWARD_MS else -SEEK_BACK_MS)
                            else {
                                val key = event.nativeKeyEvent
                                if (key.repeatCount == 0 || key.eventTime - lastStep[0] >= HELD_STEP_MS) {
                                    lastStep[0] = key.eventTime
                                    picked = ((spot ?: readPosition()) + seekStep(forward, key.eventTime - key.downTime)).coerceIn(0L, duration)
                                }
                            }
                            true
                        }
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (spot != null) { onSeekTo(spot); picked = null; true } else false
                        else -> false
                    }
                }
                .focusable(),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .background(Color.White.copy(alpha = 0.25f), shape)
                    .then(if (focused) Modifier.border(2.dp, bright.copy(alpha = 0.9f), shape) else Modifier),
            ) {
                Box(Modifier.fillMaxWidth(along(position)).height(barHeight).background(if (focused && picked == null) bright else accent, shape))
            }
            if (focused) {
                val knob = 24.dp
                val x = with(LocalDensity.current) { (widthPx * along(at)).toDp() } - knob / 2
                Box(
                    Modifier.offset(x = x.coerceAtLeast(0.dp)).size(knob)
                        .background(bright, CircleShape)
                        .border(3.dp, accent, CircleShape),
                )
            }
            val spot = picked
            if (spot != null && preview != null) SpotPicture(preview, spot, along(spot), widthPx)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(position), style = MaterialTheme.typography.labelMedium, color = Color.White)
            if (focused) {
                Text(
                    if (picked != null) stringResource(R.string.player_controls_play_from_here)
                    else stringResource(R.string.player_controls_seek_hint, SEEK_BACK_MS / 1000, SEEK_FORWARD_MS / 1000),
                    style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.8f),
                )
            }
            Text("-" + formatTime((duration - position).coerceAtLeast(0)), style = MaterialTheme.typography.labelMedium, color = Color.White)
        }
    }
}

private val SPOT_WIDTH = 240.dp

/** The picture at [spot] with its time, standing above the bar over where it is ([fraction] of [barPx]), kept within the bar's ends. */
@Composable
private fun SpotPicture(preview: SeekPreview, spot: Long, fraction: Float, barPx: Int) {
    val info = preview.info
    val tile = info.tileFor(spot)
    val sheet = tile?.let { rememberSheet(preview.sheetUrl(it.sheet), preview.authorization) }
    val shape = MaterialTheme.shapes.small
    Column(
        // Takes no room of its own in the bar, so nothing moves as it comes and goes.
        Modifier.layout { measurable, _ ->
            val placed = measurable.measure(Constraints())
            layout(0, 0) {
                val x = (barPx * fraction - placed.width / 2f).toInt().coerceIn(0, (barPx - placed.width).coerceAtLeast(0))
                placed.place(x, -placed.height - 18.dp.roundToPx())
            }
        },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tile != null && info.width > 0 && info.height > 0) Canvas(
            Modifier.width(SPOT_WIDTH).height(SPOT_WIDTH * info.height / info.width).clip(shape).background(Color.Black)
                .border(2.dp, MaterialTheme.colorScheme.inverseSurface, shape),
        ) {
            sheet?.let {
                drawImage(
                    it, srcOffset = IntOffset(tile.column * info.width, tile.row * info.height), srcSize = IntSize(info.width, info.height),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                )
            }
        }
        Text(
            formatTime(spot), style = MaterialTheme.typography.titleSmall, color = Color.White,
            modifier = Modifier.background(LookColours.ButtonGlass, shape).padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

/**
 * One sheet of pictures. Large (a hundred pictures), so only the last two are kept, outside the picture
 * cache the pages use, in the smaller colour format; a sheet only passed over while the key is held isn't fetched.
 */
@Composable
private fun rememberSheet(url: String, authorization: String): ImageBitmap? {
    val context = LocalContext.current
    val kept = remember { LinkedHashMap<String, ImageBitmap>() }
    val sheet by produceState(kept[url], url) {
        value = kept[url]
        if (value != null) return@produceState
        kotlinx.coroutines.delay(120)
        val request = coil3.request.ImageRequest.Builder(context).data(url)
            .httpHeaders(coil3.network.NetworkHeaders.Builder().set("Authorization", authorization).build())
            .memoryCachePolicy(coil3.request.CachePolicy.DISABLED)
            .allowHardware(false)
            .bitmapConfig(android.graphics.Bitmap.Config.RGB_565)
            .build()
        val image = (coil3.SingletonImageLoader.get(context).execute(request) as? coil3.request.SuccessResult)?.image ?: return@produceState
        value = image.toBitmap().asImageBitmap().also {
            kept[url] = it
            while (kept.size > 2) kept.remove(kept.keys.first())
        }
    }
    return sheet
}

internal fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
