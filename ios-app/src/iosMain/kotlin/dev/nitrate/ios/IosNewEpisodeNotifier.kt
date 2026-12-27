package dev.nitrate.ios

import dev.nitrate.android.words.string
import dev.nitrate.core.words.joined
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.nitrate.android.notifications.NewEpisodeNotifier
import dev.nitrate.android.notifications.NotificationChecks
import dev.nitrate.android.notifications.NotificationMemory
import dev.nitrate.android.notifications.NotificationShow
import dev.nitrate.android.notifications.SocialKind
import dev.nitrate.android.nowMs
import dev.nitrate.core.MediaServer
import dev.nitrate.core.partners.PartyAsk
import dev.nitrate.core.partners.ScheduleNews
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.partners.WatchParty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNUserNotificationCenter

/**
 * New episodes, new seasons, invites and watch group requests on iOS, decided exactly as on
 * Android and Windows ([NotificationChecks]; the first check for episodes only notes where things
 * stand). Checks happen when iOS gives the app background time (BGAppRefreshTask, scheduled by the
 * Swift app), soon after the server says things were added, and for invites at once when the
 * Companion says so while the app is open; a notification's tap opens what it's about ([IosApp.openItem]).
 */
class IosNewEpisodeNotifier(private val server: MediaServer, private val store: DataStore<Preferences>) : NewEpisodeNotifier {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val enabledKey = booleanPreferencesKey("new_episodes")
    private val seasonsKey = booleanPreferencesKey("new_seasons")
    private val invitesKey = booleanPreferencesKey("watch_invites")
    private val requestsKey = booleanPreferencesKey("partner_requests")
    private val lookedKey = longPreferencesKey("episodes_looked")
    private fun notifiedKey(account: String) = stringSetPreferencesKey("notified:$account")
    private fun seenKey(account: String) = longPreferencesKey("seen:$account")

    override val enabled: Flow<Boolean> = store.data.map { it[enabledKey] ?: false }
    override val seasonsEnabled: Flow<Boolean> = store.data.map { it[seasonsKey] ?: false }

    override suspend fun setEnabled(on: Boolean) {
        store.edit { it[enabledKey] = on }
    }

    override suspend fun setSeasonsEnabled(on: Boolean) {
        store.edit { it[seasonsKey] = on }
    }

    // Background refresh is asked for by the Swift app whenever it goes to the background.
    override suspend fun ensureScheduled() = Unit

    private val partyKey = booleanPreferencesKey("party_reminders")

    /** Watch party reminders: on until switched off. */
    override val partyRemindersEnabled: Flow<Boolean> = store.data.map { it[partyKey] ?: true }

    override suspend fun setPartyRemindersEnabled(on: Boolean) {
        store.edit { it[partyKey] = on }
        if (!on) clearParties()
    }

    /**
     * One local notification per group, 15 minutes before its next watch party, on a calendar
     * trigger (no push service). iOS gives the app no time to look again when it fires, so the
     * text is what the group's party said when the groups last loaded; each load (opening the app,
     * the background refresh, a postponement heard while open) sets them again, and a party that's
     * off or that the user can't make sets none.
     */
    override suspend fun scheduleParties(groups: List<dev.nitrate.core.partners.WatchGroup>, nowMs: Long) {
        clearParties()
        if (!partyRemindersEnabled.first()) return
        val center = UNUserNotificationCenter.currentNotificationCenter()
        groups.forEach { g ->
            val party = g.party ?: return@forEach
            val at = party.nextReminderAt(nowMs) ?: return@forEach
            // This party's own reminder knows its time and part; the one after it only its time.
            val shown = if (at == party.reminderAtMs) party else party.copy(atMs = party.nextAtMs, startsAtMs = party.nextAtMs, delays = emptyList(), ask = null)
            val with = dev.nitrate.core.partners.PartyPrompt.names(g.others.map { it.name })
            val body = listOfNotNull(
                dev.nitrate.core.words.words("partners_party_with", with), shown.clock,
                shown.partLabel.takeIf { at == party.reminderAtMs }?.let { dev.nitrate.core.words.Words.plain(it) },
            ).joined().string()
            val content = UNMutableNotificationContent().apply {
                setTitle(g.seriesName)
                setBody(body)
                setUserInfo(mapOf<Any?, Any?>(PARTY to g.id))
            }
            val date = platform.Foundation.NSDate(timeIntervalSinceReferenceDate = at / 1000.0 - 978_307_200.0)
            val parts = platform.Foundation.NSCalendar.currentCalendar.components(
                platform.Foundation.NSCalendarUnitYear or platform.Foundation.NSCalendarUnitMonth or platform.Foundation.NSCalendarUnitDay or
                    platform.Foundation.NSCalendarUnitHour or platform.Foundation.NSCalendarUnitMinute,
                fromDate = date,
            )
            val trigger = platform.UserNotifications.UNCalendarNotificationTrigger.triggerWithDateMatchingComponents(parts, repeats = false)
            center.addNotificationRequest(UNNotificationRequest.requestWithIdentifier(PARTY_PREFIX + g.id, content, trigger), null)
        }
    }

    private suspend fun clearParties() {
        val center = UNUserNotificationCenter.currentNotificationCenter()
        val ids = kotlinx.coroutines.suspendCancellableCoroutine<List<String>> { done ->
            center.getPendingNotificationRequestsWithCompletionHandler { list ->
                done.resumeWith(Result.success(list.orEmpty().mapNotNull { (it as? UNNotificationRequest)?.identifier?.takeIf { id -> id.startsWith(PARTY_PREFIX) } }))
            }
        }
        if (ids.isNotEmpty()) center.removePendingNotificationRequestsWithIdentifiers(ids)
    }

    override fun checkSoon() {
        scope.launch {
            delay(30_000)
            runCatching { check() }
        }
    }

    // One look at a time (the Companion's push, coming back into view, the background refresh), so nothing is said twice.
    private val looking = Mutex()

    private val checks = NotificationChecks(
        server,
        memory = object : NotificationMemory {
            override suspend fun seen(account: String) = store.data.first()[seenKey(account)]
            override suspend fun setSeen(account: String, addedMs: Long) { store.edit { it[seenKey(account)] = addedMs } }
            override suspend fun notified(account: String) = store.data.first()[notifiedKey(account)].orEmpty()
            override suspend fun setNotified(account: String, keys: Set<String>) { store.edit { it[notifiedKey(account)] = keys } }
        },
        show = object : NotificationShow {
            // One per show: a later check replaces it.
            override fun newEpisodes(seriesId: String, title: String, text: String, openItemId: String, seasons: Boolean) = post("show-$seriesId", title, text, openItemId)
            override fun social(key: String, title: String, text: String, kind: SocialKind, openInvites: Boolean) =
                post("social-$key", title, text, if (openInvites) dev.nitrate.mobile.ui.OPEN_INVITES else null)
            override fun scheduleAsk(ask: ScheduleNews, title: String, text: String) =
                post("social-s:${ask.changeId}", title, text, dev.nitrate.mobile.ui.SCHEDULE_PREFIX + ask.groupId)
            override fun partyAsk(group: WatchGroup, ask: PartyAsk, title: String, text: String) =
                post("social-p:${ask.id}", title, text, dev.nitrate.mobile.ui.PARTY_PREFIX + group.id)
            // Never asked for here: reminders are set ahead on a calendar trigger ([scheduleParties]).
            override fun party(groupId: String, title: String, text: String, party: WatchParty) = Unit
        },
        clock = { dev.nitrate.mobile.platform.formatTime(it) },
    )

    override suspend fun check() {
        // The groups as they stand set the watch party reminders again.
        if (partyRemindersEnabled.first()) runCatching { scheduleParties(server.partners().sessions, nowMs()) }
        looking.withLock { checks.newEpisodes(enabled.first(), seasonsEnabled.first()) }
    }

    /** Watch-together invites and watch group requests: on until switched off (they're for you). */
    override val invitesEnabled: Flow<Boolean> = store.data.map { it[invitesKey] ?: true }
    override val partnerRequestsEnabled: Flow<Boolean> = store.data.map { it[requestsKey] ?: true }

    override suspend fun setInvitesEnabled(on: Boolean) { store.edit { it[invitesKey] = on } }
    override suspend fun setPartnerRequestsEnabled(on: Boolean) { store.edit { it[requestsKey] = on } }

    /** Says each invite and request once. Until iOS lets Nitrate notify, nothing is looked for, so none counts as said when it wasn't. */
    override suspend fun checkInvites() {
        if (!dev.nitrate.mobile.platform.notificationsAllowed()) return
        looking.withLock { checks.invites(invitesEnabled.first(), partnerRequestsEnabled.first(), partyRemindersEnabled.first()) }
    }

    /** iOS gave background time: invites every time, new episodes (a heavier look) every 3 hours at most. */
    suspend fun backgroundLook() {
        runCatching { checkInvites() }
        val now = nowMs()
        val last = store.data.first()[lookedKey] ?: 0
        if (now - last in 0 until EPISODES_EVERY_MS) return
        check()
        store.edit { it[lookedKey] = now }
    }

    override fun tripNews(tripId: String, title: String, text: String) {
        val content = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(text)
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(UNNotificationRequest.requestWithIdentifier("trip-$tripId", content, null), null)
    }

    /** [open]: what a tap opens ([IosApp.openItem]'s words), null for the app as it is. */
    private fun post(id: String, title: String, text: String, open: String?) {
        val content = UNMutableNotificationContent().apply {
            setTitle(title)
            setBody(text)
            setSound(platform.UserNotifications.UNNotificationSound.defaultSound)
            if (open != null) setUserInfo(mapOf<Any?, Any?>(ITEM to open))
        }
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(UNNotificationRequest.requestWithIdentifier(id, content, null), null)
    }

    companion object {
        /** What a notification opens (an item, the invites, a group's schedule change or session), in its user info. */
        const val ITEM = "nitrateItem"

        /** The group whose watch party a reminder is for, in its user info. */
        const val PARTY = "nitrateParty"
        private const val PARTY_PREFIX = "party-"
        private const val EPISODES_EVERY_MS = 3 * 60 * 60_000L
    }
}
