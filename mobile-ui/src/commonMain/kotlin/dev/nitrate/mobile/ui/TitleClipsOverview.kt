package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.TextButton
import coil3.compose.AsyncImage
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.nitrate.android.AppContainer
import dev.nitrate.core.companion.Moments
import dev.nitrate.core.themes.OpeningStatus
import dev.nitrate.core.themes.TitleClipDetail
import dev.nitrate.core.themes.TitleClipLine
import dev.nitrate.core.themes.TitleClipsOverview
import dev.nitrate.core.themes.TitleClipItem
import dev.nitrate.core.themes.TitleClipItemKind
import dev.nitrate.core.themes.TitleClipTier
import androidx.compose.foundation.layout.aspectRatio
import dev.nitrate.mobile.ui.res.*
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

/** Which titles the overview lists. */
internal enum class TitleClipsShown { ALL, WITH_CLIPS, LEFT_OUT, OFF }

/** Whether [line] is listed under this choice. */
internal fun TitleClipsShown.lists(line: TitleClipLine): Boolean = when (this) {
    TitleClipsShown.ALL -> true
    TitleClipsShown.WITH_CLIPS -> line.opening == OpeningStatus.READY || line.moments > 0
    TitleClipsShown.LEFT_OUT -> line.opening == OpeningStatus.KEPT_OUT || line.moment == OpeningStatus.KEPT_OUT
    TitleClipsShown.OFF -> line.off
}

/**
 * Clips and cutouts' "Titles on the server": how many titles have a clip and the server's hours, and
 * (tapped) every show and film with its opening, moment and cutouts, filtered by kind; tapping one
 * opens [TitleClipSheet]. Asked of the server while this is on screen, and again after a change.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun TitleClipsOverview() {
    val container = LocalAppContainer.current ?: return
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
        r == null -> stringResource(Res.string.title_clips_asking)
        r.isFailure -> stringResource(Res.string.title_clips_unreachable)
        overview == null -> stringResource(Res.string.title_clips_no_companion)
        !anyOn -> stringResource(Res.string.title_clips_all_off)
        else -> stringResource(Res.string.title_clips_summary, overview.withClips, overview.titles.size, overview.startHour, overview.endHour)
    }
    val titles = overview?.takeIf { anyOn }?.titles.orEmpty()
    ListItem(
        modifier = if (titles.isNotEmpty()) Modifier.clickable { open = true } else Modifier,
        headlineContent = { Text(stringResource(Res.string.title_clips_title)) },
        supportingContent = { Text(summary) },
    )
    if (open) {
        NitrateSheet(onDismissRequest = { open = false }) {
            Text(stringResource(Res.string.title_clips_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
            Text(summary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TitleClipsShown.entries.forEach { s ->
                    FilterChip(selected = shown == s, onClick = { shown = s }, label = { Text(stringResource(shownName(s))) })
                }
            }
            val listed = titles.filter { shown.lists(it) }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                if (listed.isEmpty()) item { Text(stringResource(Res.string.title_clips_none_listed), modifier = Modifier.padding(16.dp)) }
                items(listed, key = { it.id }) { line ->
                    ListItem(
                        modifier = Modifier.clickable { chosen = line.id },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        headlineContent = { Text(line.name) },
                        supportingContent = { TitleClipLineText(line, overview!!) },
                    )
                }
            }
        }
    }
    chosen?.let { id -> TitleClipSheet(container, id, onDismiss = { chosen = null }, onChanged = { asked++ }) }
}

private fun shownName(s: TitleClipsShown) = when (s) {
    TitleClipsShown.ALL -> Res.string.title_clips_shown_all
    TitleClipsShown.WITH_CLIPS -> Res.string.title_clips_shown_with_clips
    TitleClipsShown.LEFT_OUT -> Res.string.title_clips_shown_left_out
    TitleClipsShown.OFF -> Res.string.title_clips_shown_off
}

/** A title's line under its name: turned off, or its opening, moment and cutouts each on a line of their own. */
@Composable
private fun TitleClipLineText(line: TitleClipLine, overview: TitleClipsOverview) {
    Column {
        if (line.off) {
            Text(stringResource(Res.string.title_clips_off_line))
        } else {
            if (line.making) Text(stringResource(Res.string.title_clips_making_line), color = MaterialTheme.colorScheme.primary)
            line.opening?.let { Text(stringResource(Res.string.title_clips_opening, statusWords(it, opening = true, megabytes = null))) }
            if (line.moments > 0) Text(stringResource(Res.string.title_clips_moments_ready, line.moments))
            else Text(stringResource(Res.string.title_clips_moment, statusWords(line.moment, opening = false, megabytes = null)))
            if (overview.cutoutsOn) Text(stringResource(Res.string.title_clips_cutouts, line.cutouts))
            line.tier?.let { Text(stringResource(Res.string.title_clips_tier, tierWords(it))) }
        }
    }
}

/** A clip's status in words; [megabytes] given, a ready one says its size. */
@Composable
internal fun statusWords(status: OpeningStatus, opening: Boolean, megabytes: String?): String = when (status) {
    OpeningStatus.READY -> if (megabytes != null) stringResource(Res.string.openings_status_ready, megabytes) else stringResource(Res.string.title_clips_ready)
    OpeningStatus.WAITING -> stringResource(Res.string.openings_status_waiting)
    OpeningStatus.NONE -> if (opening) stringResource(Res.string.openings_status_none) else stringResource(Res.string.title_clips_moment_none)
    OpeningStatus.FAILED -> stringResource(Res.string.openings_status_failed)
    OpeningStatus.KEPT_OUT -> stringResource(Res.string.openings_status_kept_out)
    OpeningStatus.REMOVED -> stringResource(Res.string.openings_status_removed)
    OpeningStatus.OFF -> stringResource(Res.string.title_clips_kind_off)
}

/**
 * Everything made for one title ([itemId]: a show, film, season or episode), as one list: its opening,
 * its moments (the first, then a show's later ones) and its cutouts, each with where it stands and
 * why one was left out. Tapping one previews it (a clip plays, a cutout shows) with what can be done
 * to it: Remove for administrators (for everyone, until Restore), Hide for me for anyone (a clip, for
 * them alone). Administrators also have Make now, the title's switch and Restore, and see later
 * moments nobody has to have reached; anyone else sees only what they've reached, and Show my hidden
 * clips. [onChanged] after an action, so a list behind it asks again.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun TitleClipSheet(container: AppContainer, itemId: String, onDismiss: () -> Unit, onChanged: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var asked by remember { mutableIntStateOf(0) }
    var detail by remember { mutableStateOf<Result<TitleClipDetail?>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var looking by remember { mutableStateOf<TitleClipItem?>(null) }
    LaunchedEffect(itemId, asked) { detail = runCatching { container.server.titleClip(itemId) } }
    fun act(action: suspend () -> Unit) {
        scope.launch {
            failed = runCatching { action() }.isFailure
            asked++
            onChanged()
        }
    }
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent)
    NitrateSheet(onDismissRequest = onDismiss) {
        val d = detail?.getOrNull()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 640.dp).padding(bottom = 16.dp)) {
            item { Text(d?.name ?: stringResource(Res.string.title_clips_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp)) }
            when {
                detail == null -> item { Text(stringResource(Res.string.title_clips_asking), modifier = Modifier.padding(16.dp)) }
                detail!!.isFailure -> item { Text(stringResource(Res.string.title_clips_unreachable), modifier = Modifier.padding(16.dp)) }
                d == null -> item { Text(stringResource(Res.string.title_clips_no_companion), modifier = Modifier.padding(16.dp)) }
                else -> {
                    if (failed) item { Text(stringResource(Res.string.title_clips_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    if (d.admin) {
                        item(key = "make") {
                            ListItem(
                                modifier = Modifier.clickable(enabled = !d.off && !d.making) { act { container.server.makeTitleClipsNow(d.id); container.themeVideos.forget(d.id) } },
                                colors = clear,
                                headlineContent = { Text(stringResource(if (d.making) Res.string.title_clips_making_now else Res.string.title_clips_make_now)) },
                                supportingContent = { Text(stringResource(Res.string.title_clips_make_now_detail)) },
                            )
                        }
                        item(key = "switch") {
                            ListItem(
                                modifier = Modifier.toggleable(value = !d.off, role = Role.Switch) { on -> act { container.server.setTitleClipsOff(d.id, !on); container.themeVideos.forget(d.id) } },
                                colors = clear,
                                headlineContent = { Text(stringResource(Res.string.title_clips_switch)) },
                                supportingContent = { Text(stringResource(Res.string.title_clips_switch_detail)) },
                                trailingContent = { Switch(checked = !d.off, onCheckedChange = null) },
                            )
                        }
                        if (d.removed > 0) item(key = "restore") {
                            ListItem(
                                modifier = Modifier.clickable { act { container.server.restoreTitleClips(d.id); container.themeVideos.forget(d.id) } },
                                colors = clear,
                                headlineContent = { Text(stringResource(Res.string.title_clips_restore)) },
                                supportingContent = { Text(stringResource(Res.string.title_clips_restore_detail, d.removed)) },
                            )
                        }
                    }
                    d.tier?.takeIf { !d.off }?.let { tier ->
                        item(key = "tier") {
                            Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(stringResource(Res.string.title_clips_tier, tierWords(tier)))
                                if (!tier.full) Text(stringResource(Res.string.title_clips_tier_partial), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    if (d.hidden > 0) item(key = "unhide") {
                        ListItem(
                            modifier = Modifier.clickable { act { container.server.unhideTitleClips(d.id); container.themeVideos.forget(d.id) } },
                            colors = clear,
                            headlineContent = { Text(stringResource(Res.string.title_clips_unhide)) },
                            supportingContent = { Text(stringResource(Res.string.title_clips_unhide_detail, d.hidden)) },
                        )
                    }
                    if (d.off) {
                        item { Text(stringResource(Res.string.title_clips_off_line), modifier = Modifier.padding(16.dp)) }
                    } else {
                        if (!d.film && d.openingsOn) {
                            item(key = "h-opening") { Heading(stringResource(Res.string.title_clips_heading_opening)) }
                            val o = d.opening
                            if (o == null) item(key = "opening-none") { NoneMade() }
                            else item(key = "opening") { ClipLine(o, d) { looking = o } }
                        }
                        if (d.momentsOn) {
                            item(key = "h-moments") {
                                Column {
                                    Heading(stringResource(Res.string.title_clips_heading_moments))
                                    if (!d.film) Text(stringResource(Res.string.title_clips_moments_detail), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp))
                                }
                            }
                            if (d.moments.isEmpty()) item(key = "moments-none") { NoneMade() }
                            items(d.moments.size, key = { "moment-$it" }) { n -> val m = d.moments[n]; ClipLine(m, d) { looking = m } }
                        }
                        if (d.cutoutsOn) {
                            item(key = "h-cutouts") {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Heading(stringResource(Res.string.title_clips_heading_cutouts))
                                    Column(Modifier.padding(horizontal = 16.dp)) {
                                        d.cutoutsSaid?.let { Text(stringResource(Res.string.title_clips_cutouts_last, it), style = MaterialTheme.typography.bodySmall) }
                                        d.cutoutsProblem?.let { Text(stringResource(Res.string.title_clips_cutouts_problem, it), style = MaterialTheme.typography.bodySmall) }
                                    }
                                    if (d.cutouts.isEmpty()) NoneMade()
                                }
                            }
                            if (d.cutouts.isNotEmpty()) item(key = "cutout-pictures") {
                                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(d.cutouts, key = { it.id ?: "" }) { c ->
                                        val said = itemTitle(c, d.film)
                                        AsyncImage(
                                            c.url, null, contentScale = ContentScale.Fit,
                                            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                                                .clickable { looking = c }
                                                .semantics { contentDescription = said },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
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
        TitleClipTier.WATCHING -> Res.string.title_clips_tier_watching
        TitleClipTier.ACCLAIMED -> Res.string.title_clips_tier_acclaimed
        TitleClipTier.RECENT -> Res.string.title_clips_tier_recent
        TitleClipTier.REST -> Res.string.title_clips_tier_rest
        TitleClipTier.FINISHED -> Res.string.title_clips_tier_finished
    },
)

@Composable
private fun Heading(text: String) = Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp))

@Composable
private fun NoneMade() = Text(stringResource(Res.string.title_clips_none_made), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))

/** What one item is called in the list: the opening, the first moment, a moment from an episode, a cutout. */
@Composable
internal fun itemTitle(i: TitleClipItem, film: Boolean): String = when (i.kind) {
    TitleClipItemKind.OPENING -> stringResource(Res.string.title_clips_item_opening)
    TitleClipItemKind.MOMENT -> when {
        film -> stringResource(Res.string.title_clips_item_moment)
        i.first -> stringResource(Res.string.title_clips_item_first_moment)
        i.from != null -> stringResource(Res.string.title_clips_item_moment_from, i.from!!)
        else -> stringResource(Res.string.title_clips_item_moment)
    }
    TitleClipItemKind.CUTOUT -> when {
        i.backdrop -> stringResource(Res.string.title_clips_cutout_backdrop)
        i.from != null -> stringResource(Res.string.title_clips_cutout_frame_from, i.from!!)
        else -> stringResource(Res.string.title_clips_cutout_frame)
    }
}

/** The lines under an item: where it stands, where it's from, calm, the filter's reason, and its marks (playing for you, taking turns, hidden for you, not reached yet). */
@Composable
private fun itemLines(i: TitleClipItem, d: TitleClipDetail): List<String> = buildList {
    if (i.clip) add(statusWords(i.status, i.kind == TitleClipItemKind.OPENING, i.megabytes.takeIf { i.status == OpeningStatus.READY }))
    if (i.ready && i.clip) {
        val at = Moments.clock(i.startMs)
        add(i.from?.let { stringResource(Res.string.title_clips_from, it, at) } ?: stringResource(Res.string.title_clips_at, at))
        if (i.calm) add(stringResource(Res.string.title_clips_calm))
    }
    i.why?.let { add(stringResource(Res.string.title_clips_why, it)) }
    if (i.forRoom) add(stringResource(Res.string.title_clips_for_room))
    if (i.clip && i.id != null) {
        // A film's moments take turns, one each visit; anything else plays alone.
        if (d.turns.size > 1 && i.id in d.turns) add(stringResource(Res.string.title_clips_mark_turns))
        else if (i.id == d.playing) add(stringResource(Res.string.title_clips_mark_playing))
    }
    if (i.hidden) add(stringResource(Res.string.title_clips_mark_hidden))
    if (!i.reached) add(stringResource(Res.string.title_clips_mark_not_reached))
}

@Composable
private fun ClipLine(i: TitleClipItem, d: TitleClipDetail, onClick: () -> Unit) {
    val lines = itemLines(i, d)
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        headlineContent = { Text(itemTitle(i, d.film)) },
        supportingContent = { Column { lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall) } } },
    )
}

/**
 * One item looked at: a ready clip plays (silently, looping), a cutout shows, with its lines and what
 * can be done to it, Remove (administrators) and Hide for me (a clip, anyone), each asked first.
 */
@Composable
private fun TitleClipPreview(container: AppContainer, i: TitleClipItem, d: TitleClipDetail, onDismiss: () -> Unit, onRemove: () -> Unit, onHide: () -> Unit) {
    var asking by remember { mutableStateOf<String?>(null) }
    val lines = itemLines(i, d)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(itemTitle(i, d.film)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val url = i.url
                if (i.ready && url != null) {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp))) {
                        if (i.clip) {
                            val video = remember(url) { dev.nitrate.android.themes.ThemeVideo(url, mapOf("Authorization" to container.server.authorizationHeader())) }
                            dev.nitrate.mobile.platform.ThemeVideoSurface(video, Modifier.fillMaxWidth().aspectRatio(16f / 9f), onShown = {}, onFailed = {})
                        } else {
                            AsyncImage(url, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                        }
                    }
                }
                lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                when (asking) {
                    "remove" -> Text(stringResource(if (i.clip) Res.string.title_clips_remove_clip_detail else Res.string.title_clips_remove_cutout_detail))
                    "hide" -> Text(stringResource(Res.string.title_clips_hide_detail))
                }
                if (asking == null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (i.clip && i.ready && !i.hidden) TextButton(onClick = { asking = "hide" }) { Text(stringResource(Res.string.title_clips_hide)) }
                    if (d.admin && i.ready) TextButton(onClick = { asking = "remove" }) { Text(stringResource(Res.string.title_clips_remove)) }
                }
            }
        },
        confirmButton = {
            when (asking) {
                null -> TextButton(onClick = onDismiss) { Text(stringResource(Res.string.title_clips_close)) }
                else -> TextButton(onClick = if (asking == "remove") onRemove else onHide) {
                    Text(stringResource(if (asking == "remove") Res.string.title_clips_remove else Res.string.title_clips_hide))
                }
            }
        },
        dismissButton = if (asking != null) { { TextButton(onClick = { asking = null }) { Text(stringResource(Res.string.cancel)) } } } else null,
    )
}
