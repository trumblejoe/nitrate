package dev.nitrate.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.pages.AppStyle
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.pages.StyleChange
import dev.nitrate.core.pages.StyleSuggestion
import dev.nitrate.core.pages.Styles
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.style_back_to
import dev.nitrate.mobile.ui.res.style_change_line
import dev.nitrate.mobile.ui.res.style_changes_heading
import dev.nitrate.mobile.ui.res.style_detail
import dev.nitrate.mobile.ui.res.style_easy_detail
import dev.nitrate.mobile.ui.res.style_easy_not_now
import dev.nitrate.mobile.ui.res.style_easy_title
import dev.nitrate.mobile.ui.res.style_easy_use
import dev.nitrate.mobile.ui.res.style_in_use
import dev.nitrate.mobile.ui.res.style_pick_heading
import dev.nitrate.mobile.ui.res.style_pick_hint
import dev.nitrate.mobile.ui.res.style_title
import dev.nitrate.mobile.ui.res.style_undo
import dev.nitrate.mobile.ui.res.style_with_changes
import dev.nitrate.mobile.ui.res.style_your_own
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** A style's name: its own, else its theme's. */
@Composable
internal fun styleName(style: AppStyle): String = style.label?.text() ?: stringResource(themeName(style.theme ?: dev.nitrate.core.look.AppTheme.GLASS))

/**
 * Display's Style line (`docs/features/styles.md`): the style and how many changes since (only those this
 * app has: the TV's own layouts aren't counted here), or Your own; a tap opens the styles in a sheet. What's
 * changed is listed under it, each with Undo, then Back to the style.
 */
internal fun LazyListScope.styleSettings(prefs: DisplayPrefs, update: ((DisplayPrefs) -> DisplayPrefs) -> Unit) {
    val state = Styles.state(prefs, tv = false)
    item(key = "style") {
        var choosing by remember { mutableStateOf(false) }
        val now = state.style?.let { s ->
            val name = styleName(s)
            if (state.changes.isEmpty()) name else pluralStringResource(Res.plurals.style_with_changes, state.changes.size, name, state.changes.size)
        } ?: stringResource(Res.string.style_your_own)
        ListItem(
            modifier = Modifier.clickable { choosing = true },
            headlineContent = { Text(stringResource(Res.string.style_title)) },
            supportingContent = { Text(stringResource(Res.string.style_detail)) },
            trailingContent = { Text(now, color = MaterialTheme.colorScheme.primary) },
        )
        if (choosing) StyleSheet(prefs.style, prefs.appTheme, onPick = { s -> update { Styles.pick(it, s) }; choosing = false }, onDismiss = { choosing = false })
    }
    val style = state.style ?: return
    if (state.changes.isEmpty()) return
    item(key = "style-changes") {
        Text(
            stringResource(Res.string.style_changes_heading, styleName(style)),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, top = 4.dp),
        )
    }
    state.changes.filterIsInstance<StyleChange.Setting>().forEach { change ->
        item(key = "style-change-" + change.setting.name) {
            val value = change.setting.value(prefs)?.text() ?: stringResource(themeName(prefs.appTheme))
            ListItem(
                modifier = Modifier.padding(start = 12.dp),
                headlineContent = { Text(stringResource(Res.string.style_change_line, change.setting.label.text(), value)) },
                trailingContent = { TextButton(onClick = { update { Styles.undo(it, change) } }) { Text(stringResource(Res.string.style_undo)) } },
            )
        }
    }
    item(key = "style-back") {
        ListItem(
            modifier = Modifier.padding(start = 12.dp).clickable { update { Styles.reset(it) } },
            headlineContent = { Text(stringResource(Res.string.style_back_to, styleName(style))) },
        )
    }
}

/** The styles, each its preview (a small Home and film page in it), name and what it's like; a tap uses it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun StyleSheet(current: AppStyle?, theme: dev.nitrate.core.look.AppTheme, onPick: (AppStyle) -> Unit, onDismiss: () -> Unit) {
    NitrateSheet(onDismiss) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(stringResource(Res.string.style_pick_heading), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(Res.string.style_pick_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AppStyle.entries.forEach { s ->
                StyleCard(s, inUse = s == current, theme) { onPick(s) }
            }
        }
    }
}

/** A style as its preview, name and what it's like; a tap uses it. */
@Composable
internal fun StyleCard(style: AppStyle, inUse: Boolean, theme: dev.nitrate.core.look.AppTheme, onPick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onPick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        dev.nitrate.showviews.look.StylePreview(style, Modifier.fillMaxWidth(), gap = 8.dp, own = theme)
        Text(
            if (inUse) "${styleName(style)} · ${stringResource(Res.string.style_in_use)}" else styleName(style),
            style = MaterialTheme.typography.titleMedium,
        )
        Text(style.detail.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Easy mode just turned on: suggests its style, once ([StyleSuggestion]); it never switches by itself. */
@Composable
internal fun EasyStyleSuggestion(onAnswer: (take: Boolean) -> Unit) {
    val easy = AppStyle.EASY
    NitrateDialog(
        onDismissRequest = { onAnswer(false) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(Res.string.style_easy_use, styleName(easy))) } },
        dismissButton = { TextButton(onClick = { onAnswer(false) }) { Text(stringResource(Res.string.style_easy_not_now)) } },
        title = { Text(stringResource(Res.string.style_easy_title, styleName(easy))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(Res.string.style_easy_detail, styleName(easy)))
                dev.nitrate.showviews.look.StylePreview(easy, Modifier.fillMaxWidth(), gap = 8.dp)
            }
        },
    )
}

/** Whether turning Easy mode to [on] should suggest its style ([StyleSuggestion.due]). */
internal fun easyStyleDue(prefs: DisplayPrefs, on: Boolean): Boolean = StyleSuggestion.due(prefs, prefs.withEasyMode(on))
