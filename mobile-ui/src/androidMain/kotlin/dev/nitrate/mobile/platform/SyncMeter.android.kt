package dev.nitrate.mobile.platform

import dev.nitrate.android.words.said
import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import dev.nitrate.core.playback.AvSync
import dev.nitrate.core.playback.LightSample
import dev.nitrate.core.playback.ToneSample
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.sync_meter_camera_failed
import dev.nitrate.mobile.ui.res.sync_meter_microphone_failed
import dev.nitrate.mobile.ui.res.sync_meter_no_camera
import dev.nitrate.mobile.ui.res.sync_meter_not_allowed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Collections
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt
import org.jetbrains.compose.resources.getString

@Composable
actual fun rememberSyncMeter(): SyncMeter? {
    val context = LocalContext.current.applicationContext
    return remember(context) {
        val camera = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val mic = context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
        if (camera && mic) AndroidSyncMeter(context) else null
    }
}

@Composable
actual fun rememberCameraAndMicPermission(onGranted: () -> Unit, onRefused: (askAgain: Boolean) -> Unit): (proceed: () -> Unit) -> Unit {
    val context = LocalContext.current
    val granted by rememberUpdatedState(onGranted)
    val refused by rememberUpdatedState(onRefused)
    val wanted = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val no = wanted.filter { r[it] != true }
        if (no.isEmpty()) granted()
        else {
            // Android asks again only while it would show a reason; after "Don't allow" twice, only Settings can.
            val activity = context.findActivity()
            refused(activity == null || no.all { androidx.core.app.ActivityCompat.shouldShowRequestPermissionRationale(activity, it) })
        }
    }
    return { proceed ->
        if (wanted.all { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED }) proceed() else launcher.launch(wanted)
    }
}

@Composable
actual fun rememberOpenAppSettings(): (() -> Unit)? {
    val context = LocalContext.current
    return remember(context) {
        {
            val intent = android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
            Unit
        }
    }
}

/** What the camera and microphone threads share with the recording. */
private class Live {
    @Volatile var light = 0f
    @Volatile var sound = 0f
    @Volatile var exposureNs = 33_000_000L
    @Volatile var listening = true
}

/**
 * Camera2 and AudioRecord on one clock (the boot clock, `SystemClock.elapsedRealtimeNanos`): the back
 * camera at its fastest steady frame rate on a small YUV image, each frame's mean brightness with
 * its sensor timestamp (start of exposure) and exposure time, exposure locked once settled so a flash
 * isn't evened out; the microphone unprocessed at 48 kHz, the beep's pitch measured (Goertzel) every
 * 2.5 ms, each block placed by the recorder's own timestamps so its delay is taken out.
 */
private class AndroidSyncMeter(private val context: Context) : SyncMeter {
    override val identity: String = "android:${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"

    @SuppressLint("MissingPermission")
    override suspend fun record(durationMs: Long, live: (light: Float, sound: Float) -> Unit): SyncRecording = withContext(Dispatchers.Default) {
        val light = Collections.synchronizedList(mutableListOf<LightSample>())
        val tone = Collections.synchronizedList(mutableListOf<ToneSample>())
        val now = Live()
        val cameraThread = HandlerThread("sync-camera").apply { start() }
        val handler = Handler(cameraThread.looper)
        var device: CameraDevice? = null
        var reader: ImageReader? = null
        var audio: AudioRecord? = null
        try {
            // ---- Camera ----
            val manager = context.getSystemService(CameraManager::class.java)
            val id = manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
                ?: manager.cameraIdList.firstOrNull() ?: return@withContext SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_no_camera))
            val chars = manager.getCameraCharacteristics(id)
            // Sensor time on the boot clock, or (unknown source) the uptime clock: moved onto the boot clock.
            val realtime = chars.get(CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE) == CameraCharacteristics.SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME
            val toBoot = if (realtime) 0L else SystemClock.elapsedRealtimeNanos() - System.nanoTime()
            val fps = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty()
                .filter { it.lower == it.upper && it.upper <= 60 }.maxByOrNull { it.upper }
                ?: chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES).orEmpty().maxByOrNull { it.upper }
                ?: Range(30, 30)
            val size = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)?.getOutputSizes(ImageFormat.YUV_420_888).orEmpty()
                .filter { it.width >= 320 }.minByOrNull { it.width * it.height } ?: android.util.Size(640, 480)
            now.exposureNs = 1_000_000_000L / fps.upper
            reader = ImageReader.newInstance(size.width, size.height, ImageFormat.YUV_420_888, 4).apply {
                setOnImageAvailableListener({ r ->
                    val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                    try {
                        val plane = image.planes[0]
                        val buf = plane.buffer
                        var sum = 0L
                        var n = 0
                        val step = 4
                        var y = 0
                        while (y < image.height) {
                            var x = 0
                            val row = y * plane.rowStride
                            while (x < image.width) { sum += buf.get(row + x * plane.pixelStride).toInt() and 0xFF; n++; x += step }
                            y += step
                        }
                        val luma = if (n == 0) 0f else sum.toFloat() / n
                        now.light = luma
                        light += LightSample(image.timestamp + toBoot, now.exposureNs, luma)
                    } finally {
                        image.close()
                    }
                }, handler)
            }
            device = suspendCancellableCoroutine { cont ->
                manager.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(d: CameraDevice) { if (cont.isActive) cont.resume(d) else d.close() }
                    override fun onDisconnected(d: CameraDevice) { d.close(); if (cont.isActive) cont.resume(null) }
                    override fun onError(d: CameraDevice, error: Int) { d.close(); if (cont.isActive) cont.resume(null) }
                }, handler)
            } ?: return@withContext SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_camera_failed))
            val surface = reader.surface
            @Suppress("DEPRECATION")
            val session: CameraCaptureSession = suspendCancellableCoroutine { cont ->
                device.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) { cont.resume(s) }
                    override fun onConfigureFailed(s: CameraCaptureSession) { cont.resume(s) }
                }, handler)
            }
            val callback = object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
                    result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { now.exposureNs = it }
                }
            }
            fun request(lock: Boolean) = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(surface)
                set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, fps)
                set(CaptureRequest.CONTROL_AE_LOCK, lock)
                set(CaptureRequest.CONTROL_AWB_LOCK, lock)
            }.build()
            runCatching { session.setRepeatingRequest(request(lock = false), callback, handler) }

            // ---- Microphone ----
            val rate = 48_000
            val block = rate / 400 // 2.5 ms
            val minBuffer = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val source = if (android.os.Build.VERSION.SDK_INT >= 24) MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.MIC
            audio = runCatching { AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, rate / 5 * 2)) }
                .getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED }
                ?: runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, rate / 5 * 2)) }.getOrNull()
            val rec = audio?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return@withContext SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_microphone_failed))
            rec.startRecording()
            val coeff = 2 * cos(2 * PI * AvSync.TONE_HZ / rate)
            val audioThread = Thread {
                val samples = ShortArray(block)
                val stamp = AudioTimestamp()
                var frames = 0L
                while (now.listening) {
                    val got = rec.read(samples, 0, block)
                    if (got <= 0) continue
                    // Goertzel: the level at the beep's pitch over this block.
                    // And the block's overall loudness (RMS), to tell silence from sound without the beeps.
                    var s1 = 0.0
                    var s2 = 0.0
                    var power = 0.0
                    for (i in 0 until got) { val x = samples[i] / 32768.0; power += x * x; val s0 = x + coeff * s1 - s2; s2 = s1; s1 = s0 }
                    val level = (sqrt((s1 * s1 + s2 * s2 - coeff * s1 * s2).coerceAtLeast(0.0)) / got).toFloat()
                    val loudness = sqrt(power / got).toFloat()
                    // When the block's first frame reached the microphone, by the recorder's own clock.
                    val at = if (android.os.Build.VERSION.SDK_INT >= 24 && rec.getTimestamp(stamp, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS) {
                        stamp.nanoTime + (frames - stamp.framePosition) * 1_000_000_000L / rate
                    } else {
                        SystemClock.elapsedRealtimeNanos() - got * 1_000_000_000L / rate
                    }
                    frames += got
                    now.sound = level
                    tone += ToneSample(at, level, loudness)
                }
            }.apply { name = "sync-microphone"; start() }

            // Let exposure settle on the screen, then hold it so a flash isn't evened out.
            delay(1_500)
            runCatching { session.setRepeatingRequest(request(lock = true), callback, handler) }
            val end = SystemClock.elapsedRealtime() + durationMs
            while (SystemClock.elapsedRealtime() < end) {
                withContext(Dispatchers.Main) { live(now.light, (now.sound * 40).coerceIn(0f, 1f)) }
                delay(100)
            }
            now.listening = false
            audioThread.join(1_000)
            runCatching { session.stopRepeating(); session.close() }
            SyncRecording(light.toList(), tone.toList())
        } catch (e: SecurityException) {
            SyncRecording(emptyList(), emptyList(), getString(Res.string.sync_meter_not_allowed))
        } catch (e: Exception) {
            SyncRecording(emptyList(), emptyList(), e.said() ?: e::class.simpleName)
        } finally {
            now.listening = false
            runCatching { audio?.stop(); audio?.release() }
            runCatching { device?.close() }
            runCatching { reader?.close() }
            cameraThread.quitSafely()
        }
    }
}

@Composable
actual fun KeepScreenOn(on: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.DisposableEffect(view, on) {
        view.keepScreenOn = on
        onDispose { view.keepScreenOn = false }
    }
}
