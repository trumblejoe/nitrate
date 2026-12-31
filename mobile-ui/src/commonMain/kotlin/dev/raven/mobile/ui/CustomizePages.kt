package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.raven.android.viewmodel.RowsState
import dev.raven.android.words.string
import dev.raven.android.words.text
import dev.raven.core.details.DetailsLook
import dev.raven.core.details.DetailsPageKind
import dev.raven.core.details.DetailsPart
import dev.raven.core.details.DetailsPreset
import dev.raven.core.details.DetailsTitleStyle
import dev.raven.core.details.DetailsTop
import dev.raven.core.details.DetailsTouch
import dev.raven.core.details.ResumeStyle
import dev.raven.core.pages.AppStyle
import dev.raven.core.pages.Atmosphere
import dev.raven.core.pages.BrowseView
import dev.raven.core.pages.DetailsLayout
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.PageComposer
import dev.raven.core.pages.PhoneGuide
import dev.raven.core.pages.PhoneQuestion
import dev.raven.core.pages.PageLayout
import dev.raven.core.pages.RowEntry
import dev.raven.core.pages.SeasonLayout
import dev.raven.core.pages.ShowLayout
import dev.raven.core.pages.InformationLevel
import dev.raven.core.pages.MobileHome
import dev.raven.core.pages.OwnRowLook
import dev.raven.core.pages.PageChanges
import dev.raven.core.pages.PageInformation
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.PageLooks
import dev.raven.core.pages.RowLooks
import dev.raven.core.pages.StyleChange
import dev.raven.core.pages.Styles
import dev.raven.core.rows.MediaRow
import dev.raven.core.rows.RowDisplay
import dev.raven.core.rows.RowPick
import dev.raven.core.themes.TitleThemes
import dev.raven.mobile.ui.res.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/** What each page's lines need: Customize itself, the page it's open on, the settings as they are and the looks of its own rows and libraries. */
private class Scope(
    val state: CustomizeState, val request: CustomizeRequest, val actions: AppActions, val prefs: DisplayPrefs,
    val libraryViews: Map<String, Set<BrowseView>>, val rowLooks: List<OwnRowLook>,
) {
    /** What's changed since the style, as this app has it. */
    val changes = Styles.state(prefs, tv = false, libraryViews, rowLooks.map { it.key }).changes

    fun save(name: String, detail: String? = null, change: (DisplayPrefs) -> DisplayPrefs) = state.choose(name, detail) { user -> updatePrefs(user, change) }

    /** The same for something switched on or off. */
    fun switch(name: String, change: (DisplayPrefs) -> DisplayPrefs) = state.choose(name, picked = false) { user -> updatePrefs(user, change) }
}

/** The Customize sheet: a heading with Back and Done, then the page of it that's showing. */
@Composable
internal fun CustomizePages(state: CustomizeState, request: CustomizeRequest, actions: AppActions, covers: Boolean, top: Dp) {
    val store = actions.container.displaySettings
    val user = actions.server.userId
    val none = remember { kotlinx.coroutines.flow.flowOf(emptyMap<String, Set<BrowseView>>()) }
    val noLooks = remember { kotlinx.coroutines.flow.flowOf(emptyList<OwnRowLook>()) }
    val libraryViews by remember(user) { user?.let(store::libraryViews) ?: none }.collectAsState(emptyMap())
    val rowLooks by remember(user) { user?.let(store::rowLooks) ?: noLooks }.collectAsState(emptyList())
    val scope = Scope(state, request, actions, LocalDisplayPrefs.current, libraryViews, rowLooks)
    val place = state.place
    Column(Modifier.fillMaxSize().padding(top = top)) {
        Row(Modifier.fillMaxWidth().padding(start = if (state.path.size == 1 && state.guide == null) 20.dp else 4.dp, end = 8.dp, top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state.path.size > 1 || state.guide != null) IconButton(onClick = { state.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.library_screens_back)) }
            Column(Modifier.weight(1f)) {
                Text(placeTitle(scope), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.semantics { heading() })
                val under = when (place) {
                    CustomizePlace.PAGE_ROWS -> Res.string.customize_rows_hint
                    CustomizePlace.TITLE -> Res.string.customize_titles_where
                    CustomizePlace.GUIDE -> Res.string.guide_result_detail
                    else -> null
                }
                if (under != null) Text(stringResource(under), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            // Beside the picture otherwise.
            if (covers && state.steps.isNotEmpty()) TextButton(onClick = { state.undo() }) { Text(stringResource(Res.string.style_undo)) }
            // Help me choose ends with one of its own two buttons.
            if (state.guide == null) TextButton(onClick = { state.close() }) { Text(stringResource(Res.string.customize_done)) }
        }
        key(place) {
            val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp
            if (place == CustomizePlace.PAGE_ROWS) PageRows(scope, Modifier.weight(1f), bottom)
            else FadingLazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                when (place) {
                    CustomizePlace.MAIN -> main(scope)
                    CustomizePlace.STYLE -> style(scope)
                    CustomizePlace.COLORS -> colors(scope)
                    CustomizePlace.LAYOUT -> layout(scope)
                    CustomizePlace.HOME_OPENS -> homeOpens(scope)
                    CustomizePlace.LIST -> scope.request.list?.let { list(scope, it) }
                    CustomizePlace.ROWS -> rows(scope)
                    CustomizePlace.ROWS_FINE -> rowsFine(scope)
                    CustomizePlace.INFORMATION -> information(scope)
                    CustomizePlace.INFORMATION_FINE -> informationFine(scope)
                    CustomizePlace.PAGE_INFORMATION -> request.owner?.let { pageInformation(scope, it) }
                    CustomizePlace.PAGE_INFORMATION_FINE -> request.owner?.let { owner ->
                        shownSettings(PageInformation.forPage(scope.prefs, owner), titlePages = false) { name, change -> scope.switch(name) { PageInformation.change(it, owner, change) } }
                    }
                    CustomizePlace.ATMOSPHERE -> atmosphere(scope)
                    CustomizePlace.CHANGES -> changes(scope)
                    CustomizePlace.PAGE_ROWS -> Unit
                    CustomizePlace.TITLE -> titlePages(scope)
                    CustomizePlace.TITLE_FINE -> titlePagesFine(scope)
                    CustomizePlace.GUIDE -> guideResult(scope)
                    CustomizePlace.ROW -> item(key = "row") { OneRow(scope) }
                }
                item(key = "foot") { Box(Modifier.padding(bottom = bottom)) }
            }
        }
    }
}

@Composable
private fun placeTitle(scope: Scope): String = when (scope.state.place) {
    CustomizePlace.MAIN -> stringResource(Res.string.customize_title)
    CustomizePlace.STYLE -> stringResource(Res.string.style_title)
    CustomizePlace.COLORS -> stringResource(Res.string.customize_colors)
    CustomizePlace.LAYOUT -> stringResource(Res.string.customize_layout)
    CustomizePlace.ROWS -> stringResource(Res.string.customize_rows)
    CustomizePlace.INFORMATION, CustomizePlace.PAGE_INFORMATION -> stringResource(Res.string.customize_information)
    CustomizePlace.ATMOSPHERE -> stringResource(Res.string.customize_atmosphere)
    CustomizePlace.ROWS_FINE, CustomizePlace.INFORMATION_FINE, CustomizePlace.PAGE_INFORMATION_FINE, CustomizePlace.TITLE_FINE -> stringResource(Res.string.customize_fine_tune)
    CustomizePlace.GUIDE -> stringResource(Res.string.guide_result)
    CustomizePlace.TITLE -> stringResource(if (scope.request.titlePage != null) Res.string.library_screens_customize else Res.string.customize_titles)
    CustomizePlace.CHANGES -> scope.prefs.style?.let { pluralStringResource(Res.plurals.customize_changes, scope.changes.size, scope.changes.size, styleName(it)) }.orEmpty()
    CustomizePlace.HOME_OPENS -> stringResource(Res.string.customize_home_opens)
    CustomizePlace.LIST -> stringResource(Res.string.customize_page_only, scope.request.title)
    CustomizePlace.PAGE_ROWS -> stringResource(Res.string.customize_rows_on, scope.request.title)
    CustomizePlace.ROW -> scope.state.row?.title?.text().orEmpty()
}

/** Beside the picture until something is chosen: where this is, its name, and what it's about. */
@Composable
internal fun placeWords(state: CustomizeState, request: CustomizeRequest): Triple<String, String, String?> {
    val here = request.title
    fun words(title: String, about: String) = Triple(here, title, about)
    return when (state.place) {
        CustomizePlace.MAIN, CustomizePlace.CHANGES ->
            words(stringResource(Res.string.customize_whole), stringResource(Res.string.customize_whole_about))
        CustomizePlace.HOME_OPENS -> words(stringResource(Res.string.customize_home_opens), stringResource(Res.string.customize_home_opens_about))
        CustomizePlace.LIST ->
            Triple(stringResource(Res.string.customize_page_only, here), stringResource(Res.string.customize_just_this), stringResource(Res.string.customize_just_this_about))
        CustomizePlace.STYLE -> words(stringResource(Res.string.style_title), stringResource(Res.string.customize_style_about))
        CustomizePlace.LAYOUT -> words(stringResource(Res.string.customize_layout), stringResource(Res.string.customize_layout_about))
        CustomizePlace.ROWS -> words(stringResource(Res.string.customize_rows), stringResource(Res.string.customize_rows_about))
        CustomizePlace.INFORMATION -> words(stringResource(Res.string.customize_information), stringResource(Res.string.customize_information_about))
        CustomizePlace.ATMOSPHERE -> words(stringResource(Res.string.customize_atmosphere), stringResource(Res.string.customize_atmosphere_about))
        CustomizePlace.COLORS -> words(stringResource(Res.string.customize_colors), stringResource(Res.string.customize_colors_about))
        CustomizePlace.ROWS_FINE -> Triple(stringResource(Res.string.customize_rows), stringResource(Res.string.customize_fine_tune), stringResource(Res.string.customize_fine_about))
        CustomizePlace.INFORMATION_FINE -> Triple(stringResource(Res.string.customize_information), stringResource(Res.string.customize_fine_tune), stringResource(Res.string.customize_fine_facts_about))
        CustomizePlace.PAGE_INFORMATION, CustomizePlace.PAGE_INFORMATION_FINE ->
            Triple(stringResource(Res.string.customize_page_only, here), stringResource(Res.string.customize_information), stringResource(Res.string.customize_page_information_about))
        CustomizePlace.PAGE_ROWS -> words(stringResource(Res.string.customize_page_rows), stringResource(Res.string.customize_page_rows_about))
        CustomizePlace.TITLE, CustomizePlace.TITLE_FINE -> {
            val look = DetailsLook.matching(LocalDisplayPrefs.current.detailsStyle)
            Triple(request.titlePage?.label?.text() ?: here, look?.label?.text() ?: stringResource(Res.string.style_your_own), look?.detail?.text() ?: stringResource(Res.string.customize_titles_own))
        }
        CustomizePlace.GUIDE -> Triple(stringResource(Res.string.guide_result), stringResource(Res.string.guide_result_title), stringResource(Res.string.guide_result_about))
        CustomizePlace.ROW -> words(state.row?.title?.text().orEmpty(), stringResource(Res.string.customize_row_about))
    }
}

// ---- What the pages are made of ----

/** A line that leads somewhere, with what it's set to. */
@Composable
internal fun Way(label: String, value: String? = null, detail: String? = null, line: Boolean = true, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(role = Role.Button, onClick = onClick),
        colors = androidx.compose.material3.ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(label) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (value != null) Text(value, style = MaterialTheme.typography.bodyLarge, color = accentTextColor(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Chevron()
            }
        },
    )
    if (line) Hairline()
}

/** One of several, ticked when it's in use. */
@Composable
private fun OneOf(label: String, detail: String?, chosen: Boolean, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.selectable(selected = chosen, role = Role.RadioButton, onClick = onClick),
        headlineContent = { Text(label, fontWeight = if (chosen) FontWeight.SemiBold else null) },
        supportingContent = detail?.let { { Text(it) } },
        trailingContent = if (chosen) ({ Icon(Icons.Default.Check, null, tint = accentTextColor()) }) else null,
    )
    Hairline()
}

@Composable
private fun Hairline() = HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Color.White.copy(alpha = 0.08f))

@Composable
private fun Head(words: String) = Text(
    words, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp).semantics { heading() },
)

@Composable
private fun Note(words: String) = Text(words, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(content: @Composable () -> Unit) = FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

// ---- The first page ----

private fun LazyListScope.main(scope: Scope) {
    val state = scope.state
    val prefs = scope.prefs
    // On a ground of its own: it sets everything under it.
    item(key = "style") {
        val style = prefs.style
        val changes = scope.changes.size
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.08f))) {
            Way(
                stringResource(Res.string.style_title), styleCalled(style, custom = changes > 0),
                stringResource(if (style != null && style.theme == null) Res.string.customize_style_sets_layouts else Res.string.customize_style_sets), line = changes > 0,
            ) { state.go(CustomizePlace.STYLE) }
            if (style != null && changes > 0) Way(
                pluralStringResource(Res.plurals.customize_changes, changes, changes, styleName(style)), detail = stringResource(Res.string.customize_changes_detail), line = false,
            ) { state.go(CustomizePlace.CHANGES) }
        }
    }
    item(key = "parts") { Head(stringResource(Res.string.customize_every_page)) }
    item(key = "colors") { Way(stringResource(Res.string.customize_colors), stringResource(themeName(prefs.appTheme))) { state.go(CustomizePlace.COLORS) } }
    item(key = "layout") { Way(stringResource(Res.string.customize_layout), libraryView(prefs).label.text(), stringResource(Res.string.customize_libraries_open)) { state.go(CustomizePlace.LAYOUT) } }
    item(key = "rows") { Way(stringResource(Res.string.customize_rows), rowsCalled(prefs)) { state.go(CustomizePlace.ROWS) } }
    item(key = "information") { Way(stringResource(Res.string.customize_information), InformationLevel.matching(prefs)?.label?.text() ?: stringResource(Res.string.style_your_own)) { state.go(CustomizePlace.INFORMATION) } }
    item(key = "atmosphere") { Way(stringResource(Res.string.customize_atmosphere), atmosphereCalled(prefs)) { state.go(CustomizePlace.ATMOSPHERE) } }
    // What this page can have to itself.
    val list = scope.request.list
    val panel = scope.request.panel
    if (list != null || panel != null) item(key = "page") { Head(stringResource(Res.string.customize_page_only, scope.request.title)) }
    if (list != null) item(key = "list") {
        val shown by list.vm.state.collectAsStateWithLifecycle()
        Way(stringResource(Res.string.customize_sheet_view), shown.options.view.let { if (it.tvOnly) BrowseView.GRID else it }.label.text(), stringResource(Res.string.customize_list_detail)) { state.go(CustomizePlace.LIST) }
    }
    val owner = scope.request.owner
    if (panel != null && owner != null) {
        if (owner == PageKeys.HOME) item(key = "home-opens") { Way(stringResource(Res.string.customize_home_opens), prefs.mobileHome.label.text()) { state.go(CustomizePlace.HOME_OPENS) } }
        item(key = "page-rows") {
            val own = scope.rowLooks.count { it.page == owner }
            Way(
                stringResource(Res.string.customize_rows), if (own == 0) stringResource(Res.string.customize_same_as_every) else pluralStringResource(Res.plurals.customize_rows_own_count, own, own),
                stringResource(Res.string.customize_page_rows_detail),
            ) { state.go(CustomizePlace.PAGE_ROWS) }
        }
    }
    if (owner != null) item(key = "page-information") {
        Way(
            stringResource(Res.string.customize_information),
            if (!PageInformation.hasOwn(prefs, owner)) stringResource(Res.string.customize_same_as_every) else PageInformation.level(prefs, owner)?.label?.text() ?: stringResource(Res.string.style_your_own),
        ) { state.go(CustomizePlace.PAGE_INFORMATION) }
    }
    if (panel != null && owner != null) {
        item(key = "title-themes") {
            val name = stringResource(Res.string.customize_title_themes)
            val detail = stringResource(if (owner in prefs.titleThemes) Res.string.customize_title_themes_detail else Res.string.customize_same_as_every)
            Toggle(name, detail, TitleThemes.on(prefs, owner)) { on -> scope.switch(name) { Atmosphere.switchTitleThemes(it, owner, on) } }
        }
    }
    item(key = "guide") { Way(stringResource(Res.string.guide), detail = stringResource(Res.string.guide_detail)) { state.go(CustomizePlace.GUIDE) } }
}

/** The style by name, "Steady (Custom)" once anything it sets is something else, or "Your own". */
@Composable
internal fun styleCalled(style: AppStyle?, custom: Boolean = false): String = when {
    style == null -> stringResource(Res.string.style_your_own)
    custom -> stringResource(Res.string.style_custom, styleName(style))
    else -> styleName(style)
}

/** What every row looks like, in a word or two. */
@Composable
internal fun rowsCalled(prefs: DisplayPrefs): String =
    prefs.rowLook?.let { RowPick.matching(it)?.label?.text() ?: it.normalized().styleLabel.text() } ?: stringResource(Res.string.customize_rows_as_they_come)

/** What the artwork adds to the pages, by name: character art, and what title pages do with it. */
@Composable
private fun atmosphereCalled(prefs: DisplayPrefs): String {
    val on = listOfNotNull(stringResource(Res.string.customize_title_themes).takeIf { TitleThemes.on(prefs, PageKeys.EVERY) }) +
        if (prefs.detailsStyle.classic) emptyList() else TITLE_TOUCHES.filter { prefs.detailsStyle.has(it) }.map { it.label.text() }
    return if (on.isEmpty()) stringResource(Res.string.customize_atmosphere_plain) else on.joinToString()
}

/** The touches of title pages that are part of the atmosphere. */
private val TITLE_TOUCHES = listOf(DetailsTouch.DRENCH, DetailsTouch.MOTION)

// ---- Help me choose: what the answers came to ----

private fun LazyListScope.guideResult(scope: Scope) {
    val state = scope.state
    val guide = state.guide ?: return
    if (guide.at != null) return
    val draft = guide.answers.on(scope.prefs)
    val own = scope.rowLooks.map { it.key }.toSet()
    item(key = "tried") {
        val vm = scope.request.panel?.vm
        // On the page itself, unsaved; rows with a look of their own keep it, as they would.
        LaunchedEffect(draft) {
            state.trying = draft
            vm?.tryEveryRow { r -> if (r.key in own) vm.saved.value[r.key] ?: r.defaultDisplay else draft.rowLook?.normalized() ?: homeLook(draft, r.copy(defaultDisplay = vm.comesAs(r))) }
        }
    }
    val light = guide.lightMode
    PhoneQuestion.asked(draft, light).forEach { q ->
        item(key = q.name) {
            Way(stringResource(q.label), answerCalled(q, draft)) { state.untry(); guide.again(q) }
        }
    }
    item(key = "end") {
        var asking by remember { mutableStateOf<List<StyleChange>?>(null) }
        val name = stringResource(Res.string.guide_chosen)
        val detail = stringResource(Res.string.guide_chosen_detail)
        fun use(everywhere: List<StyleChange>) {
            val answers = guide.answers
            state.leaveGuide(saved = true)
            state.choose(name, detail) { user -> useAnswers(user, answers, everywhere, draft.libraryView) }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { state.leaveGuide() }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(Res.string.guide_leave), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
            androidx.compose.material3.Button(
                onClick = {
                    val kept = PhoneGuide.keptApart(scope.prefs, draft, scope.libraryViews, own)
                    if (kept.isEmpty()) use(emptyList()) else asking = kept
                }, Modifier.weight(1f).heightIn(min = 48.dp),
            ) { Text(stringResource(Res.string.guide_use), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        }
        asking?.let { kept ->
            LookEverywhere(kept) { everywhere ->
                asking = null
                if (everywhere != null) use(if (everywhere) kept else emptyList())
            }
        }
    }
}

// ---- Style ----

/** The styles: a tap asks first, saying what it would replace; tapping the one in use, once changed, offers it back as it comes. */
private fun LazyListScope.style(scope: Scope) {
    item(key = "styles") {
        val current = scope.prefs.style
        val custom = scope.changes.isNotEmpty()
        var all by rememberSaveable { mutableStateOf(false) }
        var asking by remember { mutableStateOf<AppStyle?>(null) }
        Column {
            if (current == null) OneOf(stringResource(Res.string.style_your_own), stringResource(Res.string.customize_style_own_detail), chosen = true) {}
            dev.raven.core.pages.shortList(AppStyle.entries, AppStyle.RECOMMENDED, current, all).forEach { s ->
                OneOf(styleCalled(s, custom = custom && s == current), s.detail.text(), s == current) { if (s != current || custom) asking = s }
            }
            if (!all) Way(stringResource(Res.string.customize_more_styles)) { all = true }
        }
        asking?.let { s -> if (s == current) BackToStyle(scope, s) { asking = null } else UseStyle(scope, s) { asking = null } }
    }
}

/** Back to [style] as it comes, asked first. */
@Composable
private fun BackToStyle(scope: Scope, style: AppStyle, onDismiss: () -> Unit) {
    val name = styleName(style)
    Ask(
        stringResource(Res.string.customize_back_question, name), pluralStringResource(Res.plurals.customize_back_body, scope.changes.size, scope.changes.size),
        stringResource(Res.string.style_back_to, name), onDismiss = onDismiss,
    ) { scope.state.choose(name) { user -> putBack(user, scope.changes, style) } }
}

/** Before another style is used: that it takes over the whole look, and what that is here, each part as it is now and as [style] has it. */
@Composable
private fun UseStyle(scope: Scope, style: AppStyle, onDismiss: () -> Unit) {
    val name = styleName(style)
    val detail = style.detail.text()
    val changes = Styles.replaces(scope.prefs, style, tv = false, scope.libraryViews, scope.rowLooks.map { it.key })
    val own = listOfNotNull(
        changes.count { it is StyleChange.Page }.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.customize_tv_page_count, it, it) },
        changes.count { it is StyleChange.Library }.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.customize_library_count, it, it) },
        changes.count { it is StyleChange.Row }.takeIf { it > 0 }?.let { pluralStringResource(Res.plurals.customize_row_count, it, it) },
    )
    @Composable
    fun value(setting: dev.raven.core.pages.StyleSetting, prefs: DisplayPrefs) = dev.raven.core.words.Words.plain(setting.value(prefs)?.text() ?: stringResource(themeName(prefs.appTheme)))
    RavenDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.style_use_question, name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(if (style.theme == null) Res.string.style_use_detail_layouts else Res.string.style_use_detail))
                Styles.byPart(changes).forEach { c -> Replaced(c.part.label.text(), c.says(value(c.first, scope.prefs), value(c.first, style.settings)).text()) }
                if (own.isNotEmpty()) Replaced(stringResource(Res.string.style_use_own), own.joinToString(" · "))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                scope.state.choose(name, detail) { user -> updatePrefs(user) { Styles.whole(it, style) }; putBack(user, changes.filterNot { it is StyleChange.Setting }, style) }
            }) { Text(stringResource(Res.string.style_use, name)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** One part of what a style replaces, and what becomes of it. */
@Composable
private fun Replaced(part: String, says: String) = Column {
    Text(part, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(says, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
}

/** [changes] as [style] has them: settings, libraries' views and rows' looks. */
private suspend fun dev.raven.android.storage.DisplaySettingsStore.putBack(user: String, changes: List<StyleChange>, style: AppStyle) {
    val settings = changes.filterIsInstance<StyleChange.Setting>()
    if (settings.isNotEmpty()) updatePrefs(user) { p -> settings.fold(p) { q, c -> Styles.undo(q, c) } }
    val libraries = changes.filterIsInstance<StyleChange.Library>().map { it.libraryId }.toSet()
    if (libraries.isNotEmpty()) useLibraryView(user, libraries, style.settings.libraryView)
    val rows = changes.filterIsInstance<StyleChange.Row>().map { it.key }.toSet()
    if (rows.isNotEmpty()) clearRowLooks(user, rows)
}

// ---- Colors ----

private fun LazyListScope.colors(scope: Scope) {
    item(key = "theme") { ThemeChips(scope.prefs) { t, name -> scope.save(name) { it.copy(appTheme = t) } } }
    item(key = "accent") {
        Head(stringResource(Res.string.settings_pages_accent_color))
        AccentChips(scope.prefs) { a, name -> scope.save(name) { it.copy(accent = a) } }
    }
    item(key = "ground") {
        val name = stringResource(Res.string.settings_pages_true_black)
        Toggle(name, stringResource(Res.string.customize_true_black_detail), scope.prefs.trueBlack) { v -> scope.switch(name) { it.copy(trueBlack = v) } }
    }
}

// ---- Layout ----

/** How libraries open on the phone: views only the TV has show as posters. */
private fun libraryView(prefs: DisplayPrefs): BrowseView = prefs.libraryView.let { if (it.tvOnly) BrowseView.GRID else it }

private fun LazyListScope.homeOpens(scope: Scope) = item(key = "home") {
    Column {
        MobileHome.entries.forEach { h ->
            val name = h.label.text()
            val detail = h.detail.text()
            OneOf(name, detail, scope.prefs.mobileHome == h) { scope.save(name, detail) { it.copy(mobileHome = h) } }
        }
    }
}

/** A full list's own view, saved with that list. */
private fun LazyListScope.list(scope: Scope, list: ListPanel) = item(key = "list") {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ListSections(list) { name, detail, change -> scope.state.choose(name, detail) { list.vm.update(change)?.join() } }
    }
}

private fun LazyListScope.layout(scope: Scope) {
    item(key = "libraries") {
        var all by rememberSaveable { mutableStateOf(false) }
        val now = libraryView(scope.prefs)
        val about = stringResource(Res.string.customize_libraries_about)
        Head(stringResource(Res.string.customize_libraries_open))
        Chips {
            BrowseView.choices(tv = false, now, all).forEach { v ->
                val name = v.label.text()
                FilterChip(selected = v == now, onClick = { scope.save(name, about) { it.copy(libraryView = v) } }, label = { Text(name) })
            }
            if (!all) FilterChip(selected = false, onClick = { all = true }, label = { Text(stringResource(Res.string.customize_more_views)) })
        }
        Note(about)
    }
}

// ---- Rows ----

/**
 * Gives every row a look; where rows have a look of their own, which they'd lose, it asks first. Returns what to call
 * with the look, its name and what it's like.
 */
@Composable
private fun everyRow(scope: Scope): (RowDisplay, String, String?) -> Unit {
    var asking by remember { mutableStateOf<Triple<RowDisplay, String, String?>?>(null) }
    fun use(d: RowDisplay, name: String, detail: String?) = scope.state.choose(name, detail) { user ->
        updatePrefs(user) { it.copy(rowLook = d) }
        clearRowLooks(user)
    }
    asking?.let { (d, name, detail) ->
        val own = scope.rowLooks.size
        Ask(
            stringResource(Res.string.customize_every_row_question), pluralStringResource(Res.plurals.customize_every_row_body, own, own),
            stringResource(Res.string.customize_every_row_use), onDismiss = { asking = null },
        ) { use(d, name, detail) }
    }
    return { d, name, detail -> if (scope.rowLooks.isEmpty()) use(d, name, detail) else asking = Triple(d, name, detail) }
}

@Composable
private fun pickDetail(pick: RowPick): String = if (pick == RowPick.ONE_TITLE) stringResource(Res.string.customize_one_title_detail) else pick.detail.text()

private fun LazyListScope.rows(scope: Scope) {
    item(key = "rows") {
        val look = scope.prefs.rowLook?.normalized()
        val pick = look?.let { RowPick.matching(it) }
        val use = everyRow(scope)
        Column {
            if (look != null && pick == null) OneOf(look.styleLabel.text(), stringResource(Res.string.customize_rows_own_detail), chosen = true) {}
            val own = stringResource(Res.string.customize_rows_as_they_come)
            val ownDetail = stringResource(Res.string.customize_rows_as_they_come_detail)
            OneOf(own, ownDetail, look == null) { if (look != null) scope.save(own, ownDetail) { it.copy(rowLook = null) } }
            RowPick.entries.forEach { p ->
                val name = p.label.text()
                val detail = pickDetail(p)
                OneOf(name, detail, p == pick) { if (p != pick) use(p.apply(look ?: RowDisplay()), name, detail) }
            }
            Way(stringResource(Res.string.customize_fine_tune), detail = stringResource(Res.string.customize_rows_fine)) { scope.state.go(CustomizePlace.ROWS_FINE) }
        }
    }
}

private fun LazyListScope.rowsFine(scope: Scope) {
    val prefs = scope.prefs
    item(key = "look") {
        val use = everyRow(scope)
        Head(stringResource(Res.string.customize_every_row))
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RowLookControls(prefs.rowLook?.normalized(), base = prefs.rowLook?.normalized() ?: RowDisplay()) { d, name -> use(d, name, null) }
        }
    }
    item(key = "titles") {
        val name = stringResource(Res.string.settings_pages_card_titles)
        Head(name)
        Chips {
            dev.raven.core.pages.CardTitles.entries.forEach { t ->
                val label = t.label.text()
                FilterChip(selected = prefs.cardTitles == t, onClick = { scope.save(label, name) { it.copy(cardTitles = t) } }, label = { Text(label) })
            }
        }
    }
    item(key = "row-titles") {
        // How many titles each row loads at first (`rows/RowTitles`).
        val now = dev.raven.core.rows.RowTitles.of(prefs.rowTitles)
        val name = stringResource(Res.string.settings_pages_row_titles)
        Head(name)
        Chips {
            dev.raven.core.rows.RowTitles.CHOICES.forEach { n -> FilterChip(selected = now == n, onClick = { scope.save("$n", name) { it.copy(rowTitles = n) } }, label = { Text("$n") }) }
        }
        Note(stringResource(Res.string.settings_pages_row_titles_detail))
    }
    item(key = "in-progress") {
        val name = stringResource(Res.string.settings_pages_in_progress_labels)
        Toggle(name, stringResource(Res.string.settings_pages_in_progress_labels_detail), prefs.inProgressLabels) { v -> scope.switch(name) { it.copy(inProgressLabels = v) } }
    }
}

// ---- Information ----

private fun LazyListScope.information(scope: Scope) {
    item(key = "levels") {
        val now = InformationLevel.matching(scope.prefs)
        Column {
            if (now == null) OneOf(stringResource(Res.string.style_your_own), stringResource(Res.string.customize_information_own_detail), chosen = true) {}
            InformationLevel.entries.forEach { l ->
                val name = l.label.text()
                val detail = l.detail.text()
                OneOf(name, detail, l == now) { scope.save(name, detail) { PageInformation.changeEvery(it, l::apply) } }
            }
            val owner = scope.request.owner
            if (owner != null && PageInformation.hasOwn(scope.prefs, owner)) Note(stringResource(Res.string.customize_own_information_stays, scope.request.title))
            Way(stringResource(Res.string.customize_fine_tune), detail = stringResource(Res.string.customize_information_fine)) { scope.state.go(CustomizePlace.INFORMATION_FINE) }
            Way(stringResource(Res.string.customize_titles), detail = stringResource(Res.string.customize_titles_detail)) { scope.state.close(); CustomizeAsk.openTitle(scope.actions, CustomizePlace.TITLE) }
        }
    }
}

private fun LazyListScope.informationFine(scope: Scope) = shownSettings(scope.prefs) { name, change -> scope.switch(name) { PageInformation.changeEvery(it, change) } }

/** The same for the page [owner] alone, its first choice following every page's. */
private fun LazyListScope.pageInformation(scope: Scope, owner: String) = item(key = "page-levels") {
    val own = PageInformation.hasOwn(scope.prefs, owner)
    val now = PageInformation.level(scope.prefs, owner).takeIf { own }
    val same = stringResource(Res.string.customize_same_as_every)
    val every = InformationLevel.matching(scope.prefs)?.label?.text() ?: stringResource(Res.string.style_your_own)
    val sameDetail = stringResource(Res.string.customize_same_as_every_information, every)
    Column {
        OneOf(same, sameDetail, !own) { scope.save(same, sameDetail) { PageInformation.likeEveryPage(it, owner) } }
        if (own && now == null) OneOf(stringResource(Res.string.style_your_own), stringResource(Res.string.customize_information_own_detail), chosen = true) {}
        InformationLevel.entries.forEach { l ->
            val name = l.label.text()
            val detail = l.detail.text()
            OneOf(name, detail, l == now) { scope.save(name, detail) { PageInformation.change(it, owner, l::apply) } }
        }
        Way(stringResource(Res.string.customize_fine_tune), detail = stringResource(Res.string.customize_information_fine)) { scope.state.go(CustomizePlace.PAGE_INFORMATION_FINE) }
    }
}

// ---- Film, show, season and episode pages ----

private fun LazyListScope.titlePages(scope: Scope) {
    val prefs = scope.prefs
    item(key = "look") {
        var all by rememberSaveable { mutableStateOf(false) }
        val now = DetailsLook.matching(prefs.detailsStyle)
        Head(stringResource(Res.string.customize_look))
        Chips {
            if (now == null) FilterChip(selected = true, onClick = {}, label = { Text(stringResource(Res.string.style_your_own)) })
            dev.raven.core.pages.shortList(DetailsLook.entries, DetailsLook.RECOMMENDED, now, all).forEach { l ->
                val name = l.label.text()
                val detail = l.detail.text()
                FilterChip(selected = l == now, onClick = { if (l != now) scope.save(name, detail) { it.copy(detailsStyle = l.style) } }, label = { Text(name) })
            }
            if (!all) FilterChip(selected = false, onClick = { all = true }, label = { Text(stringResource(Res.string.customize_more_looks)) })
        }
    }
    item(key = "shown") {
        val now = DetailsPreset.matching(prefs.detailsOff)
        Head(stringResource(Res.string.customize_how_much))
        Chips {
            if (now == null) FilterChip(selected = true, onClick = {}, label = { Text(stringResource(Res.string.style_your_own)) })
            DetailsPreset.entries.forEach { p ->
                val name = p.label.text()
                val detail = stringResource(when (p) {
                    DetailsPreset.MINIMAL -> Res.string.customize_titles_minimal
                    DetailsPreset.STANDARD -> Res.string.customize_titles_standard
                    DetailsPreset.EVERYTHING -> Res.string.customize_titles_everything
                })
                FilterChip(selected = p == now, onClick = { if (p != now) scope.save(name, detail) { it.copy(detailsOff = p.off) } }, label = { Text(name) })
            }
        }
    }
    item(key = "fine") { Way(stringResource(Res.string.customize_fine_tune), detail = stringResource(Res.string.customize_titles_fine)) { scope.state.go(CustomizePlace.TITLE_FINE) } }
}

/** One of several under a heading, as chips; what the one in use does under them. */
private fun <T> LazyListScope.oneOf(scope: Scope, heading: org.jetbrains.compose.resources.StringResource, choices: List<T>, now: T, label: (T) -> dev.raven.core.words.Words, about: (T) -> dev.raven.core.words.Words, set: (DisplayPrefs, T) -> DisplayPrefs) = item(key = heading.key) {
    Head(stringResource(heading))
    Chips {
        choices.forEach { c ->
            val name = label(c).text()
            val detail = about(c).text()
            FilterChip(selected = c == now, onClick = { if (c != now) scope.save(name, detail) { set(it, c) } }, label = { Text(name) })
        }
    }
    Text(about(now).text(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
}

/** The look's parts (Classic has arrangements of its own instead), then each part of these pages, those of the page showing first. */
private fun LazyListScope.titlePagesFine(scope: Scope) {
    val prefs = scope.prefs
    val style = prefs.detailsStyle
    if (style.classic) {
        oneOf(scope, Res.string.customize_titles_page, DetailsLayout.entries, prefs.detailsLayout, { it.label }, { it.detail }) { p, v -> p.copy(detailsLayout = v) }
        oneOf(scope, Res.string.settings_pages_show_layout, ShowLayout.entries, prefs.showLayout, { it.label }, { it.detail }) { p, v -> p.copy(showLayout = v) }
    } else {
        oneOf(scope, Res.string.settings_pages_look_top, DetailsTop.entries - DetailsTop.CLASSIC, style.top, { it.label }, { it.detail }) { p, v -> p.copy(detailsStyle = p.detailsStyle.copy(top = v)) }
        oneOf(scope, Res.string.settings_pages_look_title, DetailsTitleStyle.entries, style.title, { it.label }, { it.detail }) { p, v -> p.copy(detailsStyle = p.detailsStyle.copy(title = v)) }
        oneOf(scope, Res.string.settings_pages_look_play, ResumeStyle.entries, style.resume, { it.label }, { it.detail }) { p, v -> p.copy(detailsStyle = p.detailsStyle.copy(resume = v)) }
    }
    oneOf(scope, Res.string.settings_pages_season_layout, SeasonLayout.entries, prefs.seasonLayout, { it.label }, { it.detail }) { p, v -> p.copy(seasonLayout = v) }
    item(key = "extras") {
        Head(stringResource(Res.string.customize_titles_extras))
        if (!style.classic) DetailsTouch.entries.forEach { t ->
            val name = t.label.text()
            Toggle(name, t.detail.text(), style.has(t)) { scope.switch(name) { it.copy(detailsStyle = it.detailsStyle.toggled(t)) } }
        }
        val themes = stringResource(Res.string.customize_title_themes)
        Toggle(themes, stringResource(Res.string.customize_title_themes_detail), TitleThemes.on(prefs, PageKeys.DETAILS)) { on -> scope.switch(themes) { TitleThemes.set(it, PageKeys.DETAILS, on) } }
    }
    DetailsPageKind.entries.sortedByDescending { it == scope.request.titlePage }.forEach { kind ->
        item(key = "parts-${kind.name}") {
            Head(kind.label.text())
            DetailsPart.entries.filter { it.page == kind }.forEach { part ->
                val name = part.label.text()
                Toggle(name, part.detail.text(), prefs.shows(part)) { on -> scope.switch(name) { p -> p.copy(detailsOff = if (on) p.detailsOff - part else p.detailsOff + part) } }
            }
        }
    }
    item(key = "facts") { Way(stringResource(Res.string.customize_titles_facts), detail = stringResource(Res.string.customize_information_fine)) { scope.state.go(CustomizePlace.INFORMATION_FINE) } }
}

// ---- Atmosphere ----

private fun LazyListScope.atmosphere(scope: Scope) {
    val prefs = scope.prefs
    item(key = "title-themes") {
        val name = stringResource(Res.string.customize_title_themes)
        Toggle(name, stringResource(Res.string.customize_title_themes_detail), TitleThemes.on(prefs, PageKeys.HOME)) { on ->
            scope.switch(name) { Atmosphere.withTitleThemes(it, PageKeys.HOME, on, everyPage = true) }
        }
    }
    // The classic pages have neither.
    if (!prefs.detailsStyle.classic) item(key = "title-pages") {
        Head(stringResource(Res.string.customize_titles))
        TITLE_TOUCHES.forEach { t ->
            val name = t.label.text()
            Toggle(name, t.detail.text(), prefs.detailsStyle.has(t)) { scope.switch(name) { it.copy(detailsStyle = it.detailsStyle.toggled(t)) } }
        }
    }
    item(key = "note") { Note(stringResource(Res.string.customize_atmosphere_note)) }
}

// ---- What's changed since the style ----

private fun LazyListScope.changes(scope: Scope) {
    val style = scope.prefs.style
    if (style == null || scope.changes.isEmpty()) return item(key = "none") { LaunchedEffect(Unit) { scope.state.back() } }
    val groups = RowLooks.byPage(scope.changes, scope.rowLooks)
    item(key = "back-to") {
        var asking by remember { mutableStateOf(false) }
        val name = styleName(style)
        OutlinedButton(onClick = { asking = true }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { Text(stringResource(Res.string.customize_back_to_more, name)) }
        if (asking) BackToStyle(scope, style) { asking = false }
    }
    groups.forEach { group -> item(key = "page-${group.page}") { ChangesOn(scope, group, style, only = groups.size == 1) } }
    item(key = "asks") { Note(stringResource(Res.string.customize_changes_note)) }
}

/** One page's changes, folded into a line until it's tapped: each with Undo, and one for them all where there are several. */
@Composable
private fun ChangesOn(scope: Scope, group: PageChanges, style: AppStyle, only: Boolean) {
    var open by rememberSaveable(group.page) { mutableStateOf(only) }
    var asking by remember { mutableStateOf(false) }
    val page = pageCalled(scope.actions, group.page)
    val says = stringResource(if (open) Res.string.customize_open else Res.string.customize_folded)
    ListItem(
        modifier = Modifier.clickable(role = Role.Button) { open = !open }.semantics { stateDescription = says },
        headlineContent = { Text(page, fontWeight = FontWeight.SemiBold) },
        supportingContent = { Text(changeCount(group.changes)) },
        trailingContent = { Icon(if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown, null) },
    )
    if (open) {
        group.changes.forEach { change ->
            val (name, now) = changeCalled(change, scope)
            ListItem(
                modifier = Modifier.padding(start = 16.dp),
                headlineContent = { Text(name) },
                supportingContent = now?.let { { Text(it) } },
                trailingContent = { UndoButton(name) { scope.state.choose(name, picked = false) { user -> putBack(user, listOf(change), style) } } },
            )
        }
        if (group.changes.size > 1) TextButton(onClick = { asking = true }, Modifier.padding(start = 20.dp)) { Text(stringResource(Res.string.customize_undo_all, group.changes.size)) }
    }
    Hairline()
    if (asking) Ask(
        stringResource(Res.string.customize_undo_all_question, page), stringResource(Res.string.customize_undo_all_body, styleName(style)),
        stringResource(Res.string.customize_undo_all_use), onDismiss = { asking = false },
    ) { scope.state.choose(page, picked = false) { user -> putBack(user, group.changes, style) } }
}

/** Undo, read out with what it undoes. */
@Composable
private fun UndoButton(of: String, onClick: () -> Unit) = TextButton(onClick = onClick, Modifier.labelled(stringResource(Res.string.customize_undo_of, of))) { Text(stringResource(Res.string.style_undo)) }

/** A page by name: Home, a library, one of the user's own, or "Every page" for the settings they share. */
@Composable
private fun pageCalled(actions: AppActions, page: String?): String {
    val own = rememberCustomPages(actions)
    val library = page?.takeIf { it.startsWith("library/") }?.removePrefix("library/")
    val name by produceState<String?>(null, library) { if (library != null) value = runCatching { actions.server.getItem(library).name }.getOrNull() }
    return when {
        page == null -> stringResource(Res.string.customize_every_page)
        page == PageKeys.HOME -> stringResource(Res.string.home_screen_home)
        library != null -> name ?: stringResource(Res.string.customize_a_library)
        else -> own.firstOrNull { PageKeys.custom(it.id) == page }?.title ?: stringResource(Res.string.customize_another_page)
    }
}

/** What's changed on one page, briefly: "Its own view · 8 rows". */
@Composable
private fun changeCount(changes: List<StyleChange>): String {
    val rows = changes.count { it is StyleChange.Row }
    val settings = changes.count { it is StyleChange.Setting }
    return listOfNotNull(
        if (settings > 0) pluralStringResource(Res.plurals.customize_setting_count, settings, settings) else null,
        if (changes.any { it is StyleChange.Library }) stringResource(Res.string.customize_own_view) else null,
        if (rows > 0) pluralStringResource(Res.plurals.customize_row_count, rows, rows) else null,
    ).joinToString(" · ")
}

/** A change by name, and what it is now. */
@Composable
private fun changeCalled(change: StyleChange, scope: Scope): Pair<String, String?> = when (change) {
    is StyleChange.Setting -> change.setting.label.text() to (change.setting.value(scope.prefs)?.text() ?: stringResource(themeName(scope.prefs.appTheme)))
    is StyleChange.Library -> stringResource(Res.string.customize_own_view) to scope.libraryViews[change.libraryId]?.map { it.label.text() }?.joinToString(", ")
    is StyleChange.Row -> scope.rowLooks.firstOrNull { it.key == change.key }.let { row ->
        (row?.title?.text() ?: change.key.substringAfterLast('/').replace('_', ' ').replaceFirstChar(Char::uppercase)) to row?.display?.let { RowPick.matching(it)?.label?.text() ?: it.styleLabel.text() }
    }
    is StyleChange.Page -> stringResource(Res.string.customize_layout) to null
}

// ---- This page's rows ----

@Composable
private fun shownRows(panel: PagePanel): List<MediaRow> {
    val state by panel.vm.state.collectAsStateWithLifecycle()
    return (state as? RowsState.Loaded)?.rows.orEmpty().filter { it.items.isNotEmpty() }
}

/** The page's rows: dragged into order, an eye to show or hide each, a tap for its look; then a row of the user's own, and the page as it came. */
@Composable
private fun PageRows(scope: Scope, modifier: Modifier, bottom: Dp) {
    val panel = scope.request.panel ?: return
    val vm = panel.vm
    val state = scope.state
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    val shown = shownRows(panel).associateBy { it.key }
    val own = scope.rowLooks.map { it.key }.toSet()
    var adding by remember { mutableStateOf(false) }
    var resetting by remember { mutableStateOf(false) }
    val names = rememberCoroutineScope()
    RowsList(
        vm, modifier, bottom,
        detailOf = { e ->
            val row = shown[e.rowKey]
            when {
                e.hidden -> stringResource(Res.string.customize_row_hidden)
                row == null -> stringResource(Res.string.customize_row_empty)
                e.rowKey in own -> { val look = (overrides[row.key] ?: row.defaultDisplay).normalized(); stringResource(Res.string.customize_row_own, RowPick.matching(look)?.label?.text() ?: look.styleLabel.text()) }
                else -> stringResource(Res.string.customize_same_as_every)
            }
        },
        onOrder = { ids, e -> names.launch { state.choose(getString(Res.string.customize_moved, vm.titleOf(e).string()), picked = false) { vm.arrange(ids)?.join() } } },
        onHidden = { e, hidden -> names.launch { state.choose(getString(if (hidden) Res.string.customize_hidden else Res.string.customize_shown_again, vm.titleOf(e).string()), picked = false) { vm.setHidden(e.id, hidden)?.join() } } },
        onOpen = { e ->
            state.row = shown[e.rowKey] ?: MediaRow(e.rowKey, vm.titleOf(e), emptyList(), e.display ?: PageComposer.defaultDisplay(e.source))
            state.go(CustomizePlace.ROW)
        },
    ) {
        item(key = "add") { Way(stringResource(Res.string.customize_add_row), detail = stringResource(Res.string.customize_add_row_detail)) { adding = true } }
        item(key = "reset") { Way(stringResource(Res.string.customize_reset_rows), detail = stringResource(if (vm.pageKey.startsWith("custom/")) Res.string.page_editor_reset_text else Res.string.customize_reset_rows_detail)) { resetting = true } }
    }
    val added = stringResource(Res.string.customize_row_added)
    if (adding) RowBuilderDialog(scope.actions, panel.libraryId, initial = null, initialTitle = null, onSave = { source, title ->
        adding = false
        state.choose(title ?: added, picked = false) { vm.add(RowEntry(newId(), source, title))?.join() }
    }, onDismiss = { adding = false })
    val reset = stringResource(Res.string.customize_rows_on, panel.title)
    if (resetting) Ask(stringResource(Res.string.page_editor_reset_title, reset), stringResource(Res.string.page_editor_reset_text), stringResource(Res.string.page_editor_reset), onDismiss = { resetting = false }) {
        state.choose(reset, picked = false) { user -> saveLayout(user, vm.pageKey, PageLayout()) }
    }
}

/** One row: its look, the way to give every row the same, where it sits, its name, and hiding it. */
@Composable
private fun OneRow(scope: Scope) {
    val panel = scope.request.panel ?: return
    val row = scope.state.row ?: return
    val vm = panel.vm
    val overrides by vm.overrides.collectAsStateWithLifecycle()
    val entries by vm.entries.collectAsStateWithLifecycle()
    val display = (overrides[row.key] ?: row.defaultDisplay).normalized()
    val entry = entries.firstOrNull { it.rowKey == row.key }
    val own = scope.rowLooks.any { it.key == row.key }
    val alone = stringResource(Res.string.customize_row_about)
    val everyRow = everyRow(scope)
    var renaming by remember { mutableStateOf(false) }
    var changing by remember { mutableStateOf(false) }
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val same = stringResource(Res.string.customize_same_as_every)
            RowLookControls(
                display.takeIf { own }, base = display,
                first = { FilterChip(selected = !own, onClick = { if (own) scope.state.choose(same) { user -> clearRowLooks(user, setOf(row.key)) } }, label = { Text(same) }) },
            ) { d, name -> scope.state.choose(name, alone) { vm.save(row, d)?.join() } }
        }
        if (!display.cardsHidden || own) {
            val look = RowPick.matching(display)?.label?.text() ?: display.styleLabel.text()
            if (scope.prefs.rowLook?.normalized() != display || scope.rowLooks.isNotEmpty()) Way(stringResource(Res.string.customize_every_row_from_one)) { everyRow(display, look, null) }
        }
        if (entry != null) {
            val moved = stringResource(Res.string.customize_moved, row.title.text())
            Way(stringResource(Res.string.customize_sheet_move_up)) { scope.state.choose(moved, picked = false) { vm.move(entry.id, -1)?.join() } }
            Way(stringResource(Res.string.customize_sheet_move_down)) { scope.state.choose(moved, picked = false) { vm.move(entry.id, 1)?.join() } }
            Way(stringResource(Res.string.customize_sheet_rename)) { renaming = true }
            if (entry.isCustom) Way(stringResource(Res.string.page_editor_change_contents), detail = rowKind(entry, empty = false)) { changing = true }
            val switched = stringResource(if (entry.hidden) Res.string.customize_shown_again else Res.string.customize_hidden, row.title.text())
            // Back to the list of rows, with Undo there.
            Way(stringResource(if (entry.hidden) Res.string.customize_show_row else Res.string.customize_sheet_hide_row)) { scope.state.back(); scope.state.choose(switched, picked = false) { vm.setHidden(entry.id, !entry.hidden)?.join() } }
            val deleted = stringResource(Res.string.customize_row_deleted, row.title.text())
            if (entry.isCustom) Way(stringResource(Res.string.page_editor_delete_row)) { scope.state.back(); scope.state.choose(deleted, picked = false) { vm.remove(entry.id)?.join() } }
        }
    }
    val called = row.title.text()
    if (changing && entry != null) RowBuilderDialog(scope.actions, panel.libraryId, initial = entry.source, initialTitle = entry.title, onSave = { source, title ->
        changing = false
        scope.state.choose(title ?: called, picked = false) { vm.replace(entry.copy(source = source, title = title ?: entry.title))?.join() }
    }, onDismiss = { changing = false })
    if (renaming && entry != null) {
        val title = vm.titleOf(entry).text()
        var name by remember(title) { mutableStateOf(title) }
        RavenDialog(
            onDismissRequest = { renaming = false },
            title = { Text(stringResource(Res.string.customize_sheet_rename_row)) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { renaming = false; scope.state.choose(name, picked = false) { vm.rename(entry.id, name)?.join() } }) { Text(stringResource(Res.string.customize_sheet_save)) } },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}

/** Asks before a change that replaces what the user set up. */
@Composable
private fun Ask(title: String, body: String, use: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = RavenDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) }, text = { Text(body) },
    confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(use) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
)
