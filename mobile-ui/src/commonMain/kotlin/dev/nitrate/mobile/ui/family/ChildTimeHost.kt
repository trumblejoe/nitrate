package dev.nitrate.mobile.ui.family

import dev.nitrate.android.words.text
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.nitrate.android.family.ChildTime
import dev.nitrate.android.family.FamilyLock
import dev.nitrate.core.family.ScreenTime
import dev.nitrate.core.family.StopReason
import dev.nitrate.mobile.ui.NitrateDialog
import dev.nitrate.mobile.ui.PinDialog
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.child_time_host_all_today
import dev.nitrate.mobile.ui.res.child_time_host_all_today_name
import dev.nitrate.mobile.ui.res.child_time_host_all_tonight
import dev.nitrate.mobile.ui.res.child_time_host_ask_grown_up
import dev.nitrate.mobile.ui.res.child_time_host_bedtime_in
import dev.nitrate.mobile.ui.res.child_time_host_goodnight
import dev.nitrate.mobile.ui.res.child_time_host_goodnight_name
import dev.nitrate.mobile.ui.res.child_time_host_last_one
import dev.nitrate.mobile.ui.res.child_time_host_minutes_left
import dev.nitrate.mobile.ui.res.child_time_host_more_time
import dev.nitrate.mobile.ui.res.child_time_host_one_more
import dev.nitrate.mobile.ui.res.child_time_host_parent_pin
import dev.nitrate.mobile.ui.res.child_time_host_see_you_morning
import dev.nitrate.mobile.ui.res.child_time_host_see_you_tomorrow
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A child's profile on this phone or tablet (`ChildTime`): the note ten minutes before, the
 * wind-down's dimming, "That's all for tonight" (with "One more" when allowed), the goodnight screen
 * and "Ask a grown-up" (the parent PIN, then more time). Place once, above everything.
 */
@Composable
fun ChildTimeHost(child: ChildTime, family: FamilyLock, onHome: Boolean = false) {
    LaunchedEffect(Unit) { child.zoneOffset = { dev.nitrate.mobile.platform.timeZoneOffsetMsAt(it) } }
    val state by child.state.collectAsState()
    val ask by child.asking.collectAsState()
    val s = state
    if (s != null && s.brightness < 1f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - s.brightness)))
    if (s != null && onHome && !s.status.warn) HomeCorner(s)
    if (s != null && s.status.warn) WarnNote(s)
    if (s != null && s.goodnight && ask == null) Goodnight(s, onAsk = child::askGrownUp)
    ask?.let { AskGrownUp(child, family, it) }
    val leaving by child.leaving.collectAsState()
    if (leaving != null) PinDialog(stringResource(Res.string.child_time_host_parent_pin), check = family::checkParent, onDone = { child.leaveAnswered(true) }, onDismiss = { child.leaveAnswered(false) }, tryAgainAt = family.tryAgainAt)
}

/** On Home: the time left today and tonight's bedtime, at the top (nothing to tap). */
@Composable
fun HomeCorner(s: ChildTime.State) {
    val label = ScreenTime.homeLabel(s.limits, s.status)?.text() ?: return
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.TopEnd) {
        Text(
            label, style = MaterialTheme.typography.labelLarge, color = Color(0xFFF5B942),
            modifier = Modifier.background(dev.nitrate.mobile.ui.scrim(0.8f), dev.nitrate.mobile.ui.pillShape()).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun WarnNote(s: ChildTime.State) {
    var shown by remember(s.key, s.day.day, s.status.reason) { mutableStateOf(true) }
    LaunchedEffect(shown) { if (shown) { kotlinx.coroutines.delay(10_000); shown = false } }
    if (!shown) return
    val minutes = s.status.minutesToStop ?: return
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 420.dp).background(dev.nitrate.mobile.ui.scrim(0.93f), MaterialTheme.shapes.medium).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(if (s.status.reason == StopReason.BEDTIME) pluralStringResource(Res.plurals.child_time_host_bedtime_in, minutes, minutes) else pluralStringResource(Res.plurals.child_time_host_minutes_left, minutes, minutes),
                style = MaterialTheme.typography.titleMedium, color = Color.White)
            Text(stringResource(Res.string.child_time_host_last_one), style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB9C0D6))
        }
    }
}

@Composable
fun Goodnight(s: ChildTime.State, onAsk: () -> Unit) {
    dev.nitrate.mobile.platform.PlatformBackHandler(enabled = true) {}
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF1D2547), Color(0xFF070912)))).safeDrawingPadding(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(24.dp)) {
            Canvas(Modifier.size(80.dp)) {
                drawCircle(Color(0xFFF5B942))
                drawCircle(Color(0xFF141B37), radius = size.minDimension * 0.44f, center = Offset(size.width * 0.68f, size.height * 0.38f))
            }
            val bedtime = s.status.reason == StopReason.BEDTIME
            Text(if (bedtime) stringResource(Res.string.child_time_host_goodnight_name, s.name) else stringResource(Res.string.child_time_host_all_today_name, s.name), style = MaterialTheme.typography.headlineMedium, color = Color.White, textAlign = TextAlign.Center)
            Text(if (bedtime) stringResource(Res.string.child_time_host_see_you_morning, ScreenTime.clockLabel(s.limits.wakeUp).text()) else stringResource(Res.string.child_time_host_see_you_tomorrow),
                style = MaterialTheme.typography.bodyLarge, color = Color(0xFFB9C0D6), textAlign = TextAlign.Center)
            Button(onClick = onAsk, modifier = Modifier.padding(top = 16.dp)) { Text(stringResource(Res.string.child_time_host_ask_grown_up)) }
        }
    }
}

@Composable
fun AskGrownUp(child: ChildTime, family: FamilyLock, ask: ChildTime.Ask) {
    var step by remember(ask) { mutableStateOf("ask") }
    val bedtime = ask.state.status.reason == StopReason.BEDTIME
    when (step) {
        "ask" -> NitrateDialog(
            onDismissRequest = { child.decline(ask) },
            title = { Text(if (bedtime) stringResource(Res.string.child_time_host_all_tonight) else stringResource(Res.string.child_time_host_all_today)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    ask.oneMore?.let { more ->
                        TextButton(onClick = { child.takeOneMore(ask) }) {
                            Text(stringResource(Res.string.child_time_host_one_more, more.spokenTitle) + (more.runtimeMs?.let { " (${ScreenTime.minutesLabel((it / 60_000).toInt().coerceAtLeast(1)).text()})" } ?: ""))
                        }
                    }
                    TextButton(onClick = { step = "pin" }) { Text(stringResource(Res.string.child_time_host_ask_grown_up)) }
                    TextButton(onClick = { child.decline(ask) }) { Text(stringResource(Res.string.child_time_host_goodnight)) }
                }
            },
        )
        "pin" -> PinDialog(stringResource(Res.string.child_time_host_parent_pin), check = family::checkParent, onDone = { step = "more" }, onDismiss = { step = "ask" }, tryAgainAt = family.tryAgainAt)
        else -> NitrateDialog(
            onDismissRequest = { child.decline(ask) },
            title = { Text(stringResource(Res.string.child_time_host_more_time, ask.state.name)) },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    ChildTime.More.entries.forEach { more -> TextButton(onClick = { child.give(ask, more) }) { Text(more.label.text()) } }
                }
            },
            dismissButton = { TextButton(onClick = { child.decline(ask) }) { Text(stringResource(Res.string.cancel)) } },
        )
    }
}
