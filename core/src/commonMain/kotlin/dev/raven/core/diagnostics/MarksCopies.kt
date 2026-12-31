package dev.raven.core.diagnostics

/** A daily copy of the user's own marks (watched, resume points, favourites), kept by the Companion (`markscopies`). */
data class MarksCopy(
    val id: String,
    val atMs: Long,
    /** Made just before another was restored, so that can be undone. */
    val beforeRestore: Boolean,
    val watched: Int,
    val resuming: Int,
    val favourites: Int,
)

/** What restoring a copy changes: how many titles, by what changes. */
data class MarksChanges(
    val watched: Int = 0,
    val unwatched: Int = 0,
    val resume: Int = 0,
    val favourites: Int = 0,
    /** Only the play count or the date. */
    val other: Int = 0,
    /** Left as they are: played since the copy. */
    val played: Int = 0,
    /** In the copy, but not in the library now. */
    val missing: Int = 0,
)

/** How far looking at a copy, or restoring it, is. */
data class MarksJob(val copyId: String, val stage: Stage, val total: Int = 0, val done: Int = 0, val changes: MarksChanges? = null, val failed: Int = 0) {
    enum class Stage { LOOKING, READY, RESTORING, DONE, FAILED }

    val working: Boolean get() = stage == Stage.LOOKING || stage == Stage.RESTORING
}

/** Copies of an account no longer on the server (one set up anew), for the account of the same name. Only admins are told. */
data class MarksLeft(val accountId: String, val name: String, val newestAtMs: Long)

/** The user's copies, newest first. */
data class MarksCopies(val copies: List<MarksCopy>, val job: MarksJob? = null, val left: List<MarksLeft> = emptyList()) {
    companion object {
        /** The Companion feature. */
        const val FEATURE = "markscopies"
    }
}
