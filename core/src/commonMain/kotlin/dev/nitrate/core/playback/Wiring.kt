package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/**
 * How this box is wired to the TV and the receiver or soundbar. It decides what reaches the
 * receiver and what the picture passes through:
 * - [TV]: straight into the TV, sound from the TV (its speakers, or optical/Bluetooth).
 * - [TV_THEN_RECEIVER]: into the TV, sound back to the receiver or soundbar over the TV's ARC or
 *   eARC: plain ARC carries Dolby Digital, Dolby Digital Plus and DTS core only, never TrueHD or DTS-HD.
 * - [RECEIVER_THEN_TV]: into the receiver or soundbar, which decodes everything and passes the
 *   picture on: an older one can stop Dolby Vision, HDR10+ or 4K120 on the way.
 * Stored by name ([PlaybackSettings.wiring]); the device summary carries [key].
 */
@Serializable
enum class Wiring(val label: Words, val key: String) {
    TV(words("wiring_tv"), "tv"),
    TV_THEN_RECEIVER(words("wiring_tv_receiver"), "tv-receiver"),
    RECEIVER_THEN_TV(words("wiring_receiver_tv"), "receiver-tv"),
    ;

    companion object {
        fun ofKey(key: String?): Wiring? = entries.firstOrNull { it.key == key }
    }
}

/** Where a wiring came from. */
@Serializable
enum class WiringSource(val label: Words) {
    HDMI(words("wiring_from_hdmi")),
    RECEIVER(words("wiring_from_receiver")),
    CHOSEN(words("wiring_chosen")),
}

/**
 * A wiring worked out here ([WiringDetect]): what, from where, and why in a few words ("behind
 * another device", "receiver on its TV input"). [earc]: sound back over the TV carries TrueHD and
 * DTS-HD (eARC); false: plain ARC; null: not known.
 */
@Serializable
/** [why]: how it was found ("DENON-AVR in front"); [name]: the device named in front, for telling the TV's maker. */
data class WiringFound(val wiring: Wiring, val source: WiringSource, val why: Words = Words.NONE, val earc: Boolean? = null, val name: String? = null) {
    /** "Box → TV → receiver (eARC)". */
    val label: Words get() = when {
        earc == true -> words("wiring_earc", wiring.label)
        earc == false && wiring == Wiring.TV_THEN_RECEIVER -> words("wiring_arc", wiring.label)
        else -> wiring.label
    }
}

/** What the receiver on the home network says it's playing from. [tv]: its TV input (sound back from the TV, ARC or optical). */
data class ReceiverInput(val raw: String, val tv: Boolean)

/**
 * Working out the wiring without asking, from what's at hand on this box:
 * 1. The receiver on the home network ([ReceiverInput]): on its TV input, the sound comes back
 *    from the TV; on another input, the box plays through it.
 * 2. The HDMI report ([EdidFacts]): its chain address ("1.0.0.0": straight into the TV;
 *    "1.1.0.0": behind another device) and the name of the device in front of the box.
 * 3. What Android names the HDMI device (the sound output's name).
 * A receiver or soundbar in front of the box means [Wiring.RECEIVER_THEN_TV]. A TV in front, with
 * a receiver known to be there (on the network, or a model chosen for this output) or sound
 * formats only eARC carries, means [Wiring.TV_THEN_RECEIVER]; else [Wiring.TV]. Null when
 * nothing says (then the user is asked).
 */
object WiringDetect {
    /** Words in an HDMI name that mean a receiver or soundbar, not a TV. */
    private val RECEIVER_WORDS = listOf(
        "DENON", "MARANTZ", "YAMAHA", "ONKYO", "PIONEER", "INTEGRA", "ANTHEM", "ARCAM", "NAD ", "HARMAN",
        "AVR", "RECEIVER", "AMP", "SOUNDBAR", "SOUND BAR", "HT-", "STR-", "RX-V", "RX-A", "TX-NR", "VSX-", "SR50", "SR60", "SR70", "NR17", "NR16", "NR15",
    )

    /** EDID maker ids of receiver makers (Denon, Marantz, Yamaha, Onkyo, Pioneer, Integra, Anthem). */
    private val RECEIVER_MAKERS = setOf("DON", "MJI", "YMH", "ONK", "PIO", "ITG", "ANT")

    /** Sound formats a TV passes back over eARC but never over plain ARC. */
    private val EARC_ONLY = setOf("truehd", "dtshd", "mat", "dtsuhd")

    /** Whether [name] (an HDMI device's name) is a receiver's or soundbar's. */
    fun receiverName(name: String?): Boolean {
        val n = name?.uppercase()?.trim().orEmpty()
        return n.isNotEmpty() && RECEIVER_WORDS.any { it in n }
    }

    /** How deep the box sits on the HDMI chain: 1 straight into the TV, 2 behind one device; null when unknown. */
    fun depth(address: String): Int? {
        val parts = address.split('.').mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != 4 || parts.all { it == 0 }) return null
        return parts.indexOfLast { it != 0 } + 1
    }

    fun detect(
        report: EdidFacts?,
        output: SoundOutput?,
        receiverInput: ReceiverInput? = null,
        receiverKnown: Boolean = false,
        /** This box's own model ("AFTKRT"): Fire OS names the HDMI output after the box itself, which says nothing of what's in front. */
        boxModel: String = "",
    ): WiringFound? {
        val hdmiOutput = output?.takeIf { it.kind == OutputKind.HDMI || it.kind == OutputKind.HDMI_ARC || it.kind == OutputKind.HDMI_EARC }
        val formats = (report?.formats.orEmpty() + hdmiOutput?.claims.orEmpty()).map { it.lowercase() }.toSet()
        val earc = formats.any { it in EARC_ONLY }
        receiverInput?.let { input ->
            return if (input.tv) WiringFound(Wiring.TV_THEN_RECEIVER, WiringSource.RECEIVER, words("wiring_why_receiver_tv_input"), earc.takeIf { it })
            else WiringFound(Wiring.RECEIVER_THEN_TV, WiringSource.RECEIVER, words("wiring_why_receiver_on", input.raw.trim()))
        }
        if (report != null) {
            val depth = depth(report.address)
            if (receiverName(report.name) || report.maker.uppercase() in RECEIVER_MAKERS) {
                return WiringFound(Wiring.RECEIVER_THEN_TV, WiringSource.HDMI, report.name.takeIf { it.isNotBlank() }?.let { words("wiring_why_in_front", it) } ?: words("wiring_why_receiver_in_front"), name = report.name.takeIf { it.isNotBlank() })
            }
            if (depth != null && depth >= 2) return WiringFound(Wiring.RECEIVER_THEN_TV, WiringSource.HDMI, words("wiring_why_behind_another"))
            if (depth == 1) {
                return if (receiverKnown || earc) WiringFound(Wiring.TV_THEN_RECEIVER, WiringSource.HDMI, words("wiring_why_into_tv"), earc)
                else WiringFound(Wiring.TV, WiringSource.HDMI, words("wiring_why_into_tv"))
            }
        }
        val name = hdmiOutput?.name?.trim().orEmpty().takeUnless { boxModel.isNotBlank() && it.equals(boxModel.trim(), ignoreCase = true) }.orEmpty()
        // Nothing named in front: lossless formats could be a receiver in front or eARC back from a TV, so it's asked, never guessed.
        if (name.isEmpty()) return null
        if (receiverName(name)) return WiringFound(Wiring.RECEIVER_THEN_TV, WiringSource.HDMI, words("wiring_why_in_front", name), name = name)
        return if (receiverKnown || earc) WiringFound(Wiring.TV_THEN_RECEIVER, WiringSource.HDMI, words("wiring_why_in_front", name), earc, name)
        else WiringFound(Wiring.TV, WiringSource.HDMI, words("wiring_why_in_front", name), name = name)
    }

    /**
     * What the wiring says about a format that didn't show at the TV or receiver ([id]: a sound
     * codec or an HDR id), for the line that says so; null when the wiring doesn't explain it.
     */
    fun hint(id: String, wiring: WiringFound?): Words? {
        val w = wiring ?: return null
        val sound = id.lowercase()
        return when {
            w.wiring == Wiring.TV_THEN_RECEIVER && w.earc != true && sound in setOf("truehd", "dtshd", "dtsx", "mat", "dtsuhd") ->
                words("wiring_hint_earc")
            w.wiring == Wiring.RECEIVER_THEN_TV && (id.startsWith("range:") || id.uppercase() in setOf("DOVI", "HDR10", "HDR10PLUS", "HLG")) ->
                words("wiring_hint_receiver_hdr")
            else -> null
        }
    }
}
