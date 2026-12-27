package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.SmallPicture
import dev.nitrate.core.playback.WritingSplit
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.writing_layout_split
import org.jetbrains.compose.resources.stringResource

/** The room left around the small picture and between it and the script. */
internal val PICTURE_GAP = 12.dp

/**
 * The video alone, or with a [pane] sharing the screen. With [small] (writing, unless another split
 * is chosen) the pane has the whole screen and the picture plays on small over the place the pane
 * leaves for it (given to [pane]: a corner column, or a strip along the top). Else the pane is beside
 * the video or below it ([split]; Auto picks whichever leaves the picture bigger). The video is the
 * same one throughout, only moved, so it never stops or flashes.
 */
@Composable
fun PlayerLayout(
    writing: Boolean,
    split: WritingSplit,
    videoAspect: Float?,
    modifier: Modifier,
    pane: @Composable (SmallPicture?) -> Unit,
    small: Boolean = false,
    video: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val w = maxWidth.value
        val h = maxHeight.value
        val spot = if (writing && small) SmallPicture.of(w, h) else null
        val side = writing && spot == null && split.sideBySide(w, h, videoAspect)
        val sideWidth = WritingSplit.sidePaneWidth(w).dp
        val stackedHeight = WritingSplit.stackedVideoHeight(w, h, videoAspect).dp
        val edges = WindowInsets.safeDrawing
        if (writing) Surface(
            when {
                spot != null -> Modifier.fillMaxSize()
                side -> Modifier.align(Alignment.CenterEnd).width(sideWidth).fillMaxHeight()
                else -> Modifier.fillMaxSize().padding(top = stackedHeight)
            },
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(
                Modifier.windowInsetsPadding(
                    when {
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
                side -> Modifier.fillMaxSize().padding(end = sideWidth)
                writing -> Modifier.fillMaxWidth().height(stackedHeight).windowInsetsPadding(edges.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                else -> Modifier.fillMaxSize()
            },
            content = video,
        )
    }
}

/** The writing pane's choice of split: a small picture, side by side, or video on top. Saved on this device. */
@Composable
internal fun SplitChooser(current: WritingSplit, onChoose: (WritingSplit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(NitrateIcons.SplitView, stringResource(Res.string.writing_layout_split, current.label)) }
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
