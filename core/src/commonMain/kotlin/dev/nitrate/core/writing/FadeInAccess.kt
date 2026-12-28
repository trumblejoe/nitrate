package dev.nitrate.core.writing

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Fade In Access, Fade In's own website, shown inside Writing. */
object FadeInAccess {
    const val URL = "https://www.fadeinpro.com/access/"
    private const val SEEN = "function seen(e){return !!e&&e.getClientRects().length>0}"

    /** Google refuses its sign-in in apps' web views: its page is where that shows. */
    fun isGoogleSignIn(url: String): Boolean = host(url) == "accounts.google.com"

    /** Whether [url] is Access itself, the only page Nitrate's keyboard help is for. */
    fun isAccess(url: String): Boolean = url.startsWith(URL)

    /** Goes straight to Access's sign-in page when nobody is signed in; without it, its page about itself comes first. */
    const val SIGN_IN = URL + "?fileMode=open"

    /** The cookie Access keeps for thirty days while someone is signed in; only whether it's there matters. */
    fun signedIn(cookies: String?): Boolean = cookies.orEmpty().split(';').any { it.trim().startsWith("fi-sid=") && it.trim().length > "fi-sid=".length }

    /** The address of the script open at [url], to open it again; null when it's the list of files or anything else. */
    fun script(url: String): String? {
        val address = url.substringBefore('#')
        val asked = address.takeIf { it.startsWith("$URL?") }?.substringAfter('?')?.split('&') ?: return null
        return address.takeIf { "content=editor" in asked && asked.any { (it.startsWith("f=") && it.length > 2) || (it.startsWith("sh=") && it.length > 3) } }
    }

    /** Where to begin: the script last open there, else the list of files, or signing in. */
    fun start(signedIn: Boolean, last: String?): String = if (!signedIn) SIGN_IN else last?.let(::script) ?: URL

    /** Access's own sign-in page, the only one a kept sign-in is ever filled in on. */
    fun isSignIn(url: String): Boolean = url.startsWith(URL + "signin")

    /**
     * Saves the open script with the page's own Ctrl+S, if it says there's something unsaved (as it would tell a
     * browser closing it): its Save writes to Fade In every time, changed or not. Answers 1 when it saved.
     */
    const val SAVE = "(function(){" + SEEN +
        "var p=document.querySelector('.ProseMirror');if(!seen(p))return 0;" +
        "if(window.dispatchEvent(new Event('beforeunload',{cancelable:true})))return 0;" +
        "p.focus();p.dispatchEvent(new KeyboardEvent('keydown',{key:'s',code:'KeyS',ctrlKey:true,bubbles:true,cancelable:true}));return 1})()"

    /** Where the sign-in page is, as [signInStep] answers. */
    enum class SignInStep { WAIT, PASSWORD, SENT, REFUSED, GONE }

    /**
     * One step of signing in with email on [isSignIn]'s page, answering a [SignInStep]. The [password] is given only
     * once the page asked for it (PASSWORD), and the script itself checks where it's running before using either.
     */
    fun signInStep(email: String, password: String?): String = "(function(E,P){" + SEEN +
        "if(location.origin!=='https://www.fadeinpro.com'||location.pathname.indexOf('/access/signin')!==0)return 'GONE';" +
        "function one(s){return [].filter.call(document.querySelectorAll(s),seen)[0]}" +
        "function put(e,v){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,v);" +
        "['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})}" +
        "if(one('.firebaseui-error:not(.firebaseui-hidden)')||one('.firebaseui-id-new-password'))return 'REFUSED';" +
        "var p=one('input.firebaseui-id-password'),go=one('.firebaseui-id-submit');" +
        "if(p){if(P===null)return 'PASSWORD';put(p,P);go.click();return 'SENT'}" +
        "var e=one('input.firebaseui-id-email');if(e){if(e.value!==E){put(e,E);go.click()}return 'WAIT'}" +
        "var b=one('[data-provider-id=password]');if(b)b.click();return 'WAIT'})(" + js(email) + "," + (password?.let(::js) ?: "null") + ")"

    fun signInStepOf(answer: String?): SignInStep = SignInStep.entries.firstOrNull { "\"${it.name}\"" == answer } ?: SignInStep.WAIT

    /** [text] as a JavaScript string: everything but plain letters and digits escaped, so nothing in it can end it. */
    private fun js(text: String): String = text.map { c -> if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') c.toString() else "\\u" + c.code.toString(16).padStart(4, '0') }.joinToString("", "\"", "\"")

    /**
     * Gives the keys to the page's main part (the open script, else the list of files), which answers the arrows and
     * Enter itself; only when nothing has them, as when a page has just opened. Answers 1 when it did. Like
     * [OPEN_MENU], it looks only for these parts of the page, never at what's written in them.
     */
    const val TAKE_KEYS = "(function(){" + SEEN +
        "var a=document.activeElement;if(a&&a!==document.body)return 0;" +
        "var p=document.querySelector('.ProseMirror');if(!seen(p))p=document.getElementById('filetree');" +
        "if(!seen(p))return 0;p.focus();return document.activeElement===p?1:0})()"

    /**
     * Opens the script's menus (File first; arrows, Enter and Escape work from there). In the list of files it
     * answers where the chosen file's own menu button is instead ([place]), else the list's: that menu opens where
     * it's touched, so it has to be a real touch.
     */
    const val OPEN_MENU = "(function(){" + SEEN +
        "if([].some.call(document.querySelectorAll('.MuiDialog-root,.MuiMenu-root'),seen))return 0;" +
        "var b=[].filter.call(document.querySelectorAll('.menubar button'),seen)[0];if(b){b.click();return 1}" +
        "b=document.querySelector('.customNode-selected .context-button');" +
        "if(b)b.scrollIntoView({block:'nearest'});if(!seen(b))b=document.getElementById('navbar-button');if(!seen(b))return 0;" +
        "var r=b.getBoundingClientRect();return [(r.left+r.width/2)/innerWidth,(r.top+r.height/2)/innerHeight]})()"

    /** A place [OPEN_MENU] answered, as parts of the page's width and height; null when it answered anything else. */
    fun place(answer: String?): Pair<Float, Float>? {
        val parts = answer?.trim()?.takeIf { it.startsWith("[") && it.endsWith("]") }?.drop(1)?.dropLast(1)?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }
        return parts?.takeIf { p -> p.size == 2 && p.all { it in 0f..1f } }?.let { it[0] to it[1] }
    }

    /** Access hands a download over as a `data:` address holding the file itself; null for anything else. */
    @OptIn(ExperimentalEncodingApi::class)
    fun download(url: String): ByteArray? {
        if (!url.startsWith("data:", ignoreCase = true)) return null
        val comma = url.indexOf(',')
        if (comma < 0 || !url.substring(0, comma).endsWith(";base64", ignoreCase = true)) return null
        // An address may carry base64's marks escaped.
        val body = url.substring(comma + 1).replace("%2B", "+", true).replace("%2F", "/", true).replace("%3D", "=", true)
        return runCatching { Base64.Default.decode(body) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun host(url: String): String? =
        url.takeIf { it.startsWith("https://", ignoreCase = true) }?.substring(8)?.takeWhile { it !in "/?#" }?.substringAfterLast('@')?.substringBefore(':')?.lowercase()
}
