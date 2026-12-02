@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package dev.nitrate.mobile.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import dev.nitrate.core.playback.DisplayReading
import dev.nitrate.core.playback.LightFrame
import dev.nitrate.core.playback.PhoneCapture
import dev.nitrate.core.playback.ToneBlocks
import dev.nitrate.core.playback.WatchKind
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.useContents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVAudioSessionCategoryRecord
import platform.AVFAudio.AVAudioSessionModeDefault
import platform.AVFAudio.AVAudioSessionModeMeasurement
import platform.AVFAudio.AVAudioTime
import platform.AVFAudio.inputLatency
import platform.AVFAudio.setActive
import platform.AVFoundation.AVCaptureConnection
import platform.AVFoundation.AVCaptureDevice
import platform.AVFoundation.AVCaptureDeviceFormat
import platform.AVFoundation.AVCaptureDeviceInput
import platform.AVFoundation.AVCaptureExposureModeContinuousAutoExposure
import platform.AVFoundation.AVCaptureExposureModeLocked
import platform.AVFoundation.AVCaptureFocusModeContinuousAutoFocus
import platform.AVFoundation.AVCaptureOutput
import platform.AVFoundation.AVCaptureSession
import platform.AVFoundation.AVCaptureSessionPreset1280x720
import platform.AVFoundation.AVCaptureSessionPreset1920x1080
import platform.AVFoundation.AVCaptureSessionPreset640x480
import platform.AVFoundation.AVCaptureVideoDataOutput
import platform.AVFoundation.AVCaptureVideoDataOutputSampleBufferDelegateProtocol
import platform.AVFoundation.AVCaptureWhiteBalanceModeContinuousAutoWhiteBalance
import platform.AVFoundation.AVCaptureWhiteBalanceModeLocked
import platform.AVFoundation.AVFrameRateRange
import platform.AVFoundation.exposureMode
import platform.AVFoundation.focusMode
import platform.AVFoundation.isExposureModeSupported
import platform.AVFoundation.isFocusModeSupported
import platform.AVFoundation.isWhiteBalanceModeSupported
import platform.AVFoundation.maxExposureTargetBias
import platform.AVFoundation.minExposureTargetBias
import platform.AVFoundation.setExposureMode
import platform.AVFoundation.setExposureTargetBias
import platform.AVFoundation.setFocusMode
import platform.AVFoundation.setWhiteBalanceMode
import platform.AVFoundation.whiteBalanceMode
import platform.CoreMedia.CMFormatDescriptionGetMediaSubType
import platform.CoreMedia.CMSampleBufferGetImageBuffer
import platform.CoreMedia.CMSampleBufferGetPresentationTimeStamp
import platform.CoreMedia.CMSampleBufferRef
import platform.CoreMedia.CMTimeGetSeconds
import platform.CoreMedia.CMTimeMake
import platform.CoreMedia.CMVideoFormatDescriptionGetDimensions
import platform.CoreVideo.CVPixelBufferGetBaseAddressOfPlane
import platform.CoreVideo.CVPixelBufferGetBytesPerRowOfPlane
import platform.CoreVideo.CVPixelBufferGetHeightOfPlane
import platform.CoreVideo.CVPixelBufferGetPixelFormatType
import platform.CoreVideo.CVPixelBufferGetWidthOfPlane
import platform.CoreVideo.CVPixelBufferLockBaseAddress
import platform.CoreVideo.CVPixelBufferRef
import platform.CoreVideo.CVPixelBufferUnlockBaseAddress
import platform.CoreVideo.kCVPixelBufferLock_ReadOnly
import platform.CoreVideo.kCVPixelFormatType_420YpCbCr8BiPlanarFullRange
import platform.CoreVideo.kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange
import platform.Foundation.NSLock
import platform.ImageIO.kCGImagePropertyOrientationDown
import platform.ImageIO.kCGImagePropertyOrientationLeft
import platform.ImageIO.kCGImagePropertyOrientationRight
import platform.ImageIO.kCGImagePropertyOrientationUp
import platform.Vision.VNImageRequestHandler
import platform.Vision.VNRecognizeTextRequest
import platform.Vision.VNRecognizedText
import platform.Vision.VNRecognizedTextObservation
import platform.Vision.VNRequestTextRecognitionLevelAccurate
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create
import kotlin.time.TimeSource

/** The iPhone's back camera, microphone and Vision's text recognition, where there's a camera (not the simulator). */
@Composable
actual fun rememberCheckWatcher(): CheckWatcher? = remember {
    if (backCamera() != null) IosCheckWatcher() else null
}

/** The 8-bit luma-and-colour pictures the grids are read from (plane 0 is the luma). */
private val EIGHT_BIT = setOf(kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange, kCVPixelFormatType_420YpCbCr8BiPlanarFullRange)

/** What the camera queue and the microphone's thread share with one watch, under one lock. */
private class WatchShared(val kind: WatchKind, val cols: Int, val rows: Int) {
    val lock = NSLock()
    val started = TimeSource.Monotonic.markNow()
    val frames = mutableListOf<LightFrame>()
    val stamps = mutableListOf<Long>()
    val display = DisplayReading(0)
    var tones: ToneBlocks? = null
    var firstFrameMs = -1L
    var holdAsked = false
    var heldFromNs = Long.MAX_VALUE
    var lastReadNs = Long.MIN_VALUE / 2

    inline fun <T> locked(block: WatchShared.() -> T): T {
        lock.lock()
        try { return block() } finally { lock.unlock() }
    }
}

/** Each camera picture: a brightness grid kept once the hold has applied, or (sound clips) read for text now and then. */
private class WatchReader(private val s: WatchShared) : NSObject(), AVCaptureVideoDataOutputSampleBufferDelegateProtocol {
    /** One request, used again for every read (on the camera's own queue, one at a time). */
    private val request: VNRecognizeTextRequest? = if (s.kind.readsText) VNRecognizeTextRequest().apply {
        recognitionLevel = VNRequestTextRecognitionLevelAccurate
        // Displays abbreviate ("DTS HD MSTR"): read as written, not corrected to words.
        usesLanguageCorrection = false
    } else null

    override fun captureOutput(output: AVCaptureOutput, didOutputSampleBuffer: CMSampleBufferRef?, fromConnection: AVCaptureConnection) {
        val buffer = didOutputSampleBuffer ?: return
        val atNs = (CMTimeGetSeconds(CMSampleBufferGetPresentationTimeStamp(buffer)) * 1e9).toLong()
        val image = CMSampleBufferGetImageBuffer(buffer) ?: return
        s.locked { if (firstFrameMs < 0) firstFrameMs = started.elapsedNow().inWholeMilliseconds }
        if (s.kind.readsText) {
            read(image, atNs)
            return
        }
        if (CVPixelBufferGetPixelFormatType(image) !in EIGHT_BIT) return
        CVPixelBufferLockBaseAddress(image, kCVPixelBufferLock_ReadOnly)
        try {
            val base = CVPixelBufferGetBaseAddressOfPlane(image, 0u)?.reinterpret<UByteVar>() ?: return
            val row = CVPixelBufferGetBytesPerRowOfPlane(image, 0u).toInt()
            val width = CVPixelBufferGetWidthOfPlane(image, 0u).toInt()
            val height = CVPixelBufferGetHeightOfPlane(image, 0u).toInt()
            // The fast camera's bigger pictures sampled more sparsely: it has a picture every few ms to read.
            val step = if (s.kind.fastCamera) maxOf(4, width / 160) else 4
            val frame = PhoneCapture.grid(atNs, width, height, s.cols, s.rows, step) { x, y -> base[y * row + x].toInt() }
            s.locked {
                if (holdAsked && heldFromNs == Long.MAX_VALUE) heldFromNs = atNs + PhoneCapture.HOLD_APPLIES_MS * 1_000_000
                if (atNs >= heldFromNs) {
                    frames += frame
                    stamps += atNs
                }
            }
        } finally {
            CVPixelBufferUnlockBaseAddress(image, kCVPixelBufferLock_ReadOnly)
        }
    }

    /** Reads the picture's text (on this queue, so pictures meanwhile are dropped), at most every [PhoneCapture.READ_EVERY_MS]. */
    private fun read(image: CVPixelBufferRef, atNs: Long) {
        val req = request ?: return
        val turn = s.locked {
            stamps += atNs
            if (atNs - lastReadNs < PhoneCapture.READ_EVERY_MS * 1_000_000) return
            lastReadNs = atNs
            display.nextTurn()
        }
        val orientation = when (turn) {
            90 -> kCGImagePropertyOrientationRight
            180 -> kCGImagePropertyOrientationDown
            270 -> kCGImagePropertyOrientationLeft
            else -> kCGImagePropertyOrientationUp
        }
        val handler = VNImageRequestHandler(cVPixelBuffer = image, orientation = orientation, options = emptyMap<Any?, Any?>())
        if (!handler.performRequests(listOf(req), null)) return
        val lines = req.results.orEmpty().mapNotNull { o ->
            ((o as? VNRecognizedTextObservation)?.topCandidates(1u)?.firstOrNull() as? VNRecognizedText)?.string
        }
        s.locked { display.add(turn, lines) }
    }
}

/**
 * AVFoundation and Vision: the back camera on a small picture (a 1080p one for reading the
 * receiver's display with `VNRecognizeTextRequest`, on the phone), each picture's luma as a
 * brightness grid; the exposure biased for the kind (`setExposureTargetBias`), then exposure and
 * white balance locked once settled; for film motion the fastest 8-bit format the camera has (120 or
 * 240 a second: `activeFormat` and `activeVideoMinFrameDuration`/`Max`); for sound clips the
 * microphone in measurement mode (Apple's processing off) in tone blocks, the session put back to
 * playback after. Nothing is kept or sent but the results.
 */
private class IosCheckWatcher : CheckWatcher {
    override suspend fun watch(kind: WatchKind, durationMs: Long, live: (String) -> Unit): WatchCapture {
        val (cols, rows) = PhoneCapture.gridFor(kind)
        val shared = WatchShared(kind, cols, rows)
        fun elapsed() = shared.started.elapsedNow().inWholeMilliseconds
        val device = backCamera()
        val session = AVCaptureSession()
        val engine = AVAudioEngine()
        val audio = AVAudioSession.sharedInstance()
        val reader = WatchReader(shared)
        var cameraError: String? = if (device == null) "No camera" else null
        try {
            // ---- Camera ----
            if (device != null) {
                val input = AVCaptureDeviceInput.deviceInputWithDevice(device, null)
                if (input == null) cameraError = "The camera couldn't be opened"
                else {
                    session.beginConfiguration()
                    if (!kind.fastCamera) {
                        val presets = if (kind.readsText) listOf(AVCaptureSessionPreset1920x1080, AVCaptureSessionPreset1280x720) else listOf(AVCaptureSessionPreset640x480)
                        presets.firstOrNull { session.canSetSessionPreset(it) }?.let { session.sessionPreset = it }
                    }
                    if (session.canAddInput(input)) session.addInput(input)
                    val output = AVCaptureVideoDataOutput()
                    // Film motion wants every picture; the rest only the latest.
                    output.alwaysDiscardsLateVideoFrames = !kind.fastCamera
                    output.setSampleBufferDelegate(reader, dispatch_queue_create("watch-camera", null))
                    if (session.canAddOutput(output)) session.addOutput(output) else cameraError = "The camera couldn't be used"
                    if (device.lockForConfiguration(null)) {
                        if (kind.fastCamera) fastest(device)?.let { (format, fps) ->
                            device.activeFormat = format
                            device.activeVideoMinFrameDuration = CMTimeMake(1, fps)
                            device.activeVideoMaxFrameDuration = CMTimeMake(1, fps)
                        }
                        // Metering again (the audio sync check leaves its exposure held), with the kind's bias.
                        unhold(device)
                        device.setExposureTargetBias(PhoneCapture.exposureBias(kind).coerceIn(device.minExposureTargetBias, device.maxExposureTargetBias), null)
                        if (kind.readsText && device.isFocusModeSupported(AVCaptureFocusModeContinuousAutoFocus)) device.focusMode = AVCaptureFocusModeContinuousAutoFocus
                        device.unlockForConfiguration()
                    }
                    session.commitConfiguration()
                    if (cameraError == null) withContext(Dispatchers.Default) { session.startRunning() }
                }
            }
            if (cameraError != null && !kind.listens) return WatchCapture(error = cameraError)

            // ---- Microphone (sound clips) ----
            if (kind.listens) {
                if (!audio.setCategory(AVAudioSessionCategoryRecord, AVAudioSessionModeMeasurement, 0u, null) || !audio.setActive(true, null)) {
                    return WatchCapture(error = "The microphone couldn't be used")
                }
                val latencyNs = (audio.inputLatency * 1e9).toLong()
                val mic = engine.inputNode
                val format = mic.outputFormatForBus(0u)
                val rate = format.sampleRate.toInt()
                if (rate <= 0) return WatchCapture(error = "The microphone couldn't be used")
                val blocks = ToneBlocks(rate)
                shared.locked { tones = blocks }
                mic.installTapOnBus(0u, 4096u, format) { buffer, time ->
                    if (buffer == null) return@installTapOnBus
                    val data = buffer.floatChannelData?.get(0) ?: return@installTapOnBus
                    val frames = buffer.frameLength.toInt()
                    val startNs = if (time != null && time.hostTimeValid) (AVAudioTime.secondsForHostTime(time.hostTime) * 1e9).toLong() - latencyNs else 0L
                    val samples = FloatArray(frames) { data[it] }
                    shared.locked { blocks.add(samples, frames, startNs) }
                }
                engine.prepare()
                if (!engine.startAndReturnError(null)) return WatchCapture(error = "The microphone couldn't be used")
            }

            // ---- The pictures: settled on the clip's first grey, then held (the sound clips' display reading isn't held) ----
            if (!kind.readsText && device != null) {
                while (shared.locked { firstFrameMs } < 0 && elapsed() < PhoneCapture.HOLD_BY_MS + 1_000) delay(20)
                val holdAt = PhoneCapture.holdAtMs(shared.locked { firstFrameMs }.takeIf { it >= 0 } ?: elapsed())
                while (elapsed() < holdAt) {
                    live(WatchWords.camera(held = false, fps = null))
                    delay(100)
                }
                if (device.lockForConfiguration(null)) {
                    if (device.isExposureModeSupported(AVCaptureExposureModeLocked)) device.exposureMode = AVCaptureExposureModeLocked
                    if (device.isWhiteBalanceModeSupported(AVCaptureWhiteBalanceModeLocked)) device.whiteBalanceMode = AVCaptureWhiteBalanceModeLocked
                    device.unlockForConfiguration()
                }
                shared.locked { holdAsked = true }
            }

            // ---- Watching ----
            while (elapsed() < durationMs) {
                live(
                    shared.locked {
                        if (kind.listens) WatchWords.sound(tones?.loudness ?: 0f, display.latest, display.reads)
                        else WatchWords.camera(held = heldFromNs != Long.MAX_VALUE, fps = PhoneCapture.measuredFps(stamps.takeLast(60)))
                    },
                )
                delay(250)
            }
            runCatching { engine.inputNode.removeTapOnBus(0u) }
            runCatching { session.stopRunning() }
            return shared.locked {
                WatchCapture(
                    frames = frames.toList(),
                    tones = tones?.tones.orEmpty(),
                    receiverText = display.line,
                    reads = display.reads,
                    cameraFps = PhoneCapture.measuredFps(stamps),
                )
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            return WatchCapture(error = e.message ?: "The camera or microphone couldn't be used")
        } finally {
            runCatching { engine.inputNode.removeTapOnBus(0u) }
            runCatching { engine.stop() }
            runCatching { session.stopRunning() }
            // The camera's own exposure again, and (sound clips) back to playing, as the rest of the app expects.
            if (device != null && device.lockForConfiguration(null)) {
                runCatching { unhold(device); device.setExposureTargetBias(0f, null) }
                device.unlockForConfiguration()
            }
            if (kind.listens) runCatching { audio.setCategory(AVAudioSessionCategoryPlayback, AVAudioSessionModeDefault, 0u, null) }
        }
    }

    /** Exposure and white balance followed again (the device locked for configuration). */
    private fun unhold(device: AVCaptureDevice) {
        if (device.isExposureModeSupported(AVCaptureExposureModeContinuousAutoExposure)) device.exposureMode = AVCaptureExposureModeContinuousAutoExposure
        if (device.isWhiteBalanceModeSupported(AVCaptureWhiteBalanceModeContinuousAutoWhiteBalance)) device.whiteBalanceMode = AVCaptureWhiteBalanceModeContinuousAutoWhiteBalance
    }

    /** The camera's fastest 8-bit format (up to 240 a second), the smallest picture of those, and its rate. */
    private fun fastest(device: AVCaptureDevice): Pair<AVCaptureDeviceFormat, Int>? {
        var best: AVCaptureDeviceFormat? = null
        var bestFps = 0
        var bestArea = Int.MAX_VALUE
        for (f in device.formats) {
            val format = f as? AVCaptureDeviceFormat ?: continue
            if (CMFormatDescriptionGetMediaSubType(format.formatDescription) !in EIGHT_BIT) continue
            val max = format.videoSupportedFrameRateRanges.mapNotNull { (it as? AVFrameRateRange)?.maxFrameRate }.maxOrNull() ?: continue
            val fps = minOf(max, 240.0).toInt()
            val area = CMVideoFormatDescriptionGetDimensions(format.formatDescription).useContents { width * height }
            if (fps > bestFps || (fps == bestFps && area < bestArea)) {
                best = format
                bestFps = fps
                bestArea = area
            }
        }
        return best?.let { it to bestFps }
    }
}
