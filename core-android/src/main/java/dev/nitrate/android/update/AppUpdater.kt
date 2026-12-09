package dev.nitrate.android.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import dev.nitrate.core.update.AppRelease
import dev.nitrate.core.update.Releases
import dev.nitrate.core.update.UpdateChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Keeps the app up to date from the project's GitHub releases: finds a newer build for this app
 * and the chosen channel ([setChannel]; by default the one this build came from), downloads it, checks it against the release's
 * SHA256SUMS, and hands it to Android's installer (which always asks the user to confirm).
 */
class AndroidUpdater(private val context: Context, private val app: String) : AppUpdater {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    override val state: StateFlow<UpdateState> = _state

    val appId: String = context.packageName
    val versionCode: Int = runCatching {
        val info = context.packageManager.getPackageInfo(appId, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else @Suppress("DEPRECATION") info.versionCode
    }.getOrDefault(0)
    override val versionName: String = runCatching { context.packageManager.getPackageInfo(appId, 0).versionName }.getOrNull().orEmpty()
    override val builtFor: UpdateChannel = UpdateChannel.builtFor(appId, versionName)
    private val _channel = MutableStateFlow(
        if (builtFor == UpdateChannel.NONE) UpdateChannel.NONE else UpdateChannel.named(prefs.getString(KEY_CHANNEL, null)) ?: builtFor,
    )
    override val channel: StateFlow<UpdateChannel> = _channel

    override fun setChannel(channel: UpdateChannel) {
        if (builtFor == UpdateChannel.NONE || channel == UpdateChannel.NONE || channel == _channel.value) return
        prefs.edit().putString(KEY_CHANNEL, channel.name).remove(KEY_SKIPPED).apply()
        _channel.value = channel
        if (_state.value !is UpdateState.Downloading && _state.value !is UpdateState.Installing) _state.value = UpdateState.Idle
        check()
    }

    private val _autoCheck = MutableStateFlow(prefs.getBoolean(KEY_AUTO, true))

    /** Look for updates by itself when the app opens. */
    override val autoCheck: StateFlow<Boolean> = _autoCheck

    override fun setAutoCheck(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO, on).apply()
        _autoCheck.value = on
    }

    private val _autoInstall = MutableStateFlow(prefs.getBoolean(KEY_AUTO_INSTALL, true))
    override val autoInstall: StateFlow<Boolean> = _autoInstall

    override fun setAutoInstall(on: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_INSTALL, on).apply()
        _autoInstall.value = on
    }

    /**
     * Android installs with no questions only from Android 12, and only for the app that installed
     * the one there now: true once Nitrate has updated itself (the first install, from a browser or
     * file manager, makes the first update ask).
     */
    override val canInstallQuietly: Boolean
        get() {
            if (Build.VERSION.SDK_INT < 31 || !context.packageManager.canRequestPackageInstalls()) return false
            return runCatching { context.packageManager.getInstallSourceInfo(appId).installingPackageName == appId }.getOrDefault(false)
        }

    /** An update downloaded and checked in the background, waiting for [backgrounded]. */
    @Volatile private var prepared: Pair<AppRelease, File>? = null
    @Volatile private var preparing = false

    private fun prepare(release: AppRelease) {
        if (preparing || prepared?.first?.tag == release.tag) return
        preparing = true
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { download(release, shown = false) } }
                .onSuccess { prepared = release to it }
                // Quietly: the next check tries again; a person can still update from Settings.
            preparing = false
        }
    }

    override fun backgrounded() {
        val (release, apk) = prepared ?: return
        if (!_autoInstall.value || !canInstallQuietly || !apk.isFile) return
        prepared = null
        _state.value = UpdateState.Installing(release)
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { commit(apk) } }
                .onFailure { _state.value = UpdateState.Idle }
        }
    }

    /** On app start: checks if automatic checks are on and the last one was a while ago. */
    override fun checkIfDue() {
        if (!_autoCheck.value || _channel.value == UpdateChannel.NONE) return
        if (System.currentTimeMillis() - prefs.getLong(KEY_LAST, 0) < CHECK_EVERY_MS) return
        check(quiet = true)
    }

    /** Looks now. [quiet] leaves the state Idle (not "up to date") when there's nothing new. */
    override fun check(quiet: Boolean) {
        val channel = _channel.value
        if (channel == UpdateChannel.NONE) {
            _state.value = UpdateState.Failed(dev.nitrate.core.words.words("update_dev_build"))
            return
        }
        if (_state.value is UpdateState.Downloading || _state.value is UpdateState.Installing) return
        _state.value = UpdateState.Checking
        scope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { allReleases() } }
            prefs.edit().putLong(KEY_LAST, System.currentTimeMillis()).apply()
            result.onSuccess { releases ->
                val newest = Releases.newest(releases, versionCode, channel)
                _state.value = when {
                    newest == null -> if (quiet) UpdateState.Idle else UpdateState.UpToDate
                    // An update the user put off stays quiet until something newer comes.
                    quiet && prefs.getString(KEY_SKIPPED, null) == newest.tag -> UpdateState.Idle
                    // Installed by itself when the app next goes to the background: nothing to ask.
                    quiet && _autoInstall.value && canInstallQuietly -> { prepare(newest); UpdateState.Idle }
                    else -> UpdateState.Available(newest)
                }
            }.onFailure { e ->
                _state.value = if (quiet) UpdateState.Idle else UpdateState.Failed(dev.nitrate.core.words.words("update_check_failed", e.message?.let { dev.nitrate.core.words.Words.plain(it) } ?: dev.nitrate.core.words.words("update_no_connection")))
            }
        }
    }

    /** "Later": don't bring this one up again on its own. */
    override fun skip(release: AppRelease) {
        prefs.edit().putString(KEY_SKIPPED, release.tag).apply()
        _state.value = UpdateState.Idle
    }

    /** Back to offering [release], e.g. while the user is off allowing installs. */
    override fun offer(release: AppRelease) {
        _state.value = UpdateState.Available(release)
    }

    override fun dismiss() {
        _state.value = UpdateState.Idle
    }

    /** Downloads [release], verifies it, and opens Android's installer. */
    override fun install(release: AppRelease) {
        if (Build.VERSION.SDK_INT >= 26 && !context.packageManager.canRequestPackageInstalls()) {
            val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$appId")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            _state.value = UpdateState.NeedsPermission(release, settings)
            return
        }
        _state.value = UpdateState.Downloading(release, 0f)
        scope.launch {
            runCatching {
                val apk = withContext(Dispatchers.IO) { download(release) }
                _state.value = UpdateState.Installing(release)
                withContext(Dispatchers.IO) { commit(apk) }
            }.onFailure { e -> _state.value = UpdateState.Failed(dev.nitrate.core.words.words("update_failed", (e as? dev.nitrate.core.words.WordsException)?.words ?: dev.nitrate.core.words.Words.plain(e.message ?: e.javaClass.simpleName)), release) }
        }
    }

    private fun allReleases(): List<AppRelease> = buildList {
        for (page in 1..10) {
            val body = fetch(Releases.listUrl(page))
            addAll(Releases.parse(body, app))
            if (Releases.pageCount(body) < Releases.PAGE_SIZE) break
        }
    }

    /** Downloads [release] and checks it against the release's checksums; [shown]: progress in [state]. */
    private fun download(release: AppRelease, shown: Boolean = true): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, release.apkName)
        val digest = MessageDigest.getInstance("SHA-256")
        val connection = open(release.apkUrl)
        val total = connection.contentLengthLong.takeIf { it > 0 }
        connection.inputStream.use { input ->
            file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var read = 0L
                var lastShown = 0f
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    read += n
                    if (shown && total != null) {
                        val p = read.toFloat() / total
                        if (p - lastShown > 0.01f) {
                            lastShown = p
                            _state.value = UpdateState.Downloading(release, p)
                        }
                    }
                }
            }
        }
        // Only install what the release says it published.
        release.sumsUrl?.let { url ->
            val expected = Releases.checksum(fetch(url), release.apkName) ?: error("The release doesn't list a checksum for ${release.apkName}")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) {
                file.delete()
                throw dev.nitrate.core.words.WordsException(dev.nitrate.core.words.words("update_checksum_mismatch"))
            }
        }
        return file
    }

    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(appId)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("nitrate.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val intent = Intent(context, InstallResultReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    /** From [InstallResultReceiver]: the installer's verdict. */
    internal fun onInstallResult(status: Int, message: String?) {
        val release = (_state.value as? UpdateState.Installing)?.release
        if (status != PackageInstaller.STATUS_SUCCESS && status != PackageInstaller.STATUS_PENDING_USER_ACTION) {
            _state.value = if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                release?.let { UpdateState.Available(it) } ?: UpdateState.Idle
            } else {
                UpdateState.Failed(message?.let { dev.nitrate.core.words.words("update_not_installed", it) } ?: dev.nitrate.core.words.words("update_not_installed_status", status), release)
            }
        }
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 30_000
        setRequestProperty("Accept", "application/vnd.github+json")
        setRequestProperty("User-Agent", "Nitrate-updater")
        instanceFollowRedirects = true
    }

    private fun fetch(url: String): String = open(url).let { c ->
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
        c.inputStream.use { it.readBytes().decodeToString() }
    }

    companion object {
        private const val KEY_AUTO = "auto_check"
        private const val KEY_LAST = "last_check"
        private const val KEY_SKIPPED = "skipped_tag"
        private const val KEY_CHANNEL = "channel"
        private const val KEY_AUTO_INSTALL = "auto_install"
        private const val CHECK_EVERY_MS = 6 * 60 * 60_000L

        /** Set by the app container so the receiver can report back. */
        @Volatile
        internal var current: AndroidUpdater? = null
    }
}

/** Receives Android's installer result; shows its confirmation screen when it asks for one. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
        }
        AndroidUpdater.current?.onInstallResult(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
