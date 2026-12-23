package dev.nitrate.tv.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.SoundDescriptions
import dev.nitrate.core.playback.SpeakerNames
import dev.nitrate.core.playback.StyledSubtitles
import dev.nitrate.core.playback.SubtitleBackground
import dev.nitrate.core.playback.SubtitleEdge
import dev.nitrate.core.playback.SubtitleFont
import dev.nitrate.core.playback.SubtitleKind
import dev.nitrate.core.playback.SubtitleLook
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.playback.sample
import dev.nitrate.core.playback.styledFiles
import dev.nitrate.core.playback.withStyledFiles
import dev.nitrate.showviews.look.SubtitleSampleView
import dev.nitrate.tv.R

/** A choice in a [ChoiceDialog]: its name, a line about it, and the typeface to show the name in. */
private class Choice(val label: String, val detail: String? = null, val font: FontFamily? = null)

/** A subtitle typeface's files among the app's assets, for showing it on this page; null when it has none of its own. */
@Composable
private fun subtitleFont(font: SubtitleFont?): FontFamily? {
    val assets = LocalContext.current.assets
    return remember(font) {
        val files = font?.files.orEmpty().takeIf { it.size == 2 } ?: return@remember null
        fun face(name: String, style: FontStyle) = androidx.compose.ui.text.font.Font("${SubtitleFont.FOLDER}/$name", assets, style = style)
        runCatching { FontFamily(face(files[0], FontStyle.Normal), face(files[1], FontStyle.Italic)) }.getOrNull()
    }
}

/** The sample beside the page's settings, following each change as it's made. */
@Composable
internal fun SubtitleSampleCard(style: SubtitleStyle, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SubtitleSampleView(style, subtitleFont(style.sample().font))
        Text(stringResource(R.string.subtitle_settings_sample_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A line whose press opens its choices in a list, each said in full, rather than stepping through them. */
@Composable
private fun PickRow(label: String, options: List<Choice>, chosen: Int, note: String? = null, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    // What's chosen sits under the name: beside the sample there's no room for the longer ones on its right.
    ListItem(
        selected = false,
        onClick = { open = true },
        modifier = modifier,
        headlineContent = { Text(label) },
        supportingContent = {
            Column {
                Text(options[chosen].label, style = MaterialTheme.typography.bodyMedium, color = dev.nitrate.tv.ui.theme.accentText(), fontFamily = options[chosen].font)
                note?.let { Text(it) }
            }
        },
        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) ChoiceDialog(label, options, chosen, { open = false }) { open = false; onPick(it) }
}

@Composable
private fun ChoiceDialog(title: String, options: List<Choice>, chosen: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val focus = remember { FocusRequester() }
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss, width = 480) {
        Text(title, style = MaterialTheme.typography.headlineSmall)
        options.forEachIndexed { i, o ->
            ListItem(
                selected = i == chosen,
                onClick = { onPick(i) },
                headlineContent = { Text(o.label, fontFamily = o.font) },
                supportingContent = o.detail?.let { { Text(it) } },
                trailingContent = if (i == chosen) ({ Text("✓", color = dev.nitrate.tv.ui.theme.accentText()) }) else null,
                modifier = if (i == chosen) Modifier.focusRequester(focus) else Modifier,
            )
        }
        LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    }
}

/** The subtitle look, its choices each with what it does; also the first-run setup's. */
@Composable
internal fun SubtitleLookRow(st: SubtitleStyle, note: String?, modifier: Modifier = Modifier, change: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    PickRow(
        stringResource(R.string.subtitle_settings_look),
        SubtitleLook.entries.map { look ->
            when (look) {
                SubtitleLook.SMART -> Choice(stringResource(R.string.subtitle_look_smart), stringResource(R.string.subtitle_look_smart_detail))
                SubtitleLook.FILE -> Choice(stringResource(R.string.subtitle_look_file), stringResource(R.string.subtitle_look_file_detail))
                SubtitleLook.MINE -> Choice(stringResource(R.string.subtitle_look_mine), stringResource(R.string.subtitle_look_mine_detail))
                SubtitleLook.SMART_MINE -> Choice(stringResource(R.string.subtitle_look_smart_mine), stringResource(R.string.subtitle_look_smart_mine_detail))
            }
        },
        st.look.ordinal, note, modifier,
    ) { i -> change { it.copy(look = SubtitleLook.entries[i]) } }
}

@Composable
internal fun SubtitleSizeRow(st: SubtitleStyle, change: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    ChoiceRow(stringResource(R.string.playback_settings_sub_size), "${(st.scale * 100).toInt()}%", null) {
        change { val list = SubtitleStyle.SCALES; it.copy(scale = list[(list.indexOf(it.scale) + 1).mod(list.size)]) }
    }
}

@Composable
internal fun SubtitleColourRow(st: SubtitleStyle, change: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    ChoiceRow(stringResource(R.string.playback_settings_sub_colour), SubtitleStyle.COLORS.firstOrNull { it.first == st.textColor }?.second?.text() ?: stringResource(R.string.playback_settings_sub_custom), null) {
        change { val list = SubtitleStyle.COLORS.map { c -> c.first }; it.copy(textColor = list[(list.indexOf(it.textColor) + 1).mod(list.size)]) }
    }
}

/** Settings → Subtitles: the look first, as it decides how the rest apply, then the text and its place, then the smart looks' own choices. */
internal fun LazyListScope.subtitlesPage(
    settings: PlaybackSettings,
    update: ((PlaybackSettings) -> PlaybackSettings) -> Unit,
    first: FocusRequester,
) {
    val st = settings.subtitleStyle
    fun change(f: (SubtitleStyle) -> SubtitleStyle) = update { it.copy(subtitleStyle = f(it.subtitleStyle)) }
    item(key = "look") {
        SubtitleLookRow(st, stringResource(R.string.subtitle_settings_look_note), Modifier.focusRequester(first), ::change)
    }
    item(key = "styled") {
        // My style only covers styled files by itself; the choice is then for shows given another look in the player.
        val covered = st.look == SubtitleLook.MINE && settings.styledFiles != StyledSubtitles.EXACT
        PickRow(
            stringResource(R.string.playback_settings_sub_styled),
            StyledSubtitles.entries.map { Choice(it.label.text(), it.detail.text()) },
            settings.styledFiles.ordinal,
            stringResource(if (covered) R.string.subtitle_settings_styled_covered else R.string.subtitle_settings_styled_note),
        ) { i -> update { it.withStyledFiles(StyledSubtitles.entries[i]) } }
    }
    section(R.string.subtitle_settings_text)
    item(key = "size") {
        SubtitleSizeRow(st, ::change)
    }
    item(key = "colour") {
        SubtitleColourRow(st, ::change)
    }
    item(key = "background") {
        ChoiceRow(stringResource(R.string.playback_settings_sub_background), st.background.label.text(), null) {
            change { it.copy(background = SubtitleBackground.entries[(it.background.ordinal + 1) % SubtitleBackground.entries.size]) }
        }
    }
    item(key = "edges") {
        ChoiceRow(stringResource(R.string.playback_settings_sub_edges), st.edge.label.text(), null) {
            change { it.copy(edge = SubtitleEdge.entries[(it.edge.ordinal + 1) % SubtitleEdge.entries.size]) }
        }
    }
    section(R.string.subtitle_settings_position)
    item(key = "height") {
        val heights = listOf(0.02f, 0.05f, 0.08f, 0.12f, 0.18f)
        ChoiceRow(stringResource(R.string.playback_settings_sub_height), "${(st.bottomMargin * 100).toInt()}%", null) {
            change { it.copy(bottomMargin = heights.firstOrNull { h -> h > it.bottomMargin + 0.001f } ?: heights.first()) }
        }
    }
    item(key = "bars") {
        ToggleRow(stringResource(R.string.playback_settings_sub_in_bars), st.inBars, stringResource(R.string.playback_settings_sub_in_bars_note)) { v -> change { it.copy(inBars = v) } }
    }
    section(R.string.subtitle_look_smart, R.string.subtitle_settings_smart_note)
    item(key = "font") {
        PickRow(stringResource(R.string.subtitle_settings_font), SubtitleFont.entries.map { Choice(stringResource(fontName(it)), font = subtitleFont(it)) }, st.font.ordinal) { i ->
            change { it.copy(font = SubtitleFont.entries[i]) }
        }
    }
    item(key = "sounds") {
        val names = SoundDescriptions.entries.map {
            when (it) {
                SoundDescriptions.AUTO -> R.string.subtitle_sounds_auto
                SoundDescriptions.SHOW -> R.string.subtitle_sounds_show
                SoundDescriptions.DIM -> R.string.subtitle_sounds_dim
                SoundDescriptions.HIDE -> R.string.subtitle_sounds_hide
            }
        }
        PickRow(stringResource(R.string.subtitle_settings_sounds), names.map { Choice(stringResource(it)) }, st.sounds.ordinal) { i -> change { it.copy(sounds = SoundDescriptions.entries[i]) } }
    }
    item(key = "speakers") {
        ToggleRow(stringResource(R.string.subtitle_settings_speakers), st.speakers != SpeakerNames.HIDE, null) { v ->
            change { it.copy(speakers = if (v) SpeakerNames.SHOW else SpeakerNames.HIDE) }
        }
    }
}

/** Advanced: the subtitle kinds the server draws into the picture. Styled files have their own choice in Subtitles. */
internal fun LazyListScope.burnInSettings(settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit) {
    section(R.string.playback_settings_burn_in, R.string.playback_settings_burn_in_detail)
    SubtitleKind.entries.filter { it != SubtitleKind.ASS }.forEach { kind ->
        item(key = "burn-${kind.id}") {
            ToggleRow(kind.label, kind.id in settings.burnInSubtitles, null) { on ->
                update { it.copy(burnInSubtitles = if (on) it.burnInSubtitles + kind.id else it.burnInSubtitles - kind.id) }
            }
        }
    }
}

/** A subtitle typeface's name on screen. */
private fun fontName(font: SubtitleFont): Int = when (font) {
    SubtitleFont.AUTO -> R.string.subtitle_font_auto
    SubtitleFont.SANS -> R.string.subtitle_font_sans
    SubtitleFont.SERIF -> R.string.subtitle_font_serif
    SubtitleFont.PERIOD -> R.string.subtitle_font_period
    SubtitleFont.TECHNICAL -> R.string.subtitle_font_technical
    SubtitleFont.ROUNDED -> R.string.subtitle_font_rounded
    SubtitleFont.CONDENSED -> R.string.subtitle_font_condensed
    SubtitleFont.TYPEWRITER -> R.string.subtitle_font_typewriter
}
