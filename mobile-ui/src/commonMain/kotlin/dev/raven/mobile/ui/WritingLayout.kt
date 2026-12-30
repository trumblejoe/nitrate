package dev.raven.mobile.ui

import dev.raven.android.words.text
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import dev.raven.core.playback.SmallPicture
import dev.raven.core.playback.WritingSplit
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.writing_layout_split
import org.jetbrains.compose.resources.stringResource

/** The widest the chat gets as glass over the picture, in dp. */
private const val GLASS_WIDTH = 360f

/** The room left around the small picture and between it and the script. */
internal val PICTURE_GAP = 12.dp

/**
 * The video alone, or with a [pane] sharing the screen. With [small] (writing, unless another split
 * is chosen) the pane has the whole screen and the picture plays on small over the place the pane
 * leaves for it (given to [pane]: a corner column, or a strip along the top). Else the pane is beside
 * the video or below it ([split]; Auto picks whichever leaves the picture bigger). The video is the
 * same one throughout, only moved, so it never stops or flashes.
 *
 * With [over] (the whole chat on phones and tablets) a wide window keeps the picture as it is and
 * the pane lies on its right side as dark glass; [video], what's drawn on the picture (controls,
 * Skip, Up Next), keeps to the left of it, and [onAside] says how far in from the right it reaches
 * (px, 0 without it) for what the picture draws itself. Upright, the pane is below as ever.
 */
@Composable
fun PlayerLayout(
    writing: Boolean,
    split: WritingSplit,
    videoAspect: Float?,
    modifier: Modifier,
    pane: @Composable (SmallPicture?) -> Unit,
    small: Boolean = false,
    over: Boolean = false,
    onAside: (Int) -> Unit = {},
    /** The picture itself, always the whole of its place. */
    picture: @Composable BoxScope.() -> Unit = {},
    video: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val w = maxWidth.value
        val h = maxHeight.value
        val spot = if (writing && small) SmallPicture.of(w, h) else null
        val glass = writing && over && w > h
        val side = writing && spot == null && !glass && split.sideBySide(w, h, videoAspect)
        val sideWidth = WritingSplit.sidePaneWidth(w).dp
        var aside by remember { mutableIntStateOf(0) }
        val told by rememberUpdatedState(onAside)
        LaunchedEffect(glass, aside) { told(if (glass) aside else 0) }
        val whole = constraints.maxWidth
        val stackedHeight = WritingSplit.stackedVideoHeight(w, h, videoAspect).dp
        val edges = WindowInsets.safeDrawing
        if (writing) Surface(
            when {
                spot != null -> Modifier.fillMaxSize()
                glass -> Modifier.zIndex(1f).align(Alignment.CenterEnd)
                    .windowInsetsPadding(edges.only(WindowInsetsSides.End + WindowInsetsSides.Top)).padding(PICTURE_GAP)
                    .onPlaced { aside = whole - it.positionInParent().x.roundToInt() }
                    .width(minOf(w * 0.45f, GLASS_WIDTH).dp).fillMaxHeight()
                side -> Modifier.align(Alignment.CenterEnd).width(sideWidth).fillMaxHeight()
                else -> Modifier.fillMaxSize().padding(top = stackedHeight)
            },
            shape = if (glass) MaterialTheme.shapes.large else RectangleShape,
            color = if (glass) scrim(0.84f) else MaterialTheme.colorScheme.background,
            border = if (glass) BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)) else null,
        ) {
            Box(
                Modifier.windowInsetsPadding(
                    when {
                        glass -> WindowInsets(0)
                        spot != null -> edges.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
                        side -> edges.only(WindowInsetsSides.End + WindowInsetsSides.Top)
                        else -> edges.only(WindowInsetsSides.Horizontal)
                    },
                ),
            ) { pane(spot) }
        }
        Box(
            when {
                spot != null -> Modifier.align(if (spot.beside) Alignment.TopEnd else Alignment.TopStart)
                    .windowInsetsPadding(edges.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(PICTURE_GAP).size(spot.width.dp, spot.height.dp)
                glass -> Modifier.fillMaxSize()
                side -> Modifier.fillMaxSize().padding(end = sideWidth)
                writing -> Modifier.fillMaxWidth().height(stackedHeight).windowInsetsPadding(edges.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                else -> Modifier.fillMaxSize()
            },
        ) {
            picture()
            Box(Modifier.fillMaxSize().padding(end = if (glass) with(LocalDensity.current) { aside.toDp() } else 0.dp), content = video)
        }
    }
}

/** The writing pane's choice of split: a small picture, side by side, or video on top. Saved on this device. */
@Composable
internal fun SplitChooser(current: WritingSplit, onChoose: (WritingSplit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(RavenIcons.SplitView, stringResource(Res.string.writing_layout_split, current.label)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            WritingSplit.entries.forEach { choice ->
                DropdownMenuItem(
                    text = { Text(choice.label.text()) },
                    onClick = { open = false; onChoose(choice) },
                    trailingIcon = if (choice == current) ({ Icon(Icons.Default.Check, null) }) else null,
                )
            }
        }
    }
}
