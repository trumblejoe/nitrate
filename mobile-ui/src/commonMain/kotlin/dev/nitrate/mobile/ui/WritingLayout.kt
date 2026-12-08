package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.WritingSplit
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.writing_layout_split
import org.jetbrains.compose.resources.stringResource

/**
 * The video alone, or with the writing [pane] beside it or below it, as the user chose in the
 * pane ([split]; Auto picks whichever leaves the picture bigger for this window and video). The
 * video keeps playing either way.
 */
@Composable
fun PlayerLayout(
    writing: Boolean,
    split: WritingSplit,
    videoAspect: Float?,
    modifier: Modifier,
    pane: @Composable () -> Unit,
    video: @Composable BoxScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        val w = maxWidth.value
        val h = maxHeight.value
        when {
            !writing -> Box(Modifier.fillMaxSize(), content = video)
            split.sideBySide(w, h, videoAspect) -> Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight(), content = video)
                Surface(Modifier.width(WritingSplit.sidePaneWidth(w).dp).fillMaxHeight(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.End + WindowInsetsSides.Top))) { pane() }
                }
            }
            else -> Column(Modifier.fillMaxSize()) {
                Box(
                    Modifier.fillMaxWidth().height(WritingSplit.stackedVideoHeight(w, h, videoAspect).dp)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                    content = video,
                )
                Surface(Modifier.weight(1f).fillMaxWidth(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) { pane() }
                }
            }
        }
    }
}

/** The writing pane's choice of split: Auto, side by side, or video on top. Saved on this device. */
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
