package dev.nitrate.tv.ui.player

import dev.nitrate.tv.ui.lists.TakeFocus
import dev.nitrate.android.words.text
import androidx.compose.ui.res.stringResource
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.fadingEdges

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.playback.infoSections
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.PlayMethod

/**
 * What the player is actually doing, and why: on the left the file, the server's decision and the
 * picture's path (HDR, display, smoothness, subtitles); on the right the sound's path.
 */
@Composable
fun PlaybackInfoPanel(
    plan: PlaybackPlan,
    videoDecoder: String?,
    audioDecoder: String?,
    modifier: Modifier = Modifier,
    audio: dev.nitrate.core.playback.AudioPath? = null,
    video: dev.nitrate.core.playback.VideoPath? = null,
    quality: dev.nitrate.core.playback.QualityDecision? = null,
    trail: dev.nitrate.core.playback.PlaybackTrail? = null,
    /** The live channel levels, under the audio's rows (while playing only). */
    meters: (@Composable () -> Unit)? = null,
) {
    val scroll = rememberLazyListState()
    val scrolls by remember { derivedStateOf { scroll.canScrollForward || scroll.canScrollBackward } }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    // Fits the screen whatever the notes: the panel scrolls (▲▼, as it has focus) rather than run off it.
    Column(
        modifier
            .fillMaxWidth()
            .heightIn(max = 492.dp)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f), androidx.tv.material3.MaterialTheme.shapes.medium)
            .focusRequester(focus)
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> { scope.launch { scroll.animateScrollBy(140f) }; true }
                    Key.DirectionUp -> { scope.launch { scroll.animateScrollBy(-140f) }; true }
                    // Nothing to move to sideways: keep focus here.
                    Key.DirectionLeft, Key.DirectionRight -> true
                    else -> false
                }
            }
            .focusable()
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
            Text(stringResource(R.string.playback_info_panel_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text(if (scrolls) stringResource(R.string.playback_info_panel_hint_scroll) else stringResource(R.string.playback_info_panel_hint), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // A list, so the path is only built once it's scrolled to: the whole page at once held a Fire TV up for over a second.
        LazyColumn(Modifier.fadingEdges(scroll), scroll, verticalArrangement = Arrangement.spacedBy(20.dp)) {
        item { Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                // In the order the picture travels: the file, the server, this device, the screen.
                val sections = remember(plan, videoDecoder, audioDecoder, audio?.delivery, quality, video) {
                    plan.infoSections(videoDecoder, audioDecoder, soundPassedThrough = audio?.delivery == dev.nitrate.core.playback.AudioDelivery.BITSTREAM, quality = quality, video = video)
                }
                sections.forEach { section ->
                    Text(section.title.text(), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
                    InfoRows(section.rows)
                }
            }
            val sound = audio?.rows().orEmpty()
            if (sound.isNotEmpty()) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.playback_info_panel_audio), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
                InfoRows(sound)
                meters?.invoke()
            }
        } }
        // Every decision from the file to what left the device, and who made it.
        trail?.let {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.playback_info_panel_path), style = MaterialTheme.typography.titleLarge)
                    TrailSummary(it)
                }
            }
            items(it.pairs()) { pair -> TrailPair(pair) }
        }
        }
    }
    TakeFocus(focus)
}

@Composable
private fun InfoRows(rows: List<Pair<dev.nitrate.core.words.Words, dev.nitrate.core.words.Words>>) {
    for ((label, value) in rows) {
        Row {
            Text(label.text(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(120.dp))
            Text(value.text(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), color = if (label.key.endsWith("_note")) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        }
    }
}


/**
 * The player's Info, reading what changes while it's open (the picture's path every second, the
 * decision trail every 2 seconds, the audio and quality) here rather than in the player's own body:
 * an update then rebuilds only this panel, not the whole player under it.
 */
@Composable
internal fun LivePlaybackInfoPanel(
    session: dev.nitrate.android.playback.PlaybackSession,
    capabilities: dev.nitrate.core.playback.DeviceCapabilities?,
    plan: PlaybackPlan,
    videoDecoder: String?,
    audioDecoder: String?,
    modifier: Modifier = Modifier,
) {
    val audio by session.audioPath.collectAsState()
    val quality by session.quality.collectAsState()
    val video by androidx.compose.runtime.produceState<dev.nitrate.core.playback.VideoPath?>(null, session) {
        session.videoPath().distinctUntilChanged().collect { value = it }
    }
    val trail by androidx.compose.runtime.produceState<dev.nitrate.core.playback.PlaybackTrail?>(null, session, capabilities) {
        val caps = capabilities ?: return@produceState
        while (true) {
            session.trail(caps)?.let { if (it != value) value = it }
            kotlinx.coroutines.delay(2_000)
        }
    }
    PlaybackInfoPanel(plan, videoDecoder, audioDecoder, modifier, audio = audio, quality = quality, video = video, trail = trail) {
        dev.nitrate.showviews.LiveChannelMeters(
            session.channelMeters::levels, { session.channelMeters.listening = it }, channelMeterStyle(),
            channels = audio.outChannels, untouched = audio.delivery == dev.nitrate.core.playback.AudioDelivery.BITSTREAM,
        )
    }
}

/** The channel levels in the panel's own type and colours. */
@Composable
internal fun channelMeterStyle() = dev.nitrate.showviews.MeterStyle(
    title = MaterialTheme.typography.titleMedium.copy(color = MaterialTheme.colorScheme.onSurface),
    label = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
    value = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
    bar = MaterialTheme.colorScheme.primary,
    track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
    peak = MaterialTheme.colorScheme.onSurface,
    labelWidth = 120.dp,
)
