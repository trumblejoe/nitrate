package dev.nitrate.core.themes

import dev.nitrate.core.model.ItemKind
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.model.MediaSegment
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.StreamKind
import dev.nitrate.core.model.SegmentKind
import dev.nitrate.core.pages.DisplayPrefs
import dev.nitrate.core.playback.DeviceCapabilities
import dev.nitrate.core.playback.PlayerEngine

/**
 * Openings behind details pages: a show's opening titles (the intro its first season's episodes mark
 * for Skip Intro) played silently and looping behind the show's, its seasons' and its episodes'
 * details pages, from the episode's own file, nothing made or kept on the server. Always the first
 * season's, so nothing later in the show is given away. A theme video, when on and the title has one,
 * comes first. Off unless chosen (Settings: "Openings behind details pages"), never in Easy mode or
 * with Reduce motion, and only on the server's own network (a 4K file isn't streamed over the
 * internet for a backdrop); nothing is asked of the server while it's off.
 */
object TitleOpenings {
    /** The pages that play one: a show's, and its seasons' and episodes' (the show's opening). */
    val KINDS = setOf(ItemKind.SERIES, ItemKind.SEASON, ItemKind.EPISODE)

    /** Episodes of the first season looked at for a marked opening, in order. */
    const val EPISODES_TRIED = 3

    /** The shortest stretch taken as an opening (shorter marks are a cold open's title card or a mistake). */
    const val SHORTEST_MS = 20_000L

    /** The longest (longer marks take in the episode's first scene too). */
    const val LONGEST_MS = 240_000L

    /** Whether [item]'s details page plays its show's opening behind it. */
    fun wanted(prefs: DisplayPrefs, item: MediaItem): Boolean =
        prefs.titleOpenings && !prefs.easyMode && !prefs.effects.reduceMotion && item.kind in KINDS && showOf(item) != null

    /** The show [item] belongs to (itself, for a show). */
    fun showOf(item: MediaItem): String? = if (item.kind == ItemKind.SERIES) item.id else item.seriesId

    /** The show's first season: the lowest numbered one that's there, specials (season 0) last. */
    fun firstSeason(seasons: List<MediaItem>): MediaItem? =
        seasons.filter { !it.isMissing }.minByOrNull { s -> s.indexNumber?.takeIf { it > 0 } ?: Int.MAX_VALUE }

    /** The episodes of the first season to look at, in order, those not on the server left out. */
    fun episodesToTry(episodes: List<MediaItem>): List<MediaItem> =
        episodes.filter { !it.isMissing }.sortedBy { it.indexNumber ?: Int.MAX_VALUE }.take(EPISODES_TRIED)

    /** An episode's opening among its [segments]: its intro, when it's an opening's length. */
    fun opening(segments: List<MediaSegment>): MediaSegment? =
        segments.firstOrNull { it.kind == SegmentKind.INTRO && it.endMs - it.startMs in SHORTEST_MS..LONGEST_MS }

    /** The containers Apple's player reads (an MKV episode can't play behind the iPhone's page). */
    private val APPLE_CONTAINERS = setOf("mp4", "m4v", "mov")

    /**
     * Whether this device plays [source]'s picture behind a page without strain. A backdrop never
     * goes to a software decoder or the server: on Android (Media3) the device's own hardware decoder
     * must take the codec, the size, 10-bit and the profile, Dolby Vision profile 5 only where it's
     * listed (decoded as plain HEVC it comes out green and purple), and 4K only where the decoder says
     * it keeps up at 4K; Apple's player only MP4 and MOV; mpv (Windows, the iPhone's mpv) everything.
     * Unknown streams count against it.
     */
    fun playsHere(source: MediaSource, caps: DeviceCapabilities): Boolean {
        val video = source.streams.firstOrNull { it.kind == StreamKind.VIDEO } ?: return false
        val codec = video.codec?.lowercase() ?: return false
        return when (caps.engine) {
            PlayerEngine.MPV -> true
            PlayerEngine.APPLE -> source.container?.lowercase()?.split(",")?.any { it.trim() in APPLE_CONTAINERS } == true && codec in setOf("h264", "hevc")
            PlayerEngine.MEDIA3 -> {
                val decoder = caps.video[codec]?.takeIf { it.hardware } ?: return false
                val width = video.width ?: return false
                val height = video.height ?: return false
                val fits = (width <= decoder.maxWidth && height <= decoder.maxHeight) || (height <= decoder.maxWidth && width <= decoder.maxHeight)
                val tenBit = (video.bitDepth ?: 8) <= 8 || decoder.tenBit
                val profile = video.profile?.lowercase()?.let { it !in decoder.missingProfiles } ?: true
                val dolbyVision = video.dvProfile != 5 || 5 in caps.dolbyVisionProfiles
                val pace = height <= UHD_FROM || (decoder.fps4k ?: 0f) >= (video.frameRate ?: 30f)
                fits && tenBit && profile && dolbyVision && pace
            }
        }
    }

    /** Pictures taller than this are 4K for [playsHere]'s pace check. */
    private const val UHD_FROM = 1088
}
