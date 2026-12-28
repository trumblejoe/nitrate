package dev.nitrate.android.writing

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.nitrate.core.writing.FadeInAccess
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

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

    /** Counts arrivals at Fade In's sign-in page; 0 while the page is anywhere else. */
    var signIn by mutableIntStateOf(0)
        private set
    private var signIns = 0
    private var pressedSave = -SAVE_AGAIN_MS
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
        val kept = kept(context)
        val before = kept.getString("account", null)
        if (before != null && before != account) {
            // Another Nitrate account: the last one's sign-in to Fade In goes, before anything loads.
            drop()
            WebStorage.getInstance().deleteAllData()
            CookieManager.getInstance().removeAllCookies {
                kept.edit().clear().putString("account", account).apply()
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
        save()
        onFile = {}
        onChoose = { false }
        chosen(null)
        // The activity isn't held on to by a page that outlives it.
        listOfNotNull(page, window).forEach { (it.context as MutableContextWrapper).baseContext = context.applicationContext }
    }

    private fun open(context: Context) {
        listOfNotNull(page, window).forEach { (it.context as MutableContextWrapper).baseContext = context }
        // Some TVs have no web view at all, or are updating it: that says so on the page too.
        if (page == null) page = runCatching { create(context, main = true) }.onFailure { failed = true }.getOrNull()?.also { it.loadUrl(start(context)) }
        // Signed out there since, and not in the middle of signing in: that comes first.
        else page?.let { web -> if (window == null && isAccess(web) && !FadeInAccess.isSignIn(web.url.orEmpty()) && !cookie()) web.loadUrl(FadeInAccess.SIGN_IN) }
    }

    /** Whether someone is signed in to Fade In here, for [account]. */
    fun signedIn(context: Context, account: String): Boolean = kept(context).getString("account", null) == account && cookie()

    /** Whether the device has a network at all (one that can't reach Fade In says so on the page). */
    fun online(context: Context): Boolean = runCatching {
        val networks = context.getSystemService(ConnectivityManager::class.java)
        networks.getNetworkCapabilities(networks.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }.getOrDefault(false)

    private fun kept(context: Context) = context.getSharedPreferences("fadein_access", Context.MODE_PRIVATE)
    private fun cookie() = runCatching { FadeInAccess.signedIn(CookieManager.getInstance().getCookie(FadeInAccess.URL)) }.getOrDefault(false)
    private fun start(context: Context) = FadeInAccess.start(cookie(), kept(context).getString("script", null))

    fun retry(context: Context) {
        failed = false
        val web = page
        if (web == null) open(context) else web.loadUrl(start(context))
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

    /**
     * Has Fade In save the open script, if it has anything unsaved: on leaving the page or the app, since what its
     * own half-minute save hasn't reached would go if Android closed Nitrate.
     */
    fun save() {
        val web = page ?: return
        if (!isAccess(web)) return
        // Where to begin the next time, if Android closes Nitrate before then.
        kept(web.context).edit().putString("script", FadeInAccess.script(web.url.orEmpty())).apply()
        pressedSave = android.os.SystemClock.elapsedRealtime()
        web.evaluateJavascript(FadeInAccess.SAVE, null)
    }

    /** The script open on the page (core `FadeInAccess.key`). */
    val open: String? get() = page?.url?.let(FadeInAccess::key)

    /** Scripts opened here that may have changed since each was last [seen], kept in case Android closes Nitrate first. */
    fun visited(context: Context): Set<String> = kept(context).getStringSet("visited", null).orEmpty().toSet()

    /** [key] is brought over as it is now; one still open may go on changing. */
    fun seen(context: Context, key: String) {
        if (key != open) kept(context).edit().putStringSet("visited", visited(context) - key).apply()
    }

    /**
     * Downloads [key] with Access's own Download, on a second page that is never shown, so the script being written
     * in stays open. What's unsaved in it is saved by Fade In first; nothing comes when it's still as [known] says.
     */
    suspend fun fetch(context: Context, account: String, key: String, known: String?): FadeInPages.Fetched {
        if (!signedIn(context, account)) return FadeInPages.Fetched.SignedOut
        if (key == open && !saved()) return FadeInPages.Fetched.Unsaved
        val came = kotlinx.coroutines.CompletableDeferred<ByteArray?>()
        return hidden(context, FadeInPages.Fetched.Failed, onDownload = { came.complete(it) }) { list ->
            when (val step = FadeInAccess.fetchStepOf(ask(list, FadeInAccess.fetchStep(key, known)))) {
                FadeInAccess.FetchStep.Wait -> null
                FadeInAccess.FetchStep.SignedOut -> FadeInPages.Fetched.SignedOut
                FadeInAccess.FetchStep.Missing -> FadeInPages.Fetched.Missing
                FadeInAccess.FetchStep.Same -> FadeInPages.Fetched.Same
                is FadeInAccess.FetchStep.Pressed ->
                    kotlinx.coroutines.withTimeoutOrNull(FETCH_FILE_MS) { came.await() }?.let { FadeInPages.Fetched.File(step.name, step.stamp, it) } ?: FadeInPages.Fetched.Failed
            }
        }
    }

    /**
     * Uploads [file] with Access's own Upload, on a page that is never shown: over [key] while it's still as [known]
     * says, or as a new script called [name]. The page being written in opens it again, since what it holds is old.
     */
    suspend fun send(context: Context, account: String, key: String?, known: String?, name: String, file: ByteArray): FadeInPages.Sent {
        if (!signedIn(context, account)) return FadeInPages.Sent.SignedOut
        var ready = 0
        var dropped = false
        val sent = hidden(context, null) { list ->
            when (val step = FadeInAccess.sendStepOf(ask(list, FadeInAccess.sendStep(key, known, name)))) {
                FadeInAccess.SendStep.Wait -> null
                FadeInAccess.SendStep.SignedOut -> FadeInPages.Sent.SignedOut
                FadeInAccess.SendStep.Missing -> FadeInPages.Sent.Missing
                FadeInAccess.SendStep.Changed -> FadeInPages.Sent.Changed
                FadeInAccess.SendStep.Locked -> FadeInPages.Sent.Locked
                // Seen twice: the page learns whether there's a subscription, which uploading needs, just after the list.
                is FadeInAccess.SendStep.Ready -> { if (++ready == READY_TIMES) dropped = ask(list, FadeInAccess.dropFile(step.name, file)) != "0"; null }
                is FadeInAccess.SendStep.Sent -> FadeInPages.Sent.Done(step.key, step.name, step.stamp)
                is FadeInAccess.SendStep.Refused -> FadeInPages.Sent.Refused(step.why)
            }
        } ?: if (dropped) FadeInPages.Sent.Unsure else FadeInPages.Sent.Failed
        if (key != null && key == open && (sent is FadeInPages.Sent.Done || sent == FadeInPages.Sent.Unsure)) page?.takeIf(::isAccess)?.loadUrl(FadeInAccess.address(key))
        return sent
    }

    /** Has [step] take Access's list of files, on a page nobody sees, one step at a time until it answers; else [failed]. */
    private suspend fun <T> hidden(context: Context, failed: T, onDownload: (ByteArray?) -> Unit = {}, step: suspend (WebView) -> T?): T {
        val list = runCatching { WebView(context.applicationContext) }.getOrNull() ?: return failed
        var gone = false
        try {
            settle(list)
            list.setDownloadListener { url, _, _, _, _ -> onDownload(FadeInAccess.download(url)) }
            list.webViewClient = object : WebViewClient() {
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) gone = true
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean { gone = true; onDownload(null); return true }
            }
            // Laid out as a page would be, though nobody sees it.
            val (w, h) = FETCH_WIDTH to FETCH_HEIGHT
            list.measure(android.view.View.MeasureSpec.makeMeasureSpec(w, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(h, android.view.View.MeasureSpec.EXACTLY))
            list.layout(0, 0, w, h)
            list.loadUrl(FadeInAccess.URL)
            repeat(FETCH_STEPS) {
                delay(FETCH_STEP_MS)
                if (gone) return failed
                step(list)?.let { return it }
            }
            return failed
        } finally {
            list.destroy()
        }
    }

    /** Has Fade In save the open script and waits until it says it has; true with nothing to save. */
    private suspend fun saved(): Boolean {
        repeat(SAVE_STEPS) {
            val web = page?.takeIf(::isAccess) ?: return true
            if (ask(web, FadeInAccess.UNSAVED) == "0") return true
            // One on its way already (the page was just left) is waited for: two at once look like a conflict to Fade In.
            if (android.os.SystemClock.elapsedRealtime() - pressedSave > SAVE_AGAIN_MS) save()
            delay(FETCH_STEP_MS)
        }
        return false
    }

    /** What [script] answers; null when the page went away or never did. */
    private suspend fun ask(web: WebView, script: String): String? = kotlinx.coroutines.withTimeoutOrNull(ASK_MS) {
        suspendCancellableCoroutine { c -> web.evaluateJavascript(script) { a -> if (c.isActive) c.resume(a) } }
    }

    /** Signs in on Fade In's own sign-in page with email; false when it refused them, true once done or left to the user. */
    suspend fun signIn(email: String, password: String): Boolean {
        var sent = false
        repeat(SIGN_IN_STEPS) {
            val web = page ?: return true
            suspend fun step(p: String?) = FadeInAccess.signInStepOf(suspendCancellableCoroutine { c -> web.evaluateJavascript(FadeInAccess.signInStep(email, p)) { a -> if (c.isActive) c.resume(a) } })
            when (step(null)) {
                FadeInAccess.SignInStep.GONE -> return true
                FadeInAccess.SignInStep.REFUSED -> return false
                FadeInAccess.SignInStep.PASSWORD -> if (!sent) sent = step(password) == FadeInAccess.SignInStep.SENT
                else -> Unit
            }
            delay(SIGN_IN_STEP_MS)
        }
        return true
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
        signIn = 0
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
    private fun settle(web: WebView) = web.settings.run {
        javaScriptEnabled = true
        domStorageEnabled = true
        if (wide) userAgentString += " Tablet"
        allowFileAccess = false
    }

    private fun create(context: Context, main: Boolean): WebView = WebView(MutableContextWrapper(context)).apply {
        settle(this)
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = true
        // The sign-in window answers through a frame from Fade In's sign-in service, another site.
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
        settings.allowContentAccess = true // The file chosen to upload arrives as a content address.
        // Compose already makes room for the keyboard and bars: newer web views would do it again.
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, _ -> WindowInsetsCompat.CONSUMED }
        setDownloadListener { url, _, _, _, _ -> FadeInAccess.download(url)?.let { onFile(it) } }
        webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (view === window) google = FadeInAccess.isGoogleSignIn(url)
                if (main) FadeInAccess.key(url)?.let { key -> kept(view.context).edit().putStringSet("visited", visited(view.context) + key).apply() }
                if (main) signIn = if (FadeInAccess.isSignIn(url)) ++signIns else 0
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

    private const val FETCH_WIDTH = 1000
    private const val FETCH_HEIGHT = 800
    private const val FETCH_STEPS = 60
    private const val FETCH_STEP_MS = 500L
    private const val FETCH_FILE_MS = 30_000L
    private const val READY_TIMES = 3
    private const val SAVE_STEPS = 30
    private const val SAVE_AGAIN_MS = 6_000L
    private const val ASK_MS = 5_000L
    private const val SIGN_IN_STEPS = 60
    private const val SIGN_IN_STEP_MS = 500L
}

/** [AccessPage] for the shared code, which knows no Android; the page is the main thread's. */
class AndroidFadeInPages(private val context: Context) : FadeInPages {
    override val open: String? get() = AccessPage.open
    override fun visited(account: String): Set<String> = if (AccessPage.signedIn(context, account)) AccessPage.visited(context) else emptySet()
    override fun seen(account: String, key: String) = AccessPage.seen(context, key)
    override suspend fun fetch(account: String, key: String, known: String?): FadeInPages.Fetched =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { AccessPage.fetch(context, account, key, known) }
    override suspend fun send(account: String, key: String?, known: String?, name: String, file: ByteArray): FadeInPages.Sent =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { AccessPage.send(context, account, key, known, name, file) }
}
