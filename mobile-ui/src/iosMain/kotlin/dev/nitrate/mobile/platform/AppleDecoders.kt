package dev.nitrate.mobile.platform

/**
 * Which picture formats this iPhone or iPad decodes in hardware, asked of VideoToolbox
 * (`VTIsHardwareDecodeSupported`) rather than assumed: HEVC on every device Nitrate runs on, AV1
 * only on newer chips (A17 Pro, M3 and later), VP9 on some. Asked once; the answer doesn't change.
 */
object AppleDecoders {
    // Four-character codec types, as Core Media numbers them.
    private const val H264 = 0x61766331u // 'avc1'
    private const val HEVC = 0x68766331u // 'hvc1'
    private const val VP9 = 0x76703039u // 'vp09'
    private const val AV1 = 0x61763031u // 'av01'

    private fun hardware(type: UInt): Boolean = runCatching { platform.VideoToolbox.VTIsHardwareDecodeSupported(type) }.getOrDefault(false)

    /** Formats (Jellyfin's names) the chip decodes in hardware. */
    val hardware: Set<String> by lazy {
        buildSet {
            if (hardware(H264)) add("h264")
            if (hardware(HEVC)) add("hevc")
            if (hardware(VP9)) add("vp9")
            if (hardware(AV1)) add("av1")
        }
    }
}
