package dev.nitrate.tv.plugins.writing

import dev.nitrate.android.words.text
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.nitrate.tv.ui.theme.Button
import androidx.tv.material3.FilterChip
import androidx.tv.material3.ListItem
import androidx.tv.material3.MaterialTheme
import dev.nitrate.tv.ui.theme.OutlinedButton
import androidx.tv.material3.Text
import dev.nitrate.android.writing.StoryContext
import dev.nitrate.core.writing.ScriptEdit
import dev.nitrate.core.writing.TextOperation
import dev.nitrate.core.writing.story.Activity
import dev.nitrate.core.writing.story.EdgeKind
import dev.nitrate.core.writing.story.History
import dev.nitrate.core.writing.story.ListKind
import dev.nitrate.core.writing.story.MapFilter
import dev.nitrate.core.writing.story.Outline
import dev.nitrate.core.writing.story.RecordTypes
import dev.nitrate.core.writing.story.Ref
import dev.nitrate.core.writing.story.SceneStatus
import dev.nitrate.core.writing.story.Story
import dev.nitrate.core.writing.story.references
import dev.nitrate.core.writing.story.StoryColors
import dev.nitrate.core.writing.story.StoryEntry
import dev.nitrate.core.writing.story.StoryGraph
import dev.nitrate.tv.R
import dev.nitrate.android.writing.renameCharacter
import dev.nitrate.tv.ui.components.TvTextField
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.UUID

/** Which story screen the TV editor shows beside (or instead of) the script. */
internal enum class StoryTvTab { SCENES, LISTS, MAP, DRAFTS, REPORTS, ACTIVITY }

private val timeFormat: DateFormat = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
private fun whenText(ms: Long) = if (ms > 0) timeFormat.format(Date(ms)) else ""
private fun newId() = UUID.randomUUID().toString().take(12)

/** What's open inside a story screen: a list, or one scene, entry or version. */
private sealed interface Open {
    data object Nothing : Open
    data class Scene(val id: String) : Open
    data class Entry(val id: String, val listId: String) : Open
    data class Version(val activity: Activity) : Open
    data class Draft(val id: String) : Open
    data class Idea(val idea: dev.nitrate.core.writing.story.Idea?) : Open
}

/**
 * The script's story on the TV: scene cards, lists and entries, the map (to look at and filter;
 * links are made from an entry) and the activity. Everything is reachable with the D-pad; Back
 * from a scene, entry or version returns to its list.
 */
@Composable
internal fun StoryTvPanel(
    ctx: StoryContext,
    tab: StoryTvTab,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    today: String = "",
    goal: TvGoal? = null,
    onExport: (String, dev.nitrate.core.writing.ExportFormat) -> Unit = { _, _ -> },
) {
    var open by remember(tab) { mutableStateOf<Open>(Open.Nothing) }
    var cards by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = open != Open.Nothing) { open = Open.Nothing }
    Box(modifier) {
        when (val o = open) {
            is Open.Scene -> SceneDetail(ctx, o.id) { open = Open.Nothing }
            is Open.Entry -> EntryDetail(ctx, o.id, o.listId) { open = Open.Nothing }
            is Open.Version -> VersionView(ctx, o.activity) { open = Open.Nothing }
            is Open.Draft -> DraftTv(ctx, o.id, onExport) { open = Open.Nothing }
            is Open.Idea -> IdeaTv(ctx, o.idea) { open = Open.Nothing }
            Open.Nothing -> when (tab) {
                StoryTvTab.SCENES -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!cards, { cards = false }) { Text(stringResource(R.string.story_tv_tools_view_list)) }
                        FilterChip(cards, { cards = true }) { Text(stringResource(R.string.story_tv_tools_view_cards)) }
                    }
                    if (cards) CardsTv(ctx, onOpen = { open = Open.Scene(it) }, onIdea = { open = Open.Idea(it) })
                    else ScenesTv(ctx) { open = Open.Scene(it) }
                }
                StoryTvTab.DRAFTS -> DraftsTv(ctx, today) { open = Open.Draft(it.id) }
                StoryTvTab.REPORTS -> goal?.let { ReportsTv(ctx, it) }
                StoryTvTab.LISTS -> ListsTv(ctx) { e -> open = Open.Entry(e.id, e.listId) }
                StoryTvTab.MAP -> MapTv(ctx) { ref ->
                    open = if (ref.kind == Ref.Kind.SCENE) Open.Scene(ref.id)
                    else Open.Entry(ref.id, ctx.story.entry(ref.id)?.listId ?: ctx.story.lists().firstOrNull { l -> ctx.story.listItems(l, ctx.scenes).any { it.id == ref.id } }?.id.orEmpty())
                }
                StoryTvTab.ACTIVITY -> ActivityTv(ctx) { open = Open.Version(it) }
            }
        }
    }
}

// ---- Scenes ----

@Composable
private fun ScenesTv(ctx: StoryContext, onOpen: (String) -> Unit) {
    val first = remember { FocusRequester() }
    val focusers = remember { mutableMapOf<String, FocusRequester>() }
    var refocus by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refocus, ctx.text) { refocus?.let { id -> runCatching { focusers[id]?.requestFocus() } }; refocus = null }
    var adding by remember { mutableStateOf(false) }
    var heading by remember { mutableStateOf("INT. ") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(pluralStringResource(R.plurals.story_tv_scene_count, ctx.scenes.size, ctx.scenes.size), style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { adding = !adding }) { Text(if (adding) stringResource(R.string.story_tv_cancel) else stringResource(R.string.story_tv_add_scene)) }
            }
            if (adding) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvTextField(heading, { heading = it }, stringResource(R.string.story_tv_scene_heading), modifier = Modifier.weight(1f))
                Button(onClick = { ctx.applyText(Outline.add(ctx.text, heading, null)); adding = false; heading = "INT. " }, enabled = heading.trim().length > 4) { Text(stringResource(R.string.story_tv_add)) }
            }
        }
        items(ctx.scenes, key = { it.id ?: "i${it.index}" }) { scene ->
            val meta = scene.id?.let { ctx.story.sceneMeta(it) }
            val comments = scene.id?.let { id -> ctx.story.comments("scene:$id").count { !it.resolved } } ?: 0
            ListItem(
                selected = false,
                onClick = { scene.id?.let(onOpen) },
                leadingContent = {
                    Box(Modifier.size(width = 6.dp, height = 36.dp).background(if ((meta?.color ?: 0) > 0) Color(StoryColors.SCENE[meta!!.color]) else Color.Transparent, RoundedCornerShape(3.dp)))
                },
                headlineContent = { Text("${scene.index + 1}. ${scene.heading}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = {
                    val facts = listOfNotNull(
                        meta?.synopsis?.takeIf { it.isNotBlank() }, meta?.status?.label?.text(), meta?.assigneeName?.let { "→ $it" },
                        scene.characters.takeIf { it.isNotEmpty() }?.joinToString(), pluralStringResource(R.plurals.story_tv_comments, comments, comments).takeIf { comments > 0 },
                    )
                    if (facts.isNotEmpty()) Text(facts.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                },
                modifier = (if (scene.index == 0) Modifier.focusRequester(first) else Modifier)
                    .then(scene.id?.let { Modifier.focusRequester(focusers.getOrPut(it) { FocusRequester() }) } ?: Modifier)
                    .onPreviewKeyEvent { e ->
                        // Ctrl with Up or Down moves the scene (keyboards).
                        if (e.type != KeyEventType.KeyDown || !e.isCtrlPressed || scene.id == null) return@onPreviewKeyEvent false
                        val to = when (e.key) { Key.DirectionUp -> scene.index - 1; Key.DirectionDown -> scene.index + 1; else -> return@onPreviewKeyEvent false }
                        if (to in ctx.scenes.indices) { Outline.move(ctx.text, scene.id!!, if (to > scene.index) to + 1 else to)?.let(ctx.applyText); refocus = scene.id }
                        true
                    },
            )
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun SceneDetail(ctx: StoryContext, sceneId: String, onDone: () -> Unit) {
    val scene = ctx.scenes.firstOrNull { it.id == sceneId }
    val meta = ctx.story.sceneMeta(sceneId)
    var synopsis by remember(sceneId) { mutableStateOf(meta.synopsis) }
    val first = remember { FocusRequester() }
    fun move(to: Int) { Outline.move(ctx.text, sceneId, to)?.let(ctx.applyText) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(scene?.heading ?: stringResource(R.string.story_tv_scene), style = MaterialTheme.typography.titleLarge)
        meta.record?.let { Text(stringResource(R.string.story_tv_changed_by, it.updatedByName ?: stringResource(R.string.story_tv_someone), whenText(it.updatedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.story_tv_back)) }
            scene?.let { s -> OutlinedButton(onClick = { ctx.openInScript(s) }) { Text(stringResource(R.string.story_tv_show_in_script)) } }
            if (scene != null) {
                OutlinedButton(onClick = { move(scene.index - 1) }, enabled = scene.index > 0) { Text(stringResource(R.string.story_tv_move_up)) }
                OutlinedButton(onClick = { move(scene.index + 2) }, enabled = scene.index < ctx.scenes.size - 1) { Text(stringResource(R.string.story_tv_move_down)) }
                OutlinedButton(onClick = { move(0) }, enabled = scene.index > 0) { Text(stringResource(R.string.story_tv_to_start)) }
                OutlinedButton(onClick = { move(ctx.scenes.size) }, enabled = scene.index < ctx.scenes.size - 1) { Text(stringResource(R.string.story_tv_to_end)) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TvTextField(synopsis, { synopsis = it }, stringResource(R.string.story_tv_what_happens), modifier = Modifier.weight(1f))
            Button(onClick = { ctx.changeStory(listOf(Story.sceneMeta(sceneId, synopsis = synopsis))) }, enabled = synopsis != meta.synopsis) { Text(stringResource(R.string.story_tv_save)) }
        }
        Text(stringResource(R.string.story_tv_colour), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            StoryColors.SCENE.forEachIndexed { i, c ->
                FilterChip(meta.color == i, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, color = i))) }, leadingIcon = {
                    Box(Modifier.size(12.dp).background(if (i == 0) Color.Transparent else Color(c), CircleShape).border(1.dp, MaterialTheme.colorScheme.onSurface, CircleShape))
                }) { Text(StoryColors.SCENE_NAMES[i]) }
            }
        }
        Text(stringResource(R.string.story_tv_progress), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(meta.status == null, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, clearStatus = true))) }) { Text(stringResource(R.string.story_tv_not_set)) }
            SceneStatus.entries.forEach { st -> FilterChip(meta.status == st, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, status = st))) }) { Text(st.label.text()) } }
        }
        Text(stringResource(R.string.story_tv_who_writing), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(meta.assigneeId == null, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, assignee = "" to ""))) }) { Text(stringResource(R.string.story_tv_no_one)) }
            ctx.people.forEach { p -> FilterChip(meta.assigneeId == p.id, { ctx.changeStory(listOf(Story.sceneMeta(sceneId, assignee = p.id to p.name))) }) { Text(p.name) } }
        }
        scene?.let { s ->
            if (s.characters.isNotEmpty()) Text(stringResource(R.string.story_tv_speaking, s.characters.joinToString()), style = MaterialTheme.typography.bodyMedium)
            s.location?.let { Text(stringResource(R.string.story_tv_where, it), style = MaterialTheme.typography.bodyMedium) }
        }
        val refs = ctx.story.references().filter { it.sceneId == sceneId }
        if (refs.isNotEmpty()) {
            Text(stringResource(R.string.marks_tv_references), style = MaterialTheme.typography.labelLarge)
            refs.forEach { ReferenceRowTv(ctx, it) }
        }
        CommentsTv(ctx, "scene:$sceneId")
        ctx.history?.let { HistoryTv(ctx, it, Story.sceneRecordId(sceneId), RecordTypes.SCENE, sceneId) }
    }
    LaunchedEffect(sceneId) { runCatching { first.requestFocus() } }
}

// ---- Lists ----

@Composable
private fun ListsTv(ctx: StoryContext, onOpen: (StoryEntry) -> Unit) {
    val lists = ctx.story.lists()
    var listId by remember { mutableStateOf(lists.firstOrNull()?.id) }
    var adding by remember { mutableStateOf<String?>(null) }
    var name by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    // The script's reference clips sit beside its lists.
    var showReferences by remember { mutableStateOf(false) }
    val list = (lists.firstOrNull { it.id == listId } ?: lists.firstOrNull()).takeIf { !showReferences }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(lists, key = { it.id }) { l ->
                FilterChip(l.id == list?.id, { listId = l.id; showReferences = false }, modifier = if (l.id == list?.id) Modifier.focusRequester(first) else Modifier) { Text(l.name) }
            }
            item { FilterChip(showReferences, { showReferences = true }, modifier = if (showReferences) Modifier.focusRequester(first) else Modifier) { Text(stringResource(R.string.marks_tv_references)) } }
            item { OutlinedButton(onClick = { adding = "list"; name = "" }) { Text(stringResource(R.string.story_tv_add_list)) } }
            item { OutlinedButton(onClick = { adding = "entry"; name = "" }, enabled = list != null) { Text(stringResource(R.string.story_tv_add_entry, list?.name ?: stringResource(R.string.story_tv_entry))) } }
        }
        adding?.let { what ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TvTextField(name, { name = it }, if (what == "list") stringResource(R.string.story_tv_new_list_name) else stringResource(R.string.story_tv_name), modifier = Modifier.weight(1f))
                Button(onClick = {
                    if (what == "list") ctx.changeStory(listOf(Story.setList("l-" + newId(), name.trim(), ListKind.CUSTOM, 10 + lists.size)))
                    else if (list != null) {
                        val id = if (list.kind == ListKind.CUSTOM) "e-" + newId() else Story.detectedId(list.id, name)
                        ctx.changeStory(listOf(Story.setEntry(id, list.id, name.trim(), "")))
                    }
                    adding = null
                }, enabled = name.isNotBlank()) { Text(stringResource(R.string.story_tv_add)) }
                OutlinedButton(onClick = { adding = null }) { Text(stringResource(R.string.story_tv_cancel)) }
            }
        }
        if (showReferences) ReferencesTv(ctx, modifier = Modifier.weight(1f))
        if (list != null) LazyColumn(Modifier.weight(1f)) {
            items(ctx.story.listItems(list, ctx.scenes), key = { it.id }) { e ->
                val scenes = ctx.story.scenesOf(e, list, ctx.scenes).size
                ListItem(
                    selected = false,
                    onClick = { onOpen(e) },
                    headlineContent = { Text(e.name) },
                    supportingContent = {
                        Text(listOf(e.notes.ifBlank { if (e.record == null) stringResource(R.string.story_tv_from_script) else "" }, if (scenes > 0) pluralStringResource(R.plurals.story_tv_entry_scenes, scenes, scenes) else "")
                            .filter { it.isNotEmpty() }.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                )
            }
        }
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

@Composable
private fun EntryDetail(ctx: StoryContext, entryId: String, listId: String, onDone: () -> Unit) {
    val list = ctx.story.lists().firstOrNull { it.id == listId }
    val entry = ctx.story.entry(entryId) ?: list?.let { l -> ctx.story.listItems(l, ctx.scenes).firstOrNull { it.id == entryId } } ?: return onDone()
    var name by remember(entryId) { mutableStateOf(entry.name) }
    var notes by remember(entryId) { mutableStateOf(entry.notes) }
    var linking by remember { mutableStateOf(false) }
    var label by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var newName by remember(entryId) { mutableStateOf(entry.name) }
    val first = remember { FocusRequester() }
    val ref = Ref.entry(entryId)
    val res = LocalContext.current.resources
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(entry.name, style = MaterialTheme.typography.titleLarge)
        entry.record?.let { Text(stringResource(R.string.story_tv_changed_by, it.updatedByName ?: stringResource(R.string.story_tv_someone), whenText(it.updatedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            ?: Text(stringResource(R.string.story_tv_found_in_script), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.story_tv_back)) }
            Button(onClick = { ctx.changeStory(listOf(Story.setEntry(entryId, listId, name.trim(), notes))) }, enabled = name.isNotBlank() && (name != entry.name || notes != entry.notes)) { Text(stringResource(R.string.story_tv_save)) }
            OutlinedButton(onClick = { linking = !linking }) { Text(if (linking) stringResource(R.string.story_tv_cancel_link) else stringResource(R.string.story_tv_add_link)) }
            // A character's name changes in the script too: every cue and mention.
            if (list?.kind == ListKind.CHARACTERS) OutlinedButton(onClick = { renaming = !renaming }) { Text(stringResource(R.string.find_tv_rename_everywhere)) }
            entry.record?.let { r ->
                OutlinedButton(onClick = { if (confirmDelete) { ctx.changeStory(listOf(Story.deleteRecord(r))); onDone() } else confirmDelete = true }) {
                    Text(if (confirmDelete) stringResource(R.string.story_tv_delete_confirm) else stringResource(R.string.story_tv_delete))
                }
            }
        }
        if (renaming) {
            TvTextField(newName, { newName = it }, stringResource(R.string.find_tv_new_name))
            val preview = remember(ctx.text, entry.name, newName) { dev.nitrate.core.writing.FindReplace.renameCharacter(ctx.text, entry.name, newName, ctx.story) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Button(onClick = { ctx.renameCharacter(entry.name, newName); renaming = false }, enabled = newName.isNotBlank() && newName.trim() != entry.name) {
                    Text(stringResource(R.string.find_tv_rename))
                }
                Text(stringResource(R.string.find_tv_rename_preview, preview.cues, preview.mentions), style = MaterialTheme.typography.bodySmall)
            }
        }
        TvTextField(name, { name = it }, stringResource(R.string.story_tv_name))
        TvTextField(notes, { notes = it }, if (list?.kind == ListKind.CHARACTERS) stringResource(R.string.story_tv_bio) else stringResource(R.string.story_tv_notes))
        if (linking) {
            TvTextField(label, { label = it }, stringResource(R.string.story_tv_link_how))
            Text(stringResource(R.string.story_tv_link_to), style = MaterialTheme.typography.labelLarge)
            val targets = ctx.story.lists().flatMap { l -> ctx.story.listItems(l, ctx.scenes).map { Ref.entry(it.id) to "${it.name} (${l.name})" } } +
                ctx.scenes.filter { it.id != null }.map { Ref.scene(it.id!!) to "${it.index + 1}. ${it.heading}" }
            targets.filter { it.first != ref }.forEach { (r, n) ->
                ListItem(selected = false, onClick = { ctx.changeStory(listOf(Story.link("k-" + newId(), ref, r, label.trim()))); linking = false; label = "" }, headlineContent = { Text(n) })
            }
        }
        val scenes = ctx.story.scenesOf(entry, list, ctx.scenes)
        if (scenes.isNotEmpty()) {
            Text(stringResource(R.string.story_tv_in_script), style = MaterialTheme.typography.labelLarge)
            scenes.forEach { s -> ListItem(selected = false, onClick = { ctx.openInScript(s) }, headlineContent = { Text("${s.index + 1}. ${s.heading}") }) }
        }
        val links = ctx.story.links().filter { it.from == ref || it.to == ref }
        if (links.isNotEmpty()) {
            Text(stringResource(R.string.story_tv_links), style = MaterialTheme.typography.labelLarge)
            links.forEach { l ->
                val other = if (l.from == ref) l.to else l.from
                ListItem(selected = false, onClick = { ctx.changeStory(listOf(Story.deleteRecord(l.record))) }, headlineContent = { Text("${l.label.ifBlank { stringResource(R.string.story_tv_linked_to) }} → ${nameOf(ctx, other, res)}") })
            }
        }
        CommentsTv(ctx, "entry:$entryId")
        ctx.history?.let { HistoryTv(ctx, it, entryId, RecordTypes.ENTRY, null) }
    }
    LaunchedEffect(entryId) { runCatching { first.requestFocus() } }
}

private fun nameOf(ctx: StoryContext, ref: Ref, res: android.content.res.Resources): String = when (ref.kind) {
    Ref.Kind.SCENE -> ctx.scenes.firstOrNull { it.id == ref.id }?.heading ?: res.getString(R.string.story_tv_a_scene)
    Ref.Kind.ENTRY -> ctx.story.entry(ref.id)?.name ?: ctx.story.lists().flatMap { ctx.story.listItems(it, ctx.scenes) }.firstOrNull { it.id == ref.id }?.name ?: res.getString(R.string.story_tv_an_entry)
}

// ---- Comments and history ----

@Composable
private fun CommentsTv(ctx: StoryContext, on: String) {
    val all = ctx.story.comments(on)
    var draft by remember(on) { mutableStateOf("") }
    var replyTo by remember(on) { mutableStateOf<String?>(null) }
    Text(stringResource(R.string.story_tv_comments_title), style = MaterialTheme.typography.labelLarge)
    all.filter { it.parentId == null }.forEach { c ->
        val resolve = { ctx.changeStory(listOf(Story.resolve(c.id, !c.resolved))) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            ListItem(
                selected = replyTo == c.id,
                onClick = { replyTo = if (replyTo == c.id) null else c.id },
                onLongClick = resolve,
                overlineContent = { Text((c.authorName ?: stringResource(R.string.story_tv_someone)).let { author -> if (c.resolved) stringResource(R.string.story_tv_comment_resolved, author, whenText(c.createdAt)) else "$author · ${whenText(c.createdAt)}" }) },
                headlineContent = { Text(c.text) },
                supportingContent = {
                    val replies = all.filter { it.parentId == c.id }
                    Text((listOfNotNull(c.quote?.let { stringResource(R.string.story_tv_quote, it) }) + replies.map { "${it.authorName}: ${it.text}" }).joinToString("\n").ifEmpty { stringResource(R.string.story_tv_select_to_reply) })
                },
                modifier = Modifier.weight(1f),
            )
            // The visible way to what holding OK on a comment does.
            dev.nitrate.tv.ui.theme.OutlinedButton(onClick = resolve) { Text(if (c.resolved) stringResource(R.string.story_tv_reopen) else stringResource(R.string.story_tv_resolve)) }
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TvTextField(draft, { draft = it }, if (replyTo != null) stringResource(R.string.story_tv_reply) else stringResource(R.string.story_tv_add_comment), modifier = Modifier.weight(1f))
        Button(onClick = {
            ctx.changeStory(listOf(Story.comment("c-" + newId(), on, draft.trim(), ctx.selfName, parentId = replyTo)))
            draft = ""
            replyTo = null
        }, enabled = draft.isNotBlank()) { Text(stringResource(R.string.story_tv_send)) }
    }
}

@Composable
private fun HistoryTv(ctx: StoryContext, history: dev.nitrate.android.writing.StoryHistory, recordId: String, type: String, sceneId: String?) {
    val scope = rememberCoroutineScope()
    var shown by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { shown = !shown }) { Text(if (shown) stringResource(R.string.story_tv_hide_history) else stringResource(R.string.story_tv_history)) }
    if (!shown) return
    val changedWord = stringResource(R.string.story_tv_changed)
    val wroteInScene = stringResource(R.string.story_tv_wrote_in_scene)
    val log by produceState<List<ScriptEdit>?>(null, recordId) { value = runCatching { history.log() }.getOrNull() ?: emptyList() }
    val items = log?.let { l ->
        History.of(recordId, l).map { (e, c) -> Triple(e, c.set.keys.joinToString().ifEmpty { changedWord }, true) } +
            (sceneId?.let { sid -> l.filter { it.op != null && it.sceneId == sid }.takeLast(20).map { Triple(it, wroteInScene, false) } } ?: emptyList())
    }?.sortedByDescending { it.first.version }
    if (items == null) Text(stringResource(R.string.story_tv_loading)) else if (items.isEmpty()) Text(stringResource(R.string.story_tv_no_changes))
    else items.take(30).forEach { (e, what, restorable) ->
        ListItem(
            selected = false,
            enabled = restorable,
            onClick = {
                scope.launch {
                    val then = runCatching { history.recordAt(e.version, recordId) }.getOrNull()
                    ctx.changeStory(listOf(History.restore(ctx.story.records[recordId], then, recordId, type)))
                }
            },
            headlineContent = { Text(stringResource(R.string.story_tv_history_line, e.userName, what)) },
            supportingContent = { Text(if (restorable) stringResource(R.string.story_tv_history_restorable, whenText(e.atMs)) else whenText(e.atMs)) },
        )
    }
}

// ---- Activity ----

@Composable
private fun ActivityTv(ctx: StoryContext, onOpen: (Activity) -> Unit) {
    val history = ctx.history
    if (history == null) {
        Text(stringResource(R.string.story_tv_history_not_shared), color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val log by produceState<List<ScriptEdit>?>(null) { value = runCatching { history.log() }.getOrNull() ?: emptyList() }
    val activities = remember(log, ctx.story, ctx.scenes) { log?.let { History.activities(it, ctx.story, ctx.scenes) } }
    val first = remember { FocusRequester() }
    if (activities == null) Text(stringResource(R.string.story_tv_loading))
    else LazyColumn(Modifier.fillMaxSize()) {
        items(activities.size) { i ->
            val a = activities[i]
            ListItem(
                selected = false,
                onClick = { onOpen(a) },
                leadingContent = { Box(Modifier.size(12.dp).background(Color(StoryColors.writer(a.userId)), CircleShape)) },
                headlineContent = { Text(if (a.count > 1) stringResource(R.string.story_tv_activity_count, a.line.text(), a.count) else a.line.text()) },
                supportingContent = { Text(whenText(a.untilMs)) },
                modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
            )
        }
    }
    LaunchedEffect(activities != null) { runCatching { first.requestFocus() } }
}

@Composable
private fun VersionView(ctx: StoryContext, activity: Activity, onDone: () -> Unit) {
    val history = ctx.history ?: return onDone()
    val text by produceState<String?>(null, activity.toVersion) { value = runCatching { history.textAt(activity.toVersion) }.getOrNull() }
    var confirm by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.story_tv_as_it_was, whenText(activity.untilMs)), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(R.string.story_tv_after, activity.line.text()), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onDone, modifier = Modifier.focusRequester(first)) { Text(stringResource(R.string.story_tv_back)) }
            OutlinedButton(onClick = {
                val old = text ?: return@OutlinedButton
                if (!confirm) { confirm = true; return@OutlinedButton }
                TextOperation.diff(ctx.text, old).takeIf { !it.isNoop }?.let(ctx.applyText)
                onDone()
            }, enabled = text != null) { Text(if (confirm) stringResource(R.string.story_tv_restore_confirm) else stringResource(R.string.story_tv_restore)) }
        }
        // Scrolls with the D-pad once focused.
        var focused by remember { mutableStateOf(false) }
        Text(
            text?.let(Outline::stripMarkers) ?: stringResource(R.string.story_tv_loading),
            fontFamily = FontFamily.Monospace, fontSize = 15.sp,
            modifier = Modifier.weight(1f).fillMaxWidth().onFocusChanged { focused = it.isFocused }.focusable()
                .border(if (focused) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, androidx.tv.material3.MaterialTheme.shapes.small).padding(8.dp)
                .verticalScroll(rememberScrollState()),
        )
    }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
}

// ---- Map ----

/**
 * The map to look at: move between dots with the D-pad (to the nearest one in that direction),
 * OK opens it; the filters above choose what shows. Links are made from an entry's page.
 */
@Composable
private fun MapTv(ctx: StoryContext, onOpen: (Ref) -> Unit) {
    val lists = ctx.story.lists()
    var filter by remember { mutableStateOf(MapFilter()) }
    val full = remember(ctx.story, ctx.scenes) { StoryGraph.build(ctx.story, ctx.scenes) }
    val shown = remember(full, filter) { StoryGraph.filter(full, filter) }
    val positions = remember(shown) { StoryGraph.layout(shown) }
    var selected by remember(shown) { mutableStateOf(shown.nodes.firstOrNull { it.sceneIndex == 0 }?.ref ?: shown.nodes.firstOrNull()?.ref) }
    var mapFocused by remember { mutableStateOf(false) }
    val listColor = lists.mapIndexed { i, l -> l.id to Color(StoryColors.list(i)) }.toMap()
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    val mapFocus = remember { FocusRequester() }
    val res = LocalContext.current.resources
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(EdgeKind.entries.size) { i ->
                val k = EdgeKind.entries[i]
                FilterChip(k in filter.edgeKinds, { filter = filter.copy(edgeKinds = if (k in filter.edgeKinds) filter.edgeKinds - k else filter.edgeKinds + k) }, leadingIcon = {
                    Box(Modifier.size(10.dp).background(Color(StoryColors.edge(k)), CircleShape))
                }) { Text(k.label.text()) }
            }
            item { FilterChip(filter.showScenes, { filter = filter.copy(showScenes = !filter.showScenes) }) { Text(stringResource(R.string.story_tv_scenes_filter)) } }
            items(lists.size) { i ->
                val l = lists[i]
                val on = filter.lists?.contains(l.id) ?: true
                FilterChip(on, {
                    val now = filter.lists ?: lists.map { it.id }.toSet()
                    filter = filter.copy(lists = if (on) now - l.id else now + l.id)
                }, leadingIcon = { Box(Modifier.size(10.dp).background(listColor[l.id] ?: Color.Gray, CircleShape)) }) { Text(l.name) }
            }
            item { FilterChip(filter.hideLoose, { filter = filter.copy(hideLoose = !filter.hideLoose) }) { Text(stringResource(R.string.story_tv_only_joined)) } }
            item { FilterChip(filter.focus != null, { filter = filter.copy(focus = if (filter.focus != null) null else selected) }) { Text(stringResource(R.string.story_tv_focus_selected)) } }
        }
        Text(
            selected?.let { r -> stringResource(R.string.story_tv_map_selected, nameOf(ctx, r, res)) } ?: stringResource(R.string.story_tv_map_nothing),
            style = MaterialTheme.typography.bodyMedium,
        )
        Canvas(
            Modifier.weight(1f).fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f), androidx.tv.material3.MaterialTheme.shapes.medium)
                .border(if (mapFocused) 2.dp else 0.dp, MaterialTheme.colorScheme.primary, androidx.tv.material3.MaterialTheme.shapes.medium)
                .focusRequester(mapFocus)
                .onFocusChanged { mapFocused = it.isFocused }
                // Said as the map and the entry chosen on it, which the arrows move between.
                .semantics {
                    contentDescription = res.getString(R.string.story_tv_map_description)
                    stateDescription = selected?.let { r -> res.getString(R.string.story_tv_map_selected_spoken, nameOf(ctx, r, res)) } ?: res.getString(R.string.story_tv_map_nothing_spoken)
                }
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    val from = selected ?: return@onKeyEvent false
                    val (dx, dy) = when (e.key) {
                        Key.DirectionLeft -> -1 to 0
                        Key.DirectionRight -> 1 to 0
                        Key.DirectionUp -> 0 to -1
                        Key.DirectionDown -> 0 to 1
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { onOpen(from); return@onKeyEvent true }
                        else -> return@onKeyEvent false
                    }
                    // Nothing further that way: let focus leave the map (up to the filters).
                    val next = StoryGraph.nearest(from, dx, dy, positions) ?: return@onKeyEvent false
                    selected = next
                    true
                }
                .focusable(),
        ) {
            fun at(r: Ref) = positions[r]?.let { Offset(it.first * size.width, it.second * size.height) }
            shown.edges.forEach { e ->
                val a = at(e.from) ?: return@forEach
                val b = at(e.to) ?: return@forEach
                val strong = e.from == selected || e.to == selected
                drawLine(Color(StoryColors.edge(e.kind)).copy(alpha = if (strong) 0.95f else 0.35f), a, b, strokeWidth = if (strong) 4f else 2f)
            }
            shown.nodes.forEach { n ->
                val p = at(n.ref) ?: return@forEach
                val color = if (n.listId == null) Color(StoryColors.SCENE_NODE) else listColor[n.listId] ?: Color.Gray
                val radius = if (n.listId == null) 8f else 11f
                drawCircle(color, radius, p)
                if (n.ref == selected) drawCircle(Color.White, radius + 7f, p, style = Stroke(4f))
                val label = if (n.listId == null) "${(n.sceneIndex ?: 0) + 1}" else n.label.take(20)
                val measured = measurer.measure(label, labelStyle, softWrap = false, maxLines = 1)
                val x = if (p.x + radius + 4f + measured.size.width > size.width) p.x - radius - 4f - measured.size.width else p.x + radius + 4f
                drawText(measured, topLeft = Offset(x, p.y - measured.size.height / 2f))
            }
        }
    }
}
