package dev.nitrate.android.viewmodel

import dev.nitrate.android.words.string
import dev.nitrate.android.words.said
import dev.nitrate.core.words.words
import dev.nitrate.android.nowMs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.nitrate.core.MediaServer
import dev.nitrate.core.channels.ChannelGuide
import dev.nitrate.core.channels.HouseChannel
import dev.nitrate.core.livetv.Guide
import dev.nitrate.core.model.MediaItem
import dev.nitrate.core.partners.GroupWatchSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class ChannelsState(
    /** Each channel with its programs in the window; null until loaded. */
    val guides: List<ChannelGuide>? = null,
    val windowStartMs: Long = 0,
    val nowMs: Long = 0,
    val error: String? = null,
    val message: String? = null,
    /** The Companion can tune a group in to a channel together ([GroupWatchSession.CHANNEL_FEATURE]). */
    val withGroups: Boolean = false,
    /** Channels the user's groups are watching live now, without them. */
    val live: List<GroupWatchSession> = emptyList(),
    /** Whether the Companion makes channels by itself (null: not known, or it can't). */
    val automatic: Boolean? = null,
    /** They're being made or removed. */
    val changing: Boolean = false,
)

/**
 * The household's channels (Nitrate Companion): a shared guide, moved by half hours, and tuning
 * in, which gives the program on now from its start and what follows in order, to play as a queue.
 * Nothing is streamed until the queue plays.
 */
class ChannelsViewModel(private val server: MediaServer, private val now: () -> Long = ::nowMs) : ViewModel() {
    private val _state = MutableStateFlow(ChannelsState(windowStartMs = Guide.windowStart(now()), nowMs = now()))
    val state: StateFlow<ChannelsState> = _state

    init {
        refresh()
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Channels")) {
            while (isActive) {
                delay(30_000)
                _state.update { it.copy(nowMs = now()) }
            }
        }
    }

    /** The page is shown (again): the guide, and who's watching. */
    fun shown() {
        refresh()
        lookForGroups()
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Channels")) {
            val on = runCatching { server.automaticChannels() }.getOrNull()
            _state.update { it.copy(automatic = on) }
        }
    }

    /** Has the Companion make channels from collections and playlists, or removes those it made (admins). */
    fun setAutomatic(on: Boolean) {
        if (_state.value.changing) return
        _state.update { it.copy(changing = true, message = null) }
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Channels")) {
            runCatching { server.setAutomaticChannels(on) }
                .onSuccess { _state.update { it.copy(automatic = on, changing = false) }; refresh() }
                .onFailure { e ->
                    val said = e.said() ?: words("channels_automatic_failed").string()
                    _state.update { it.copy(changing = false, message = said) }
                }
        }
    }

    fun refresh() {
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Channels")) {
            val s = _state.value
            runCatching { server.channelGuide(s.windowStartMs, s.windowStartMs + WINDOW_MS) }
                .onSuccess { g -> _state.update { it.copy(guides = g, error = null, nowMs = now()) } }
                .onFailure { e -> val why = e.said() ?: words("channels_failed_to_load").string(); _state.update { it.copy(guides = it.guides ?: emptyList(), error = why) } }
        }
    }

    /** Which channels the user's groups are watching live, to join from the guide. */
    private fun lookForGroups() {
        viewModelScope.launch(dev.nitrate.core.diagnostics.QueryOrigin("Channels")) {
            val can = runCatching { server.companion() }.getOrNull()?.features?.contains(GroupWatchSession.CHANNEL_FEATURE) == true
            val live = if (can) runCatching { server.watchSessions() }.getOrDefault(emptyList()).filter { it.channelId != null && it.live && !it.joined } else emptyList()
            _state.update { it.copy(withGroups = can, live = live) }
        }
    }

    /** Says [text] on the page (null: nothing). */
    fun say(text: String?) = _state.update { it.copy(message = text) }

    /** Moves the guide by [slots] half hours (never before the current half hour). */
    fun shift(slots: Int) {
        val earliest = Guide.windowStart(now())
        _state.update { it.copy(windowStartMs = maxOf(earliest, it.windowStartMs + slots * Guide.SLOT_MS)) }
        refresh()
    }

    /**
     * Tunes in, now or to the program at [fromMs]: the ids to play as a queue (each from its start), or null
     * with a message when nothing on the channel can be watched then.
     */
    suspend fun tune(channel: HouseChannel, fromMs: Long? = null): List<String>? = runCatching { server.tuneChannel(channel.id, fromMs = fromMs) }
        .fold(
            onSuccess = { programs ->
                programs.map { it.itemId }.ifEmpty {
                    val said = words("channel_nothing_to_watch", channel.shownName).string()
                    _state.update { it.copy(message = said) }
                    null
                }
            },
            onFailure = { e ->
                val said = words("channel_tune_failed", e.said() ?: words("server_no_response").string()).string()
                _state.update { it.copy(message = said) }
                null
            },
        )

    fun clearMessage() = _state.update { it.copy(message = null) }

    companion object {
        /** Three hours of guide. */
        const val WINDOW_MS = 3 * 60 * 60_000L

        /** Things that can go in a lineup, for the editor: shows, movies and collections matching [query]. */
        suspend fun findSources(server: MediaServer, query: String): List<MediaItem> {
            if (query.isBlank()) return emptyList()
            val r = server.search(query.trim())
            return r.shows + r.movies + r.collections
        }
    }
}
