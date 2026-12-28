package dev.nitrate.mobile.platform

import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.nitrate.android.writing.AccessPage
import dev.nitrate.core.writing.FadeInAccess
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.writing_access_browser
import dev.nitrate.mobile.ui.res.writing_access_failed
import dev.nitrate.mobile.ui.res.writing_access_google
import dev.nitrate.mobile.ui.res.writing_access_retry
import dev.nitrate.mobile.ui.res.writing_access_window_close
import org.jetbrains.compose.resources.stringResource

actual val showsFadeInAccess: Boolean = true

@Composable
actual fun rememberFadeInState(account: String): () -> FadeInState {
    val context = LocalContext.current
    return androidx.compose.runtime.remember(context, account) { { FadeInState(AccessPage.signedIn(context, account), AccessPage.online(context)) } }
}

@Composable
actual fun FadeInAccessPage(account: String, modifier: Modifier, onFile: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val file by rememberUpdatedState(onFile)
    // Any file: Android has no type for .fadein, so asking for it alone would grey the scripts out.
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { AccessPage.chosen(it) }
    DisposableEffect(context, account) {
        AccessPage.show(context, account)
        AccessPage.onFile = { file(it) }
        AccessPage.onChoose = { runCatching { chooser.launch(arrayOf("*/*")) }.isSuccess }
        onDispose { AccessPage.hide(context) }
    }
    // The app may be closed at any time once it's out of sight.
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { AccessPage.save() }
    PlatformBackHandler(enabled = AccessPage.window != null) { AccessPage.closeWindow() }
    val actions = rememberPlatformActions()
    Box(modifier) {
        val window = AccessPage.window
        val page = AccessPage.page
        when {
            window != null -> Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = AccessPage::closeWindow) { Text(stringResource(Res.string.writing_access_window_close)) }
                }
                if (AccessPage.google) Column(Modifier.padding(horizontal = 16.dp)) {
                    Text(stringResource(Res.string.writing_access_google))
                    TextButton(onClick = { AccessPage.closeWindow(); actions.openUrl(FadeInAccess.URL) }) { Text(stringResource(Res.string.writing_access_browser)) }
                }
                Hosted(window, Modifier.weight(1f).fillMaxWidth())
            }
            AccessPage.failed -> Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(Res.string.writing_access_failed))
                TextButton(onClick = { AccessPage.retry(context) }) { Text(stringResource(Res.string.writing_access_retry)) }
            }
            page != null -> Hosted(page, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun Hosted(web: WebView, modifier: Modifier) = androidx.compose.runtime.key(web) {
    AndroidView(
        factory = { FrameLayout(it).apply { (web.parent as? ViewGroup)?.removeView(web); addView(web, FrameLayout.LayoutParams(-1, -1)) } },
        modifier = modifier,
        onRelease = { it.removeView(web) },
    )
}
