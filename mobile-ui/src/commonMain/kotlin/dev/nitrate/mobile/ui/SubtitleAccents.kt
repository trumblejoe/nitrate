package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import dev.nitrate.core.playback.SubtitleAccent
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.subtitle_accent_amber
import dev.nitrate.mobile.ui.res.subtitle_accent_auto
import dev.nitrate.mobile.ui.res.subtitle_accent_ember
import dev.nitrate.mobile.ui.res.subtitle_accent_green
import dev.nitrate.mobile.ui.res.subtitle_accent_ivory
import dev.nitrate.mobile.ui.res.subtitle_accent_note
import dev.nitrate.mobile.ui.res.subtitle_accent_rose
import dev.nitrate.mobile.ui.res.subtitle_accent_sky
import dev.nitrate.mobile.ui.res.subtitle_accent_teal
import dev.nitrate.mobile.ui.res.subtitle_accent_title
import dev.nitrate.mobile.ui.res.subtitle_accent_violet
import dev.nitrate.mobile.ui.res.subtitle_look_household
import dev.nitrate.mobile.ui.res.subtitle_look_note
import org.jetbrains.compose.resources.stringResource

/**
 * The colour for a show's foreign lines and songs in Smart styling (stage 4): From the artwork, or
 * one of [SubtitleAccent]'s, each chip with a sample and its name. Every player's More (phone,
 * Windows, iPhone).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SubtitleAccentChoice(accent: Long?, onAccent: (Long?) -> Unit) {
    val now = SubtitleAccent.of(accent)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.subtitle_accent_title), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf<SubtitleAccent?>(null) + SubtitleAccent.entries).forEach { a ->
                FilterChip(
                    selected = now == a,
                    onClick = { onAccent(a?.argb) },
                    label = { Text(accentName(a)) },
                    leadingIcon = { AccentDot(a) },
                )
            }
        }
        Text(stringResource(Res.string.subtitle_accent_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The note under the look chips: where the look applies, or that it is the household's. */
@Composable
fun SubtitleLookNote(fromHousehold: Boolean) {
    Text(
        stringResource(if (fromHousehold) Res.string.subtitle_look_household else Res.string.subtitle_look_note),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun AccentDot(accent: SubtitleAccent?) {
    Box(
        Modifier.size(16.dp).clip(CircleShape).background(
            if (accent == null) Brush.linearGradient(listOf(Color(0xFFFFE9B0), Color(0xFF8CCBFF))) else SolidColor(Color(accent.argb.toInt())),
        ),
    )
}

/** A subtitle colour's name, from the strings file. */
@Composable
fun accentName(accent: SubtitleAccent?): String = stringResource(
    when (accent) {
        null -> Res.string.subtitle_accent_auto
        SubtitleAccent.AMBER -> Res.string.subtitle_accent_amber
        SubtitleAccent.EMBER -> Res.string.subtitle_accent_ember
        SubtitleAccent.ROSE -> Res.string.subtitle_accent_rose
        SubtitleAccent.VIOLET -> Res.string.subtitle_accent_violet
        SubtitleAccent.SKY -> Res.string.subtitle_accent_sky
        SubtitleAccent.TEAL -> Res.string.subtitle_accent_teal
        SubtitleAccent.GREEN -> Res.string.subtitle_accent_green
        SubtitleAccent.IVORY -> Res.string.subtitle_accent_ivory
    },
)
