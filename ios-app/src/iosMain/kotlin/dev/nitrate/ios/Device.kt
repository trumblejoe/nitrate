package dev.nitrate.ios

import dev.nitrate.core.jellyfin.ClientIdentity
import dev.nitrate.core.playback.AudioCodecCaps
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.PlayerEngine
import dev.nitrate.core.playback.VideoCodecCaps
import kotlinx.cinterop.useContents
import platform.Foundation.NSBundle
import platform.Foundation.NSUUID
import platform.UIKit.UIDevice
import platform.UIKit.UIScreen

/** Who this device is to the server: a lasting id, its name and Nitrate's version. */
internal fun iosIdentity(): ClientIdentity {
    val defaults = platform.Foundation.NSUserDefaults.standardUserDefaults
    val id = defaults.stringForKey(DEVICE_ID)
        ?: (UIDevice.currentDevice.identifierForVendor?.UUIDString ?: NSUUID().UUIDString).also { defaults.setObject(it, forKey = DEVICE_ID) }
    val version = NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: "0"
    return ClientIdentity(clientName = dev.nitrate.core.remote.RemotePrompt.PHONE_CLIENT, version = version, deviceId = id, deviceName = UIDevice.currentDevice.name)
}

private const val DEVICE_ID = "device_id"

/**
 * What Apple's player (AVPlayer) plays on this device: H.264, HEVC (10-bit) and, on chips that
 * decode it in hardware, AV1, as VideoToolbox says ([dev.nitrate.mobile.platform.AppleDecoders]),
 * up to 4K; iOS shows HDR10, HLG and Dolby Vision (profiles 5 and 8) itself, tone-mapping them on
 * screens without HDR. Without a hardware answer at all, H.264 and HEVC are assumed (every device
 * Nitrate runs on has them).
 */
internal fun appleCapabilities(): DeviceCapabilities {
    val (width, height) = UIScreen.mainScreen.nativeBounds.useContents { size.width.toInt() to size.height.toInt() }
    fun video(codec: String, tenBit: Boolean) = VideoCodecCaps(
        codec = codec,
        mime = DeviceCapabilities.VIDEO_CODECS.getValue(codec),
        decoderName = "Apple (hardware)",
        hardware = true,
        maxWidth = 3840,
        maxHeight = 2160,
        tenBit = tenBit,
    )
    fun audio(codec: String) = AudioCodecCaps(codec, decoder = "Apple", passthrough = false)
    val device = UIDevice.currentDevice
    return DeviceCapabilities(
        video = run {
            val chip = dev.nitrate.mobile.platform.AppleDecoders.hardware.ifEmpty { setOf("h264", "hevc") }
            // AV1 in MP4 plays in Apple's player where the chip decodes it; VP9 doesn't (WebM), so it's left to mpv.
            listOf("h264" to false, "hevc" to true, "av1" to true).filter { (c, _) -> c in chip || c == "h264" }.associate { (c, ten) -> c to video(c, tenBit = ten) }
        },
        audio = listOf("aac", "mp3", "ac3", "eac3", "alac", "flac").associateWith(::audio),
        hdr = setOf("HDR10", "HDR10Plus", "HLG", "DOVI"),
        displayWidth = maxOf(width, height),
        displayHeight = minOf(width, height),
        model = "${device.model} (${device.systemName} ${device.systemVersion})",
        dolbyVisionProfiles = setOf(5, 8),
        engine = PlayerEngine.APPLE,
    )
}
