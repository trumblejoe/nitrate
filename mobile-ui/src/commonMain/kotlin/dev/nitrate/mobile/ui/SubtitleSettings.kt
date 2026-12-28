@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.android.words.text
import dev.nitrate.core.playback.PlaybackSettings
import dev.nitrate.core.playback.SoundDescriptions
import dev.nitrate.core.playback.SpeakerNames
import dev.nitrate.core.playback.StyledSubtitles
import dev.nitrate.core.playback.SubtitleBackground
import dev.nitrate.core.playback.SubtitleEdge
import dev.nitrate.core.playback.SubtitleFont
import dev.nitrate.core.playback.SubtitleLook
import dev.nitrate.core.playback.SubtitleStyle
import dev.nitrate.core.playback.sample
import dev.nitrate.core.playback.styledFiles
import dev.nitrate.core.playback.withStyledFiles
import dev.nitrate.mobile.platform.subtitleFont
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.showviews.look.SubtitleSampleView
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

/**
 * Settings → Subtitles: a sample that stays in view as the page scrolls, then the look first (it
 * decides how the rest apply), the text and its place, and the smart looks' own choices.
 */
internal fun LazyListScope.subtitleSettings(settings: PlaybackSettings, update: ((PlaybackSettings) -> PlaybackSettings) -> Unit) {
    val style = settings.subtitleStyle
    fun change(f: (SubtitleStyle) -> SubtitleStyle) = update { it.copy(subtitleStyle = f(it.subtitleStyle)) }
    stickyHeader(key = "subtitle-sample") {
        Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 8.dp), Alignment.Center) {
            SubtitleSampleView(style, subtitleFont(style.sample().font), Modifier.widthIn(max = 420.dp).clip(MaterialTheme.shapes.medium))
        }
    }
    item(key = "subtitle-look") {
        Group {
            ChoiceLine(stringResource(Res.string.subtitle_settings_look), looks.map { it.first to stringResource(it.second) }, style.look) { look -> change { it.copy(look = look) } }
            Note(looks.first { it.first == style.look }.third)
            Note(Res.string.subtitle_settings_look_note)
            ChoiceLine(stringResource(Res.string.settings_pages_subtitle_styled), StyledSubtitles.entries.map { it to it.label.text() }, settings.styledFiles) { choice -> update { it.withStyledFiles(choice) } }
            // My style only covers styled files by itself; the choice is then for shows given another look in the player.
            val covered = style.look == SubtitleLook.MINE && settings.styledFiles != StyledSubtitles.EXACT
            Note(if (covered) Res.string.subtitle_settings_styled_covered else Res.string.subtitle_settings_styled_note)
        }
    }
    item(key = "subtitle-text") {
        Group {
            Section(Res.string.subtitle_settings_text)
            SizeAndColour(style, ::change)
            SettingLines {
                ChoiceLine(stringResource(Res.string.settings_pages_subtitle_background), SubtitleBackground.entries.map { it to it.label.text() }, style.background) { b -> change { it.copy(background = b) } }
                ChoiceLine(stringResource(Res.string.settings_pages_subtitle_edges), SubtitleEdge.entries.map { it to it.label.text() }, style.edge) { e -> change { it.copy(edge = e) } }
            }
        }
    }
    item(key = "subtitle-position") {
        Group {
            Section(Res.string.subtitle_settings_position)
            Heading(Res.string.settings_pages_subtitle_height)
            androidx.compose.material3.Slider(value = style.bottomMargin, onValueChange = { v -> change { it.copy(bottomMargin = v) } }, valueRange = 0f..0.3f)
        }
        Toggle(stringResource(Res.string.settings_pages_subtitle_in_bars), stringResource(Res.string.settings_pages_subtitle_in_bars_note), style.inBars) { v -> change { it.copy(inBars = v) } }
    }
    item(key = "subtitle-smart") {
        Group {
            Section(Res.string.subtitle_look_smart)
            Note(Res.string.subtitle_settings_smart_note)
            SettingLines {
                // Each typeface's name in itself.
                SettingLine(stringResource(Res.string.subtitle_settings_font), stringResource(fonts.first { it.first == style.font }.second)) { close ->
                    fonts.forEach { (font, name) -> OptionLine(stringResource(name), style.font == font, subtitleFont(font)) { change { it.copy(font = font) }; close() } }
                }
                ChoiceLine(stringResource(Res.string.subtitle_settings_sounds), sounds.map { it.first to stringResource(it.second) }, style.sounds) { v -> change { it.copy(sounds = v) } }
            }
        }
        Toggle(stringResource(Res.string.subtitle_settings_speakers), null, style.speakers != SpeakerNames.HIDE) { v ->
            change { it.copy(speakers = if (v) SpeakerNames.SHOW else SpeakerNames.HIDE) }
        }
    }
}

/** The three choices the first-run setup offers, under the sample: look, size and colour. */
@Composable
internal fun SubtitleBasics(style: SubtitleStyle, change: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    SubtitleSampleView(style, subtitleFont(style.sample().font), Modifier.widthIn(max = 420.dp).clip(MaterialTheme.shapes.medium))
    ChoiceLine(stringResource(Res.string.subtitle_settings_look), looks.map { it.first to stringResource(it.second) }, style.look) { look -> change { it.copy(look = look) } }
    Note(looks.first { it.first == style.look }.third)
    SizeAndColour(style, change)
}

@Composable
private fun SizeAndColour(style: SubtitleStyle, change: ((SubtitleStyle) -> SubtitleStyle) -> Unit) {
    ChoiceLine(stringResource(Res.string.settings_pages_subtitle_size), SubtitleStyle.SCALES.map { it to "${(it * 100).toInt()}%" }, style.scale, none = "${(style.scale * 100).toInt()}%") { sc -> change { it.copy(scale = sc) } }
    Heading(Res.string.settings_pages_subtitle_colour)
    Chips(
        SubtitleStyle.COLORS, { it.first == style.textColor }, { it.second.text() },
        icon = { Box(Modifier.size(12.dp).clip(CircleShape).background(Color(it.first))) },
    ) { (c) -> change { it.copy(textColor = c) } }
}

private val looks = listOf(
    Triple(SubtitleLook.SMART, Res.string.subtitle_look_smart, Res.string.subtitle_look_smart_detail),
    Triple(SubtitleLook.FILE, Res.string.subtitle_look_file, Res.string.subtitle_look_file_detail),
    Triple(SubtitleLook.MINE, Res.string.subtitle_look_mine, Res.string.subtitle_look_mine_detail),
    Triple(SubtitleLook.SMART_MINE, Res.string.subtitle_look_smart_mine, Res.string.subtitle_look_smart_mine_detail),
)

private val fonts = listOf(
    SubtitleFont.AUTO to Res.string.subtitle_font_auto,
    SubtitleFont.SANS to Res.string.subtitle_font_sans,
    SubtitleFont.SERIF to Res.string.subtitle_font_serif,
    SubtitleFont.PERIOD to Res.string.subtitle_font_period,
    SubtitleFont.TECHNICAL to Res.string.subtitle_font_technical,
    SubtitleFont.ROUNDED to Res.string.subtitle_font_rounded,
    SubtitleFont.CONDENSED to Res.string.subtitle_font_condensed,
    SubtitleFont.TYPEWRITER to Res.string.subtitle_font_typewriter,
)

private val sounds = listOf(
    SoundDescriptions.AUTO to Res.string.subtitle_sounds_auto,
    SoundDescriptions.SHOW to Res.string.subtitle_sounds_show,
    SoundDescriptions.DIM to Res.string.subtitle_sounds_dim,
    SoundDescriptions.HIDE to Res.string.subtitle_sounds_hide,
)

@Composable
private fun Group(content: @Composable () -> Unit) =
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun Section(title: StringResource) =
    Text(stringResource(title), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)

@Composable
private fun Heading(title: StringResource) = Text(stringResource(title), style = MaterialTheme.typography.titleSmall)

@Composable
private fun Note(words: StringResource) = Text(stringResource(words), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun <T> Chips(all: List<T>, chosen: (T) -> Boolean, label: @Composable (T) -> String, icon: (@Composable (T) -> Unit)? = null, onPick: (T) -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        all.forEach { v -> FilterChip(selected = chosen(v), onClick = { onPick(v) }, label = { Text(label(v)) }, leadingIcon = icon?.let { { it(v) } }) }
    }
