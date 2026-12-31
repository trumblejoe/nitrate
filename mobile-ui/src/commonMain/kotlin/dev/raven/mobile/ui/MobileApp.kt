@file:OptIn(ExperimentalSharedTransitionApi::class)

package dev.raven.mobile.ui

import dev.raven.core.words.Words
import dev.raven.android.words.text
import dev.raven.mobile.ui.res.Res
import dev.raven.mobile.ui.res.mobile_app_message
import dev.raven.mobile.ui.res.mobile_app_session_failed
import dev.raven.mobile.ui.res.mobile_app_title_missing
import dev.raven.mobile.ui.res.mobile_app_ok
import dev.raven.mobile.ui.res.mobile_app_play_on_failed
import dev.raven.mobile.ui.res.mobile_app_play_on_failed_hint
import dev.raven.mobile.ui.res.mobile_app_start_failed
import dev.raven.mobile.ui.res.mobile_app_start_failed_hint
import kotlinx.coroutines.flow.first
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.NavController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.toRoute
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.compose.runtime.collectAsState
import dev.raven.android.AppContainer
import dev.raven.core.downloads.DownloadState
import dev.raven.core.model.ItemKind
import dev.raven.core.model.MediaItem
import dev.raven.core.model.SessionState
import dev.raven.core.plugins.GuardAction
import dev.raven.core.plugins.GuardDecision
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Serializable object ConnectRoute

/** "Who's watching?": the accounts saved on this device. */
@Serializable object ProfilesRoute
@Serializable data class LoginRoute(val serverUrl: String, val serverName: String, val userName: String = "")

/** Bringing back the saved account [key], whose sign-in the server refused; [picked]: chosen from the accounts, its PIN already asked. */
@Serializable data class ComeBackRoute(val key: String, val serverUrl: String, val serverName: String, val userName: String, val picked: Boolean = false) {
    constructor(a: dev.raven.core.model.SavedAccount, picked: Boolean) : this(a.key, a.serverUrl, a.serverName, a.userName, picked)
}
@Serializable object OfflineRoute
@Serializable object MainRoute
@Serializable object StatsRoute
@Serializable object DiaryRoute
@Serializable object ComingUpRoute
@Serializable object YouRoute
@Serializable data class LibraryRoute(val libraryId: String, val section: String? = null)
/** [artKey] names the card it was opened from, so its artwork can morph into the page. */
/** [group]: opened from that watch group's card on Home's Watching together row (plays from the page count as from the card). [show]: an episode's show, for Back ([openDetails]). */
@Serializable data class DetailsRoute(val itemId: String, val seasonId: String? = null, val artKey: String? = null, val group: String? = null, val playlist: String? = null, val collection: String? = null, val show: String? = null)
/** A playlist's page; [at]: opened at that title's entry (a "Continue your playlists" card). */
@Serializable data class PlaylistRoute(val playlistId: String, val group: String? = null, val at: String? = null, val collection: String? = null)
/** The versions in one of the Playlists page's stacks: the one holding [playlistId], in the library [libraryId]. */
@Serializable data class PlaylistVersionsRoute(val libraryId: String, val playlistId: String)
/** A watch group's page ([titleId]: which of its titles to show first). */
@Serializable data class GroupRoute(val groupId: String, val titleId: String? = null)
/** A watch group's whole conversation on one of its titles. */
/** The user's watch groups (Home's Watching together heading, with more than one group). */
@Serializable object WatchGroupsRoute
@Serializable data class GroupChatRoute(val groupId: String, val titleId: String)
@Serializable data class PersonRoute(val personId: String, val name: String, val studio: String? = null, val year: Int? = null)

/** Admin: an item's metadata, identity, images and refresh. */
@Serializable data class ManageItemRoute(val itemId: String, val images: Boolean = false, val run: Boolean = false)

/** Admin: the whole server (tasks, activity, devices, users). */
@Serializable object ServerAdminRoute
@Serializable object LibraryHealthRoute
@Serializable object HouseholdDevicesRoute
/** The user's watch orders; [all]: every one there is, to choose from. */
@Serializable data class WatchOrdersRoute(val all: Boolean = false)
/** Settings → Watch orders (admins), and its pages: one list ([name]), the names that don't match, the admins' own lists and one of them being put together ([name] null: a new one). */
@Serializable object WatchOrderSettingsRoute
@Serializable data class WatchOrderListRoute(val id: String)
@Serializable object WatchOrderNamesRoute
@Serializable object OwnListsRoute
@Serializable data class OwnListRoute(val id: String? = null)
@Serializable object ReportsRoute
@Serializable object GuideRoute
@Serializable object PlaybackOverviewRoute

/**
 * Settings → Tools → Check with your phone ([dev.raven.core.setup.PhoneCheck]; Android phones and
 * iPhones): the TV & receiver check watched by the phone, then the audio sync check, in one sitting.
 * Opened from a TV's Checkup asking ([asked]): that TV ([tv], its device id) already chosen, and what
 * its Checkup says is due ([tvCheck], [onlyNew], [audioSync]) chosen to run.
 */
@Serializable data class PhoneCheckRoute(
    val tv: String? = null,
    val asked: Boolean = false,
    val tvCheck: Boolean = true,
    val onlyNew: Boolean = false,
    val audioSync: Boolean = true,
)

/** Settings → Tools → Checkup ([dev.raven.core.setup.Checkup]). */
@Serializable object CheckupRoute

/** Settings → Tools → What this device plays ([dev.raven.core.playback.DevicePlays]). */
@Serializable object DevicePlaysRoute
@Serializable object ImagesOverviewRoute
@Serializable object FreeSpaceRoute
@Serializable object OffsiteRoute
@Serializable object ScheduledTasksRoute
@Serializable data class ScheduledTaskRoute(val id: String)
@Serializable object ServerStatsRoute

/** Settings → Tools → Skip marks ([dev.raven.core.companion.SkipMarks]), and one show or film's. */
@Serializable object SkipMarksRoute
@Serializable data class SkipDetailRoute(val itemId: String)
@Serializable object QueryAnalyzerRoute
@Serializable object ChannelsRoute

/** Tonight: a movie night. */
@Serializable object MovieNightRoute
@Serializable object DiscoverRoute

/** A movie night this user joined from their phone: vote on tonight's three. */
@Serializable object JoinedNightRoute
@Serializable object WatchPartnersRoute
@Serializable data class ChannelEditorRoute(val channelId: String = "")
@Serializable object ServerAddressesRoute
@Serializable object LicensesRoute
@Serializable data class SettingsPageRoute(val page: String)

/** A page of the user's own rows; [editNow] opens the editor straight away (just created). */
@Serializable data class CustomPageRoute(val pageId: String, val editNow: Boolean = false)

/** [queue] is comma-separated item ids to play after [itemId]; [local] plays the downloaded file. */
/** [clipEndMs] >= 0: a stretch ("Watch from here" in Catch up) from [startMs] to there, not reported to the server. */
@Serializable data class PlayerRoute(
    val itemId: String, val fromStart: Boolean = false, val queue: String = "", val local: Boolean = false, val startMs: Long = -1, val clipEndMs: Long = -1,
    /** A test play from the playback overview; [queue] then holds the titles still to test. */
    val test: Boolean = false,
    /** Tuned in to alone: the channel, and when the program began on its schedule; what follows is asked for as it ends. */
    val channel: String = "", val channelStartMs: Long = 0,
)

/** The dark page between one player and the next, while the next one is checked ([RollingOn]). */
@Serializable object RollingOnRoute

/** Catch up: pictures from what was last watched, for [AppContainer.catchUpAsk]. */
@Serializable object CatchUpRoute

/** Reading a comic from a Books library. */
@Serializable data class ComicRoute(val itemId: String)

/** A remote control for another device's playback. */
@Serializable data class RemoteRoute(val sessionId: String)

/** A destination that provides its animation scope, for shared artwork transitions. */
inline fun <reified T : Any> NavGraphBuilder.screen(
    /** How it comes in, from where it's opened (null: as every page does). */
    noinline enter: (androidx.compose.animation.AnimatedContentTransitionScope<NavBackStackEntry>.() -> androidx.compose.animation.EnterTransition?)? = null,
    noinline content: @Composable (NavBackStackEntry) -> Unit,
) {
    // Left out entirely when null, so the page keeps the app's own transitions.
    if (enter != null) composable<T>(enterTransition = enter) { entry -> CompositionLocalProvider(LocalNavAnimatedScope provides this) { content(entry) } }
    else composable<T> { entry -> CompositionLocalProvider(LocalNavAnimatedScope provides this) { content(entry) } }
}

/** Shared by every screen: the container, navigation, and play-with-plugin-checks. */
/** What a card's Play (for a mouse) plays: videos, and shows and seasons through their episode. */
private val CARD_PLAY_KINDS = setOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.VIDEO, ItemKind.MUSIC_VIDEO, ItemKind.SERIES, ItemKind.SEASON)

class AppActions(
    val container: AppContainer,
    val nav: NavController,
    /** Outlives screens: for work started from a tap, like finding a show's next episode. */
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    /** Plays from a moment (a line found by "search what people say"), with plugin checks. */
    private val playAt: ((MediaItem, Long) -> Unit)? = null,
    val play: (MediaItem, Boolean) -> Unit,
    /** Home's "Watching together" row: its cards' own taps and long presses (null elsewhere). */
    val cards: TogetherCards? = null,
    /**
     * Before telling another device to play an item ("Play on…", the remote): the plugins' guards,
     * asked here on the phone; what to send, or null to send nothing.
     */
    private val beforeSending: suspend (MediaItem) -> MediaItem? = { it },
    /** What an item plays and opens as: on a details page opened from a watch group's card, its title's parts as that card's ([fromGroup]). */
    private val tag: (MediaItem) -> MediaItem = { it },
    /** Before a playlist or collection is shuffled: the plugins' guards; what to queue, or null for nothing. */
    private val beforeShuffle: suspend (List<MediaItem>) -> List<MediaItem>? = { it },
) {
    /** The same, with a row's own handling of its cards. */
    fun withCards(cards: TogetherCards) = AppActions(container, nav, scope, playAt, play, cards, beforeSending, tag, beforeShuffle)

    /** [item] as playing it from this page would have it: a watch group's, on that group's page. */
    fun asPlayed(item: MediaItem): MediaItem = tag(item)

    /**
     * For a details page opened from watch group [groupId]'s card (null: opened any other way, this
     * as it is): the parts of that group's titles play, are sent ("Play on…") and open from that
     * card ([MediaItem.watchGroupId], so the guards and the player get its `PlayOrigin`), exactly
     * as from the card; anything else on the page (a trailer, something similar) as from anywhere.
     */
    fun fromGroup(groupId: String?): AppActions {
        if (groupId == null) return this
        val tagged: (MediaItem) -> MediaItem = { item -> if (container.detailsOrigin(groupId, item) != null) item.copy(watchGroupId = groupId) else item }
        return AppActions(
            container, nav, scope, playAt?.let { p -> { item, ms -> p(tagged(item), ms) } }, { item, fromStart -> play(tagged(item), fromStart) },
            cards, { item -> beforeSending(tagged(item)) }, tagged, beforeShuffle,
        )
    }

    /**
     * Runs the guards (`PluginRegistry.checkBeforePlay`) on this phone before [item] is sent to
     * another device to play, showing any question here: what to send, or null when nothing should go.
     */
    suspend fun checkBeforeSending(item: MediaItem): MediaItem? = beforeSending(item)

    /**
     * For a details page opened from playlist [playlistId] (null: opened any other way, this as it is):
     * what plays from it is a sitting of that playlist (its own record and resume points).
     */
    fun fromPlaylist(playlistId: String?): AppActions = if (playlistId == null) this else tagging {
        // A rewatch, or a show or film on a watchlist, is that title's only: something similar opened from the page isn't part of it.
        if (!dev.raven.core.playlists.PlaylistRuns.carries(playlistId, it)) it else it.copy(playlistId = playlistId)
    }

    /** The rewatch or watchlist [item] is watched in on this page, for the pages opened from it; null: none. */
    fun rewatchOf(item: MediaItem): String? = tag(item).playlistId?.takeIf(dev.raven.core.playlists.PlaylistRuns::isApart)

    /** For [collectionId]'s page and those opened from it (null: this as it is): what plays from there is checked against what the user has watched of it. */
    fun fromCollection(collectionId: String?): AppActions = if (collectionId == null) this else tagging { it.copy(collectionId = collectionId) }

    private fun tagging(mark: (MediaItem) -> MediaItem): AppActions {
        val tagged: (MediaItem) -> MediaItem = { item -> mark(tag(item)) }
        return AppActions(
            container, nav, scope, playAt?.let { p -> { item, ms -> p(tagged(item), ms) } }, { item, fromStart -> play(tagged(item), fromStart) },
            cards, { item -> beforeSending(tagged(item)) }, tagged, beforeShuffle,
        )
    }

    /** The watch group whose card [item]'s details page counts plays for (see [fromGroup]); null elsewhere. */
    fun groupOf(item: MediaItem): String? = tag(item).watchGroupId

    /** Plays [item] from [startMs] (falls back to resuming). */
    fun playFrom(item: MediaItem, startMs: Long) = playAt?.invoke(item, startMs) ?: play(item, false)

    val server get() = container.server

    /**
     * Where tapping an item goes. Seasons open their series with that season selected. [details]: from a
     * Details button, which opens the page even while the card's group is watching, or about to (a tap asks to join them, or to start).
     */
    fun open(item: MediaItem, artKey: String? = null, details: Boolean = false) {
        val pageAnyway = details && container.partners.value.let { it?.liveOn(item.watchGroupId) != null || dev.raven.core.partners.TogetherRow.readyOn(item, it) != null }
        if (!pageAnyway && cards?.select(item) == true) return
        val series = item.seriesId
        // A Watching together card's details page remembers its group (plays from there count as from the card).
        val group = tag(item).watchGroupId
        val playlistId = item.playlistId
        when {
            // A "Continue your playlists" card: its playlist, at this entry.
            // (A rewatch's, or a show's or film's on a watchlist, opens the title's own page, in it.)
            item.opensPlaylist && playlistId != null -> nav.navigate(PlaylistRoute(playlistId, group = group, at = item.id))
            item.kind == ItemKind.SEASON && series != null -> nav.openDetails(DetailsRoute(series, seasonId = item.id, group = group, playlist = tag(item).playlistId, collection = tag(item).collectionId))
            item.kind == ItemKind.LIBRARY -> nav.navigate(LibraryRoute(item.id))
            item.kind == ItemKind.PLAYLIST -> nav.navigate(PlaylistRoute(item.playlistId?.takeIf { item.isListed && dev.raven.core.playlists.PlaylistRuns.playlist(it) == item.id } ?: item.id, group = group, collection = tag(item).collectionId))
            // Opened from a playlist: its plays stay sittings of that playlist.
            else -> nav.openDetails(DetailsRoute(item.id, artKey = artKey, group = group, playlist = tag(item).playlistId, collection = tag(item).collectionId, show = series))
        }
    }

    /**
     * Play on a card, for a mouse (the button shown while the pointer is over it): the same guarded
     * [play] as everywhere, a show or season its episode (core `PlayTargets`, in the guarded path).
     * Null where a card has nothing to play (people, libraries, an episode not there yet) or taps
     * of its own (a Watching together card, a "Continue your playlists" card).
     */
    fun cardPlay(item: MediaItem): (() -> Unit)? {
        if (item.playlistCard || cards?.shares(item) == true || item.isMissing) return null
        if (item.kind !in CARD_PLAY_KINDS) return null
        return { play(item, false) }
    }

    /** Plays a movie or episode (resuming), a show's next episode, or opens anything else. */
    fun playOrOpen(item: MediaItem) {
        if (cards?.select(item) == true) return
        when {
            // A title whose day on its schedule hasn't come: its playlist.
            !item.playsNow -> open(item)
            item.isPlayable -> play(item, false)
            item.kind == ItemKind.SERIES -> scope.launch {
                val next = container.episodeToPlay(item)
                // A watch group's card plays from that group's card.
                if (next != null) play(next.copy(watchGroupId = item.watchGroupId), false) else open(item)
            }
            else -> open(item)
        }
    }

    /**
     * Plays [items] from [start] ([shuffle]: in a random order). Songs go to the listening player,
     * which carries on while browsing (the mini player shows it); anything else to the player.
     */
    fun playItems(items: List<MediaItem>, start: Int = 0, shuffle: Boolean = false) {
        val listening = container.listening
        if (listening != null && items.isNotEmpty() && items.all { it.kind == ItemKind.AUDIO }) return listening.play(items, start, shuffle)
        val rest = items.drop(start)
        if (!shuffle) return playQueue(rest.map { it.id })
        // From a playlist's or collection's page ([tag]): what's ahead of the user in it is asked about first.
        scope.launch { beforeShuffle(rest.shuffled().map(tag))?.let { left -> playQueue(left.map { it.id }) } }
    }

    /** Plays what a channel gave: it moves the user's place there, not their own marks. The next program follows as it ends. */
    fun playChannel(playing: dev.raven.core.channels.ChannelPlaying) {
        container.playlists.startedOnChannel(playing)
        nav.navigate(PlayerRoute(playing.itemId, fromStart = true, channel = playing.channelId, channelStartMs = playing.startMs))
    }

    /** Plays the first id, queueing the rest; queues start from the beginning and skip plugin checks. */
    fun playQueue(ids: List<String>) {
        val first = ids.firstOrNull() ?: return
        nav.navigate(PlayerRoute(first, fromStart = true, queue = ids.drop(1).joinToString(",")))
    }
}

/** [MobileApp]'s openItem with this in front plays the item instead of opening it (home-screen widgets). */
const val PLAY_ITEM_PREFIX = "play:"

/** [MobileApp]'s openItem with this in front opens that group's watch party (a tapped reminder). */
const val PARTY_PREFIX = "party:"

/** A tapped schedule change request: `schedule:<group id>` opens that group's Yes/No. */
const val SCHEDULE_PREFIX = "schedule:"

/** A tapped invite: opens Watch groups, where invites wait with Accept and Decline. */
const val OPEN_INVITES = "invites:"

@Composable
fun MobileApp(container: AppContainer, openItem: kotlinx.coroutines.flow.MutableStateFlow<String?> = kotlinx.coroutines.flow.MutableStateFlow(null)) {
    var start by remember { mutableStateOf<Any?>(null) }
    // Outlives individual screens, for syncing watch state from downloads.
    val appScope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val state = container.server.restoreSession()
        start = when {
            container.shouldPickProfile(state) -> ProfilesRoute
            // The same start as signing in: the account, what the Companion offers, watch groups, the live connection.
            state == SessionState.VALID -> { container.onSignedIn(offerSetup = false); appScope.launch { container.downloads.syncWatchState(); container.downloads.refreshSmart() }; MainRoute }
            state == SessionState.UNREACHABLE -> OfflineRoute
            // Refused: the server and account are known, so they're brought back, never asked for.
            else -> container.refusedAccount()?.let { ComeBackRoute(it, picked = false) } ?: ConnectRoute
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val startRoute = start
        if (startRoute == null) {
            Splash()
            return@Surface
        }

        val nav = rememberNavController()
        val scope = rememberCoroutineScope()
        // A plugin's question before playing (e.g. an unwatched earlier episode).
        var pending by remember { mutableStateOf<Pair<GuardDecision.Ask, CompletableDeferred<GuardAction>>?>(null) }

        // After signing out: the other saved accounts, or sign in afresh.
        fun signedOut() {
            scope.launch {
                val next: Any = if (container.server.savedAccounts().isNotEmpty()) ProfilesRoute else ConnectRoute
                nav.navigate(next) { popUpTo(0) { inclusive = true } }
            }
        }

        // A downloaded item plays from the device, online or not.
        fun playerRoute(itemId: String, fromStart: Boolean) =
            PlayerRoute(itemId, fromStart, local = container.downloads.find(itemId)?.state == DownloadState.COMPLETED)

        val cast = dev.raven.mobile.platform.rememberCast()

        // Casting: Play sends it to the Chromecast (Jellyfin's receiver plays it from the server).
        suspend fun casts(target: dev.raven.core.model.MediaItem, fromStart: Boolean, startMs: Long? = null): Boolean =
            cast != null && cast.state.value.connected != null && target.kind != dev.raven.core.model.ItemKind.TV_CHANNEL &&
                castTo(container, cast, null, castPlayFor(container, target, fromStart, startMs))

        // From a place: a playlist's, rewatch's or group's title goes to the Chromecast from where that left it.
        suspend fun goAt(target: dev.raven.core.model.MediaItem, startMs: Long) {
            if ((target.playlistId != null || target.watchGroupId != null) && casts(target, false, startMs)) return
            nav.navigate(playerRoute(target.id, false).copy(startMs = startMs), RollingOn.inPlace)
        }

        suspend fun go(target: dev.raven.core.model.MediaItem, fromStart: Boolean) {
            // A book opens in the reader, from wherever Play was pressed.
            if (target.kind == dev.raven.core.model.ItemKind.BOOK) return nav.navigate(ComicRoute(target.id), RollingOn.inPlace)
            if (casts(target, fromStart)) return
            // A song plays in the listening player, its album queued around it.
            val listening = container.listening
            // A book carries on where it was left (from the start when asked, or once it was finished).
            if (target.kind == dev.raven.core.model.ItemKind.AUDIOBOOK && listening != null) {
                // A downloaded book read offline has a newer place on the device than the server's.
                val download = container.downloads.find(target.id)?.takeIf { it.state == DownloadState.COMPLETED }
                val from = when {
                    fromStart -> 0L
                    download != null -> container.downloads.resumePositionMs(download)
                    target.user.played -> 0L
                    else -> target.user.positionMs
                }
                listening.play(listOf(target), startMs = from)
                return nav.navigate(NowPlayingRoute, RollingOn.inPlace)
            }
            if (target.kind == dev.raven.core.model.ItemKind.AUDIO && listening != null) {
                val album = target.albumId?.let { runCatching { container.server.albumTracks(it) }.getOrNull() }.orEmpty()
                val at = album.indexOfFirst { it.id == target.id }
                return if (at >= 0) listening.play(album, at) else listening.play(listOf(target))
            }
            // After a break, the Catch up page first (never for a download, which may be playing offline).
            val route = playerRoute(target.id, fromStart)
            val catchUp = !fromStart && !route.local && container.catchUpDue(target)
            currentCoroutineContext().ensureActive()
            if (catchUp) nav.navigate(CatchUpRoute, RollingOn.inPlace) else nav.navigate(route, RollingOn.inPlace)
        }

        // Telling another device to play (Play on…, the remote): the same guards, asked on the phone first.
        suspend fun checkedForSending(item: dev.raven.core.model.MediaItem): dev.raven.core.model.MediaItem? =
            // Locked on this device: the parent PIN here first (the TV asks for its own as well).
            if (!container.mayPlay(item)) null else container.plugins.checkBeforeSending(item, { ask ->
                val answer = CompletableDeferred<GuardAction>()
                pending = ask to answer
                answer.await().also { pending = null }
            }, dev.raven.core.partners.PlayOrigin.of(item).takeIf { it is dev.raven.core.partners.PlayOrigin.GroupCard }) { container.server.setPlayed(it, true) }

        // To the player at once as Play is pressed, and on from one to the next, never by way of the page underneath.
        val rolling = remember(nav) { RollingOn(nav, onGivenUp = { container.groupSessions.leave() }) }

        // A plugin's checks, then play: from the start, resuming, or from [startMs]. [origin]: where it's
        // played from (null: a watch group's card by its item's group, else elsewhere), handed on to the player.
        fun guarded(picked: dev.raven.core.model.MediaItem, fromStart: Boolean, startMs: Long?, origin: dev.raven.core.partners.PlayOrigin? = null): Job? {
                val pressed = dev.raven.android.nowMs()
                // Played here, in the video player: not on a TV being chosen for, nor on the Chromecast.
                val here = ChooseForTv.target.value == null && cast?.state?.value?.connected == null && dev.raven.core.playback.PlayTargets.opensPlayer(picked)
                var plays = picked
                val from = origin ?: dev.raven.core.partners.PlayOrigin.of(picked).takeIf { it is dev.raven.core.partners.PlayOrigin.GroupCard }
                fun checked() = scope.launch {
                    // The press answered on screen before anything else, however quick the checks are.
                    if (here) rolling.shown()
                    // A show or season: its next episode (else its first) is what plays.
                    val item = if (dev.raven.core.playback.PlayTargets.needsEpisode(picked)) {
                        container.episodeToPlay(picked) ?: return@launch
                    } else picked
                    // Locked on this device: the parent PIN first, before any guard asks anything.
                    if (!container.mayPlay(item)) { container.playTurnedDown(item); return@launch }
                    // Choosing for a TV from its remote: it goes there (the guards asked here, as for Play on…).
                    ChooseForTv.target.value?.takeIf { item.kind != dev.raven.core.model.ItemKind.BOOK }?.let { t ->
                        // A Live Group Session to start: the TV hosts it (its own guards and the group's schedule checked there).
                        if (t.groupId != null) {
                            val asked = runCatching { container.remote.askToStartSession(t.sessionId, t.groupId, item.id) }.isSuccess
                            if (asked) {
                                ChooseForTv.done()
                                nav.navigate(RemoteRoute(t.sessionId)) { popUpTo<RemoteRoute> { inclusive = true } }
                                return@launch
                            }
                        }
                        val sent = t.groupId == null && sendToChosenTv(container, { nav.navigate(RemoteRoute(t.sessionId)) { popUpTo<RemoteRoute> { inclusive = true } } }, t, item, fromStart, startMs, ::checkedForSending)
                        if (!sent) {
                            val ok = CompletableDeferred<GuardAction>()
                            pending = dev.raven.core.plugins.GuardDecision.Ask(
                                Words.plain(getString(Res.string.mobile_app_play_on_failed, t.deviceName)), Words.plain(getString(Res.string.mobile_app_play_on_failed_hint)),
                                listOf(dev.raven.core.plugins.GuardChoice(Words.plain(getString(Res.string.mobile_app_ok)), GuardAction.Cancel)),
                            ) to ok
                            ok.await().also { pending = null }
                        }
                        return@launch
                    }
                    plays = item
                    // What the player needs first is asked for while the checks run (a download has it on the device).
                    if (here && !playerRoute(item.id, fromStart).local) container.playAhead.begin(item.id, pressed, startMs ?: 0L.takeIf { fromStart })
                    val action = container.plugins.checkBeforePlay(item, from, took = { what, ms -> container.playAhead.waited(item.id, what, ms) }) { ask ->
                        val answer = CompletableDeferred<GuardAction>()
                        pending = ask to answer
                        answer.await().also { pending = null }
                    }
                    // Given up meanwhile (Back): a guard may have swallowed it.
                    ensureActive()
                    // From a group's card: the group's own resume point (or the start), never the solo one.
                    // Said for every play: a playlist's card starts a sitting of it even from the start.
                    val placed = container.playStartMs(from, item)
                    val groupStart = if (fromStart || startMs != null) null else placed
                    @Suppress("NAME_SHADOWING") val fromStart = fromStart || groupStart == 0L
                    @Suppress("NAME_SHADOWING") val startMs = startMs ?: groupStart?.takeIf { it > 0 }
                    when (action) {
                        GuardAction.PlayAnyway -> if (startMs != null) goAt(item, startMs) else go(item, fromStart)
                        GuardAction.Cancel -> container.playTurnedDown(item)
                        is GuardAction.PlayInstead -> {
                            // From a playlist: a sitting of it, from where that one was left there.
                            val at = if (action.item.playlistId != null) container.playStartMs(null, action.item) else null
                            nav.navigate(playerRoute(action.item.id, at == 0L).copy(startMs = at?.takeIf { it > 0 } ?: -1), RollingOn.inPlace)
                        }
                        is GuardAction.MarkWatchedThenPlay -> {
                            action.itemIds.forEach { runCatching { container.server.setPlayed(it, true) } }
                            nav.navigate(playerRoute(item.id, fromStart), RollingOn.inPlace)
                        }
                        is GuardAction.RunThenPlay -> {
                            val failed = runCatching { action.run() }.exceptionOrNull()
                            ensureActive()
                            if (failed != null && !action.playIfFailed) {
                                // Said, not just closed: why it couldn't start.
                                container.playTurnedDown(item)
                                val ok = CompletableDeferred<GuardAction>()
                                pending = dev.raven.core.plugins.GuardDecision.Ask(
                                    Words.plain(getString(Res.string.mobile_app_start_failed)), (failed as? dev.raven.core.words.WordsException)?.words ?: Words.plain(failed.message ?: getString(Res.string.mobile_app_start_failed_hint)),
                                    listOf(dev.raven.core.plugins.GuardChoice(Words.plain(getString(Res.string.mobile_app_ok)), GuardAction.Cancel)),
                                ) to ok
                                ok.await().also { pending = null }
                                return@launch
                            }
                            if (startMs != null) goAt(item, startMs) else go(item, fromStart)
                        }
                    }
                }
                return if (here) rolling.open(picked, { container.playTurnedDown(plays) }) { checked() } else checked()
        }

        val actions = remember(nav) {
            AppActions(
                container, nav, appScope, playAt = { item, ms -> guarded(item, false, ms) }, play = { item, fromStart -> guarded(item, fromStart, null) },
                beforeSending = { checkedForSending(it) },
                beforeShuffle = { items ->
                    container.plugins.checkBeforeShuffle(items) { ask ->
                        val answer = CompletableDeferred<GuardAction>()
                        pending = ask to answer
                        answer.await().also { pending = null }
                    }
                },
            )
        }

        // The user is known only after sign-in, so their display choices (accent, true black) apply here.
        val backEntry by nav.currentBackStackEntryAsState()
        val userId = remember(backEntry) { container.server.userId }
        val goHome: () -> Unit = remember(nav) {
            {
                if (nav.currentBackStack.value.any { it.destination.hasRoute(MainRoute::class) }) {
                    RemoteTabs.ask.value = RemoteTabs.Ask(search = false)
                    nav.popBackStack(MainRoute, inclusive = false)
                }
            }
        }
        CompositionLocalProvider(LocalAppContainer provides container, LocalGoHome provides goHome) { ProvideDisplayPrefs(container, userId) {
        RavenTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        SharedTransitionLayout {
        CompositionLocalProvider(LocalSharedScope provides this) {
        // The Watching together row's taps (an invite's answer, the start card, a shared title's choices)
        // on every page it can be on (Home, custom pages, library pages), not just Home.
        ProvideWatchlistNames(actions) {
        TogetherHost(actions, togetherRowOn(actions)) {
        CustomizeStage(actions) {
        NavHost(
            navController = nav,
            startDestination = startRoute,
            enterTransition = { fadeIn(tween(350)) + scaleIn(tween(350), initialScale = 0.97f) },
            exitTransition = { fadeOut(tween(250)) },
            popEnterTransition = { fadeIn(tween(300)) },
            popExitTransition = { fadeOut(tween(250)) + scaleOut(tween(300), targetScale = 0.97f) },
        ) {
            screen<ProfilesRoute> {
                // Opened from inside the app on a child's profile: the parent PIN first (not at startup's "Who's watching?").
                val inside = remember { nav.previousBackStackEntry != null }
                val profilesScreen: @Composable () -> Unit = {
                ProfilesScreen(
                    actions,
                    onOpened = {
                        appScope.launch { container.downloads.syncWatchState(); container.downloads.refreshSmart() }; container.packForTrips()
                        nav.navigate(MainRoute) { popUpTo(0) { inclusive = true } }
                    },
                    onSignInAgain = { a -> nav.navigate(ComeBackRoute(a, picked = true)) },
                    onAdd = { nav.navigate(ConnectRoute) },
                )
                }
                if (inside) dev.raven.mobile.ui.family.ParentOnlyOnChild(container, onRefused = { nav.popBackStack() }, content = profilesScreen) else profilesScreen()
            }
            screen<ConnectRoute> { ConnectScreen(actions) { url, name -> nav.navigate(LoginRoute(url, name)) } }
            screen<ComeBackRoute> { entry ->
                val route = entry.toRoute<ComeBackRoute>()
                ComeBackScreen(
                    actions, route,
                    onBack = {
                        appScope.launch { container.downloads.syncWatchState(); container.downloads.refreshSmart() }
                        scope.launch {
                            // A locked account still asks for its PIN when it came back at start.
                            val next: Any = if (!route.picked && container.shouldPickProfile(SessionState.VALID)) ProfilesRoute else MainRoute
                            nav.navigate(next) { popUpTo(0) { inclusive = true } }
                        }
                    },
                    onSignIn = { nav.navigate(LoginRoute(route.serverUrl, route.serverName, route.userName)) },
                )
            }
            screen<LoginRoute> { entry ->
                val route = entry.toRoute<LoginRoute>()
                LoginScreen(actions, route.serverUrl, route.serverName, route.userName) {
                    appScope.launch { container.onSignedIn() }
                    nav.navigate(MainRoute) { popUpTo(0) { inclusive = true } }
                }
            }
            screen<OfflineRoute> {
                OfflineScreen(
                    actions,
                    onOnline = {
                        appScope.launch { container.onSignedIn(offerSetup = false); container.downloads.syncWatchState(); container.downloads.refreshSmart() }
                        nav.navigate(MainRoute) { popUpTo(0) { inclusive = true } }
                    },
                    onSignedOut = {
                        scope.launch {
                            container.refusedAccount()?.let { a -> nav.navigate(ComeBackRoute(a, picked = false)) { popUpTo(0) { inclusive = true } } } ?: signedOut()
                        }
                    },
                    onServers = { nav.navigate(ServerAddressesRoute) },
                )
            }
            screen<MainRoute> {
                MainScreen(actions, onSignedOut = { signedOut() })
            }
            screen<LibraryRoute> { entry -> entry.toRoute<LibraryRoute>().let { LibraryScreen(actions, it.libraryId, it.section) } }
            screen<DetailsRoute> { entry ->
                val route = entry.toRoute<DetailsRoute>()
                // A locked title's page asks for the parent PIN first (it can be opened from a link or notification).
                dev.raven.mobile.ui.family.UnlockedOnly(actions.container.family, route.itemId, load = { actions.container.server.getItem(it) }, onRefused = { nav.popBackStack() }, quick = true) {
                // Theme music while on details pages (off by default on phones).
                val themeOn = LocalDisplayPrefs.current.themeMusic ?: false
                androidx.compose.runtime.DisposableEffect(route.itemId, themeOn) {
                    if (themeOn) actions.container.themeMusic.show(route.itemId) else actions.container.themeMusic.stop()
                    onDispose { actions.container.themeMusic.hide(route.itemId) }
                }
                DetailsScreen(actions, route.itemId, route.seasonId, route.artKey, group = route.group, playlist = route.playlist, route.collection, onShown = { show, season -> nav.noteShown(entry, show, season) }, lastSeason = entry.lastSeason().collectAsState().value)
                }
            }
            screen<PlaylistRoute> { entry -> entry.toRoute<PlaylistRoute>().let { r -> PlaylistScreen(actions, r.playlistId, group = r.group, at = r.at, from = r.collection) } }
            screen<PlaylistVersionsRoute> { entry -> entry.toRoute<PlaylistVersionsRoute>().let { r -> PlaylistVersionsScreen(actions, r.libraryId, r.playlistId) } }
            screen<GroupRoute> { entry -> entry.toRoute<GroupRoute>().let { r -> GroupScreen(actions, r.groupId, r.titleId) } }
            screen<WatchGroupsRoute> { WatchGroupsScreen(actions) }
            screen<GroupChatRoute> { entry -> entry.toRoute<GroupChatRoute>().let { r -> GroupConversationScreen(actions, r.groupId, r.titleId) } }
            screen<ManageItemRoute> { entry -> entry.toRoute<ManageItemRoute>().let { ManageItemScreen(actions, it.itemId, it.images, if (it.run) actions.container.imageFixRun else emptyList()) } }
            screen<ServerAdminRoute> { ServerAdminScreen(actions) }
            screen<LibraryHealthRoute> { LibraryHealthScreen(actions) }
            screen<HouseholdDevicesRoute> { HouseholdDevicesScreen(actions) }
            screen<WatchOrdersRoute> { entry -> WatchOrdersScreen(actions, entry.toRoute<WatchOrdersRoute>().all) }
            screen<WatchOrderSettingsRoute> { WatchOrderSettingsScreen(actions) }
            screen<WatchOrderListRoute> { entry -> WatchOrderListScreen(actions, entry.toRoute<WatchOrderListRoute>().id) }
            screen<WatchOrderNamesRoute> { WatchOrderNamesScreen(actions) }
            screen<OwnListsRoute> { OwnListsScreen(actions) }
            screen<OwnListRoute> { entry -> OwnListScreen(actions, entry.toRoute<OwnListRoute>().id) }
            screen<ReportsRoute> { ReportsScreen(actions.container) }
            screen<CheckupRoute> { CheckupScreen(actions) }
            screen<DevicePlaysRoute> { DevicePlaysScreen(actions) }
            screen<GuideRoute> {
                val openSettings = rememberOpenSettingsPage(actions)
                GuideScreen(admin = actions.container.account.collectAsState().value?.isAdmin == true, onOpen = { openPlace(actions, it, openSettings) })
            }
            screen<PlaybackOverviewRoute> { PlaybackOverviewScreen(actions) }
            screen<PhoneCheckRoute> { entry ->
                val r = entry.toRoute<PhoneCheckRoute>()
                PhoneCheckScreen(
                    actions, dev.raven.mobile.platform.rememberCheckWatcher(), dev.raven.mobile.platform.rememberSyncMeter(),
                    tvDevice = r.tv, ask = if (r.asked) dev.raven.core.setup.PhoneCheckPlan(r.tvCheck, r.onlyNew, r.audioSync) else null,
                )
            }
            screen<ImagesOverviewRoute> { ImagesOverviewScreen(actions) }
            screen<ServerStatsRoute> { ServerStatsScreen(actions) }
            screen<OffsiteRoute> { OffsiteScreen(actions) }
            screen<FreeSpaceRoute> { FreeSpaceScreen(actions) }
            screen<ScheduledTasksRoute> { ScheduledTasksScreen(actions) }
            screen<ScheduledTaskRoute> { e -> ScheduledTaskScreen(actions, e.toRoute<ScheduledTaskRoute>().id) }
            screen<SkipMarksRoute> { SkipMarksScreen(actions) }
            screen<SkipDetailRoute> { entry -> SkipDetailScreen(actions, entry.toRoute<SkipDetailRoute>().itemId) }
            screen<QueryAnalyzerRoute> { QueryAnalyzerScreen(actions) }
            screen<ChannelsRoute> { ChannelsScreen(actions) }
            screen<MovieNightRoute> { MovieNightScreen(actions) }
            screen<DiscoverRoute> { DiscoverScreen(actions) }
            screen<JoinedNightRoute> { JoinedNightScreen(actions) }
            screen<CatalogsRoute> { CatalogsScreen(actions) }
            screen<CatalogFeedRoute> { entry -> entry.toRoute<CatalogFeedRoute>().let { CatalogFeedScreen(actions, it.catalogId, it.target) } }
            screen<CatalogBookRoute> { entry ->
                val route = entry.toRoute<CatalogBookRoute>()
                CatalogReaderScreen(actions, route.catalogId, catalogJson.decodeFromString(dev.raven.core.catalogs.CatalogBook.serializer(), route.book), onExit = { nav.popBackStack() })
            }
            screen<WatchPartnersRoute> { WatchPartnersScreen(actions) }
            screen<CatchUpRoute> { CatchUpScreen(actions) }
            screen<ComicRoute> { entry -> ComicReaderScreen(
                    actions, entry.toRoute<ComicRoute>().itemId, onExit = { nav.popBackStack() },
                    onNext = { id -> nav.navigate(ComicRoute(id)) { popUpTo<ComicRoute> { inclusive = true } } },
                ) }
            screen<ChannelEditorRoute> { entry -> ChannelEditorScreen(actions, entry.toRoute<ChannelEditorRoute>().channelId.ifEmpty { null }) }
            screen<ServerAddressesRoute> { ServersScreen(actions) }
            screen<LicensesRoute> { LicensesScreen() }
            screen<SettingsPageRoute> { entry ->
                val page = runCatching { SettingsPage.valueOf(entry.toRoute<SettingsPageRoute>().page) }.getOrDefault(SettingsPage.SOUND)
                ReadableWidth(androidx.compose.ui.unit.Dp(900f)) { SettingsPageScreen(actions, page) }
            }
            screen<RemoteRoute> { entry -> RemoteScreen(actions, entry.toRoute<RemoteRoute>().sessionId) }
            screen<NowPlayingRoute> { NowPlayingScreen(actions, onBack = { nav.popBackStack() }) }
            screen<StatsRoute> { StatsScreen(actions) }
            screen<WatchlistsRoute> { WatchlistsScreen(actions) }
            screen<WatchlistRoute> { entry -> WatchlistScreen(actions, entry.toRoute<WatchlistRoute>().listId) }
            screen<TripsRoute> { TripsScreen(actions) }
            screen<TripRoute> { entry -> TripScreen(actions, entry.toRoute<TripRoute>().tripId) }
            screen<DiaryRoute> { DiaryScreen(actions) }
            screen<ComingUpRoute> { ComingUpScreen(actions) }
            screen<YouRoute> { YouScreen(actions) }
            screen<CustomPageRoute> { entry ->
                val route = entry.toRoute<CustomPageRoute>()
                PageFacts(dev.raven.core.pages.PageKeys.custom(route.pageId)) { CustomPageScreen(actions, route.pageId, route.editNow) }
            }
            screen<PersonRoute> { entry ->
                val route = entry.toRoute<PersonRoute>()
                PersonScreen(actions, route.personId, route.name, route.studio, route.year)
            }
            rollingOnPage(rolling, actions.container.playersOpen)
            screen<PlayerRoute>(enter = playerEnters) { entry ->
                val route = entry.toRoute<PlayerRoute>()
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    actions.container.themeMusic.stop()
                    // A video takes over from the music.
                    actions.container.listening?.pause()
                }
                // Leaving the player: what was watched with partners counts for them too.
                androidx.compose.runtime.DisposableEffect(Unit) { onDispose { actions.container.afterWatching() } }
                // The player's own check (test plays aside): queues, Up Next, Play on, SyncPlay and downloads all arrive here.
                dev.raven.mobile.ui.family.UnlockedOnly(
                    actions.container.family, route.itemId,
                    load = { id ->
                        actions.container.downloads.find(id)?.item?.takeIf { route.local }
                            ?: runCatching { actions.container.server.getItem(id) }.getOrNull()
                            ?: actions.container.downloads.find(id)?.item
                    },
                    onRefused = { nav.popBackStack() },
                    check = !route.test,
                    allow = { id ->
                        actions.container.mayPlayId(id) { i ->
                            actions.container.downloads.find(i)?.item?.takeIf { route.local }
                                ?: runCatching { actions.container.server.getItem(i) }.getOrNull()
                                ?: actions.container.downloads.find(i)?.item
                        }
                    },
                ) {
                // The player is always dark: a light theme (Paper) plays in its dark twin.
                AlwaysDark {
                PlayerScreen(
                    actions = actions,
                    itemId = route.itemId,
                    fromStart = route.fromStart,
                    local = route.local,
                    startMs = route.startMs.takeIf { it >= 0 },
                    clipEndMs = route.clipEndMs.takeIf { it >= 0 },
                    // Playlists queue their own next item; single episodes get Up Next (not a "Watch from here" stretch).
                    onPlayNext = if (route.queue.isBlank() && route.channel.isBlank() && route.clipEndMs < 0 && !route.test) { next -> rolling.play { guarded(next, false, null, container.upNextOrigin(next)) } } else null,
                    onExit = { nav.popBackStack() },
                    onEnded = onEnded@{
                        // Watched live with a group: on to the channel's next program, or whichever of its titles they choose (ContinuePrompt).
                        if (container.groupSessions.rollsOn(route.itemId)) {
                            appScope.launch { if (!container.groupSessions.next() && nav.currentBackStackEntry == entry) nav.popBackStack() }
                            return@onEnded
                        }
                        // Tuned in to a channel alone: its next program, chosen now that this one is watched.
                        if (route.channel.isNotBlank()) {
                            appScope.launch {
                                val next = container.playlists.nextOnChannel(dev.raven.core.channels.ChannelPlaying(route.channel, route.channelStartMs, route.itemId))
                                // Left meanwhile: nothing opens.
                                if (nav.currentBackStackEntry != entry) return@launch
                                nav.popBackStack()
                                next?.let(actions::playChannel)
                            }
                            return@onEnded
                        }
                        val next = route.queue.split(',').filter(String::isNotBlank)
                        nav.popBackStack()
                        // A sample test goes on to the next kind of file; a queue plays on.
                        if (route.test && next.isNotEmpty()) nav.navigate(PlayerRoute(next.first(), queue = next.drop(1).joinToString(","), test = true))
                        else if (next.isNotEmpty()) actions.playQueue(next)
                    },
                    testPlay = if (route.test) { result -> appScope.launch { actions.container.saveTestPlay(result) } } else null,
                )
                }
                }
            }
        }
        }
        }
        }

        }
        }
        }
        }
        }
        }

        // What other apps ask of this one: play something here, show a message, change volume.
        var message by remember { mutableStateOf<Pair<String, String>?>(null) }
        val platformActions = dev.raven.mobile.platform.rememberPlatformActions()
        val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
        // A keyboard on the pages (the PC hands over the keys nothing on the page took; `PageKeys`):
        // arrows move focus as the phone remote's do, P plays the page's title, Backspace goes back,
        // Ctrl+F searches, Alt+Home goes Home, Ctrl+, opens Settings, F1 or ? lists them all.
        androidx.compose.runtime.DisposableEffect(nav, focusManager) {
            PageKeys.handler = handler@{ e ->
                val key = pageKey(e) ?: return@handler false
                if (nav.currentBackStackEntry?.destination?.hasRoute(PlayerRoute::class) == true) return@handler false
                val signedIn = nav.currentBackStack.value.any { it.destination.hasRoute(MainRoute::class) }
                when (key) {
                    PageKey.UP, PageKey.DOWN, PageKey.LEFT, PageKey.RIGHT -> {
                        val name = when (key) { PageKey.UP -> "MoveUp"; PageKey.DOWN -> "MoveDown"; PageKey.LEFT -> "MoveLeft"; else -> "MoveRight" }
                        // Nothing focused yet: the first thing on the page takes it.
                        if (!focusManager.moveFocus(remoteDirection(name))) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter)
                        true
                    }
                    // Up or down a few rows at a time; to the top or bottom of the page (as far as focus goes).
                    PageKey.PAGE_UP, PageKey.PAGE_DOWN, PageKey.TOP, PageKey.END -> {
                        val dir = if (key == PageKey.PAGE_UP || key == PageKey.TOP) androidx.compose.ui.focus.FocusDirection.Up else androidx.compose.ui.focus.FocusDirection.Down
                        val steps = if (key == PageKey.PAGE_UP || key == PageKey.PAGE_DOWN) 3 else 200
                        if (!focusManager.moveFocus(dir)) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter)
                        else { var moved = 1; while (moved < steps && focusManager.moveFocus(dir)) moved++ }
                        true
                    }
                    PageKey.PLAY -> PageKeys.play?.let { it(); true } ?: false
                    // The app's menu: back to the main screen if on another page, its menu focused there.
                    PageKey.MENU -> {
                        if (signedIn) {
                            if (nav.currentBackStackEntry?.destination?.hasRoute(MainRoute::class) != true) nav.popBackStack(MainRoute, inclusive = false)
                            PageKeys.menuAsked.value = true
                        }
                        signedIn
                    }
                    PageKey.BACK -> { platformActions.pressKey("Back"); true }
                    PageKey.SEARCH, PageKey.HOME, PageKey.SETTINGS -> {
                        if (signedIn) {
                            RemoteTabs.ask.value = RemoteTabs.Ask(search = key == PageKey.SEARCH, settings = key == PageKey.SETTINGS)
                            nav.popBackStack(MainRoute, inclusive = false)
                        }
                        signedIn
                    }
                    PageKey.SHORTCUTS -> { PageKeys.listShowing.value = true; true }
                }
            }
            onDispose { PageKeys.handler = null }
        }
        val shortcutsShowing by PageKeys.listShowing.collectAsState()
        if (shortcutsShowing) KeyboardShortcutsDialog(onDismiss = { PageKeys.listShowing.value = false })
        // In a watch group, or invited into one: ask once whether Raven may notify (Android 13+ and iOS notify
        // nothing until allowed, and the switches for these are on from the start).
        val partnersNow by container.partners.collectAsState()
        val notifyAllowed = dev.raven.mobile.platform.rememberNotificationsAllowed()
        // Allowed: the invite that brought the question is said now.
        val askNotify = dev.raven.mobile.platform.rememberNotificationPermission { scope.launch { runCatching { container.newEpisodes.checkInvites() } } }
        LaunchedEffect(partnersNow != null && (partnersNow!!.groups.isNotEmpty() || partnersNow!!.incoming.isNotEmpty())) {
            val p = partnersNow ?: return@LaunchedEffect
            if (p.groups.isEmpty() && p.incoming.isEmpty()) return@LaunchedEffect
            val keys = container.platform.libraryKeyValues
            if (notifyAllowed() || keys.get(ASKED_NOTIFY_KEY) != null) return@LaunchedEffect
            if (!container.newEpisodes.partnerRequestsEnabled.first()) return@LaunchedEffect
            keys.put(ASKED_NOTIFY_KEY, "1")
            askNotify { }
        }

        // The sign-in stopped working while the app was open: it's brought back, once out of the player.
        val refused by container.refused.collectAsState()
        val refusedEntry by nav.currentBackStackEntryAsState()
        LaunchedEffect(refused, refusedEntry) {
            val account = refused ?: return@LaunchedEffect
            val signedIn = nav.currentBackStack.value.any { it.destination.hasRoute(MainRoute::class) }
            if (signedIn && refusedEntry?.destination?.isPlayer() == false) nav.navigate(ComeBackRoute(account, picked = true)) { popUpTo(0) { inclusive = true } }
        }
        // A tapped notification: open its item once signed in (not over the profile picker or sign-in).
        val pendingOpen by openItem.collectAsState()
        val currentEntry by nav.currentBackStackEntryAsState()
        LaunchedEffect(pendingOpen, currentEntry) {
            val id = pendingOpen ?: return@LaunchedEffect
            val signedIn = nav.currentBackStack.value.any { it.destination.hasRoute(MainRoute::class) }
            val busy = currentEntry?.destination?.let { d ->
                d.isPlayer() || d.hasRoute(ProfilesRoute::class) || d.hasRoute(ConnectRoute::class) || d.hasRoute(LoginRoute::class) || d.hasRoute(ComeBackRoute::class)
            } == true
            if (signedIn && !busy) {
                openItem.value = null
                // In the app's own scope: taking the request restarts this effect, which would cancel what still loads.
                scope.launch {
                    // A home-screen widget's title: into the player, resuming, through the usual checks.
                    if (id.startsWith(PARTY_PREFIX)) {
                        container.openParty(id.removePrefix(PARTY_PREFIX))
                        return@launch
                    }
                    if (id == OPEN_INVITES) {
                        nav.navigate(WatchPartnersRoute)
                        return@launch
                    }
                    if (id.startsWith(SCHEDULE_PREFIX)) {
                        container.openScheduleAsk(id.removePrefix(SCHEDULE_PREFIX))
                        return@launch
                    }
                    if (id.startsWith(PLAY_ITEM_PREFIX)) {
                        runCatching { container.server.getItem(id.removePrefix(PLAY_ITEM_PREFIX)) }.getOrNull()?.let { guarded(it, false, null) }
                        return@launch
                    }
                    // A new season opens its show with that season selected.
                    val item = runCatching { container.server.getItem(id) }.getOrNull()
                    val series = item?.seriesId
                    if (item?.kind == ItemKind.SEASON && series != null) nav.openDetails(DetailsRoute(series, seasonId = item.id)) else nav.openDetails(DetailsRoute(id, show = series))
                }
            }
        }
        // A Live Group Session joined: its part plays (through the guards) from where this player starts, waiting for the countdown.
        LaunchedEffect(Unit) {
            container.groupSessions.openRequests.collect { open ->
                val session = container.groupSessions.current.value
                val item = runCatching { container.server.getItem(open.itemId) }.getOrNull()
                if (item == null) {
                    // Nothing to play: out of the session, and the ended player it came from closes.
                    container.groupSessions.leave()
                    if (session?.channelId != null || session?.continues == true) rolling.play { null }
                    return@collect
                }
                // A channel's program counts for nobody's record: neither the group's nor the user's own.
                if (session?.channelId != null) {
                    rolling.play { guarded(item, false, open.startMs, dev.raven.core.partners.PlayOrigin.ForMyself) }
                    return@collect
                }
                // Joined from inside a player: it closes (its place kept) for the session's part.
                val groupId = session?.runId
                rolling.play { guarded(item.copy(watchGroupId = groupId ?: item.watchGroupId), false, open.startMs, groupId?.let { dev.raven.core.partners.PlayOrigin.GroupCard(it) }) }
            }
        }
        // SyncPlay, kept for compatibility (an older app's group this device joined): it started something while no player was open.
        LaunchedEffect(Unit) {
            container.syncPlay.openRequests.collect { q ->
                q.currentItemId?.let { nav.navigate(PlayerRoute(it, startMs = q.startMs)) { popUpTo<PlayerRoute> { inclusive = true } } }
            }
        }
        LaunchedEffect(Unit) {
            container.remote.events.collect { e ->
                when (e) {
                    is dev.raven.core.events.ServerEvent.Play -> e.itemIds.firstOrNull()?.let { first ->
                        // In place of a player already open, so Back doesn't return to the old one.
                        nav.navigate(PlayerRoute(first, fromStart = e.startMs == null, queue = e.itemIds.drop(1).joinToString(","), startMs = e.startMs ?: -1)) {
                            popUpTo<PlayerRoute> { inclusive = true }
                        }
                    }
                    is dev.raven.core.events.ServerEvent.General -> when (e.name) {
                        "DisplayMessage" -> message = (e.arguments["Header"] ?: getString(Res.string.mobile_app_message)) to e.arguments["Text"].orEmpty()
                        "VolumeUp", "VolumeDown", "ToggleMute", "Mute", "Unmute" -> platformActions.adjustVolume(e.name)
                        // The phone's remote steering this app (only those that report it take these: the PC,
                        // `AppPlatform.steerable`): its arrow pad pressed as keys here, and its Go to, Show on and Type.
                        "MoveUp", "MoveDown", "MoveLeft", "MoveRight" ->
                            // The player's own keys there (seek, volume); on pages the arrows move focus
                            // themselves, since a desktop's arrow keys don't (only Tab does). Nothing focused
                            // yet: the first thing on the page takes it.
                            if (nav.currentBackStackEntry?.destination?.hasRoute(PlayerRoute::class) == true) platformActions.pressKey(e.name)
                            else if (!focusManager.moveFocus(remoteDirection(e.name))) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Enter)
                        "Select", "Back" -> platformActions.pressKey(e.name)
                        "GoHome", "GoToSearch", "SendString" -> {
                            val text = e.arguments["String"]
                            if (e.name != "SendString" || text != null) {
                                platformActions.showApp()
                                // Back to the main screen, which switches to Home or Search (with the words typed).
                                RemoteTabs.ask.value = RemoteTabs.Ask(search = e.name != "GoHome", query = text.orEmpty())
                                nav.popBackStack(MainRoute, inclusive = false)
                            }
                        }
                        "DisplayContent" -> e.arguments["ItemId"]?.let { id ->
                            platformActions.showApp()
                            when (e.arguments["ItemType"]) {
                                "CollectionFolder", "UserView" -> nav.navigate(LibraryRoute(id))
                                "Playlist" -> nav.navigate(PlaylistRoute(id))
                                else -> nav.openDetails(DetailsRoute(id))
                            }
                        }
                        else -> Unit
                    }
                    else -> Unit
                }
            }
        }
        // A phone's remote: "Start a Live Group Session" hosted here (an app it steers: the PC, as the TV does). It
        // gathers longer than the usual minute (the phone's Start now says when) and plays here, counting for the
        // group, through the guards, in place of a player already open.
        LaunchedEffect(Unit) {
            container.remote.sessionStarts.collect { ask ->
                val group = container.partners.value?.wholeGroup(ask.groupId)
                val item = runCatching { container.server.getItem(ask.itemId) }.getOrNull()
                val error = if (item == null) getString(Res.string.mobile_app_title_missing) else
                    container.startWatchingNow(item, group, gatherMinutes = dev.raven.core.partners.GroupWatchSession.REMOTE_GATHER_MINUTES)
                if (error != null || item == null) {
                    message = getString(Res.string.mobile_app_session_failed) to error.orEmpty()
                } else {
                    platformActions.showApp()
                    val groupId = container.groupSessions.current.value?.runId ?: ask.groupId
                    rolling.play { guarded(item.copy(watchGroupId = groupId), false, null, dev.raven.core.partners.PlayOrigin.GroupCard(groupId)) }
                }
            }
        }
        message?.let { (header, text) ->
            RavenDialog(onDismissRequest = { message = null }, title = { Text(header) }, text = { Text(text) },
                confirmButton = { TextButton(onClick = { message = null }) { Text(stringResource(Res.string.mobile_app_ok)) } })
            LaunchedEffect(header, text) { kotlinx.coroutines.delay(10_000); message = null }
        }

        // Choosing for a TV from its remote: whom for, Show on <device> on a title's page, Done (not over the remote or a player).
        run {
            val dest = currentEntry?.destination
            if (dest != null && !dest.hasRoute(RemoteRoute::class) && !dest.isPlayer()) {
                val itemId = if (dest.hasRoute(DetailsRoute::class)) currentEntry?.toRoute<DetailsRoute>()?.itemId else null
                Box(Modifier.fillMaxSize()) { ChoosingBanner(actions, itemId, Modifier.align(Alignment.TopCenter)) }
            }
        }

        // The first-run setup; while it shows, the prompts it replaces wait.
        val setupActive by container.setup.active.collectAsState()
        if (!setupActive) {
            UpdatePrompt(container.updater)
            BackupPrompt(container.backups)
            SettingsRepairPrompt(container.repairs)
            SpeakersSetupPrompt(container)
            WatchInvitePrompt(actions)
            // Administrators: a device that lost its sign-in waits for approval.
            ReturnPrompt(actions, hidden = currentEntry?.destination?.isPlayer() == true)
            // Watch parties: what the Companion sends as it happens; waits while the player is open.
            WatchPartyPrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            // Live Group Sessions someone in a group started ("Tommy started a Live Group Session · Join"); waits while the player is open.
            SessionJoinPrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            ContinuePrompt(actions)
            // Asks to watch together: someone's ask ("Start it" hosts it here), a later one's reminder, how one's own went.
            WatchAskPrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            MovieNightAskPrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            // Schedule changes someone in a group asked for (Yes/No), and how they went; waits while the player is open.
            ScheduleChangePrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            // Someone's invite into a watch group, as it arrives or as the app opens; waits while the player is open.
            PartnerInvitePrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            // "Also count it for Suzy, where it's next too?": once the player has closed.
            CountingPrompt(actions, inPlayer = currentEntry?.destination?.isPlayer() == true)
            // A TV's Checkup asking for a phone: Check with your phone, that TV chosen (not over the page itself or a player).
            PhoneCheckPrompt(actions, hidden = currentEntry?.destination?.let { it.isPlayer() || it.hasRoute(PhoneCheckRoute::class) } == true)
        }
        FirstRunSetupHost(actions)
        // Outside the pages, so a style that lays them out anew leaves it open.
        NewProfileHost(actions)
        LaunchedEffect(Unit) { container.updater.checkIfDue() }
        // Back in the app: look again if it's been a while. Gone to the background with nothing
        // playing: an update downloaded quietly installs then (Android; the PC installs as it closes).
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) { container.updater.checkIfDue(); container.settingsSync.returned() }
        androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) { if (!container.busyPlaying()) container.updater.backgrounded() }

        pending?.let { (ask, answer) -> GuardDialog(ask) { answer.complete(it) } }
        // A locked title asking for the parent PIN, from wherever it was started.
        dev.raven.mobile.ui.family.ParentUnlockHost(container.family)
        // A child's profile: the note before bedtime, the wind-down, goodnight and "Ask a grown-up".
        dev.raven.mobile.ui.family.ChildTimeHost(container.childTime, container.family, onHome = currentEntry?.destination?.hasRoute(MainRoute::class) == true)
    }
}

/** A playback guard's question (or a refusal, whose only choice is OK): its choices in order; dismissing is Cancel. */
@Composable
fun GuardDialog(ask: GuardDecision.Ask, onAnswer: (GuardAction) -> Unit) {
    RavenDialog(
        onDismissRequest = { onAnswer(GuardAction.Cancel) },
        title = { Text(ask.title.text()) },
        text = { Text(ask.message.text()) },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                ask.choices.forEach { choice ->
                    TextButton(onClick = { onAnswer(choice.action) }) { Text(choice.label.text()) }
                }
            }
        },
    )
}



/** Asked once whether Raven may notify about watch groups (kept on the device). */
private const val ASKED_NOTIFY_KEY = "notify.asked.watchgroups"

/** The phone remote's arrow ("MoveUp"…) as the way focus moves. */
private fun remoteDirection(command: String) = when (command) {
    "MoveUp" -> androidx.compose.ui.focus.FocusDirection.Up
    "MoveDown" -> androidx.compose.ui.focus.FocusDirection.Down
    "MoveLeft" -> androidx.compose.ui.focus.FocusDirection.Left
    else -> androidx.compose.ui.focus.FocusDirection.Right
}
