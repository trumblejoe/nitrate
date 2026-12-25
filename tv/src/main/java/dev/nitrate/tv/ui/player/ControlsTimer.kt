package dev.nitrate.tv.ui.player

internal const val CONTROLS_TIMEOUT_MS = 5_000L

/**
 * When the player's controls hide by themselves: 5 seconds after they were last used. A list or panel open over them counts
 * as using them (its keys go to its own window and are never seen here); else one open for longer than that left them due to
 * hide the moment it closed, and focus came back on play/pause instead of the button that opened it.
 */
internal class ControlsTimer(private val now: () -> Long = System::currentTimeMillis) {
    private var used = now()

    fun touched() { used = now() }

    /** Asked as the clock ticks: whether they have been left alone long enough. */
    fun over(listOpen: Boolean): Boolean {
        if (listOpen) touched()
        return now() - used > CONTROLS_TIMEOUT_MS
    }
}
