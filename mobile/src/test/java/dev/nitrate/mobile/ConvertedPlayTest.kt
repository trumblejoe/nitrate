package dev.nitrate.mobile

import org.junit.Test

class ConvertedPlayTest {
    /** Media3 looks for this by name when the server converts a video; the app crashed on every such play without it. */
    @Test fun thePlayerForWhatTheServerConvertsIsInTheApp() {
        Class.forName("androidx.media3.exoplayer.hls.HlsMediaSource\$Factory")
    }
}
