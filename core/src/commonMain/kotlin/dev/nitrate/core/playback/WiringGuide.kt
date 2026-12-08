package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words

/** One step of setting up a wiring: what to make true, and where (the menu path where it's known). */
data class GuideStep(val title: Words, val detail: Words)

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
        words("wguide_receiver_hdr"),
        listOf(when (r) {
            // Denon's AVR-X models have the setting; entry models (the AVR-S540BT's menus have no such item) pass HDR as it comes.
            ReceiverMaker.DENON -> words("wguide_receiver_denon")
            ReceiverMaker.YAMAHA -> words("wguide_receiver_yamaha")
            ReceiverMaker.SONY -> words("wguide_receiver_sony")
            else -> words("wguide_receiver_other")
        }, words("wguide_on_box_input")).joined(),
    )

    /** The TV's HDMI input taking 4K HDR. */
    private fun tvInput(t: TvMaker?, fromReceiver: Boolean) = GuideStep(
        words("wguide_tv_input"),
        listOf(when (t) {
            TvMaker.LG -> words("wguide_tv_lg")
            TvMaker.SAMSUNG -> words("wguide_tv_samsung")
            TvMaker.SONY -> words("wguide_tv_sony")
            // Toshiba/Insignia Fire TV sets: Mode 1 (1.4) offers no 4K HDR at all, so the box sends none.
            TvMaker.FIRE_TV_EDITION -> words("wguide_tv_fire")
            TvMaker.HISENSE, TvMaker.TCL -> words("wguide_tv_hisense_tcl")
            null -> words("wguide_tv_other")
        }, if (fromReceiver) words("wguide_for_receiver_input") else words("wguide_for_box_input")).joined(),
    )

    private val CABLE = GuideStep(words("wguide_cable"), words("wguide_cable_detail"))
    private val RESTART = GuideStep(words("wguide_restart"), words("wguide_restart_detail"))

    /**
     * What reaches the TV right now, from what the screen tells the box it takes ([hdr], read again
     * as things change): true with HDR, false without, null when the box can't tell. The guide shows
     * it live, so each change is seen to work or not.
     */
    fun now(hdr: Set<String>?): Pair<Boolean?, Words> = when {
        hdr == null -> null to words("wguide_now_unknown")
        hdr.isEmpty() -> false to words("wguide_now_none")
        else -> true to words("wguide_now_hdr", hdr.sorted().joinToString(", "))
    }

    /** The steps for [wiring]. [earc]: whether sound back over the TV is eARC (null: not known). */
    fun steps(wiring: Wiring, receiver: ReceiverMaker? = null, tv: TvMaker? = null, earc: Boolean? = null): List<GuideStep> = when (wiring) {
        Wiring.TV -> listOf(
            tvInput(tv, false),
            CABLE.copy(detail = listOf(CABLE.detail, words("wguide_cable_box_tv")).joined()),
            RESTART,
        )
        Wiring.RECEIVER_THEN_TV -> listOf(
            receiverHdr(receiver),
            tvInput(tv, true),
            CABLE.copy(detail = listOf(CABLE.detail, words("wguide_cable_receiver_tv")).joined()),
            RESTART,
            GuideStep(
                words("wguide_still_no_hdr"),
                words("wguide_still_no_hdr_detail"),
            ),
        )
        Wiring.TV_THEN_RECEIVER -> listOf(
            GuideStep(words("wguide_arc_port"), words("wguide_arc_port_detail")),
            GuideStep(
                words("wguide_arc_on"),
                listOfNotNull(
                    words("wguide_cec_arc_on"),
                    when (receiver) {
                        ReceiverMaker.DENON -> words("wguide_cec_denon")
                        else -> null
                    },
                    when (tv) {
                        TvMaker.LG -> words("wguide_cec_lg")
                        TvMaker.SAMSUNG -> words("wguide_cec_samsung")
                        TvMaker.SONY -> words("wguide_cec_sony")
                        else -> words("wguide_cec_other")
                    },
                ).joined(),
            ),
            GuideStep(words("wguide_tv_untouched"), words("wguide_tv_untouched_detail")),
            if (earc == true) GuideStep(words("wguide_earc"), words("wguide_earc_detail"))
            else GuideStep(words("wguide_plain_arc"), words("wguide_plain_arc_detail")),
            tvInput(tv, false),
            RESTART,
        )
    }
}
