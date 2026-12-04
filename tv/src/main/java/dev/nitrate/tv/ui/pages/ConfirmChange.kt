package dev.nitrate.tv.ui.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.core.pages.PageKeys
import dev.nitrate.android.AppContainer

/**
 * Asks before a change that reaches past what's in front of you (every page's layout, a page's own
 * layout removed): [title], what it does in [lines], then [action] and Cancel. Cancel takes focus, so
 * a stray OK changes nothing.
 */
@Composable
internal fun ConfirmChange(title: String, lines: List<String>, action: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val cancel = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 560) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(cancel)) { Text("Cancel") }
            Button(onClick = { onConfirm(); onDismiss() }) { Text(action) }
        }
    }
    // The dialog's window comes up a frame or two later: asked until it's there.
    LaunchedEffect(Unit) { repeat(12) { kotlinx.coroutines.android.awaitFrame(); if (runCatching { cancel.requestFocus() }.getOrDefault(false)) return@LaunchedEffect; kotlinx.coroutines.delay(30) } }
}

/** What an "every page" change takes away, in words: the pages that lose their own layout, and Library pages' arrangement. */
@Composable
internal fun everyPageLossLines(container: AppContainer, losses: Pair<List<String>, Boolean>): List<String> {
    val libraries = dev.nitrate.tv.ui.home.rememberLibraries(container)
    val pages = rememberCustomPages(container)
    fun name(key: String): String = when {
        key == PageKeys.HOME -> "Home"
        key == PageKeys.MORE_FROM -> "More from… pages"
        key.startsWith("library/") -> libraries.firstOrNull { PageKeys.library(it.id) == key }?.name ?: "A library"
        key.startsWith("custom/") -> pages.firstOrNull { PageKeys.custom(it.id) == key }?.title ?: "One of your pages"
        else -> key
    }
    val (own, library) = losses
    return buildList {
        if (own.isNotEmpty()) add("These pages lose their own layout: " + own.map(::name).sorted().joinToString(", ") + ".")
        if (library) add("Library pages stop having an arrangement of their own.")
    }
}
