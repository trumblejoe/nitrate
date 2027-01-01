package dev.raven.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ConversionSizeTest {
    private val url = "http://s/videos/1/master.m3u8?VideoCodec=hevc,h264&MaxWidth=3840&MaxHeight=2160&VideoBitrate=60000000&TranscodeReasons=VideoRangeTypeNotSupported"
    private fun param(u: String, name: String) = Regex("[?&]$name=([^&]*)").find(u)?.groupValues?.get(1)

    @Test fun a4kConversionForA1080pScreenIsMade1080p() {
        val out = ConversionSize.fit(url, 3840, 2160, 70_000_000, ConversionSize.box(1920, 1080, ConvertSize.SCREEN), reencoded = true)
        assertEquals("1920", param(out, "MaxWidth"))
        assertEquals("1080", param(out, "MaxHeight"))
        // A quarter of the pixels, with room for quick encoders: 60 × 0.25 × 1.5.
        assertEquals("22500000", param(out, "VideoBitrate"))
    }

    @Test fun onA4kScreenItStaysUnlessASmallerSizeIsChosen() {
        assertEquals(url, ConversionSize.fit(url, 3840, 2160, null, ConversionSize.box(3840, 2160, ConvertSize.SCREEN), reencoded = true))
        val out = ConversionSize.fit(url, 3840, 2160, null, ConversionSize.box(3840, 2160, ConvertSize.HD), reencoded = true)
        assertEquals("1280", param(out, "MaxWidth"))
        assertEquals("720", param(out, "MaxHeight"))
    }

    @Test fun aPicturePlayedAsItIsOrOnlyRepackagedIsNeverSized() {
        // A size limit on a copied picture would make the server re-encode it.
        assertEquals(url, ConversionSize.fit(url, 3840, 2160, null, 1920 to 1080, reencoded = false))
        assertTrue(!ConversionSize.reencoded(listOf("AudioCodecNotSupported", "ContainerNotSupported"), forced = false, subtitlesBurnedIn = false))
        assertTrue(ConversionSize.reencoded(listOf("AudioCodecNotSupported"), forced = false, subtitlesBurnedIn = true))
        assertTrue(ConversionSize.reencoded(listOf("VideoRangeTypeNotSupported"), forced = false, subtitlesBurnedIn = false))
    }

    /** Direct play turned off so that only the sound is converted: the picture is copied, and must be neither sized nor limited. */
    @Test fun convertingOnlyTheSoundNeverTouchesThePicture() {
        assertTrue(!ConversionSize.reencoded(listOf("AudioCodecNotSupported", "DirectPlayError"), forced = false, subtitlesBurnedIn = false))
        assertTrue(ConversionSize.reencoded(listOf("DirectPlayError"), forced = false, subtitlesBurnedIn = false))
        // A picture of unknown rate isn't copied while there's a limit: left out where the file is within it.
        assertEquals(null, param(ConversionSize.keepPicture(url, null, 20_000_000, 60_000_000, reencoded = false), "VideoBitrate"))
        assertEquals("hevc,h264", param(ConversionSize.keepPicture(url, null, 20_000_000, 60_000_000, reencoded = false), "VideoCodec"))
        assertEquals(url, ConversionSize.keepPicture(url, 15_000_000, 20_000_000, 60_000_000, reencoded = false))
        assertEquals(url, ConversionSize.keepPicture(url, null, 80_000_000, 60_000_000, reencoded = false))
        assertEquals(url, ConversionSize.keepPicture(url, null, null, 60_000_000, reencoded = false))
        assertEquals(url, ConversionSize.keepPicture(url, null, 20_000_000, 60_000_000, reencoded = true))
    }

    /** Jellyfin 12.4 offers Dolby Vision over HDR10 as it is beside the conversion, though no HDR was asked for. */
    @Test fun hdrForAScreenWithoutItIsNeverCopied() {
        val sdr = "$url&h264-rangetype=SDR,DOVIWithSDR&hevc-rangetype=SDR,DOVIWithSDR"
        assertEquals("false", param(ConversionSize.neverCopied(sdr, "DOVIWithHDR10", reencoded = true), "AllowVideoStreamCopy"))
        assertEquals("false", param(ConversionSize.neverCopied(sdr.replace(",", "%2C"), "DOVIWithHDR10", reencoded = true), "AllowVideoStreamCopy"))
        // Told already: once, not twice.
        val told = ConversionSize.neverCopied("$sdr&AllowVideoStreamCopy=true", "DOVIWithHDR10", reencoded = true)
        assertEquals("$sdr&AllowVideoStreamCopy=false", told)
        // Only the sound converted, a picture in SDR, or nothing said about ranges: as it was.
        assertEquals(sdr, ConversionSize.neverCopied(sdr, "DOVIWithHDR10", reencoded = false))
        assertEquals(sdr, ConversionSize.neverCopied(sdr, "SDR", reencoded = true))
        assertEquals(url, ConversionSize.neverCopied(url, "DOVIWithHDR10", reencoded = true))
        // An HDR10 screen: the server takes only the Dolby Vision out and copies the HDR10.
        val hdr10 = "$url&hevc-rangetype=SDR,HDR10,DOVIWithHDR10"
        assertEquals(hdr10, ConversionSize.neverCopied(hdr10, "DOVIWithEL", reencoded = true))
    }

    @Test fun phonesAreHeldLandscapeAndMissingParamsAreAdded() {
        assertEquals(2400 to 1080, ConversionSize.box(1080, 2400, ConvertSize.SCREEN))
        val bare = "http://s/videos/1/master.m3u8?VideoCodec=h264"
        val out = ConversionSize.fit(bare, 3840, 1600, 40_000_000, 2400 to 1080, reencoded = true)
        assertEquals("2400", param(out, "MaxWidth"))
        assertEquals("1080", param(out, "MaxHeight"))
        // A small picture's rate never drops below the floor.
        val small = ConversionSize.fit(bare, 1920, 1080, 5_000_000, 1280 to 720, reencoded = true)
        assertEquals("4000000", param(small, "VideoBitrate"))
        assertEquals(null, param(ConversionSize.fit(bare, 1920, 1080, 3_000_000, 1280 to 720, reencoded = true), "VideoBitrate"))
    }

    @Test fun theServersOwnSmallerLimitIsKept() {
        val capped = "http://s/v?VideoCodec=h264&MaxWidth=1280&MaxHeight=720"
        assertEquals(capped, ConversionSize.fit(capped, 1280, 720, null, 1920 to 1080, reencoded = true))
    }

    @Test fun aSizeChosenInThePlayerKeepsItsOwnRate() {
        val asked = "http://s/videos/1/master.m3u8?VideoBitrate=8000000"
        val out = ConversionSize.fit(asked, 3840, 2160, 70_000_000, ConversionSize.box(3840, 2160, ConvertSize.SCREEN, maxHeight = 1080), reencoded = true, keepRate = true)
        assertEquals("1920", param(out, "MaxWidth"))
        assertEquals("1080", param(out, "MaxHeight"))
        assertEquals("8000000", param(out, "VideoBitrate"))
        // The smaller of the two: a setting for 720p conversions still holds.
        assertEquals(1280 to 720, ConversionSize.box(3840, 2160, ConvertSize.HD, maxHeight = 1080))
    }
}
