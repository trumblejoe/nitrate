package dev.nitrate.tv.ui.family

import dev.nitrate.android.words.text
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.family.ChildTime
import dev.nitrate.android.family.FamilyLock
import dev.nitrate.core.family.ScreenTime
import dev.nitrate.core.family.StopReason
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.lists.TvDialog
import dev.nitrate.tv.ui.profiles.PinPad

/**
 * A child's profile on this TV (`ChildTime`): the quiet note ten minutes before, the wind-down's
 * dimming, "That's all for tonight" (with "One more" when allowed), the goodnight screen and "Ask a
 * grown-up" (the parent PIN, then more time). Place once, above everything.
 */
@Composable
fun ChildTimeHost(child: ChildTime, family: FamilyLock, onHome: Boolean = false) {
    val state by child.state.collectAsState()
    val ask by child.asking.collectAsState()
    val s = state
    // The wind-down: the whole screen a little darker, nothing to focus or press.
    if (s != null && s.brightness < 1f) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - s.brightness)))
    }
    if (s != null && onHome && !s.status.warn) HomeCorner(s)
    if (s != null && s.status.warn) WarnNote(s)
    if (s != null && s.goodnight && ask == null) Goodnight(s, onAsk = child::askGrownUp)
    ask?.let { AskGrownUp(child, family, it) }
    val leaving by child.leaving.collectAsState()
    if (leaving != null) PinPad(stringResource(R.string.child_time_host_parent_pin), check = family::checkParent, onDone = { child.leaveAnswered(true) }, onDismiss = { child.leaveAnswered(false) }, tryAgainAt = family.tryAgainAt)
}

/** On Home: the time left today and tonight's bedtime, in the bottom corner (nothing to press). */
@Composable
internal fun HomeCorner(s: ChildTime.State) {
    val label = ScreenTime.homeLabel(s.limits, s.status)?.text() ?: return
    Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp), contentAlignment = Alignment.BottomEnd) {
        Text(
            label, style = MaterialTheme.typography.labelLarge, color = Color(0xFFF5B942),
            modifier = Modifier.background(dev.nitrate.tv.ui.theme.scrim(0.8f), dev.nitrate.tv.ui.theme.pillShape()).padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

/** "Bedtime in 10 minutes": for ten seconds, each time it starts to apply. */
@Composable
internal fun WarnNote(s: ChildTime.State) {
    var shown by remember(s.key, s.day.day, s.status.reason) { mutableStateOf(true) }
    LaunchedEffect(shown) { if (shown) { kotlinx.coroutines.delay(10_000); shown = false } }
    if (!shown) return
    val minutes = s.status.minutesToStop ?: return
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.TopEnd) {
        Column(
            Modifier.widthIn(max = 420.dp).background(dev.nitrate.tv.ui.theme.scrim(0.93f), androidx.tv.material3.MaterialTheme.shapes.medium).padding(horizontal = 20.dp, vertical = 14.dp),
        ) {
            Text(if (s.status.reason == StopReason.BEDTIME) pluralStringResource(R.plurals.child_time_host_bedtime_in, minutes, minutes) else pluralStringResource(R.plurals.child_time_host_minutes_left, minutes, minutes),
                style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(stringResource(R.string.child_time_host_last_one), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB9C0D6))
        }
    }
}

/** The goodnight screen: until wake-up (or more time), only "Ask a grown-up" can be pressed. */
@Composable
internal fun Goodnight(s: ChildTime.State, onAsk: () -> Unit) {
    val focus = remember { FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = {}, properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = false, decorFitsSystemWindows = false)) {
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0xFF1D2547), Color(0xFF070912)), radius = 1600f))) {
            Moon(Modifier.align(Alignment.TopEnd).padding(top = 90.dp, end = 180.dp).size(120.dp))
            Column(Modifier.align(Alignment.CenterStart).padding(start = 120.dp)) {
                val bedtime = s.status.reason == StopReason.BEDTIME
                Text(if (bedtime) stringResource(R.string.child_time_host_goodnight_name, s.name) else stringResource(R.string.child_time_host_all_for_today_name, s.name), style = MaterialTheme.typography.displaySmall, color = Color.White)
                Text(if (bedtime) stringResource(R.string.child_time_host_see_you_morning, ScreenTime.clockLabel(s.limits.wakeUp).text()) else stringResource(R.string.child_time_host_see_you_tomorrow),
                    style = MaterialTheme.typography.titleMedium, color = Color(0xFFB9C0D6), modifier = Modifier.padding(top = 8.dp, bottom = 24.dp))
                Button(onClick = onAsk, modifier = Modifier.focusRequester(focus)) { Text(stringResource(R.string.child_time_host_ask_grown_up)) }
            }
        }
    }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(60); runCatching { focus.requestFocus() } }
}

@Composable
private fun Moon(modifier: Modifier) {
    Canvas(modifier) {
        drawCircle(Color(0xFFF5B942))
        drawCircle(Color(0xFF141B37), radius = size.minDimension * 0.44f, center = Offset(size.width * 0.68f, size.height * 0.38f))
    }
}

/** "That's all for tonight": One more (when offered), Ask a grown-up, Goodnight; then the PIN and how much more. */
@Composable
internal fun AskGrownUp(child: ChildTime, family: FamilyLock, ask: ChildTime.Ask) {
    var step by remember(ask) { mutableStateOf("ask") }
    val first = remember(ask, step) { FocusRequester() }
    when (step) {
        "ask" -> TvDialog({ child.decline(ask) }) {
            val bedtime = ask.state.status.reason == StopReason.BEDTIME
            Text(if (bedtime) stringResource(R.string.child_time_host_all_for_tonight) else stringResource(R.string.child_time_host_all_for_today), style = MaterialTheme.typography.headlineSmall)
            ask.oneMore?.let { more ->
                ListItem(selected = false, onClick = { child.takeOneMore(ask) }, modifier = Modifier.focusRequester(first),
                    headlineContent = { Text(stringResource(R.string.child_time_host_one_more, more.spokenTitle)) },
                    supportingContent = { more.runtimeMs?.let { Text(ScreenTime.minutesLabel((it / 60_000).toInt().coerceAtLeast(1)).text()) } })
            }
            ListItem(selected = false, onClick = { child.decline(ask) }, headlineContent = { Text(stringResource(R.string.child_time_host_goodnight)) },
                modifier = if (ask.oneMore == null) Modifier.focusRequester(first) else Modifier)
            ListItem(selected = false, onClick = { step = "pin" }, headlineContent = { Text(stringResource(R.string.child_time_host_ask_grown_up)) })
        }
        "pin" -> PinPad(stringResource(R.string.child_time_host_parent_pin), check = family::checkParent, onDone = { step = "more" }, onDismiss = { step = "ask" }, tryAgainAt = family.tryAgainAt)
        else -> TvDialog({ child.decline(ask) }) {
            Text(stringResource(R.string.child_time_host_more_time, ask.state.name), style = MaterialTheme.typography.headlineSmall)
            ChildTime.More.entries.forEachIndexed { i, more ->
                ListItem(selected = false, onClick = { child.give(ask, more) }, modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                    headlineContent = { Text(more.label.text()) })
            }
        }
    }
    if (step != "pin") LaunchedEffect(ask, step) { kotlinx.coroutines.delay(60); runCatching { first.requestFocus() } }
}
