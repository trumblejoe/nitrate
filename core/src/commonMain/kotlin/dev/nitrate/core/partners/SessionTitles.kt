package dev.nitrate.core.partners

/**
 * Which of a group's titles its next Live Group Session plays, on the group's page (Companion
 * feature [FEATURE]). Only a group with one session for all its titles ([PartyTime.ONE]) has a
 * choice: any member makes it, for that session.
 */
object SessionTitles {
    const val FEATURE = "sessiontitles"

    /** Any member choosing the very part the next session plays, one already watched too ([PartyOption]). */
    const val PARTS = "sessionparts"

    private fun live(group: WatchGroup, info: PartnersInfo?): GroupWatchSession? =
        info?.live?.firstOrNull { it.live && it.channelId == null && GroupIds.same(it.runId, group.id) }

    private fun shared(group: WatchGroup): Boolean = group.allTitles.size > 1 && group.schedule?.party?.separate == false

    /** Whether [group]'s title (one of several, with a part left to watch: [hasNext]) can be chosen for the next session: it plays another as things stand, and hasn't begun. */
    fun canChoose(group: WatchGroup, hasNext: Boolean, info: PartnersInfo?, nowMs: Long): Boolean {
        val p = group.party ?: return false
        return hasNext && shared(group) && group.schedule?.party?.titles == PartyTime.ONE && !p.skipped && !p.started && nowMs < p.startsAtMs + WatchParty.GRACE_MS &&
            p.runId != null && p.runId != group.id && live(group, info) == null
    }

    /** Whether [group]'s title is the one of several the session going on, or the next one, plays: its card says "Live session". */
    fun plays(group: WatchGroup, info: PartnersInfo?, nowMs: Long): Boolean {
        if (!shared(group)) return false
        live(group, info)?.let { return it.runId == group.id }
        val p = group.party ?: return false
        return p.runId == group.id && !p.skipped && !(p.started && nowMs >= p.startsAtMs)
    }
}
