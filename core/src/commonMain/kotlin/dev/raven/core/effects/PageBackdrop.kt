package dev.raven.core.effects

import dev.raven.core.words.Words
import dev.raven.core.words.words
import kotlinx.serialization.Serializable

/**
 * What a TV page draws behind everything (under its theme, if it has one): the focused title's
 * picture (as always), a colour taken from that picture (as a gradient or flat), or a fixed gradient
 * or colour of the user's choosing. Colours are ARGB.
 */
@Serializable
enum class PageBackdrop(val label: Words, val detail: Words, val kind: Kind, val colors: List<Long> = emptyList()) {
    /** The title's picture, plain behind lists laid out posters first: kept only where a page has it instead of every page's. */
    AUTOMATIC(words("bd_automatic"), words("bd_automatic_detail"), Kind.ARTWORK),
    ARTWORK(words("bd_title_s_picture"), words("bd_focused_title_s_artwork"), Kind.ARTWORK),
    SMART_GRADIENT(words("bd_smart_gradient"), words("bd_gradient_focused_title_s"), Kind.SMART_GRADIENT),
    SMART_COLOUR(words("bd_smart_colour"), words("bd_flat_colour_taken_from"), Kind.SMART_COLOUR),
    MIDNIGHT(words("bd_midnight"), words("bd_deep_blue_into_black"), Kind.GRADIENT, listOf(0xFF0B1A3A, 0xFF02040A)),
    SUNSET(words("bd_sunset"), words("bd_amber_rose_violet"), Kind.GRADIENT, listOf(0xFF3A1606, 0xFF4A1230, 0xFF140A2A)),
    OCEAN(words("bd_ocean"), words("bd_teal_into_navy"), Kind.GRADIENT, listOf(0xFF063A40, 0xFF061A33)),
    FOREST(words("bd_forest"), words("bd_moss_into_night_green"), Kind.GRADIENT, listOf(0xFF1C3315, 0xFF061208)),
    EMBER(words("bd_ember"), words("bd_dark_red_into_black"), Kind.GRADIENT, listOf(0xFF3D0E06, 0xFF0A0303)),
    AURORA(words("bd_aurora"), words("bd_green_violet_light"), Kind.GRADIENT, listOf(0xFF07322A, 0xFF1A1040, 0xFF050510)),
    CHARCOAL(words("bd_charcoal"), words("bd_flat_dark_grey"), Kind.SOLID, listOf(0xFF1A1B1F)),
    NAVY(words("bd_navy"), words("bd_flat_dark_blue"), Kind.SOLID, listOf(0xFF0C1630)),
    PLUM(words("bd_plum"), words("bd_flat_dark_purple"), Kind.SOLID, listOf(0xFF22102A)),
    BLACK(words("bd_black"), words("bd_pure_black_oled_screens"), Kind.SOLID, listOf(0xFF000000));

    enum class Kind { ARTWORK, SMART_GRADIENT, SMART_COLOUR, GRADIENT, SOLID }

    /** Whether it follows the focused title (and so needs its picture). */
    val followsTitle get() = kind == Kind.ARTWORK || kind == Kind.SMART_GRADIENT || kind == Kind.SMART_COLOUR

    companion object {
        /** A picked colour made dark enough to sit behind white text, keeping its hue: ARGB. */
        fun darkened(argb: Long, keep: Float = 0.38f): Long {
            val r = ((argb shr 16) and 0xFF) * keep
            val g = ((argb shr 8) and 0xFF) * keep
            val b = (argb and 0xFF) * keep
            return (0xFFL shl 24) or (r.toLong() shl 16) or (g.toLong() shl 8) or b.toLong()
        }
    }
}
