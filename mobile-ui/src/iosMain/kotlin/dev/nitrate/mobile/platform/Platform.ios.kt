package dev.nitrate.mobile.platform

import dev.nitrate.android.words.string
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.platform_ios_export_failed
import dev.nitrate.mobile.ui.res.platform_ios_on_device
import dev.nitrate.mobile.ui.res.platform_ios_unreadable
import dev.nitrate.mobile.ui.res.platform_ios_your_tv
import kotlinx.coroutines.launch
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.graphics.asComposeImageBitmap
import coil3.toBitmap
import dev.nitrate.core.playback.SoundOutput
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import platform.Foundation.NSDate
import platform.Foundation.NSDateFormatter
import platform.Foundation.NSDateFormatterLongStyle
import platform.Foundation.NSDateFormatterMediumStyle
import platform.Foundation.NSDateFormatterNoStyle
import platform.Foundation.NSDateFormatterShortStyle
import platform.Foundation.NSNumber
import platform.Foundation.NSNumberFormatter
import platform.Foundation.NSNumberFormatterDecimalStyle
import platform.Foundation.NSTimeZone
import platform.Foundation.NSURL
import platform.Foundation.dateWithTimeIntervalSince1970
import platform.Foundation.localTimeZone
import platform.UIKit.UIApplication
import platform.UIKit.UIPasteboard
import kotlinx.cinterop.addressOf
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.popoverPresentationController
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import dev.nitrate.android.writing.asTransferDocs

private fun date(ms: Long) = NSDate.dateWithTimeIntervalSince1970(ms / 1000.0)

private fun styled(ms: Long, date: ULong, time: ULong) = NSDateFormatter().apply {
    dateStyle = date
    timeStyle = time
}.stringFromDate(date(ms))

actual fun formatDate(ms: Long, style: DateStyle): String = styled(
    ms,
    when (style) {
        DateStyle.SHORT -> NSDateFormatterShortStyle
        DateStyle.MEDIUM -> NSDateFormatterMediumStyle
        DateStyle.LONG -> NSDateFormatterLongStyle
    },
    NSDateFormatterNoStyle,
)

actual fun formatTime(ms: Long): String = styled(ms, NSDateFormatterNoStyle, NSDateFormatterShortStyle)

actual fun formatDateTime(ms: Long): String = styled(ms, NSDateFormatterMediumStyle, NSDateFormatterShortStyle)

actual fun formatPattern(ms: Long, pattern: String): String = NSDateFormatter().apply {
    // Like Android's SimpleDateFormat with the device's locale: the pattern's own order and words.
    setLocalizedDateFormatFromTemplate(pattern)
}.stringFromDate(date(ms))

actual val pictureBlurWorks: Boolean = true

actual fun timeZoneOffsetMs(): Long = NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate()) * 1000L

actual fun timeZoneOffsetMsAt(ms: Long): Long = NSTimeZone.localTimeZone.secondsFromGMTForDate(NSDate.dateWithTimeIntervalSince1970(ms / 1000.0)) * 1000L

actual fun formatDecimal(value: Double, decimals: Int): String = NSNumberFormatter().apply {
    numberStyle = NSNumberFormatterDecimalStyle
    minimumFractionDigits = decimals.toULong()
    maximumFractionDigits = decimals.toULong()
}.stringFromNumber(NSNumber(value)) ?: value.toString()

@Composable
actual fun rememberPlatformActions(): PlatformActions = remember {
    PlatformActions(
        openUrl = { url ->
            NSURL.URLWithString(url)?.let { UIApplication.sharedApplication.openURL(it, options = emptyMap<Any?, Any>(), completionHandler = null); true } ?: false
        },
        // iOS shows its own paste confirmation; there's no toast.
        copy = { text, _ -> UIPasteboard.generalPasteboard.string = text },
        toast = { },
        // The phone's own buttons set the volume; apps can't on iOS.
        adjustVolume = { },
    )
}

// iOS has no system Back for apps; screens have their own back buttons (swipe-back comes with navigation).
@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) = Unit

private suspend fun notificationStatus(): platform.UserNotifications.UNAuthorizationStatus = kotlinx.coroutines.suspendCancellableCoroutine { done ->
    platform.UserNotifications.UNUserNotificationCenter.currentNotificationCenter().getNotificationSettingsWithCompletionHandler { s ->
        done.resumeWith(Result.success(s?.authorizationStatus ?: platform.UserNotifications.UNAuthorizationStatusNotDetermined))
    }
}

/** Whether iOS shows Nitrate's notifications now (allowed by the person; not asked yet is no). */
suspend fun notificationsAllowed(): Boolean = notificationStatus().let {
    it != platform.UserNotifications.UNAuthorizationStatusNotDetermined && it != platform.UserNotifications.UNAuthorizationStatusDenied
}

@Composable
actual fun rememberNotificationsAllowed(): suspend () -> Boolean = remember { { notificationsAllowed() } }

/** iOS's settings for Nitrate; never asked yet, iOS's own question instead (its settings have no notifications line until then). */
@Composable
actual fun rememberOpenNotificationSettings(): () -> Unit {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val ask = rememberNotificationPermission { }
    return remember {
        {
            scope.launch {
                if (notificationStatus() == platform.UserNotifications.UNAuthorizationStatusNotDetermined) ask { }
                else NSURL.URLWithString(platform.UIKit.UIApplicationOpenSettingsURLString)?.let {
                    UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null)
                }
            }
            Unit
        }
    }
}

/** Asks iOS for permission to show alerts (it asks the person once; later answers come straight back). */
@Composable
actual fun rememberNotificationPermission(onGranted: () -> Unit): (proceed: () -> Unit) -> Unit {
    val granted = androidx.compose.runtime.rememberUpdatedState(onGranted)
    return remember {
        { _ ->
            platform.UserNotifications.UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
                platform.UserNotifications.UNAuthorizationOptionAlert or platform.UserNotifications.UNAuthorizationOptionSound,
            ) { ok, _ -> if (ok) platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) { granted.value() } }
        }
    }
}

/** The screen on top, to present the system's pickers from. */
private fun topController(): platform.UIKit.UIViewController? {
    var c = UIApplication.sharedApplication.keyWindow?.rootViewController
    while (c?.presentedViewController != null) c = c.presentedViewController
    return c
}

private fun platform.Foundation.NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { pinned -> platform.posix.memcpy(pinned.addressOf(0), bytes, length) }
    return out
}

private fun ByteArray.toNSData(): platform.Foundation.NSData = usePinned { pinned ->
    platform.Foundation.NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
}

/** The photo library picker (PHPicker, no permission needed); the picture comes as JPEG. */
@Composable
actual fun rememberImagePicker(onPicked: (bytes: ByteArray, mime: String) -> Unit): () -> Unit {
    val picked = androidx.compose.runtime.rememberUpdatedState(onPicked)
    // The picker holds its delegate weakly: kept here for as long as the screen is.
    val delegate = remember {
        object : platform.darwin.NSObject(), platform.PhotosUI.PHPickerViewControllerDelegateProtocol {
            override fun picker(picker: platform.PhotosUI.PHPickerViewController, didFinishPicking: List<*>) {
                picker.dismissViewControllerAnimated(true, completion = null)
                val result = didFinishPicking.firstOrNull() as? platform.PhotosUI.PHPickerResult ?: return
                result.itemProvider.loadDataRepresentationForTypeIdentifier("public.jpeg") { data, _ ->
                    val bytes = data?.toByteArray() ?: return@loadDataRepresentationForTypeIdentifier
                    platform.darwin.dispatch_async(platform.darwin.dispatch_get_main_queue()) { picked.value(bytes, "image/jpeg") }
                }
            }
        }
    }
    return remember {
        {
            val config = platform.PhotosUI.PHPickerConfiguration().apply {
                filter = platform.PhotosUI.PHPickerFilter.imagesFilter
                selectionLimit = 1
            }
            val picker = platform.PhotosUI.PHPickerViewController(configuration = config)
            picker.delegate = delegate
            topController()?.presentViewController(picker, animated = true, completion = null)
        }
    }
}

/** Saving goes through the share sheet (Save to Files, AirDrop…); opening through the Files picker. */
@Composable
actual fun rememberFilePickers(onOpened: (ByteArray) -> Unit, onResult: (String) -> Unit): FilePickers {
    val opened = androidx.compose.runtime.rememberUpdatedState(onOpened)
    val result = androidx.compose.runtime.rememberUpdatedState(onResult)
    val unreadable = stringResource(Res.string.platform_ios_unreadable)
    val exportFailed = stringResource(Res.string.platform_ios_export_failed)
    val delegate = remember {
        object : platform.darwin.NSObject(), platform.UIKit.UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: platform.UIKit.UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val url = didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
                val data = platform.Foundation.NSData.create(contentsOfURL = url)
                if (data == null) result.value(unreadable) else opened.value(data.toByteArray())
            }
        }
    }
    return remember {
        FilePickers(
            save = { fileName, _, bytes ->
                val path = platform.Foundation.NSTemporaryDirectory() + fileName
                if (!bytes.toNSData().writeToFile(path, atomically = true)) {
                    result.value(exportFailed)
                } else {
                    val share = platform.UIKit.UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(path)), applicationActivities = null)
                    val top = topController()
                    // iPad shows the sheet as a popover, which needs somewhere to point.
                    share.popoverPresentationController?.sourceView = top?.view
                    top?.presentViewController(share, animated = true, completion = null)
                }
            },
            open = {
                val picker = platform.UIKit.UIDocumentPickerViewController(
                    forOpeningContentTypes = listOf(platform.UniformTypeIdentifiers.UTTypeData),
                    asCopy = true,
                )
                picker.delegate = delegate
                topController()?.presentViewController(picker, animated = true, completion = null)
            },
        )
    }
}

// Speaker layouts are Android's (AVAudioSession routes come later); stereo plays as stereo.
@Composable
actual fun rememberSoundOutput(): State<SoundOutput?> = remember { mutableStateOf(null) }

@Composable
actual fun rememberLicenceText(name: String): String? = androidx.compose.runtime.remember(name) {
    // Bundled by the Xcode project as the "licenses" folder (iosApp/project.yml).
    val folder = platform.Foundation.NSBundle.mainBundle.resourcePath ?: return@remember null
    runCatching { okio.FileSystem.SYSTEM.read(okio.Path.Companion.run { "$folder/licenses/$name".toPath() }) { readUtf8() } }.getOrNull()
}

actual fun fullScreenDialog() = DialogProperties(usePlatformDefaultWidth = false)


/** This iPhone's or iPad's IPv4 address on the Wi-Fi (en0, else another en interface), for the transfer page's link. */
@OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
internal fun lanAddress(): String? = kotlinx.cinterop.memScoped {
    val list = alloc<kotlinx.cinterop.CPointerVar<platform.darwin.ifaddrs>>()
    if (platform.darwin.getifaddrs(list.ptr) != 0) return null
    try {
        var other: String? = null
        var p = list.value
        while (p != null) {
            val entry = p.pointed
            val name = entry.ifa_name?.toKString()
            val address = entry.ifa_addr
            if (name != null && name.startsWith("en") && address != null && address.pointed.sa_family.toInt() == platform.posix.AF_INET) {
                val text = allocArray<kotlinx.cinterop.ByteVar>(platform.posix.INET_ADDRSTRLEN)
                val inet = address.reinterpret<platform.posix.sockaddr_in>()
                if (platform.darwin.inet_ntop(platform.posix.AF_INET, inet.pointed.sin_addr.ptr, text, platform.posix.INET_ADDRSTRLEN.convert()) != null) {
                    val ip = text.toKString()
                    if (name == "en0") return ip
                    if (other == null) other = ip
                }
            }
            p = entry.ifa_next
        }
        other
    } finally {
        platform.darwin.freeifaddrs(list.value)
    }
}

/** The transfer page, served from this iPhone or iPad on the Wi-Fi while switched on (the same server every app uses). */
@Composable
actual fun rememberScriptTransfer(store: dev.nitrate.android.writing.WritingStore, settings: suspend () -> dev.nitrate.core.writing.WritingSettings): ScriptTransfer? = remember(store) {
    val server = dev.nitrate.core.writing.TransferServer(store.asTransferDocs(settings)) { it.string() }
    val scope = kotlinx.coroutines.MainScope()
    object : ScriptTransfer {
        override val state = kotlinx.coroutines.flow.MutableStateFlow(TransferState()).also { out ->
            scope.launch { server.state.collect { s -> out.value = TransferState(s.running, s.address, s.pin, s.note) } }
        }
        override fun start() = server.start(lanAddress())
        override fun stop(note: dev.nitrate.core.words.Words?) = server.stop(note)
    }
}

actual fun toImageBitmap(image: coil3.Image): androidx.compose.ui.graphics.ImageBitmap = image.toBitmap().asComposeImageBitmap()

actual fun softwareImage(builder: coil3.request.ImageRequest.Builder): coil3.request.ImageRequest.Builder = builder

actual val canTestPlay: Boolean = false

/** Casting through the Swift app's Cast SDK bridge ([IosCast]); null until the app ships one. */
@androidx.compose.runtime.Composable
actual fun rememberCast(): CastControl? {
    val container = dev.nitrate.mobile.ui.LocalAppContainer.current
    return remember(container) {
        IosCast.get()?.also { cast -> container?.let { c -> cast.parse = { c.server.castStatus(it) } } }
    }
}

/** Lock screen and Control Center follow another device's playback (app-core `RemoteFollower`). */
@androidx.compose.runtime.Composable
actual fun rememberRemoteFollower(): (sessionId: String) -> Unit {
    val container = dev.nitrate.mobile.ui.LocalAppContainer.current
    return remember(container) { { id -> if (container != null) RemoteFollowing.follow(container, id) } }
}

/**
 * The one device followed on the lock screen at a time: its title, where it is, and play/pause,
 * seek, next/previous sent back through the server. iOS only shows Now Playing for the app that
 * last played sound, so it appears once Nitrate has played something this run (the music player or
 * a video); it lets go when nothing has played there for a minute.
 */
object RemoteFollowing {
    private val scope = kotlinx.coroutines.MainScope()
    private var follower: dev.nitrate.android.remote.RemoteFollower? = null
    private var showing: kotlinx.coroutines.Job? = null

    fun follow(container: dev.nitrate.android.AppContainer, sessionId: String) {
        if (follower?.sessionId == sessionId) return
        stop()
        val server = container.server
        val f = dev.nitrate.android.remote.RemoteFollower(server, sessionId, scope, onGone = { stop() })
        follower = f
        NowPlaying.take(f, object : NowPlaying.Controls {
            override fun play() = f.setPlaying(true)
            override fun pause() = f.setPlaying(false)
            override fun toggle() = f.toggle()
            override fun next() = f.next()
            override fun previous() = f.previous()
            override fun seekTo(ms: Long) = f.seekTo(ms)
        })
        f.start()
        showing = scope.launch {
            f.seen.collect { seen ->
                val s = seen.session
                val item = s?.nowPlaying ?: return@collect
                NowPlaying.update(f, NowPlaying.Info(
                    title = item.displayTitle,
                    artist = listOfNotNull(item.episodeLabel, getString(Res.string.platform_ios_on_device, s.deviceName ?: getString(Res.string.platform_ios_your_tv))).joinToString(" · "),
                    durationMs = item.runtimeMs ?: 0,
                    positionMs = f.positionMs(),
                    playing = !s.isPaused,
                    artworkUrl = server.imageUrl(item),
                ))
            }
        }
    }

    fun stop() {
        showing?.cancel()
        follower?.let { it.stop(); NowPlaying.release(it) }
        follower = null
    }
}

actual val hasMobileData: Boolean = true

actual fun readDisplaySeen(hdr: Set<String>): dev.nitrate.core.playback.DisplaySeen? = null

// Read as the page opens; VoiceOver is rarely switched while a page is open.
@Composable
actual fun rememberScreenReaderOn(): Boolean = remember { platform.UIKit.UIAccessibilityIsVoiceOverRunning() }

/** The iPhone app ships no subtitle typefaces of its own: the sample is drawn in the system's. */
@androidx.compose.runtime.Composable
actual fun subtitleFont(font: dev.nitrate.core.playback.SubtitleFont?): androidx.compose.ui.text.font.FontFamily? = null

actual val showsFadeInAccess: Boolean = false

@Composable
actual fun rememberFadeInState(account: String): () -> FadeInState = { FadeInState(signedIn = false, online = false) }

@Composable
actual fun FadeInAccessPage(account: String, modifier: androidx.compose.ui.Modifier, onFile: (ByteArray) -> Unit) = Unit
