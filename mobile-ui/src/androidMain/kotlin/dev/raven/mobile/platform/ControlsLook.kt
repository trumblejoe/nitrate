package dev.raven.mobile.platform

import android.content.res.ColorStateList
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.DefaultTimeBar
import androidx.media3.ui.PlayerView
import dev.raven.mobile.ui.LocalDisplayPrefs
import dev.raven.mobile.ui.playerAccent
import dev.raven.mobile.ui.scrim
import dev.raven.showviews.look.LookColours
import dev.raven.showviews.look.cardMark

/** The theme, as Media3's own controls (play, skip, the seek bar) take it; the same as `PlayerChrome`'s buttons. */
internal data class ControlsLook(val glass: Int, val edge: Int, val edgeDp: Int, val cornerDp: Int?, val accent: Int, val shade: Int, val clear: Int)

@Composable
internal fun rememberControlsLook(): ControlsLook {
    val tokens = LocalDisplayPrefs.current.appTheme.darkTokens
    val mark = cardMark(tokens)
    val edged = mark.restFrameWidth > 0.dp
    return ControlsLook(
        glass = LookColours.ButtonGlass.toArgb(),
        edge = (if (edged) mark.restFrameColor else Color.White.copy(alpha = 0.16f)).toArgb(),
        edgeDp = if (edged) 2 else 1,
        // As pillShape(): round where the theme is round.
        cornerDp = tokens.cornerSmall.takeIf { it < 8 },
        accent = playerAccent().toArgb(),
        shade = scrim(0.9f).toArgb(),
        clear = scrim(0f).toArgb(),
    )
}

/** Puts [look] on the player's controls; nothing while it's the one they have (this runs on every update). */
@OptIn(UnstableApi::class)
internal fun PlayerView.applyLook(look: ControlsLook) {
    val before = getTag(R_LOOK) as? ControlsLook
    if (before == look) return
    setTag(R_LOOK, look)
    findViewById<DefaultTimeBar>(androidx.media3.ui.R.id.exo_progress)?.apply {
        setPlayedColor(look.accent)
        setScrubberColor(look.accent)
        setBufferedColor(0x73FFFFFF)
        setUnplayedColor(0x4DFFFFFF)
    }
    // Only the accent moved (it follows the title's colour): the buttons don't have it.
    if (before != null && before.copy(accent = look.accent) == look) return
    // Shaded only where the controls sit, not the whole picture.
    findViewById<View>(androidx.media3.ui.R.id.exo_controls_background)?.background =
        GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(look.shade, look.clear, look.clear))
    findViewById<View>(androidx.media3.ui.R.id.exo_bottom_bar)?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
    listOf(
        androidx.media3.ui.R.id.exo_prev, androidx.media3.ui.R.id.exo_rew_with_amount, androidx.media3.ui.R.id.exo_play_pause,
        androidx.media3.ui.R.id.exo_ffwd_with_amount, androidx.media3.ui.R.id.exo_next,
    ).forEach { id -> findViewById<View>(id)?.glass(look) }
}

/** Dark glass under what the button already draws behind itself (its press, or its arrow for the two with seconds in them). */
private fun View.glass(look: ControlsLook) {
    val density = resources.displayMetrics.density
    val own = getTag(R_OWN) as? Drawable ?: background?.also { setTag(R_OWN, it) }
    val size = layoutParams.height
    val glass = GradientDrawable().apply {
        setColor(look.glass)
        cornerRadius = look.cornerDp?.let { it * density } ?: (size / 2f)
        setStroke((look.edgeDp * density).toInt().coerceAtLeast(1), ColorStateList.valueOf(look.edge))
    }
    val padding = intArrayOf(paddingLeft, paddingTop, paddingRight, paddingBottom)
    // A tint there would paint the glass too; the arrows are white already.
    backgroundTintList = null
    background = LayerDrawable(listOfNotNull(glass, own).toTypedArray())
    setPadding(padding[0], padding[1], padding[2], padding[3])
}

private val R_LOOK = androidx.media3.ui.R.id.exo_controls_background
private val R_OWN = androidx.media3.ui.R.id.exo_content_frame
