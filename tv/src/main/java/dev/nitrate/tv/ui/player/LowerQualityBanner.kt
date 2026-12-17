package dev.nitrate.tv.ui.player

import dev.nitrate.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R

/**
 * It kept buffering, or the file outruns this device's network ([headline], e.g. "Peaks at 130 Mbps ·
 * network about 94"): "Lower the quality" in the action corner, taking focus ([takeFocus]) so one OK
 * plays on from here at [toBps] (this title only); Back puts it aside.
 */
@Composable
fun LowerQualityBanner(toBps: Int, takeFocus: Boolean, onLower: () -> Unit, modifier: Modifier = Modifier, headline: String = stringResource(R.string.lower_quality_banner_buffering)) {
    val focus = rememberPromptFocus(toBps, takeFocus)
    Row(
        modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(start = 24.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(headline, style = MaterialTheme.typography.titleMedium, color = Color.White)
        Spacer(Modifier.width(18.dp))
        Button(onClick = onLower, modifier = focus.modifier) {
            Text(stringResource(R.string.lower_quality_banner_lower, dev.nitrate.core.playback.formatBitrate(toBps).text()))
        }
    }
}

/**
 * A skip in a file that can't be skipped through (no index where the player looks): "Repackage" in
 * the action corner, taking focus ([takeFocus]) so one OK has the server pass the same picture and
 * sound on in a stream that can be skipped (this title only); Back puts it aside.
 */
@Composable
fun RepackageBanner(takeFocus: Boolean, onRepackage: () -> Unit, modifier: Modifier = Modifier) {
    val focus = rememberPromptFocus("repackage", takeFocus)
    Row(
        modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(start = 24.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.lower_quality_banner_cannot_skip), style = MaterialTheme.typography.titleMedium, color = Color.White)
        Spacer(Modifier.width(18.dp))
        Button(onClick = onRepackage, modifier = focus.modifier) {
            Text(stringResource(R.string.lower_quality_banner_repackage))
        }
    }
}

/**
 * The picture plainly stuttering in a picture decoded here ([dev.nitrate.core.playback.StutterOffer]):
 * why, then "Convert this time" and the lasting fix ("Always convert H.264 4:2:2 and 4:4:4"), in the
 * action corner, taking focus ([takeFocus]) on the first; Back puts it aside for this title.
 */
@Composable
fun StutterBanner(offer: dev.nitrate.core.playback.StutterOffer, takeFocus: Boolean, onFix: (dev.nitrate.core.playback.PlaybackFix) -> Unit, modifier: Modifier = Modifier) {
    val focus = rememberPromptFocus(offer, takeFocus)
    Row(
        modifier.clip(androidx.tv.material3.MaterialTheme.shapes.large).background(androidx.tv.material3.MaterialTheme.colorScheme.background.copy(alpha = 0.9f)).padding(start = 24.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(offer.headline.text(), style = MaterialTheme.typography.titleMedium, color = Color.White, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(18.dp))
        Button(onClick = { onFix(offer.now) }, modifier = focus.modifier) { Text(offer.now.label.text()) }
        offer.always?.let { always ->
            Spacer(Modifier.width(10.dp))
            Button(onClick = { onFix(always) }) { Text(always.label.text()) }
        }
    }
}
