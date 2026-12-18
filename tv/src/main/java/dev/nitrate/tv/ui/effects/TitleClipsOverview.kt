package dev.nitrate.tv.ui.effects

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import coil3.compose.AsyncImage
import dev.nitrate.core.themes.TitleClipItem
import dev.nitrate.core.themes.TitleClipItemKind
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.viewinterop.AndroidView
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.Moments
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.TitleClipDetail
import dev.nitrate.core.themes.TitleClipLine
import dev.nitrate.core.themes.TitleClipsOverview
import dev.nitrate.core.themes.TitleClipTier
import dev.nitrate.tv.R
import kotlinx.coroutines.launch

/** Which titles the overview lists. */
internal enum class TitleClipsShown { ALL, WITH_CLIPS, LEFT_OUT, OFF }

/** Whether [line] is listed under [shown]. */
internal fun TitleClipsShown.lists(line: TitleClipLine): Boolean = when (this) {
    TitleClipsShown.ALL -> true
    TitleClipsShown.WITH_CLIPS -> line.opening == OpeningStatus.READY || line.moments > 0
    TitleClipsShown.LEFT_OUT -> line.opening == OpeningStatus.KEPT_OUT || line.moment == OpeningStatus.KEPT_OUT
    TitleClipsShown.OFF -> line.off
}

/**
 * Clips and cutouts' "Titles on the server": how many titles have a clip and the server's hours, and
 * (opened) every show and film with its opening, moment and cutouts, filtered by kind; choosing one
 * opens [TitleClipPanel]. Asked of the server while this is on screen, and again after a change.
 */
@Composable
internal fun TitleClipsOverview(container: AppContainer) {
    var asked by remember { mutableIntStateOf(0) }
    var report by remember { mutableStateOf<Result<TitleClipsOverview?>?>(null) }
    LaunchedEffect(asked) { report = runCatching { container.server.titleClips() } }
    var open by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(TitleClipsShown.ALL) }
    var chosen by remember { mutableStateOf<String?>(null) }
    val r = report
    val overview = r?.getOrNull()
    val anyOn = overview != null && (overview.cutoutsOn || overview.openingsOn || overview.momentsOn)
    val summary = when {
        r == null -> stringResource(R.string.title_clips_asking)
        r.isFailure -> stringResource(R.string.title_clips_unreachable)
        overview == null -> stringResource(R.string.title_clips_no_companion)
        !anyOn -> stringResource(R.string.title_clips_all_off)
        else -> stringResource(R.string.title_clips_summary, overview.withClips, overview.titles.size, overview.startHour, overview.endHour)
    }
    val titles = overview?.takeIf { anyOn }?.titles.orEmpty()
    ListItem(
        selected = false, onClick = { if (titles.isNotEmpty()) open = true },
        headlineContent = { Text(stringResource(R.string.title_clips_title)) },
        supportingContent = { Text(summary) },
        trailingContent = { if (titles.isNotEmpty()) Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
    )
    if (open) {
        val first = remember { FocusRequester() }
        dev.nitrate.tv.ui.lists.TvPanel({ open = false }, width = 680) {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item { Text(stringResource(R.string.title_clips_title), style = MaterialTheme.typography.headlineSmall) }
                item { Text(summary, style = MaterialTheme.typography.bodyMedium) }
                item(key = "shown") {
                    Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TitleClipsShown.entries.forEach { s ->
                            FilterChip(
                                selected = shown == s, onClick = { shown = s },
                                modifier = if (s == TitleClipsShown.ALL) Modifier.focusRequester(first) else Modifier,
                            ) { Text(stringResource(shownName(s))) }
                        }
                    }
                }
                val listed = titles.filter { shown.lists(it) }
                if (listed.isEmpty()) item { Text(stringResource(R.string.title_clips_none_listed), style = MaterialTheme.typography.bodyMedium) }
                items(listed, key = { it.id }) { line ->
                    ListItem(
                        selected = false, onClick = { chosen = line.id },
                        headlineContent = { Text(line.name) },
                        supportingContent = { TitleClipLineText(line, overview!!) },
                        trailingContent = { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) },
                    )
                }
            }
        }
        LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    }
    chosen?.let { id -> TitleClipPanel(container, id, onDismiss = { chosen = null }, onChanged = { asked++ }) }
}

@Composable
private fun shownName(s: TitleClipsShown) = when (s) {
    TitleClipsShown.ALL -> R.string.title_clips_shown_all
    TitleClipsShown.WITH_CLIPS -> R.string.title_clips_shown_with_clips
    TitleClipsShown.LEFT_OUT -> R.string.title_clips_shown_left_out
    TitleClipsShown.OFF -> R.string.title_clips_shown_off
}

/** A title's line under its name: turned off, or its opening, moments and cutouts each on a line of their own. */
@Composable
private fun TitleClipLineText(line: TitleClipLine, overview: TitleClipsOverview) {
    Column {
        when {
            line.off -> Text(stringResource(R.string.title_clips_off_line))
            else -> {
                if (line.making) Text(stringResource(R.string.title_clips_making_line), color = dev.nitrate.tv.ui.theme.accentText())
                line.opening?.let { Text(stringResource(R.string.title_clips_opening, statusWords(it, opening = true, megabytes = null))) }
                if (line.moments > 0) Text(stringResource(R.string.title_clips_moments_ready, line.moments))
                else Text(stringResource(R.string.title_clips_moment, statusWords(line.moment, opening = false, megabytes = null)))
                if (overview.cutoutsOn) Text(stringResource(R.string.title_clips_cutouts, line.cutouts))
                line.tier?.let { Text(stringResource(R.string.title_clips_tier, tierWords(it))) }
            }
        }
    }
}

/** A clip's status in words; [megabytes] given, a ready one says its size. */
@Composable
internal fun statusWords(status: OpeningStatus, opening: Boolean, megabytes: String?): String = when (status) {
    OpeningStatus.READY -> if (megabytes != null) stringResource(R.string.openings_status_ready, megabytes) else stringResource(R.string.title_clips_ready)
    OpeningStatus.WAITING -> stringResource(R.string.openings_status_waiting)
    OpeningStatus.NONE -> if (opening) stringResource(R.string.openings_status_none) else stringResource(R.string.title_clips_moment_none)
    OpeningStatus.FAILED -> stringResource(R.string.openings_status_failed)
    OpeningStatus.KEPT_OUT -> stringResource(R.string.openings_status_kept_out)
    OpeningStatus.REMOVED -> stringResource(R.string.openings_status_removed)
    OpeningStatus.OFF -> stringResource(R.string.title_clips_kind_off)
}

/**
 * Everything made for one title ([itemId]: a show, film, season or episode), as one list: its opening,
 * its moments (the first, then a show's later ones) and its cutouts, each with where it stands and
 * why one was left out. Choosing one previews it (a clip plays, a cutout shows) with what can be done
 * to it: Remove for administrators (for everyone, until Restore), Hide for me for anyone (a clip, for
 * them alone). Administrators also have Make now, the title's switch and Restore, and see later
 * moments nobody has to have reached; anyone else sees only what they've reached, and Show my hidden
 * clips. [onChanged] after an action, so a list behind it asks again.
 */
@Composable
internal fun TitleClipPanel(container: AppContainer, itemId: String, onDismiss: () -> Unit, onChanged: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var asked by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Result<TitleClipDetail?>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf<TitleClipItem?>(null) }
    LaunchedEffect(itemId, asked) { detail = runCatching { container.server.titleClip(itemId) } }
    val first = remember { FocusRequester() }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            failed = runCatching { action() }.isFailure
            asked++
            onChanged()
        }
    }
    dev.nitrate.tv.ui.lists.TvPanel(onDismiss, width = 620) {
        val d = detail?.getOrNull()
        LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            // Until the title is in, the name holds focus, so it's never nowhere.
            item(key = "name") {
                Text(
                    d?.name ?: stringResource(R.string.title_clips_title), style = MaterialTheme.typography.headlineSmall,
                    modifier = if (d != null) Modifier else Modifier.focusRequester(first).focusable(),
                )
            }
            when {
                detail == null -> item { Text(stringResource(R.string.title_clips_asking)) }
                detail!!.isFailure -> item { Text(stringResource(R.string.title_clips_unreachable)) }
                d == null -> item { Text(stringResource(R.string.title_clips_no_companion)) }
                else -> {
                    if (failed) item { Text(stringResource(R.string.title_clips_failed), color = MaterialTheme.colorScheme.error) }
                    if (d.admin) {
                        item(key = "make") {
                            ListItem(
                                selected = false, enabled = !d.off && !d.making,
                                onClick = { act { container.server.makeTitleClipsNow(d.id); container.themeVideos.forget(d.id) } },
                                headlineContent = { Text(stringResource(if (d.making) R.string.title_clips_making_now else R.string.title_clips_make_now)) },
                                supportingContent = { Text(stringResource(R.string.title_clips_make_now_detail)) },
                                modifier = Modifier.focusRequester(first),
                            )
                        }
                        item(key = "switch") {
                            ListItem(
                                selected = false,
                                onClick = { act { container.server.setTitleClipsOff(d.id, !d.off); container.themeVideos.forget(d.id) } },
                                headlineContent = { Text(stringResource(R.string.title_clips_switch)) },
                                supportingContent = { Text(stringResource(R.string.title_clips_switch_detail)) },
                                trailingContent = { dev.nitrate.tv.ui.theme.ThemedSwitch(checked = !d.off, onCheckedChange = null) },
                            )
                        }
                        if (d.removed > 0) item(key = "restore") {
                            ListItem(
                                selected = false,
                                onClick = { act { container.server.restoreTitleClips(d.id); container.themeVideos.forget(d.id) } },
                                headlineContent = { Text(stringResource(R.string.title_clips_restore)) },
                                supportingContent = { Text(stringResource(R.string.title_clips_restore_detail, d.removed)) },
                            )
                        }
                    }
                    d.tier?.takeIf { !d.off }?.let { tier ->
                        item(key = "tier") {
                            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(R.string.title_clips_tier, tierWords(tier)))
                                if (!tier.full) Text(stringResource(R.string.title_clips_tier_partial), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (d.hidden > 0) item(key = "unhide") {
                        ListItem(
                            selected = false,
                            onClick = { act { container.server.unhideTitleClips(d.id); container.themeVideos.forget(d.id) } },
                            headlineContent = { Text(stringResource(R.string.title_clips_unhide)) },
                            supportingContent = { Text(stringResource(R.string.title_clips_unhide_detail, d.hidden)) },
                            modifier = if (d.admin) Modifier else Modifier.focusRequester(first),
                        )
                    }
                    if (d.off) {
                        item { Text(stringResource(R.string.title_clips_off_line), Modifier.padding(top = 12.dp)) }
                    } else {
                        // Without the actions, the first item takes focus.
                        val firstItem = d.items.firstOrNull().takeIf { !d.admin && d.hidden == 0 }
                        val itemModifier = { i: TitleClipItem -> if (i === firstItem) Modifier.focusRequester(first) else Modifier }
                        if (!d.film && d.openingsOn) {
                            item(key = "h-opening") { Heading(stringResource(R.string.title_clips_heading_opening)) }
                            val o = d.opening
                            if (o == null) item(key = "opening-none") { Text(stringResource(R.string.title_clips_none_made)) }
                            else item(key = "opening") { ClipLine(o, d, onClick = { looking = o }, modifier = itemModifier(o)) }
                        }
                        if (d.momentsOn) {
                            item(key = "h-moments") {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Heading(stringResource(R.string.title_clips_heading_moments))
                                    if (!d.film) Text(stringResource(R.string.title_clips_moments_detail), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            if (d.moments.isEmpty()) item(key = "moments-none") { Text(stringResource(R.string.title_clips_none_made)) }
                            items(d.moments.size, key = { "moment-$it" }) { n ->
                                val m = d.moments[n]
                                ClipLine(m, d, onClick = { looking = m }, modifier = itemModifier(m))
                            }
                        }
                        if (d.cutoutsOn) {
                            item(key = "h-cutouts") {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Heading(stringResource(R.string.title_clips_heading_cutouts))
                                    d.cutoutsSaid?.let { Text(stringResource(R.string.title_clips_cutouts_last, it), style = MaterialTheme.typography.bodySmall) }
                                    d.cutoutsProblem?.let { Text(stringResource(R.string.title_clips_cutouts_problem, it), style = MaterialTheme.typography.bodySmall) }
                                    if (d.cutouts.isEmpty()) Text(stringResource(R.string.title_clips_none_made))
                                }
                            }
                            if (d.cutouts.isNotEmpty()) item(key = "cutout-pictures") {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 6.dp)) {
                                    items(d.cutouts, key = { it.id ?: "" }) { c ->
                                        val said = itemTitle(c, d.film)
                                        androidx.tv.material3.Card(onClick = { looking = c }, modifier = itemModifier(c).size(96.dp).semantics { contentDescription = said }) {
                                            AsyncImage(c.url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        // Focus lands on the first action or item once the title is in; else on the panel's name.
        LaunchedEffect(d != null) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { first.requestFocus() }
        }
    }
    looking?.let { i ->
        val d = detail?.getOrNull() ?: return@let
        TitleClipPreview(
            container, i, d, onDismiss = { looking = null },
            onRemove = {
                looking = null
                act {
                    if (i.clip) container.server.removeTitleClip(d.id, i.id!!) else container.server.removeTitleCutout(d.id, i.id!!)
                    container.themeVideos.forget(d.id)
                }
            },
            onHide = {
                looking = null
                act { container.server.hideTitleClip(d.id, i.id!!); container.themeVideos.forget(d.id) }
            },
        )
    }
}

/** A title's priority, in words. */
@Composable
private fun tierWords(tier: TitleClipTier): String = stringResource(
    when (tier) {
        TitleClipTier.WATCHING -> R.string.title_clips_tier_watching
        TitleClipTier.ACCLAIMED -> R.string.title_clips_tier_acclaimed
        TitleClipTier.RECENT -> R.string.title_clips_tier_recent
        TitleClipTier.REST -> R.string.title_clips_tier_rest
        TitleClipTier.FINISHED -> R.string.title_clips_tier_finished
    },
)

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp))

/** What one item is called in the list: the opening, the first moment, a moment from an episode, a cutout. */
@Composable
internal fun itemTitle(i: TitleClipItem, film: Boolean): String = when (i.kind) {
    TitleClipItemKind.OPENING -> stringResource(R.string.title_clips_item_opening)
    TitleClipItemKind.MOMENT -> when {
        film -> stringResource(R.string.title_clips_item_moment)
        i.first -> stringResource(R.string.title_clips_item_first_moment)
        i.from != null -> stringResource(R.string.title_clips_item_moment_from, i.from!!)
        else -> stringResource(R.string.title_clips_item_moment)
    }
    TitleClipItemKind.CUTOUT -> when {
        i.backdrop -> stringResource(R.string.title_clips_cutout_backdrop)
        i.from != null -> stringResource(R.string.title_clips_cutout_frame_from, i.from!!)
        else -> stringResource(R.string.title_clips_cutout_frame)
    }
}

/** The lines under an item: where it stands, where it's from, calm, the filter's reason, and its marks (playing for you, taking turns, hidden for you, not reached yet). */
@Composable
private fun itemLines(i: TitleClipItem, d: TitleClipDetail): List<String> = buildList {
    if (i.clip) add(statusWords(i.status, i.kind == TitleClipItemKind.OPENING, i.megabytes.takeIf { i.status == OpeningStatus.READY }))
    if (i.ready && i.clip) {
        val at = Moments.clock(i.startMs)
        add(i.from?.let { stringResource(R.string.title_clips_from, it, at) } ?: stringResource(R.string.title_clips_at, at))
        if (i.calm) add(stringResource(R.string.title_clips_calm))
    }
    i.why?.let { add(stringResource(R.string.title_clips_why, it)) }
    if (i.forRoom) add(stringResource(R.string.title_clips_for_room))
    if (i.clip && i.id != null) {
        // A film's moments take turns, one each visit; anything else plays alone.
        if (d.turns.size > 1 && i.id in d.turns) add(stringResource(R.string.title_clips_mark_turns))
        else if (i.id == d.playing) add(stringResource(R.string.title_clips_mark_playing))
    }
    if (i.hidden) add(stringResource(R.string.title_clips_mark_hidden))
    if (!i.reached) add(stringResource(R.string.title_clips_mark_not_reached))
}

@Composable
private fun ClipLine(i: TitleClipItem, d: TitleClipDetail, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val lines = itemLines(i, d)
    ListItem(
        selected = false, onClick = onClick, modifier = modifier,
        headlineContent = { Text(itemTitle(i, d.film)) },
        supportingContent = { Column { lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } },
        trailingContent = if (i.ready) { { Text("›", color = dev.nitrate.tv.ui.theme.accentText()) } } else null,
    )
}

/**
 * One item looked at: a ready clip plays (silently, looping), a cutout shows, with its lines and what
 * can be done to it, Remove (administrators) and Hide for me (a clip, anyone), each asked first.
 */
@Composable
private fun TitleClipPreview(container: AppContainer, i: TitleClipItem, d: TitleClipDetail, onDismiss: () -> Unit, onRemove: () -> Unit, onHide: () -> Unit) {
    var asking by remember { mutableStateOf<String?>(null) }
    val close = remember { FocusRequester() }
    val lines = itemLines(i, d)
    dev.nitrate.tv.ui.lists.TvDialog(onDismiss) {
        Text(itemTitle(i, d.film), style = MaterialTheme.typography.headlineSmall)
        val url = i.url
        if (i.ready && url != null) {
            Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).aspectRatio(16f / 9f)) {
                if (i.clip) {
                    val video = remember(url) { dev.nitrate.android.themes.ThemeVideo(url, mapOf("Authorization" to container.server.authorizationHeader())) }
                    AndroidView(factory = { dev.nitrate.android.themes.ThemeVideoView(it, video, onShown = {}, onFailed = {}) }, modifier = Modifier.fillMaxSize(), onRelease = { it.release() })
                } else {
                    AsyncImage(url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                }
            }
        }
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        when (asking) {
            "remove" -> Text(stringResource(if (i.clip) R.string.title_clips_remove_clip_detail else R.string.title_clips_remove_cutout_detail))
            "hide" -> Text(stringResource(R.string.title_clips_hide_detail))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (asking) {
                null -> {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.title_clips_close)) }
                    if (i.clip && i.ready && !i.hidden) OutlinedButton(onClick = { asking = "hide" }) { Text(stringResource(R.string.title_clips_hide)) }
                    if (d.admin && i.ready) Button(onClick = { asking = "remove" }) { Text(stringResource(R.string.title_clips_remove)) }
                }
                else -> {
                    OutlinedButton(onClick = { asking = null }, modifier = Modifier.focusRequester(close)) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = if (asking == "remove") onRemove else onHide) {
                        Text(stringResource(if (asking == "remove") R.string.title_clips_remove else R.string.title_clips_hide))
                    }
                }
            }
        }
        LaunchedEffect(asking) {
            androidx.compose.runtime.withFrameNanos { }
            runCatching { close.requestFocus() }
        }
    }
}
