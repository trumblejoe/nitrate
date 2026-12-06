package dev.nitrate.desktop

import dev.nitrate.android.notifications.NewEpisodeNotifier
import dev.nitrate.android.notifications.NotificationChecks
import dev.nitrate.android.notifications.NotificationMemory
import dev.nitrate.android.notifications.NotificationShow
import dev.nitrate.android.notifications.SocialKind
import dev.nitrate.android.storage.KeyValues
import dev.nitrate.core.MediaServer
import dev.nitrate.core.partners.PartyAsk
import dev.nitrate.core.partners.PartyPrompt
import dev.nitrate.core.partners.ScheduleNews
import dev.nitrate.core.partners.SchedulePrompt
import dev.nitrate.core.partners.WatchGroup
import dev.nitrate.core.partners.WatchParty
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

/** Where a message is said (Windows' notifications through the tray); [open] is what a click opens ([dev.nitrate.mobile.ui.MobileApp]'s openItem), null for the app as it is. */
fun interface TrayMessages {
    fun show(title: String, text: String, open: String?)
}

/**
 * The PC's notifications, said in Windows' notification area while Nitrate runs: the phone's new
 * episodes and seasons, invites and group requests, and Group Watch Session reminders (the shared
 * [NotificationChecks]). The PC has no background worker, so the looks run while the app is open:
 * new episodes every 3 hours and soon after the server adds things, invites and requests every 15
 * minutes (and at once when the Companion says so), each party's reminder 15 minutes before it.
 * Clicking a message opens what it's about. The switches are the phone's, kept in [store].
 */
class DesktopNotifier(
    private val server: MediaServer,
    private val store: KeyValues,
    private val tray: TrayMessages,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val now: () -> Long = System::currentTimeMillis,
) : NewEpisodeNotifier {
    private fun flag(key: String, default: Boolean) = MutableStateFlow(store.get(key)?.toBooleanStrictOrNull() ?: default)

    // New episodes and seasons are off until switched on; what's for you (invites, requests, reminders) on until switched off.
    private val episodes = flag(EPISODES, false)
    private val seasons = flag(SEASONS, false)
    private val invites = flag(INVITES, true)
    private val requests = flag(REQUESTS, true)
    private val parties = flag(PARTIES, true)

    override val enabled: StateFlow<Boolean> = episodes
    override val seasonsEnabled: StateFlow<Boolean> = seasons
    override val invitesEnabled: StateFlow<Boolean> = invites
    override val partnerRequestsEnabled: StateFlow<Boolean> = requests
    override val partyRemindersEnabled: StateFlow<Boolean> = parties

    private fun set(flow: MutableStateFlow<Boolean>, key: String, on: Boolean) {
        flow.value = on
        store.put(key, on.toString())
    }

    private val checks = NotificationChecks(
        server,
        memory = object : NotificationMemory {
            override suspend fun seen(account: String) = store.get("seen:$account")?.toLongOrNull()
            override suspend fun setSeen(account: String, addedMs: Long) = store.put("seen:$account", addedMs.toString())
            override suspend fun notified(account: String) = store.get("notified:$account")?.split('\n')?.filter { it.isNotEmpty() }?.toSet().orEmpty()
            override suspend fun setNotified(account: String, keys: Set<String>) = store.put("notified:$account", keys.joinToString("\n"))
        },
        show = object : NotificationShow {
            override fun newEpisodes(seriesId: String, title: String, text: String, openItemId: String, seasons: Boolean) = tray.show(title, text, openItemId)
            override fun social(key: String, title: String, text: String, kind: SocialKind, openInvites: Boolean) =
                tray.show(title, text, if (openInvites) dev.nitrate.mobile.ui.OPEN_INVITES else null)
            override fun scheduleAsk(ask: ScheduleNews) {
                val prompt = SchedulePrompt.of(ask) ?: return
                tray.show(prompt.title, prompt.text, dev.nitrate.mobile.ui.SCHEDULE_PREFIX + ask.groupId)
            }
            override fun partyAsk(group: WatchGroup, ask: PartyAsk) =
                tray.show("Group Watch Session with ${PartyPrompt.names(group.others.map { it.name })}", "${ask.text}. Agree?", dev.nitrate.mobile.ui.PARTY_PREFIX + group.id)
            override fun party(groupId: String, title: String, text: String, party: WatchParty) =
                tray.show(title, text, dev.nitrate.mobile.ui.PARTY_PREFIX + groupId)
        },
        clock = { ms -> java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(java.util.Date(ms)) },
    )

    override suspend fun setEnabled(on: Boolean) { set(episodes, EPISODES, on); followEpisodes() }
    override suspend fun setSeasonsEnabled(on: Boolean) { set(seasons, SEASONS, on); followEpisodes() }
    override suspend fun setInvitesEnabled(on: Boolean) { set(invites, INVITES, on); followInvites() }
    override suspend fun setPartnerRequestsEnabled(on: Boolean) { set(requests, REQUESTS, on); followInvites() }
    override suspend fun setPartyRemindersEnabled(on: Boolean) {
        set(parties, PARTIES, on)
        if (!on) cancelParties()
        followInvites()
    }

    override suspend fun ensureScheduled() {
        followEpisodes()
        followInvites()
    }

    private var episodesJob: Job? = null
    private var invitesJob: Job? = null
    private var soonJob: Job? = null
    private val partyJobs = mutableMapOf<String, Job>()

    /** A look every 3 hours while either is on (the first straight away, which only notes where things stand the first time; until signed in, every 30 seconds). */
    @Synchronized
    private fun followEpisodes() {
        episodesJob?.cancel()
        episodesJob = if (!episodes.value && !seasons.value) null else scope.launch {
            while (true) {
                runCatching { check() }
                delay(if (server.currentAccountKey == null) SIGN_IN_WAIT_MS else EPISODES_EVERY_MS)
            }
        }
    }

    /** A look every 15 minutes while any is on (the Companion's push says a new invite at once besides). */
    @Synchronized
    private fun followInvites() {
        invitesJob?.cancel()
        invitesJob = if (!invites.value && !requests.value && !parties.value) null else scope.launch {
            while (true) {
                runCatching { checkInvites() }
                delay(if (server.currentAccountKey == null) SIGN_IN_WAIT_MS else INVITES_EVERY_MS)
            }
        }
    }

    @Synchronized
    override fun checkSoon() {
        if (soonJob?.isActive == true) return
        soonJob = scope.launch {
            delay(SOON_MS)
            runCatching { check() }
        }
    }

    // One look at a time (the timed one, one after a library change, the Companion's push), so nothing is said twice.
    private val looking = kotlinx.coroutines.sync.Mutex()

    override suspend fun check() = looking.withLock { checks.newEpisodes(episodes.value, seasons.value) }

    override suspend fun checkInvites() = looking.withLock { checks.invites(invites.value, requests.value, parties.value) }

    override fun tripNews(tripId: String, title: String, text: String) = tray.show(title, text, null)

    /** A wake-up per group, 15 minutes before its next party, replacing those set before. */
    override suspend fun scheduleParties(groups: List<WatchGroup>, nowMs: Long) {
        cancelParties()
        if (!parties.value) return
        groups.forEach { g ->
            val at = g.party?.nextReminderAt(nowMs) ?: return@forEach
            remindAt(g.id, g.seriesName, PartyPrompt.names(g.others.map { it.name }), at)
        }
    }

    @Synchronized
    private fun remindAt(groupId: String, title: String, with: String, atMs: Long) {
        partyJobs.remove(groupId)?.cancel()
        partyJobs[groupId] = scope.launch {
            var at = atMs
            while (true) {
                delay((at - now()).coerceAtLeast(0))
                if (!parties.value) return@launch
                at = runCatching { checks.partyDue(groupId, title, with, now()) }.getOrNull() ?: return@launch
            }
        }
    }

    @Synchronized
    private fun cancelParties() {
        partyJobs.values.forEach { it.cancel() }
        partyJobs.clear()
    }

    companion object {
        private const val EPISODES = "new_episodes"
        private const val SEASONS = "new_seasons"
        private const val INVITES = "watch_invites"
        private const val REQUESTS = "partner_requests"
        private const val PARTIES = "party_reminders"
        private const val EPISODES_EVERY_MS = 3 * 60 * 60_000L
        private const val INVITES_EVERY_MS = 15 * 60_000L
        private const val SOON_MS = 30_000L
        /** Not signed in yet (the app's just opened): looked again shortly. */
        private const val SIGN_IN_WAIT_MS = 30_000L
    }
}

/**
 * Nitrate's icon in Windows' notification area, put there with the first message (and gone when
 * Nitrate closes); each message is a Windows notification. Clicking one (or the icon) brings
 * Nitrate forward on what the last one was about. Nothing where the system has no tray.
 */
class DesktopTray(private val onOpen: (String?) -> Unit) : TrayMessages {
    private var icon: java.awt.TrayIcon? = null
    @Volatile private var lastOpen: String? = null

    override fun show(title: String, text: String, open: String?) {
        java.awt.EventQueue.invokeLater {
            val tray = icon ?: create() ?: return@invokeLater
            lastOpen = open
            tray.displayMessage(title, text, java.awt.TrayIcon.MessageType.NONE)
        }
    }

    private fun create(): java.awt.TrayIcon? {
        if (!java.awt.SystemTray.isSupported()) return null
        val image = DesktopTray::class.java.getResource("/nitrate-icon.png")?.let { javax.imageio.ImageIO.read(it) } ?: return null
        return runCatching {
            java.awt.TrayIcon(image, "Nitrate").apply {
                isImageAutoSize = true
                // A click on the message (Windows), or a double-click on the icon.
                addActionListener { onOpen(lastOpen) }
                java.awt.SystemTray.getSystemTray().add(this)
            }
        }.getOrNull()?.also { icon = it }
    }
}
