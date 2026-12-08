package dev.nitrate.core.playback

import dev.nitrate.core.words.Words
import dev.nitrate.core.words.words
import kotlinx.serialization.Serializable

/** How a 3D video packs its two views, as Jellyfin reports it (`Video3DFormat`). */
@Serializable
enum class Video3D(val label: Words) {
    /** Two views squeezed side by side into one normal-width frame. */
    HALF_SIDE_BY_SIDE(words("threed_d_side_side")),
    /** Two full-width views side by side (a double-width frame). */
    FULL_SIDE_BY_SIDE(words("threed_d_side_side_full")),
    HALF_TOP_AND_BOTTOM(words("threed_d_top_bottom")),
    FULL_TOP_AND_BOTTOM(words("threed_d_top_bottom_full")),
    /** Blu-ray 3D: a normal 2D picture plus a second view players without MVC skip. */
    MVC(words("threed_d_blu_ray_mvc"));

    companion object {
        fun fromJellyfin(value: String?): Video3D? = when (value) {
            "HalfSideBySide" -> HALF_SIDE_BY_SIDE
            "FullSideBySide" -> FULL_SIDE_BY_SIDE
            "HalfTopAndBottom" -> HALF_TOP_AND_BOTTOM
            "FullTopAndBottom" -> FULL_TOP_AND_BOTTOM
            "MVC" -> MVC
            else -> null
        }
    }
}

/** What to do with side-by-side and top-and-bottom 3D. Per device. */
@Serializable
enum class ThreeDMode(val label: Words, val detail: Words) {
    TWO_D(words("threed_show_d"), words("threed_one_eye_s_view")),
    AS_FILE(words("threed_file"), words("threed_both_views_recorded_tv")),
}

/**
 * The part of the frame to show for 3D in 2D: one eye's view, as a crop in normalised device
 * coordinates (-1..1, y up), and the stretch that gives it its proper shape back.
 */
data class ThreeDView(val left: Float, val right: Float, val bottom: Float, val top: Float, val scaleX: Float, val scaleY: Float)

object ThreeD {
    /** The view to show for [format] in [mode], or null to show the frame as it is. */
    fun view(format: Video3D?, mode: ThreeDMode): ThreeDView? {
        if (mode == ThreeDMode.AS_FILE) return null
        return when (format) {
            // The left eye: the left half of the frame (the top half for top and bottom).
            Video3D.HALF_SIDE_BY_SIDE -> ThreeDView(-1f, 0f, -1f, 1f, scaleX = 2f, scaleY = 1f)
            Video3D.FULL_SIDE_BY_SIDE -> ThreeDView(-1f, 0f, -1f, 1f, scaleX = 1f, scaleY = 1f)
            Video3D.HALF_TOP_AND_BOTTOM -> ThreeDView(-1f, 1f, 0f, 1f, scaleX = 1f, scaleY = 2f)
            Video3D.FULL_TOP_AND_BOTTOM -> ThreeDView(-1f, 1f, 0f, 1f, scaleX = 1f, scaleY = 1f)
            // MVC already plays as its 2D picture; nothing else needs changing.
            Video3D.MVC, null -> null
        }
    }
}
