package dev.nitrate.core.writing

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Fade In Access, Fade In's own website, shown inside Writing. */
object FadeInAccess {
    const val URL = "https://www.fadeinpro.com/access/"

    /** Google refuses its sign-in in apps' web views: its page is where that shows. */
    fun isGoogleSignIn(url: String): Boolean = host(url) == "accounts.google.com"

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
