package dev.raven.tv.ui.rows

import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Switch
import androidx.tv.material3.Text
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowSize
import dev.raven.core.rows.RowStyle
import dev.raven.core.rows.ShowcaseOptions
import androidx.compose.ui.res.stringResource
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.ui.pages.Choice
import dev.raven.tv.ui.pages.ChoiceLine
import dev.raven.tv.R

/**
 * Ignores OK/Enter until it is pressed afresh. A long press opens these dialogs while the button
 * is still held, and its repeats and release would otherwise click the first option.
 */
@Composable
internal fun Modifier.ignoreHeldSelect(): Modifier {
    var armed by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { event ->
        val select = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
        when {
            !select || armed -> false
            event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 -> { armed = true; false }
            else -> true
        }
    }
}

@Composable
private fun DialogPanel(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Column(
        Modifier
            .ignoreHeldSelect()
            .width(460.dp)
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        content()
    }
}

/** Display settings for one row. Changes apply live so the row updates behind the dialog. */
@Composable
fun RowSettingsDialog(
    row: MediaRow,
    display: RowDisplay,
    onChange: (RowDisplay) -> Unit,
    onDismiss: () -> Unit,
    /** Adds "Edit page" (order, hide, rename, own rows). */
    onEditPage: (() -> Unit)? = null,
    /** On the full-screen Home every row is shown the same way: only the detail toggles apply. */
    fullArt: Boolean = false,
) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismiss) {
        DialogPanel(row.title.text()) {
            LazyColumn {
                rowLookItems(row, display, onChange, first, fullArt)
                onEditPage?.let { edit ->
                    item { ListItem(selected = false, onClick = edit, headlineContent = { Text(stringResource(R.string.row_settings_dialog_edit_page)) }) }
                }
            }
        }
    }
    TakeFocus(first)
}

/** Card styles offered on a page laid out as full art: [note] says the layout changes too, and both callbacks change it with the row. */
internal class CardStyles(val note: String, val onTry: (RowDisplay?) -> Unit, val onPick: (RowDisplay) -> Unit)

/**
 * A row's look as list items: style, size, its style's own choices, effects and Reset. The row's
 * long-press dialog and the Customize panel (pages/CustomizePanel) both show these.
 */
internal fun androidx.compose.foundation.lazy.LazyListScope.rowLookItems(
    row: MediaRow,
    display: RowDisplay,
    onChange: (RowDisplay) -> Unit,
    first: FocusRequester? = null,
    fullArt: Boolean = false,
    /** Shows a look on the page without saving it (a choice in focus); null: back as it was. */
    onTry: (RowDisplay?) -> Unit = {},
    /** On full art, which has no cards: the card styles too, each changing the page's layout with it. */
    cardStyles: CardStyles? = null,
) {
    fun <T> tried(change: (T) -> RowDisplay): (T?) -> Unit = { v -> onTry(v?.let(change)) }
    fun showcase(update: ShowcaseOptions.() -> ShowcaseOptions) = onChange(display.copy(showcase = display.showcase.update()))
    val firstMod = first?.let { Modifier.focusRequester(it) } ?: Modifier

                if (fullArt) {
                    if (cardStyles != null) item {
                        val pick = { it: RowStyle -> display.copy(style = it, cards = true) }
                        ChoiceLine(
                            stringResource(R.string.row_settings_dialog_style),
                            RowStyle.choices.map { Choice(it, it.label.text(), "${it.detail.text()} ${cardStyles.note}") }, null, firstMod,
                            shown = stringResource(R.string.row_settings_dialog_one_title), onTry = { cardStyles.onTry(it?.let(pick)) },
                        ) { cardStyles.onPick(pick(it)) }
                    }
                    showcaseItems(display, onChange, if (cardStyles == null) firstMod else Modifier)
                    item { captionChoice(display, onChange, onTry) }
                } else {
                item {
                    ChoiceLine(
                        stringResource(R.string.row_settings_dialog_style), RowStyle.choices.map { Choice(it, it.label.text(), it.detail.text()) }, display.style, firstMod,
                        onTry = tried { display.copy(style = it) },
                    ) { onChange(display.copy(style = it)) }
                }
                item {
                    ChoiceLine(stringResource(R.string.row_settings_dialog_size), RowSize.entries.map { Choice(it, it.label.text()) }, display.size, onTry = tried { display.copy(size = it) }) { onChange(display.copy(size = it)) }
                }
                item { captionChoice(display, onChange, onTry) }
                if (display.style == RowStyle.CRESSIDA) {
                    item {
                        androidx.compose.foundation.layout.Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.row_settings_dialog_ink))
                            // Coming from another line, focus goes to the design in use.
                            val inUse = remember { FocusRequester() }
                            androidx.compose.foundation.layout.FlowRow(
                                modifier = Modifier.focusRestorer(inUse).focusGroup(),
                                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                            ) {
                                dev.raven.tv.ui.library.ShortChoices(
                                    dev.raven.core.rows.CressidaInk.entries, dev.raven.core.rows.CressidaInk.RECOMMENDED, display.ink,
                                    stringResource(R.string.row_settings_dialog_ink_more), inUse, { it.label.text() },
                                ) { onChange(display.copy(ink = it)) }
                            }
                        }
                    }
                    item {
                        // Smart, then Accent, then each swatch in turn.
                        val choices = listOf(dev.raven.core.rows.InkTint.SMART to 0L, dev.raven.core.rows.InkTint.ACCENT to 0L) +
                            dev.raven.core.rows.InkPalette.SWATCHES.map { dev.raven.core.rows.InkTint.CUSTOM to it.second }
                        val smart = stringResource(R.string.row_settings_dialog_ink_smart)
                        val accent = stringResource(R.string.row_settings_dialog_ink_accent)
                        val pick = { (t, c): Pair<dev.raven.core.rows.InkTint, Long> -> display.copy(inkTint = t, inkArgb = if (t == dev.raven.core.rows.InkTint.CUSTOM) c else display.inkArgb) }
                        ChoiceLine(
                            stringResource(R.string.row_settings_dialog_ink_colour),
                            choices.map { c -> Choice(c, when (c.first) {
                                dev.raven.core.rows.InkTint.SMART -> smart
                                dev.raven.core.rows.InkTint.ACCENT -> accent
                                dev.raven.core.rows.InkTint.CUSTOM -> dev.raven.core.rows.InkPalette.SWATCHES.first { it.second == c.second }.first.text()
                            }) },
                            choices.firstOrNull { (t, c) -> t == display.inkTint && (t != dev.raven.core.rows.InkTint.CUSTOM || c == display.inkArgb) },
                            shown = stringResource(R.string.row_settings_dialog_ink_custom).takeIf { display.inkTint == dev.raven.core.rows.InkTint.CUSTOM && dev.raven.core.rows.InkPalette.SWATCHES.none { it.second == display.inkArgb } },
                            onTry = tried(pick),
                        ) { onChange(pick(it)) }
                    }
                }
                if (display.style == RowStyle.WIDE) {
                    item {
                        ChoiceLine(
                            stringResource(R.string.row_settings_dialog_cards),
                            listOf(Choice(true, stringResource(R.string.row_settings_dialog_shown)), Choice(false, stringResource(R.string.row_settings_dialog_hidden))),
                            display.cards, onTry = tried { display.copy(cards = it) },
                        ) { onChange(display.copy(cards = it)) }
                    }
                }
                if (display.cardsHidden) {
                    // One title at a time over the page's background: ◀▶ step through the row.
                    // Its caption: the same choices as a full-art page's.
                    showcaseItems(display, onChange)
                    item { ToggleItem(stringResource(R.string.row_settings_dialog_wrap_round), display.showcase.infiniteScroll) { showcase { copy(infiniteScroll = it) } } }
                    item { ToggleItem(stringResource(R.string.row_settings_dialog_rotate_artwork), display.showcase.rotateArtwork) { showcase { copy(rotateArtwork = it) } } }
                } else {
                    item {
                        val prefs = dev.raven.tv.ui.components.LocalDisplayPrefs.current
                        ToggleItem(stringResource(R.string.row_settings_dialog_show_titles), display.showTitles, detail = dev.raven.core.pages.ShownBy.titles(prefs)?.text()) { onChange(display.copy(showTitles = it)) }
                    }
                    if (display.showTitles) item {
                        ChoiceLine(
                            stringResource(R.string.row_settings_dialog_titles_show),
                            listOf(Choice(false, stringResource(R.string.row_settings_dialog_titles_on_every)), Choice(true, stringResource(R.string.row_settings_dialog_titles_on_focus))),
                            display.titlesOnFocus, onTry = tried { display.copy(titlesOnFocus = it) },
                        ) { onChange(display.copy(titlesOnFocus = it)) }
                    }
                    if (display.style == RowStyle.WIDE) item {
                        ToggleItem(stringResource(R.string.row_settings_dialog_logo_cards), display.logoCards, detail = dev.raven.core.pages.ShownBy.logos(dev.raven.tv.ui.components.LocalDisplayPrefs.current)?.text()) { onChange(display.copy(logoCards = it)) }
                    }
                    if (display.style == RowStyle.POSTER || display.style == RowStyle.WIDE) item {
                        ToggleItem(stringResource(R.string.row_settings_dialog_wrap_round), display.wrapRound) { onChange(display.copy(wrapRound = it)) }
                    }
                    // Rows that can say how to fetch more of themselves.
                    if (row.more != null) item {
                        ToggleItem(stringResource(R.string.row_settings_dialog_load_more), display.loadMore) { onChange(display.copy(loadMore = it)) }
                    }
                }
                }
                // Fun on the cards: what one does when opened, and now and then while browsing.
                item { ChoiceLine(stringResource(R.string.row_settings_dialog_click_effect), dev.raven.core.effects.ClickEffect.entries.map { Choice(it, it.label.text()) }, display.clickEffect, onTry = tried { display.copy(clickEffect = it) }) { onChange(display.copy(clickEffect = it)) } }
                item { ChoiceLine(stringResource(R.string.row_settings_dialog_browsing_effect), dev.raven.core.effects.CardSpark.entries.map { Choice(it, it.label.text()) }, display.cardSpark, onTry = tried { display.copy(cardSpark = it) }) { onChange(display.copy(cardSpark = it)) } }
                if (display.cardSpark != dev.raven.core.effects.CardSpark.NONE) {
                    item { ChoiceLine(stringResource(R.string.row_settings_dialog_how_often), dev.raven.core.effects.SparkRate.entries.map { Choice(it, it.label.text()) }, display.sparkRate, onTry = tried { display.copy(sparkRate = it) }) { onChange(display.copy(sparkRate = it)) } }
                }
                if (display != row.defaultDisplay.normalized()) {
                    item {
                        ListItem(selected = false, onClick = { onChange(row.defaultDisplay.normalized()) }, headlineContent = { Text(stringResource(R.string.row_settings_dialog_reset)) })
                    }
                }
}

/**
 * The row's caption (the title in focus, wherever a caption is drawn: rows one at a time, cards
 * hidden, full art): the page's, or a size of its own. Page's → Normal → Compact → Minimal.
 */
@Composable
private fun captionChoice(display: RowDisplay, onChange: (RowDisplay) -> Unit, onTry: (RowDisplay?) -> Unit) {
    val page = dev.raven.tv.ui.components.LocalDisplayPrefs.current.tvCaptionSize
    // The page's own as a choice of its own: null is "nothing tried".
    val choices = listOf(Choice(PAGE_CAPTION, stringResource(R.string.row_settings_dialog_caption_page_default, page.label.text()))) +
        dev.raven.core.pages.CaptionSize.entries.map { Choice(it.name, it.label.text(), it.detail.text()) }
    fun with(name: String) = display.copy(captionSize = dev.raven.core.pages.CaptionSize.entries.firstOrNull { it.name == name })
    ChoiceLine(stringResource(R.string.row_settings_dialog_caption), choices, display.captionSize?.name ?: PAGE_CAPTION, onTry = { n -> onTry(n?.let(::with)) }) { onChange(with(it)) }
}

private const val PAGE_CAPTION = "page"

/**
 * A caption's choices (rows with cards hidden, full-art pages): logo, details, ratings, overview,
 * each saying when the display profile's What's shown keeps it off.
 */
private fun androidx.compose.foundation.lazy.LazyListScope.showcaseItems(display: RowDisplay, onChange: (RowDisplay) -> Unit, firstMod: Modifier = Modifier) {
    fun showcase(update: ShowcaseOptions.() -> ShowcaseOptions) = onChange(display.copy(showcase = display.showcase.update()))
    val by = dev.raven.core.pages.ShownBy
    item { ToggleItem(stringResource(R.string.row_settings_dialog_show_logo), display.showcase.showLogo, firstMod, by.logos(dev.raven.tv.ui.components.LocalDisplayPrefs.current)?.text()) { showcase { copy(showLogo = it) } } }
    item { ToggleItem(stringResource(R.string.row_settings_dialog_show_details), display.showcase.showDetails) { showcase { copy(showDetails = it) } } }
    item { ToggleItem(stringResource(R.string.row_settings_dialog_show_ratings), display.showcase.showRatings, detail = by.ratings(dev.raven.tv.ui.components.LocalDisplayPrefs.current)?.text()) { showcase { copy(showRatings = it) } } }
    item { ToggleItem(stringResource(R.string.row_settings_dialog_show_overview), display.showcase.showOverview, detail = by.overview(dev.raven.tv.ui.components.LocalDisplayPrefs.current)?.text()) { showcase { copy(showOverview = it) } } }
}

/** A switch line; [detail] says why it has no effect (What's shown keeps that off, or sets it everywhere). */
@Composable
internal fun ToggleItem(label: String, checked: Boolean, modifier: Modifier = Modifier, detail: String? = null, onToggle: (Boolean) -> Unit) {
    ListItem(
        modifier = modifier,
        selected = false,
        onClick = { onToggle(!checked) },
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = checked, onCheckedChange = null) },
    )
}

