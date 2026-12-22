package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.nitrate.android.nowMs
import dev.nitrate.android.words.text
import dev.nitrate.core.model.formatClock
import dev.nitrate.core.recap.CatchUp
import dev.nitrate.core.recap.CatchUps
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.catch_up_screen_earlier
import dev.nitrate.mobile.ui.res.catch_up_screen_later
import dev.nitrate.mobile.ui.res.catch_up_screen_line
import dev.nitrate.mobile.ui.res.catch_up_screen_no_pictures
import dev.nitrate.mobile.ui.res.catch_up_screen_nothing
import dev.nitrate.mobile.ui.res.catch_up_screen_picture
import dev.nitrate.mobile.ui.res.catch_up_screen_picture_line
import dev.nitrate.mobile.ui.res.catch_up_screen_play
import dev.nitrate.mobile.ui.res.catch_up_screen_watch_from
import dev.nitrate.showviews.CatchUpPicture
import dev.nitrate.showviews.rememberCatchUp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/**
 * Catch up: pictures from what was last watched, each with what's said there (core `recap/CatchUp`),
 * swiped through, tapped in the strip or stepped with the arrows. It opens on the last one. "Watch from
 * here" plays from the picture in front, unreported; Play carries on with the next one.
 */
@Composable
fun CatchUpScreen(actions: AppActions) {
    val ask = actions.container.catchUpAsk
    if (ask == null) {
        LaunchedEffect(Unit) { actions.nav.popBackStack() }
        return
    }
    fun play() {
        actions.nav.popBackStack()
        // It came up as this was being played: straight on. From a page's More: played as from there.
        if (ask.checked) actions.nav.navigate(PlayerRoute(ask.next.id)) else {
            ask.playlistId?.let { actions.container.playlists.startedFrom(it, ask.next.id) }
            actions.play(ask.next.copy(playlistId = ask.playlistId ?: ask.next.playlistId), false)
        }
    }
    val found by produceState<Result<CatchUp?>?>(null, ask) { value = runCatching { actions.container.catchUp(ask) } }
    val catchUp = found?.getOrNull()
    ReadableWidth(Dp(900f)) {
        if (catchUp != null) Pages(actions, catchUp, ::play)
        else Column(Modifier.fillMaxSize().padding(horizontal = ScreenPadding, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom)) {
            if (found != null) Text(stringResource(Res.string.catch_up_screen_nothing), style = MaterialTheme.typography.bodyLarge)
            PillButton(stringResource(Res.string.catch_up_screen_play, CatchUps.short(ask.next).text()), Icons.Default.PlayArrow, primary = true, onClick = ::play, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun Pages(actions: AppActions, catchUp: CatchUp, onPlay: () -> Unit) {
    val server = actions.server
    val state = rememberCatchUp(server, catchUp)
    val reel = state.reel
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().fadingScroll().padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(catchUp.heading.text(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = ScreenPadding))
        if (catchUp.titles.size > 1) Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            catchUp.titles.forEachIndexed { i, title ->
                FilterChip(selected = i == state.title, onClick = { state.choose(i) }, label = { Text(CatchUps.tab(catchUp.titles, title).text(), maxLines = 1) })
            }
        }
        if (reel != null && reel.moments.isNotEmpty()) androidx.compose.runtime.key(reel.title) {
            val pager = rememberPagerState(initialPage = state.at) { reel.moments.size }
            val strip = rememberLazyListState(initialFirstVisibleItemIndex = state.at)
            LaunchedEffect(pager.currentPage) {
                state.go(pager.currentPage)
                // The picture in front kept in the strip's sight, with the ones before it.
                strip.animateScrollToItem((pager.currentPage - 1).coerceAtLeast(0))
            }
            fun show(i: Int) { scope.launch { pager.animateScrollToPage(i.coerceIn(0, reel.moments.lastIndex)) } }
            HorizontalPager(pager, Modifier.fillMaxWidth().aspectRatio(16f / 9f), key = { reel.moments[it].atMs }) { i ->
                CatchUpPicture(server, reel, reel.moments[i], Modifier.fillMaxSize().background(Color.Black), large = i == pager.settledPage, contentScale = androidx.compose.ui.layout.ContentScale.Fit)
            }
            LazyRow(state = strip, contentPadding = PaddingValues(horizontal = ScreenPadding), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(reel.moments, key = { _, m -> m.atMs }) { i, m ->
                    val at = formatClock(m.atMs)
                    val spoken = m.line?.let { stringResource(Res.string.catch_up_screen_picture_line, at, it) } ?: stringResource(Res.string.catch_up_screen_picture, at)
                    val shape = RoundedCornerShape(8.dp)
                    CatchUpPicture(
                        server, reel, m,
                        Modifier.width(112.dp).aspectRatio(16f / 9f).clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
                            .then(if (i == state.at) Modifier.border(3.dp, accentColor(), shape) else Modifier)
                            .pressable({ show(i) }).semantics { contentDescription = spoken },
                    )
                }
            }
            val moment = state.moment
            // As tall for a short line as a long one, so the buttons stay where they are.
            Column(Modifier.padding(horizontal = ScreenPadding).heightIn(min = 124.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                moment?.line?.let { Text(stringResource(Res.string.catch_up_screen_line, it), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold) }
                if (moment != null) Text(CatchUps.facts(reel.title, moment, nowMs()).text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                RoundAction(Icons.AutoMirrored.Filled.KeyboardArrowLeft, stringResource(Res.string.catch_up_screen_earlier), iconOnly = true, onClick = { show(pager.currentPage - 1) })
                RoundAction(Icons.AutoMirrored.Filled.KeyboardArrowRight, stringResource(Res.string.catch_up_screen_later), iconOnly = true, onClick = { show(pager.currentPage + 1) })
            }
        } else Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Color.Black), Alignment.Center) {
            if (state.nothing) Text(stringResource(Res.string.catch_up_screen_no_pictures), color = Color.White)
        }
        Column(Modifier.padding(horizontal = ScreenPadding), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(stringResource(Res.string.catch_up_screen_play, CatchUps.short(catchUp.next).text()), Icons.Default.PlayArrow, primary = true, onClick = onPlay, modifier = Modifier.fillMaxWidth())
            val moment = state.moment
            if (reel != null && moment != null) PillButton(
                stringResource(Res.string.catch_up_screen_watch_from), null, primary = false,
                onClick = { actions.nav.navigate(PlayerRoute(reel.title.item.id, startMs = moment.playFromMs, clipEndMs = reel.endMs)) },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
