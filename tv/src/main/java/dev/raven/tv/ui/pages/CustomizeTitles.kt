package dev.raven.tv.ui.pages

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import dev.raven.android.words.text
import dev.raven.core.details.DetailsLook
import dev.raven.core.details.DetailsPageKind
import dev.raven.core.details.DetailsPart
import dev.raven.core.details.DetailsPreset
import dev.raven.core.details.DetailsStyle
import dev.raven.core.details.DetailsTitleStyle
import dev.raven.core.details.DetailsTop
import dev.raven.core.details.DetailsTouch
import dev.raven.core.details.ResumeStyle
import dev.raven.core.pages.DetailsLayout
import dev.raven.core.pages.DisplayPrefs
import dev.raven.core.pages.InformationLevel
import dev.raven.core.pages.PageKeys
import dev.raven.core.pages.SeasonLayout
import dev.raven.core.pages.ShowLayout
import dev.raven.core.pages.StyleSetting
import dev.raven.core.settings.SettingsPlace
import dev.raven.core.themes.TitleThemes
import dev.raven.tv.R
import dev.raven.tv.ui.components.LocalDisplayPrefs

/*
 * Customize on a film's, show's, season's or episode's page (More → Customize this page): the same panel and the same
 * questions as every page, asked about these pages. They share one look, so there is no "Applies to".
 */

/** Holds the Customize panel for a title's page: the page shows the choice in focus, made smaller beside the panel. */
@Composable
fun TitlePageFrame(content: @Composable () -> Unit) {
    val stored = LocalDisplayPrefs.current
    val customize = remember { CustomizeHost() }
    customize.preview.Settle(stored)
    val prefs = customize.preview.on(stored)
    CustomizeLayer(customize, PageKeys.DETAILS)
    CompositionLocalProvider(LocalDisplayPrefs provides prefs, LocalCustomizeHost provides customize) {
        dev.raven.tv.ui.theme.RavenTheme {
            BesideCustomize(customize.request != null) {
                Box(Modifier.fillMaxSize().then(if (customize.request != null) Modifier.background(MaterialTheme.colorScheme.background) else Modifier)) { content() }
            }
        }
    }
}

/** A title to show Customize on when it's opened from elsewhere: the newest film, else show, this profile may see; null without one. */
internal suspend fun titleToCustomize(container: dev.raven.android.AppContainer): dev.raven.core.model.MediaItem? =
    listOf(dev.raven.core.model.ItemKind.MOVIE, dev.raven.core.model.ItemKind.SERIES).firstNotNullOfOrNull { kind ->
        runCatching { container.server.queryItems(dev.raven.core.pages.ItemQuery(types = listOf(kind), limit = 12)) }.getOrDefault(emptyList())
            .firstOrNull { !container.family.isLocked(it) }
    }

/** What a question is about on these pages, where that isn't what it's about elsewhere. */
internal fun titleAbout(question: CustomizeQuestion): Int = when (question) {
    CustomizeQuestion.LAYOUT -> R.string.customize_titles_layout_about
    CustomizeQuestion.INFORMATION -> R.string.customize_titles_information_about
    CustomizeQuestion.ATMOSPHERE -> R.string.customize_titles_atmosphere_about
    else -> question.about
}

/** What a question is set to; null where it's several things. */
@Composable
internal fun titleValue(prefs: DisplayPrefs, question: CustomizeQuestion): String? = when (question) {
    CustomizeQuestion.LAYOUT -> DetailsLook.matching(prefs.detailsStyle)?.label?.text() ?: stringResource(R.string.customize_panel_your_own)
    CustomizeQuestion.INFORMATION -> DetailsPreset.matching(prefs.detailsOff)?.label?.text() ?: stringResource(R.string.customize_panel_your_own)
    else -> null
}

/** Whether these pages are laid out some other way than the style has them. */
internal fun titleLayoutChanged(prefs: DisplayPrefs): Boolean {
    val style = prefs.style?.settings ?: return false
    return listOf(StyleSetting.DETAILS_LOOK, StyleSetting.DETAILS_LAYOUT, StyleSetting.SHOW_LAYOUT, StyleSetting.SEASON_LAYOUT).any { it.read(prefs) != it.read(style) }
}

internal fun LazyListScope.titleQuestion(scope: CustomizeScope, place: CustomizePlace, first: FocusRequester) = item(key = "title-${place.question}-${place.fine}") {
    when (place.question) {
        CustomizeQuestion.LAYOUT -> if (place.fine) TitleLayoutFine(scope, first) else TitleLayout(scope, first)
        CustomizeQuestion.INFORMATION -> if (place.fine) TitleInformationFine(scope, first) else TitleInformation(scope, first)
        else -> TitleAtmosphere(scope, first)
    }
}

@Composable
private fun TitleLayout(scope: CustomizeScope, first: FocusRequester) {
    val prefs = scope.prefs
    val current = DetailsLook.matching(prefs.detailsStyle)
    val own = if (current == null) listOf(Choice<DetailsLook?>(null, stringResource(R.string.customize_panel_your_own), stringResource(R.string.customize_layout_own_detail))) else emptyList()
    Column {
        ChoiceList(
            own + DetailsLook.entries.map { Choice<DetailsLook?>(it, it.label.text(), it.detail.text()) }, current, scope.start(first),
            onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> p.copy(detailsStyle = it.style) } }) },
        ) { l -> if (l != null) scope.save { it.copy(detailsStyle = l.style) } }
        ChoiceLine(
            stringResource(R.string.pages_season_layout), SeasonLayout.entries.map { Choice(it, it.label.text(), it.detail.text()) }, prefs.seasonLayout, Modifier.padding(top = 8.dp),
            changed = prefs.style?.let { it.settings.seasonLayout != prefs.seasonLayout } == true,
            onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> p.copy(seasonLayout = it) } }) },
        ) { l -> scope.save { it.copy(seasonLayout = l) } }
        FineTune(scope, CustomizeQuestion.LAYOUT, first, if (prefs.detailsStyle.classic) R.string.customize_titles_layout_fine_classic else R.string.customize_titles_layout_fine)
    }
}

/** Each part of the look; Classic has arrangements of its own instead. */
@Composable
private fun TitleLayoutFine(scope: CustomizeScope, first: FocusRequester) {
    val prefs = scope.prefs
    val style = prefs.detailsStyle
    val styles = prefs.style?.settings
    Column {
        if (style.classic) {
            ChoiceLine(
                stringResource(R.string.customize_titles_page), DetailsLayout.entries.map { Choice(it, it.label.text(), it.detail.text()) }, prefs.detailsLayout, Modifier.focusRequester(first),
                changed = styles != null && styles.detailsLayout != prefs.detailsLayout,
                onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> p.copy(detailsLayout = it) } }) },
            ) { l -> scope.save { it.copy(detailsLayout = l) } }
            ChoiceLine(
                stringResource(R.string.pages_show_layout), ShowLayout.entries.map { Choice(it, it.label.text(), it.detail.text()) }, prefs.showLayout,
                changed = styles != null && styles.showLayout != prefs.showLayout,
                onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> p.copy(showLayout = it) } }) },
            ) { l -> scope.save { it.copy(showLayout = l) } }
            return@Column
        }
        val theirs = styles?.detailsStyle?.takeIf { !it.classic }
        @Composable
        fun <T> part(label: Int, choices: List<Choice<T>>, read: (DetailsStyle) -> T, modifier: Modifier = Modifier, set: DetailsStyle.(T) -> DetailsStyle) = ChoiceLine(
            stringResource(label), choices, read(style), modifier, changed = theirs != null && read(theirs) != read(style),
            onTry = { v -> scope.tryOut(v?.let { { p: DisplayPrefs -> p.copy(detailsStyle = p.detailsStyle.set(it)) } }) },
        ) { v -> scope.save { it.copy(detailsStyle = it.detailsStyle.set(v)) } }
        part(R.string.pages_look_top, (DetailsTop.entries - DetailsTop.CLASSIC).map { Choice(it, it.label.text(), it.detail.text()) }, { it.top }, Modifier.focusRequester(first)) { copy(top = it) }
        part(R.string.pages_look_title, DetailsTitleStyle.entries.map { Choice(it, it.label.text(), it.detail.text()) }, { it.title }) { copy(title = it) }
        part(R.string.pages_look_play, ResumeStyle.entries.map { Choice(it, it.label.text(), it.detail.text()) }, { it.resume }) { copy(resume = it) }
        Heading(stringResource(R.string.customize_titles_extras))
        DetailsTouch.entries.forEach { touch ->
            Switched(touch.label.text(), style.has(touch), detail = touch.detail.text()) { scope.save { it.copy(detailsStyle = it.detailsStyle.toggled(touch)) } }
        }
    }
}

@Composable
private fun TitleInformation(scope: CustomizeScope, first: FocusRequester) {
    val prefs = scope.prefs
    val current = DetailsPreset.matching(prefs.detailsOff)
    val own = if (current == null) listOf(Choice<DetailsPreset?>(null, stringResource(R.string.customize_panel_your_own), stringResource(R.string.customize_titles_information_own))) else emptyList()
    val level = InformationLevel.matching(prefs)
    Column {
        ChoiceList(
            own + DetailsPreset.entries.map { Choice<DetailsPreset?>(it, it.label.text(), stringResource(presetDetail(it))) }, current, scope.start(first),
            onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> p.copy(detailsOff = it.off) } }) },
        ) { l -> if (l != null) scope.save { it.copy(detailsOff = l.off) } }
        ChoiceLine(
            stringResource(R.string.customize_titles_facts), InformationLevel.entries.map { Choice(it, it.label.text(), it.detail.text()) }, level, Modifier.padding(top = 8.dp),
            shown = if (level == null) stringResource(R.string.customize_panel_your_own) else null,
            onTry = { l -> scope.tryOut(l?.let { { p: DisplayPrefs -> it.apply(p) } }) },
        ) { l -> scope.save { l.apply(it) } }
        FineTune(scope, CustomizeQuestion.INFORMATION, first, R.string.customize_titles_information_fine)
    }
}

private fun presetDetail(preset: DetailsPreset): Int = when (preset) {
    DetailsPreset.MINIMAL -> R.string.customize_titles_minimal
    DetailsPreset.STANDARD -> R.string.customize_titles_standard
    DetailsPreset.EVERYTHING -> R.string.customize_titles_everything
}

/** Each part of these pages, those of the page showing first, then the facts every page shares. */
@Composable
private fun TitleInformationFine(scope: CustomizeScope, first: FocusRequester) {
    val prefs = scope.prefs
    val here = scope.titlePage
    Column {
        var focus: FocusRequester? = first
        DetailsPageKind.entries.sortedByDescending { it == here }.forEach { kind ->
            Heading(kind.label.text())
            DetailsPart.entries.filter { it.page == kind }.forEach { part ->
                Switched(part.label.text(), prefs.shows(part), focus?.let { Modifier.focusRequester(it) } ?: Modifier, detail = part.detail.text()) {
                    scope.save { p -> p.copy(detailsOff = if (p.shows(part)) p.detailsOff + part else p.detailsOff - part) }
                }
                focus = null
            }
        }
        Heading(stringResource(R.string.customize_titles_facts))
        shownToggles().forEach { (label, get, set) -> Switched(label, get(prefs)) { scope.save { set(it, !get(it)) } } }
    }
}

/** What moves and plays on these pages. Page themes and backgrounds aren't drawn on them: the title's own artwork is. */
@Composable
private fun TitleAtmosphere(scope: CustomizeScope, first: FocusRequester) {
    val prefs = scope.prefs
    Column {
        Switched(stringResource(R.string.pages_theme_music), prefs.themeMusic ?: true, Modifier.focusRequester(first)) { scope.save { it.copy(themeMusic = !(it.themeMusic ?: true)) } }
        Switched(stringResource(R.string.pages_theme_videos), prefs.themeVideos, detail = stringResource(R.string.pages_theme_videos_detail)) { scope.save { it.copy(themeVideos = !it.themeVideos) } }
        Switched(stringResource(R.string.customize_title_themes), TitleThemes.on(prefs, PageKeys.DETAILS), detail = stringResource(R.string.customize_titles_themes_detail)) {
            scope.save { TitleThemes.set(it, PageKeys.DETAILS, !TitleThemes.on(it, PageKeys.DETAILS)) }
        }
        val openSettings = LocalOpenSettings.current
        if (openSettings != null) Way(stringResource(R.string.customize_fine_tune), detail = stringResource(R.string.customize_atmosphere_fine)) { scope.onClose(); openSettings(SettingsPlace.DISPLAY_EFFECTS) }
    }
}
