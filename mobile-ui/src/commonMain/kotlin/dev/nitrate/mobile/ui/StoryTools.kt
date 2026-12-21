package dev.nitrate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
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
import dev.nitrate.mobile.ui.res.*
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private fun newRecordId() = kotlin.uuid.Uuid.random().toString().take(12)

/** Ctrl (or Command) with an arrow, Home or End: the keys that move a scene card. */
private fun moveKey(e: KeyEvent): Key? =
    if (e.type == KeyEventType.KeyDown && (e.isCtrlPressed || e.isMetaPressed) && e.key in MOVE_KEYS) e.key else null

private val MOVE_KEYS = setOf(Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown, Key.MoveHome, Key.MoveEnd)

/** Moves [scene] to be the [target]th scene (0-based), as one change to the script. */
internal fun moveScene(ctx: StoryContext, scene: Scene, target: Int): Boolean {
    val id = scene.id ?: return false
    val to = target.coerceIn(0, ctx.scenes.size - 1)
    if (to == scene.index) return false
    Outline.move(ctx.text, id, if (to > scene.index) to + 1 else to)?.let(ctx.applyText) ?: return false
    return true
}

/** Where a move key sends a scene in a grid of [columns] (a list is one column). */
internal fun moveTarget(key: Key, index: Int, columns: Int, count: Int): Int = when (key) {
    Key.DirectionLeft -> index - 1
    Key.DirectionRight -> index + 1
    Key.DirectionUp -> index - columns
    Key.DirectionDown -> index + columns
    Key.MoveHome -> 0
    else -> count - 1
}

// ---- Index cards ----

/**
 * The scenes as index cards in script order, with idea cards after them. Hold a card and drag
 * it to a new place, or move the focused card with Ctrl (Command on a Mac) and the arrows (Home
 * and End for the start and the end); screen readers get "Move earlier" and "Move later". Every
 * move is one change to the script, shared like any other.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SceneCards(ctx: StoryContext, onDetails: (String) -> Unit, modifier: Modifier = Modifier) {
    val grid = rememberLazyGridState()
    val latest by rememberUpdatedState(ctx)
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var dropAt by remember { mutableStateOf<Int?>(null) }
    val focusers = remember { mutableMapOf<String, FocusRequester>() }
    var refocus by remember { mutableStateOf<String?>(null) }
    var editingIdea by remember { mutableStateOf<Idea?>(null) }
    var addingIdea by remember { mutableStateOf(false) }
    val revised = remember(ctx.text, ctx.story) { Revisions.changedScenes(ctx.story, ctx.text, ctx.scenes) }
    val revision = ctx.story.revision()

    fun columns(): Int = grid.layoutInfo.visibleItemsInfo.filter { (it.key as? String)?.startsWith("s:") == true }
        .groupBy { it.row }.values.maxOfOrNull { it.size } ?: 1

    /** The scene under the dragged card's middle. */
    fun dropTarget(id: String): Int? {
        val items = grid.layoutInfo.visibleItemsInfo.filter { (it.key as? String)?.startsWith("s:") == true }
        val me = items.firstOrNull { it.key == "s:$id" } ?: return null
        val x = me.offset.x + me.size.width / 2 + dragOffset.x
        val y = me.offset.y + me.size.height / 2 + dragOffset.y
        val over = items.firstOrNull { x >= it.offset.x && x < it.offset.x + it.size.width && y >= it.offset.y && y < it.offset.y + it.size.height }
        return over?.index
    }

    LaunchedEffect(refocus, ctx.text) {
        val id = refocus ?: return@LaunchedEffect
        runCatching { focusers[id]?.requestFocus() }
        refocus = null
    }

    val moveEarlier = stringResource(Res.string.story_tools_move_earlier)
    val moveLater = stringResource(Res.string.story_tools_move_later)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(168.dp),
        state = grid,
        modifier = modifier,
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "hint", span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(Res.string.story_tools_cards_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(ctx.scenes, key = { "s:" + (it.id ?: "i${it.index}") }) { scene ->
            val id = scene.id
            val isDragged = id != null && dragging == id
            val focuser = id?.let { focusers.getOrPut(it) { FocusRequester() } }
            val current by rememberUpdatedState(scene)
            SceneIndexCard(
                ctx = ctx,
                scene = scene,
                revised = id != null && id in revised,
                revisionColor = revision?.color,
                dropHere = dropAt == scene.index && dragging != null && !isDragged,
                onClick = { id?.let(onDetails) },
                modifier = Modifier
                    .zIndex(if (isDragged) 1f else 0f)
                    .graphicsLayer {
                        if (isDragged) { translationX = dragOffset.x; translationY = dragOffset.y; scaleX = 1.04f; scaleY = 1.04f }
                    }
                    .then(if (focuser != null) Modifier.focusRequester(focuser) else Modifier)
                    .pointerInput(id) {
                        if (id == null) return@pointerInput
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragging = id; dragOffset = Offset.Zero; dropAt = null },
                            onDrag = { change, amount -> change.consume(); dragOffset += amount; dropAt = dropTarget(id) },
                            onDragEnd = {
                                dropAt?.let { moveScene(latest, current, it) }
                                dragging = null; dragOffset = Offset.Zero; dropAt = null
                            },
                            onDragCancel = { dragging = null; dragOffset = Offset.Zero; dropAt = null },
                        )
                    }
                    .onPreviewKeyEvent { e ->
                        val key = moveKey(e) ?: return@onPreviewKeyEvent false
                        if (id != null && moveScene(latest, current, moveTarget(key, current.index, columns(), latest.scenes.size))) refocus = id
                        true
                    }
                    .semantics {
                        if (id != null) customActions = listOfNotNull(
                            CustomAccessibilityAction(moveEarlier) { moveScene(latest, current, current.index - 1) }.takeIf { scene.index > 0 },
                            CustomAccessibilityAction(moveLater) { moveScene(latest, current, current.index + 1) }.takeIf { scene.index < ctx.scenes.size - 1 },
                        )
                    },
            )
        }
        item(key = "ideas", span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.story_tools_ideas), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { addingIdea = true }) { Text(stringResource(Res.string.story_tools_add_idea)) }
            }
        }
        val ideas = ctx.story.ideas()
        if (ideas.isEmpty()) item(key = "no-ideas", span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(Res.string.story_tools_no_ideas), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(ideas, key = { "i:" + it.id }) { idea ->
            Column(
                Modifier.fillMaxWidth().heightIn(min = 110.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium)
                    .border(1.dp, if (idea.color > 0) Color(StoryColors.SCENE[idea.color]) else MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.medium)
                    .clickable { editingIdea = idea }
                    .padding(12.dp),
            ) {
                Text(idea.text, style = MaterialTheme.typography.bodyMedium, maxLines = 6, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (addingIdea) IdeaDialog(ctx, null, onDismiss = { addingIdea = false })
    editingIdea?.let { idea -> IdeaDialog(ctx, idea, onDismiss = { editingIdea = null }) }
}

@Composable
private fun SceneIndexCard(
    ctx: StoryContext,
    scene: Scene,
    revised: Boolean,
    revisionColor: Int?,
    dropHere: Boolean,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val meta = scene.id?.let { ctx.story.sceneMeta(it) }
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val edge = when {
        dropHere -> accentColor()
        focused -> colors.primary
        else -> Color.Transparent
    }
    Column(
        modifier.fillMaxWidth().height(168.dp)
            .background(colors.surfaceContainer, MaterialTheme.shapes.medium)
            .border(2.dp, edge, MaterialTheme.shapes.medium)
            .onFocusChanged { focused = it.isFocused }
            .clickable(onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().height(6.dp).background(if ((meta?.color ?: 0) > 0) Color(StoryColors.SCENE[meta!!.color]) else colors.surfaceVariant, RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)))
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${scene.index + 1}. ${scene.heading}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val synopsis = meta?.synopsis?.takeIf { it.isNotBlank() }
            Text(synopsis ?: scene.characters.joinToString(), style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis, color = if (synopsis == null) colors.onSurfaceVariant else colors.onSurface, modifier = Modifier.weight(1f, fill = false))
            val facts = listOfNotNull(meta?.status?.label?.text(), meta?.assigneeName?.let { "→ $it" })
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (revised && revisionColor != null) Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(8.dp).background(Color(Revisions.swatch(revisionColor)), CircleShape))
                Text(stringResource(Res.string.story_tools_revised, Revisions.colorName(revisionColor).text()), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 6.dp))
            }
        }
    }
}

/** A new idea card, or one to change, delete or turn into a scene at the end of the script. */
@Composable
private fun IdeaDialog(ctx: StoryContext, idea: Idea?, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(idea?.text.orEmpty()) }
    var heading by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (idea == null) Res.string.story_tools_new_idea else Res.string.story_tools_idea)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(text, { text = it }, label = { Text(stringResource(Res.string.story_tools_idea_text)) }, minLines = 3, modifier = Modifier.fillMaxWidth())
                if (idea != null) {
                    if (heading == null) TextButton(onClick = { heading = "INT. " }) { Text(stringResource(Res.string.story_tools_make_scene)) }
                    else {
                        OutlinedTextField(heading!!, { heading = it }, label = { Text(stringResource(Res.string.story_panels_scene_heading)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        TextButton(onClick = {
                            val id = Outline.newId()
                            ctx.applyText(Outline.add(ctx.text, heading!!, null, id))
                            ctx.changeStory(listOf(Story.sceneMeta(id, synopsis = text.trim()), Story.deleteRecord(idea.record)))
                            onDismiss()
                        }, enabled = heading!!.trim().length > 4) { Text(stringResource(Res.string.story_tools_add_to_script)) }
                    }
                    TextButton(onClick = { if (confirmDelete) { ctx.changeStory(listOf(Story.deleteRecord(idea.record))); onDismiss() } else confirmDelete = true }) {
                        Text(stringResource(if (confirmDelete) Res.string.story_tools_delete_confirm else Res.string.story_tools_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { ctx.changeStory(listOf(Ideas.set(idea?.id ?: newRecordId(), text, idea?.color ?: 0))); onDismiss() }, enabled = text.isNotBlank() && text.trim() != idea?.text) {
                Text(stringResource(Res.string.story_tools_save))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

// ---- Drafts and revisions ----

/**
 * Revisions (the colour being marked, how much changed, the next colour) and named drafts:
 * save one, look at it, compare it with the script now, export it, put it back, rename or delete it.
 */
@Composable
fun DraftsPanel(ctx: StoryContext, today: String, onExport: (text: String, format: ExportFormat) -> Unit, modifier: Modifier = Modifier) {
    val drafts = ctx.story.drafts()
    val revision = ctx.story.revision()
    val changed = remember(ctx.text, ctx.story) { Revisions.changedLines(ctx.story, ctx.text) }
    val changedScenes = remember(ctx.text, ctx.story) { Revisions.changedScenes(ctx.story, ctx.text, ctx.scenes) }
    var saving by remember { mutableStateOf(false) }
    var confirmStop by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Pair<Draft, Boolean>?>(null) }
    var renaming by remember { mutableStateOf<Draft?>(null) }
    LazyColumn(modifier, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(stringResource(Res.string.story_tools_revisions), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            if (revision == null) {
                Text(stringResource(Res.string.story_tools_revisions_off), style = MaterialTheme.typography.bodyMedium)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(14.dp).background(Color(Revisions.swatch(revision.color)), CircleShape))
                    Text(" " + stringResource(Res.string.story_tools_revision_on, Revisions.colorName(revision.color).text(), dayText(revision.day)), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                }
                Text(stringResource(Res.string.story_tools_revision_changes, changed.size, changedScenes.size), style = MaterialTheme.typography.bodyMedium)
            }
            Text(stringResource(Res.string.story_tools_revisions_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                OutlinedButton(onClick = { ctx.changeStory(Revisions.start(ctx.story, ctx.text, newRecordId(), today)) }) {
                    Text(stringResource(Res.string.story_tools_start_revision, Revisions.colorName(Revisions.next(ctx.story)).text()))
                }
                if (revision != null) TextButton(onClick = { if (confirmStop) { ctx.changeStory(listOf(Revisions.stop())); confirmStop = false } else confirmStop = true }) {
                    Text(stringResource(if (confirmStop) Res.string.story_tools_stop_revisions_confirm else Res.string.story_tools_stop_revisions))
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.story_tools_drafts), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { saving = true }) { Text(stringResource(Res.string.story_tools_save_draft)) }
            }
            if (drafts.isEmpty()) Text(stringResource(Res.string.story_tools_no_drafts), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(drafts, key = { it.id }) { draft ->
            DraftRow(ctx, draft, onView = { viewing = draft to false }, onCompare = { viewing = draft to true }, onRename = { renaming = draft }, onExport = onExport)
        }
    }
    if (saving) DraftNameDialog(stringResource(Res.string.story_tools_save_draft), "") { name ->
        saving = false
        name?.let { ctx.changeStory(listOf(Drafts.save(newRecordId(), it, ctx.text))) }
    }
    renaming?.let { d ->
        DraftNameDialog(stringResource(Res.string.story_tools_rename), d.name) { name ->
            renaming = null
            name?.let { ctx.changeStory(listOf(Drafts.rename(d.id, it))) }
        }
    }
    viewing?.let { (draft, compare) -> DraftDialog(ctx, draft, compare) { viewing = null } }
}

/** "2026-12-21" in the user's own way of writing a date. */
private fun dayText(day: String): String = WritingGoals.noonOf(day)?.let { dev.nitrate.mobile.platform.formatDate(it) } ?: day

@Composable
private fun DraftRow(ctx: StoryContext, draft: Draft, onView: () -> Unit, onCompare: () -> Unit, onRename: () -> Unit, onExport: (String, ExportFormat) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<String?>(null) }
    Row(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium).clickable(onClick = onView).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        draft.revisionColor?.let { Box(Modifier.size(10.dp).background(Color(Revisions.swatch(it)), CircleShape)); Spacer(Modifier.width(8.dp)) }
        Column(Modifier.weight(1f)) {
            Text(draft.shownName.text(), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val pages = dev.nitrate.mobile.platform.formatDecimal(dev.nitrate.core.writing.Fountain.estimatePages(draft.text), 1)
            Text(
                if (draft.savedBy != null) stringResource(Res.string.story_tools_draft_saved_by, dev.nitrate.mobile.platform.formatDateTime(draft.savedAt), draft.savedBy!!, pages)
                else stringResource(Res.string.story_tools_draft_saved, dev.nitrate.mobile.platform.formatDateTime(draft.savedAt), pages),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            confirm?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.story_tools_draft_actions)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val restoreAsk = stringResource(Res.string.story_tools_restore_ask)
                val deleteAsk = stringResource(Res.string.story_tools_delete_ask)
                DropdownMenuItem(text = { Text(stringResource(Res.string.story_tools_view)) }, onClick = { menu = false; onView() })
                DropdownMenuItem(text = { Text(stringResource(Res.string.story_tools_compare)) }, onClick = { menu = false; onCompare() })
                DropdownMenuItem(text = { Text(stringResource(Res.string.writing_screen_export_pdf)) }, onClick = { menu = false; onExport(draft.text, ExportFormat.PDF) })
                DropdownMenuItem(text = { Text(stringResource(Res.string.writing_screen_export_fdx)) }, onClick = { menu = false; onExport(draft.text, ExportFormat.FINAL_DRAFT) })
                DropdownMenuItem(text = { Text(stringResource(Res.string.writing_screen_export_fountain)) }, onClick = { menu = false; onExport(draft.text, ExportFormat.FOUNTAIN) })
                DropdownMenuItem(text = { Text(stringResource(Res.string.story_tools_rename)) }, onClick = { menu = false; onRename() })
                DropdownMenuItem(
                    text = { Text(stringResource(if (confirm == restoreAsk) Res.string.story_tools_restore_confirm else Res.string.story_tools_restore)) },
                    onClick = {
                        if (confirm != restoreAsk) { confirm = restoreAsk; return@DropdownMenuItem }
                        // Putting a draft back is a new change on top: nothing in the history is lost.
                        TextOperation.diff(ctx.text, draft.text).takeIf { !it.isNoop }?.let(ctx.applyText)
                        confirm = null; menu = false
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(if (confirm == deleteAsk) Res.string.story_tools_delete_confirm else Res.string.story_tools_delete), color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        if (confirm != deleteAsk) { confirm = deleteAsk; return@DropdownMenuItem }
                        ctx.changeStory(Drafts.delete(draft))
                        confirm = null; menu = false
                    },
                )
            }
        }
    }
}

@Composable
private fun DraftNameDialog(title: String, start: String, onDone: (String?) -> Unit) {
    var name by remember { mutableStateOf(start) }
    NitrateDialog(
        onDismissRequest = { onDone(null) },
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.story_tools_draft_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
        confirmButton = { TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.story_tools_save)) } },
        dismissButton = { TextButton(onClick = { onDone(null) }) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** A draft as it was, or (compare) the script now with every line changed since the draft marked. */
@Composable
private fun DraftDialog(ctx: StoryContext, draft: Draft, compare: Boolean, onDismiss: () -> Unit) {
    var showChanges by remember { mutableStateOf(compare) }
    val changed = remember(draft.text, ctx.text) { Drafts.changedLines(draft.text, ctx.text) }
    val mark = accentColor().copy(alpha = 0.28f)
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(draft.shownName.text()) },
        text = {
            Column(Modifier.heightIn(max = 460.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!showChanges, { showChanges = false }, label = { Text(stringResource(Res.string.story_tools_this_draft)) })
                    FilterChip(showChanges, { showChanges = true }, label = { Text(stringResource(Res.string.story_tools_changes_since)) })
                }
                if (showChanges) Text(pluralStringResource(Res.plurals.story_tools_lines_changed, changed.size, changed.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Column(Modifier.fadingScroll()) {
                    if (!showChanges) Text(Outline.stripMarkers(draft.text), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                    else Text(
                        buildAnnotatedString {
                            Outline.stripMarkers(ctx.text).split('\n').forEachIndexed { i, line ->
                                if (i > 0) append('\n')
                                if (i in changed) withStyle(SpanStyle(background = mark)) { append(line.ifEmpty { " " }) } else append(line)
                            }
                        },
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

// ---- Reports and goals ----

/** Today's writing against the daily goal, and the goal itself. */
data class GoalView(val goal: Int, val unit: GoalUnit, val days: List<WritingDay>, val today: String, val set: (Int, GoalUnit) -> Unit)

/** The writer's goal and the script's numbers: length, characters, places, times, acts and scenes. */
@Composable
fun ReportsPanel(ctx: StoryContext, goal: GoalView, modifier: Modifier = Modifier) {
    val report = remember(ctx.text) { ScriptReport.of(ctx.text) }
    LazyColumn(modifier, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { GoalCard(goal) }
        item {
            ReportHeading(stringResource(Res.string.story_tools_report_script))
            Text(stringResource(Res.string.story_tools_report_totals, report.pages, report.scenes, report.words, report.characters.size), style = MaterialTheme.typography.bodyMedium)
            Text(pluralStringResource(Res.plurals.story_tools_report_minutes, report.pages, report.pages), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (report.characters.isNotEmpty()) {
            item { ReportHeading(stringResource(Res.string.story_tools_report_characters)) }
            items(report.characters, key = { "c:" + it.name }) { c ->
                Column {
                    Text(c.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                    Text(if (c.firstPage == c.lastPage) stringResource(Res.string.story_tools_report_character_line_one, c.speeches, c.words, c.scenes, c.firstPage) else stringResource(Res.string.story_tools_report_character_line, c.speeches, c.words, c.scenes, c.firstPage, c.lastPage), style = MaterialTheme.typography.bodySmall)
                    if (c.longestGap >= GAP_WORTH_SHOWING) Text(stringResource(Res.string.story_tools_report_gap, c.longestGap), style = MaterialTheme.typography.bodySmall, color = accentColor())
                }
            }
        }
        if (report.scenes > 0) item {
            ReportHeading(stringResource(Res.string.story_tools_report_settings))
            Text(stringResource(Res.string.story_tools_report_int_ext, report.interior, report.exterior, report.both, report.otherPlaces), style = MaterialTheme.typography.bodyMedium)
            if (report.times.isNotEmpty()) Text(report.times.joinToString(" · ") { (t, n) -> "$t $n" }, style = MaterialTheme.typography.bodySmall)
        }
        if (report.locations.isNotEmpty()) {
            item { ReportHeading(stringResource(Res.string.story_tools_report_locations)) }
            items(report.locations, key = { "l:" + it.name }) { l ->
                ReportLine(l.name, pluralStringResource(Res.plurals.story_tools_report_location_line, l.scenes, l.scenes, ScriptReport.eighthsText(l.eighths)))
            }
        }
        if (report.sections.isNotEmpty()) {
            item { ReportHeading(stringResource(Res.string.story_tools_report_acts)) }
            items(report.sections, key = { "a:" + it.title + it.firstPage }) { s ->
                ReportLine(s.title, stringResource(Res.string.story_tools_report_act_line, s.firstPage, ScriptReport.eighthsText(s.eighths)))
            }
        }
        if (report.sceneLengths.isNotEmpty()) {
            item { ReportHeading(stringResource(Res.string.story_tools_report_scenes)) }
            items(report.sceneLengths, key = { "s:" + it.index }) { s ->
                ReportLine("${s.index + 1}. ${s.heading}", stringResource(Res.string.story_tools_report_scene_line, s.page, ScriptReport.eighthsText(s.eighths)))
            }
        }
    }
}

/** Longest stretches without a character worth pointing out, in pages. */
private const val GAP_WORTH_SHOWING = 15

@Composable
private fun ReportHeading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
}

@Composable
private fun ReportLine(name: String, facts: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(facts, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** What's been written today (on this device), the streak, the last week, and the goal. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalCard(goal: GoalView) {
    var editing by remember { mutableStateOf(false) }
    val today = goal.days.lastOrNull { it.day == goal.today } ?: WritingDay(goal.today)
    val streak = WritingGoals.streak(goal.days, goal.goal, goal.unit, goal.today)
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(stringResource(Res.string.story_tools_goal_title), style = MaterialTheme.typography.titleMedium)
        Text(goalProgress(today, goal.goal, goal.unit), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
        if (goal.goal > 0) {
            LinearProgressIndicator(progress = { (today.amount(goal.unit) / goal.goal).toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            if (streak > 0) Text(pluralStringResource(Res.plurals.story_tools_goal_streak, streak, streak), style = MaterialTheme.typography.bodySmall)
        }
        // The last seven days, as bars.
        val week = WritingGoals.lastDays(goal.days, goal.today, 7)
        val most = maxOf(week.maxOf { it.amount(goal.unit) }, goal.goal.toDouble(), 1.0)
        Row(Modifier.fillMaxWidth().height(64.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
            week.forEach { d ->
                val amount = d.amount(goal.unit).coerceAtLeast(0.0)
                Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    val met = goal.goal > 0 && amount >= goal.goal
                    Box(Modifier.fillMaxWidth().height((44 * amount / most).dp.coerceAtLeast(2.dp)).background(if (met) accentColor() else MaterialTheme.colorScheme.outline, RoundedCornerShape(3.dp)))
                    Text(Words.of(Weekday(WritingGoals.weekday(d.day), short = true)).text(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Text(stringResource(Res.string.story_tools_goal_device), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!editing) TextButton(onClick = { editing = true }) { Text(stringResource(if (goal.goal > 0) Res.string.story_tools_goal_change else Res.string.story_tools_goal_set)) }
        else {
            var amount by remember { mutableStateOf(if (goal.goal > 0) goal.goal.toString() else "") }
            var unit by remember { mutableStateOf(goal.unit) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    amount, { s -> amount = s.filter { it.isDigit() }.take(6) },
                    label = { Text(stringResource(Res.string.story_tools_goal_amount)) }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.width(140.dp),
                )
                FilterChip(unit == GoalUnit.WORDS, { unit = GoalUnit.WORDS }, label = { Text(stringResource(Res.string.story_tools_goal_words)) })
                FilterChip(unit == GoalUnit.PAGES, { unit = GoalUnit.PAGES }, label = { Text(stringResource(Res.string.story_tools_goal_pages)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { goal.set(amount.toIntOrNull() ?: 0, unit); editing = false }) { Text(stringResource(Res.string.story_tools_save)) }
                if (goal.goal > 0) TextButton(onClick = { goal.set(0, unit); editing = false }) { Text(stringResource(Res.string.story_tools_goal_off)) }
                TextButton(onClick = { editing = false }) { Text(stringResource(Res.string.cancel)) }
            }
        }
    }
}

/** "640 of 1,000 words today", "1.2 of 3 pages today", or with no goal "640 words today". */
@Composable
internal fun goalProgress(today: WritingDay, goal: Int, unit: GoalUnit): String = when (unit) {
    GoalUnit.WORDS -> if (goal > 0) pluralStringResource(Res.plurals.story_tools_goal_words_of, goal, today.words.coerceAtLeast(0), goal)
    else pluralStringResource(Res.plurals.story_tools_goal_words_today, today.words.coerceAtLeast(0), today.words.coerceAtLeast(0))
    GoalUnit.PAGES -> {
        val pages = dev.nitrate.mobile.platform.formatDecimal(today.pages.coerceAtLeast(0.0), 1)
        if (goal > 0) pluralStringResource(Res.plurals.story_tools_goal_pages_of, goal, pages, goal) else stringResource(Res.string.story_tools_goal_pages_today, pages)
    }
}
