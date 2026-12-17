package dev.nitrate.tv.ui.effects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.themes.ThemeVideo
import dev.nitrate.android.themes.ThemeVideoView
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.backdropShade
import dev.nitrate.tv.ui.theme.OutlinedButton
import kotlinx.coroutines.delay

/** The clip the moving-background test plays: 720p H.264, 10 seconds, drawn by `tools/generate-test-clips.sh`. */
private const val TEST_CLIP = "asset:///backdrop/test_720p.mp4"

/** How long the test watches before it gives its verdict: two of the clip's loops. */
private const val WATCH_MS = 20_000L

/** Dropped frames above this share of those drawn read as stuttering. */
private const val STUTTER_SHARE = 0.02

/** What the test has seen so far. */
private sealed interface BackdropSeen {
    data object Starting : BackdropSeen
    data class Moving(val firstMs: Long, val shown: Int, val dropped: Int, val done: Boolean) : BackdropSeen
    data class Failed(val reason: String) : BackdropSeen
}

/**
 * Settings → While watching → "Try a moving background": a short clip built into the app playing
 * behind a stand-in page, shaded as a details page shades its backdrop, by the same player the
 * moving backgrounds use (core-android `ThemeVideoView`), so it shows whether this TV can draw one
 * smoothly. Reads nothing from the server. Says how long the first picture took, how many frames
 * were drawn and dropped, and which decoder played it; the verdict goes to Android's log too, so a
 * problem report carries it.
 */
@Composable
fun BackdropTest(onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BackdropTestStage(onDismiss)
    }
}

@Composable
private fun BackdropTestStage(onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    var view by remember { mutableStateOf<ThemeVideoView?>(null) }
    var seen by remember { mutableStateOf<BackdropSeen>(BackdropSeen.Starting) }
    var decoder by remember { mutableStateOf<String?>(null) }
    var format by remember { mutableStateOf<String?>(null) }
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(bg)) {
        AndroidView(
            factory = { ThemeVideoView(it, ThemeVideo(TEST_CLIP, emptyMap()), onShown = {}, onFailed = {}).also { v -> view = v } },
            modifier = Modifier.fillMaxSize(), onRelease = { it.release() },
        )
        Box(Modifier.fillMaxSize().drawBehind { backdropShade(bg, 1f, false) })
        Column(Modifier.align(Alignment.TopStart).padding(48.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.backdrop_test_title), style = MaterialTheme.typography.headlineMedium, color = Color.White)
            Text(stringResource(R.string.backdrop_test_about), style = MaterialTheme.typography.bodyMedium, color = Color(0xCCFFFFFF))
            Text(seenText(seen), style = MaterialTheme.typography.titleLarge, color = Color.White, modifier = Modifier.padding(top = 16.dp))
            decoder?.let { Text(stringResource(R.string.backdrop_test_decoder, it), style = MaterialTheme.typography.bodyMedium, color = Color(0xCCFFFFFF)) }
            format?.let { Text(stringResource(R.string.backdrop_test_format, it), style = MaterialTheme.typography.bodyMedium, color = Color(0xCCFFFFFF)) }
        }
        OutlinedButton(onClick = onDismiss, modifier = Modifier.align(Alignment.TopEnd).padding(48.dp).focusRequester(focus)) { Text(stringResource(R.string.backdrop_test_close)) }
    }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // Reads the player twice a second until the verdict, then writes it down once.
    LaunchedEffect(view) {
        val v = view ?: return@LaunchedEffect
        val started = android.os.SystemClock.elapsedRealtime()
        while (true) {
            decoder = v.decoderName
            format = v.format
            val (shown, dropped) = v.frames()
            val first = v.firstFrameMs
            val failure = v.failure
            val done = android.os.SystemClock.elapsedRealtime() - started >= WATCH_MS
            seen = when {
                failure != null -> BackdropSeen.Failed(failure)
                first != null -> BackdropSeen.Moving(first, shown, dropped, done)
                else -> BackdropSeen.Starting
            }
            if (failure != null || (done && first != null) || (done && android.os.SystemClock.elapsedRealtime() - started >= 2 * WATCH_MS)) break
            delay(500)
        }
        if (seen == BackdropSeen.Starting) seen = BackdropSeen.Failed("NO_PICTURE")
        android.util.Log.i("NitrateThemeVideo", "Moving-background test: $seen, decoder ${v.decoderName}, ${v.format}") // English on purpose: log only
    }
}

@Composable
private fun seenText(seen: BackdropSeen): String = when (seen) {
    BackdropSeen.Starting -> stringResource(R.string.backdrop_test_starting)
    is BackdropSeen.Failed ->
        if (seen.reason == "NO_PICTURE") stringResource(R.string.backdrop_test_no_picture)
        else stringResource(R.string.backdrop_test_failed, seen.reason)
    is BackdropSeen.Moving -> {
        val seconds = "%.1f".format(seen.firstMs / 1000.0) // English on purpose: a number, not words
        val counts = stringResource(R.string.backdrop_test_counts, seconds, seen.shown, seen.dropped)
        when {
            !seen.done -> stringResource(R.string.backdrop_test_watching, counts)
            seen.dropped > seen.shown * STUTTER_SHARE -> stringResource(R.string.backdrop_test_stutters, counts)
            else -> stringResource(R.string.backdrop_test_smooth, counts)
        }
    }
}
