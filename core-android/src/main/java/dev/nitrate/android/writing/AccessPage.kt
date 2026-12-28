package dev.nitrate.android.writing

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.nitrate.core.writing.FadeInAccess

/**
 * The one Fade In Access page, kept while the app runs: its editor saves every half minute and on its own
 * Close, so a page thrown away on leaving Writing could lose what was just written. Main thread only.
 */
object AccessPage {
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
    private var wide = false

    /**
     * Shows the page in [context] for [account] (another Nitrate account starts signed out). [wide] asks Access for
     * its full editor rather than the phone's: a TV's web view says "Mobile", so it says "Tablet" as well.
     */
    fun show(context: Context, account: String, wide: Boolean = false) {
        this.wide = wide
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
        // Some TVs have no web view at all, or are updating it: that says so on the page too.
        if (page == null) page = runCatching { create(context, main = true) }.onFailure { failed = true }.getOrNull()?.also { it.loadUrl(FadeInAccess.URL) }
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

    /** Gives the page's main part the keys when nothing on it has them; [taken] when that was needed. */
    fun takeKeys(web: WebView, taken: () -> Unit) {
        if (isAccess(web)) web.evaluateJavascript(FadeInAccess.TAKE_KEYS) { if (it == "1") taken() }
    }

    /** Opens the page's menus, or says where to touch for the chosen file's (parts of the page's width and height). */
    fun openMenu(web: WebView, touch: (Float, Float) -> Unit) {
        if (isAccess(web)) web.evaluateJavascript(FadeInAccess.OPEN_MENU) { a -> FadeInAccess.place(a)?.let { (x, y) -> touch(x, y) } }
    }

    private fun isAccess(web: WebView) = web === page && FadeInAccess.isAccess(web.url.orEmpty())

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
        if (wide) settings.userAgentString += " Tablet"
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
