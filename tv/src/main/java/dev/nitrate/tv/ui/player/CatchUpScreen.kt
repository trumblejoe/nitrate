package dev.nitrate.tv.ui.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.android.words.text
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.recap.CatchUp
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.showviews.CatchUpPicture
import dev.nitrate.showviews.rememberCatchUp
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay

/** Opens Catch up for the title about to be played, from a details page's More (null: not offered there). */
val LocalOpenCatchUp = androidx.compose.runtime.staticCompositionLocalOf<((dev.nitrate.core.model.MediaItem) -> Unit)?> { null }

/**
 * Catch up on TV: pictures from what was last watched, filling the screen, each with what's said there
 * (core `recap/CatchUp`). It opens on the last one with the strip focused: Left goes back through them,
 * OK plays from the picture in front; Down is Play, which carries on with the next one.
 */
@Composable
fun CatchUpScreen(container: AppContainer, onPlay: (AppContainer.CatchUpAsk) -> Unit, onWatchFrom: (itemId: String, startMs: Long, endMs: Long) -> Unit, onBack: () -> Unit) {
    val ask = container.catchUpAsk
    if (ask == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    val found by produceState<Result<CatchUp?>?>(null, ask) { value = runCatching { container.catchUp(ask) } }
    val catchUp = found?.getOrNull()
    if (catchUp != null) Pages(container, catchUp, { onPlay(ask) }, onWatchFrom)
    else Column(Modifier.fillMaxSize().padding(58.dp), verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.Bottom)) {
        if (found != null) Text(stringResource(R.string.catch_up_nothing), style = MaterialTheme.typography.titleLarge)
        PlayButton(CatchUps.short(ask.next).text()) { onPlay(ask) }
    }
}

@Composable
private fun PlayButton(name: String, takeFocus: Boolean = true, focus: FocusRequester = remember { FocusRequester() }, onClick: () -> Unit) {
    Button(onClick = onClick, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.catch_up_play, name)) }
    LaunchedEffect(takeFocus) { if (takeFocus) { delay(60); runCatching { focus.requestFocus() } } }
}

@Composable
private fun Pages(container: AppContainer, catchUp: CatchUp, onPlay: () -> Unit, onWatchFrom: (String, Long, Long) -> Unit) {
    val server = container.server
    val state = rememberCatchUp(server, catchUp)
    val reel = state.reel
    val moment = state.moment
    val front = remember { FocusRequester() }
    val play = remember { FocusRequester() }
    val strip = rememberLazyListState()
    // The strip has taken focus once; choosing another title keeps it on the titles.
    var opened by remember { mutableStateOf(false) }
    LaunchedEffect(reel?.title) {
        if (reel == null || reel.moments.isEmpty()) return@LaunchedEffect
        strip.scrollToItem(state.at)
        if (opened) return@LaunchedEffect
        for (wait in longArrayOf(16, 60, 150, 300)) {
            delay(wait)
            if (runCatching { front.requestFocus() }.isSuccess) { opened = true; break }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (reel != null && moment != null) CatchUpPicture(server, reel, moment, Modifier.fillMaxSize(), large = true)
        Box(Modifier.fillMaxWidth().height(150.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(400.dp).background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.72f), 1f to Color.Black.copy(alpha = 0.94f))))
        Row(Modifier.fillMaxWidth().padding(horizontal = 58.dp, vertical = 32.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(catchUp.heading.text(), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 24.dp))
            if (catchUp.titles.size > 1) Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                catchUp.titles.forEachIndexed { i, title ->
                    FilterChip(selected = i == state.title, onClick = { state.choose(i) }) {
                        Text(CatchUps.tab(catchUp.titles, title).text(), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.padding(horizontal = 58.dp).fillMaxWidth(0.8f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                moment?.line?.let { Text(stringResource(R.string.catch_up_line, it), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                if (reel != null && moment != null) Text(CatchUps.facts(reel.title, moment, System.currentTimeMillis()).text(), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (state.nothing) Text(stringResource(R.string.catch_up_no_pictures), style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            // As tall while the pictures are being found, so nothing jumps as they come.
            Box(Modifier.fillMaxWidth().height(if (state.nothing) 0.dp else 84.dp)) {
                if (reel != null) LazyRow(
                    Modifier.fillMaxWidth().focusRestorer(front), state = strip,
                    contentPadding = PaddingValues(horizontal = 58.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(reel.moments, key = { _, m -> m.atMs }) { i, m ->
                        val at = formatClock(m.atMs)
                        val spoken = m.line?.let { stringResource(R.string.catch_up_picture_line, at, it) } ?: stringResource(R.string.catch_up_picture, at)
                        Card(
                            onClick = { onWatchFrom(reel.title.item.id, m.playFromMs, reel.endMs) },
                            // Plain white: over a picture that fills the screen, the theme's own mark can get lost.
                            border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp))),
                            // Down is Play from any picture, not whichever button is nearest.
                            modifier = Modifier.width(128.dp).height(72.dp).focusProperties { down = play }.then(if (i == state.at) Modifier.focusRequester(front) else Modifier)
                                .onFocusChanged { if (it.isFocused) state.go(i) }.semantics { contentDescription = spoken },
                        ) { CatchUpPicture(server, reel, m, Modifier.fillMaxSize()) }
                    }
                }
            }
            Row(Modifier.padding(horizontal = 58.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // Nothing to flip through: Play is where focus goes.
                PlayButton(CatchUps.short(catchUp.next).text(), takeFocus = state.nothing, focus = play, onClick = onPlay)
                if (reel != null && moment != null) OutlinedButton(onClick = { onWatchFrom(reel.title.item.id, moment.playFromMs, reel.endMs) }) { Text(stringResource(R.string.catch_up_watch_from)) }
            }
        }
    }
}

/** "Last watched 6 weeks ago · Catch up" in the action corner as something starts after a break; it goes away by itself. */
@Composable
fun CatchUpBanner(offer: AppContainer.CatchUpOffer, takeFocus: Boolean, onCatchUp: () -> Unit, onFocus: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val focus = rememberPromptFocus(offer, takeFocus)
    Row(
        modifier.background(MaterialTheme.colorScheme.background.copy(alpha = 0.9f), MaterialTheme.shapes.large).padding(start = 24.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.catch_up_last_watched, CatchUps.since(offer.lastWatchedMs, System.currentTimeMillis()).text()), style = MaterialTheme.typography.titleMedium, color = Color.White)
        Button(onClick = onCatchUp, modifier = focus.modifier.onFocusChanged { onFocus(it.isFocused) }) { Text(stringResource(R.string.catch_up)) }
    }
}
