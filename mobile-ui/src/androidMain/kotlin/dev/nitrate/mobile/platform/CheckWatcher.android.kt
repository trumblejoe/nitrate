package dev.nitrate.mobile.platform

import dev.nitrate.android.words.said
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import dev.nitrate.core.playback.LightFrame
import dev.nitrate.core.playback.PhoneCapture
import dev.nitrate.core.playback.ToneBlocks
import dev.nitrate.core.playback.WatchKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.check_watcher_camera_not_allowed
import dev.nitrate.mobile.ui.res.check_watcher_camera_not_opened
import dev.nitrate.mobile.ui.res.check_watcher_camera_unusable
import dev.nitrate.mobile.ui.res.check_watcher_mic_not_allowed
import dev.nitrate.mobile.ui.res.check_watcher_mic_unusable
import dev.nitrate.mobile.ui.res.check_watcher_no_camera
import org.jetbrains.compose.resources.getString

@Composable
actual fun rememberCheckWatcher(): CheckWatcher? {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val pm = context.packageManager
        if (pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) && pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) AndroidCheckWatcher(context) else null
    }
}

/** What the camera and microphone threads share with one watch. */
private class Watching(val kind: WatchKind, rate: Int) {
    val frames: MutableList<LightFrame> = Collections.synchronizedList(mutableListOf())
    val stamps: MutableList<Long> = Collections.synchronizedList(mutableListOf())
    val tones = ToneBlocks(rate)

    /** Ms after the start the camera's first picture came, or −1. */
    @Volatile var firstFrameMs = -1L

    /** The hold was asked for; pictures from [heldFromNs] (the camera's clock) on are kept. */
    @Volatile var holdAsked = false
    @Volatile var heldFromNs = Long.MAX_VALUE
    @Volatile var listening = true
}

/**
 * Camera2 and AudioRecord: for the picture clips the back camera at the rate and size each kind
 * needs, every picture's luma plane as a brightness grid, exposure and white balance held once
 * settled with the kind's bias (`CONTROL_AE_EXPOSURE_COMPENSATION`); the fastest frame rate the
 * camera offers in a normal session for film motion (no high-speed session: many phones stop at 60,
 * and the answer then says the phone can't tell); for sound clips only the microphone (the camera
 * stays off), unprocessed at 48 kHz in tone blocks. Nothing is kept or sent but the results.
 */
private class AndroidCheckWatcher(private val context: Context) : CheckWatcher {
    @SuppressLint("MissingPermission")
    override suspend fun watch(kind: WatchKind, durationMs: Long, live: (WatchReading) -> Unit): WatchCapture = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()
        fun elapsed() = SystemClock.elapsedRealtime() - startMs
        val (cols, rows) = PhoneCapture.gridFor(kind)
        val rate = 48_000
        val cameraThread = HandlerThread("watch-camera").apply { start() }
        val handler = Handler(cameraThread.looper)
        var device: CameraDevice? = null
        var session: CameraCaptureSession? = null
        var reader: ImageReader? = null
        var audio: AudioRecord? = null
        var audioThread: Thread? = null
        var w: Watching? = null
        try {
            // Sound clips only listen: the camera stays off.
            val manager = if (kind.listens) null else context.getSystemService(CameraManager::class.java)
            val id = manager?.cameraIdList?.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
                ?: manager?.cameraIdList?.firstOrNull()
            val camera = if (manager != null && id != null) Triple(manager, id, manager.getCameraCharacteristics(id)) else null
            val watching = Watching(kind, rate)
            w = watching
            var cameraError: String? = if (camera == null && !kind.listens) getString(Res.string.check_watcher_no_camera) else null

            // ---- Microphone (sound clips) ----
            if (kind.listens) {
                val rec = openMicrophone(rate) ?: return@withContext WatchCapture(error = getString(Res.string.check_watcher_mic_unusable))
                audio = rec
                rec.startRecording()
                audioThread = Thread {
                    val shorts = ShortArray(rate / 50)
                    val floats = FloatArray(shorts.size)
                    while (watching.listening) {
                        val got = rec.read(shorts, 0, shorts.size)
                        if (got < 0) { Thread.sleep(10); continue }
                        if (got == 0) continue
                        for (i in 0 until got) floats[i] = shorts[i] / 32768f
                        watching.tones.add(floats, got, SystemClock.elapsedRealtimeNanos() - got * 1_000_000_000L / rate)
                    }
                }.apply { name = "watch-microphone"; start() }
            }

            // ---- Camera ----
            if (camera != null) {
                val (manager, cameraId, chars) = camera
                val ranges = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().toList()
                // Film motion: the fastest the camera goes in a normal session (a steady range first at that speed).
                // The rest: up to 30 a second, letting the exposure run long in a dark room.
                val fps = if (kind.fastCamera) ranges.maxWithOrNull(compareBy<Range<Int>>({ it.upper }, { it.lower }))
                else ranges.filter { it.upper <= 30 }.maxWithOrNull(compareBy<Range<Int>>({ it.upper }, { -it.lower })) ?: ranges.minByOrNull { it.upper }
                val rangeUsed = fps ?: Range(30, 30)
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val sizes = map?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().toList()
                val size = sizes.filter { s ->
                    s.width >= 320 && (runCatching { map?.getOutputMinFrameDuration(ImageFormat.YUV_420_888, s) }.getOrNull() ?: 0L) <= 1_000_000_000L / rangeUsed.upper
                }.minByOrNull { it.width * it.height } ?: sizes.minByOrNull { abs(it.width - 640) } ?: Size(640, 480)
                val images = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, if (kind.fastCamera) 8 else 3)
                reader = images
                images.setOnImageAvailableListener({ r ->
                    // Film motion needs every picture; the rest only the latest.
                    while (true) {
                        val image = (if (kind.fastCamera) runCatching { r.acquireNextImage() } else runCatching { r.acquireLatestImage() }).getOrNull() ?: break
                        try {
                            if (watching.firstFrameMs < 0) watching.firstFrameMs = elapsed()
                            take(watching, image, cols, rows)
                        } catch (_: Exception) {
                        } finally {
                            image.close()
                        }
                        if (!kind.fastCamera) break
                    }
                }, handler)
                val opened: CameraDevice? = suspendCancellableCoroutine { cont ->
                    try {
                        manager.openCamera(cameraId, object : CameraDevice.StateCallback() {
                            override fun onOpened(d: CameraDevice) { if (cont.isActive) cont.resume(d) else d.close() }
                            override fun onDisconnected(d: CameraDevice) { d.close(); if (cont.isActive) cont.resume(null) }
                            override fun onError(d: CameraDevice, error: Int) { d.close(); if (cont.isActive) cont.resume(null) }
                        }, handler)
                    } catch (e: SecurityException) {
                        throw e
                    } catch (_: Exception) {
                        if (cont.isActive) cont.resume(null)
                    }
                }
                device = opened
                if (opened == null) cameraError = getString(Res.string.check_watcher_camera_not_opened)
                else {
                    val surface = images.surface
                    @Suppress("DEPRECATION")
                    val s: CameraCaptureSession? = suspendCancellableCoroutine { cont ->
                        opened.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) { if (cont.isActive) cont.resume(s) }
                            override fun onConfigureFailed(s: CameraCaptureSession) { if (cont.isActive) cont.resume(null) }
                        }, handler)
                    }
                    session = s
                    if (s == null) cameraError = getString(Res.string.check_watcher_camera_unusable)
                    else {
                        val compRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)
                        val compStep = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat()
                        val comp = if (compRange != null && compStep != null && compStep > 0f) {
                            (PhoneCapture.exposureBias(kind) / compStep).roundToInt().coerceIn(compRange.lower, compRange.upper)
                        } else 0
                        fun request(hold: Boolean) = opened.createCaptureRequest(if (kind.fastCamera) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, rangeUsed)
                            set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, comp)
                            set(CaptureRequest.CONTROL_AE_LOCK, hold)
                            set(CaptureRequest.CONTROL_AWB_LOCK, hold)
                        }.build()
                        runCatching { s.setRepeatingRequest(request(hold = false), null, handler) }
                        // Settled on the clip's first grey, then held.
                        while (watching.firstFrameMs < 0 && elapsed() < PhoneCapture.HOLD_BY_MS + 1_000) delay(20)
                        val holdAt = PhoneCapture.holdAtMs(watching.firstFrameMs.takeIf { it >= 0 } ?: elapsed())
                        while (elapsed() < holdAt) {
                            withContext(Dispatchers.Main) { live(WatchWords.camera(held = false, fps = null)) }
                            delay(100)
                        }
                        runCatching { s.setRepeatingRequest(request(hold = true), null, handler) }
                        watching.holdAsked = true
                    }
                }
            }
            if (cameraError != null && !kind.listens) return@withContext WatchCapture(error = cameraError)

            // ---- Watching ----
            while (elapsed() < durationMs) {
                val words = if (kind.listens) WatchWords.sound(watching.tones.loudness) else {
                    val recent = synchronized(watching.stamps) { watching.stamps.takeLast(60) }
                    WatchWords.camera(held = watching.heldFromNs != Long.MAX_VALUE, fps = PhoneCapture.measuredFps(recent))
                }
                withContext(Dispatchers.Main) { live(words) }
                delay(250)
            }
            watching.listening = false
            audioThread?.join(1_000)
            runCatching { session?.stopRepeating() }
            val frames = synchronized(watching.frames) { watching.frames.toList() }
            val stamps = synchronized(watching.stamps) { watching.stamps.toList() }
            WatchCapture(
                frames = frames,
                tones = if (kind.listens) watching.tones.tones else emptyMap(),
                cameraFps = PhoneCapture.measuredFps(stamps),
            )
        } catch (e: SecurityException) {
            WatchCapture(error = if (kind.listens) getString(Res.string.check_watcher_mic_not_allowed) else getString(Res.string.check_watcher_camera_not_allowed))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            WatchCapture(error = e.said() ?: e::class.simpleName)
        } finally {
            w?.listening = false
            // Stopped first (a blocked read returns), its thread let go of it, then released: a watch
            // cancelled mid-clip (Stop, the next clip) never releases the microphone under a read.
            runCatching { audio?.stop() }
            runCatching { audioThread?.join(1_000) }
            runCatching { audio?.release() }
            runCatching { session?.close() }
            runCatching { device?.close() }
            runCatching { reader?.close() }
            cameraThread.quitSafely()
        }
    }

    /** One picture as a brightness grid, kept once the hold has applied. */
    private fun take(w: Watching, image: Image, cols: Int, rows: Int) {
        val ts = image.timestamp
        if (w.holdAsked && w.heldFromNs == Long.MAX_VALUE) w.heldFromNs = ts + PhoneCapture.HOLD_APPLIES_MS * 1_000_000
        val plane = image.planes[0]
        val buf = plane.buffer
        val rowStride = plane.rowStride
        val px = plane.pixelStride
        val frame = PhoneCapture.grid(ts, image.width, image.height, cols, rows) { x, y -> buf.get(y * rowStride + x * px).toInt() and 0xFF }
        if (ts >= w.heldFromNs) {
            w.frames += frame
            w.stamps += ts
        }
    }

    /** The microphone unprocessed where it can be (no noise suppression to swallow a steady tone), else for speech recognition, else plain. */
    @SuppressLint("MissingPermission")
    private fun openMicrophone(rate: Int): AudioRecord? {
        val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val size = maxOf(min, rate / 5 * 2)
        val sources = buildList {
            if (android.os.Build.VERSION.SDK_INT >= 24) add(MediaRecorder.AudioSource.UNPROCESSED)
            add(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            add(MediaRecorder.AudioSource.MIC)
        }
        for (source in sources) {
            val r = runCatching { AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size) }.getOrNull() ?: continue
            if (r.state == AudioRecord.STATE_INITIALIZED) return r
            r.release()
        }
        return null
    }
}
