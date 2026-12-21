package dev.nitrate.mobile.ui

import dev.nitrate.android.words.text
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nitrate.core.writing.ScriptEdit
import dev.nitrate.android.writing.StoryContext
import dev.nitrate.android.writing.StoryHistory
import dev.nitrate.core.writing.TextOperation
import dev.nitrate.core.writing.UserRef
import dev.nitrate.core.writing.story.Activity
import dev.nitrate.core.writing.story.EdgeKind
import dev.nitrate.core.writing.story.History
import dev.nitrate.core.writing.story.ListKind
import dev.nitrate.core.writing.story.MapFilter
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.RecordChange
import dev.nitrate.core.writing.story.RecordTypes
import dev.nitrate.core.writing.story.Ref
import dev.nitrate.core.writing.story.Scene
import dev.nitrate.core.writing.story.SceneStatus
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.references
import dev.nitrate.core.writing.story.bookmarks
import dev.nitrate.core.writing.story.StoryColors
import dev.nitrate.core.writing.story.StoryEntry
import dev.nitrate.core.writing.story.StoryGraph
import dev.nitrate.core.writing.story.StoryList
import kotlinx.coroutines.launch
import dev.nitrate.mobile.ui.res.story_find_rename_everywhere
import dev.nitrate.mobile.ui.res.Res
import dev.nitrate.mobile.ui.res.*
import dev.nitrate.mobile.ui.res.cancel
import dev.nitrate.mobile.ui.res.close
import dev.nitrate.mobile.ui.res.story_panels_a_scene
import dev.nitrate.mobile.ui.res.story_tools_view_cards
import dev.nitrate.mobile.ui.res.story_tools_view_list
import dev.nitrate.mobile.ui.res.story_panels_activity
import dev.nitrate.mobile.ui.res.story_panels_activity_line_changes
import dev.nitrate.mobile.ui.res.story_panels_add
import dev.nitrate.mobile.ui.res.story_panels_add_comment
import dev.nitrate.mobile.ui.res.story_panels_add_link
import dev.nitrate.mobile.ui.res.story_panels_add_scene
import dev.nitrate.mobile.ui.res.story_panels_add_scene_after
import dev.nitrate.mobile.ui.res.story_panels_add_to
import dev.nitrate.mobile.ui.res.story_panels_an_entry
import dev.nitrate.mobile.ui.res.story_panels_assign
import dev.nitrate.mobile.ui.res.story_panels_bio
import dev.nitrate.mobile.ui.res.story_panels_changed_by
import dev.nitrate.mobile.ui.res.story_panels_colour
import dev.nitrate.mobile.ui.res.story_panels_comment_count
import dev.nitrate.mobile.ui.res.story_panels_comments
import dev.nitrate.mobile.ui.res.story_panels_delete
import dev.nitrate.mobile.ui.res.story_panels_delete_confirm
import dev.nitrate.mobile.ui.res.story_panels_details_comments_history
import dev.nitrate.mobile.ui.res.story_panels_entry_scene_count
import dev.nitrate.mobile.ui.res.story_panels_find
import dev.nitrate.mobile.ui.res.story_panels_found_in_script
import dev.nitrate.mobile.ui.res.story_panels_from_script
import dev.nitrate.mobile.ui.res.story_panels_hide_history
import dev.nitrate.mobile.ui.res.story_panels_hide_resolved
import dev.nitrate.mobile.ui.res.story_panels_history
import dev.nitrate.mobile.ui.res.story_panels_history_changed
import dev.nitrate.mobile.ui.res.story_panels_history_deleted
import dev.nitrate.mobile.ui.res.story_panels_history_line
import dev.nitrate.mobile.ui.res.story_panels_history_wrote
import dev.nitrate.mobile.ui.res.story_panels_in_script
import dev.nitrate.mobile.ui.res.story_panels_link
import dev.nitrate.mobile.ui.res.story_panels_link_how
import dev.nitrate.mobile.ui.res.story_panels_link_title
import dev.nitrate.mobile.ui.res.story_panels_linked_to
import dev.nitrate.mobile.ui.res.story_panels_links
import dev.nitrate.mobile.ui.res.story_panels_list_count
import dev.nitrate.mobile.ui.res.story_panels_loading
import dev.nitrate.mobile.ui.res.story_panels_map_focus
import dev.nitrate.mobile.ui.res.story_panels_map_link_from
import dev.nitrate.mobile.ui.res.story_panels_map_nothing
import dev.nitrate.mobile.ui.res.story_panels_map_only_joined
import dev.nitrate.mobile.ui.res.story_panels_map_scenes
import dev.nitrate.mobile.ui.res.story_panels_map_show_all
import dev.nitrate.mobile.ui.res.story_panels_move_down
import dev.nitrate.mobile.ui.res.story_panels_move_end
import dev.nitrate.mobile.ui.res.story_panels_move_start
import dev.nitrate.mobile.ui.res.story_panels_move_up
import dev.nitrate.mobile.ui.res.story_panels_name
import dev.nitrate.mobile.ui.res.story_panels_new_list
import dev.nitrate.mobile.ui.res.story_panels_new_list_chip
import dev.nitrate.mobile.ui.res.story_panels_new_list_hint
import dev.nitrate.mobile.ui.res.story_panels_new_scene
import dev.nitrate.mobile.ui.res.story_panels_no_changes
import dev.nitrate.mobile.ui.res.story_panels_no_one
import dev.nitrate.mobile.ui.res.story_panels_no_one_writing
import dev.nitrate.mobile.ui.res.story_panels_not_set
import dev.nitrate.mobile.ui.res.story_panels_notes
import dev.nitrate.mobile.ui.res.story_panels_progress
import dev.nitrate.mobile.ui.res.story_panels_put_back
import dev.nitrate.mobile.ui.res.story_panels_refresh
import dev.nitrate.mobile.ui.res.story_panels_remove
import dev.nitrate.mobile.ui.res.story_panels_reopen
import dev.nitrate.mobile.ui.res.story_panels_reply
import dev.nitrate.mobile.ui.res.story_panels_reply_to
import dev.nitrate.mobile.ui.res.story_panels_resolve
import dev.nitrate.mobile.ui.res.story_panels_resolved_count
import dev.nitrate.mobile.ui.res.story_panels_restore
import dev.nitrate.mobile.ui.res.story_panels_restore_confirm
import dev.nitrate.mobile.ui.res.story_panels_restore_version
import dev.nitrate.mobile.ui.res.story_panels_save
import dev.nitrate.mobile.ui.res.story_panels_save_summary
import dev.nitrate.mobile.ui.res.story_panels_scene
import dev.nitrate.mobile.ui.res.story_panels_scene_actions
import dev.nitrate.mobile.ui.res.story_panels_scene_count
import dev.nitrate.mobile.ui.res.story_panels_scene_heading
import dev.nitrate.mobile.ui.res.story_panels_scenes_getting_ready
import dev.nitrate.mobile.ui.res.story_panels_send
import dev.nitrate.mobile.ui.res.story_panels_shared_only
import dev.nitrate.mobile.ui.res.story_panels_show_in_script
import dev.nitrate.mobile.ui.res.story_panels_show_in_the_script
import dev.nitrate.mobile.ui.res.story_panels_someone
import dev.nitrate.mobile.ui.res.story_panels_speaking
import dev.nitrate.mobile.ui.res.story_panels_version_after
import dev.nitrate.mobile.ui.res.story_panels_version_title
import dev.nitrate.mobile.ui.res.story_panels_what_happens
import dev.nitrate.mobile.ui.res.story_panels_where
import dev.nitrate.mobile.ui.res.story_panels_writing_it
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.getString

private fun whenText(ms: Long) = if (ms > 0) dev.nitrate.mobile.platform.formatDateTime(ms) else ""

/** "ann · 9:42" for a record. */
@Composable
private fun ChangedBy(record: dev.nitrate.core.writing.story.StoryRecord?) {
    if (record == null) return
    val who = record.updatedByName ?: stringResource(Res.string.story_panels_someone)
    Text(stringResource(Res.string.story_panels_changed_by, who, whenText(record.updatedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---- Scenes ----

/**
 * The scenes in script order, as a list or as index cards (with idea cards): move, add, colour,
 * assign; each opens its details. Ctrl and the arrow keys move the selected scene in either view.
 */
@Composable
fun ScenesPanel(ctx: StoryContext, modifier: Modifier = Modifier) {
    var details by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf<String?>(null) }
    var addingAt by remember { mutableStateOf(false) }
    var cards by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val unmarked = ctx.scenes.count { it.id == null }
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(pluralStringResource(Res.plurals.story_panels_scene_count, ctx.scenes.size, ctx.scenes.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            FilterChip(!cards, { cards = false }, label = { Text(stringResource(Res.string.story_tools_view_list)) })
            FilterChip(cards, { cards = true }, label = { Text(stringResource(Res.string.story_tools_view_cards)) })
            OutlinedButton(onClick = { adding = null; addingAt = true }) { Text(stringResource(Res.string.story_panels_add_scene)) }
        }
        if (unmarked > 0) Text(pluralStringResource(Res.plurals.story_panels_scenes_getting_ready, unmarked, unmarked), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 12.dp))
        if (cards) SceneCards(ctx, onDetails = { details = it }, modifier = Modifier.weight(1f))
        else {
            val focusers = remember { mutableMapOf<String, androidx.compose.ui.focus.FocusRequester>() }
            var refocus by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(refocus, ctx.text) { refocus?.let { id -> runCatching { focusers[id]?.requestFocus() } }; refocus = null }
            LazyColumn(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(ctx.scenes, key = { it.id ?: "i${it.index}" }) { scene ->
                    val id = scene.id
                    val keys = Modifier
                        .then(if (id != null) Modifier.focusRequester(focusers.getOrPut(id) { androidx.compose.ui.focus.FocusRequester() }) else Modifier)
                        .onPreviewKeyEvent { e ->
                            val key = if (e.type == KeyEventType.KeyDown && (e.isCtrlPressed || e.isMetaPressed)) e.key else return@onPreviewKeyEvent false
                            if (key !in setOf(Key.DirectionUp, Key.DirectionDown, Key.MoveHome, Key.MoveEnd)) return@onPreviewKeyEvent false
                            if (id != null && moveScene(ctx, scene, moveTarget(key, scene.index, 1, ctx.scenes.size))) refocus = id
                            true
                        }
                    SceneCard(ctx, scene, onDetails = { scene.id?.let { details = it } }, onAddAfter = { adding = scene.id; addingAt = true }, modifier = keys)
                }
            }
        }
    }
    if (addingAt) AddSceneDialog(onAdd = { heading -> ctx.applyText(Outline.add(ctx.text, heading, adding)); addingAt = false }, onDismiss = { addingAt = false })
    details?.let { id -> SceneSheet(ctx, id) { details = null } }
}

@Composable
private fun SceneCard(ctx: StoryContext, scene: Scene, onDetails: () -> Unit, onAddAfter: () -> Unit, modifier: Modifier = Modifier) {
    val meta = scene.id?.let { ctx.story.sceneMeta(it) }
    val comments = scene.id?.let { id -> ctx.story.comments("scene:$id").count { !it.resolved } } ?: 0
    var menu by remember { mutableStateOf(false) }
    val commentCount = pluralStringResource(Res.plurals.story_panels_comment_count, comments, comments)
    val marks = scene.id?.let { id -> ctx.story.bookmarks().filter { it.sceneId == id } }.orEmpty()
    val refs = scene.id?.let { id -> ctx.story.references().count { it.sceneId == id } } ?: 0
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp)
            .background(MaterialTheme.colorScheme.surfaceContainer, MaterialTheme.shapes.medium)
            .clickable(onClick = onDetails),
    ) {
        Box(Modifier.width(6.dp).height(84.dp).background(Color(StoryColors.SCENE[meta?.color ?: 0]).takeIf { (meta?.color ?: 0) > 0 } ?: Color.Transparent, RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)))
        Column(Modifier.weight(1f).padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${scene.index + 1}. ${scene.heading}", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            meta?.synopsis?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            val facts = listOfNotNull(
                meta?.status?.label?.text(),
                meta?.assigneeName?.let { "→ $it" },
                scene.characters.takeIf { it.isNotEmpty() }?.joinToString(),
                commentCount.takeIf { comments > 0 },
                marks.takeIf { it.isNotEmpty() }?.let { m -> stringResource(Res.string.bookmark_marked, m.joinToString { it.name }) },
                pluralStringResource(Res.plurals.reference_scene_count, refs, refs).takeIf { refs > 0 },
            )
            if (facts.isNotEmpty()) Text(facts.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(Res.string.story_panels_scene_actions)) }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val id = scene.id
                fun move(to: Int) { if (id != null) Outline.move(ctx.text, id, to)?.let(ctx.applyText); menu = false }
                DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_show_in_script)) }, onClick = { menu = false; ctx.openInScript(scene) })
                DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_details_comments_history)) }, onClick = { menu = false; onDetails() })
                if (id != null) {
                    DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_move_up)) }, enabled = scene.index > 0, onClick = { move(scene.index - 1) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_move_down)) }, enabled = scene.index < ctx.scenes.size - 1, onClick = { move(scene.index + 2) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_move_start)) }, enabled = scene.index > 0, onClick = { move(0) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_move_end)) }, enabled = scene.index < ctx.scenes.size - 1, onClick = { move(ctx.scenes.size) })
                    DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_add_scene_after)) }, onClick = { menu = false; onAddAfter() })
                }
            }
        }
    }
}

@Composable
private fun AddSceneDialog(onAdd: (String) -> Unit, onDismiss: () -> Unit) {
    var heading by remember { mutableStateOf("INT. ") }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.story_panels_new_scene)) },
        text = { OutlinedTextField(heading, { heading = it }, label = { Text(stringResource(Res.string.story_panels_scene_heading)) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onAdd(heading) }, enabled = heading.trim().length > 4) { Text(stringResource(Res.string.story_panels_add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** A scene's details: summary, colour, who's writing it and how far along, comments and history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SceneSheet(ctx: StoryContext, sceneId: String, onDismiss: () -> Unit) {
    val scene = ctx.scenes.firstOrNull { it.id == sceneId }
    val meta = ctx.story.sceneMeta(sceneId)
    var synopsis by remember(sceneId) { mutableStateOf(meta.synopsis) }
    var assigning by remember { mutableStateOf(false) }
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(scene?.heading ?: stringResource(Res.string.story_panels_scene), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            ChangedBy(meta.record)
            OutlinedTextField(synopsis, { synopsis = it }, label = { Text(stringResource(Res.string.story_panels_what_happens)) }, modifier = Modifier.fillMaxWidth(), minLines = 2)
            if (synopsis != meta.synopsis) TextButton(onClick = { ctx.changeStory(listOf(Story.sceneMeta(sceneId, synopsis = synopsis))) }) { Text(stringResource(Res.string.story_panels_save_summary)) }
            Text(stringResource(Res.string.story_panels_colour), style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StoryColors.SCENE.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(30.dp).background(if (i == 0) MaterialTheme.colorScheme.surfaceVariant else Color(c), CircleShape)
                            .border(if (meta.color == i) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                            .clickable { ctx.changeStory(listOf(Story.sceneMeta(sceneId, color = i))) },
                    )
                }
            }
            Text(stringResource(Res.string.story_panels_progress), style = MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(meta.status == null, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, clearStatus = true))) }, label = { Text(stringResource(Res.string.story_panels_not_set)) })
                SceneStatus.entries.forEach { st ->
                    FilterChip(meta.status == st, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, status = st))) }, label = { Text(st.label.text()) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.story_panels_writing_it, meta.assigneeName ?: stringResource(Res.string.story_panels_no_one_writing)), modifier = Modifier.weight(1f))
                Box {
                    TextButton(onClick = { assigning = true }) { Text(stringResource(Res.string.story_panels_assign)) }
                    DropdownMenu(expanded = assigning, onDismissRequest = { assigning = false }) {
                        DropdownMenuItem(text = { Text(stringResource(Res.string.story_panels_no_one)) }, onClick = { assigning = false; ctx.changeStory(listOf(Story.sceneMeta(sceneId, assignee = "" to ""))) })
                        ctx.people.forEach { p ->
                            DropdownMenuItem(text = { Text(p.name) }, onClick = { assigning = false; ctx.changeStory(listOf(Story.sceneMeta(sceneId, assignee = p.id to p.name))) })
                        }
                    }
                }
            }
            scene?.let { s ->
                if (s.characters.isNotEmpty()) Text(stringResource(Res.string.story_panels_speaking, s.characters.joinToString()), style = MaterialTheme.typography.bodySmall)
                s.location?.let { Text(stringResource(Res.string.story_panels_where, it), style = MaterialTheme.typography.bodySmall) }
                TextButton(onClick = { onDismiss(); ctx.openInScript(s) }) { Text(stringResource(Res.string.story_panels_show_in_the_script)) }
            }
            val refs = ctx.story.references().filter { it.sceneId == sceneId }
            if (refs.isNotEmpty()) {
                Text(stringResource(Res.string.reference_list), style = MaterialTheme.typography.labelLarge)
                ReferenceRows(ctx, refs)
            }
            HorizontalDivider()
            CommentThread(ctx, "scene:$sceneId")
            ctx.history?.let { h ->
                HorizontalDivider()
                RecordHistory(ctx, h, Story.sceneRecordId(sceneId), RecordTypes.SCENE, textSceneId = sceneId)
            }
        }
    }
}

// ---- Lists ----

/** Characters, locations and the writers' own lists; detected names show until someone edits them. */
@Composable
fun ListsPanel(ctx: StoryContext, modifier: Modifier = Modifier) {
    val lists = ctx.story.lists()
    var listId by remember { mutableStateOf(lists.firstOrNull()?.id) }
    var open by remember { mutableStateOf<StoryEntry?>(null) }
    var newList by remember { mutableStateOf(false) }
    var newEntry by remember { mutableStateOf(false) }
    // The script's reference clips sit beside its lists.
    var showReferences by remember { mutableStateOf(false) }
    val list = (lists.firstOrNull { it.id == listId } ?: lists.firstOrNull()).takeIf { !showReferences }
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            lists.forEach { l -> FilterChip(l.id == list?.id, { listId = l.id; showReferences = false }, label = { Text(l.name) }) }
            FilterChip(showReferences, { showReferences = true }, label = { Text(stringResource(Res.string.reference_list)) })
            AssistChip(onClick = { newList = true }, label = { Text(stringResource(Res.string.story_panels_new_list_chip)) })
        }
        if (showReferences) ReferencesList(ctx, Modifier.weight(1f))
        if (list != null) {
            val items = ctx.story.listItems(list, ctx.scenes)
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                item {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.story_panels_list_count, items.size, list.name), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { newEntry = true }) { Text(stringResource(Res.string.story_panels_add)) }
                    }
                }
                items(items, key = { it.id }) { e ->
                    val scenes = ctx.story.scenesOf(e, list, ctx.scenes).size
                    Column(Modifier.fillMaxWidth().clickable { open = e }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text(e.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                        val note = when {
                            e.notes.isNotBlank() -> e.notes
                            e.record == null -> stringResource(Res.string.story_panels_from_script)
                            else -> ""
                        }
                        val tail = if (scenes > 0) pluralStringResource(Res.plurals.story_panels_entry_scene_count, scenes, scenes) else ""
                        Text(listOf(note, tail).filter { it.isNotEmpty() }.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (newList) NameDialog(stringResource(Res.string.story_panels_new_list), stringResource(Res.string.story_panels_new_list_hint), onDone = { name ->
        ctx.changeStory(listOf(Story.setList("l-" + newId(), name, ListKind.CUSTOM, 10 + lists.size)))
        newList = false
    }) { newList = false }
    if (newEntry && list != null) NameDialog(stringResource(Res.string.story_panels_add_to, list.name), stringResource(Res.string.story_panels_name), onDone = { name ->
        val id = if (list.kind == ListKind.CUSTOM) "e-" + newId() else Story.detectedId(list.id, name)
        ctx.changeStory(listOf(Story.setEntry(id, list.id, name.trim(), "")))
        newEntry = false
    }) { newEntry = false }
    open?.let { e -> EntrySheet(ctx, e, list) { open = null } }
}

@Composable
private fun NameDialog(title: String, label: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onDone(name.trim()) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.story_panels_add)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

/** An entry: its name and notes (a bio, a description), where it appears, its links, comments and history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EntrySheet(ctx: StoryContext, entry: StoryEntry, list: StoryList?, onDismiss: () -> Unit) {
    val live = ctx.story.entry(entry.id) ?: entry
    var name by remember(entry.id) { mutableStateOf(live.name) }
    var notes by remember(entry.id) { mutableStateOf(live.notes) }
    var linking by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var renamed by remember { mutableStateOf<String?>(null) }
    val ref = Ref.entry(entry.id)
    NitrateSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp).fadingScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(live.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (live.record == null) Text(stringResource(Res.string.story_panels_found_in_script), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChangedBy(live.record)
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.story_panels_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text(if (list?.kind == ListKind.CHARACTERS) stringResource(Res.string.story_panels_bio) else stringResource(Res.string.story_panels_notes)) }, modifier = Modifier.fillMaxWidth(), minLines = 3)
            if (name != live.name || notes != live.notes) {
                TextButton(onClick = { ctx.changeStory(listOf(Story.setEntry(entry.id, entry.listId, name.trim(), notes))) }, enabled = name.isNotBlank()) { Text(stringResource(Res.string.story_panels_save)) }
            }
            // A character's name changes in the script too: every cue and mention.
            if (list?.kind == ListKind.CHARACTERS) TextButton(onClick = { renaming = true }) { Text(stringResource(Res.string.story_find_rename_everywhere)) }
            renamed?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            val scenes = ctx.story.scenesOf(live, list, ctx.scenes)
            if (scenes.isNotEmpty()) {
                Text(stringResource(Res.string.story_panels_in_script), style = MaterialTheme.typography.labelLarge)
                scenes.forEach { s -> Text("${s.index + 1}. ${s.heading}", style = MaterialTheme.typography.bodySmall, modifier = Modifier.clickable { onDismiss(); ctx.openInScript(s) }.padding(vertical = 2.dp)) }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.story_panels_links), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                TextButton(onClick = { linking = true }) { Text(stringResource(Res.string.story_panels_add_link)) }
            }
            ctx.story.links().filter { it.from == ref || it.to == ref }.forEach { l ->
                val other = if (l.from == ref) l.to else l.from
                val linkedTo = stringResource(Res.string.story_panels_linked_to)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${l.label.ifBlank { linkedTo }} → ${nameOf(ctx, other)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { ctx.changeStory(listOf(Story.deleteRecord(l.record))) }) { Text(stringResource(Res.string.story_panels_remove)) }
                }
            }
            HorizontalDivider()
            CommentThread(ctx, "entry:${entry.id}")
            ctx.history?.let { h ->
                HorizontalDivider()
                RecordHistory(ctx, h, entry.id, RecordTypes.ENTRY)
            }
            if (live.record != null) {
                TextButton(onClick = {
                    val record = live.record ?: return@TextButton
                    if (confirmDelete) { ctx.changeStory(listOf(Story.deleteRecord(record))); onDismiss() } else confirmDelete = true
                }) { Text(if (confirmDelete) stringResource(Res.string.story_panels_delete_confirm, live.name) else stringResource(Res.string.story_panels_delete), color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    if (linking) LinkDialog(ctx, ref, onDismiss = { linking = false })
    if (renaming) RenameCharacterDialog(ctx, live.name, onMessage = { renamed = it }) { renaming = false }
}

@Composable
private fun nameOf(ctx: StoryContext, ref: Ref): String = when (ref.kind) {
    Ref.Kind.SCENE -> ctx.scenes.firstOrNull { it.id == ref.id }?.heading ?: stringResource(Res.string.story_panels_a_scene)
    Ref.Kind.ENTRY -> ctx.story.entry(ref.id)?.name ?: ctx.story.lists().flatMap { ctx.story.listItems(it, ctx.scenes) }.firstOrNull { it.id == ref.id }?.name ?: stringResource(Res.string.story_panels_an_entry)
}

/** Links [from] to another entry or a scene, with a label ("sister of", "owns"). */
@Composable
private fun LinkDialog(ctx: StoryContext, from: Ref, to: Ref? = null, onDismiss: () -> Unit) {
    var label by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(to) }
    var query by remember { mutableStateOf("") }
    val options = remember(ctx.story, ctx.scenes) {
        ctx.story.lists().flatMap { l -> ctx.story.listItems(l, ctx.scenes).map { Ref.entry(it.id) to "${it.name} (${l.name})" } } +
            ctx.scenes.filter { it.id != null }.map { Ref.scene(it.id!!) to "${it.index + 1}. ${it.heading}" }
    }.filter { it.first != from }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.story_panels_link_title, nameOf(ctx, from))) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(label, { label = it }, label = { Text(stringResource(Res.string.story_panels_link_how)) }, singleLine = true)
                if (to == null) {
                    OutlinedTextField(query, { query = it }, label = { Text(stringResource(Res.string.story_panels_find)) }, singleLine = true)
                    FadingLazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(options.filter { query.isBlank() || it.second.contains(query, ignoreCase = true) }, key = { it.first.toString() }) { (r, name) ->
                            Text(
                                name,
                                color = if (r == target) accentColor() else MaterialTheme.colorScheme.onSurface,
                                fontWeight = if (r == target) FontWeight.Bold else FontWeight.Normal,
                                modifier = Modifier.fillMaxWidth().clickable { target = r }.padding(vertical = 8.dp),
                            )
                        }
                    }
                } else Text("→ ${nameOf(ctx, to)}")
            }
        },
        confirmButton = {
            TextButton(onClick = { target?.let { ctx.changeStory(listOf(Story.link("k-" + newId(), from, it, label.trim()))) }; onDismiss() }, enabled = target != null) { Text(stringResource(Res.string.story_panels_link)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}

// ---- Comments ----

/** Comments on a scene or entry: replies, resolving, and adding one. */
@Composable
fun CommentThread(ctx: StoryContext, on: String, quote: String? = null) {
    val all = ctx.story.comments(on)
    var draft by remember(on) { mutableStateOf("") }
    var replyTo by remember(on) { mutableStateOf<String?>(null) }
    var showResolved by remember(on) { mutableStateOf(false) }
    val someone = stringResource(Res.string.story_panels_someone)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val top = all.filter { it.parentId == null }
        val resolved = top.count { it.resolved }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(Res.string.story_panels_comments), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            if (resolved > 0) TextButton(onClick = { showResolved = !showResolved }) { Text(if (showResolved) stringResource(Res.string.story_panels_hide_resolved) else stringResource(Res.string.story_panels_resolved_count, resolved)) }
        }
        top.filter { showResolved || !it.resolved }.forEach { c ->
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.small).padding(10.dp)) {
                Text("${c.authorName ?: someone} · ${whenText(c.createdAt)}", style = MaterialTheme.typography.labelSmall, color = accentColor())
                c.quote?.let { Text("“$it”", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Text(c.text, style = MaterialTheme.typography.bodyMedium)
                all.filter { it.parentId == c.id }.forEach { r ->
                    Column(Modifier.padding(start = 14.dp, top = 6.dp)) {
                        Text("${r.authorName ?: someone} · ${whenText(r.createdAt)}", style = MaterialTheme.typography.labelSmall, color = accentColor())
                        Text(r.text, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row {
                    TextButton(onClick = { replyTo = c.id }) { Text(stringResource(Res.string.story_panels_reply)) }
                    TextButton(onClick = { ctx.changeStory(listOf(Story.resolve(c.id, !c.resolved))) }) { Text(if (c.resolved) stringResource(Res.string.story_panels_reopen) else stringResource(Res.string.story_panels_resolve)) }
                }
            }
        }
        val replying = replyTo?.let { id -> top.firstOrNull { it.id == id } }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(draft, { draft = it }, label = { Text(if (replying != null) stringResource(Res.string.story_panels_reply_to, replying.authorName.toString()) else stringResource(Res.string.story_panels_add_comment)) }, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                ctx.changeStory(listOf(Story.comment("c-" + newId(), on, draft.trim(), ctx.selfName, quote = quote.takeIf { replying == null }, parentId = replying?.id)))
                draft = ""
                replyTo = null
            }, enabled = draft.isNotBlank()) { Text(stringResource(Res.string.story_panels_send)) }
        }
    }
}

// ---- History ----

/** Every change to one scene's details or one entry: who, when, what, and putting it back. */
@Composable
private fun RecordHistory(ctx: StoryContext, history: StoryHistory, recordId: String, type: String, textSceneId: String? = null) {
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val deletedText = stringResource(Res.string.story_panels_history_deleted)
    val changedText = stringResource(Res.string.story_panels_history_changed)
    val wroteText = stringResource(Res.string.story_panels_history_wrote)
    TextButton(onClick = { expanded = !expanded }) { Text(if (expanded) stringResource(Res.string.story_panels_hide_history) else stringResource(Res.string.story_panels_history)) }
    if (!expanded) return
    val log by produceState<List<ScriptEdit>?>(null, recordId) { value = runCatching { history.log() }.getOrNull() ?: emptyList() }
    val entries = log?.let { l ->
        History.of(recordId, l).map { (e, c) -> Triple(e, (c.set.keys.joinToString().ifEmpty { if (c.delete) deletedText else changedText }), true) } +
            (textSceneId?.let { sid -> l.filter { it.op != null && it.sceneId == sid }.reversed().take(30).map { Triple(it, wroteText, false) } } ?: emptyList())
    }?.sortedByDescending { it.first.version }
    when {
        log == null -> Text(stringResource(Res.string.story_panels_loading), style = MaterialTheme.typography.bodySmall)
        entries.isNullOrEmpty() -> Text(stringResource(Res.string.story_panels_no_changes), style = MaterialTheme.typography.bodySmall)
        else -> entries.take(40).forEach { (e, what, restorable) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(Res.string.story_panels_history_line, e.userName, what), style = MaterialTheme.typography.bodySmall)
                    Text(whenText(e.atMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (restorable) TextButton(onClick = {
                    scope.launch {
                        // The record as it was right after this change.
                        val then = runCatching { history.recordAt(e.version, recordId) }.getOrNull()
                        ctx.changeStory(listOf(History.restore(ctx.story.records[recordId], then, recordId, type)))
                        message = getString(Res.string.story_panels_put_back, whenText(e.atMs))
                    }
                }) { Text(stringResource(Res.string.story_panels_restore)) }
            }
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = accentColor()) }
}

/** Who did what and when, across the script and its story; versions can be looked at and restored. */
@Composable
fun ActivityPanel(ctx: StoryContext, modifier: Modifier = Modifier) {
    val history = ctx.history ?: run {
        Text(stringResource(Res.string.story_panels_shared_only), modifier = modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    var refresh by remember { mutableStateOf(0) }
    val log by produceState<List<ScriptEdit>?>(null, refresh) { value = runCatching { history.log() }.getOrNull() ?: emptyList() }
    var viewing by remember { mutableStateOf<Activity?>(null) }
    val activities = remember(log, ctx.story, ctx.scenes) { log?.let { History.activities(it, ctx.story, ctx.scenes) } }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.story_panels_activity), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                TextButton(onClick = { refresh++ }) { Text(stringResource(Res.string.story_panels_refresh)) }
            }
        }
        if (activities == null) item { Text(stringResource(Res.string.story_panels_loading), modifier = Modifier.padding(16.dp)) }
        else items(activities, key = { "${it.fromVersion}-${it.userId}-${it.kind}" }) { a ->
            Row(Modifier.fillMaxWidth().clickable { viewing = a }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(10.dp).background(Color(StoryColors.writer(a.userId)), CircleShape))
                Column(Modifier.padding(start = 10.dp)) {
                    Text(if (a.count > 1) pluralStringResource(Res.plurals.story_panels_activity_line_changes, a.count, a.line.text(), a.count) else a.line.text(), style = MaterialTheme.typography.bodyMedium)
                    Text(whenText(a.untilMs), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
    viewing?.let { a -> VersionDialog(ctx, history, a) { viewing = null } }
}

/** The script as it was after an activity, with the option to put the whole script back that way. */
@Composable
private fun VersionDialog(ctx: StoryContext, history: StoryHistory, activity: Activity, onDismiss: () -> Unit) {
    val text by produceState<String?>(null, activity.toVersion) { value = runCatching { history.textAt(activity.toVersion) }.getOrNull() }
    var confirm by remember { mutableStateOf(false) }
    NitrateDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.story_panels_version_title, whenText(activity.untilMs))) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).fadingScroll()) {
                Text(stringResource(Res.string.story_panels_version_after, activity.line.text()), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Text(text?.let(Outline::stripMarkers) ?: stringResource(Res.string.story_panels_loading), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val old = text ?: return@TextButton
                if (!confirm) { confirm = true; return@TextButton }
                // Restoring is a new change on top (nothing in the history is lost).
                TextOperation.diff(ctx.text, old).takeIf { !it.isNoop }?.let(ctx.applyText)
                onDismiss()
            }, enabled = text != null) { Text(if (confirm) stringResource(Res.string.story_panels_restore_confirm) else stringResource(Res.string.story_panels_restore_version)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.close)) } },
    )
}

// ---- Map ----

/**
 * Scenes and list entries joined by coloured lines: who speaks in which scene, where scenes are
 * set, and the writers' own links. Filter what shows; tap to focus on one; "Link" joins two.
 */
@Composable
fun MapPanel(ctx: StoryContext, modifier: Modifier = Modifier) {
    val lists = ctx.story.lists()
    var filter by remember { mutableStateOf(MapFilter()) }
    var selected by remember { mutableStateOf<Ref?>(null) }
    var linkFrom by remember { mutableStateOf<Ref?>(null) }
    var linkTo by remember { mutableStateOf<Pair<Ref, Ref>?>(null) }
    var scale by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val full = remember(ctx.story, ctx.scenes) { StoryGraph.build(ctx.story, ctx.scenes) }
    val shown = remember(full, filter) { StoryGraph.filter(full, filter) }
    val positions = remember(shown) { StoryGraph.layout(shown) }
    val listColor = lists.mapIndexed { i, l -> l.id to Color(StoryColors.list(i)) }.toMap()
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface)
    Column(modifier) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            EdgeKind.entries.forEach { k ->
                FilterChip(
                    k in filter.edgeKinds,
                    { filter = filter.copy(edgeKinds = if (k in filter.edgeKinds) filter.edgeKinds - k else filter.edgeKinds + k) },
                    label = { Text(k.label.text()) },
                    leadingIcon = { Box(Modifier.size(10.dp).background(Color(StoryColors.edge(k)), CircleShape)) },
                )
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(filter.showScenes, { filter = filter.copy(showScenes = !filter.showScenes) }, label = { Text(stringResource(Res.string.story_panels_map_scenes)) })
            lists.forEach { l ->
                val on = filter.lists?.contains(l.id) ?: true
                FilterChip(on, {
                    val now = filter.lists ?: lists.map { it.id }.toSet()
                    filter = filter.copy(lists = if (on) now - l.id else now + l.id)
                }, label = { Text(l.name) }, leadingIcon = { Box(Modifier.size(10.dp).background(listColor[l.id] ?: Color.Gray, CircleShape)) })
            }
            FilterChip(filter.hideLoose, { filter = filter.copy(hideLoose = !filter.hideLoose) }, label = { Text(stringResource(Res.string.story_panels_map_only_joined)) })
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(8.dp).background(MaterialTheme.colorScheme.surfaceContainerLow, MaterialTheme.shapes.medium)
                .pointerInput(Unit) {
                    detectTransformGestures { _, p, zoom, _ ->
                        scale = (scale * zoom).coerceIn(0.5f, 4f)
                        pan += p
                    }
                },
        ) {
            Canvas(
                Modifier.fillMaxSize().pointerInput(shown, positions, scale, pan, linkFrom) {
                    detectTapGestures { tap ->
                        val hit = positions.minByOrNull { (_, p) ->
                            val x = p.first * size.width * scale + pan.x
                            val y = p.second * size.height * scale + pan.y
                            (x - tap.x) * (x - tap.x) + (y - tap.y) * (y - tap.y)
                        }?.takeIf { (_, p) ->
                            val x = p.first * size.width * scale + pan.x
                            val y = p.second * size.height * scale + pan.y
                            (x - tap.x) * (x - tap.x) + (y - tap.y) * (y - tap.y) < 40f * 40f
                        }?.key
                        val from = linkFrom
                        when {
                            from != null && hit != null && hit != from -> { linkTo = from to hit; linkFrom = null }
                            else -> selected = hit
                        }
                    }
                },
            ) {
                fun at(r: Ref) = positions[r]?.let { Offset(it.first * size.width * scale + pan.x, it.second * size.height * scale + pan.y) }
                shown.edges.forEach { e ->
                    val a = at(e.from) ?: return@forEach
                    val b = at(e.to) ?: return@forEach
                    val strong = selected == null || e.from == selected || e.to == selected
                    drawLine(Color(StoryColors.edge(e.kind)).copy(alpha = if (strong) 0.85f else 0.15f), a, b, strokeWidth = if (e.kind == EdgeKind.RELATES || e.kind == EdgeKind.LINKED) 3f else 1.6f)
                }
                shown.nodes.forEach { n ->
                    val p = at(n.ref) ?: return@forEach
                    val color = if (n.listId == null) Color(StoryColors.SCENE_NODE) else listColor[n.listId] ?: Color.Gray
                    val radius = if (n.listId == null) 7f else 10f
                    drawCircle(color, radius, p)
                    if (n.ref == selected || n.ref == linkFrom) drawCircle(Color.White, radius + 5f, p, style = Stroke(3f))
                    val label = if (n.listId == null) "${(n.sceneIndex ?: 0) + 1}" else n.label.take(18)
                    // One line, on whichever side of the dot has room.
                    val measured = measurer.measure(label, labelStyle, softWrap = false, maxLines = 1)
                    val x = if (p.x + radius + 3f + measured.size.width > size.width) p.x - radius - 3f - measured.size.width else p.x + radius + 3f
                    drawText(measured, topLeft = Offset(x, p.y - measured.size.height / 2f))
                }
            }
            if (shown.nodes.isEmpty()) Text(stringResource(Res.string.story_panels_map_nothing), modifier = Modifier.align(Alignment.Center), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val sel = selected
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    linkFrom != null -> stringResource(Res.string.story_panels_map_link_from, nameOf(ctx, linkFrom!!))
                    sel != null -> nameOf(ctx, sel)
                    else -> ""
                },
                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (sel != null && linkFrom == null) {
                TextButton(onClick = { filter = filter.copy(focus = if (filter.focus == sel) null else sel) }) { Text(if (filter.focus == sel) stringResource(Res.string.story_panels_map_show_all) else stringResource(Res.string.story_panels_map_focus)) }
                TextButton(onClick = { linkFrom = sel }) { Text(stringResource(Res.string.story_panels_link)) }
            }
            if (linkFrom != null) TextButton(onClick = { linkFrom = null }) { Text(stringResource(Res.string.cancel)) }
        }
    }
    linkTo?.let { (a, b) -> LinkDialog(ctx, a, b) { linkTo = null } }
}
