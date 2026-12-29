package dev.nitrate.desktop

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import dev.nitrate.android.AppPlatform
import dev.nitrate.android.AppStores
import dev.nitrate.android.notifications.NewEpisodeNotifier
import dev.nitrate.android.playback.ThemeMusic
import dev.nitrate.android.storage.KeyValues
import dev.nitrate.android.storage.settingsFile
import dev.nitrate.android.update.AppUpdater
import dev.nitrate.core.MediaServer
import dev.nitrate.core.downloads.DownloadScheduler
import dev.nitrate.core.jellyfin.ClientIdentity
import dev.nitrate.core.pages.DeviceKind
import dev.nitrate.core.playback.DesktopPlayback
import dev.nitrate.core.playback.DeviceCapabilities
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import java.util.Properties

/** Where the desktop app keeps its things, as each system expects. */
class DesktopFolders(
    /** Settings, sign-ins, scripts: Windows %APPDATA%\Raven, macOS Application Support, Linux XDG data. */
    val data: File,
    /** Thrown away freely: Windows %LOCALAPPDATA%\Raven\cache, macOS Caches, Linux XDG cache. */
    val cache: File,
    /** Downloaded videos: the user's Videos (Movies on macOS) folder, in Raven. */
    val downloads: File,
    /** The app's and the player's logs: Windows %LOCALAPPDATA%\Raven\logs, macOS ~/Library/Logs/Raven, Linux beside the cache. */
    val logs: File = File(cache, "logs"),
) {
    companion object {
        /** The system's own places; NITRATE_HOME puts everything in one folder instead (tests, portable use). */
        fun system(
            env: (String) -> String? = System::getenv,
            os: String = System.getProperty("os.name").orEmpty(),
            home: File = File(System.getProperty("user.home")),
        ): DesktopFolders = named("Raven", env, os, home)

        /**
         * [system]'s folders as the app starts, before anything opens a file in them: those from before the
         * app was called Raven (the same places, in Nitrate) are moved to them first.
         */
        fun atStart(
            env: (String) -> String? = System::getenv,
            os: String = System.getProperty("os.name").orEmpty(),
            home: File = File(System.getProperty("user.home")),
        ): DesktopFolders {
            val now = named("Raven", env, os, home)
            val before = named("Nitrate", env, os, home)
            return DesktopFolders(
                data = moved(before.data, now.data),
                cache = moved(before.cache, now.cache),
                downloads = moved(before.downloads, now.downloads),
                logs = moved(before.logs, now.logs),
            )
        }

        /**
         * [to], with what was in [from] moved there; [from] itself while it can't be moved (something in it is
         * open), so nothing is missing meanwhile. A [to] already in use is kept as it is, and [from] left alone.
         */
        internal fun moved(from: File, to: File): File {
            if (from == to || from.list().isNullOrEmpty() || !to.list().isNullOrEmpty()) return to
            // Only an empty folder is deleted (File.delete refuses any other).
            to.delete()
            to.parentFile?.mkdirs()
            if (!from.renameTo(to)) return from
            // What held it (Windows' Local\Nitrate), once empty.
            from.parentFile?.takeIf { it.name == "Nitrate" }?.delete()
            return to
        }

        private fun named(app: String, env: (String) -> String?, os: String, home: File): DesktopFolders {
            env("NITRATE_HOME")?.takeIf { it.isNotBlank() }?.let { root ->
                val r = File(root)
                return DesktopFolders(File(r, "data"), File(r, "cache"), File(r, "downloads"), File(r, "logs"))
            }
            return when {
                os.startsWith("Windows", ignoreCase = true) -> DesktopFolders(
                    data = File(env("APPDATA") ?: "$home\\AppData\\Roaming", app),
                    cache = File(env("LOCALAPPDATA") ?: "$home\\AppData\\Local", "$app\\cache"),
                    downloads = File(home, "Videos\\$app"),
                    logs = File(env("LOCALAPPDATA") ?: "$home\\AppData\\Local", "$app\\logs"),
                )
                os.startsWith("Mac", ignoreCase = true) -> DesktopFolders(
                    data = File(home, "Library/Application Support/$app"),
                    cache = File(home, "Library/Caches/$app"),
                    downloads = File(home, "Movies/$app"),
                    logs = File(home, "Library/Logs/$app"),
                )
                else -> DesktopFolders(
                    data = File(env("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", app.lowercase()),
                    cache = File(env("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.cache", app.lowercase()),
                    downloads = File(home, "Videos/$app"),
                )
            }
        }
    }
}

/** Small values kept in a properties file (written whole on each change; they're few and small). */
class FileKeyValues(private val file: File) : KeyValues {
    private val values = Properties().apply { runCatching { file.inputStream().use { load(it) } } }

    @Synchronized
    override fun get(key: String): String? = values.getProperty(key)

    @Synchronized
    override fun put(key: String, value: String) {
        values.setProperty(key, value)
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.path + ".tmp")
            tmp.outputStream().use { values.store(it, null) }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        }
    }
}

/**
 * The desktop's side of [dev.nitrate.android.AppContainer]: DataStore files in the user's
 * app-data folder, OkHttp, the mpv profile, downloads run in the app, updates from GitHub.
 */
class DesktopPlatform(
    val version: DesktopVersion,
    val folders: DesktopFolders = DesktopFolders.system(),
    /** What the player passes through to a receiver (the desktop player settings), read when the profile is built. */
    private val bitstream: () -> Set<String> = { emptySet() },
    /** Where notifications are said (Windows' notification area); null: none (tests). */
    private val tray: TrayMessages? = null,
    /** A new mpv for theme music, when libmpv is there; null: none (tests). */
    private val mpv: () -> dev.nitrate.desktop.mpv.MpvApi? = { null },
) : AppPlatform {
    init {
        listOf(folders.data, folders.cache).forEach { it.mkdirs() }
    }

    private val settings = FileKeyValues(File(folders.data, "device.properties"))

    override val deviceKind: DeviceKind = DeviceKind.TABLET

    // The phone's remote steers the PC as it does a TV (mobile-ui `MobileApp`, `DesktopWindow.press`).
    override val steerable: Boolean = true
    override val identity: ClientIdentity = ClientIdentity(
        clientName = dev.nitrate.core.remote.ClientNames.MAIN,
        version = version.name,
        deviceId = settings.get("device_id") ?: kotlin.uuid.Uuid.random().toString().also { settings.put("device_id", it) },
        deviceName = computerName(),
    )
    override val appKind = "desktop"
    override val filesDir: String = folders.data.absolutePath
    override val cacheDir: String = folders.cache.absolutePath
    override val downloadDir: String = folders.downloads.absolutePath

    private fun store(name: String): DataStore<Preferences> =
        settingsFile(File(folders.data, "datastore/$name.preferences_pb").absolutePath)

    override val stores = AppStores(
        display = store("display_settings"),
        playback = store("playback_settings"),
        session = store("session"),
        search = store("search_history"),
        plugins = store("plugins"),
        profiles = store("profiles"),
        backup = store("device_backup"),
    )

    override val libraryKeyValues: KeyValues = FileKeyValues(File(folders.data, "libraries.properties"))

    // OkHttp allows 16 requests per server (pages ask for all their rows together).
    override fun serverEngine(): HttpClientEngine = OkHttp.create {
        config {
            dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 16 })
            // A live connection that died without a word (Wi-Fi to mobile data, the device asleep) is
            // noticed and made again, rather than believed in while invites go unheard.
            pingInterval(30, java.util.concurrent.TimeUnit.SECONDS)
        }
    }

    override fun downloadEngine(): HttpClientEngine = OkHttp.create()

    override fun downloadScheduler(): DownloadScheduler = DesktopApp.downloads

    override fun probeCapabilities(): DeviceCapabilities {
        val screen = runCatching { java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().defaultScreenDevice.displayMode }.getOrNull()
        val os = "${System.getProperty("os.name")} ${System.getProperty("os.version")}"
        return DesktopPlayback.capabilities(
            // A model, not this computer's own name (that's the device name).
            model = "PC ($os, mpv)",
            displayWidth = screen?.width?.takeIf { it > 0 } ?: 1920,
            displayHeight = screen?.height?.takeIf { it > 0 } ?: 1080,
            bitstream = bitstream(),
        )
    }

    // The displays' EDIDs: every desktop system lets a program read them (Windows' registry, Linux's DRM files, macOS' ioreg).
    override fun hdmiReport(): dev.nitrate.core.playback.EdidFacts? = DisplayEdid.cached()

    override fun themeMusic(server: MediaServer): ThemeMusic = DesktopThemeMusic(server, mpv)
    override fun speech(): dev.nitrate.android.writing.Speech = DesktopSpeech()

    // Notifications in Windows' notification area while Nitrate runs, their switches in notifications.properties.
    override fun newEpisodes(server: MediaServer): NewEpisodeNotifier =
        tray?.let { DesktopNotifier(server, FileKeyValues(File(folders.data, "notifications.properties")), it) } ?: NewEpisodeNotifier.None

    override fun updater(): AppUpdater = DesktopUpdater(version, File(folders.data, "updates.properties"), File(folders.cache, "updates"))

    // OkHttp re-resolves on each request; the server address is re-picked when the app opens.
    override fun watchNetwork(onChange: () -> Unit) = Unit

    override fun appLog(): dev.nitrate.android.AppLog = DesktopLog.files(folders.logs)

    override fun reportParts(): List<dev.nitrate.core.diagnostics.ReportPart> = WindowsReport.parts() + DesktopLog.reportParts(folders.logs)

    override fun homeFolder(): String? = System.getProperty("user.home")

    override fun utcOffsetMs(): Long = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()).toLong()

    override fun timestamp(): String = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", java.util.Locale.US).format(java.util.Date())

    private companion object {
        fun computerName(): String = System.getenv("COMPUTERNAME")?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()?.takeIf { it.isNotBlank() && it != "localhost" }
            ?: "Raven desktop" // English on purpose: the device's name as the server lists it
    }
}

/** This build's version and update channel (from the build: release.yml sets them). */
data class DesktopVersion(val name: String, val code: Int, val channel: dev.nitrate.core.update.UpdateChannel) {
    companion object {
        fun load(): DesktopVersion {
            val p = Properties()
            DesktopVersion::class.java.getResourceAsStream("/dev/nitrate/desktop/version.properties")?.use { p.load(it) }
            val channel = when (p.getProperty("channel")) {
                "stable" -> dev.nitrate.core.update.UpdateChannel.STABLE
                "beta", "dev" -> dev.nitrate.core.update.UpdateChannel.BETA
                else -> dev.nitrate.core.update.UpdateChannel.NONE
            }
            return DesktopVersion(p.getProperty("name") ?: "0.1.0", p.getProperty("code")?.toIntOrNull() ?: 1, channel)
        }
    }
}
