package dev.nitrate.tv.plugins.writing

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import dev.nitrate.android.words.text
import dev.nitrate.android.writing.StoryContext
import dev.nitrate.core.words.Weekday
import dev.nitrate.core.words.Words
import dev.nitrate.core.writing.ExportFormat
import dev.nitrate.core.writing.GoalUnit
import dev.nitrate.core.writing.TextOperation
import dev.nitrate.core.writing.WritingDay
import dev.nitrate.core.writing.WritingGoals
import dev.nitrate.core.writing.story.Draft
import dev.nitrate.core.writing.story.Drafts
import dev.nitrate.core.writing.story.Idea
import dev.nitrate.core.writing.story.Ideas
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.Revisions
import dev.nitrate.core.writing.story.Scene
import dev.nitrate.core.writing.story.ScriptReport
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.StoryColors
import dev.nitrate.core.writing.story.drafts
import dev.nitrate.core.writing.story.ideas
import dev.nitrate.core.writing.story.revision
import dev.nitrate.tv.R
import dev.nitrate.tv.ui.components.TvTextField
import dev.nitrate.tv.ui.theme.Button
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID

private const val CARD_COLUMNS = 4
private fun newRecordId() = UUID.randomUUID().toString().take(12)
private val dateTime: DateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
private fun dayText(day: String): String = WritingGoals.noonOf(day)?.let { DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(it)) } ?: day

/** Moves [scene] to be the [target]th scene, as one change to the script. */
private fun moveScene(ctx: StoryContext, scene: Scene, target: Int): Boolean {
    val id = scene.id ?: return false
    val to = target.coerceIn(0, ctx.scenes.size - 1)
    if (to == scene.index) return false
    Outline.move(ctx.text, id, if (to > scene.index) to + 1 else to)?.let(ctx.applyText) ?: return false
    return true
}

private fun arrowDelta(key: Key, columns: Int): Int? = when (key) {
    Key.DirectionLeft -> -1
    Key.DirectionRight -> 1
    Key.DirectionUp -> -columns
    Key.DirectionDown -> columns
    else -> null
}

// ---- Index cards ----

/**
 * The scenes as index cards, four to a row, with idea cards after them. To move a card: "Move
 * cards", then OK picks a card up, the arrows carry it and OK puts it down (holding OK on a card
 * picks it up too); with a keyboard, Ctrl and the arrows move the focused card at any time.
 */
@Composable
internal fun CardsTv(ctx: StoryContext, onOpen: (String) -> Unit, onIdea: (Idea?) -> Unit) {
    var moving by remember { mutableStateOf(false) }
    var carrying by remember { mutableStateOf<String?>(null) }
    val focusers = remember { mutableMapOf<String, FocusRequester>() }
    var refocus by remember { mutableStateOf<String?>(null) }
    val first = remember { FocusRequester() }
    val revised = remember(ctx.text, ctx.story) { Revisions.changedScenes(ctx.story, ctx.text, ctx.scenes) }
    val revision = ctx.story.revision()
    androidx.activity.compose.BackHandler(enabled = carrying != null) { carrying = null }
    val pickedUp = stringResource(R.string.story_tv_tools_picked_up)
    LaunchedEffect(refocus, ctx.text) {
        val id = refocus ?: return@LaunchedEffect
        runCatching { focusers[id]?.requestFocus() }
        refocus = null
    }
    LazyVerticalGrid(GridCells.Fixed(CARD_COLUMNS), Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "top", span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { moving = !moving; carrying = null }, modifier = Modifier.focusRequester(first)) {
                    Text(stringResource(if (moving) R.string.story_tv_tools_moving_done else R.string.story_tv_tools_move_cards))
                }
                OutlinedButton(onClick = { onIdea(null) }) { Text(stringResource(R.string.story_tv_tools_add_idea)) }
                Text(
                    stringResource(
                        when {
                            carrying != null -> R.string.story_tv_tools_carrying
                            moving -> R.string.story_tv_tools_moving_hint
                            else -> R.string.story_tv_tools_cards_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f),
                )
            }
        }
        items(ctx.scenes, key = { "s:" + (it.id ?: "i${it.index}") }) { scene ->
            val id = scene.id
            val meta = id?.let { ctx.story.sceneMeta(it) }
            val carried = id != null && carrying == id
            val focuser = id?.let { focusers.getOrPut(it) { FocusRequester() } }
            val colors = MaterialTheme.colorScheme
            Surface(
                onClick = {
                    when {
                        id == null -> Unit
                        carried -> carrying = null
                        moving -> carrying = id
                        else -> onOpen(id)
                    }
                },
                onLongClick = { if (id != null) carrying = if (carried) null else id },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = if (carried) colors.primary.copy(alpha = 0.25f) else colors.surfaceVariant,
                    focusedContainerColor = if (carried) colors.primary.copy(alpha = 0.35f) else colors.surfaceVariant,
                    contentColor = colors.onSurface, focusedContentColor = colors.onSurface,
                ),
                border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, if (carried) colors.secondary else colors.primary))),
                scale = ClickableSurfaceDefaults.scale(focusedScale = if (carried) 1.08f else 1.03f),
                modifier = Modifier.fillMaxWidth().height(150.dp)
                    .then(if (focuser != null) Modifier.focusRequester(focuser) else Modifier)
                    .semantics { if (carried) stateDescription = pickedUp }
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || id == null) return@onPreviewKeyEvent false
                        val delta = arrowDelta(e.key, CARD_COLUMNS) ?: return@onPreviewKeyEvent false
                        if (!carried && !e.isCtrlPressed) return@onPreviewKeyEvent false
                        if (moveScene(ctx, scene, scene.index + delta)) refocus = id
                        true
                    },
            ) {
                Column {
                    Box(Modifier.fillMaxWidth().height(6.dp).background(if ((meta?.color ?: 0) > 0) Color(StoryColors.SCENE[meta!!.color]) else Color.Transparent))
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${scene.index + 1}. ${scene.heading}", style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val synopsis = meta?.synopsis?.takeIf { it.isNotBlank() }
                        Text(synopsis ?: scene.characters.joinToString(), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, color = if (synopsis == null) colors.onSurfaceVariant else colors.onSurface)
                        if (id != null && id in revised && revision != null) Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background(Color(Revisions.swatch(revision.color)), CircleShape))
                            Text(stringResource(R.string.story_tv_tools_revised, Revisions.colorName(revision.color).text()), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
                        }
                    }
                }
            }
        }
        item(key = "ideas", span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.story_tv_tools_ideas), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 8.dp))
        }
        val ideas = ctx.story.ideas()
        if (ideas.isEmpty()) item(key = "no-ideas", span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.story_tv_tools_no_ideas), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(ideas, key = { "i:" + it.id }) { idea ->
            Surface(
                onClick = { onIdea(idea) },
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, MaterialTheme.colorScheme.border)),
                    focusedBorder = Border(BorderStroke(3.dp, MaterialTheme.colorScheme.primary)),
                ),
                modifier = Modifier.fillMaxWidth().height(110.dp),
            ) {
                Text(idea.text, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(10.dp))
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** A new idea, or one to change, delete or turn into a scene at the end of the script. */
@Composable
internal fun IdeaTv(ctx: StoryContext, idea: Idea?, onDone: () -> Unit) {
    var text by remember(idea?.id) { mutableStateOf(idea?.text.orEmpty()) }
    var heading by remember(idea?.id) { mutableStateOf("INT. ") }
    var confirmDelete by remember(idea?.id) { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(if (idea == null) R.string.story_tv_tools_new_idea else R.string.story_tv_tools_idea), style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.story_tv_back)) }
            Button(onClick = { ctx.changeStory(listOf(Ideas.set(idea?.id ?: newRecordId(), text, idea?.color ?: 0))); onDone() }, enabled = text.isNotBlank() && text.trim() != idea?.text) {
                Text(stringResource(R.string.story_tv_save))
            }
            if (idea != null) OutlinedButton(onClick = { if (confirmDelete) { ctx.changeStory(listOf(Story.deleteRecord(idea.record))); onDone() } else confirmDelete = true }) {
                Text(stringResource(if (confirmDelete) R.string.story_tv_tools_delete_confirm else R.string.story_tv_tools_delete))
            }
        }
        TvTextField(text, { text = it }, stringResource(R.string.story_tv_tools_idea_text), modifier = Modifier.fillMaxWidth())
        if (idea != null) {
            Text(stringResource(R.string.story_tv_tools_make_scene), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvTextField(heading, { heading = it }, stringResource(R.string.story_tv_scene_heading), modifier = Modifier.weight(1f))
                Button(onClick = {
                    val id = Outline.newId()
                    ctx.applyText(Outline.add(ctx.text, heading, null, id))
                    ctx.changeStory(listOf(Story.sceneMeta(id, synopsis = text.trim()), Story.deleteRecord(idea.record)))
                    onDone()
                }, enabled = heading.trim().length > 4) { Text(stringResource(R.string.story_tv_tools_add_to_script)) }
            }
        }
    }
    LaunchedEffect(idea?.id) { runCatching { first.requestFocus() } }
}

// ---- Drafts and revisions ----

@Composable
internal fun DraftsTv(ctx: StoryContext, today: String, onOpen: (Draft) -> Unit) {
    val drafts = ctx.story.drafts()
    val revision = ctx.story.revision()
    val changed = remember(ctx.text, ctx.story) { Revisions.changedLines(ctx.story, ctx.text) }
    val changedScenes = remember(ctx.text, ctx.story) { Revisions.changedScenes(ctx.story, ctx.text, ctx.scenes) }
    var name by remember { mutableStateOf("") }
    var confirmStop by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text(stringResource(R.string.story_tv_tools_revisions), style = MaterialTheme.typography.titleMedium)
            if (revision == null) Text(stringResource(R.string.story_tv_tools_revisions_off), style = MaterialTheme.typography.bodyMedium)
            else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(Color(Revisions.swatch(revision.color)), CircleShape))
                    Text(" " + stringResource(R.string.story_tv_tools_revision_on, Revisions.colorName(revision.color).text(), dayText(revision.day)), style = MaterialTheme.typography.bodyLarge)
                }
                Text(stringResource(R.string.story_tv_tools_revision_changes, changed.size, changedScenes.size), style = MaterialTheme.typography.bodyMedium)
            }
            Text(stringResource(R.string.story_tv_tools_revisions_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                OutlinedButton(onClick = { ctx.changeStory(Revisions.start(ctx.story, ctx.text, newRecordId(), today)) }, modifier = Modifier.focusRequester(first)) {
                    Text(stringResource(R.string.story_tv_tools_start_revision, Revisions.colorName(Revisions.next(ctx.story)).text()))
                }
                if (revision != null) OutlinedButton(onClick = { if (confirmStop) { ctx.changeStory(listOf(Revisions.stop())); confirmStop = false } else confirmStop = true }) {
                    Text(stringResource(if (confirmStop) R.string.story_tv_tools_stop_revisions_confirm else R.string.story_tv_tools_stop_revisions))
                }
            }
            Text(stringResource(R.string.story_tv_tools_drafts), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                TvTextField(name, { name = it }, stringResource(R.string.story_tv_tools_draft_name), modifier = Modifier.weight(1f))
                Button(onClick = { ctx.changeStory(listOf(Drafts.save(newRecordId(), name, ctx.text))); name = "" }, enabled = name.isNotBlank()) {
                    Text(stringResource(R.string.story_tv_tools_save_draft))
                }
            }
            if (drafts.isEmpty()) Text(stringResource(R.string.story_tv_tools_no_drafts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(drafts, key = { it.id }) { d ->
            ListItem(
                selected = false,
                onClick = { onOpen(d) },
                leadingContent = d.revisionColor?.let { c -> { Box(Modifier.size(12.dp).background(Color(Revisions.swatch(c)), CircleShape)) } },
                headlineContent = { Text(d.shownName.text(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    val pages = String.format(java.util.Locale.getDefault(), "%.1f", dev.nitrate.core.writing.Fountain.estimatePages(d.text))
                    Text(
                        if (d.savedBy != null) stringResource(R.string.story_tv_tools_draft_saved_by, dateTime.format(Date(d.savedAt)), d.savedBy!!, pages)
                        else stringResource(R.string.story_tv_tools_draft_saved, dateTime.format(Date(d.savedAt)), pages),
                    )
                },
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

/** One draft: look at it or at what's changed since, export it, rename, restore or delete it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DraftTv(ctx: StoryContext, draftId: String, onExport: (String, ExportFormat) -> Unit, onDone: () -> Unit) {
    val draft = ctx.story.drafts().firstOrNull { it.id == draftId }
    if (draft == null) { LaunchedEffect(Unit) { onDone() }; return }
    var changes by remember(draftId) { mutableStateOf(false) }
    var confirm by remember(draftId) { mutableStateOf<String?>(null) }
    var name by remember(draftId) { mutableStateOf(draft.name) }
    val changed = remember(draft.text, ctx.text) { Drafts.changedLines(draft.text, ctx.text) }
    val first = remember { FocusRequester() }
    val mark = MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(draft.shownName.text(), style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.story_tv_back)) }
            FilterChip(!changes, { changes = false }) { Text(stringResource(R.string.story_tv_tools_this_draft)) }
            FilterChip(changes, { changes = true }) { Text(stringResource(R.string.story_tv_tools_changes_since)) }
            OutlinedButton(onClick = { onExport(draft.text, ExportFormat.PDF) }) { Text(stringResource(R.string.writing_editor_export_pdf)) }
            OutlinedButton(onClick = { onExport(draft.text, ExportFormat.FINAL_DRAFT) }) { Text(stringResource(R.string.writing_editor_export_fdx)) }
            OutlinedButton(onClick = { onExport(draft.text, ExportFormat.FOUNTAIN) }) { Text(stringResource(R.string.writing_editor_export_fountain)) }
            OutlinedButton(onClick = {
                if (confirm != "restore") { confirm = "restore"; return@OutlinedButton }
                // Putting a draft back is a new change on top: nothing in the history is lost.
                TextOperation.diff(ctx.text, draft.text).takeIf { !it.isNoop }?.let(ctx.applyText)
                confirm = null
                onDone()
            }) { Text(stringResource(if (confirm == "restore") R.string.story_tv_tools_restore_confirm else R.string.story_tv_tools_restore)) }
            OutlinedButton(onClick = {
                if (confirm != "delete") { confirm = "delete"; return@OutlinedButton }
                ctx.changeStory(Drafts.delete(draft))
                onDone()
            }) { Text(stringResource(if (confirm == "delete") R.string.story_tv_tools_delete_confirm else R.string.story_tv_tools_delete)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TvTextField(name, { name = it }, stringResource(R.string.story_tv_tools_draft_name), modifier = Modifier.weight(1f))
            Button(onClick = { ctx.changeStory(listOf(Drafts.rename(draft.id, name))) }, enabled = name.isNotBlank() && name.trim() != draft.name) { Text(stringResource(R.string.story_tv_tools_rename)) }
        }
        if (changes) Text(pluralStringResource(R.plurals.story_tv_tools_lines_changed, changed.size, changed.size), style = MaterialTheme.typography.bodySmall)
        // Scrolled with the D-pad: the text is one focus stop.
        val scroll = rememberScrollState()
        val scrollScope = androidx.compose.runtime.rememberCoroutineScope()
        Surface(
            onClick = {},
            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
            border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, MaterialTheme.colorScheme.primary))),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
            modifier = Modifier.fillMaxWidth().weight(1f).onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionDown -> if (scroll.value < scroll.maxValue) { scrollScope.launch { scroll.animateScrollBy(240f) }; true } else false
                    Key.DirectionUp -> if (scroll.value > 0) { scrollScope.launch { scroll.animateScrollBy(-240f) }; true } else false
                    else -> false
                }
            },
        ) {
            Column(Modifier.verticalScroll(scroll).padding(12.dp)) {
                if (!changes) Text(Outline.stripMarkers(draft.text), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                else Text(
                    buildAnnotatedString {
                        Outline.stripMarkers(ctx.text).split('\n').forEachIndexed { i, line ->
                            if (i > 0) append('\n')
                            if (i in changed) withStyle(SpanStyle(background = mark)) { append(line.ifEmpty { " " }) } else append(line)
                        }
                    },
                    fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                )
            }
        }
    }
    LaunchedEffect(draftId) { runCatching { first.requestFocus() } }
}

// ---- Reports and goals ----

/** Today's writing against the daily goal, and how to change the goal. */
data class TvGoal(val goal: Int, val unit: GoalUnit, val days: List<WritingDay>, val today: String, val set: (Int, GoalUnit) -> Unit)

@Composable
internal fun ReportsTv(ctx: StoryContext, goal: TvGoal) {
    val report = remember(ctx.text) { ScriptReport.of(ctx.text) }
    val first = remember { FocusRequester() }
    // Each line is a focus stop, so the D-pad scrolls through the report.
    @Composable
    fun line(headline: String, facts: String? = null, modifier: Modifier = Modifier) = ListItem(
        selected = false, onClick = {}, modifier = modifier,
        headlineContent = { Text(headline, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = facts?.let { { Text(it) } },
    )
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item { GoalTv(goal, Modifier.focusRequester(first)) }
        item { Heading(stringResource(R.string.story_tv_tools_report_script)) }
        item {
            line(
                stringResource(R.string.story_tv_tools_report_totals, report.pages, report.scenes, report.words, report.characters.size),
                pluralStringResource(R.plurals.story_tv_tools_report_minutes, report.pages, report.pages),
            )
        }
        if (report.characters.isNotEmpty()) {
            item { Heading(stringResource(R.string.story_tv_tools_report_characters)) }
            items(report.characters, key = { "c:" + it.name }) { c ->
                val facts = (if (c.firstPage == c.lastPage) stringResource(R.string.story_tv_tools_report_character_line_one, c.speeches, c.words, c.scenes, c.firstPage) else stringResource(R.string.story_tv_tools_report_character_line, c.speeches, c.words, c.scenes, c.firstPage, c.lastPage)) +
                    if (c.longestGap >= 15) " · " + stringResource(R.string.story_tv_tools_report_gap, c.longestGap) else ""
                line(c.name, facts)
            }
        }
        if (report.scenes > 0) {
            item { Heading(stringResource(R.string.story_tv_tools_report_settings)) }
            item {
                line(
                    stringResource(R.string.story_tv_tools_report_int_ext, report.interior, report.exterior, report.both, report.otherPlaces),
                    report.times.joinToString(" · ") { (t, n) -> "$t $n" }.ifEmpty { null },
                )
            }
        }
        if (report.locations.isNotEmpty()) {
            item { Heading(stringResource(R.string.story_tv_tools_report_locations)) }
            items(report.locations, key = { "l:" + it.name }) { l ->
                line(l.name, pluralStringResource(R.plurals.story_tv_tools_report_location_line, l.scenes, l.scenes, ScriptReport.eighthsText(l.eighths)))
            }
        }
        if (report.sections.isNotEmpty()) {
            item { Heading(stringResource(R.string.story_tv_tools_report_acts)) }
            items(report.sections, key = { "a:" + it.title + it.firstPage }) { s ->
                line(s.title, stringResource(R.string.story_tv_tools_report_act_line, s.firstPage, ScriptReport.eighthsText(s.eighths)))
            }
        }
        if (report.sceneLengths.isNotEmpty()) {
            item { Heading(stringResource(R.string.story_tv_tools_report_scenes)) }
            items(report.sceneLengths, key = { "s:" + it.index }) { s ->
                line("${s.index + 1}. ${s.heading}", stringResource(R.string.story_tv_tools_report_scene_line, s.page, ScriptReport.eighthsText(s.eighths)))
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalTv(goal: TvGoal, modifier: Modifier) {
    var editing by remember { mutableStateOf(false) }
    var amount by remember(goal.goal) { mutableStateOf(if (goal.goal > 0) goal.goal.toString() else "") }
    var unit by remember(goal.unit) { mutableStateOf(goal.unit) }
    val today = goal.days.lastOrNull { it.day == goal.today } ?: WritingDay(goal.today)
    val streak = WritingGoals.streak(goal.days, goal.goal, goal.unit, goal.today)
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.story_tv_tools_goal_title), style = MaterialTheme.typography.titleMedium)
        Text(tvGoalProgress(today, goal.goal, goal.unit), style = MaterialTheme.typography.bodyLarge)
        if (streak > 0) Text(pluralStringResource(R.plurals.story_tv_tools_goal_streak, streak, streak), style = MaterialTheme.typography.bodySmall)
        val week = WritingGoals.lastDays(goal.days, goal.today, 7)
        val most = maxOf(week.maxOf { it.amount(goal.unit) }, goal.goal.toDouble(), 1.0)
        Row(Modifier.width(420.dp).height(64.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            week.forEach { d ->
                val a = d.amount(goal.unit).coerceAtLeast(0.0)
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    val met = goal.goal > 0 && a >= goal.goal
                    Box(Modifier.fillMaxWidth().height((44 * a / most).dp.coerceAtLeast(2.dp)).background(if (met) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.border, RoundedCornerShape(3.dp)))
                    Text(Words.of(Weekday(WritingGoals.weekday(d.day), short = true)).text(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Text(stringResource(R.string.story_tv_tools_goal_device), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { editing = !editing }, modifier = modifier) {
                Text(stringResource(if (editing) R.string.story_tv_cancel else if (goal.goal > 0) R.string.story_tv_tools_goal_change else R.string.story_tv_tools_goal_set))
            }
            if (editing) {
                TvTextField(amount, { s -> amount = s.filter { it.isDigit() }.take(6) }, stringResource(R.string.story_tv_tools_goal_amount), modifier = Modifier.width(220.dp))
                FilterChip(unit == GoalUnit.WORDS, { unit = GoalUnit.WORDS }) { Text(stringResource(R.string.story_tv_tools_goal_words)) }
                FilterChip(unit == GoalUnit.PAGES, { unit = GoalUnit.PAGES }) { Text(stringResource(R.string.story_tv_tools_goal_pages)) }
                Button(onClick = { goal.set(amount.toIntOrNull() ?: 0, unit); editing = false }) { Text(stringResource(R.string.story_tv_save)) }
                if (goal.goal > 0) OutlinedButton(onClick = { goal.set(0, unit); editing = false }) { Text(stringResource(R.string.story_tv_tools_goal_off)) }
            }
        }
    }
}

/** "640 of 1,000 words today", "1.2 of 3 pages today", or with no goal "640 words written today". */
@Composable
internal fun tvGoalProgress(today: WritingDay, goal: Int, unit: GoalUnit): String = when (unit) {
    GoalUnit.WORDS -> if (goal > 0) pluralStringResource(R.plurals.story_tv_tools_goal_words_of, goal, today.words.coerceAtLeast(0), goal)
    else pluralStringResource(R.plurals.story_tv_tools_goal_words_today, today.words.coerceAtLeast(0), today.words.coerceAtLeast(0))
    GoalUnit.PAGES -> {
        val pages = String.format(java.util.Locale.getDefault(), "%.1f", today.pages.coerceAtLeast(0.0))
        if (goal > 0) pluralStringResource(R.plurals.story_tv_tools_goal_pages_of, goal, pages, goal) else stringResource(R.string.story_tv_tools_goal_pages_today, pages)
    }
}
