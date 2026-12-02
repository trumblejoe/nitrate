package dev.nitrate.mobile.ui

/** A button pressed in the system's media controls or on the keyboard's media keys. */
enum class MediaButton { PLAY, PAUSE, STOP, NEXT, PREVIOUS, FAST_FORWARD, REWIND }

/** What the system's media controls show: the title, a second line (never an episode's name), playing or paused, and which buttons work. */
data class MediaShown(val title: String, val subtitle: String?, val playing: Boolean, val canNext: Boolean, val canPrevious: Boolean)

/**
 * The system's media controls (Windows' media overlay, which the keyboard's media keys reach):
 * :desktop registers Windows' own ([DesktopMediaControls.system]); elsewhere there are none and
 * nothing is shown. Buttons pressed come back through [DesktopMediaControls.pressed].
 */
interface SystemMediaControls {
    fun show(shown: MediaShown)
    fun clear()
}

object DesktopMediaControls {
    @Volatile var system: SystemMediaControls? = null

    /** The player on screen takes the buttons; null with nothing playing. */
    @Volatile var handler: ((MediaButton) -> Unit)? = null

    /** From the system (any thread): handed to the player on the UI thread. */
    fun pressed(button: MediaButton) {
        val h = handler ?: return
        javax.swing.SwingUtilities.invokeLater { h(button) }
    }

    /** What the player shows now: the series or film name, and "S1:E5" for an episode (no name: no spoilers). */
    fun shown(item: dev.nitrate.core.model.MediaItem, playing: Boolean, canNext: Boolean): MediaShown =
        MediaShown(
            item.displayTitle,
            if (item.isEpisode) "S${item.seasonNumber ?: "?"}:E${item.indexNumber ?: "?"}" else item.productionYear?.toString(),
            playing, canNext, canPrevious = false,
        )
}
