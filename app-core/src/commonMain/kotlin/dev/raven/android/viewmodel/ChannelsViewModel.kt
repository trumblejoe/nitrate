package dev.raven.android.viewmodel

import dev.raven.android.words.string
import dev.raven.android.words.said
import dev.raven.core.words.words
import dev.raven.android.nowMs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.raven.core.MediaServer
import dev.raven.core.channels.ChannelGuide
import dev.raven.core.channels.ChannelPlace
import dev.raven.core.channels.ChannelPlaying
import dev.raven.core.channels.HouseChannel
import dev.raven.core.livetv.Guide
import dev.raven.core.model.MediaItem
import dev.raven.core.partners.GroupWatchSession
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
    /** The watch group the page is looked at with (null: alone): the guide and places are for that. */
    val groupId: String? = null,
    /** What the user has a place in on the channels, alone or with that group. */
    val places: List<ChannelPlace> = emptyList(),
    /** They're being made or removed. */
    val changing: Boolean = false,
) {
    /** What can be started over: the places on channels in the guide. */
    val startable: List<ChannelPlace> get() = places.filter { p -> guides.orEmpty().any { it.channel.id == p.channelId } }
}

/**
 * The household's channels (Raven Companion): a shared guide, moved by half hours, and tuning
 * in, which gives what to play now; what follows is asked for as it ends ([dev.raven.android.playlists.PlaylistPlaying.nextOnChannel]).
 * Each channel keeps the user's own place, alone and with each watch group ([view]).
 */
class ChannelsViewModel(private val server: MediaServer, private val now: () -> Long = ::nowMs) : ViewModel() {
    private val _state = MutableStateFlow(ChannelsState(windowStartMs = Guide.windowStart(now()), nowMs = now()))
    val state: StateFlow<ChannelsState> = _state

    init {
        refresh()
        viewModelScope.launch(dev.raven.core.diagnostics.QueryOrigin("Channels")) {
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
        viewModelScope.launch(dev.raven.core.diagnostics.QueryOrigin("Channels")) {
            val on = runCatching { server.automaticChannels() }.getOrNull()
            _state.update { it.copy(automatic = on) }
        }
    }

    /** Has the Companion make channels from the library, or removes those it made (admins). */
    fun setAutomatic(on: Boolean) {
        if (_state.value.changing) return
        _state.update { it.copy(changing = true, message = null) }
        viewModelScope.launch(dev.raven.core.diagnostics.QueryOrigin("Channels")) {
            runCatching { server.setAutomaticChannels(on) }
                .onSuccess { _state.update { it.copy(automatic = on, changing = false) }; refresh() }
                .onFailure { e ->
                    val said = e.said() ?: words("channels_automatic_failed").string()
                    _state.update { it.copy(changing = false, message = said) }
                }
        }
    }

    fun refresh() {
        viewModelScope.launch(dev.raven.core.diagnostics.QueryOrigin("Channels")) {
            val s = _state.value
            launch {
                val places = runCatching { server.channelPlaces(s.groupId) }.getOrNull() ?: return@launch
                _state.update { if (it.groupId == s.groupId) it.copy(places = places) else it }
            }
            runCatching { server.channelGuide(s.windowStartMs, s.windowStartMs + WINDOW_MS, s.groupId) }
                .onSuccess { g -> _state.update { if (it.groupId == s.groupId && it.windowStartMs == s.windowStartMs) it.copy(guides = g, error = null, nowMs = now()) else it } }
                .onFailure { e -> val why = e.said() ?: words("channels_failed_to_load").string(); _state.update { it.copy(guides = it.guides ?: emptyList(), error = why) } }
        }
    }

    /** Looks at the channels as watched with [groupId], or alone (null). */
    fun view(groupId: String?) {
        if (_state.value.groupId == groupId) return
        _state.update { it.copy(groupId = groupId, places = emptyList()) }
        refresh()
    }

    /** Starts [place] from its beginning on its channel, alone or with the group chosen; nowhere else. */
    fun startOver(place: ChannelPlace) {
        val group = _state.value.groupId
        viewModelScope.launch(dev.raven.core.diagnostics.QueryOrigin("Channels")) {
            val said = runCatching { server.startChannelOver(place.channelId, place.itemId, group) }.fold(
                onSuccess = { words("channel_started_over", place.shownTitle, channelName(place)).string() },
                onFailure = { e -> e.said() ?: words("channel_start_over_failed").string() },
            )
            _state.update { it.copy(message = said) }
            refresh()
        }
    }

    /** The name of the channel [place] is on. */
    fun channelName(place: ChannelPlace): dev.raven.core.words.Words =
        _state.value.guides.orEmpty().firstOrNull { it.channel.id == place.channelId }?.channel?.shownName ?: dev.raven.core.words.Words.plain("")

    /** Which channels the user's groups are watching live, to join from the guide. */
    private fun lookForGroups() {
        viewModelScope.launch(dev.raven.core.diagnostics.QueryOrigin("Channels")) {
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
     * Tunes in, now or to the program at [fromMs]: what to play (from its start), or null
     * with a message when nothing on the channel can be watched then.
     */
    suspend fun tune(channel: HouseChannel, fromMs: Long? = null): ChannelPlaying? = runCatching { server.tuneChannel(channel.id, fromMs = fromMs) }
        .fold(
            onSuccess = { p ->
                if (p != null) return@fold ChannelPlaying(channel.id, p.startMs, p.itemId)
                val said = words("channel_nothing_to_watch", channel.shownName).string()
                _state.update { it.copy(message = said) }
                null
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
