package dev.nitrate.core.remote

/** What each app calls itself to the server (its dashboard and device lists show it), and which sessions are ours by it. */
object ClientNames {
    /** The TV and Windows apps. */
    const val MAIN = "Raven"

    /** Phones and tablets, iPhones and iPads included. */
    const val PHONE = "Raven Mobile"

    /** Whether [client] is one of our apps: "Raven", or "Raven" and what it runs on. */
    fun isOurs(client: String?): Boolean = client == MAIN || client?.startsWith("$MAIN ") == true
}
