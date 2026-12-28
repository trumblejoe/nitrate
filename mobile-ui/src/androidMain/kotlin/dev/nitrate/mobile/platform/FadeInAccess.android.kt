package dev.nitrate.mobile.platform

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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

/**
 * The one Fade In Access page, kept while the app runs: its editor saves every half minute and on its own
 * Close, so a page thrown away on leaving Writing could lose what was just written. Main thread only.
 */
private object AccessPage {
    var page by mutableStateOf<WebView?>(null)
        private set

    /** A second window the page opened (Apple's and Microsoft's sign-in, help). */
    var window by mutableStateOf<WebView?>(null)
        private set
    var google by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var onFile: (ByteArray) -> Unit = {}
    var onChoose: () -> Boolean = { false }
    private var choosing: ValueCallback<Array<Uri>>? = null
    private var shownIn: Context? = null

    fun show(context: Context, account: String) {
        shownIn = context
        val kept = context.getSharedPreferences("fadein_access", Context.MODE_PRIVATE)
        val before = kept.getString("account", null)
        if (before != null && before != account) {
            // Another Nitrate account: the last one's sign-in to Fade In goes, before anything loads.
            drop()
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies {
                kept.edit().putString("account", account).apply()
                CookieManager.getInstance().flush()
                if (shownIn === context) open(context)
            }
        } else {
            if (before == null) kept.edit().putString("account", account).apply()
            open(context)
        }
    }

    fun hide(context: Context) {
        if (shownIn !== context) return
        shownIn = null
        onFile = {}
        onChoose = { false }
        chosen(null)
        // The activity isn't held on to by a page that outlives it.
        listOfNotNull(page, window).forEach { (it.context as MutableContextWrapper).baseContext = context.applicationContext }
    }

    private fun open(context: Context) {
        listOfNotNull(page, window).forEach { (it.context as MutableContextWrapper).baseContext = context }
        if (page == null) page = create(context, main = true).also { it.loadUrl(FadeInAccess.URL) }
    }

    fun retry(context: Context) {
        failed = false
        val web = page
        if (web == null) open(context) else web.loadUrl(FadeInAccess.URL)
    }

    fun chosen(uri: Uri?) {
        choosing?.onReceiveValue(if (uri == null) null else arrayOf(uri))
        choosing = null
    }

    fun closeWindow() {
        val gone = window ?: return
        window = null
        google = false
        discard(gone)
    }

    private fun drop() {
        closeWindow()
        page?.let(::discard)
        page = null
        failed = false
    }

    private fun discard(web: WebView) {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun create(context: Context, main: Boolean): WebView = WebView(MutableContextWrapper(context)).apply {
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        settings.allowFileAccess = false
        // The sign-in window answers through a frame from Fade In's sign-in service, another site.
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        settings.allowContentAccess = true // The file chosen to upload arrives as a content address.
        // Compose already makes room for the keyboard and bars: newer web views would do it again.
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, _ -> WindowInsetsCompat.CONSUMED }
        setDownloadListener { url, _, _, _, _ -> FadeInAccess.download(url)?.let { onFile(it) } }
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (view === window) google = FadeInAccess.isGoogleSignIn(url)
            }
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (main && request.isForMainFrame) failed = true
            }
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                // Android took the page's memory back: say so, rather than the whole app closing with it.
                if (view === window) closeWindow() else if (view === page) { drop(); failed = true }
                return true
            }
        }
        webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val inside = shownIn ?: return false
                if (!isUserGesture) return false
                closeWindow()
                val opened = create(inside, main = false)
                (resultMsg.obj as WebView.WebViewTransport).webView = opened
                resultMsg.sendToTarget()
                window = opened
                return true
            }
            override fun onCloseWindow(view: WebView) { if (view === window) closeWindow() }
            override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                chosen(null)
                choosing = callback
                if (!onChoose()) chosen(null)
                return true
            }
        }
    }
}
