package dev.raven.tv.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.raven.android.viewmodel.RowsState
import dev.raven.android.words.text
import dev.raven.core.effects.PageBackdrop
import dev.raven.core.effects.PageTheme
import dev.raven.core.look.AppTheme
import dev.raven.core.pages.AccentMode
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.Atmosphere
import dev.raven.core.pages.CaptionCorner
import dev.raven.core.pages.CaptionSize
import dev.raven.core.pages.CardCorners
import dev.raven.core.pages.CardSpacing
import dev.raven.core.pages.CardTitles
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.EpisodePictures
import dev.raven.core.pages.FocusStyle
import dev.raven.core.pages.InformationLevel
import dev.raven.core.pages.LayoutPreset
import dev.raven.core.pages.LetterBarPlace
import dev.raven.core.pages.OwnRowLook
import dev.raven.core.pages.PageArrangement
import dev.raven.core.pages.PageInformation
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageLook
import dev.raven.core.pages.PageLooks
import dev.raven.core.pages.ProgressStyle
import dev.raven.core.pages.RowEntry
import dev.raven.core.pages.RowExtent
import dev.raven.core.pages.RowLooks
import dev.raven.core.pages.RowPlace
import dev.raven.core.pages.StyleChange
import dev.raven.core.pages.StylePart
import dev.raven.core.pages.StyleSetting
import dev.raven.core.pages.Styles
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowPick
import dev.raven.core.settings.SettingsPlace
import dev.raven.core.themes.TitleThemes
import dev.raven.core.words.Words
import dev.raven.tv.R
import dev.raven.tv.ui.rows.rowLookItems
import dev.raven.tv.ui.theme.themeName

// ---- What every question's page is made of ----

/** A line that leads somewhere, its value and what it's for said under the page while it has focus. */
@Composable
internal fun Way(label: String, modifier: Modifier = Modifier, value: String? = null, detail: String? = null, about: String? = null, changed: Boolean = false, onClick: () -> Unit) {
    val note = LocalChoiceNote.current
    ListItem(
        selected = false, onClick = onClick,
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { if (value != null) ChangedValue(value, changed) else Text("›", color = dev.raven.tv.ui.theme.accentText()) },
        modifier = modifier.saysChanged(changed).onFocusChanged { if (it.isFocused) note?.value = about?.let { a -> ChoiceNote(label, a) } },
    )
}

/** A switch, its state in words for a screen reader. */
@Composable
internal fun Switched(label: String, on: Boolean, modifier: Modifier = Modifier, detail: String? = null, flip: () -> Unit) {
    val says = stringResource(if (on) R.string.pages_on else R.string.pages_off)
    ListItem(
        selected = false, onClick = flip,
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = { dev.raven.tv.ui.theme.ThemedSwitch(checked = on, onCheckedChange = null) },
        modifier = modifier.semantics { stateDescription = says },
    )
}

/** "Fine-tune", with what's under it; Back from there comes back to it. */
@Composable
internal fun FineTune(scope: CustomizeScope, question: CustomizeQuestion, first: FocusRequester, detail: Int) =
    Way(stringResource(R.string.customize_fine_tune), if (scope.nav.from == CustomizeNav.FINE) Modifier.focusRequester(first) else Modifier, detail = stringResource(detail)) { scope.nav.open(question, fine = true) }

/** The choice in use takes focus on arriving, unless a line under it was come back to. */
internal fun CustomizeScope.start(first: FocusRequester): FocusRequester? = first.takeIf { nav.from == null }

// ---- The questions ----

/** The rows as they are, for Rows: the one the panel was opened with, its entry on the page, and the rows with a look of their own. */
internal class RowsNow(val row: MediaRow?, val display: RowDisplay?, val entry: RowEntry?, val looks: List<OwnRowLook>, val all: List<MediaRow>, val saved: Map<String, RowDisplay>)

@Composable
internal fun rememberRowsNow(scope: CustomizeScope): RowsNow {
    val vm = scope.vm
    // The look a row starts from changes when one is used on every row, so it's read from the rows as they are.
    val none = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyMap<String, RowDisplay>()) }
    val saved by (vm?.saved ?: none).collectAsState()
    val loading = remember { kotlinx.coroutines.flow.MutableStateFlow<RowsState>(RowsState.Loading) }
    val now by (vm?.state ?: loading).collectAsState()
    val noEntries = remember { kotlinx.coroutines.flow.MutableStateFlow(emptyList<RowEntry>()) }
    val entries by (vm?.entries ?: noEntries).collectAsState()
    val all = dev.raven.core.pages.Steady.rows(PageLooks.forPage(scope.prefs, scope.owner), (now as? RowsState.Loaded)?.rows.orEmpty())
    val row = scope.request.row?.let { r -> all.firstOrNull { it.key == r.key } ?: r }
    return RowsNow(row, row?.let { (saved[it.key] ?: it.defaultDisplay).normalized() }, row?.let { r -> entries.firstOrNull { it.rowKey == r.key } }, rememberRowLooks(scope.container), all, saved)
}

/**
 * From widest to narrowest: the style, on its own, with what's changed since; each part of the look for every page,
 * saying what it's set to, with a dot where that isn't the style's; then the parts this page can have to itself. Then
 * the rest of Display.
 */
internal fun LazyListScope.questions(scope: CustomizeScope, rows: RowsNow, first: FocusRequester) = item(key = "questions") {
    val prefs = scope.prefs
    val nav = scope.nav
    val saved = rememberSavedLayouts(scope.container)
    val style = prefs.style
    val every = PageLooks.defaults(prefs, scope.owner)
    val libraryViews = rememberLibraryViews(scope.container)
    val changes = Styles.state(prefs, tv = true, libraryViews, rows.looks.map { it.key }).changes
    var reviewing by remember { mutableStateOf(false) }
    @Composable
    fun place(q: CustomizeQuestion, page: Boolean = false) = if ((nav.from ?: CustomizeQuestion.STYLE.name) == CustomizePlace(q, page = page).line) Modifier.focusRequester(first) else Modifier
    Column {
        // On a ground of its own: it sets everything under it.
        Column(Modifier.background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f), RoundedCornerShape(12.dp)).padding(6.dp)) {
            Way(
                stringResource(CustomizeQuestion.STYLE.label), place(CustomizeQuestion.STYLE), value = styleCalled(style, custom = changes.isNotEmpty()),
                detail = stringResource(if (style != null && style.theme == null) R.string.customize_style_sets_layouts else R.string.customize_style_sets), about = stringResource(CustomizeQuestion.STYLE.about),
            ) { nav.open(CustomizeQuestion.STYLE) }
            if (style != null && changes.isNotEmpty()) Way(
                pluralStringResource(R.plurals.customize_changes, changes.size, changes.size, styleName(style)),
                about = stringResource(R.string.customize_changes_about),
            ) { reviewing = true }
        }
        Heading(stringResource(if (scope.onTitle) R.string.customize_parts else R.string.customize_every_page))
        (scope.questions - CustomizeQuestion.STYLE).forEach { q ->
            val value = if (scope.onTitle && !q.shared) titleValue(prefs, q) else when (q) {
                CustomizeQuestion.STYLE -> null
                CustomizeQuestion.COLORS -> stringResource(themeName(prefs.appTheme))
                CustomizeQuestion.LAYOUT -> pageLayoutName(saved, style, every)
                CustomizeQuestion.ROWS -> rowsLook(prefs)
                CustomizeQuestion.INFORMATION -> informationCalled(prefs)
                CustomizeQuestion.ATMOSPHERE -> Atmosphere.called(prefs, PageKeys.EVERY).text()
            }
            val changed = when {
                q == CustomizeQuestion.COLORS -> changes.any { it is StyleChange.Setting && it.setting.part == StylePart.COLORS }
                scope.onTitle -> q == CustomizeQuestion.LAYOUT && titleLayoutChanged(prefs)
                q == CustomizeQuestion.LAYOUT -> style != null && every.shape != styleLook(style).shape
                q == CustomizeQuestion.ROWS -> style != null && (prefs.rowLook != null || every.cards != styleLook(style).cards)
                else -> false
            }
            Way(stringResource(q.label), place(q), value = value, about = stringResource(if (scope.onTitle && !q.shared) titleAbout(q) else q.about), changed = changed) { nav.open(q) }
        }
        if (!scope.onTitle) PageOnly(scope, rows, saved) { place(it, page = true) }
        if (!scope.onTitle) Way(
            stringResource(R.string.guide), (if (nav.from == CustomizeNav.GUIDE) Modifier.focusRequester(first) else Modifier).padding(top = 10.dp),
            detail = stringResource(R.string.guide_detail), about = stringResource(R.string.guide_about),
        ) { nav.guide = LookGuide() }
        val openSettings = LocalOpenSettings.current
        // The pages this one leads to look their own way: the same questions, asked on one of them.
        if (openSettings != null && !scope.onTitle) Way(stringResource(R.string.customize_titles), Modifier.padding(top = 10.dp), about = stringResource(R.string.customize_titles_about)) { scope.onClose(); openSettings(SettingsPlace.CUSTOMIZE_TITLES) }
        if (openSettings != null) Way(stringResource(R.string.customize_more_settings), detail = stringResource(R.string.customize_more_settings_detail)) { scope.onClose(); openSettings(SettingsPlace.DISPLAY) }
    }
    if (reviewing) StyleChangesPanel(prefs, libraryViews, rows.looks, scope.container, { scope.container.changePrefs(it) }) { reviewing = false }
}

/** What this page can have to itself, each saying so: the same as every page, or what it has instead. */
@Composable
private fun PageOnly(scope: CustomizeScope, rows: RowsNow, saved: List<dev.raven.core.pages.SavedLayout>, place: @Composable (CustomizeQuestion) -> Modifier) {
    val prefs = scope.prefs
    val nav = scope.nav
    val style = prefs.style
    val same = stringResource(R.string.customize_same_as_every)
    val ownLayout = PageLooks.hasOwn(prefs, scope.owner)
    val look = PageLooks.resolved(prefs, scope.owner)
    Heading(stringResource(R.string.customize_page_only, scope.name))
    // A list with a view of its own says that: it's never every page's.
    Way(
        stringResource(R.string.customize_layout), place(CustomizeQuestion.LAYOUT),
        value = scope.view?.takeIf { it.rows != true }?.view?.label?.text() ?: if (ownLayout) pageLayoutName(saved, style, look) else same,
        about = stringResource(R.string.customize_layout_about), changed = ownLayout && style != null && look.shape != styleLook(style).shape,
    ) { nav.open(CustomizeQuestion.LAYOUT, page = true) }
    if (rows.all.isNotEmpty() || scope.arranges) {
        val own = rows.looks.count { it.page == scope.owner }
        val ownCards = PageLooks.hasOwnCards(prefs, scope.owner)
        Way(
            stringResource(R.string.customize_rows), place(CustomizeQuestion.ROWS),
            value = when {
                scope.fullArt -> stringResource(R.string.customize_rows_no_cards)
                own > 0 -> pluralStringResource(R.plurals.customize_rows_own_count, own, own)
                ownCards -> stringResource(R.string.customize_panel_your_own)
                else -> same
            },
            about = stringResource(R.string.customize_rows_about), changed = (own > 0 || ownCards) && style != null,
        ) { nav.thisRow = false; nav.open(CustomizeQuestion.ROWS, page = true) }
    }
    Way(
        stringResource(R.string.customize_information), place(CustomizeQuestion.INFORMATION),
        value = if (PageInformation.hasOwn(prefs, scope.owner)) PageInformation.level(prefs, scope.owner)?.label?.text() ?: stringResource(R.string.customize_panel_your_own) else same,
        about = stringResource(R.string.customize_information_about),
    ) { nav.open(CustomizeQuestion.INFORMATION, page = true) }
    Way(
        stringResource(R.string.customize_atmosphere), place(CustomizeQuestion.ATMOSPHERE),
        value = if (Atmosphere.hasOwn(prefs, scope.owner)) Atmosphere.called(prefs, scope.owner).text() else same,
        about = stringResource(R.string.customize_atmosphere_about),
    ) { nav.open(CustomizeQuestion.ATMOSPHERE, page = true) }
}

/** The style by name, "Steady (Custom)" once anything it sets is something else, or "Your own". */
@Composable
internal fun styleCalled(style: AppStyle?, custom: Boolean = false): String = when {
    style == null -> stringResource(R.string.style_your_own)
    custom -> stringResource(R.string.style_custom, styleName(style))
    else -> styleName(style)
}

/** The level of information by name, or "Your own". */
@Composable
internal fun informationCalled(prefs: DisplayPrefs): String = InformationLevel.matching(prefs)?.label?.text() ?: stringResource(R.string.customize_panel_your_own)

/** What the rows look like, in a word or two. */
@Composable
internal fun rowsLook(prefs: DisplayPrefs): String {
    val look = prefs.rowLook
    return when {
        RowLooks.noCardsAnywhere(prefs) -> stringResource(R.string.customize_rows_no_cards)
        look == null -> stringResource(R.string.customize_rows_as_they_come)
        else -> RowPick.matching(look)?.label?.text() ?: look.normalized().styleLabel.text()
    }
}

/** The page layout a style comes with. */
internal fun styleLook(style: AppStyle): PageLook = PageLooks.defaults(style.settings, PageKeys.HOME)

/** [look] by name: the user's or a built-in one's, the style's own, or "Your own". */
@Composable
internal fun pageLayoutName(saved: List<dev.raven.core.pages.SavedLayout>, style: AppStyle?, look: PageLook): String =
    if (style != null && look.shape == styleLook(style).shape && LayoutPreset.matching(look) == null && dev.raven.core.pages.SavedLayouts.matching(saved, look) == null) stringResource(R.string.customize_styles_own, styleName(style)) else layoutName(saved, look)

// ---- Style ----

/** The styles: moving through them tries each on the page beside, whole; OK asks first, saying what it would replace. */
internal fun LazyListScope.styleQuestion(scope: CustomizeScope, rows: RowsNow, first: FocusRequester) = item(key = "style") {
    val prefs = scope.prefs
    val current = prefs.style
    val libraryViews = rememberLibraryViews(scope.container)
    val own = rows.looks.map { it.key }
    val changes = Styles.state(prefs, tv = true, libraryViews, own).changes
    var asking by remember { mutableStateOf<AppStyle?>(null) }
    val mine = if (current == null) listOf(Choice<AppStyle?>(null, stringResource(R.string.style_your_own), stringResource(R.string.customize_style_own_detail))) else emptyList()
    Column {
        ChoiceList(
            mine + AppStyle.entries.map { Choice<AppStyle?>(it, styleCalled(it, custom = it == current && changes.isNotEmpty()), it.detail.text()) }, current, scope.start(first),
            few = listOf<AppStyle?>(null) + AppStyle.RECOMMENDED, more = stringResource(R.string.customize_more_styles), asks = true,
            // The one in use is the page as it is, changes and all.
            onTry = { s -> scope.tryOut(s?.takeIf { it != current }?.let { { p: DisplayPrefs -> Styles.whole(p, it) } }) },
        ) { s -> if (s != null && (s != current || changes.isNotEmpty())) asking = s }
    }
    asking?.let { style ->
        if (style == current) BackToStyle(scope.container, style, changes) { asking = null }
        else {
            val replaced = Styles.replaces(prefs, style, tv = true, libraryViews, own)
            UseStyle(scope.container, prefs, style, replaced, onUse = { scope.container.backToStyle(style, replaced); scope.preview?.keep() }) { asking = null }
        }
    }
}

// ---- Colors ----

/** The theme, called Colors here (its lettering and corners come with it), then the accent and true black. */
internal fun LazyListScope.colorsQuestion(scope: CustomizeScope, first: FocusRequester) = item(key = "colors") {
    val prefs = scope.prefs
    val style = prefs.style
    Column {
        ChoiceList(
            AppTheme.entries.map { Choice(it, stringResource(themeName(it))) }, prefs.appTheme, first,
            onTry = { t -> scope.tryOut(t?.let { { p: DisplayPrefs -> p.copy(appTheme = it) } }) },
        ) { t -> scope.save { it.copy(appTheme = t) } }
        Spacer(Modifier.height(10.dp))
        ChoiceLine(
            stringResource(R.string.pages_accent), AccentMode.entries.map { Choice(it, it.label.text()) }, prefs.accent,
            changed = style != null && style.sets(StyleSetting.ACCENT) && prefs.accent != style.settings.accent,
            onTry = { a -> scope.tryOut(a?.let { { p: DisplayPrefs -> p.copy(accent = it) } }) },
        ) { a -> scope.save { it.copy(accent = a) } }
        Switched(stringResource(R.string.pages_true_black), prefs.trueBlack, detail = stringResource(R.string.pages_true_black_detail)) { scope.save { it.copy(trueBlack = !it.trueBlack) } }
    }
}

// ---- Layout ----

/** How every page is laid out, or this one; a list with a view of its own (a library's All, Genres…) asks for that first. */
internal fun LazyListScope.layoutQuestion(scope: CustomizeScope, first: FocusRequester) {
    val view = scope.view.takeIf { !scope.everyPage }
    if (view != null) {
        viewItems(view, if (scope.nav.from == null) first else FocusRequester())
        if (view.wholeLibrary) item(key = "every-library") {
            // One line that turns into the other once pressed, so focus is never left on nothing.
            val everywhere = scope.prefs.libraryView == view.view
            Way(
                stringResource(if (everywhere) R.string.customize_view_everywhere_now else R.string.customize_view_everywhere), Modifier.padding(top = 8.dp),
                detail = stringResource(R.string.customize_view_everywhere_detail),
            ) { scope.container.changePrefs { it.copy(libraryView = view.view) } }
        }
        item(key = "rows-heading") { Heading(stringResource(R.string.customize_layout_rows)) }
    }
    item(key = "layout") { PageLayouts(scope, first, start = view == null) }
}

/** A page's layout chosen; [look] null: the same as every page's. */
private data class LayoutPick(val look: PageLook?)

/** [set] kept where this place in the panel reaches: for every page that has no layout of its own, or for this page alone. */
private fun CustomizeScope.withLayout(prefs: DisplayPrefs, set: PageLook): DisplayPrefs =
    if (everyPage) PageLooks.chooseForEvery(prefs, set) else PageLooks.choose(prefs, owner, set, everyPage = false)

/** The layout this place in the panel is about. */
private val CustomizeScope.layoutHere: PageLook get() = if (everyPage) PageLooks.defaults(prefs, owner) else PageLooks.resolved(prefs, owner)

@Composable
private fun PageLayouts(scope: CustomizeScope, first: FocusRequester, start: Boolean) {
    val prefs = scope.prefs
    val owner = scope.owner
    val every = scope.everyPage
    val own = PageLooks.hasOwn(prefs, owner)
    val look = scope.layoutHere
    val saved = rememberSavedLayouts(scope.container)
    var asking by remember { mutableStateOf<String?>(null) }
    val style = prefs.style
    val styles = style?.let { styleLook(it).shape }
    // The layout in use as it's listed: a saved one is the whole of it, cards included, the rest the page's shape alone.
    val now = dev.raven.core.pages.SavedLayouts.matching(saved, look)?.look ?: look.shape
    val named = listOfNotNull(
        // The style's own first, where it isn't one of those below; then this page's, once fine-tuned.
        styles?.takeIf { LayoutPreset.matching(it) == null }?.let { Choice(it, stringResource(R.string.customize_styles_own, styleName(style)), stringResource(R.string.customize_styles_own_detail)) },
        now.takeIf { (every || own) && it != styles && LayoutPreset.matching(it) == null && saved.none { s -> s.look == it } }?.let { Choice(it, stringResource(R.string.customize_panel_your_own), stringResource(R.string.customize_layout_own_detail)) },
    ) + LayoutPreset.entries.map { Choice(it.look, it.label.text(), it.detail.text()) }
    val yours = stringResource(R.string.layout_picker_yours)
    val mine = saved.filter { s -> named.none { it.value == s.look } }.distinctBy { it.look }.mapIndexed { i, l -> Choice(l.look, l.name, group = yours.takeIf { i == 0 }) }
    val same = if (every) emptyList() else listOf(Choice(LayoutPick(null), stringResource(R.string.customize_same_as_every), stringResource(R.string.customize_same_as_every_layout, pageLayoutName(saved, style, PageLooks.defaults(prefs, owner)))))
    fun picked(p: DisplayPrefs, pick: LayoutPick) = if (pick.look == null) PageLooks.reset(p, owner) else scope.withLayout(p, pick.look)
    Column {
        ChoiceList(
            same + (named + mine).map { Choice(LayoutPick(it.value), it.name, it.detail, it.group) }, LayoutPick(now.takeIf { every || own }), if (start) scope.start(first) else null,
            onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> picked(p, it) } }) },
        ) { l -> scope.save { picked(it, l) } }
        Way(stringResource(R.string.layout_save_more), Modifier.padding(top = 8.dp), detail = dev.raven.core.pages.SavedLayouts.matching(saved, look)?.let { stringResource(R.string.layout_saved_as, it.name) }) { asking = "save" }
        if (saved.isNotEmpty()) Way(stringResource(R.string.layout_manage_more)) { asking = "manage" }
        // A page's own layout can become every page's, which asks first.
        if (!every && own) Way(stringResource(R.string.customize_panel_save_default_more)) { asking = "every" }
        FineTune(scope, CustomizeQuestion.LAYOUT, first, if (every) R.string.customize_layout_fine else R.string.customize_layout_fine_page)
    }
    when (asking) {
        "manage" -> ManageLayouts(scope.container, saved) { asking = null }
        "save" -> SaveLayoutDialog(scope.container, look, saved) { asking = null }
        "every" -> ConfirmChange(
            stringResource(R.string.customize_panel_save_default_title),
            listOf(stringResource(R.string.customize_panel_save_default_body)) + defaultLayoutLines(scope.container, prefs, except = owner),
            action = stringResource(R.string.customize_panel_save_default),
            onConfirm = { scope.container.changePrefs { PageLooks.saveAsDefault(it, owner) } },
            onDismiss = { asking = null },
        )
    }
}

/** Each part of a layout on its own, how cards are drawn aside (Rows' Fine-tune: [cardParts]); for every page, then what they all have beside their rows. */
internal fun LazyListScope.layoutFine(scope: CustomizeScope, first: FocusRequester) = item(key = "layout-fine") {
    val prefs = scope.prefs
    val look = scope.layoutHere
    val styles = prefs.style?.let { styleLook(it) }
    val arrangement = look.arrangement ?: PageArrangement.ROWS
    Column {
        @Composable
        fun <T> part(label: Int, choices: List<Choice<T>>, read: (PageLook) -> T?, modifier: Modifier = Modifier, set: (T) -> PageLook) = ChoiceLine(
            stringResource(label), choices, read(look), modifier, changed = styles != null && read(look) != read(styles),
            onTry = { v -> scope.tryOut(v?.let { { p: DisplayPrefs -> scope.withLayout(p, set(it)) } }) },
        ) { v -> scope.save { scope.withLayout(it, set(v)) } }
        // Stacked rows keep their summary at the top left: no corner to choose there.
        val stacked = arrangement == PageArrangement.STACKED
        if (!stacked) part(R.string.customize_panel_caption_corner, CaptionCorner.entries.map { Choice(it, it.label.text()) }, { it.captionCorner }, Modifier.focusRequester(first)) { PageLook(captionCorner = it) }
        part(R.string.customize_panel_caption_size, CaptionSize.entries.map { Choice(it, it.label.text(), it.detail.text()) }, { it.captionSize }, if (stacked) Modifier.focusRequester(first) else Modifier) { PageLook(captionSize = it) }
        if (arrangement.oneAtATime) {
            part(R.string.customize_panel_row_position, RowPlace.entries.map { Choice(it, it.label.text()) }, { it.rowPlace }) { PageLook(rowPlace = it) }
            part(R.string.customize_panel_row_length, RowExtent.entries.map { Choice(it, it.label.text()) }, { it.rowExtent }) { PageLook(rowExtent = it) }
        }
        if (arrangement == PageArrangement.FULL_ART) {
            part(R.string.customize_panel_up_down, listOf(Choice(false, stringResource(R.string.customize_panel_between_rows)), Choice(true, stringResource(R.string.customize_panel_along_row))), { it.upDownAlong }) { PageLook(upDownAlong = it) }
        }
        // The rest is one setting for them all.
        if (!scope.everyPage) return@Column
        Spacer(Modifier.height(10.dp))
        Switched(stringResource(R.string.pages_row_marker), prefs.tvRowMarker, detail = "3 / 9") { scope.save { it.copy(tvRowMarker = !it.tvRowMarker) } }
        Switched(stringResource(R.string.pages_clock), prefs.tvClock) { scope.save { it.copy(tvClock = !it.tvClock) } }
        Switched(stringResource(R.string.pages_caption_box), prefs.tvCaptionBox) { scope.save { it.copy(tvCaptionBox = !it.tvCaptionBox) } }
        ChoiceLine(
            stringResource(R.string.pages_letter_bar), LetterBarPlace.entries.map { Choice(it, it.label.text()) }, prefs.tvLetterBar,
            onTry = { b -> scope.tryOut(b?.let { { p: DisplayPrefs -> p.copy(tvLetterBar = it) } }) },
        ) { b -> scope.save { it.copy(tvLetterBar = b) } }
        // A library's full list, where the section has no layout of its own.
        ChoiceLine(
            stringResource(R.string.pages_grid_details),
            listOf(
                Choice(false, stringResource(R.string.customize_panel_layout_posters), stringResource(R.string.customize_panel_grid_details_off)),
                Choice(true, stringResource(R.string.customize_panel_layout_details), stringResource(R.string.customize_panel_grid_details_on)),
            ),
            prefs.tvGridDetails,
            onTry = { d -> scope.tryOut(d?.let { { p: DisplayPrefs -> p.copy(tvGridDetails = it) } }) },
        ) { d -> scope.save { it.copy(tvGridDetails = d) } }
    }
}

// ---- Rows ----

/** Whether a row's look is chosen for one row, this page's, or every page's. */
internal enum class RowsReach { ROW, PAGE, EVERY }

internal fun CustomizeScope.reach(rows: RowsNow): RowsReach = when {
    // A page whose rows aren't known (a list) has none to change alone.
    everyPage || rows.all.isEmpty() -> RowsReach.EVERY
    nav.thisRow && rows.row != null && vm != null -> RowsReach.ROW
    else -> RowsReach.PAGE
}

private data class RowsChoice(val pick: RowPick?, val asItIs: Boolean = false)

/** The look given to one row, this page's rows or every row, tried on the page and saved. */
private class RowsPicker(private val scope: CustomizeScope, private val rows: RowsNow, private val reach: RowsReach, private val ask: (RowDisplay) -> Unit) {
    private val vm = scope.vm

    /** Shows [look] (from how a row is now) where it reaches; null: back as it was. */
    fun tryOut(look: ((RowDisplay) -> RowDisplay)?) {
        if (look == null) { vm?.tryEveryRow(null); vm?.tryRowsAsTheyCome(false); scope.tryOut(null); return }
        val sample = look(base())
        when (reach) {
            RowsReach.ROW -> rows.row?.let { vm?.tryLook(it, sample) }
            RowsReach.PAGE -> vm?.tryEveryRow { look(now(it)) }
            RowsReach.EVERY -> vm?.tryEveryRow { sample }
        }
        if (reach == RowsReach.EVERY) scope.tryOut { RowLooks.useOnEveryRow(it, sample) }
    }

    fun save(look: (RowDisplay) -> RowDisplay) {
        val sample = look(base())
        when (reach) {
            RowsReach.ROW -> { rows.row?.let { vm?.save(it, sample) }; scope.preview?.keep() }
            RowsReach.PAGE -> { vm?.saveEveryRow { look(now(it)) }; scope.preview?.keep() }
            // Rows with a look of their own lose it: asked first.
            RowsReach.EVERY -> if (rows.looks.isNotEmpty()) ask(sample) else useOnEvery(sample)
        }
    }

    fun useOnEvery(display: RowDisplay) {
        scope.container.useOnEveryRow(display)
        scope.preview?.keep()
        vm?.settleTried()
    }

    /** The row as it is, for one; what every row has now, else how the row last used is. */
    fun base(): RowDisplay = when (reach) {
        RowsReach.ROW -> rows.display ?: RowDisplay()
        RowsReach.PAGE -> rows.row?.let(::now) ?: rows.all.firstOrNull()?.let(::now) ?: RowDisplay()
        RowsReach.EVERY -> scope.prefs.rowLook?.normalized() ?: rows.row?.defaultDisplay?.normalized() ?: RowDisplay()
    }

    fun now(row: MediaRow): RowDisplay = (rows.saved[row.key] ?: row.defaultDisplay).normalized()
}

/** Asks before every row, on every page, takes one look, where rows with their own would lose it. */
@Composable
private fun AskEveryRow(scope: CustomizeScope, rows: RowsNow, display: RowDisplay, except: String?, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val others = rows.looks.count { it.key != except }
    ConfirmChange(
        stringResource(R.string.customize_panel_every_row_title),
        buildList {
            add(stringResource(R.string.customize_panel_every_row_body, display.styleLabel.text(), display.size.label.text()))
            if (others > 0) add(pluralStringResource(R.plurals.customize_panel_every_row_others, others, others))
        },
        action = stringResource(R.string.customize_panel_every_row),
        onConfirm = onConfirm, onDismiss = onDismiss,
    )
}

/** Whether there are no cards for a look to change, where [reach] goes. */
internal fun CustomizeScope.noCards(reach: RowsReach): Boolean = if (reach == RowsReach.EVERY) RowLooks.noCardsAnywhere(prefs) else fullArt

/** Rows where the layout has no cards: that it's so, and the way to one that has them. */
@Composable
private fun NoCards(scope: CustomizeScope, first: FocusRequester) = Column {
    Text(
        stringResource(if (scope.everyPage) R.string.customize_no_cards_every else R.string.customize_no_cards_page, LayoutPreset.ONE_TITLE.label.text()),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
    Way(stringResource(R.string.customize_choose_with_cards), scope.start(first)?.let { Modifier.focusRequester(it) } ?: Modifier, about = stringResource(R.string.customize_layout_about)) { scope.nav.open(CustomizeQuestion.LAYOUT) }
}

/** How cards are drawn, on every page or this one: the focus style, the corners and the gap between them. */
@Composable
private fun CardParts(scope: CustomizeScope, noCards: Boolean) = Column {
    Heading(stringResource(R.string.customize_cards))
    if (noCards) {
        Text(stringResource(R.string.customize_no_cards), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
        return@Column
    }
    val look = scope.layoutHere
    val styles = scope.prefs.style?.let { styleLook(it) }
    @Composable
    fun <T> part(label: Int, choices: List<Choice<T>>, read: (PageLook) -> T?, set: (T) -> PageLook) = ChoiceLine(
        stringResource(label), choices, read(look), changed = styles != null && read(look) != read(styles),
        onTry = { v -> scope.tryOut(v?.let { { p: DisplayPrefs -> scope.withLayout(p, set(it)) } }) },
    ) { v -> scope.save { scope.withLayout(it, set(v)) } }
    part(R.string.customize_panel_focus_style, FocusStyle.entries.map { Choice(it, it.label.text(), it.note.text()) }, { it.focusStyle }) { PageLook(focusStyle = it) }
    part(R.string.customize_panel_card_corners, CardCorners.entries.map { Choice(it, it.label.text()) }, { it.cardCorners }) { PageLook(cardCorners = it) }
    part(R.string.customize_panel_card_spacing, CardSpacing.entries.map { Choice(it, it.label.text()) }, { it.cardSpacing }) { PageLook(cardSpacing = it) }
}

internal fun LazyListScope.rowsQuestion(scope: CustomizeScope, rows: RowsNow, first: FocusRequester) = item(key = "rows") {
    // A list has no rows whose look could be its own: only its sections to arrange.
    if (!scope.everyPage && rows.all.isEmpty()) {
        Column { OnThePage(scope, first) }
        return@item
    }
    val nav = scope.nav
    val vm = scope.vm
    val reach = scope.reach(rows)
    var asking by remember { mutableStateOf<RowDisplay?>(null) }
    val picker = RowsPicker(scope, rows, reach) { asking = it }
    // The looks in use where it reaches: one for them all, or none.
    val looks = when (reach) {
        RowsReach.ROW -> listOfNotNull(rows.display)
        RowsReach.PAGE -> rows.all.map { picker.now(it) }
        RowsReach.EVERY -> listOfNotNull(scope.prefs.rowLook?.normalized())
    }
    val plain = when (reach) {
        RowsReach.ROW -> rows.row != null && rows.row.key !in rows.saved && rows.entry?.let { RowLooks.isOwn(it) } != true
        RowsReach.PAGE -> rows.looks.none { it.page == scope.owner }
        RowsReach.EVERY -> scope.prefs.rowLook == null
    }
    val picks = looks.map { RowPick.matching(it) }.distinct()
    val ownCards = reach == RowsReach.PAGE && PageLooks.hasOwnCards(scope.prefs, scope.owner)
    // One title at a time is a layout; for one row among others it's still a look.
    val offered = if (reach == RowsReach.ROW) RowPick.entries else RowPick.entries - RowPick.ONE_TITLE
    val current = when {
        plain && !ownCards -> RowsChoice(null)
        !plain && picks.size == 1 && picks[0] in offered -> RowsChoice(picks[0])
        else -> RowsChoice(null, asItIs = true)
    }
    val asItIs = if (!current.asItIs) emptyList() else listOf(Choice(
        current, picks.singleOrNull()?.label?.text() ?: if (plain) stringResource(R.string.customize_panel_your_own) else if (looks.map { it.styleLabel }.distinct().size == 1) looks[0].styleLabel.text() else stringResource(R.string.customize_rows_mixed), stringResource(R.string.customize_rows_own_detail),
    ))
    val come = Choice(
        RowsChoice(null), stringResource(if (reach == RowsReach.EVERY) R.string.customize_rows_as_they_come else R.string.customize_same_as_every),
        stringResource(if (reach == RowsReach.EVERY) R.string.customize_rows_as_they_come_detail else R.string.customize_rows_as_every_detail),
    )
    Column {
        if (!scope.everyPage && rows.row != null && vm != null) Row(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !nav.thisRow, onClick = { nav.from = null; nav.thisRow = false }) { Text(stringResource(R.string.customize_every_row)) }
            FilterChip(selected = nav.thisRow, onClick = { nav.from = null; nav.thisRow = true }) { Text(rows.row.title.text(), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
        }
        if (scope.noCards(reach)) NoCards(scope, first) else ChoiceList(
            asItIs + come + offered.map { p -> Choice(RowsChoice(p), p.label.text(), p.detail.text()) },
            current, scope.start(first),
            onTry = { c ->
                when {
                    c == null || c == current -> picker.tryOut(null)
                    c.pick != null -> picker.tryOut { c.pick.apply(it) }
                    reach == RowsReach.EVERY -> { picker.tryOut(null); vm?.tryRowsAsTheyCome(true) }
                    reach == RowsReach.PAGE -> { picker.tryOut(null); vm?.tryEveryRow { it.defaultDisplay.normalized() } }
                    else -> { picker.tryOut(null); rows.row?.let { vm?.tryLook(it, it.defaultDisplay.normalized()) } }
                }
            },
        ) { c ->
            when {
                c == current -> {}
                c.pick != null -> picker.save { c.pick.apply(it) }
                reach == RowsReach.EVERY -> { scope.save { it.copy(rowLook = null) }; vm?.settleTried() }
                else -> {
                    scope.container.clearRowLooks(if (reach == RowsReach.ROW) setOfNotNull(rows.row?.key) else rows.looks.filter { it.page == scope.owner }.map { it.key }.toSet())
                    if (ownCards) scope.save { PageLooks.resetCards(it, scope.owner) }
                    vm?.settleTried()
                }
            }
        }
        // The row itself: where it sits, its name, and hiding it.
        val entry = rows.entry
        if (reach == RowsReach.ROW && entry != null && vm != null) {
            var renaming by remember { mutableStateOf(false) }
            Heading(stringResource(R.string.customize_this_row))
            Way(stringResource(R.string.customize_panel_move_up)) { vm.move(entry.id, -1) }
            Way(stringResource(R.string.customize_panel_move_down)) { vm.move(entry.id, 1) }
            Way(stringResource(R.string.customize_panel_rename), value = vm.titleOf(entry).text()) { renaming = true }
            Way(stringResource(R.string.customize_panel_hide_row)) { vm.setHidden(entry.id, true); scope.onClose() }
            if (renaming) NameDialog(stringResource(R.string.customize_panel_rename_row), vm.titleOf(entry).text(), onDismiss = { renaming = false }) { vm.rename(entry.id, it); renaming = false }
        }
        if (!scope.everyPage) OnThePage(scope)
        FineTune(scope, CustomizeQuestion.ROWS, first, R.string.customize_rows_fine)
    }
    asking?.let { d ->
        AskEveryRow(scope, rows, d, except = null, onConfirm = { picker.useOnEvery(d) }, onDismiss = { asking = null; if (scope.preview?.kept != true) picker.tryOut(null) })
    }
}

/** What's on the page: its rows in order, hidden and added (Edit rows), and its sections. */
@Composable
private fun OnThePage(scope: CustomizeScope, first: FocusRequester? = null) {
    val owner = scope.owner
    val libraryId = owner.removePrefix("library/").takeIf { owner.startsWith("library/") }
    if (!scope.arranges) return
    val vm = scope.vm.takeIf { owner != PageKeys.MORE_FROM }
    val start = if (first != null) Modifier.focusRequester(first) else Modifier
    var open by remember { mutableStateOf<String?>(null) }
    val sectionHost = dev.raven.tv.ui.home.LocalSectionHost.current
    val section = sectionHost?.let { h -> h.sections.firstOrNull { it.id == h.current }?.label?.text() }
    Heading(stringResource(R.string.customize_on_the_page))
    if (vm != null) Way(stringResource(R.string.customize_panel_edit_rows), start, detail = stringResource(R.string.customize_edit_rows_detail)) { open = "rows" }
    if (scope.hasSections) Way(stringResource(R.string.customize_panel_sections), if (vm == null) start else Modifier, detail = stringResource(R.string.customize_sections_detail)) { open = "sections" }
    when (open) {
        "rows" -> vm?.let { dev.raven.tv.ui.rows.PageEditor(section ?: scope.name, it, scope.container.server, libraryId = libraryId, onDone = { open = null }) }
        // A fixed-size dialog, not TvDialog: the sections page is a lazy list, and TvDialog's scrolling column would
        // give it endless height, which Compose refuses (a crash).
        "sections" -> Dialog(onDismissRequest = { open = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Box(Modifier.size(width = 900.dp, height = 600.dp).background(MaterialTheme.colorScheme.surface, MaterialTheme.shapes.medium)) {
                if (libraryId == null) HomeSetupScreen(scope.container) else LibraryTabsScreen(scope.container, libraryId)
            }
        }
    }
}

/** Everything a row's look has: the row's own choices, or the same for every row. */
internal fun LazyListScope.rowsFine(scope: CustomizeScope, rows: RowsNow, first: FocusRequester) {
    val reach = scope.reach(rows)
    // A question asked from any of the lines, in one place that stays while the lines change.
    val asking = scope.nav.asking
    val picker = RowsPicker(scope, rows, reach) { asking.value = it }
    val row = rows.row ?: rows.all.firstOrNull() ?: MediaRow("", Words.plain(""), emptyList(), RowDisplay())
    val display = picker.base()
    item(key = "ask") {
        val d = asking.value
        if (d != null) AskEveryRow(scope, rows, d, except = null, onConfirm = { picker.useOnEvery(d) }, onDismiss = { asking.value = null; if (scope.preview?.kept != true) picker.tryOut(null) })
    }
    val fullArt = scope.noCards(reach)
    rowLookItems(
        // Only one row goes back to how it comes from here: for every row that's a choice of its own.
        if (reach == RowsReach.ROW) row else row.copy(defaultDisplay = display), display, onChange = { d -> picker.save { d } }, first, fullArt = fullArt,
        onTry = { d -> picker.tryOut(d?.let { { _: RowDisplay -> it } }) },
    )
    // This look reaching every row. Not from full art: it shows no row's cards.
    if (reach == RowsReach.ROW && !fullArt) item(key = "every-row") { EveryRow(scope, rows, row, display) }
    // One row's cards are drawn as the rest of its page's.
    if (reach != RowsReach.ROW) item(key = "cards") { CardParts(scope, fullArt) }
    if (reach == RowsReach.EVERY) item(key = "rows-everywhere") {
        val prefs = scope.prefs
        Column {
            ChoiceLine(
                stringResource(R.string.pages_card_titles), CardTitles.entries.map { Choice(it, it.label.text()) }, prefs.cardTitles,
                changed = prefs.style?.let { it.settings.cardTitles != prefs.cardTitles } == true,
                onTry = { t -> scope.tryOut(t?.let { { p: DisplayPrefs -> p.copy(cardTitles = it) } }) },
            ) { t -> scope.save { it.copy(cardTitles = t) } }
            ChoiceLine(stringResource(R.string.pages_row_titles), dev.raven.core.rows.RowTitles.CHOICES.map { Choice(it, "$it", stringResource(R.string.pages_row_titles_detail)) }, dev.raven.core.rows.RowTitles.of(prefs.rowTitles)) { n -> scope.save { it.copy(rowTitles = n) } }
            Switched(stringResource(R.string.pages_in_progress_labels), prefs.inProgressLabels, detail = stringResource(R.string.pages_in_progress_labels_detail)) { scope.save { it.copy(inProgressLabels = !it.inProgressLabels) } }
        }
    }
}

/**
 * "Use on every row…", asking first, or that every row has this look already; and, while one look is used on every
 * row, going back to each row's own.
 */
@Composable
private fun EveryRow(scope: CustomizeScope, rows: RowsNow, row: MediaRow, display: RowDisplay) {
    var asking by remember { mutableStateOf(false) }
    val everywhere = scope.prefs.rowLook?.normalized() == display && rows.looks.isEmpty()
    val own = { scope.container.changePrefs { it.copy(rowLook = null) } }
    Column {
        // One line that turns into the other as it's pressed, so focus is never left on nothing.
        ListItem(
            selected = false, onClick = { if (everywhere) own() else asking = true },
            headlineContent = { Text(stringResource(if (everywhere) R.string.customize_panel_rows_own else R.string.customize_panel_every_row_more)) },
            supportingContent = if (everywhere) ({ Text(stringResource(R.string.customize_panel_every_row_now)) }) else null,
        )
        if (scope.prefs.rowLook != null && !everywhere) ListItem(selected = false, onClick = own, headlineContent = { Text(stringResource(R.string.customize_panel_rows_own)) })
    }
    if (asking) AskEveryRow(scope, rows, display, except = row.key, onConfirm = { scope.container.useOnEveryRow(display) }, onDismiss = { asking = false })
}

// ---- Information ----

/** How much is written: a [level], the user's own mix (null), or for one page the [same] as every page. */
private data class InformationPick(val level: InformationLevel?, val same: Boolean = false)

/** [change] kept where this place in the panel reaches: for every page that has no information of its own, or for this page alone. */
private fun CustomizeScope.withInformation(prefs: DisplayPrefs, change: (DisplayPrefs) -> DisplayPrefs): DisplayPrefs =
    if (everyPage) PageInformation.changeEvery(prefs, change) else PageInformation.change(prefs, owner, change)

internal fun LazyListScope.informationQuestion(scope: CustomizeScope, first: FocusRequester) = item(key = "information") {
    val prefs = scope.prefs
    val every = scope.everyPage
    val same = InformationPick(null, same = true)
    val current = when {
        every -> InformationPick(InformationLevel.matching(prefs))
        !PageInformation.hasOwn(prefs, scope.owner) -> same
        else -> InformationPick(PageInformation.level(prefs, scope.owner))
    }
    val likeEvery = if (every) emptyList() else listOf(Choice(same, stringResource(R.string.customize_same_as_every), stringResource(R.string.customize_same_as_every_information, informationCalled(prefs))))
    val own = if (current == InformationPick(null)) listOf(Choice(current, stringResource(R.string.customize_panel_your_own), stringResource(R.string.customize_information_own_detail))) else emptyList()
    fun picked(p: DisplayPrefs, pick: InformationPick): DisplayPrefs =
        if (pick.same) PageInformation.likeEveryPage(p, scope.owner) else pick.level?.let { l -> scope.withInformation(p, l::apply) } ?: p
    Column {
        ChoiceList(
            likeEvery + own + InformationLevel.entries.map { Choice(InformationPick(it), it.label.text(), it.detail.text()) }, current, scope.start(first),
            onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> picked(p, it) } }) },
        ) { l -> scope.save { picked(it, l) } }
        FineTune(scope, CustomizeQuestion.INFORMATION, first, R.string.customize_information_fine)
    }
}

internal fun LazyListScope.informationFine(scope: CustomizeScope, first: FocusRequester) = item(key = "information-fine") {
    val prefs = if (scope.everyPage) scope.prefs else PageInformation.forPage(scope.prefs, scope.owner)
    Column {
        shownToggles(titlePages = scope.everyPage).forEachIndexed { i, (label, get, set) ->
            Switched(label, get(prefs), if (i == 0) Modifier.focusRequester(first) else Modifier) { scope.save { scope.withInformation(it) { p -> set(p, !get(p)) } } }
        }
        ChoiceLine(
            stringResource(R.string.pages_progress), ProgressStyle.entries.map { Choice(it, it.label.text()) }, prefs.progress,
            changed = prefs.style?.let { it.settings.progress != prefs.progress } == true,
            onTry = { s -> scope.tryOut(s?.let { { p: DisplayPrefs -> scope.withInformation(p) { i -> i.withProgress(it) } } }) },
        ) { s -> scope.save { scope.withInformation(it) { p -> p.withProgress(s) } } }
        ChoiceLine(
            stringResource(R.string.pages_episode_pictures), EpisodePictures.entries.map { Choice(it, it.label.text(), stringResource(R.string.pages_episode_pictures_detail)) }, prefs.episodePictures,
            onTry = { e -> scope.tryOut(e?.let { { p: DisplayPrefs -> scope.withInformation(p) { i -> i.copy(episodePictures = it) } } }) },
        ) { e -> scope.save { scope.withInformation(it) { p -> p.copy(episodePictures = e) } } }
    }
}

// ---- Atmosphere ----

/** A choice for the page; null: the same as every page. */
private data class Own<T : Any>(val value: T?)

/**
 * One part of the atmosphere: a line saying what it's set to, opening into its choices. On one page the first is
 * "Same as every page"; [own] is what the page has instead, or, on every page, what's in use.
 */
@Composable
private fun <T : Any> AtmosphereLine(
    scope: CustomizeScope, label: String, choices: List<Choice<T>>, own: T?, modifier: Modifier = Modifier,
    few: List<T>? = null, more: String = "", change: (DisplayPrefs, T?) -> DisplayPrefs,
) {
    val same = if (scope.everyPage) emptyList()
    else listOf(Choice(Own<T>(null), stringResource(R.string.customize_same_as_every), stringResource(R.string.customize_as_every_page_detail)))
    ChoiceLine(
        label, same + choices.map { Choice(Own<T>(it.value), it.name, it.detail, it.group) }, Own(own), modifier,
        few = few?.let { listOf(Own<T>(null)) + it.map { v -> Own<T>(v) } }, more = more,
        onTry = { c -> scope.tryOut(c?.let { { p: DisplayPrefs -> change(p, it.value) } }) },
    ) { c -> scope.save { change(it, c.value) } }
}

internal fun LazyListScope.atmosphereQuestion(scope: CustomizeScope, first: FocusRequester) = item(key = "atmosphere") {
    val prefs = scope.prefs
    val every = scope.everyPage
    val owner = if (every) PageKeys.EVERY else scope.owner
    val groups = mapOf(
        PageBackdrop.ARTWORK to stringResource(R.string.customize_background_title),
        PageBackdrop.MIDNIGHT to stringResource(R.string.customize_background_gradients),
        PageBackdrop.CHARCOAL to stringResource(R.string.customize_background_flat),
    )
    Column {
        AtmosphereLine(
            scope, stringResource(R.string.page_setup_background), PageBackdrop.entries.map { Choice(it, it.label.text(), it.detail.text(), groups[it]) },
            prefs.pageBackdrops[owner] ?: PageBackdrop.AUTOMATIC.takeIf { every }, scope.start(first)?.let { Modifier.focusRequester(it) } ?: Modifier,
        ) { p, b -> Atmosphere.withBackdrop(p, owner, b, every) }
        AtmosphereLine(
            scope, stringResource(R.string.customize_page_theme), PageTheme.entries.map { Choice(it, it.label.text(), it.detail.text()) },
            // With effects off no scene shows, whichever was chosen.
            if (every) Atmosphere.theme(prefs, owner).takeIf { prefs.effects.on } ?: PageTheme.NONE else prefs.pageThemes[owner],
            few = PageTheme.RECOMMENDED, more = stringResource(R.string.customize_more_themes),
        ) { p, t -> Atmosphere.withTheme(p, owner, t, every) }
        val art = stringResource(R.string.customize_title_themes)
        val artDetail = stringResource(R.string.customize_title_themes_detail)
        if (every) Switched(art, TitleThemes.on(prefs, owner), detail = artDetail) {
            scope.save { Atmosphere.withTitleThemes(it, owner, !TitleThemes.on(it, owner), everyPage = true) }
        } else AtmosphereLine(
            scope, art, listOf(Choice(true, stringResource(R.string.pages_on), artDetail), Choice(false, stringResource(R.string.pages_off))), prefs.titleThemes[owner],
        ) { p, on -> Atmosphere.withTitleThemes(p, owner, on, every) }
        if (every) {
            Switched(stringResource(R.string.customize_holiday_effects), Atmosphere.holidays(prefs), detail = stringResource(R.string.customize_holiday_effects_detail)) {
                scope.save { Atmosphere.withHolidays(it, !Atmosphere.holidays(it)) }
            }
            EffectsWay(scope)
        }
    }
}

/** The rest of the effects, in Settings: which holidays, how strong, and reduced motion. */
@Composable
internal fun EffectsWay(scope: CustomizeScope) {
    val openSettings = LocalOpenSettings.current ?: return
    Way(stringResource(R.string.customize_atmosphere_settings), detail = stringResource(R.string.customize_atmosphere_fine)) { scope.onClose(); openSettings(SettingsPlace.DISPLAY_EFFECTS) }
}
