package dev.raven.android

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.raven.android.notifications.NewEpisodeNotifier
import dev.raven.android.playback.ThemeMusic
import dev.raven.android.storage.KeyValues
import dev.raven.android.update.AppUpdater
import dev.raven.core.MediaServer
import dev.raven.core.downloads.DownloadScheduler
import dev.raven.core.jellyfin.ClientIdentity
import dev.raven.core.model.MediaItem
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.pages.DeviceKind
import dev.raven.core.playback.DeviceCapabilities
import io.ktor.client.engine.HttpClientEngine

/** The DataStore files behind the app's stores (one instance per file per process). */
class AppStores(
    val display: DataStore<Preferences>,
    val playback: DataStore<Preferences>,
    val session: DataStore<Preferences>,
    val search: DataStore<Preferences>,
    val plugins: DataStore<Preferences>,
    val profiles: DataStore<Preferences>,
    val backup: DataStore<Preferences>,
)

/** What [AppContainer] needs from the platform it runs on (Android: core-android; iOS: ios-app). */
interface AppPlatform {
    val deviceKind: DeviceKind
    val identity: ClientIdentity

    /**
     * Whether the phone's remote can steer this app round its pages (arrows, OK, Back, Home) and
     * choose for it (Search, a library or title's page, typing): Raven on a TV, and on a PC.
     */
    val steerable: Boolean get() = deviceKind == DeviceKind.TV

    /** Which app this is in device backups and updates: "tv", "mobile" or "ios". */
    val appKind: String
    val stores: AppStores
    val filesDir: String
    val cacheDir: String
    val downloadDir: String

    /** Small values read at once, like last time's library list. */
    val libraryKeyValues: KeyValues

    /** The HTTP engine for the server (allowing many requests at once: pages ask for all rows together). */
    fun serverEngine(): HttpClientEngine
    fun downloadEngine(): HttpClientEngine
    fun downloadScheduler(): DownloadScheduler

    /** What this device plays (probed once per run). */
    fun probeCapabilities(): DeviceCapabilities

    /** [probed], with the display and sound output as they are now where they can change while the app runs (Android). */
    fun capabilitiesNow(probed: DeviceCapabilities): DeviceCapabilities = probed
    fun themeMusic(server: MediaServer): ThemeMusic
    fun newEpisodes(server: MediaServer): NewEpisodeNotifier
    fun updater(): AppUpdater

    /** Calls [onChange] when the network changes (leaving home Wi-Fi…), to re-pick the server address. */
    fun watchNetwork(onChange: () -> Unit)

    /**
     * Whether the network in use now is mobile data or a metered Wi-Fi (a phone's hotspot), for the
     * mobile-data quality limit: phones and tablets; TVs and computers say false.
     */
    fun onMobileData(): Boolean = false

    /** Now, as "yyyy-MM-dd HH:mm:ss Z" in the device's time zone, for reports. */
    fun timestamp(): String

    /** The device's time zone now, ms east of UTC. */
    fun utcOffsetMs(): Long

    /**
     * The display's mode and the modes it offers, where Raven matches the refresh rate (TV);
     * null elsewhere (phones, iPad), so predictions say nothing about it.
     */
    fun displaySnapshot(): dev.raven.core.playback.DisplaySnapshot? = null

    /** Where media sound goes now (HDMI to a receiver, the TV, headphones…), with what it claims to take; null where unknown. */
    fun soundOutput(): dev.raven.core.playback.SoundOutput? = null

    /**
     * Who's on the other end of HDMI as Android sees it, for when the HDMI report can't be read
     * ([dev.raven.core.setup.Checkup.standIn]); null where there's nothing to go by (phones, iOS, or the screen off).
     */
    fun hdmiStandIn(): dev.raven.core.setup.HdmiIdentity? = null

    /** This device's system build (Android: version and build number); null where it isn't known. Kept with the playback test's results. */
    fun systemBuild(): String? = null

    /** What the HDMI device's EDID says, where this box lets an app read it; null elsewhere (most boxes, phones, iOS, Windows). */
    fun hdmiReport(): dev.raven.core.playback.EdidFacts? = null

    /** Text-to-speech for screenplay table reads; null where the device has none. */
    fun speech(): dev.raven.android.writing.Speech? = null

    /** Fade In Access's page in the app, for bringing its scripts into Raven; null where it opens in the browser. */
    fun fadeInPages(): dev.raven.android.writing.FadeInPages? = null

    /** Draws PDF pages for the comic reader; null where the device can't. */
    fun pdfPages(): dev.raven.android.comics.PdfPages? = null

    /** The listening player (music); null where there is none yet (iOS). */
    fun listening(server: MediaServer, settings: dev.raven.android.storage.PlaybackSettingsStore, downloads: dev.raven.core.music.ListenDownloads): dev.raven.core.music.Listening? = null

    /** Reads comic pages small and grey, for finding panels (guided view); null where it can't. */
    fun pictureReader(): dev.raven.android.comics.PictureReader? = null

    /** Opens EPUB books in the platform's own book reader; null where the app shows its own. */
    fun epubReader(): dev.raven.android.comics.EpubReaderHost? = null

    /** This device's own keys, to come back with if its sign-in is lost; null where there are none yet (iOS, desktop). */
    fun deviceKeys(): dev.raven.core.account.DeviceKeys? = null

    /** This device's secure storage for other services' sign-ins; null where there is none yet (iOS, desktop). */
    fun secretStore(): dev.raven.core.account.SecretStore? = null

    /** The app's own log files where it keeps them (the desktop); Settings → About offers them. Null elsewhere. */
    fun appLog(): AppLog? = null

    /**
     * What this device adds to a problem report ([AppContainer.problemReport]): its own logs, what
     * it runs on (the PC's graphics card and driver, Windows' version, displays) and the system's own
     * records of the app closing. Read when a report is made, off the main thread; may take seconds.
     */
    fun reportParts(): List<dev.raven.core.diagnostics.ReportPart> = emptyList()

    /** The user's own folder, shortened to `%USERPROFILE%` in reports; null where paths don't show it. */
    fun homeFolder(): String? = null
}

/**
 * The app's own log, kept on the device only (never sent anywhere by itself): where its folder is,
 * the recent text for a bug report, and opening the folder in the system's file browser.
 */
interface AppLog {
    /** The folder's path, as the user would type it. */
    val folder: String

    /** The recent log (this run's, the one before, the player's), for copying into a bug report. */
    fun text(): String

    /** Opens [folder] in the system's file browser; false where it can't. */
    fun openFolder(): Boolean
}

/** What a player contributes to a playback report. */
class PlayerReport(
    val item: MediaItem?,
    val plan: PlaybackPlan?,
    val videoDecoder: String?,
    val audioDecoder: String?,
    val events: List<String>,
    val error: dev.raven.core.words.Words?,
    /** How smoothly the player's screen drew ([dev.raven.core.playback.FrameStats.lines]). */
    val uiFrames: List<String> = emptyList(),
    /** The picture's path (what arrived, HDR, how it's shown), for the report's summary. */
    val video: dev.raven.core.playback.VideoPath? = null,
    /** Raven asked the server to convert it all, or these formats, for this play. */
    val forcedConversion: Boolean = false,
    val convertedParts: Set<String> = emptySet(),
)
