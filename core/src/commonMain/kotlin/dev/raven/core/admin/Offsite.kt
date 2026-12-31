package dev.raven.core.admin

import dev.raven.core.words.Words

/** A backup in the admin's GitHub repository. */
data class OffsiteFile(val id: Long, val atMs: Long, val bytes: Long)

/** Someone in an opened backup, and whether their account is here, under another id, or missing. */
data class BackedUpPerson(val name: String, val here: Here) {
    enum class Here { SAME, RENAMED, MISSING }
}

/** A backup the server downloaded and opened, ready to be restored. */
data class OpenedBackup(val atMs: Long, val people: List<BackedUpPerson>) {
    /** A server set up anew: its accounts' watchlists and settings are the backup's to bring, unless the admin says no. */
    val newServer: Boolean get() = people.any { it.here == BackedUpPerson.Here.RENAMED }
}

/** Where the encrypted off-site backup stands (Companion feature `offsite`, admins). The token and passphrase are never read back. */
data class OffsiteStatus(
    /** owner/name; null when it isn't set up. */
    val repository: String? = null,
    val last: OffsiteFile? = null,
    val nextAtMs: Long? = null,
    val failedAtMs: Long? = null,
    val problem: Words? = null,
    val working: Work? = null,
    val opened: OpenedBackup? = null,
    val openProblem: Words? = null,
    val restartNeeded: Boolean = false,
) {
    enum class Work { BACKUP, OPEN }

    companion object {
        /** The Companion feature. */
        const val FEATURE = "offsite"

        /** The shortest passphrase the Companion takes. */
        const val SHORTEST_PASSPHRASE = 12

        /** Where GitHub makes the private repository and the token, filled in as far as it allows. */
        const val NEW_REPOSITORY = "https://github.com/new?name=raven-backup&visibility=private"
        const val NEW_TOKEN = "https://github.com/settings/personal-access-tokens/new?name=Raven+backup&contents=write"
    }
}
