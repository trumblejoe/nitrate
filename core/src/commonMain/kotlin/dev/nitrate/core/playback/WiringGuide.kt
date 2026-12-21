package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.joined
import dev.nitrate.core.words.words

/** One step of setting up a wiring: what to make true, and where (the menu path where it's known). */
data class GuideStep(val title: Words, val detail: Words)

/**
 * How to set up each [Wiring] so 4K HDR reaches the TV and the best sound reaches the receiver:
 * the receiver's and TV's own settings (named for their maker where the brand is known,
 * [Equipment]), the cable, and the box reading the chain again.
 * Steps only: nothing here changes a setting.
 */
object WiringGuide {
    enum class ReceiverMaker { DENON, YAMAHA, SONY, ONKYO }
    enum class TvMaker { LG, SAMSUNG, SONY, HISENSE, TCL, FIRE_TV_EDITION }

    /** Which menus a receiver's brand ([Equipment]) has; null: the general wording. */
    fun receiverMaker(brand: String?): ReceiverMaker? = when (brand) {
        "Denon", "Marantz" -> ReceiverMaker.DENON
        "Yamaha" -> ReceiverMaker.YAMAHA
        "Onkyo", "Pioneer", "Integra" -> ReceiverMaker.ONKYO
        "Sony" -> ReceiverMaker.SONY
        else -> null
    }

    /** Which menus a TV's brand ([Equipment]) has; null: the general wording. */
    fun tvMaker(brand: String?): TvMaker? = when (brand) {
        "LG" -> TvMaker.LG
        "Samsung" -> TvMaker.SAMSUNG
        "Sony" -> TvMaker.SONY
        // Toshiba and Insignia's Fire TV sets: each input has an HDMI Input Mode.
        "Toshiba", "Insignia" -> TvMaker.FIRE_TV_EDITION
        "Hisense" -> TvMaker.HISENSE
        "TCL" -> TvMaker.TCL
        else -> null
    }

    /** HDR the box isn't offered, which the TV may have switched off for the input: asked about, as only its packaging or manual can say. */
    enum class Missing { HDR, DOLBY_VISION }

    /** What to ask about, from what the screen tells the box it takes ([hdr]); null when nothing is missing or the box can't tell. */
    fun missing(hdr: Set<String>?): Missing? = when {
        hdr == null || "DOVI" in hdr -> null
        hdr.isEmpty() -> Missing.HDR
        else -> Missing.DOLBY_VISION
    }

    /** "Does your TV support Dolby Vision?": how to tell a feature switched off from one the TV hasn't got. */
    private fun question(missing: Missing, throughReceiver: Boolean) = GuideStep(
        if (missing == Missing.HDR) words("wguide_ask_hdr") else words("wguide_ask_dolby_vision"),
        listOf(
            if (missing == Missing.HDR) words("wguide_ask_hdr_detail") else words("wguide_ask_dolby_vision_detail"),
            if (throughReceiver) words("wguide_ask_fix_receiver") else words("wguide_ask_fix"),
        ).joined(),
    )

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

    /** The steps for [wiring]. [earc]: whether sound back over the TV is eARC (null: not known). [missing]: HDR to ask about ([WiringGuide.missing]). */
    fun steps(wiring: Wiring, receiver: ReceiverMaker? = null, tv: TvMaker? = null, earc: Boolean? = null, missing: Missing? = null): List<GuideStep> = when (wiring) {
        Wiring.TV -> listOfNotNull(
            tvInput(tv, false),
            CABLE.copy(detail = listOf(CABLE.detail, words("wguide_cable_box_tv")).joined()),
            RESTART,
            missing?.let { question(it, throughReceiver = wiring == Wiring.RECEIVER_THEN_TV) },
        )
        Wiring.RECEIVER_THEN_TV -> listOfNotNull(
            receiverHdr(receiver),
            tvInput(tv, true),
            CABLE.copy(detail = listOf(CABLE.detail, words("wguide_cable_receiver_tv")).joined()),
            RESTART,
            missing?.let { question(it, throughReceiver = wiring == Wiring.RECEIVER_THEN_TV) },
            GuideStep(
                words("wguide_still_no_hdr"),
                words("wguide_still_no_hdr_detail"),
            ),
        )
        Wiring.TV_THEN_RECEIVER -> listOfNotNull(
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
            missing?.let { question(it, throughReceiver = wiring == Wiring.RECEIVER_THEN_TV) },
        )
    }
}
