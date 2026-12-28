package dev.nitrate.android

import android.content.Context
import dev.nitrate.android.downloads.WorkManagerScheduler
import dev.nitrate.android.notifications.AndroidNewEpisodeNotifier
import dev.nitrate.android.playback.AndroidThemeMusic
import dev.nitrate.android.playback.DeviceProbe
import dev.nitrate.android.playback.PlaybackSession
import dev.nitrate.android.storage.KeyValues
import dev.nitrate.android.storage.backupDataStore
import dev.nitrate.android.storage.displayDataStore
import dev.nitrate.android.storage.playbackDataStore
import dev.nitrate.android.storage.pluginDataStore
import dev.nitrate.android.storage.profilesDataStore
import dev.nitrate.android.storage.searchStore
import dev.nitrate.android.storage.sessionDataStore
import dev.nitrate.android.update.AndroidUpdater
import dev.nitrate.core.MediaServer
import dev.nitrate.core.pages.DeviceKind
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File

/** Android's side of [AppContainer]: DataStore files, OkHttp, the decoder probe, WorkManager, notifications. */
class AndroidPlatform(context: Context, clientName: String, version: String) : AppPlatform {
    private val appContext = context.applicationContext

    override val deviceKind: DeviceKind = when {
        appContext.packageName.contains(".tv") -> DeviceKind.TV
        appContext.resources.configuration.smallestScreenWidthDp >= 600 -> DeviceKind.TABLET
        else -> DeviceKind.PHONE
    }
    override val identity = androidIdentity(appContext, clientName, version)

    override fun soundOutput(): dev.nitrate.core.playback.SoundOutput? = dev.nitrate.android.playback.SoundOutputs.current(appContext).value
    override fun hdmiReport(): dev.nitrate.core.playback.EdidFacts? = dev.nitrate.android.playback.EdidReader.read()
    override fun systemBuild(): String = dev.nitrate.android.playback.DeviceProbe.systemBuild()

    override fun hdmiStandIn(): dev.nitrate.core.setup.HdmiIdentity? {
        if (deviceKind != DeviceKind.TV) return null
        // Only with the screen on: a TV off (or the box asleep) shows fallback modes, not the TV.
        val power = appContext.getSystemService(android.os.PowerManager::class.java)
        if (power?.isInteractive == false) return null
        val display = appContext.getSystemService(android.hardware.display.DisplayManager::class.java)?.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return null
        if (display.state != android.view.Display.STATE_ON) return null
        val modes = display.supportedModes.map { m -> "${m.physicalWidth}x${m.physicalHeight}@${kotlin.math.round(m.refreshRate * 100) / 100}" }
        @Suppress("DEPRECATION")
        val hdr = (display.hdrCapabilities?.supportedHdrTypes ?: IntArray(0)).map { t ->
            when (t) {
                android.view.Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION -> "DOVI"
                android.view.Display.HdrCapabilities.HDR_TYPE_HDR10 -> "HDR10"
                android.view.Display.HdrCapabilities.HDR_TYPE_HLG -> "HLG"
                android.view.Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS -> "HDR10Plus"
                else -> "hdr$t"
            }
        }
        val output = dev.nitrate.android.playback.SoundOutputs.hdmi(appContext)
        return dev.nitrate.core.setup.Checkup.standIn(modes, hdr, output)
    }

    override fun displaySnapshot(): dev.nitrate.core.playback.DisplaySnapshot? {
        if (deviceKind != DeviceKind.TV) return null
        val display = appContext.getSystemService(android.hardware.display.DisplayManager::class.java)?.getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return null
        fun mode(m: android.view.Display.Mode) = dev.nitrate.core.playback.DisplayMode(m.modeId, m.physicalWidth, m.physicalHeight, m.refreshRate)
        return dev.nitrate.core.playback.DisplaySnapshot(mode(display.mode), display.supportedModes.map(::mode))
    }
    override val appKind: String = if (appContext.packageName.contains(".tv")) "tv" else "mobile"
    override val stores = AppStores(
        display = appContext.displayDataStore,
        playback = appContext.playbackDataStore,
        session = appContext.sessionDataStore,
        search = appContext.searchStore,
        plugins = appContext.pluginDataStore,
        profiles = appContext.profilesDataStore,
        backup = appContext.backupDataStore,
    )
    override val filesDir: String = appContext.filesDir.absolutePath
    override val cacheDir: String = appContext.cacheDir.absolutePath

    // App-specific storage: removed with the app, no storage permission needed.
    override val downloadDir: String by lazy { File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "downloads").absolutePath }

    override val libraryKeyValues: KeyValues by lazy {
        val prefs = appContext.getSharedPreferences("libraries", Context.MODE_PRIVATE)
        object : KeyValues {
            override fun get(key: String) = prefs.getString(key, null)
            override fun put(key: String, value: String) { prefs.edit().putString(key, value).apply() }
        }
    }

    // Pages ask for all their rows at once; OkHttp would otherwise send 5 at a time per server.
    override fun serverEngine() = OkHttp.create {
        config {
            dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 16 })
            // A live connection that died without a word (Wi-Fi to mobile data, the device asleep) is
            // noticed and made again, rather than believed in while invites go unheard.
            pingInterval(30, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    override fun downloadEngine() = OkHttp.create()
    override fun downloadScheduler() = WorkManagerScheduler(appContext)
    override fun probeCapabilities() = DeviceProbe.cached(appContext)
    override fun themeMusic(server: MediaServer) = AndroidThemeMusic(appContext, server)
    override fun fadeInPages(): dev.nitrate.android.writing.FadeInPages = dev.nitrate.android.writing.AndroidFadeInPages(appContext)
    override fun speech(): dev.nitrate.android.writing.Speech = dev.nitrate.android.writing.AndroidSpeech(appContext)
    override fun newEpisodes(server: MediaServer) = AndroidNewEpisodeNotifier(appContext, server)
    override fun pdfPages(): dev.nitrate.android.comics.PdfPages = dev.nitrate.android.comics.AndroidPdfPages()
    override fun listening(server: MediaServer, settings: dev.nitrate.android.storage.PlaybackSettingsStore, downloads: dev.nitrate.core.music.ListenDownloads) =
        dev.nitrate.android.playback.AndroidListening(appContext, server, settings, downloads)

    override fun pictureReader(): dev.nitrate.android.comics.PictureReader = dev.nitrate.android.comics.AndroidPictureReader()

    override fun epubReader(): dev.nitrate.android.comics.EpubReaderHost = dev.nitrate.android.books.AndroidEpubReader(appContext, deviceKind == DeviceKind.TV)

    override fun deviceKeys(): dev.nitrate.core.account.DeviceKeys = AndroidDeviceKeys()

    override fun secretStore(): dev.nitrate.core.account.SecretStore = AndroidSecretStore(appContext)

    override fun updater() = AndroidUpdater(appContext, appKind).also { AndroidUpdater.current = it }

    override fun watchNetwork(onChange: () -> Unit) {
        val connectivity = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return
        runCatching {
            connectivity.registerDefaultNetworkCallback(object : android.net.ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) = onChange()
                override fun onLost(network: android.net.Network) = onChange()
            })
        }
    }

    override fun onMobileData(): Boolean {
        if (deviceKind == DeviceKind.TV) return false
        val connectivity = appContext.getSystemService(android.net.ConnectivityManager::class.java) ?: return false
        val caps = connectivity.getNetworkCapabilities(connectivity.activeNetwork ?: return false) ?: return false
        return caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
            !caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    override fun utcOffsetMs(): Long = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong()

    override fun timestamp(): String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date())

    /**
     * A problem report's parts from Android: the device (maker, model, Android version, build,
     * memory) and the last of Android's own log for this app only (an app reads its own lines;
     * the decoders' and the player's errors are there).
     */
    override fun reportParts(): List<dev.nitrate.core.diagnostics.ReportPart> = buildList {
        val memory = runCatching {
            val info = android.app.ActivityManager.MemoryInfo()
            appContext.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(info)
            "${info.totalMem / (1024 * 1024)} MB, ${info.availMem / (1024 * 1024)} MB free" + if (info.lowMemory) " (low)" else ""
        }.getOrDefault("?")
        add(dev.nitrate.core.diagnostics.ReportPart(
            "This device",
            listOf(
                "Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (${android.os.Build.DEVICE})",
                "Android: ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}), security patch ${android.os.Build.VERSION.SECURITY_PATCH}",
                "Build: ${systemBuild()}",
                "Chip: ${android.os.Build.HARDWARE}" + (if (android.os.Build.VERSION.SDK_INT >= 31) ", ${android.os.Build.SOC_MANUFACTURER} ${android.os.Build.SOC_MODEL}" else ""),
                "Memory: $memory",
                "Kind: ${deviceKind.name.lowercase()}",
            ).joinToString("\n"),
            keepEnd = false,
        ))
        runCatching {
            val process = ProcessBuilder("logcat", "-d", "-v", "threadtime", "-t", "4000", "--pid", android.os.Process.myPid().toString())
                .redirectErrorStream(true).start()
            val text = process.inputStream.bufferedReader().use { it.readText() }
            process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS)
            text
        }.getOrNull()?.takeIf { it.isNotBlank() }?.let { add(dev.nitrate.core.diagnostics.ReportPart("Android's log for Nitrate", it)) }
    }
}

/** The container for an Android app ([clientName] and [version] show in the server's device list). */
fun AppContainer(
    context: Context,
    clientName: String,
    version: String,
    serverOverride: MediaServer? = null,
    downloadStoreOverride: dev.nitrate.core.downloads.DownloadStore? = null,
) = AppContainer(AndroidPlatform(context, clientName, version), clientName, version, serverOverride, downloadStoreOverride)

/** What [session] contributes to a playback report. */
fun PlaybackSession.report() = PlayerReport(item.value, plan.value, videoDecoder.value, audioDecoder.value, eventLog(), error.value, frames.lines(), pictureNow(), conversionForced, partsConverted)

/** A playback report with [session]'s item, server decision and player events. */
suspend fun AppContainer.playbackReport(session: PlaybackSession?): String = playbackReport(session?.report())

