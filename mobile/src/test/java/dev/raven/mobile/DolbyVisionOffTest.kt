package dev.raven.mobile

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import dev.raven.android.playback.ToneMappingVideoRenderer
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Dolby Vision off in Formats: the plain decoder for the picture underneath, where there is one. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [35], application = android.app.Application::class)
class DolbyVisionOffTest {
    private val selector = MediaCodecSelector { mime, _, _ ->
        listOf(MediaCodecInfo.newInstance("dec $mime", mime, mime, null, true, false, true, false, false))
    }

    private fun decoders(codecs: String, allowed: Boolean, mime: String = MimeTypes.VIDEO_DOLBY_VISION) =
        ToneMappingVideoRenderer.baseLayerDecoders(
            selector, Format.Builder().setSampleMimeType(mime).setCodecs(codecs).build(), false, { allowed },
        ).map { it.codecMimeType }

    @Test fun `profile 8 opens as plain HEVC only where Dolby Vision is off`() {
        assertEquals(listOf(MimeTypes.VIDEO_H265), decoders("dvhe.08.10", allowed = false))
        assertEquals(emptyList<String>(), decoders("dvhe.08.10", allowed = true))
    }

    @Test fun `profile 5 has nothing underneath, and other video is left alone`() {
        assertEquals(emptyList<String>(), decoders("dvhe.05.06", allowed = false))
        assertEquals(emptyList<String>(), decoders("hvc1.2.4.L153", allowed = false, mime = MimeTypes.VIDEO_H265))
    }
}
