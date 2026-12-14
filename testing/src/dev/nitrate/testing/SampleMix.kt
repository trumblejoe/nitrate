package dev.nitrate.testing

import dev.nitrate.core.playback.MixPoint
import dev.nitrate.core.playback.MixReport
import kotlin.math.sin

/**
 * A film's mix shaped like the one Fuller dialogue was built from (loud action, conversations about
 * 8 dB under it and swinging about 13 dB, a few thin voices), for the Mix panel's screenshots.
 */
object SampleMix {
    val film: MixReport = MixReport(
        titleLufs = -12.8, dialogueLufs = -20.9, spreadDb = 12.9, othersLouder = 0.47,
        voiceDb = -27.5, bodyDb = -0.4, thinShare = 0.21, speechFromSubtitles = true, channels = 6,
        points = (0..328).map { i ->
            val t = i * 30_000L
            val swing = sin(i / 9.0) * 5 + sin(i / 2.7) * 2
            val quiet = i % 37 in 0..2
            MixPoint(
                t,
                dialogueLufs = if (quiet) null else -23.0 + swing,
                othersLufs = if (quiet) null else -24.0 + swing * 1.6 + sin(i / 1.3) * 3,
                bodyDb = if (quiet) null else sin(i / 5.0) * 3.5 + sin(i / 1.7) * 1.5,
            )
        },
    )
}
