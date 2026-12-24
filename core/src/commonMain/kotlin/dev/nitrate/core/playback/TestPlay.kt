package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import dev.nitrate.core.words.mentions
import dev.nitrate.core.words.plural
import dev.nitrate.core.words.joined
import dev.nitrate.core.model.MediaSource
import dev.nitrate.core.model.StreamKind
import kotlinx.serialization.Serializable

/** A short real playback of one title, through the normal path, and the trail it left. */
@Serializable
data class TestPlayResult(
    val itemId: String,
    val name: String,
    val atMs: Long,
    val trail: PlaybackTrail?,
    val droppedFrames: Int = 0,
    val playedMs: Long = 0,
    /** Why it didn't play, when it didn't. */
    val error: Words? = null,
    /** What the user saw at the TV and receiver ([TestPlay.questions] ids), which the app can't see. */
    val answers: Map<String, Answer> = emptyMap(),
) {
    val ok: Boolean get() = error == null && trail != null && trail.differences.isEmpty() && droppedFrames <= TestPlay.DROPPED_OK

    /** One line: "Played as predicted", "2 results not as predicted", "Did not play: …". */
    val summary: Words
        get() = when {
            error != null -> words("testplay_did_not_play", error)
            trail == null -> words("testplay_no_result")
            else -> listOfNotNull(
                trail.differences.size.let { if (it == 0) words("testplay_played_predicted") else plural("testplay_not_as_predicted", it, it) },
                droppedFrames.takeIf { it > TestPlay.DROPPED_OK }?.let { words("testplay_dropped_frames", it) },
            ).joined()
        }
}

/** An answer about what the TV or receiver showed. */
@Serializable
enum class Answer(val label: Words) { YES(words("testplay_yes")), NO(words("testplay_no")), UNSURE(words("testplay_not_sure")) }

/** A question for the user after a test play: what the app can't see on its own. */
data class TestQuestion(val id: String, val text: Words)

/** Something to do about a test play: a setting to change (with [change]), or advice to follow. */
data class TestAdvice(val text: Words, val change: SettingsChange? = null, val changeLabel: Words? = null)

object TestPlay {
    const val TV = "tv"
    const val RECEIVER = "receiver"

    private val HDR_WORDS = listOf("HDR10", "HDR10+", "HLG", "Dolby Vision")

    /** The trail's part [title] (the trail's own code, `trail_picture`…). */
    private fun PlaybackTrail.part(title: String): Trail? = trails.firstOrNull { it.title.key == title }

    /** That part's step [step] (`trail_receiver`…). */
    private fun Trail?.step(step: String): TrailStep? = this?.steps?.firstOrNull { it.step.key == step }

    /** The file's HDR as the trail names it ("Dolby Vision", "HDR10"…), or null for SDR. */
    fun fileHdr(result: TestPlayResult): String? {
        val file = result.trail?.part("trail_picture")?.steps?.firstOrNull()?.what ?: return null
        return HDR_WORDS.sortedByDescending { it.length }.firstOrNull { file.mentions(it) }
    }

    /** What to ask after [result]: whether the TV switched to HDR (for an HDR file), and what the receiver showed. */
    fun questions(result: TestPlayResult): List<TestQuestion> = buildList {
        val trail = result.trail ?: return@buildList
        // Only where the TV alone can show it: a player that says what it drew in (Windows) needs no answer.
        fileHdr(result)?.takeIf { trail.part("trail_picture").step("trail_tv") != null }?.let { hdr ->
            add(TestQuestion(TV, words("testplay_did_tv_switch_hdr", hdr)))
        }
        val sound = trail.part("trail_sound")
        val receiver = sound.step("trail_receiver")?.what?.takeIf { it.key == "trail_expect" }?.args?.firstOrNull()
        val out = sound.step("trail_went_out")?.what
        if (receiver != null && out != null && !out.mentions("2.0") && !out.mentions("1.0") && out.key != "trail_not_yet") add(TestQuestion(RECEIVER, words("testplay_did_receiver_show", receiver)))
    }

    /**
     * What to do about [result]: settings that would change what happened (from [settings], the
     * device's [caps] and the user's answers), and advice for what no setting here can fix.
     */
    fun advice(result: TestPlayResult, settings: PlaybackSettings, caps: DeviceCapabilities): List<TestAdvice> = buildList {
        val hdr = fileHdr(result)
        val formats = when (hdr) {
            null -> emptyList()
            "Dolby Vision" -> listOf("DOVI", "HDR10")
            "HDR10+" -> listOf("HDR10Plus", "HDR10")
            else -> listOf(hdr)
        }
        val tv = result.answers[TV]
        // The TV showed HDR though Android doesn't report it: those formats are offered Always (below) instead.
        val sawHdr = hdr != null && tv == Answer.YES
        formats.forEach { f ->
            val id = PlaybackSettings.hdrId(f)
            val name = when (f) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> f }
            when {
                sawHdr && f !in caps.hdr -> Unit
                settings.overrides[id] == Override.NEVER ->
                    add(TestAdvice(words("testplay_set_server_converts_device", name), SettingsChange.ClearOverride(id), words("testplay_set_back_automatic", name)))
            }
        }
        if (sawHdr) {
            // The TV shows HDR though Android doesn't say so: let the server send it as it is.
            formats.filter { it !in caps.hdr && settings.overrides[PlaybackSettings.hdrId(it)] != Override.ALWAYS }.forEach { f ->
                val name = when (f) { "DOVI" -> "Dolby Vision"; "HDR10Plus" -> "HDR10+"; else -> f }
                add(TestAdvice(words("testplay_your_tv_showed_hdr", name), SettingsChange.ForceAllow(PlaybackSettings.hdrId(f)), words("testplay_set_always", name)))
            }
        }
        if (hdr != null && tv == Answer.NO) add(TestAdvice(
            if (caps.hdr.isEmpty()) words("testplay_tv_did_not_switch")
            else words("testplay_tv_did_not_switch_2"),
        ))
        if (result.answers[RECEIVER] == Answer.NO) add(TestAdvice(
            words("testplay_receiver_did_not_show"),
        ))
        val trail = result.trail
        val server = trail?.part("trail_picture").step("trail_server_reported")
        if (server?.differs != null) add(TestAdvice(words("testplay_server_converts_too_slowly")))
        val smooth = trail?.part("trail_smoothness")?.steps.orEmpty()
        if (smooth.any { it.step.key == "trail_stalls" && it.differs != null } && smooth.any { it.step.key == "trail_network" && it.why != null }) add(TestAdvice(
            words("testplay_network_slower_than_file"),
        ))
        if (smooth.any { it.step.key == "trail_seek" && it.differs?.key == "trail_lost_untouched_surround_after" }) add(TestAdvice(
            words("testplay_surround_went_from_untouched"),
        ))
    }

    /** How long a test plays. */
    const val PLAY_MS = 30_000L

    /** Dropped frames a test may have and still count as smooth (a few at the start are normal). */
    const val DROPPED_OK = 10

    /** After this long it jumps ahead ([SEEK_TO_MS] from the start) to check seeking, then plays to [END_MS]. */
    const val SEEK_AT_MS = 10_000L
    const val SEEK_TO_MS = 70_000L
    const val END_MS = 90_000L

    /** Where a test starts: a few minutes in, past studio logos, leaving room for the jump. */
    fun startAt(runtimeMs: Long?): Long = runtimeMs?.takeIf { it > 0 }?.let { (minOf(300_000L, it / 2 - END_MS / 2)).coerceAtLeast(0) } ?: 0L

    /** Whether a title is long enough for the jump. */
    fun seeks(runtimeMs: Long?): Boolean = runtimeMs == null || runtimeMs > END_MS + 10_000

    /**
     * What makes two files play alike here: container, video codec, size class, bit depth, HDR,
     * the default sound's codec and channels, and picture subtitles (which may be burned in).
     */
    fun signature(source: MediaSource): String {
        val v = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
        val a = PlaybackPredictor.audio(source)
        val size = v?.height?.let { h -> when { h >= 2000 -> "4K"; h >= 1000 -> "1080"; h >= 700 -> "720"; else -> "SD" } }
        val range = v?.rangeType?.let { r -> when { r.startsWith("DOVIWithEL") -> "DV7"; r.startsWith("DOVI") -> "DV"; else -> r } }
        val pictureSubs = source.streams.any { it.kind == StreamKind.SUBTITLE && it.codec?.lowercase() in setOf("pgssub", "pgs", "dvdsub", "dvbsub", "vobsub") }
        return listOf(
            source.container?.lowercase()?.substringBefore(','), v?.codec?.lowercase(), size, v?.bitDepth?.toString(), range,
            if (v?.isInterlaced == true) "i" else null, a?.codec?.lowercase(), a?.channels?.toString(), if (pictureSubs) "picsubs" else null,
        ).joinToString("|") { it ?: "-" }
    }

    /** One title for each kind of file, so a few test plays cover the whole library. */
    fun sample(entries: List<OverviewEntry>): List<OverviewEntry> =
        entries.filter { it.source != null }.groupBy { signature(it.source!!) }.values.map { group -> group.first() }
            .sortedWith(compareBy({ it.prediction.delivery.ordinal }, { it.name }))

    /** A short name for a kind of file, for the sample list: "MKV · HEVC 4K 10-bit Dolby Vision · Dolby TrueHD 7.1". */
    fun describe(source: MediaSource): Words {
        val v = source.streams.firstOrNull { it.kind == StreamKind.VIDEO }
        val a = PlaybackPredictor.audio(source)
        return listOfNotNull(
            source.container?.substringBefore(',')?.uppercase()?.let { Words.plain(it) },
            v?.let { PlaybackPredictor.describe(it.copy(frameRate = null)) },
            a?.let { Words.plain(listOfNotNull(codecLabel(it.codec), PlaybackPredictor.channels(it.channels)).joinToString(" ")) },
        ).joined()
    }
}
