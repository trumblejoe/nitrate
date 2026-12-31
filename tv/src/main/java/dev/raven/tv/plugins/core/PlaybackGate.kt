package dev.raven.tv.plugins.core

import dev.raven.core.words.Words
import dev.raven.android.words.text
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import dev.raven.core.model.MediaItem
import dev.raven.core.plugins.GuardAction
import dev.raven.core.plugins.GuardDecision
import dev.raven.core.plugins.PluginRegistry
import androidx.compose.ui.platform.LocalContext
import dev.raven.tv.ui.lists.TakeFocus
import dev.raven.tv.R

/**
 * Runs enabled playback guards (see [PluginRegistry.checkBeforePlay]) before playback and asks
 * the user when one objects. A "play instead" choice is not checked again.
 */
@Stable
class PlaybackGate(
    private val registry: PluginRegistry,
    private val scope: CoroutineScope,
    private val start: suspend (item: MediaItem, fromStart: Boolean, startMs: Long?) -> Unit,
    /** Where a play from a group's card starts: that group's own resume point, or 0 for the start; null otherwise (`AppContainer.groupStartMs`). */
    private val groupStart: (dev.raven.core.partners.PlayOrigin?, MediaItem) -> Long? = { _, _ -> null },
    /** A play turned down or that couldn't start (`AppContainer.playTurnedDown`). */
    private val turnedDown: (MediaItem) -> Unit = {},
    /** The lock on grown-up titles, asked before any guard (`FamilyLock.mayPlay`): false leaves it unplayed. */
    private val unlock: suspend (MediaItem) -> Boolean = { true },
    /** The episode Play on a show's or season's card plays (`AppContainer.episodeToPlay`: a show's rewatch included). */
    private val episodeOf: suspend (MediaItem) -> MediaItem? = { dev.raven.core.playback.PlayTargets.episodeFor(registry.host.server, it) },
    /** For the on-screen words of the "could not start" question. */
    private val context: android.content.Context? = null,
    /** Shows at once that a video is about to play, while the checks run (`RollingOn.open`), naming the title; its second argument is run when Back gives the play up. */
    private val cover: (item: MediaItem, onGivenUp: () -> Unit, play: () -> Job?) -> Job? = { _, _, play -> play() },
    /** Waits until [cover]'s page is on screen (`RollingOn.shown`), so quick checks never replace it unseen. */
    private val covered: suspend () -> Unit = {},
    /** What will play, unless a check objects, when Play was pressed, and where from (null: its resume point): what the player needs is asked for now (`PlayAhead.begin`). */
    private val ahead: (MediaItem, Long, Long?) -> Unit = { _, _, _ -> },
    /** How long the play waited for each check, for the playback log (`PlayAhead.waited`). */
    private val waited: (item: MediaItem, what: String, ms: Long) -> Unit = { _, _, _ -> },
) {
    internal var pending by mutableStateOf<Pair<GuardDecision.Ask, CompletableDeferred<GuardAction>>?>(null)
        private set
    var checking by mutableStateOf(false)
        private set

    /**
     * Plays [item] (from the start, resuming, or from [startMs]) once the guards agree. [origin]:
     * where it's played from (null: a watch group's card by [MediaItem.watchGroupId], else
     * elsewhere), told to the guards, which hand it on to the player.
     * The job ends once it has opened or come to nothing (null: another play is still being checked).
     */
    fun play(item: MediaItem, fromStart: Boolean = false, startMs: Long? = null, origin: dev.raven.core.partners.PlayOrigin? = null): Job? {
        if (checking) return null
        if (!dev.raven.core.playback.PlayTargets.opensPlayer(item)) return check(item, fromStart, startMs, origin)
        val plays = arrayOf(item)
        return cover(item, { turnedDown(plays[0]) }) { check(item, fromStart, startMs, origin) { plays[0] = it } }
    }

    /** [play]'s checks, then the play itself. [plays] hears which title it is, once known and unlocked. */
    private fun check(item: MediaItem, fromStart: Boolean, startMs: Long?, origin: dev.raven.core.partners.PlayOrigin?, plays: ((MediaItem) -> Unit)? = null): Job {
        checking = true
        val pressed = dev.raven.android.nowMs()
        return scope.launch {
            if (plays != null) covered()
            val from = origin ?: dev.raven.core.partners.PlayOrigin.of(item).takeIf { it is dev.raven.core.partners.PlayOrigin.GroupCard }
            // A show or season on a card: its next episode (else its first) is what plays.
            val item = if (dev.raven.core.playback.PlayTargets.needsEpisode(item)) {
                episodeOf(item) ?: return@launch
            } else item
            // Locked here: the parent PIN first, before any guard asks anything.
            if (!runCatching { unlock(item) }.getOrDefault(false)) { turnedDown(item); return@launch }
            plays?.let { it(item); ahead(item, pressed, startMs ?: 0L.takeIf { fromStart }) }
            val action = registry.checkBeforePlay(item, from, took = { what, ms -> waited(item, what, ms) }) { ask ->
                val answer = CompletableDeferred<GuardAction>()
                pending = ask to answer
                answer.await().also { pending = null }
            }
            // Given up meanwhile (Back): a guard may have swallowed it.
            ensureActive()
            // From a group's card: the group's own resume point (or the start), never the solo one.
            // Said for every play (a playlist's card starts a sitting even from the start); used when no place was given.
            val placed = groupStart(from, item)
            val fromGroup = if (fromStart || startMs != null) null else placed
            @Suppress("NAME_SHADOWING") val fromStart = fromStart || fromGroup == 0L
            @Suppress("NAME_SHADOWING") val startMs = startMs ?: fromGroup?.takeIf { it > 0 }
            when (action) {
                GuardAction.PlayAnyway -> start(item, fromStart, startMs)
                GuardAction.Cancel -> turnedDown(item)
                is GuardAction.PlayInstead -> {
                    // From a playlist: a sitting of it, from where that one was left there.
                    val at = if (action.item.playlistId != null) groupStart(null, action.item) else null
                    start(action.item, at == 0L, at?.takeIf { it > 0 })
                }
                is GuardAction.MarkWatchedThenPlay -> {
                    action.itemIds.forEach { id -> runCatching { registry.host.server.setPlayed(id, true) } }
                    start(item, fromStart, startMs)
                }
                is GuardAction.RunThenPlay -> {
                    val failed = runCatching { action.run() }.exceptionOrNull()
                    if (failed == null || action.playIfFailed) start(item, fromStart, startMs)
                    else {
                        // Said, not just closed: why it couldn't start.
                        turnedDown(item)
                        val ok = CompletableDeferred<GuardAction>()
                        pending = GuardDecision.Ask(Words.plain(context?.getString(R.string.playback_gate_could_not_start).orEmpty()), Words.plain(failed.message ?: context?.getString(R.string.playback_gate_went_wrong).orEmpty()),
                            listOf(dev.raven.core.plugins.GuardChoice(Words.plain(context?.getString(R.string.playback_gate_ok).orEmpty()), GuardAction.Cancel))) to ok
                        ok.await().also { pending = null }
                    }
                }
            }
        }.also { it.invokeOnCompletion { checking = false; pending = null } }
    }

    /** Queues [items] (a playlist's or collection's, shuffled) with [play] once the guards agree, less any they and the user leave out. */
    fun shuffle(items: List<MediaItem>, play: (List<MediaItem>) -> Unit) {
        if (checking) return
        checking = true
        scope.launch {
            val left = registry.checkBeforeShuffle(items) { ask ->
                val answer = CompletableDeferred<GuardAction>()
                pending = ask to answer
                answer.await().also { pending = null }
            }
            ensureActive()
            if (!left.isNullOrEmpty()) play(left)
        }.invokeOnCompletion { checking = false; pending = null }
    }

    internal fun answer(action: GuardAction) {
        pending?.second?.complete(action)
    }
}

@Composable
fun rememberPlaybackGate(
    registry: PluginRegistry,
    groupStart: (dev.raven.core.partners.PlayOrigin?, MediaItem) -> Long? = { _, _ -> null },
    turnedDown: (MediaItem) -> Unit = {},
    unlock: suspend (MediaItem) -> Boolean = { true },
    episodeOf: suspend (MediaItem) -> MediaItem? = { dev.raven.core.playback.PlayTargets.episodeFor(registry.host.server, it) },
    cover: (item: MediaItem, onGivenUp: () -> Unit, play: () -> Job?) -> Job? = { _, _, play -> play() },
    covered: suspend () -> Unit = {},
    ahead: (MediaItem, Long, Long?) -> Unit = { _, _, _ -> },
    waited: (MediaItem, String, Long) -> Unit = { _, _, _ -> },
    start: suspend (MediaItem, Boolean, Long?) -> Unit,
): PlaybackGate {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    return remember(registry) { PlaybackGate(registry, scope, start, groupStart, turnedDown, unlock, episodeOf, context, cover, covered, ahead, waited) }
}

/** Shows a guard's question when there is one. Place once, near the root. */
@Composable
fun PlaybackGateDialog(gate: PlaybackGate) {
    val (ask, _) = gate.pending ?: return
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = { gate.answer(GuardAction.Cancel) }) {
        Column(
            Modifier.width(560.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(16.dp)).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(ask.title.text(), style = MaterialTheme.typography.headlineSmall)
            Text(ask.message.text(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 10.dp))
            ask.choices.forEachIndexed { i, choice ->
                ListItem(
                    selected = false,
                    onClick = { gate.answer(choice.action) },
                    headlineContent = { Text(choice.label.text()) },
                    modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
                )
            }
        }
    }
    // The dialog's window comes up a frame later: focus its first choice once it's there (a refusal's only choice, OK).
    TakeFocus(first, ask)
}
