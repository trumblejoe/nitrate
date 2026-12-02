package dev.nitrate.core.playback

/** One step of setting up a wiring: what to make true, and where (the menu path where it's known). */
data class GuideStep(val title: String, val detail: String)

/**
 * How to set up each [Wiring] so 4K HDR reaches the TV and the best sound reaches the receiver:
 * the receiver's and TV's own settings (named for their maker where it's known from the models
 * chosen, the networked receiver or the HDMI names), the cable, and the box reading the chain again.
 * Steps only: nothing here changes a setting.
 */
object WiringGuide {
    enum class ReceiverMaker { DENON, YAMAHA, SONY, ONKYO }
    enum class TvMaker { LG, SAMSUNG, SONY, HISENSE, TCL, FIRE_TV_EDITION }

    /** The receiver's maker from what's known of it ("DENON-AVR", "AVR-S540BT", "Yamaha RX-V6A"). */
    fun receiverMaker(vararg known: String?): ReceiverMaker? {
        val t = known.filterNotNull().joinToString(" ").uppercase()
        return when {
            listOf("DENON", "MARANTZ", "AVR-S", "AVR-X", "AVC-X", "SR5", "SR6", "SR7", "NR1").any { it in t } -> ReceiverMaker.DENON
            listOf("YAMAHA", "RX-V", "RX-A", "TSR-").any { it in t } -> ReceiverMaker.YAMAHA
            listOf("ONKYO", "PIONEER", "INTEGRA", "TX-NR", "TX-RZ", "VSX-", "DRX-").any { it in t } -> ReceiverMaker.ONKYO
            listOf("SONY", "STR-").any { it in t } -> ReceiverMaker.SONY
            else -> null
        }
    }

    /** The TV's maker from what's known of it (the TV model chosen, its HDMI name). */
    fun tvMaker(vararg known: String?): TvMaker? {
        val t = known.filterNotNull().joinToString(" ").uppercase()
        return when {
            listOf("LG ", "LG ", "OLED", "NANO", "QNED").any { it in t } || t.startsWith("LG") -> TvMaker.LG
            listOf("SAMSUNG", "QLED").any { it in t } -> TvMaker.SAMSUNG
            listOf("SONY", "BRAVIA").any { it in t } -> TvMaker.SONY
            // Toshiba and Insignia's Fire TV sets ("55LF621U19", "NS-55DF710NA19"): each input has an HDMI Input Mode.
            listOf("TOSHIBA", "INSIGNIA", "LF621", "LF711", "LF421", "NS-").any { it in t } -> TvMaker.FIRE_TV_EDITION
            listOf("HISENSE", "VIDAA").any { it in t } -> TvMaker.HISENSE
            listOf("TCL").any { it in t } -> TvMaker.TCL
            else -> null
        }
    }

    /** The receiver passing 4K HDR on to the TV. */
    private fun receiverHdr(r: ReceiverMaker?) = GuideStep(
        "The receiver passes 4K HDR",
        when (r) {
            // Denon's AVR-X models have the setting; entry models (the AVR-S540BT's menus have no such item) pass HDR as it comes.
            ReceiverMaker.DENON -> "Setup → Video → 4K Signal Format → Enhanced, where it's there · entry models (AVR-S540BT and similar) have none and pass 4K HDR as it comes"
            ReceiverMaker.YAMAHA -> "Setup → HDMI → 4K Mode → Mode 1"
            ReceiverMaker.SONY -> "Settings → HDMI Settings → HDMI Signal Format → Enhanced format"
            else -> "Its video or HDMI setup: 4K signal format (or 4K mode) → Enhanced, where it's there · some receivers have none and pass 4K HDR as it comes"
        } + " · on the input the box is in",
    )

    /** The TV's HDMI input taking 4K HDR. */
    private fun tvInput(t: TvMaker?, from: String) = GuideStep(
        "The TV's input takes 4K HDR",
        when (t) {
            TvMaker.LG -> "Settings → General → Devices → HDMI Settings → HDMI Deep Colour → 4K"
            TvMaker.SAMSUNG -> "Settings → Connection → External Device Manager → Input Signal Plus → on"
            TvMaker.SONY -> "Settings → Channels & Inputs → External inputs → HDMI signal format → Enhanced format"
            // Toshiba/Insignia Fire TV sets: Mode 1 (1.4) offers no 4K HDR at all, so the box sends none.
            TvMaker.FIRE_TV_EDITION -> "While on that input: Settings → Picture Settings → Advanced Settings → HDMI Input Mode → Mode 2 (2.0), on models that have it · older ones (2018 and before) may take no HDR on any input at all, only in their own apps"
            TvMaker.HISENSE, TvMaker.TCL -> "Settings → Picture or Inputs → HDMI 2.0 format (or HDMI mode) → Enhanced"
            null -> "Its picture or input settings: enhanced HDMI, HDMI 2.0 format or deep colour → on"
        } + " · for the input the $from is in",
    )

    private val CABLE = GuideStep("A cable for 4K HDR", "Premium High Speed (18 Gbps) or Ultra High Speed")
    private val RESTART = GuideStep("The box reads it again", "The line at the top changes within seconds of each change; if it doesn't, restart the box: some only learn what the screen takes as they start")

    /**
     * What reaches the TV right now, from what the screen tells the box it takes ([hdr], read again
     * as things change): true with HDR, false without, null when the box can't tell. The guide shows
     * it live, so each change is seen to work or not.
     */
    fun now(hdr: Set<String>?): Pair<Boolean?, String> = when {
        hdr == null -> null to "Right now: this box can't tell what the TV takes"
        hdr.isEmpty() -> false to "Right now: no HDR reaches the TV · this line changes as you do each step"
        else -> true to "Right now: the TV takes ${hdr.sorted().joinToString(", ")} · HDR reaches it"
    }

    /** The steps for [wiring]. [earc]: whether sound back over the TV is eARC (null: not known). */
    fun steps(wiring: Wiring, receiver: ReceiverMaker? = null, tv: TvMaker? = null, earc: Boolean? = null): List<GuideStep> = when (wiring) {
        Wiring.TV -> listOf(
            tvInput(tv, "box"),
            CABLE.copy(detail = CABLE.detail + " · box to TV"),
            RESTART,
        )
        Wiring.RECEIVER_THEN_TV -> listOf(
            receiverHdr(receiver),
            tvInput(tv, "receiver"),
            CABLE.copy(detail = CABLE.detail + " · receiver to TV"),
            RESTART,
            GuideStep(
                "Still no HDR?",
                "What the TV tells the box: Keep this reading, plug the box straight into the TV, and compare. HDR there but not through the receiver means the receiver or its cable stops it. Then Box → TV → receiver keeps HDR, with sound back over ARC or eARC",
            ),
        )
        Wiring.TV_THEN_RECEIVER -> listOf(
            GuideStep("The receiver on the TV's ARC port", "The TV's HDMI marked ARC or eARC, to the receiver's HDMI OUT (ARC) · the box in any other HDMI port"),
            GuideStep(
                "ARC on at both ends",
                "HDMI control (CEC) and ARC on" +
                    when (receiver) {
                        ReceiverMaker.DENON -> " · receiver: Setup → Video → HDMI Setup → HDMI Control → On, ARC → On"
                        else -> ""
                    } +
                    when (tv) {
                        TvMaker.LG -> " · TV: SIMPLINK (HDMI-CEC) on, Sound Out → HDMI ARC"
                        TvMaker.SAMSUNG -> " · TV: Anynet+ (HDMI-CEC) on, Sound Output → Receiver (HDMI)"
                        TvMaker.SONY -> " · TV: BRAVIA Sync on, Speakers → Audio system"
                        else -> " · TV: its HDMI-CEC setting on, sound out to the receiver"
                    },
            ),
            GuideStep("The TV sends sound untouched", "The TV's digital sound out: Auto, Passthrough or Bitstream, not PCM"),
            if (earc == true) GuideStep("eARC at both ends", "Lossless sound (TrueHD, Atmos in TrueHD, DTS-HD) reaches the receiver")
            else GuideStep("Plain ARC", "TrueHD, Atmos in TrueHD and DTS-HD reach the receiver as Dolby Digital or DTS: only eARC at both ends carries them"),
            tvInput(tv, "box"),
            RESTART,
        )
    }
}
