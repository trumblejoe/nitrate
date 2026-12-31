package dev.raven.desktop

import dev.raven.core.MediaServer
import dev.raven.core.model.ExternalSubtitle
import dev.raven.core.model.MediaSegment
import dev.raven.core.model.PlayMethod
import dev.raven.core.model.PlaybackPlan
import dev.raven.core.model.SegmentKind
import dev.raven.testing.FakeServer

/** [FakeServer] that also answers for playing: the file as it is (or converted when forced), reports kept. */
class PlayingServer(
    private val fake: FakeServer = FakeServer(),
    private val segments: List<MediaSegment> = emptyList(),
    private val songLyrics: Map<String, dev.raven.core.music.Lyrics> = emptyMap(),
) : MediaServer by fake {
    val resolved = mutableListOf<Boolean>()
    val repackaged = mutableListOf<Boolean>()
    val limits = mutableListOf<Pair<Int?, Int?>>()
    val reports = mutableListOf<String>()

    override fun authorizationHeader() = "MediaBrowser Client=\"Raven\", Token=\"secret\""

    override suspend fun resolvePlayback(
        itemId: String, isAudio: Boolean, startMs: Long, forceTranscode: Boolean, audioIndex: Int?, subtitleIndex: Int?,
        mediaSourceId: String?, deviceCaps: dev.raven.core.playback.DeviceCapabilities?, convert: Set<String>, maxBitrate: Int?, maxHeight: Int?, repackage: Boolean,
    ): PlaybackPlan {
        resolved += forceTranscode
        limits += maxBitrate to maxHeight
        repackaged += repackage
        val source = fake.mediaSource(itemId)
        return PlaybackPlan(
            itemId = itemId,
            url = if (forceTranscode) "$serverUrl/videos/$itemId/master.m3u8" else "$serverUrl/Videos/$itemId/stream?static=true",
            method = if (forceTranscode) PlayMethod.TRANSCODE else PlayMethod.DIRECT_PLAY,
            playSessionId = "ps",
            source = source,
            isHls = forceTranscode,
            audioIndex = audioIndex ?: source.defaultAudioIndex,
            subtitleIndex = subtitleIndex ?: -1,
            externalSubtitles = listOf(ExternalSubtitle(9, "$serverUrl/Videos/$itemId/Subtitles/9/Stream.srt", "application/x-subrip", "fra", "French")),
            transcodeReasons = emptyList(),
        )
    }

    override suspend fun reportStart(plan: PlaybackPlan, positionMs: Long) { reports += "start ${plan.method} at $positionMs" }
    override suspend fun reportProgress(plan: PlaybackPlan, positionMs: Long, isPaused: Boolean) { reports += "progress a${plan.audioIndex} s${plan.subtitleIndex}" }
    override fun reportStopped(plan: PlaybackPlan, positionMs: Long, goesOn: Boolean) { reports += "stopped ${plan.method}" }
    override suspend fun mediaSegments(itemId: String) = segments
    override suspend fun lyrics(itemId: String) = songLyrics[itemId]
    /** A title with lyrics plays as a song. */
    override suspend fun getItem(id: String) = fake.getItem(id).let { if (id in songLyrics) it.copy(mediaKind = dev.raven.core.model.MediaKind.AUDIO) else it }
    override suspend fun itemToPlay(id: String) = getItem(id) to fake.mediaSource(id)

    companion object {
        val INTRO = MediaSegment(SegmentKind.INTRO, 60_000, 120_000)
    }
}
