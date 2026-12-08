@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package dev.nitrate.mobile.platform

import dev.nitrate.android.words.said
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.LightSample
import dev.nitrate.core.playback.ToneSample
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.get
import kotlinx.cinterop.toKString
import kotlinx.cinterop.ptr
import kotlinx.cinterop.alloc
import kotlinx.cinterop.reinterpret
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.AVAudioSessionRecordPermissionGranted
import platform.AVFAudio.AVAudioTime
import platform.AVFoundation.AVAuthorizationStatusAuthorized
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureDevicePositionBack
import platform.AVFoundation.AVCaptureDeviceTypeBuiltInWideAngleCamera
import platform.AVFoundation.AVCaptureExposureModeLocked
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPreset640x480
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureWhiteBalanceModeLocked
import platform.AVFoundation.AVMediaTypeVideo
import platform.AVFoundation.authorizationStatusForMediaType
import platform.AVFoundation.exposureDuration
import platform.AVFoundation.defaultDeviceWithDeviceType
import platform.AVFoundation.isExposureModeSupported
import platform.AVFoundation.exposureMode
import platform.AVFoundation.setExposureMode
import platform.AVFoundation.isWhiteBalanceModeSupported
import platform.AVFoundation.whiteBalanceMode
import platform.AVFoundation.setWhiteBalanceMode
import platform.AVFAudio.setActive
import platform.AVFAudio.inputLatency
import platform.AVFoundation.requestAccessForMediaType
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreVideo.CVPixelBufferGetBaseAddressOfPlane
import platform.CoreVideo.CVPixelBufferGetBytesPerRowOfPlane
import platform.CoreVideo.CVPixelBufferGetHeightOfPlane
import platform.CoreVideo.CVPixelBufferGetWidthOfPlane
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.Foundation.NSLock
import platform.UIKit.UIApplication
import platform.darwin.NSObject
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue
import platform.darwin.dispatch_queue_create
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.sync_meter_camera_not_opened
import dev.nitrate.mobile.ui.res.sync_meter_camera_not_usable
import dev.nitrate.mobile.ui.res.sync_meter_capture_failed
import dev.nitrate.mobile.ui.res.sync_meter_mic_not_usable
import dev.nitrate.mobile.ui.res.sync_meter_no_camera
import org.jetbrains.compose.resources.getString

/** The iPhone's back camera and microphone, where there's a camera (not the simulator). */
@Composable
actual fun rememberSyncMeter(): SyncMeter? = remember {
    if (backCamera() != null) IosSyncMeter() else null
}

@Composable
actual fun rememberCameraAndMicPermission(onGranted: () -> Unit, onRefused: (askAgain: Boolean) -> Unit): (proceed: () -> Unit) -> Unit {
    val granted by rememberUpdatedState(onGranted)
    val refused by rememberUpdatedState(onRefused)
    return remember {
        { proceed ->
            val camera = AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized
            @Suppress("DEPRECATION")
            val mic = AVAudioSession.sharedInstance().recordPermission == AVAudioSessionRecordPermissionGranted
            if (camera && mic) {
                proceed()
            } else {
                AVCaptureDevice.requestAccessForMediaType(AVMediaTypeVideo) { cameraOk ->
                    @Suppress("DEPRECATION")
                    AVAudioSession.sharedInstance().requestRecordPermission { micOk ->
                        // iOS asks once: refused, only the app's page in Settings can allow them.
                        dispatch_async(dispatch_get_main_queue()) { if (cameraOk && micOk) granted() else refused(false) }
                    }
                }
            }
        }
    }
}

@Composable
actual fun rememberOpenAppSettings(): (() -> Unit)? = remember {
    {
        platform.Foundation.NSURL.URLWithString(platform.UIKit.UIApplicationOpenSettingsURLString)?.let {
            UIApplication.sharedApplication.openURL(it, emptyMap<Any?, Any>(), null)
        }
        Unit
    }
}

@Composable
actual fun KeepScreenOn(on: Boolean) {
    DisposableEffect(on) {
        UIApplication.sharedApplication.idleTimerDisabled = on
        onDispose { UIApplication.sharedApplication.idleTimerDisabled = false }
    }
}

internal fun backCamera(): AVCaptureDevice? =
    AVCaptureDevice.defaultDeviceWithDeviceType(AVCaptureDeviceTypeBuiltInWideAngleCamera, AVMediaTypeVideo, AVCaptureDevicePositionBack)
        ?: AVCaptureDevice.defaultDeviceWithMediaType(AVMediaTypeVideo)

/** What the camera queue and the microphone's thread share with the recording, under one lock. */
private class Shared {
    val lock = NSLock()
    val light = mutableListOf<LightSample>()
    val tone = mutableListOf<ToneSample>()
    var lastLight = 0f
    var lastSound = 0f
    var exposureNs = 33_000_000L

    inline fun <T> locked(block: Shared.() -> T): T {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }
}

/** Each camera frame's mean brightness (the luma plane, every 4th pixel), stamped on the host clock. */
private class FrameReader(private val shared: Shared) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
    override fun captureOutput(output: AVCaptureOutput, didOutputSampleBuffer: CMSampleBufferRef?, fromConnection: AVCaptureConnection) {
        val buffer = didOutputSampleBuffer ?: return
        val atNs = (CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(buffer)) * 1e9).toLong()
        val image = CMSampleBufferGetImageBuffer(buffer) ?: return
        CVPixelBufferLockBaseAddress(image, kCVPixelBufferLock_ReadOnly)
        try {
            val base = CVPixelBufferGetBaseAddressOfPlane(image, 0u)?.reinterpret<UByteVar>() ?: return
            val row = CVPixelBufferGetBytesPerRowOfPlane(image, 0u).toInt()
            val width = CVPixelBufferGetWidthOfPlane(image, 0u).toInt()
            val height = CVPixelBufferGetHeightOfPlane(image, 0u).toInt()
            var sum = 0L
            var n = 0
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) { sum += base[y * row + x].toLong(); n++; x += 4 }
                y += 4
            }
            val luma = if (n == 0) 0f else sum.toFloat() / n
            shared.locked {
                lastLight = luma
                light += LightSample(atNs, exposureNs, luma)
            }
        } finally {
            CVPixelBufferUnlockBaseAddress(image, kCVPixelBufferLock_ReadOnly)
        }
    }
}

/**
 * AVFoundation on one clock (the host clock): the back camera on a small picture, each frame's mean
 * brightness with its presentation time, exposure and white balance locked once settled so a flash
 * isn't evened out; the microphone in measurement mode (Apple's processing off), the beep's pitch
 * measured (Goertzel) every 2.5 ms, each block placed by the input's host time less the input latency.
 */
private class IosSyncMeter : SyncMeter {
    /** "ios:" and the hardware model ("iPhone15,2"), which says which microphone and latency it has. */
    override val identity: String = "ios:" + (runCatching<String> {
        kotlinx.cinterop.memScoped {
            val info = alloc<platform.posix.utsname>()
            platform.posix.uname(info.ptr)
            info.machine.toKString()
        }
    }.getOrNull() ?: "iPhone")

    override suspend fun record(durationMs: Long, live: (light: Float, sound: Float) -> Unit): SyncRecording {
        val shared = Shared()
        val device = backCamera() ?: return SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_no_camera))
        val session = AVCaptureSession()
        val engine = AVAudioEngine()
        val audio = AVAudioSession.sharedInstance()
        try {
            // ---- Camera ----
            val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null) as? AVCaptureDeviceInput
                ?: return SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_camera_not_opened))
            session.sessionPreset = AVCaptureSessionPreset640x480
            if (session.canAddInput(input)) session.addInput(input)
            val output = AVCaptureVideoDataOutput()
            output.alwaysDiscardsLateVideoFrames = true
            val reader = FrameReader(shared)
            output.setSampleBufferDelegate(reader, dispatch_queue_create("sync-camera", null))
            if (session.canAddOutput(output)) session.addOutput(output) else return SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_camera_not_usable))
            withContext(Dispatchers.Default) { session.startRunning() }

            // ---- Microphone ----
            if (!audio.setCategory(AVAudioSessionCategoryRecord, AVAudioSessionModeMeasurement, 0u, null) || !audio.setActive(true, null)) {
                return SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_mic_not_usable))
            }
            val latencyNs = (audio.inputLatency * 1e9).toLong()
            val mic = engine.inputNode
            val format = mic.outputFormatForBus(0u)
            val rate = format.sampleRate
            if (rate <= 0.0) return SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_mic_not_usable))
            val block = (rate / 400).toInt().coerceAtLeast(1)
            val coeff = 2 * cos(2 * PI * AvSync.TONE_HZ / rate)
            mic.installTapOnBus(0u, 4096u, format) { buffer, time ->
                if (buffer == null || time == null || !time.hostTimeValid) return@installTapOnBus
                val data = buffer.floatChannelData?.get(0) ?: return@installTapOnBus
                val frames = buffer.frameLength.toInt()
                // When the buffer's first frame reached the microphone, on the host clock.
                val startNs = (AVAudioTime.secondsForHostTime(time.hostTime) * 1e9).toLong() - latencyNs
                var i = 0
                while (i + block <= frames) {
                    var s1 = 0.0
                    var s2 = 0.0
                    var power = 0.0
                    for (k in i until i + block) {
                        val x = data[k].toDouble()
                        power += x * x
                        val s0 = x + coeff * s1 - s2
                        s2 = s1
                        s1 = s0
                    }
                    val level = (sqrt((s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0)) / block).toFloat()
                    val loudness = sqrt(power / block).toFloat()
                    val at = startNs + (i * 1e9 / rate).toLong()
                    shared.locked {
                        lastSound = level
                        tone += ToneSample(at, level, loudness)
                    }
                    i += block
                }
            }
            engine.prepare()
            if (!engine.startAndReturnError(null)) return SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_mic_not_usable))

            // Let exposure settle on the screen, then hold it so a flash isn't evened out.
            delay(1_500)
            if (device.lockForConfiguration(null)) {
                if (device.isExposureModeSupported(AVCaptureExposureModeLocked)) device.exposureMode = AVCaptureExposureModeLocked
                if (device.isWhiteBalanceModeSupported(AVCaptureWhiteBalanceModeLocked)) device.whiteBalanceMode = AVCaptureWhiteBalanceModeLocked
                device.unlockForConfiguration()
            }
            val exposure = (CMTimeGetSeconds(device.exposureDuration) * 1e9).toLong()
            if (exposure > 0) shared.locked { exposureNs = exposure }
            val started = kotlin.time.TimeSource.Monotonic.markNow()
            while (started.elapsedNow().inWholeMilliseconds < durationMs) {
                val (l, s) = shared.locked { lastLight to lastSound }
                live(l, (s * 40).coerceIn(0f, 1f))
                delay(100)
            }
            return shared.locked { SyncRecording(light.toList(), tone.toList()) }
        } catch (e: Exception) {
            return SyncRecording(emptyList(), emptyList(), e.said() ?: getString(Res.string.sync_meter_capture_failed))
        } finally {
            runCatching { engine.inputNode.removeTapOnBus(0u) }
            runCatching { engine.stop() }
            runCatching { session.stopRunning() }
            // Back to playing, as the rest of the app expects.
            runCatching { audio.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeDefault, 0u, null) }
        }
    }
}
