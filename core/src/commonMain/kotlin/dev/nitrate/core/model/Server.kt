package dev.nitrate.core.model

enum class SessionState {
    /** No saved sign-in. */
    NONE,

    /** Signed in and the server answered. */
    VALID,

    /** The server rejected the saved sign-in. */
    EXPIRED,

    /** Saved sign-in, but the server can't be reached right now (offline, server down). */
    UNREACHABLE,
}

/** A server that answered on the local network. */
data class DiscoveredServer(val id: String, val name: String, val address: String)

/** A reachable server address resolved from what the user typed. */
data class ServerAddress(val address: String, val name: String)

/** A user the server lists on its login screen. */
data class ServerUser(val id: String, val name: String, val hasPassword: Boolean, val imageUrl: String?)

/** A pending Quick Connect request: show [code] to the user; poll with [secret]. */
data class QuickConnectRequest(val code: String, val secret: String)

/** The server's identity provider, offered by the Nitrate Companion plugin: "Sign in with [name]". */
data class SsoProvider(val name: String)

/**
 * A started single sign-on: show [code] and [url] (a QR code on TV) or open [url] in the
 * browser; poll with [secret]. Lapses after [expiresInMs].
 */
data class SsoRequest(val code: String, val secret: String, val url: String, val expiresInMs: Long)

/** Where a single sign-on is. */
sealed interface SsoStatus {
    /** Not finished in the browser yet. */
    data object Waiting : SsoStatus

    /** Signed in: this device now uses the account. */
    data object Done : SsoStatus

    /** Refused or lapsed; [message] says why. */
    data class Failed(val why: dev.nitrate.core.words.Words, val expired: Boolean = false) : SsoStatus
}

/** The server rejected a username/password. */
class InvalidCredentialsException : dev.nitrate.core.words.WordsException(dev.nitrate.core.words.words("signin_incorrect"))

/** A saved sign-in on this device, for switching between servers and users. */
data class SavedAccount(
    val key: String,
    val serverUrl: String,
    val serverName: String,
    val userId: String,
    val userName: String,
    val imageUrl: String?,
)

/**
 * A server signed in to here: its addresses (home, VPN, away), whether it's the primary one
 * (opened at start), the accounts on it, and the address in use when it's the current server.
 */
data class SavedServer(
    /** The address first signed in with: the server's identity here. */
    val url: String,
    val name: String,
    val local: String?,
    val vpn: String?,
    val remote: String?,
    val primary: Boolean,
    val accounts: List<SavedAccount>,
    /** The address in use, when this is the current server; null otherwise. */
    val active: String?,
) {
    val isCurrent: Boolean get() = active != null
}

/** What testing an address found. */
sealed interface AddressCheck {
    /** A Jellyfin server answered at [url] in [millis]; [sameServer] is false if it's a different server than this account's. */
    data class Reached(val url: String, val serverName: String, val millis: Long, val sameServer: Boolean) : AddressCheck
    data class Failed(val why: dev.nitrate.core.words.Words) : AddressCheck
}

/** One line for showing a test's result. */
fun AddressCheck.summary(): dev.nitrate.core.words.Words = when (this) {
    is AddressCheck.Reached ->
        if (sameServer) dev.nitrate.core.words.words("address_connected", serverName, millis, url)
        else dev.nitrate.core.words.words("address_other_server", serverName)
    is AddressCheck.Failed -> why
}

/** Whether a test means the address is good to use. */
val AddressCheck.ok: Boolean get() = this is AddressCheck.Reached && sameServer

/** Which address is in use, in words (null when this isn't the current server). */
fun SavedServer.inUse(): dev.nitrate.core.words.Words? = when (val now = active?.trimEnd('/')) {
    null -> null
    local?.trimEnd('/') -> dev.nitrate.core.words.words("address_using_local")
    vpn?.trimEnd('/') -> dev.nitrate.core.words.words("address_using_vpn")
    remote?.trimEnd('/') -> dev.nitrate.core.words.words("address_using_remote")
    else -> dev.nitrate.core.words.words("address_using", now)
}

/** A home-network address: private IPv4 ranges, .local names, or a bare hostname. */
fun looksLocal(url: String): Boolean {
    val host = url.substringAfter("://").substringBefore('/').substringBefore(':')
    return host.startsWith("192.168.") || host.startsWith("10.") || Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) ||
        host.endsWith(".local") || host == "localhost" || !host.contains('.')
}
