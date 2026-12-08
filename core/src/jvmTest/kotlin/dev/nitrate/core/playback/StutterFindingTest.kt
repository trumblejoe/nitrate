package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.jellyfin.JellyfinDeviceProfile
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.PlayMethod
import dev.nitrate.core.model.PlaybackPlan
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A picture that keeps stuttering, tied to the file's level and reference frames. */
class StutterFindingTest {
    private val rated41 = caps(video = listOf(video("h264", 1080).copy(maxLevel = 41), video("hevc").copy(maxLevel = 153)))

    private fun anime(level: Int, refs: Int) = MediaStream(0, StreamKind.VIDEO, codec = "h264", width = 1920, height = 1080, bitDepth = 8, level = level, refFrames = refs)

    private fun plan(v: MediaStream) = PlaybackPlan(
        itemId = "e1", url = "http://x", method = PlayMethod.DIRECT_PLAY, playSessionId = "ps",
        source = MediaSource(id = "s1", container = "mkv", bitrate = 8_000_000, streams = listOf(v)),
        isHls = false, audioIndex = null, subtitleIndex = -1, externalSubtitles = emptyList(), transcodeReasons = emptyList(),
    )

    // 30 frames a minute over five minutes: well past the stutter line.
    private val stuttering = 150 to 300_000L

    @Test fun aLevelAboveTheDecodersIsNamedWithItsFixes() {
        val f = PlaybackDoctor.stutterFinding(anime(51, 4), rated41, PlaybackSettings(), stuttering.first, stuttering.second)!!
        assertTrue("H.264 level 5.1" in f.text && "rated 4.1" in f.text && "30 frames a minute" in f.text, f.text)
        assertEquals(listOf("Convert this time", "Always convert H.264 above level 4.1 here"), f.fixes.map { it.label })
        // Taken: files above 4.1 are converted at every size, and the fixer offers to lift it.
        val limited = (f.fixes[1] as PlaybackFix.Change).change.apply(PlaybackSettings())
        val profile = JellyfinDeviceProfile.create(rated41, limited)
        assertTrue(profile.codecProfiles.any { p -> p.codec == "h264" && p.applyConditions.isEmpty() && p.conditions.any { it.property == "VideoLevel" && it.value == "41" } })
        val d = PlaybackDoctor.diagnose(plan(anime(51, 4)).copy(method = PlayMethod.TRANSCODE, transcodeReasons = listOf("VideoLevelNotSupported")), rated41, limited)
        assertTrue(d.findings.flatMap { it.fixes }.any { it.label.english() == "Lift the level 4.1 limit for H.264" }, d.findings.toString())
    }

    @Test fun tooManyReferenceFramesUnderALowerLabel() {
        // Labelled 4.1 but 16 reference frames at 1080p: that takes 5.1, and 4.1 holds 4 at that size.
        val f = PlaybackDoctor.stutterFinding(anime(41, 16), rated41, PlaybackSettings(), stuttering.first, stuttering.second)!!
        assertTrue("16 reference frames at 1080p" in f.text && "takes level 5.1" in f.text && "labelled 4.1" in f.text && "holds 4" in f.text, f.text)
        val change = (f.fixes.last() as PlaybackFix.Change).change
        assertEquals(SettingsChange.LimitRefs("h264", 4), change)
        val profile = JellyfinDeviceProfile.create(rated41, change.apply(PlaybackSettings()))
        assertTrue(profile.codecProfiles.any { p -> p.codec == "h264" && p.applyConditions.isEmpty() && p.conditions.any { it.property == "RefFrames" && it.value == "4" } })
    }

    @Test fun withinTheRatingItSaysSoAndOnlyOffersThisTime() {
        val f = PlaybackDoctor.stutterFinding(anime(40, 4), rated41, PlaybackSettings(), stuttering.first, stuttering.second)!!
        assertTrue("within what the decoder is rated for" in f.text, f.text)
        assertEquals(listOf("Convert this time"), f.fixes.map { it.label })
    }

    @Test fun nothingWhenItPlaysSmoothlyOrTooBrieflyToJudge() {
        assertNull(PlaybackDoctor.stutterFinding(anime(51, 16), rated41, PlaybackSettings(), 5, 300_000))
        assertNull(PlaybackDoctor.stutterFinding(anime(51, 16), rated41, PlaybackSettings(), 40, 20_000))
        // In the fixer, only for a stuttering play: a smooth one has nothing to say about levels.
        assertTrue(PlaybackDoctor.diagnose(plan(anime(51, 16)), rated41, PlaybackSettings(), stutter = 0 to 600_000L).findings.isEmpty())
        assertEquals(1, PlaybackDoctor.diagnose(plan(anime(51, 16)), rated41, PlaybackSettings(), stutter = stuttering).findings.size)
    }
}
