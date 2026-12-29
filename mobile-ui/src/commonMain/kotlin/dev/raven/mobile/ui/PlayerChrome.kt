package dev.raven.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.raven.core.companion.TimelineChat
import dev.raven.core.partners.WithChip
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.player_screen_audio
import dev.raven.mobile.ui.res.player_screen_back
import dev.raven.mobile.ui.res.player_screen_chapters
import dev.raven.mobile.ui.res.player_screen_hide_lyrics
import dev.raven.mobile.ui.res.player_screen_info
import dev.raven.mobile.ui.res.player_screen_lyrics
import dev.raven.mobile.ui.res.player_screen_more
import dev.raven.mobile.ui.res.player_screen_subtitles
import dev.raven.mobile.ui.res.player_tools
import dev.raven.mobile.ui.res.player_tools_write
import dev.raven.mobile.ui.res.problem_reports_open
import dev.raven.showviews.look.LookColours
import dev.raven.showviews.look.cardMark
import org.jetbrains.compose.resources.stringResource

/*
 * What the phone's, the iPhone's and the PC's players share of their controls: dark glass in the
 * theme's own shape and edge, as the TV's player has (tv PlayerControls), over a fade in its ground.
 */

/** A player button's edge: Poster board's line, else a hairline that keeps the glass apart from a dark picture. */
@Composable
internal fun Modifier.playerGlass(): Modifier {
    val shape = pillShape()
    val mark = cardMark(LocalDisplayPrefs.current.appTheme.darkTokens)
    val edged = mark.restFrameWidth > 0.dp
    return clip(shape).background(LookColours.ButtonGlass)
        .border(if (edged) 2.dp else 1.dp, if (edged) mark.restFrameColor else Color.White.copy(alpha = 0.16f), shape)
}

/** A named player button. */
@Composable
internal fun PlayerPill(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier.height(PLAYER_BUTTON).playerGlass()
            .then(if (enabled) Modifier.pressable(onClick) else Modifier.semantics { disabled() })
            .padding(horizontal = 14.dp),
        Alignment.Center,
    ) {
        Text(label, color = Color.White.copy(alpha = if (enabled) 1f else 0.55f), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** A player button known by its mark (Back, More, Play), its name spoken. */
@Composable
internal fun PlayerMark(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, size: Dp = PLAYER_BUTTON) {
    Box(
        modifier.size(size).playerGlass()
            .then(if (enabled) Modifier.pressable(onClick) else Modifier.semantics { disabled() })
            .semantics { contentDescription = label },
        Alignment.Center,
    ) { Icon(icon, null, tint = Color.White.copy(alpha = if (enabled) 1f else 0.55f), modifier = Modifier.size(size * 0.55f)) }
}

/** The fade behind the player's controls, in the theme's dark ground: darkest at the edge they sit on. */
@Composable
internal fun playerFade(top: Boolean): Brush =
    if (top) Brush.verticalGradient(listOf(scrim(0.8f), scrim(0f))) else Brush.verticalGradient(listOf(scrim(0f), scrim(0.9f)))

/** The accent over a picture: the title's colour, else the theme's own for a dark page, whatever the page is. */
@Composable
internal fun playerAccent(): Color =
    LocalDisplayPrefs.current.fixedAccent ?: LocalArtworkTint.current ?: Color(LocalDisplayPrefs.current.appTheme.darkTokens.accent)

/** The timeline and volume in the title's (or the theme's) accent. */
@Composable
internal fun playerSliderColors() = SliderDefaults.colors(
    thumbColor = playerAccent(), activeTrackColor = playerAccent(), inactiveTrackColor = Color.White.copy(alpha = 0.3f),
)

/**
 * The top of the players: Back, the title, then what's changed while watching: who it counts for,
 * the chat, Lyrics, Chapters, Audio, Subtitles and More. Playback info, Write and Send a report are
 * in More ([PlayerTools]). Where the title would have no room beside them (a phone held upright, a
 * small window) the buttons have a line of their own, which slides.
 */
@Composable
fun PlayerTopBar(
    title: String,
    sub: String?,
    easy: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    withChip: WithChip? = null,
    onGroup: () -> Unit = {},
    chat: TimelineChat? = null,
    onChat: () -> Unit = {},
    /** Whether the lyrics show (null: this has none). */
    lyricsShown: Boolean? = null,
    onLyrics: () -> Unit = {},
    /** How it plays is known: until then the menus wait, greyed. */
    ready: Boolean = true,
    onChapters: (() -> Unit)? = null,
    onAudio: (() -> Unit)? = null,
    onSubtitles: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    /** Only where it couldn't start, so More can't be opened. */
    onReport: (() -> Unit)? = null,
) {
    val buttons: @Composable RowScope.() -> Unit = {
        GroupButton(withChip, easy, onOpen = onGroup)
        if (chat != null && !easy) ChatButton(chat, onOpen = onChat)
        if (lyricsShown != null) PlayerPill(stringResource(if (lyricsShown) Res.string.player_screen_hide_lyrics else Res.string.player_screen_lyrics), onLyrics)
        onChapters?.let { PlayerPill(stringResource(Res.string.player_screen_chapters), it) }
        onAudio?.let { PlayerPill(stringResource(Res.string.player_screen_audio), it, enabled = ready) }
        onSubtitles?.let { PlayerPill(stringResource(Res.string.player_screen_subtitles), it, enabled = ready) }
        if (onReport != null) PlayerPill(stringResource(Res.string.problem_reports_open), onReport)
        else onMore?.let { PlayerMark(Icons.Default.MoreVert, stringResource(Res.string.player_screen_more), it, enabled = ready) }
    }
    val words: @Composable (Modifier) -> Unit = { m ->
        Column(m) {
            Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            sub?.takeIf { it.isNotEmpty() }?.let { Text(it, color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    BoxWithConstraints(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        val narrow = maxWidth < 720.dp
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PlayerMark(Icons.AutoMirrored.Filled.ArrowBack, stringResource(Res.string.player_screen_back), onBack)
                words(Modifier.weight(1f))
                if (!narrow) Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = buttons,
                )
            }
            if (narrow) Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = buttons,
            )
        }
    }
}

/** More's first line: what used to stand in the player's row ([onInfo] null: More shows it itself). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerTools(onInfo: (() -> Unit)?, onWrite: (() -> Unit)?, onReport: (() -> Unit)?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(Res.string.player_tools), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            onInfo?.let { AssistChip(onClick = it, label = { Text(stringResource(Res.string.player_screen_info)) }) }
            onWrite?.let { AssistChip(onClick = it, label = { Text(stringResource(Res.string.player_tools_write)) }) }
            onReport?.let { AssistChip(onClick = it, label = { Text(stringResource(Res.string.problem_reports_open)) }) }
        }
    }
}

/** Every player button's height: a finger's width, the same as the pages' own. */
internal val PLAYER_BUTTON = 44.dp
