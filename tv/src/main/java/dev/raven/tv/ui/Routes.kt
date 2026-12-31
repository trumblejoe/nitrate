package dev.raven.tv.ui

import kotlinx.serialization.Serializable

// Every screen of the TV app, as navigation routes (RavenNavHost shows them).

@Serializable object ConnectRoute
@Serializable data class LoginRoute(val serverUrl: String, val serverName: String, val userName: String = "")

/** Bringing back the saved account [key], whose sign-in the server refused; [picked]: chosen from the accounts, its PIN already asked. */
@Serializable data class ComeBackRoute(val key: String, val serverUrl: String, val serverName: String, val userName: String, val picked: Boolean = false) {
    constructor(a: dev.raven.core.model.SavedAccount, picked: Boolean) : this(a.key, a.serverUrl, a.serverName, a.userName, picked)
}
@Serializable object HomeRoute
/** The listening player (music). */
@Serializable object NowPlayingRoute
@Serializable object OfflineRoute
/** [group]: opened from that watch group's card on Home's Watching together row (plays from the page count as from the card). [show]: an episode's show, for Back ([openDetails]). */
@Serializable data class DetailsRoute(val itemId: String, val seasonId: String? = null, val group: String? = null, val playlist: String? = null, val collection: String? = null, val show: String? = null)
@Serializable object SettingsRoute
@Serializable object SettingsHubRoute
@Serializable object AdvancedPlaybackRoute
@Serializable object EquipmentRoute
@Serializable object SubtitleSettingsRoute
@Serializable object WhileWatchingRoute
@Serializable object PrerollSettingsRoute
@Serializable object UpdatesRoute
@Serializable object PlaybackTestRoute
@Serializable object AudioChannelTestRoute
@Serializable object PluginsRoute
@Serializable data class PluginScreenRoute(val pluginId: String)
@Serializable data class LibraryRoute(val libraryId: String)
/** A playlist's page; [at]: opened at that title's entry (a "Continue your playlists" card). */
@Serializable data class PlaylistRoute(val playlistId: String, val group: String? = null, val at: String? = null, val collection: String? = null)
@Serializable object PagesRoute
@Serializable data class CustomPageRoute(val pageId: String, val editNow: Boolean = false)
@Serializable object DisplaySettingsRoute
@Serializable object EffectsSettingsRoute
@Serializable object MenuStopsRoute
@Serializable object ServerAddressesRoute
@Serializable object LicensesRoute
@Serializable object PrivacyRoute
@Serializable object DeviceBackupRoute
@Serializable object DisplayProfilesRoute

/** Settings → Family: the parent PIN and locked titles. */
@Serializable object FamilyRoute
@Serializable object SpeedCheckRoute
@Serializable object RestoreMarksRoute
@Serializable object QueryAnalyzerRoute
@Serializable object StatsRoute
@Serializable object DiaryRoute
@Serializable object ComingUpRoute
@Serializable object TripsRoute
/** The user's watchlists, and one of them. */
@Serializable object WatchlistsRoute
@Serializable data class WatchlistRoute(val listId: String)
@Serializable data class TripRoute(val tripId: String = "")
@Serializable object ServerSettingsRoute
@Serializable data class ManageItemRoute(val itemId: String, val images: Boolean = false, val run: Boolean = false)
@Serializable object ServerAdminRoute
@Serializable object LibraryHealthRoute
@Serializable object PlaybackOverviewRoute
@Serializable object ImagesOverviewRoute
@Serializable object FreeSpaceRoute
@Serializable object ScheduledTasksRoute
@Serializable data class ScheduledTaskRoute(val id: String)
@Serializable object ServerStatsRoute

/** Settings → Tools → Skip marks ([dev.raven.core.companion.SkipMarks]), and one show or film's. */
@Serializable object SkipMarksRoute
@Serializable data class SkipDetailRoute(val itemId: String)

/** Settings → Checkup: every check, whether it's due and why ([dev.raven.core.setup.Checkup]). */
@Serializable object CheckupRoute

/** Settings → Tools → What this device plays: reported, checked and chosen, per format ([dev.raven.core.playback.DevicePlays]). */
@Serializable object DevicePlaysRoute

/** Settings → Picture & Sound → Your setup: picture, HDR and sound in plain verdicts ([dev.raven.core.playback.YourSetup]). */
@Serializable object YourSetupRoute

/** Checkup → Run what's due: the due checks one after another, then a summary. */
@Serializable object CheckupRunRoute

/** Settings → Tools → TV & receiver check (the Companion plugin's clips). */
/** The TV & receiver check; with [run], a phone ([phone], named [phoneName]) watching it, which starts it at once. */
@Serializable data class TvCheckRoute(val phone: String? = null, val run: String? = null, val phoneName: String? = null, val onlyNew: Boolean = false)

/** The phone's audio sync check playing one of its clips here ([dev.raven.core.playback.AvSync]). */
/** A sync clip for the phone's check, or (with [itemId]) a library title's sound from [startMs] for [durationMs]. */
@Serializable data class SyncClipRoute(val clipId: String, val run: String, val phone: String? = null, val fps: Float = 23.976f, val itemId: String? = null, val startMs: Long = 0, val durationMs: Long = 0)

/** Settings → Tools → Sound Timing Check ([dev.raven.core.playback.SoundTiming]); [start] begins at once (from setup). */
@Serializable data class SoundTimingRoute(val start: Boolean = false)

/** Settings → Tools → Checking how things play (the guide to the playback tools). */
@Serializable object GuideRoute

/** Settings → Tools → Household devices (admins). */
@Serializable object HouseholdDevicesRoute

/** The user's watch orders (from the Playlists page), and Settings → Tools → Watch orders (admins). */
@Serializable object WatchOrdersRoute
@Serializable object WatchOrderSettingsRoute
@Serializable object ChannelsRoute

/** Tonight: a movie night. */
@Serializable object MovieNightRoute
/** The menu's "More": the stops kept out of the menu itself. */
@Serializable object MoreRoute
@Serializable object WatchPartnersRoute
@Serializable object YouRoute
/** A watch group's page ([titleId]: which of its titles to show first). */
/** The menu's Watch groups stop with more than one group: each group, opening its page. */
@Serializable object WatchGroupsRoute
@Serializable data class GroupRoute(val groupId: String, val titleId: String? = null)
@Serializable data class ChannelEditorRoute(val channelId: String = "")
@Serializable object ProfilesRoute
@Serializable data class SearchRoute(val query: String = "", val voice: Boolean = false)
@Serializable data class PersonRoute(val personId: String, val name: String, val studio: String? = null, val year: Int? = null)

/** Asked of the app from outside: the home screen, voice search, the remote's search button. */
sealed interface TvRequest {
    data class Search(val query: String, val voice: Boolean) : TvRequest
    data class Open(val itemId: String) : TvRequest
    data class Play(val itemId: String) : TvRequest

    /** A test play for the device checks (`DeviceCheckDoor`), as from the playback overview: unreported. */
    data class TestPlay(val itemId: String) : TvRequest
}

/** [queue] is comma-separated item ids to play after [itemId]; [clipEndMs] >= 0: a stretch ("Watch from here" in Catch up) from [startMs] to there, unreported. */
/** [audioIndex]/[subtitleIndex]: tracks asked for by another device ([NO_TRACK]: not asked; subtitles -1 = off). */
@Serializable data class PlayerRoute(
    val itemId: String, val fromStart: Boolean = false, val queue: String = "", val startMs: Long = -1, val clipEndMs: Long = -1,
    val audioIndex: Int = NO_TRACK, val subtitleIndex: Int = NO_TRACK,
    /** A test play from the playback overview; [queue] then holds the titles still to test. */
    val test: Boolean = false,
    /** Tuned in to alone: the channel, and when the program began on its schedule; what follows is asked for as it ends. */
    val channel: String = "", val channelStartMs: Long = 0,
)

const val NO_TRACK = -2

/** The dark page between one player and the next, while the next one is checked ([RollingOn]). */
@Serializable object RollingOnRoute

/** Where the player was when an extra opened on top of it (saved on its back-stack entry). */
internal const val RESUME_AT = "resumeAt"

/** Catch up: pictures from what was last watched, for [AppContainer.catchUpAsk]. */
@Serializable object CatchUpRoute

/** Reading a comic from a Books library. */
@Serializable data class ComicRoute(val itemId: String)
@Serializable object CatalogsRoute
@Serializable data class CatalogFeedRoute(val catalogId: String, val target: String? = null)
@Serializable data class CatalogBookRoute(val catalogId: String, val book: String)

/** What plays before [itemId] ([dev.raven.tv.ui.preroll.PrerollPlan.steps]): a scene, a verse, then intros. */
@Serializable data class PrerollRoute(val itemId: String, val fromStart: Boolean = false)
