package dev.nitrate.core.writing

/**
 * A pointer a TV remote's arrows move over a web page: slow at first, for landing on a small button, faster the
 * longer an arrow is held. What it can't move because it's at an edge scrolls the page instead. In dp.
 */
object RemotePointer {
    data class Moved(val x: Float, val y: Float, /** Past the edge: right and down are positive. */ val overX: Float, val overY: Float)

    /** A single press, before the arrow counts as held. */
    const val NUDGE = 10f

    /** dp a second after an arrow has been held for [heldMs]. */
    fun speed(heldMs: Long): Float = SLOW + (FAST - SLOW) * (heldMs.toFloat() / RAMP_MS).coerceIn(0f, 1f)

    fun move(x: Float, y: Float, dx: Float, dy: Float, width: Float, height: Float): Moved {
        val toX = (x + dx).coerceIn(0f, maxOf(0f, width - 1))
        val toY = (y + dy).coerceIn(0f, maxOf(0f, height - 1))
        return Moved(toX, toY, x + dx - toX, y + dy - toY)
    }

    private const val SLOW = 140f
    private const val FAST = 900f
    private const val RAMP_MS = 1_200f
}

/**
 * Which devices are keyboards, so that their arrows move the writer's cursor, and which are remotes, whose arrows
 * move the pointer. Some remotes say they are full keyboards, so what a device has sent counts for more: only a
 * remote sends the round OK button, only a keyboard letters.
 */
class RemoteOrKeyboard {
    private val known = mutableMapOf<Int, Boolean>()

    /** Whether [device] is a keyboard; [saysKeyboard] is what the system says of it. */
    fun isKeyboard(device: Int, saysKeyboard: Boolean, okButton: Boolean, letter: Boolean): Boolean {
        if (okButton) known[device] = false else if (letter && known[device] == null) known[device] = true
        return known[device] ?: saysKeyboard
    }
}
