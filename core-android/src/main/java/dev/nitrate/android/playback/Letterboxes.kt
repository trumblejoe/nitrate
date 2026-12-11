package dev.nitrate.android.playback

import dev.nitrate.core.playback.Letterbox

/**
 * The black bars inside what's playing, known before its frames say so: measured by the server
 * (the Companion's nightly read, `bars`), found earlier on this device (remembered while the app
 * runs), or, for an episode nothing is known of yet, its show's last (a show keeps its shape). The
 * player's [SubtitlePlacement] starts from [current] and keeps checking the frames.
 */
internal object Letterboxes {
    /** What's known for one title: [letterbox] (0 and 0: no bars), and whether the server measured it. */
    data class Hint(val itemId: String, val letterbox: Letterbox, val fromServer: Boolean, val fromShow: Boolean = false)

    private const val KEPT = 400
    private val byItem = object : LinkedHashMap<String, Hint>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Hint>?) = size > KEPT
    }
    private val byShow = HashMap<String, Letterbox>()
    private val listeners = mutableListOf<() -> Unit>()
    private var itemId: String? = null
    private var showId: String? = null

    /** The title playing now, if any. */
    @get:Synchronized val playingId: String? get() = itemId

    /** What's known for the title playing now. */
    @get:Synchronized val current: Hint?
        get() {
            val id = itemId ?: return null
            byItem[id]?.let { return it }
            val show = showId?.let { byShow[it] } ?: return null
            return Hint(id, show, fromServer = false, fromShow = true)
        }

    /** [itemId] (of show [seriesId]) starts playing. */
    fun playing(itemId: String, seriesId: String?) {
        synchronized(this) {
            if (this.itemId == itemId) return
            this.itemId = itemId
            showId = seriesId
        }
        changed()
    }

    /** The server's measurement for [itemId]: wins over anything found here. */
    fun fromServer(itemId: String, letterbox: Letterbox) = keep(Hint(itemId, letterbox, fromServer = true))

    /** What this device found in [itemId]'s frames; never replaces the server's measurement. */
    fun found(itemId: String, letterbox: Letterbox) {
        synchronized(this) { if (byItem[itemId]?.fromServer == true) return }
        keep(Hint(itemId, letterbox, fromServer = false))
    }

    private fun keep(hint: Hint) {
        val now = synchronized(this) {
            if (byItem[hint.itemId] == hint) return
            byItem[hint.itemId] = hint
            if (hint.itemId == itemId) showId?.let { byShow[it] = hint.letterbox }
            hint.itemId == itemId
        }
        if (now) changed()
    }

    fun listen(listener: () -> Unit) = synchronized(this) { listeners += listener }

    fun stopListening(listener: () -> Unit) = synchronized(this) { listeners -= listener }

    private fun changed() = synchronized(this) { listeners.toList() }.forEach { it() }
}
