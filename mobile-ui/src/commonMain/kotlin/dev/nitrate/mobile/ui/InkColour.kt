package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.core.rows.InkPalette
import dev.nitrate.core.rows.InkTint
import dev.nitrate.core.rows.RowDisplay
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.ink_colour_accent
import dev.nitrate.mobile.ui.res.ink_colour_brightness
import dev.nitrate.mobile.ui.res.ink_colour_brightness_value
import dev.nitrate.mobile.ui.res.ink_colour_custom
import dev.nitrate.mobile.ui.res.ink_colour_done
import dev.nitrate.mobile.ui.res.ink_colour_hue
import dev.nitrate.mobile.ui.res.ink_colour_smart
import dev.nitrate.mobile.ui.res.ink_colour_smart_detail
import dev.nitrate.mobile.ui.res.ink_colour_title
import dev.nitrate.mobile.ui.res.ink_colour_your_own
import org.jetbrains.compose.resources.stringResource

/** What a row's ink colour is called in menus. */
@Composable
fun RowDisplay.inkColourLabel(): String = when (inkTint) {
    InkTint.SMART -> stringResource(Res.string.ink_colour_smart)
    InkTint.ACCENT -> stringResource(Res.string.ink_colour_accent)
    InkTint.CUSTOM -> InkPalette.SWATCHES.firstOrNull { it.second == inkArgb }?.first?.text() ?: stringResource(Res.string.ink_colour_custom)
}

/**
 * Chooses how a Cressida row's ink is coloured: Smart (picked per card so it doesn't clash with
 * the artwork), the accent, or a colour of your own from swatches or the hue and brightness sliders.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InkColourDialog(display: RowDisplay, onSave: (RowDisplay) -> Unit, onDismiss: () -> Unit) {
    var tint by remember { mutableStateOf(display.inkTint) }
    var argb by remember { mutableStateOf(display.inkArgb) }
    var hue by remember { mutableFloatStateOf(InkPalette.hue(display.inkArgb).toFloat()) }
    var light by remember { mutableFloatStateOf(0.9f) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.ink_colour_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    InkTint.entries.forEach { t -> FilterChip(tint == t, { tint = t }, label = { Text(t.label.text()) }) }
                }
                when (tint) {
                    InkTint.SMART -> Text(stringResource(Res.string.ink_colour_smart_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    InkTint.ACCENT -> Unit
                    InkTint.CUSTOM -> {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            InkPalette.SWATCHES.forEach { (name, colour) ->
                                Box(
                                    Modifier.size(34.dp).clip(CircleShape).background(Color(colour.toInt()))
                                        .border(if (argb == colour) 3.dp else 1.dp, if (argb == colour) Color.White else Color.White.copy(alpha = 0.25f), CircleShape)
                                        .pressable({ argb = colour; hue = InkPalette.hue(colour).toFloat() })
                                        .labelled(name.text()),
                                )
                            }
                        }
                        Text(stringResource(Res.string.ink_colour_your_own), style = MaterialTheme.typography.labelLarge)
                        // The sliders' tracks are the colours themselves (the hues, then dark to bright), the thumb
                        // a white ring on them: no accent-coloured track sitting apart from what it picks.
                        ColourSlider(hue, { hue = it; argb = InkPalette.hsv(it.toDouble(), 0.6, light.toDouble()) }, 0f..359f,
                            Brush.horizontalGradient((0..6).map { Color(InkPalette.hsv(it * 60.0 % 360, 0.6, 0.95).toInt()) }),
                            stringResource(Res.string.ink_colour_hue, hue.toInt()))
                        Text(stringResource(Res.string.ink_colour_brightness), style = MaterialTheme.typography.labelMedium)
                        ColourSlider(light, { light = it; argb = InkPalette.hsv(hue.toDouble(), 0.6, it.toDouble()) }, 0.15f..1f,
                            Brush.horizontalGradient(listOf(Color(InkPalette.hsv(hue.toDouble(), 0.6, 0.15).toInt()), Color(InkPalette.hsv(hue.toDouble(), 0.6, 1.0).toInt()))),
                            stringResource(Res.string.ink_colour_brightness_value, (light * 100).toInt()))
                        Box(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(8.dp)).background(Color(argb.toInt())))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(display.copy(inkTint = tint, inkArgb = argb)) }) { Text(stringResource(Res.string.ink_colour_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}


/** A slider drawn on its own colours: [track] behind it, a white ring for the thumb; [said] for screen readers. */
@Composable
private fun ColourSlider(value: Float, onChange: (Float) -> Unit, range: ClosedFloatingPointRange<Float>, track: Brush, said: String) {
    Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(12.dp).clip(RoundedCornerShape(6.dp)).background(track))
        Slider(
            value, onChange, valueRange = range,
            colors = androidx.compose.material3.SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().semantics { stateDescription = said },
        )
    }
}
