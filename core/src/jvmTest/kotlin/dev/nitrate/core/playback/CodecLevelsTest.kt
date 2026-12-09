package dev.nitrate.core.playback

import dev.nitrate.core.words.assertTrue
import dev.nitrate.core.words.Words
import dev.nitrate.core.words.english
import dev.nitrate.core.words.contains
import dev.nitrate.core.words.startsWith
import dev.nitrate.core.words.endsWith
import dev.nitrate.core.words.assertEquals
import dev.nitrate.core.jellyfin.JellyfinDeviceProfile
import dev.nitrate.core.jellyfin.ProfileCheck
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.MediaStream
import dev.nitrate.core.model.StreamKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodecLevelsTest {
    @Test fun androidLevelFlagsBecomeJellyfinsNumbers() {
        // H.264 5.1 (AVCLevel51 = 0x8000), HEVC main and high tier 5.1, AV1 5.1 (seq_level_idx 13).
        assertEquals(51, CodecLevels.fromAndroid("h264", 0x8000))
        assertEquals(153, CodecLevels.fromAndroid("hevc", 0x10000))
        assertEquals(153, CodecLevels.fromAndroid("hevc", 0x20000))
        assertEquals(13, CodecLevels.fromAndroid("av1", 0x2000))
        assertEquals(41, CodecLevels.highest("h264", listOf(0x800, 0x1000, 0x40)))
        assertNull(CodecLevels.fromAndroid("vp9", 0x8000))
        assertEquals(listOf("5.1", "5.1", "5.1", "4", "1b"), listOf(
            CodecLevels.label("h264", 51), CodecLevels.label("hevc", 153), CodecLevels.label("av1", 13), CodecLevels.label("h264", 40), CodecLevels.label("h264", 9),
        ))
    }

    @Test fun referenceFramesFollowTheLevelsPictureBuffer() {
        assertEquals(4, CodecLevels.h264MaxRefFrames(41, 1920, 1080))
        assertEquals(9, CodecLevels.h264MaxRefFrames(41, 1280, 720))
        assertEquals(16, CodecLevels.h264MaxRefFrames(51, 1920, 1080))
        // A 1080p anime encode with 16 reference frames needs 5.1, whatever it's labelled.
        assertEquals(51, CodecLevels.h264LevelForRefs(16, 1920, 1080))
        assertEquals(41, CodecLevels.h264LevelForRefs(4, 1920, 1080))
    }

    private fun box(level41: Boolean = true, fallback: Boolean = false) = caps(video = listOf(
        video("h264", maxHeight = 2160).copy(maxLevel = if (level41) 41 else 51, softwareFallback = fallback),
        video("hevc").copy(maxLevel = 153, fps4k = 30f, fps1080 = 120f, rateSource = "declared"),
    ))

    private fun conditions(caps: DeviceCapabilities, codec: String) =
        JellyfinDeviceProfile.create(caps, PlaybackSettings()).codecProfiles.filter { it.codec == codec }
            .flatMap { p -> p.conditions.map { c -> "${p.applyConditions.joinToString { "${it.property} ${it.condition} ${it.value}" }} => ${c.property} ${c.condition} ${c.value}" } }

    @Test fun theServerIsToldLevelsReferenceFramesAndRates() {
        val h264 = conditions(box(), "h264")
        assertTrue(" => VideoLevel LessThanEqual 41" in h264, h264.toString())
        assertTrue("Height GreaterThanEqual 721 => RefFrames LessThanEqual 4" in h264, h264.toString())
        assertTrue("Height LessThanEqual 720 => RefFrames LessThanEqual 9" in h264, h264.toString())
        val hevc = conditions(box(), "hevc")
        assertTrue(" => VideoLevel LessThanEqual 153" in hevc, hevc.toString())
        assertTrue("Height GreaterThanEqual 1081 => VideoFramerate LessThanEqual 30" in hevc, hevc.toString())
        // 120 fps at 1080p: nothing films use is beyond it.
        assertTrue(hevc.none { "Height LessThanEqual 1080 => VideoFramerate" in it }, hevc.toString())
    }

    /** Jellyfin refuses the whole request over one comparison it doesn't have (it has no GreaterThan or LessThan). */
    @Test fun everyComparisonIsOneJellyfinHas() {
        val spec = kotlinx.serialization.json.Json.parseToJsonElement(javaClass.getResource("/jellyfin-openapi.json")!!.readText())
        val known = spec.jsonObjectAt("components", "schemas", "ProfileConditionType")["enum"]!!.let { e ->
            (e as kotlinx.serialization.json.JsonArray).map { (it as kotlinx.serialization.json.JsonPrimitive).content }.toSet()
        }
        val boxes = listOf(box(), box(level41 = false), box(fallback = true), caps(), caps(video = listOf(
            video("h264").copy(maxLevel = 41, fps4k = 30f, fps1080 = 60f),
            video("av1").copy(maxLevel = 13, softwareFallback = true, fps4k = 30f, fps1080 = 60f),
        )))
        for (b in boxes) {
            val p = JellyfinDeviceProfile.create(b, PlaybackSettings())
            val used = p.codecProfiles.flatMap { it.applyConditions + it.conditions }.map { it.condition }.toSet()
            assertTrue(used.isNotEmpty() && (used - known).isEmpty(), "not Jellyfin's: ${used - known}")
        }
    }

    private fun kotlinx.serialization.json.JsonElement.jsonObjectAt(vararg path: String): kotlinx.serialization.json.JsonObject =
        path.fold(this) { e, k -> (e as kotlinx.serialization.json.JsonObject)[k]!! } as kotlinx.serialization.json.JsonObject

    @Test fun nitratesSoftwareDecoderTakesTheRestBelow1080p() {
        val h264 = conditions(box(fallback = true), "h264")
        assertTrue("Height GreaterThanEqual 1081 => VideoLevel LessThanEqual 41" in h264, h264.toString())
        assertTrue(h264.none { "RefFrames" in it }, h264.toString())
    }

    @Test fun thisDeviceLiftsThem() {
        val always = JellyfinDeviceProfile.create(box(), PlaybackSettings(overrides = mapOf("hevc" to Override.ALWAYS))).codecProfiles
            .filter { it.codec == "hevc" }.flatMap { it.conditions }.map { it.property }
        assertTrue("VideoLevel" !in always && "VideoFramerate" !in always, always.toString())
    }

    @Test fun howItPlaysSaysWhichLimitAFileBreaks() {
        fun film(v: MediaStream) = MediaSource("s", "mkv", 10_000_000, listOf(v, MediaStream(1, StreamKind.AUDIO, codec = "aac", channels = 2)))
        val anime = MediaStream(0, StreamKind.VIDEO, codec = "h264", width = 1920, height = 1080, bitDepth = 8, level = 41, refFrames = 16, frameRate = 23.976f)
        val p = ProfileCheck.predict(box(), PlaybackSettings(), film(anime))
        assertEquals(PredictedDelivery.CONVERTED, p.delivery)
        assertTrue(p.reasons.english().any { it == "H.264 with 16 reference frames at 1080p needs level 5.1; this device's decoder holds 4" }, p.reasons.toString())
        val fast = MediaStream(0, StreamKind.VIDEO, codec = "hevc", width = 3840, height = 2160, bitDepth = 10, level = 156, frameRate = 59.94f)
        val q = ProfileCheck.predict(box(), PlaybackSettings(), film(fast))
        assertTrue(q.reasons.english().any { it == "HEVC level 5.2 is beyond this device's decoder (up to 5.1)" }, q.reasons.toString())
        assertTrue(q.reasons.english().any { it == "2160p at 59.94 fps is faster than this device's decoder can sustain at that size (up to 30 fps)" }, q.reasons.toString())
        // With Nitrate's software decoder, a 1080p anime encode plays here.
        assertEquals(PredictedDelivery.DIRECT, ProfileCheck.predict(box(fallback = true), PlaybackSettings(), film(anime)).delivery)
    }

    private fun tried(vararg results: Pair<String, Outcome>) = PlaybackSettings(deviceCheck = DeviceCheck(1, "Test TV",
        clips = results.associate { (label, o) -> PlaybackTest.CLIPS.first { it.label == label }.key to CheckedClip(o) }))

    @Test fun theNewClipsAreClaimedByTheDecodersRating() {
        val anime = PlaybackTest.CLIPS.first { it.label == "H.264 1080p level 5.1, 16 ref frames" }
        val fast = PlaybackTest.CLIPS.first { it.label == "HEVC 4K 60 fps" }
        assertTrue(!anime.claimed(box()))
        assertTrue(anime.claimed(box(level41 = false)))
        assertTrue(!fast.claimed(box()))
    }

    @Test fun playedBeyondItsRatingOffersThisDevice() {
        val row = DevicePlays.rows(box(), tried("H.264 1080p" to Outcome.PASSED, "H.264 1080p level 5.1, 16 ref frames" to Outcome.PASSED)).first { it.id == "h264" }
        assertEquals("The playback test played 1080p level 5.1, 16 ref frames, beyond what its decoder is rated for", row.disagreement)
        assertEquals(SettingsChange.ForceAllow("h264"), row.fix)
        assertTrue(row.android.contains("level 4.1"), row.android)
        assertTrue(row.checks!!.contains("1080p level 5.1, 16 ref frames: plays"), row.checks)
    }

    @Test fun ratedButShortIsSaidWithNothingToChange() {
        val row = DevicePlays.rows(box(level41 = false), tried("H.264 1080p level 5.1, 16 ref frames" to Outcome.SLOW)).first { it.id == "h264" }
        assertEquals("Its decoder is rated for 1080p level 5.1, 16 ref frames, but it did not play well in the playback test", row.disagreement)
        assertNull(row.fix)
    }

    @Test fun aSlow4k60ClipDoesntLimitHevcTo1080p() {
        val results = listOf(
            ClipResult(PlaybackTest.CLIPS.first { it.label == "HEVC 1080p" }, Outcome.PASSED, "c2.vendor", dev.nitrate.core.words.Words.plain("")),
            ClipResult(PlaybackTest.CLIPS.first { it.label == "HEVC 4K 60 fps" }, Outcome.SLOW, "c2.vendor", dev.nitrate.core.words.Words.plain("")),
        )
        assertTrue(PlaybackTest.suggestions(results, box(), PlaybackSettings()).none { "1080p" in it.description })
    }

    @Test fun debuggingLinesNameLevelsAndReferenceFrames() {
        val anime = MediaStream(0, StreamKind.VIDEO, codec = "h264", width = 1920, height = 1080, level = 41, refFrames = 16)
        assertEquals("level 4.1 · 16 ref frames (need 5.1)", CodecLevels.describeStream(anime))
        assertEquals("level 5.1 · 4K up to 30 fps · 1080p up to 120 fps (declared)", CodecLevels.describeDecoder(box().video.getValue("hevc")))
    }
}
