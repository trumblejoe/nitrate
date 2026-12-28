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
