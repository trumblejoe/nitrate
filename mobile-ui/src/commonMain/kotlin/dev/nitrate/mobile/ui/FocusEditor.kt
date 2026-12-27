package dev.nitrate.mobile.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.stringResource

/**
 * The script alone (focus view): centred at a comfortable width, with the line being written
 * kept in the middle of the screen as the writing moves on, today's progress towards the goal as
 * a thin line along the bottom, and a quiet way out (Escape or F11 too).
 */
@Composable
fun FocusEditor(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    transformation: VisualTransformation,
    textStyle: TextStyle,
    cursor: Color,
    keys: Modifier,
    goal: Int,
    progress: Float,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    onLayout: (TextLayoutResult) -> Unit = {},
) {
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val half = maxHeight / 2
        // The line being written stays in the middle: the text is padded by half the screen above and below.
        LaunchedEffect(value.selection, value.text, layout) {
            val l = layout ?: return@LaunchedEffect
            val shown = transformation.filter(androidx.compose.ui.text.AnnotatedString(value.text)).offsetMapping.originalToTransformed(value.selection.start)
            val rect = runCatching { l.getCursorRect(shown.coerceIn(0, l.layoutInput.text.length)) }.getOrNull() ?: return@LaunchedEffect
            // The text starts half a screen down, so scrolling by the line's own place puts it in the middle.
            val target = rect.center.y.toInt()
            scroll.animateScrollTo(target.coerceIn(0, scroll.maxValue))
        }
        Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                visualTransformation = transformation,
                textStyle = textStyle,
                cursorBrush = SolidColor(cursor),
                onTextLayout = { layout = it; onLayout(it) },
                modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = half).then(keys),
            )
        }
        IconButton(onClick = onLeave, modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).alpha(0.55f)) {
            Icon(Icons.Default.Close, stringResource(Res.string.writing_screen_leave_focus))
        }
        if (goal > 0) {
            val description = stringResource(Res.string.focus_goal_progress, (progress.coerceIn(0f, 1f) * 100).toInt())
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().semantics { contentDescription = description }) {
                LinearProgressIndicator(
                    progress = { progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                    trackColor = Color.Transparent,
                )
            }
        }
    }
}
