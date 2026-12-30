package dev.raven.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.raven.android.words.text
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.StyleSuggestion
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.style_easy_detail
import dev.raven.mobile.ui.res.style_easy_not_now
import dev.raven.mobile.ui.res.style_easy_title
import dev.raven.mobile.ui.res.style_easy_use
import org.jetbrains.compose.resources.stringResource

/** A style's name: its own, else its theme's. */
@Composable
internal fun styleName(style: AppStyle): String = style.label?.text() ?: stringResource(themeName(style.theme ?: dev.raven.core.look.AppTheme.GLASS))

/** Easy mode just turned on: suggests its style, once ([StyleSuggestion]); it never switches by itself. */
@Composable
internal fun EasyStyleSuggestion(onAnswer: (take: Boolean) -> Unit) {
    val easy = AppStyle.EASY
    RavenDialog(
        onDismissRequest = { onAnswer(false) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(Res.string.style_easy_use, styleName(easy))) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(Res.string.style_easy_not_now)) } },
        title = { Text(stringResource(Res.string.style_easy_title, styleName(easy))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.style_easy_detail, styleName(easy)))
                dev.raven.showviews.look.StylePreview(easy, Modifier.fillMaxWidth(), gap = 8.dp)
            }
        },
    )
}

/** Whether turning Easy mode to [on] should suggest its style ([StyleSuggestion.due]). */
internal fun easyStyleDue(prefs: DisplayPrefs, on: Boolean): Boolean = StyleSuggestion.due(prefs, prefs.withEasyMode(on))
