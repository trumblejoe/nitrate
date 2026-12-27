package dev.nitrate.android.notifications

import dev.nitrate.core.words.words
import dev.nitrate.android.words.string
import dev.nitrate.core.MediaServer
import dev.nitrate.core.notifications.NewEpisodes
import dev.nitrate.core.notifications.NewSeasons
import dev.nitrate.core.partners.AskPrompt
import dev.nitrate.core.partners.PartyAsk
import dev.nitrate.core.partners.PartyPrompt
import dev.nitrate.core.partners.ScheduleNews
import dev.nitrate.core.partners.SchedulePrompt
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.partners.WatchParty

/** How a device shows each kind of news: the phone's notifications, the PC's tray. */
interface NotificationShow {
    /** One per show, replacing the last ([seasons]: a new season rather than new episodes); a tap opens [openItemId]. */
    fun newEpisodes(seriesId: String, title: String, text: String, openItemId: String, seasons: Boolean)

    /** An invite or request, once per [key]; a tap opens the app ([openInvites]: on its invites prompt). */
    fun social(key: String, title: String, text: String, kind: SocialKind, openInvites: Boolean = false)

    /** A schedule change waiting for the user's yes or no ([title], [text] in the app's language); a tap opens the app on it. */
    fun scheduleAsk(ask: ScheduleNews, title: String, text: String)

    /** A postponement or "Not tonight" in [group]'s party waiting for the user's yes or no ([title], [text] in the app's language). */
    fun partyAsk(group: WatchGroup, ask: PartyAsk, title: String, text: String)

    /** A party about to start (the reminder); a tap opens the app on it. */
    fun party(groupId: String, title: String, text: String, party: WatchParty)
}

/** Which list an invite or request goes in (the phone's notification channels). */
enum class SocialKind { INVITE, REQUEST, TRIP, SIGN_IN }

/** What a device remembers per account between checks: the newest episode looked at, and what's been said. */
interface NotificationMemory {
    suspend fun seen(account: String): Long?
    suspend fun setSeen(account: String, addedMs: Long)
    suspend fun notified(account: String): Set<String>
    suspend fun setNotified(account: String, keys: Set<String>)
}

/**
 * What every device's notifier looks for, said through its own [show]: new seasons and episodes
 * of followed shows, invites, group requests and schedule changes, and watch party reminders. The
 * device decides when to look (WorkManager on the phone, while the app runs on the PC).
 */
class NotificationChecks(
    private val server: MediaServer,
    private val memory: NotificationMemory,
    private val show: NotificationShow,
    /** A time of day as this device says it ("8:00 PM"). */
    private val clock: (Long) -> String,
) {
    /** Posts a notification per show with new seasons or episodes since the last look. */
    suspend fun newEpisodes(episodesOn: Boolean, seasonsOn: Boolean) {
        if (!episodesOn && !seasonsOn) return
        val account = server.currentAccountKey ?: return
        // A whole season added at once is many episodes: look far enough back to see its first.
        val recent = server.recentEpisodes(RECENT)
        val seen = memory.seen(account)
        val newest = NewEpisodes.newestAdded(recent, seen ?: 0)
        // The first check only notes where things stand: no flood of old episodes.
        if (seen != null) {
            val followed = server.followedSeries()
            val seasons = if (seasonsOn) NewSeasons.alerts(recent, followed + server.watchedSeries(), seen) else emptyList()
            seasons.forEach { show.newEpisodes(it.seriesId, it.title.string(), it.text.string(), it.openItemId, seasons = true) }
            // A show that just started a season gets that notification, not one for its episodes.
            val announced = seasons.map { it.seriesId }.toSet()
            if (episodesOn) {
                NewEpisodes.alerts(recent, followed, seen).filter { it.seriesId !in announced }
                    .forEach { show.newEpisodes(it.seriesId, it.title.string(), it.text.string(), it.openItemId, seasons = false) }
            }
        }
        memory.setSeen(account, newest)
    }

    /** Posts each invite and request once (remembered per account, so a later check doesn't repeat it). */
    suspend fun invites(invitesOn: Boolean, requestsOn: Boolean, partyOn: Boolean) {
        if (!invitesOn && !requestsOn && !partyOn) return
        val account = server.currentAccountKey ?: return
        val notified = memory.notified(account)
        val fresh = mutableSetOf<String>()
        if (invitesOn) runCatching { server.watchInvites() }.getOrDefault(emptyList()).forEach { inv ->
            fresh += "i:" + inv.id
            if ("i:" + inv.id !in notified) show.social("i:" + inv.id, words("notify_invite_title").string(), inv.text.string(), SocialKind.INVITE)
        }
        // One look at the groups for both: invites into them, and watch party requests waiting for a yes or no.
        val partners = if (requestsOn || partyOn) runCatching { server.partners() }.getOrNull() else null
        if (requestsOn) partners?.incoming.orEmpty().forEach { r ->
            fresh += "r:" + r.id
            if ("r:" + r.id !in notified) show.social("r:" + r.id, words("notify_request_title", r.titleNames).string(), words("notify_request_text", r.fromName, r.titleNames).string(), SocialKind.REQUEST, openInvites = true)
        }
        // Asks to watch together from someone in a group (never the user's own), with the watch group requests.
        if (requestsOn) runCatching { server.watchAsks() }.getOrDefault(emptyList()).filter { it.open && !it.fromMe }.forEach { a ->
            fresh += "a:" + a.id
            val (title, text) = AskPrompt.question(a, clock)
            if ("a:" + a.id !in notified) show.social("a:" + a.id, title.string(), words("notify_ask_text", text).string(), SocialKind.REQUEST, openInvites = true)
        }
        // Schedule changes waiting for the user's yes or no (never their own: the asker counts as a yes).
        if (requestsOn) partners?.whole.orEmpty().forEach { g ->
            val ask = ScheduleNews.askOf(g) ?: return@forEach
            fresh += "s:" + ask.changeId
            if ("s:" + ask.changeId !in notified) SchedulePrompt.of(ask)?.let { show.scheduleAsk(ask, it.title.string(), it.text.string()) }
        }
        if (partyOn) partners?.sessions.orEmpty().forEach { g ->
            val ask = g.party?.ask?.takeIf { !it.voted && !it.mine } ?: return@forEach
            fresh += "p:" + ask.id
            if ("p:" + ask.id !in notified) show.partyAsk(g, ask, words("partners_party_with", PartyPrompt.names(g.others.map { it.name })).string(), words("partners_party_agree", ask.text).string())
        }
        // Administrators: devices waiting to sign back in (approved in the app, never from the notification), and ones that did by themselves.
        val now = dev.nitrate.android.nowMs()
        dev.nitrate.core.account.TrustedDevice.news(runCatching { server.trustedDevices() }.getOrDefault(emptyList()), now).forEach { d ->
            val key = if (d.waiting) "d:${d.key}:${d.askedAtMs}" else "b:${d.key}:${d.returnedAtMs}"
            fresh += key
            if (key !in notified) {
                val title = if (d.waiting) words("notify_return_waiting_title") else words("notify_returned_title")
                val text = if (d.waiting) words("notify_return_waiting_text", d.title) else words("notify_returned_text", d.title)
                show.social(key, title.string(), text.string(), SocialKind.SIGN_IN)
            }
        }
        // Keep only what's still open, so the list doesn't grow.
        memory.setNotified(account, fresh)
    }

    /**
     * A party reminder came due: one quick look at the party as it stands (postponed: wake again
     * 15 minutes before the new time; off, or the user can't make it: nothing), then the reminder
     * "Group Watch Session with Tommy & Suzy · 8:00 · S1:E4". Gives when to wake next (null: no need).
     */
    suspend fun partyDue(groupId: String, title: String, with: String, nowMs: Long): Long? {
        val party = server.watchParty(groupId) ?: return null
        // Pushed back since this wake-up was set: wake again in time for the new start.
        if (party.going && party.reminderAtMs > nowMs + 2 * 60_000L) return party.reminderAtMs
        if (party.going && !party.started && nowMs < party.startsAtMs + 10 * 60_000L) {
            val prompt = PartyPrompt.reminder(groupId, dev.nitrate.core.words.Words.plain(with), dev.nitrate.core.words.Words.plain(party.playsTitle ?: title), party)
            show.party(groupId, party.playsTitle ?: title, prompt.text.string().lineSequence().first(), party)
        }
        return party.nextReminderAt(maxOf(nowMs, party.startsAtMs))
    }

    companion object {
        private const val RECENT = 150
    }
}
